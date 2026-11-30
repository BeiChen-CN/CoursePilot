package app.coursepilot.android

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.coursepilot.android.data.AccountManager
import app.coursepilot.android.data.ActiveAccountStore
import app.coursepilot.android.data.AddAccountResult
import app.coursepilot.android.data.MessageRepository
import app.coursepilot.android.data.ReminderCanceller
import app.coursepilot.android.data.SessionExpiryNotifier
import app.coursepilot.database.AcademicItemEntity
import app.coursepilot.database.AttendanceEventEntity
import app.coursepilot.database.CourseEntity
import app.coursepilot.database.CoursePilotDatabase
import app.coursepilot.database.LearningRunEntity
import app.coursepilot.database.LearningTaskEntity
import app.coursepilot.database.ReminderEntity
import app.coursepilot.database.StatEventEntity
import app.coursepilot.model.SessionInfo
import app.coursepilot.model.SessionState
import app.coursepilot.security.SessionStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AccountIsolationTest {

    private lateinit var db: CoursePilotDatabase
    private lateinit var sessions: FakeSessions
    private lateinit var activeStore: FakeActiveAccountStore
    private lateinit var canceller: FakeReminderCanceller
    private lateinit var notifier: FakeSessionNotifier

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            CoursePilotDatabase::class.java,
        ).allowMainThreadQueries().build()
        sessions = FakeSessions()
        activeStore = FakeActiveAccountStore()
        canceller = FakeReminderCanceller()
        notifier = FakeSessionNotifier()
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun manager() = AccountManager(
        db = db,
        sessions = sessions,
        settings = activeStore,
        messages = MessageRepository(db),
        reminders = canceller,
        notifier = notifier,
    )

    private fun session(uid: String, name: String = "用户$uid") = SessionInfo(
        upstreamUid = uid,
        displayName = name,
        schoolFid = "1000",
        schoolName = "测试大学",
    )

    @Test
    fun fiveAccountsAllowedAndSixthRejected() = runBlocking {
        val manager = manager()
        repeat(5) { index ->
            val result = manager.addOrUpdate(session("u$index"), "cookie=u$index")
            assertTrue(result is AddAccountResult.Added)
        }
        val sixth = manager.addOrUpdate(session("u5"), "cookie=u5")
        assertEquals(AddAccountResult.LimitReached, sixth)
        assertEquals(5, db.accountDao().all().size)
        assertEquals(5, sessions.files.size)
    }

    @Test
    fun sameUpstreamIdentityReplacesInsteadOfDuplicating() = runBlocking {
        val manager = manager()
        val first = manager.addOrUpdate(session("u1", "旧名字"), "cookie=one") as AddAccountResult.Added
        val second = manager.addOrUpdate(session("u1", "新名字"), "cookie=two") as AddAccountResult.Added
        assertTrue(second.replaced)
        assertEquals(first.accountId, second.accountId)
        assertEquals(1, db.accountDao().all().size)
        assertEquals("新名字", db.accountDao().all().single().displayName)
        assertEquals(listOf("cookie=two"), sessions.files[first.accountId])
    }

    @Test
    fun coursesAndAcademicRowsAreScopedPerAccount() = runBlocking {
        db.courseDao().insertAll(
            listOf(
                CourseEntity("a1|101|c1", "a1", "101", "course", "课程A", cachedAt = 1),
                CourseEntity("a2|101|c1", "a2", "101", "course", "课程B", cachedAt = 2),
            ),
        )
        db.academicDao().insertAll(
            listOf(
                academic("a1|101|Assignment|hw1", "a1"),
                academic("a2|101|Assignment|hw1", "a2"),
            ),
        )

        val a1Courses = db.courseDao().forAccount("a1")
        val a2Courses = db.courseDao().forAccount("a2")
        assertEquals(listOf("课程A"), a1Courses.map { it.name })
        assertEquals(listOf("课程B"), a2Courses.map { it.name })
        assertEquals(1, db.academicDao().observeForAccount("a1").first().size)
        assertEquals(1, db.academicDao().observeForAccount("a2").first().size)
    }

    @Test
    fun deleteCascadesEveryAccountScopedRow() = runBlocking {
        val manager = manager()
        val added = manager.addOrUpdate(session("u1"), "cookie=one") as AddAccountResult.Added
        val accountId = added.accountId
        db.courseDao().insertAll(listOf(CourseEntity("$accountId|101|c1", accountId, "101", "course", "课程", cachedAt = 1)))
        db.academicDao().insertAll(listOf(academic("$accountId|101|Assignment|hw1", accountId)))
        db.reminderDao().upsert(
            ReminderEntity("r1", accountId, "assignment:101:hw1", 10, 120, 20, 10, "作业", 1, "scheduled"),
        )
        db.statDao().insert(StatEventEntity("s1", accountId, "study_minutes", 5, 1, "dedupe1"))
        db.attendanceDao().insert(
            listOf(
                AttendanceEventEntity(
                    id = "e1",
                    accountId = accountId,
                    upstreamEventId = "event1",
                    fingerprint = "fp",
                    courseName = "课程",
                    title = "签到",
                    state = "Succeeded",
                    discoveredAt = 1,
                    expiresAt = null,
                ),
            ),
        )
        db.learningDao().insert(
            LearningTaskEntity(
                id = "t1", accountId = accountId, courseRemoteId = "101", courseName = "课程",
                remoteId = "job1", title = "任务", type = "Video", position = 0,
                state = "Paused", createdAt = 1, updatedAt = 1,
            ),
        )
        db.learningDao().insertRun(
            LearningRunEntity(
                id = "run1", taskId = "t1", accountId = accountId, courseName = "课程",
                title = "任务", type = "Video", state = "Paused", elapsedSeconds = 10,
                checkpointSeconds = 10, startedAt = 1, endedAt = 2, reason = null,
            ),
        )
        runCatching {
            db.messageDao().insert(
                app.coursepilot.database.MessageEntity(
                    id = "m1", deliveryKey = "d1", accountId = accountId, accountLabel = "用户u1",
                    type = "Session", title = "标题", body = "内容", createdAt = 1, read = false,
                ),
            )
        }

        manager.delete(accountId)

        assertEquals(0, db.accountDao().all().size)
        assertNull(sessions.files[accountId])
        assertTrue(db.courseDao().forAccount(accountId).isEmpty())
        assertTrue(db.academicDao().observeForAccount(accountId).first().isEmpty())
        assertTrue(db.reminderDao().all().isEmpty())
        assertTrue(db.messageDao().observeAll().first().isEmpty())
        assertTrue(db.learningDao().observeForAccount(accountId).first().isEmpty())
        assertTrue(db.learningDao().allRunsForBackup().isEmpty())
        assertNull(activeStore.state.value)
        assertEquals(listOf(accountId), canceller.cancelled)
    }

    @Test
    fun expiredSessionPausesOnlyThatAccount() = runBlocking {
        val manager = manager()
        val first = manager.addOrUpdate(session("u1", "甲"), "c1") as AddAccountResult.Added
        val second = manager.addOrUpdate(session("u2", "乙"), "c2") as AddAccountResult.Added

        manager.markExpired(first.accountId, "甲")

        val rows = db.accountDao().all().associateBy { it.id }
        assertEquals(SessionState.Expired.name, rows[first.accountId]?.sessionState)
        assertEquals(SessionState.Active.name, rows[second.accountId]?.sessionState)
        val message = db.messageDao().observeAll().first().single()
        assertEquals(first.accountId, message.accountId)
        assertEquals(listOf("甲"), notifier.expired)
    }

    @Test
    fun missingEncryptedSessionIsMarkedWithoutRequests() = runBlocking {
        val manager = manager()
        val added = manager.addOrUpdate(session("u1"), "cookie") as AddAccountResult.Added
        sessions.files.remove(added.accountId)

        manager.restoreMissingSessions()

        assertEquals(
            SessionState.Missing.name,
            db.accountDao().byId(added.accountId)?.sessionState,
        )
        assertNotNull(db.accountDao().byId(added.accountId))
    }

    @Test
    fun messageRetentionDropsOnlyRowsOlderThanNinetyDays() = runBlocking {
        val messages = MessageRepository(db)
        val now = System.currentTimeMillis()
        val day = 24L * 60L * 60L * 1000L
        messages.post("old", app.coursepilot.model.MessageType.Service, "旧消息", "已过期", createdAt = now - 91 * day)
        messages.post("fresh", app.coursepilot.model.MessageType.Service, "新消息", "保留", createdAt = now - 89 * day)

        messages.prune(now)

        assertEquals(
            listOf("新消息"),
            db.messageDao().observeAll().first().map { it.title },
        )
    }

    private fun academic(id: String, accountId: String) = AcademicItemEntity(
        id = id,
        accountId = accountId,
        courseRemoteId = "101",
        type = "Assignment",
        remoteId = "hw1",
        title = "作业",
        cachedAt = 1,
    )

    private class FakeSessions : SessionStore {
        val files = mutableMapOf<String, List<String>>()
        override suspend fun save(accountId: String, cookies: List<String>) {
            files[accountId] = cookies
        }

        override suspend fun load(accountId: String): List<String> = files[accountId].orEmpty()
        override suspend fun delete(accountId: String) {
            files.remove(accountId)
        }

        override suspend fun clearAll() {
            files.clear()
        }
    }

    private class FakeActiveAccountStore : ActiveAccountStore {
        val state = MutableStateFlow<String?>(null)
        override val activeAccountId: Flow<String?> = state
        override suspend fun setActiveAccountId(accountId: String?) {
            state.value = accountId
        }
    }

    private class FakeReminderCanceller : ReminderCanceller {
        val cancelled = mutableListOf<String>()
        override suspend fun cancelForAccount(accountId: String) {
            cancelled += accountId
        }
    }

    private class FakeSessionNotifier : SessionExpiryNotifier {
        val expired = mutableListOf<String>()
        override fun notifySessionExpired(displayName: String) {
            expired += displayName
        }
    }
}
