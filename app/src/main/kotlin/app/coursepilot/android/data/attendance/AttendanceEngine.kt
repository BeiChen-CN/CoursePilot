package app.coursepilot.android.data.attendance

import app.coursepilot.android.data.AccountManager
import app.coursepilot.database.AccountEntity
import app.coursepilot.database.CoursePilotDatabase
import app.coursepilot.model.AttendanceEvent
import app.coursepilot.model.AttendancePayload
import app.coursepilot.model.AttendanceState
import app.coursepilot.model.OperationError
import app.coursepilot.model.OperationResult
import app.coursepilot.model.SessionState

/**
 * Account-scoped discovery and submission orchestration. One account's failure
 * never aborts or mutates another account.
 */
class AttendanceEngine(
    private val db: CoursePilotDatabase,
    private val accounts: AccountManager,
    private val source: AttendanceSource,
    private val submitter: AttendanceSubmitter,
    private val repository: AttendanceRepository,
) {
    suspend fun checkAll(now: Long = System.currentTimeMillis()): AttendanceCheckSummary {
        var discovered = 0
        var error: String? = null
        db.accountDao().all()
            .filter { it.sessionState == SessionState.Active.name }
            .forEach { account ->
                when (val result = checkAccount(account, now)) {
                    is AccountCheck.Success -> discovered += result.discovered
                    is AccountCheck.Failure -> if (error == null) error = result.message
                }
            }
        return AttendanceCheckSummary(discovered, error)
    }

    suspend fun checkAccountById(accountId: String, now: Long = System.currentTimeMillis()): AccountCheck {
        val account = db.accountDao().byId(accountId) ?: return AccountCheck.Failure("账号不存在")
        if (account.sessionState != SessionState.Active.name) {
            return AccountCheck.Failure("该账号当前不可监控")
        }
        return checkAccount(account, now)
    }

    suspend fun checkAccount(account: AccountEntity, now: Long = System.currentTimeMillis()): AccountCheck {
        val cookie = accounts.cookieFor(account.id)
        if (cookie == null) {
            accounts.markMissing(account.id)
            return AccountCheck.Failure("该账号缺少登录会话")
        }
        val courses = db.courseDao().forAccount(account.id).map { row ->
            CourseRef(
                remoteId = row.remoteId,
                classId = row.classId.orEmpty(),
                name = row.name,
                teacher = row.teacher,
            )
        }.filter { it.classId.isNotBlank() }
        if (courses.isEmpty()) return AccountCheck.Success(0)
        return when (
            val result = source.discover(account.id, account.displayName, cookie, courses)
        ) {
            is OperationResult.Success -> AccountCheck.Success(repository.ingest(result.value, now))
            is OperationResult.Failure -> {
                if (result.error == OperationError.SessionExpired) {
                    accounts.markExpired(account.id, account.displayName)
                }
                AccountCheck.Failure(result.error.message)
            }
        }
    }

    suspend fun submit(
        eventId: String,
        accountId: String,
        payload: AttendancePayload,
    ): SubmitOutcome {
        // Resolve the account and session before claiming; otherwise a missing
        // session would leave the event stuck in Submitting.
        val account = db.accountDao().byId(accountId)
            ?: return SubmitOutcome.Rejected("账号不存在")
        val cookie = accounts.cookieFor(accountId)
            ?: return SubmitOutcome.Rejected("缺少登录会话，请重新登录")
        return when (val confirmed = repository.confirm(eventId, accountId, payload)) {
            is ConfirmOutcome.Rejected -> SubmitOutcome.Rejected(confirmed.reason)
            is ConfirmOutcome.Confirmed -> {
                val event = repository.execute(
                    claim = confirmed.claim,
                    account = AttendanceAccount(
                        accountId = account.id,
                        upstreamUid = account.upstreamUid,
                        schoolFid = account.schoolFid,
                        displayName = account.displayName,
                    ),
                    cookieHeader = cookie,
                )
                if (event == null) SubmitOutcome.Rejected("提交结果读取失败") else SubmitOutcome.Finished(event)
            }
        }
    }

    suspend fun resolveUnknown(eventId: String, accountId: String): UnknownResolution {
        val cookie = accounts.cookieFor(accountId)
            ?: return UnknownResolution.Rejected("缺少登录会话，请重新登录")
        return repository.resolveUnknown(eventId, accountId, cookie)
    }

    suspend fun reopenAfterManualCheck(eventId: String, accountId: String): Boolean =
        repository.reopenAfterManualCheck(eventId, accountId)

    suspend fun loadLocationRequirement(eventId: String): OperationResult<LocationRequirement> {
        val event = repository.byId(eventId)
            ?: return OperationResult.Failure(OperationError.Unknown("签到事件不存在"))
        val account = db.accountDao().byId(event.accountId)
            ?: return OperationResult.Failure(OperationError.Unknown("账号不存在"))
        val cookie = accounts.cookieFor(event.accountId)
            ?: return OperationResult.Failure(OperationError.SessionExpired)
        val activeId = event.upstreamEventId
            ?: return OperationResult.Failure(OperationError.Parse)
        return submitter.loadLocationRequirement(
            AttendanceTarget(
                courseRemoteId = event.courseRemoteId,
                classId = event.classId,
                activeId = activeId,
                account = AttendanceAccount(
                    accountId = account.id,
                    upstreamUid = account.upstreamUid,
                    schoolFid = account.schoolFid,
                    displayName = account.displayName,
                ),
            ),
            cookie,
        )
    }

    /**
     * Confirms one activity for several local accounts. The source account's
     * event is reused; other accounts get their own cloned row and claim. The
     * same payload is copied per account (photos get a separate file so the
     * first deletion cannot break the rest).
     */
    suspend fun batchSubmit(
        sourceEventId: String,
        accountIds: List<String>,
        payload: AttendancePayload,
    ): List<BatchAccountResult> {
        val source = repository.byId(sourceEventId) ?: return emptyList()
        if (source.state != AttendanceState.Discovered &&
            source.state != AttendanceState.AwaitingConfirmation
        ) {
            return listOf(
                BatchAccountResult(
                    source.accountId,
                    source.accountLabel.orEmpty(),
                    source.state,
                    "当前状态不可提交",
                ),
            )
        }
        val results = mutableListOf<BatchAccountResult>()
        val requested = accountIds.distinct()
        for (accountId in requested) {
            val account = db.accountDao().byId(accountId)
            if (account == null) {
                results += BatchAccountResult(accountId, accountId, AttendanceState.Failed, "账号不存在")
                continue
            }
            if (account.sessionState != SessionState.Active.name) {
                results += BatchAccountResult(
                    accountId,
                    account.displayName,
                    AttendanceState.Failed,
                    "登录会话不可用，需重新登录",
                )
                continue
            }
            val event = repository.ensureEventForAccount(source, accountId, account.displayName)
            if (event == null) {
                results += BatchAccountResult(
                    accountId,
                    account.displayName,
                    AttendanceState.Failed,
                    "无法创建本机签到记录",
                )
                continue
            }
            val perAccountPayload = payloadForAccount(payload, accountId)
            when (val outcome = submit(event.id, accountId, perAccountPayload)) {
                is SubmitOutcome.Finished -> results += BatchAccountResult(
                    accountId,
                    account.displayName,
                    outcome.event.state,
                    outcome.event.resultMessage,
                )
                is SubmitOutcome.Rejected -> results += BatchAccountResult(
                    accountId,
                    account.displayName,
                    AttendanceState.Failed,
                    outcome.reason,
                )
            }
        }
        if (payload is AttendancePayload.Photo) {
            runCatching { java.io.File(payload.path).delete() }
        }
        return results
    }

    private fun payloadForAccount(payload: AttendancePayload, accountId: String): AttendancePayload {
        if (payload !is AttendancePayload.Photo) return payload
        val source = java.io.File(payload.path)
        val copy = java.io.File.createTempFile("attendance_${accountId.take(6)}_", ".jpg")
        return runCatching {
            source.copyTo(copy, overwrite = true)
            AttendancePayload.Photo(copy.absolutePath)
        }.getOrElse { payload }
    }
}

sealed interface AccountCheck {
    data class Success(val discovered: Int) : AccountCheck
    data class Failure(val message: String) : AccountCheck
}

data class AttendanceCheckSummary(val discovered: Int, val error: String?)

sealed interface SubmitOutcome {
    data class Finished(val event: AttendanceEvent) : SubmitOutcome
    data class Rejected(val reason: String) : SubmitOutcome
}
