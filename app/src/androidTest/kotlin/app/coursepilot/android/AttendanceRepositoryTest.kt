package app.coursepilot.android

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.coursepilot.android.data.AppNotifier
import app.coursepilot.android.data.MessageRepository
import app.coursepilot.android.data.attendance.AttendanceAccount
import app.coursepilot.android.data.attendance.AttendanceRepository
import app.coursepilot.android.data.attendance.AttendanceSubmitResult
import app.coursepilot.android.data.attendance.AttendanceSubmitter
import app.coursepilot.android.data.attendance.AttendanceUpstreamStatus
import app.coursepilot.android.data.attendance.ConfirmOutcome
import app.coursepilot.android.data.attendance.DiscoveredAttendance
import app.coursepilot.android.data.attendance.UnknownResolution
import app.coursepilot.android.data.attendance.state
import app.coursepilot.database.AccountEntity
import app.coursepilot.database.CoursePilotDatabase
import app.coursepilot.model.AttendanceClaim
import app.coursepilot.model.AttendanceKind
import app.coursepilot.model.AttendancePayload
import app.coursepilot.model.AttendanceState
import java.io.File
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AttendanceRepositoryTest {
    private lateinit var db: CoursePilotDatabase
    private lateinit var submitter: FakeSubmitter
    private lateinit var repository: AttendanceRepository
    private val accountId = "attendance-account"
    private val otherAccountId = "other-account"
    private val now = 1_700_000_000_000L
    private val hour = 60L * 60L * 1000L

    @Before
    fun setUp() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            CoursePilotDatabase::class.java,
        ).allowMainThreadQueries().build()
        db.accountDao().upsert(
            AccountEntity(accountId, "1000", "u1", "甲", "学校", "Active", 1),
        )
        db.accountDao().upsert(
            AccountEntity(otherAccountId, "1000", "u2", "乙", "学校", "Active", 2),
        )
        submitter = FakeSubmitter()
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        repository = AttendanceRepository(
            db = db,
            messages = MessageRepository(db),
            notifier = AppNotifier(context),
            submitter = submitter,
            sleep = { },
        )
    }

    @After
    fun tearDown() = db.close()

    private suspend fun discovered(
        id: String = "act1",
        kind: AttendanceKind = AttendanceKind.Normal,
        expiresAt: Long? = now + hour,
        account: String = accountId,
    ): app.coursepilot.model.AttendanceEvent {
        repository.ingest(
            listOf(
                DiscoveredAttendance(
                    accountId = account,
                    accountLabel = "甲",
                    upstreamId = id,
                    fingerprint = "fp-$account-$id",
                    courseRemoteId = "c1",
                    classId = "class1",
                    courseName = "课程",
                    title = "课堂签到",
                    kind = kind,
                    startedAt = now,
                    expiresAt = expiresAt,
                ),
            ),
            now = now,
        )
        return repository.observeAll().first().first()
    }

    private fun claimOf(outcome: ConfirmOutcome): AttendanceClaim =
        (outcome as ConfirmOutcome.Confirmed).claim

    @Test
    fun crossAccountConfirmationIsRejected() = runBlocking {
        val event = discovered()
        val outcome = repository.confirm(
            event.id,
            otherAccountId,
            AttendancePayload.Normal,
            now,
        )
        assertTrue(outcome is ConfirmOutcome.Rejected)
        assertEquals(
            AttendanceState.Discovered,
            db.attendanceDao().byId(event.id)?.state(),
        )
    }

    @Test
    fun doubleConfirmationCreatesExactlyOneClaim() = runBlocking {
        val event = discovered()
        val outcomes = coroutineScope {
            listOf(
                async { repository.confirm(event.id, accountId, AttendancePayload.Normal, now) },
                async { repository.confirm(event.id, accountId, AttendancePayload.Normal, now) },
            ).awaitAll()
        }
        assertEquals(1, outcomes.count { it is ConfirmOutcome.Confirmed })
        assertEquals(1, outcomes.count { it is ConfirmOutcome.Rejected })
        assertEquals(AttendanceState.Submitting, db.attendanceDao().byId(event.id)?.state())
    }

    @Test
    fun executingTwiceReachesUpstreamOnce() = runBlocking {
        val claim = claimOf(
            repository.confirm(discovered().id, accountId, AttendancePayload.Normal, now),
        )
        val account = AttendanceAccount(accountId, "u1", "1000", "甲")
        val first = repository.execute(claim, account, "cookie", now)
        val second = repository.execute(claim, account, "cookie", now)
        assertEquals(AttendanceState.Succeeded, first?.state)
        assertEquals(AttendanceState.Succeeded, second?.state)
        assertEquals(1, submitter.calls.size)
    }

    @Test
    fun ambiguousResultBecomesUnknownAndIsNeverAutoRetried() = runBlocking {
        submitter.result = AttendanceSubmitResult.Ambiguous
        val claim = claimOf(
            repository.confirm(discovered().id, accountId, AttendancePayload.Normal, now),
        )
        val account = AttendanceAccount(accountId, "u1", "1000", "甲")
        val first = repository.execute(claim, account, "cookie", now)
        assertEquals(AttendanceState.Unknown, first?.state)
        repository.execute(claim, account, "cookie", now)
        assertEquals(1, submitter.calls.size)
    }

    @Test
    fun expiredEventCannotBeClaimed() = runBlocking {
        val event = discovered(expiresAt = now - 1)
        val outcome = repository.confirm(event.id, accountId, AttendancePayload.Normal, now)
        assertTrue(outcome is ConfirmOutcome.Rejected)
    }

    @Test
    fun failedEventCanBeConfirmedAgainBeforeExpiry() = runBlocking {
        submitter.result = AttendanceSubmitResult.Rejected("签到码错误")
        val event = discovered()
        val account = AttendanceAccount(accountId, "u1", "1000", "甲")
        val first = claimOf(repository.confirm(event.id, accountId, AttendancePayload.Normal, now))
        repository.execute(first, account, "cookie", now)
        assertEquals(AttendanceState.Failed, db.attendanceDao().byId(event.id)?.state())

        submitter.result = AttendanceSubmitResult.Signed
        val retried = repository.confirm(event.id, accountId, AttendancePayload.Normal, now)
        assertTrue(retried is ConfirmOutcome.Confirmed)
        assertEquals(2, (retried as ConfirmOutcome.Confirmed).claim.attempt)
    }

    @Test
    fun unknownResolutionStopsAfterThreeQueriesAndCanBeReopenedManually() = runBlocking {
        submitter.result = AttendanceSubmitResult.Ambiguous
        val event = discovered()
        val claim = claimOf(repository.confirm(event.id, accountId, AttendancePayload.Normal, now))
        repository.execute(claim, AttendanceAccount(accountId, "u1", "1000", "甲"), "cookie", now)
        submitter.status = AttendanceUpstreamStatus.Unknown

        val first = repository.resolveUnknown(event.id, accountId, "cookie")
        assertTrue(first is UnknownResolution.StillUnknown)
        assertEquals(3, submitter.statusQueries)
        assertEquals(3, (first as UnknownResolution.StillUnknown).attempts)

        val fourth = repository.resolveUnknown(event.id, accountId, "cookie")
        assertTrue(fourth is UnknownResolution.StillUnknown)
        assertEquals("no fourth query", 3, submitter.statusQueries)

        assertTrue(repository.reopenAfterManualCheck(event.id, accountId))
        assertEquals(
            AttendanceState.AwaitingConfirmation,
            db.attendanceDao().byId(event.id)?.state(),
        )
        val reclaimed = repository.confirm(event.id, accountId, AttendancePayload.Normal, now)
        assertTrue(reclaimed is ConfirmOutcome.Confirmed)
    }

    @Test
    fun photoFileIsDeletedAfterSubmission() = runBlocking {
        val file = File.createTempFile("attendance-test", ".jpg")
        file.writeText("jpeg")
        val event = discovered(kind = AttendanceKind.Photo)
        val claim = claimOf(
            repository.confirm(event.id, accountId, AttendancePayload.Photo(file.absolutePath), now),
        )
        repository.execute(claim, AttendanceAccount(accountId, "u1", "1000", "甲"), "cookie", now)
        assertFalse(file.exists())
    }

    @Test
    fun repeatedDiscoveryKeepsOneRowAndOnePendingMessage() = runBlocking {
        val event = discovered()
        discovered()
        assertEquals(1, repository.observeForAccount(accountId).first().size)
        val messages = MessageRepository(db).observeAll().first()
            .filter { it.accountId == accountId && it.title.startsWith("收到签到") }
        assertEquals(1, messages.size)
        assertEquals(event.id, repository.observeForAccount(accountId).first().single().id)
    }

    @Test
    fun cloningForAnotherLocalAccountKeepsSourceUntouched() = runBlocking {
        val source = discovered()
        val clone = repository.ensureEventForAccount(source, otherAccountId, "乙")
        assertTrue(clone != null)
        assertEquals(otherAccountId, clone!!.accountId)
        assertEquals(AttendanceState.Discovered, clone.state)
        assertEquals(source.upstreamEventId, clone.upstreamEventId)
        assertEquals(source.fingerprint, clone.fingerprint)
        assertEquals(AttendanceState.Discovered, repository.observeForAccount(accountId).first().single().state)
        val again = repository.ensureEventForAccount(source, otherAccountId, "乙")
        assertEquals(clone.id, again?.id)
        assertEquals(1, repository.observeForAccount(otherAccountId).first().size)
    }

    @Test
    fun accountScopedQueriesDoNotLeakEvents() = runBlocking {
        discovered(id = "a1", account = accountId)
        discovered(id = "a2", account = otherAccountId)
        val first = repository.observeForAccount(accountId).first()
        val second = repository.observeForAccount(otherAccountId).first()
        assertEquals(listOf("a1"), first.map { it.upstreamEventId })
        assertEquals(listOf("a2"), second.map { it.upstreamEventId })
    }

    private class FakeSubmitter : AttendanceSubmitter {
        var result: AttendanceSubmitResult = AttendanceSubmitResult.Signed
        var status: AttendanceUpstreamStatus = AttendanceUpstreamStatus.Unknown
        var statusQueries = 0
        val calls = mutableListOf<AttendanceClaim>()
        override suspend fun submit(
            claim: AttendanceClaim,
            account: AttendanceAccount,
            cookieHeader: String,
        ): AttendanceSubmitResult {
            calls += claim
            return result
        }

        override suspend fun loadLocationRequirement(
            target: app.coursepilot.android.data.attendance.AttendanceTarget,
            cookieHeader: String,
        ): app.coursepilot.model.OperationResult<app.coursepilot.android.data.attendance.LocationRequirement> =
            app.coursepilot.model.OperationResult.Failure(app.coursepilot.model.OperationError.Parse)

        override suspend fun queryStatus(
            query: app.coursepilot.android.data.attendance.AttendanceStatusQuery,
            cookieHeader: String,
        ): AttendanceUpstreamStatus {
            statusQueries++
            return status
        }
    }
}
