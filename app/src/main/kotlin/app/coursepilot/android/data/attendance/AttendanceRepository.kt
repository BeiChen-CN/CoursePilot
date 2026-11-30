package app.coursepilot.android.data.attendance

import app.coursepilot.android.data.AppNotifier
import app.coursepilot.android.data.MessageRepository
import app.coursepilot.database.AttendanceEventEntity
import app.coursepilot.database.CoursePilotDatabase
import app.coursepilot.model.AttendanceClaim
import app.coursepilot.model.AttendanceEvent
import app.coursepilot.model.AttendanceKind
import app.coursepilot.model.AttendancePayload
import app.coursepilot.model.AttendancePayloadRules
import app.coursepilot.model.AttendanceState
import app.coursepilot.model.AttendanceStateMachine
import app.coursepilot.model.MessageType
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

sealed interface ConfirmOutcome {
    data class Confirmed(val claim: AttendanceClaim) : ConfirmOutcome
    data class Rejected(val reason: String) : ConfirmOutcome
}

sealed interface UnknownResolution {
    data class Signed(val event: AttendanceEvent) : UnknownResolution
    data class NotSigned(val event: AttendanceEvent) : UnknownResolution
    data class StillUnknown(val event: AttendanceEvent, val attempts: Int) : UnknownResolution
    data class Rejected(val reason: String) : UnknownResolution
}

class AttendanceRepository(
    private val db: CoursePilotDatabase,
    private val messages: MessageRepository,
    private val notifier: AppNotifier,
    private val submitter: AttendanceSubmitter,
    private val sleep: suspend (Long) -> Unit = { delay(it) },
) {
    fun observeAll(): Flow<List<AttendanceEvent>> =
        db.attendanceDao().observeAll().map { rows -> rows.map { it.toModel() } }

    fun observeForAccount(accountId: String): Flow<List<AttendanceEvent>> =
        db.attendanceDao().observeForAccount(accountId).map { rows -> rows.map { it.toModel() } }

    suspend fun expireDue(now: Long = System.currentTimeMillis()): Int =
        db.attendanceDao().expireDue(now)

    /** A process death during Submitting can never be retried automatically. */
    suspend fun recoverInterrupted(): Int {
        val count = db.attendanceDao().recoverInterrupted()
        if (count > 0) {
            messages.post(
                deliveryKey = "attendance:interrupted:${System.currentTimeMillis() / 3_600_000L}",
                type = MessageType.Attendance,
                title = "有签到提交被中断",
                body = "应用在提交过程中被终止。结果未知，请在学习通确认后再处理。",
            )
        }
        return count
    }

    /**
     * Discovery is insert-only. A repeated scan hits the unique account+fingerprint
     * index and never resets an existing state.
     */
    suspend fun ingest(discovered: List<DiscoveredAttendance>, now: Long = System.currentTimeMillis()): Int {
        if (discovered.isEmpty()) return 0
        val rows = discovered.map { item ->
            val deliveryKey = "attendance:pending:${item.accountId}:${item.fingerprint}"
            AttendanceEventEntity(
                id = UUID.randomUUID().toString(),
                accountId = item.accountId,
                upstreamEventId = item.upstreamId,
                fingerprint = item.fingerprint,
                courseRemoteId = item.courseRemoteId,
                classId = item.classId,
                accountLabel = item.accountLabel,
                courseName = item.courseName,
                title = item.title,
                kind = item.kind.name,
                state = AttendanceState.Discovered.name,
                discoveredAt = now,
                expiresAt = item.expiresAt,
                deliveryKey = deliveryKey,
            )
        }
        val inserted = db.attendanceDao().insert(rows)
        var count = 0
        rows.forEachIndexed { index, row ->
            if (inserted.getOrNull(index) == -1L) return@forEachIndexed
            count++
            val event = row.toModel()
            val isSignOut = row.kind() == AttendanceKind.SignOut
            messages.post(
                deliveryKey = row.deliveryKey.orEmpty(),
                type = MessageType.Attendance,
                title = if (isSignOut) "签退提醒：${row.title}" else "收到签到：${row.title}",
                body = "${row.courseName} · ${row.accountLabel.orEmpty()}",
                accountId = row.accountId,
                accountLabel = row.accountLabel,
                createdAt = now,
            )
            notifier.notifyAttendancePending(event)
        }
        return count
    }

    /**
     * Claims an event after explicit user confirmation. A claim is the only
     * input accepted by [execute]; callers cannot submit without one.
     */
    suspend fun confirm(
        eventId: String,
        accountId: String,
        payload: AttendancePayload,
        now: Long = System.currentTimeMillis(),
    ): ConfirmOutcome {
        val row = db.attendanceDao().byId(eventId)
            ?: return ConfirmOutcome.Rejected("签到事件不存在")
        if (row.accountId != accountId) {
            return ConfirmOutcome.Rejected("该签到由其他账号收到，当前账号不能提交")
        }
        val state = row.state()
        if (state !in setOf(
                AttendanceState.Discovered,
                AttendanceState.AwaitingConfirmation,
                AttendanceState.Failed,
            )
        ) {
            return ConfirmOutcome.Rejected(
                when (state) {
                    AttendanceState.Submitting -> "正在提交，请勿重复操作"
                    AttendanceState.Succeeded -> "签到已成功"
                    AttendanceState.Expired -> "签到已过期"
                    AttendanceState.Unknown -> "请先回查上游状态"
                    else -> "当前状态不可提交"
                },
            )
        }
        val expiry = row.expiresAt
        if (expiry != null && expiry <= now) {
            db.attendanceDao().expireDue(now)
            return ConfirmOutcome.Rejected("签到已过期")
        }
        val ruleError = AttendancePayloadRules.validate(row.kind(), payload)
        if (ruleError != null) return ConfirmOutcome.Rejected(ruleError)
        val columns = payload.columns()
        val confirmationId = UUID.randomUUID().toString()
        val updated = db.attendanceDao().claim(
            id = eventId,
            accountId = accountId,
            confirmationId = confirmationId,
            now = now,
            latitude = columns.latitude,
            longitude = columns.longitude,
            accuracy = columns.accuracy,
            address = columns.address,
            photoPath = columns.photoPath,
            gesture = columns.gesture,
        )
        if (updated != 1) {
            val latest = db.attendanceDao().byId(eventId)
            val latestExpiry = latest?.expiresAt
            return ConfirmOutcome.Rejected(
                when {
                    latest == null -> "签到事件不存在"
                    latestExpiry != null && latestExpiry <= now -> "签到已过期"
                    latest.state() == AttendanceState.Submitting -> "正在提交，请勿重复操作"
                    else -> "当前状态不可提交"
                },
            )
        }
        return ConfirmOutcome.Confirmed(
            AttendanceClaim(
                eventId = row.id,
                accountId = row.accountId,
                confirmationId = confirmationId,
                attempt = row.attempt + 1,
                kind = row.kind(),
                payload = payload,
                upstreamEventId = row.upstreamEventId,
                fingerprint = row.fingerprint,
                courseRemoteId = row.courseRemoteId,
                classId = row.classId,
                title = row.title,
                expiresAt = row.expiresAt,
                submittedAt = now,
            ),
        )
    }

    /** Executes a confirmed claim exactly once, then writes a terminal state. */
    suspend fun execute(
        claim: AttendanceClaim,
        account: AttendanceAccount,
        cookieHeader: String,
        now: Long = System.currentTimeMillis(),
    ): AttendanceEvent? {
        // A claim is single-use. After completion, a retry or a restarted
        // process must never reach the network again.
        val current = db.attendanceDao().byId(claim.eventId) ?: return null
        if (current.state() != AttendanceState.Submitting || current.confirmationId != claim.confirmationId) {
            return current.toModel()
        }
        val result = runCatching { submitter.submit(claim, account, cookieHeader) }
            .getOrElse { AttendanceSubmitResult.Ambiguous }
        val photo = claim.payload as? AttendancePayload.Photo
        if (photo != null) {
            runCatching { java.io.File(photo.path).delete() }
        }
        when (result) {
            AttendanceSubmitResult.Signed -> complete(
                claim,
                AttendanceState.Succeeded,
                "签到成功",
                now,
            )
            AttendanceSubmitResult.Expired -> complete(
                claim,
                AttendanceState.Expired,
                "上游返回活动已过期",
                now,
            )
            is AttendanceSubmitResult.Rejected -> complete(
                claim,
                AttendanceState.Failed,
                result.message,
                now,
            )
            AttendanceSubmitResult.Ambiguous -> {
                db.attendanceDao().markUnknown(
                    id = claim.eventId,
                    confirmationId = claim.confirmationId,
                    message = "提交结果未知。上游未提供签到状态查询接口，请在学习通确认。",
                )
            }
        }
        val event = db.attendanceDao().byId(claim.eventId) ?: return null
        val model = event.toModel()
        messages.post(
            deliveryKey = "attendance:result:${event.id}:${event.attempt}",
            type = MessageType.Attendance,
            title = when (event.state()) {
                AttendanceState.Succeeded -> "签到成功：${event.title}"
                AttendanceState.Failed -> "签到失败：${event.title}"
                else -> "签到结果未知：${event.title}"
            },
            body = event.resultMessage ?: event.courseName,
            accountId = event.accountId,
            accountLabel = event.accountLabel,
        )
        notifier.notifyAttendanceResult(model)
        return model
    }

    private suspend fun complete(
        claim: AttendanceClaim,
        state: AttendanceState,
        message: String,
        now: Long,
    ) {
        if (!AttendanceStateMachine.canTransition(AttendanceState.Submitting, state)) return
        db.attendanceDao().complete(
            id = claim.eventId,
            confirmationId = claim.confirmationId,
            state = state.name,
            message = message,
            now = now,
        )
    }

    /**
     * Upstream has no personal status endpoint. We still honour the three-attempt
     * cap: each attempt records a failure and the event stays Unknown, which can
     * only be reopened by an explicit user assertion after checking the official app.
     */
    suspend fun resolveUnknown(
        eventId: String,
        accountId: String,
        cookieHeader: String,
    ): UnknownResolution {
        val row = db.attendanceDao().byId(eventId)
            ?: return UnknownResolution.Rejected("签到事件不存在")
        if (row.accountId != accountId) {
            return UnknownResolution.Rejected("该签到由其他账号收到")
        }
        if (row.state() != AttendanceState.Unknown) {
            return UnknownResolution.Rejected("当前不是结果未知状态")
        }
        val accountRow = db.accountDao().byId(accountId)
            ?: return UnknownResolution.Rejected("账号不存在")
        val query = AttendanceStatusQuery(
            eventId = row.id,
            upstreamId = row.upstreamEventId,
            courseRemoteId = row.courseRemoteId,
            classId = row.classId,
            account = AttendanceAccount(
                accountId = accountRow.id,
                upstreamUid = accountRow.upstreamUid,
                schoolFid = accountRow.schoolFid,
                displayName = accountRow.displayName,
            ),
        )
        var attempts = row.requeryAttempts
        while (attempts < MAX_REQUERY_ATTEMPTS) {
            when (submitter.queryStatus(query, cookieHeader)) {
                AttendanceUpstreamStatus.Signed -> {
                    db.attendanceDao().resolveUnknown(
                        eventId,
                        AttendanceState.Succeeded.name,
                        "回查确认已签到",
                    )
                    return db.attendanceDao().byId(eventId)?.toModel()
                        ?.let { UnknownResolution.Signed(it) }
                        ?: UnknownResolution.Rejected("签到事件读取失败")
                }
                AttendanceUpstreamStatus.NotSigned -> {
                    db.attendanceDao().resolveUnknown(
                        eventId,
                        AttendanceState.AwaitingConfirmation.name,
                        "回查确认未签到，请重新确认",
                    )
                    return db.attendanceDao().byId(eventId)?.toModel()
                        ?.let { UnknownResolution.NotSigned(it) }
                        ?: UnknownResolution.Rejected("签到事件读取失败")
                }
                AttendanceUpstreamStatus.Unknown -> {
                    db.attendanceDao().recordRequeryFailure(
                        eventId,
                        "无法查询签到状态，请在学习通确认",
                    )
                    attempts++
                    if (attempts < MAX_REQUERY_ATTEMPTS) {
                        sleep(REQUERY_DELAYS[attempts - 1])
                    }
                }
            }
        }
        val latest = db.attendanceDao().byId(eventId)?.toModel()
            ?: return UnknownResolution.Rejected("签到事件读取失败")
        return UnknownResolution.StillUnknown(latest, attempts)
    }

    /**
     * Only used after the user explicitly checked the official app and states
     * that the event was not signed. It reopens confirmation; it never submits.
     */
    suspend fun reopenAfterManualCheck(eventId: String, accountId: String): Boolean {
        val row = db.attendanceDao().byId(eventId) ?: return false
        if (row.accountId != accountId || row.state() != AttendanceState.Unknown) return false
        return db.attendanceDao().resolveUnknown(
            eventId,
            AttendanceState.AwaitingConfirmation.name,
            "你已确认官方页面未签到，可重新提交",
        ) == 1
    }

    suspend fun byId(eventId: String): AttendanceEvent? =
        db.attendanceDao().byId(eventId)?.toModel()

    /**
     * One-click dorm signing: another local account uses the same activity.
     * A cloned row is account-scoped and starts at Discovered; it is created
     * only for an account that has no row for this activity yet.
     */
    suspend fun ensureEventForAccount(
        source: AttendanceEvent,
        accountId: String,
        accountLabel: String,
        now: Long = System.currentTimeMillis(),
    ): AttendanceEvent? {
        if (accountId == source.accountId) return source
        val upstreamId = source.upstreamEventId
        val existing = if (upstreamId != null) {
            db.attendanceDao().byUpstream(accountId, upstreamId)
        } else {
            db.attendanceDao().byFingerprint(accountId, source.fingerprint)
        }
        if (existing != null) return existing.toModel()
        val row = AttendanceEventEntity(
            id = UUID.randomUUID().toString(),
            accountId = accountId,
            upstreamEventId = source.upstreamEventId,
            fingerprint = source.fingerprint,
            courseRemoteId = source.courseRemoteId,
            classId = source.classId,
            accountLabel = accountLabel,
            courseName = source.courseName,
            title = source.title,
            kind = source.kind.name,
            state = AttendanceState.Discovered.name,
            discoveredAt = now,
            expiresAt = source.expiresAt,
            deliveryKey = null,
        )
        val inserted = db.attendanceDao().insert(listOf(row))
        if (inserted.firstOrNull() == -1L) {
            return db.attendanceDao().byId(row.id)?.toModel()
        }
        return row.toModel()
    }

    companion object {
        const val MAX_REQUERY_ATTEMPTS = 3
        val REQUERY_DELAYS = listOf(5_000L, 15_000L, 45_000L)
    }
}
