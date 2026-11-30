package app.coursepilot.android

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.coursepilot.android.data.learning.LearningRepository
import app.coursepilot.android.data.learning.StartResult
import app.coursepilot.android.data.learning.TaskPointInput
import app.coursepilot.database.CoursePilotDatabase
import app.coursepilot.model.LearningSettings
import app.coursepilot.model.LearningState
import app.coursepilot.model.LearningTaskType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LearningRepositoryTest {
    private lateinit var db: CoursePilotDatabase
    private lateinit var repository: LearningRepository

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            CoursePilotDatabase::class.java,
        ).allowMainThreadQueries().build()
        repository = LearningRepository(db)
    }

    @After
    fun tearDown() = db.close()

    private suspend fun enqueue(index: Int, type: LearningTaskType = LearningTaskType.Video): String {
        val result = repository.enqueue(
            TaskPointInput(
                accountId = "a1",
                accountLabel = "甲",
                courseRemoteId = "c1",
                courseName = "课程",
                remoteId = "task-$index",
                title = "任务 $index",
                type = type,
                durationSeconds = 600,
            ),
            LearningSettings(speed = 1.5f),
        )
        return result.getOrThrow().id
    }

    @Test
    fun dailyStudyMinutesAccumulateForLimit() = runBlocking {
        val stats = app.coursepilot.android.data.StatsRepository(db)
        val now = System.currentTimeMillis()
        stats.recordStudyMinutes("a1", 60, now - 120_000)
        stats.recordStudyMinutes("a1", 120, now - 60_000)
        assertTrue(stats.studyMinutesToday() >= 180)
    }

    @Test
    fun taskCardsParseAllSupportedTypes() {
        val body = """
            <script>mArg={"attachments":[
              {"type":"video","objectId":"o1","jobid":"j1","otherInfo":"nodeId_1-rt_1","isPassed":false,
               "property":{"name":"视频一","attDuration":600,"type":".mp4","rt":0.9}},
              {"type":"read","jobid":"r1","otherInfo":"nodeId_1-rt_1",
               "property":{"title":"阅读一","read":false}},
              {"type":"workid","jobid":"q1","property":{"name":"测验"}},
              {"type":"live","jobid":"l1","property":{"title":"直播","liveId":"live1"}},
              {"type":"video","objectId":"a1","jobid":"a1","property":{"name":"音频","type":".mp3"}},
              {"type":"document","jobid":"d1","property":{"title":"文档"}}
            ],"defaults":{"cpi":"cpi1","knowledgeid":"k1","jtoken":"jt"}};</script>
        """.trimIndent()
        val points = app.coursepilot.android.data.learning.ChaoxingLearningSource
            .parseCardsForTest(body, "k1")
        assertEquals(6, points?.size)
        val video = points!!.first { it.type == LearningTaskType.Video }
        assertEquals("视频一", video.title)
        assertEquals("o1", video.objectId)
        assertEquals(600, video.durationSeconds)
        assertEquals("k1", video.chapterId)
        val reading = points.first { it.type == LearningTaskType.Reading }
        assertEquals("jt", reading.jtoken)
        assertTrue(points.any { it.type == LearningTaskType.Quiz })
        assertTrue(points.any { it.type == LearningTaskType.Live })
        assertTrue(points.any { it.type == LearningTaskType.Audio })
        assertTrue(points.any { it.type == LearningTaskType.Document })
    }

    @Test
    fun allTaskPointTypesCanBeQueued() = runBlocking {
        listOf(
            LearningTaskType.Quiz,
            LearningTaskType.Live,
            LearningTaskType.Audio,
            LearningTaskType.Document,
        ).forEachIndexed { index, type ->
            val result = repository.enqueue(
                TaskPointInput("a1", "甲", "c1", "课程", "x$index", "x", type),
                LearningSettings(),
            )
            assertTrue(type.label, result.isSuccess)
        }
        assertEquals(4, repository.observeTasks().first().size)
    }

    @Test
    fun singleRunLockRejectsSecondTask() = runBlocking {
        val first = enqueue(1)
        val second = enqueue(2)
        assertTrue(repository.start(first) is StartResult.Started)
        assertTrue(repository.start(second) is StartResult.Rejected)
        repository.pause(first)
        assertTrue(repository.start(second) is StartResult.Started)
        val states = repository.observeTasks().first().associate { it.id to it.state }
        assertEquals(LearningState.Paused, states[first])
        assertEquals(LearningState.Running, states[second])
    }

    @Test
    fun reorderPersists() = runBlocking {
        val a = enqueue(1)
        val b = enqueue(2)
        repository.move(0, 1)
        val ordered = repository.observeTasks().first().map { it.id }
        assertEquals(listOf(b, a), ordered)
    }

    @Test
    fun processRestartPausesRunningTaskAndClearsLock() = runBlocking {
        val id = enqueue(1)
        repository.start(id)
        val recovered = repository.recoverInterrupted()
        assertEquals(1, recovered)
        val task = repository.byId(id)
        assertEquals(LearningState.Paused, task?.state)
        assertTrue(repository.observeRuns().first().first().endedAt != null)
    }

    @Test
    fun runHistoryRecordsCompletion() = runBlocking {
        val id = enqueue(1)
        repository.start(id)
        repository.progress(id, 600, 100)
        repository.complete(id, 600)
        val task = repository.byId(id)
        assertEquals(LearningState.Completed, task?.state)
        assertEquals(100, task?.progressPercent)
        val run = repository.observeRuns().first().first()
        assertEquals(LearningState.Completed, run.state)
        assertEquals(600, run.checkpointSeconds)
    }
}
