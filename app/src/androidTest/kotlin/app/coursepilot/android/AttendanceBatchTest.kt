package app.coursepilot.android

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.coursepilot.android.data.AccountManager
import app.coursepilot.android.data.ActiveAccountStore
import app.coursepilot.android.data.AppNotifier
import app.coursepilot.android.data.MessageRepository
import app.coursepilot.android.data.ReminderCanceller
import app.coursepilot.android.data.SessionExpiryNotifier
import app.coursepilot.android.data.attendance.AttendanceAccount
import app.coursepilot.android.data.attendance.AttendanceEngine
import app.coursepilot.android.data.attendance.AttendanceRepository
import app.coursepilot.android.data.attendance.AttendanceSource
import app.coursepilot.android.data.attendance.AttendanceSubmitResult
import app.coursepilot.android.data.attendance.AttendanceSubmitter
import app.coursepilot.android.data.attendance.AttendanceUpstreamStatus
import app.coursepilot.android.data.attendance.CourseRef
import app.coursepilot.android.data.attendance.DiscoveredAttendance
import app.coursepilot.database.AccountEntity
import app.coursepilot.database.CoursePilotDatabase
import app.coursepilot.model.AttendanceClaim
import app.coursepilot.model.AttendanceKind
import app.coursepilot.model.AttendancePayload
import app.coursepilot.model.AttendanceState
import app.coursepilot.model.OperationResult
import app.coursepilot.security.SessionStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AttendanceBatchTest {
    private lateinit var db: CoursePilotDatabase
    private lateinit var submitter: FakeSubmitter
    private lateinit var engine: AttendanceEngine
    private lateinit var repository: AttendanceRepository
    private val first = "batch-a1"
    private val second = "batch-a2"

    @Before
    fun setUp() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            CoursePilotDatabase::class.java,
        ).allowMainThreadQueries().build()
        val sessions = FakeSessions()
        listOf(first to "甲", second to "乙").forEachIndexed { index, (id, name) ->
            db.accountDao().upsert(
                AccountEntity(id, "1000", "u$index", name, "学校", "Active", index.toLong()),
            )
            sessions.files[id] = listOf("cookie-$id")
        }
        val accounts = AccountManager(
            db = db,
            sessions = sessions,
            settings = FakeActiveStore(),
            messages = MessageRepository(db),
            reminders = FakeCanceller(),
            notifier = FakeNotifier(),
        )
        submitter = FakeSubmitter()
        repository = AttendanceRepository(
            db = db,
            messages = MessageRepository(db),
            notifier = AppNotifier(ApplicationProvider.getApplicationContext()),
            submitter = submitter,
            sleep = { },
        )
        engine = AttendanceEngine(db, accounts, FakeSource(), submitter, repository)
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun batchSubmitsEveryLocalAccountAndCreatesScopedRows() = runBlocking {
        repository.ingest(
            listOf(
                DiscoveredAttendance(
                    accountId = first,
                    accountLabel = "甲",
                    upstreamId = "act-batch",
                    fingerprint = "fp-batch",
                    courseRemoteId = "c1",
                    classId = "class1",
                    courseName = "课程",
                    title = "课堂签到",
                    kind = AttendanceKind.Normal,
                    startedAt = System.currentTimeMillis(),
                    expiresAt = System.currentTimeMillis() + 3_600_000,
                ),
            ),
        )
        val source = repository.observeForAccount(first).first().single()

        val results = engine.batchSubmit(source.id, listOf(first, second), AttendancePayload.Normal)

        assertEquals(2, results.size)
        assertTrue(results.all { it.state == AttendanceState.Succeeded })
        assertEquals(2, submitter.calls.size)
        assertEquals(setOf(first, second), submitter.calls.map { it.accountId }.toSet())
        val all = repository.observeAll().first()
        assertEquals(2, all.size)
        assertTrue(all.all { it.state == AttendanceState.Succeeded })
    }

    @Test
    fun secondBatchOnCompletedSourceDoesNotReachUpstream() = runBlocking {
        repository.ingest(
            listOf(
                DiscoveredAttendance(
                    accountId = first,
                    accountLabel = "甲",
                    upstreamId = "act-twice",
                    fingerprint = "fp-twice",
                    courseRemoteId = "c1",
                    classId = "class1",
                    courseName = "课程",
                    title = "课堂签到",
                    kind = AttendanceKind.Normal,
                    startedAt = System.currentTimeMillis(),
                    expiresAt = System.currentTimeMillis() + 3_600_000,
                ),
            ),
        )
        val source = repository.observeForAccount(first).first().single()
        engine.batchSubmit(source.id, listOf(first, second), AttendancePayload.Normal)
        val callsAfterFirst = submitter.calls.size

        val again = engine.batchSubmit(source.id, listOf(first, second), AttendancePayload.Normal)

        assertEquals(1, again.size)
        assertTrue(again.single().message == "当前状态不可提交")
        assertEquals(callsAfterFirst, submitter.calls.size)
    }

    private class FakeSubmitter : AttendanceSubmitter {
        val calls = mutableListOf<AttendanceClaim>()
        override suspend fun submit(
            claim: AttendanceClaim,
            account: AttendanceAccount,
            cookieHeader: String,
        ): AttendanceSubmitResult {
            calls += claim
            return AttendanceSubmitResult.Signed
        }

        override suspend fun queryStatus(
            query: app.coursepilot.android.data.attendance.AttendanceStatusQuery,
            cookieHeader: String,
        ): AttendanceUpstreamStatus = AttendanceUpstreamStatus.Unknown

        override suspend fun loadLocationRequirement(
            target: app.coursepilot.android.data.attendance.AttendanceTarget,
            cookieHeader: String,
        ): OperationResult<app.coursepilot.android.data.attendance.LocationRequirement> =
            OperationResult.Failure(app.coursepilot.model.OperationError.Parse)
    }

    private class FakeSource : AttendanceSource {
        override suspend fun discover(
            accountId: String,
            accountLabel: String,
            cookieHeader: String,
            courses: List<CourseRef>,
        ): OperationResult<List<DiscoveredAttendance>> = OperationResult.Success(emptyList())
    }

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

    private class FakeActiveStore : ActiveAccountStore {
        private val state = MutableStateFlow<String?>(null)
        override val activeAccountId: Flow<String?> = state
        override suspend fun setActiveAccountId(accountId: String?) {
            state.value = accountId
        }
    }

    private class FakeCanceller : ReminderCanceller {
        override suspend fun cancelForAccount(accountId: String) = Unit
    }

    private class FakeNotifier : SessionExpiryNotifier {
        override fun notifySessionExpired(displayName: String) = Unit
    }
}
