package app.coursepilot.android.data

import androidx.room.withTransaction
import app.coursepilot.database.AccountEntity
import app.coursepilot.database.CoursePilotDatabase
import app.coursepilot.model.Account
import app.coursepilot.model.AccountPolicy
import app.coursepilot.model.MessageType
import app.coursepilot.model.SessionInfo
import app.coursepilot.model.SessionState
import app.coursepilot.security.SessionStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.util.UUID

class AccountManager(
    private val db: CoursePilotDatabase,
    private val sessions: SessionStore,
    private val settings: ActiveAccountStore,
    private val messages: MessageRepository,
    private val reminders: ReminderCanceller,
    private val notifier: SessionExpiryNotifier,
) {
    val accounts: Flow<List<Account>> = db.accountDao().observeAll().map { rows ->
        rows.map { it.toModel() }
    }

    val activeAccountId: Flow<String?> = settings.activeAccountId

    val activeAccount: Flow<Account?> = settings.activeAccountId.flatMapLatest { id ->
        if (id == null) flowOf(null) else db.accountDao().observeById(id).map { it?.toModel() }
    }

    /**
     * Adds or refreshes an account from a validated login. The encrypted
     * session is stored per account; cookies never enter Room.
     */
    suspend fun addOrUpdate(session: SessionInfo, cookieHeader: String): AddAccountResult {
        if (cookieHeader.isBlank()) return AddAccountResult.Failed("没有读取到登录会话，请重新登录。")
        val schoolFid = session.schoolFid.orEmpty()
        val key = AccountPolicy.key(schoolFid, session.upstreamUid)
        val existing = db.accountDao().byKey(schoolFid, session.upstreamUid)
        val existingKeys = db.accountDao().all()
            .map { AccountPolicy.key(it.schoolFid, it.upstreamUid) }
            .toSet()
        val decision = AccountPolicy.decide(
            existingCount = existingKeys.size,
            existingKeys = existingKeys,
            candidateKey = key,
        )
        if (decision == AccountPolicy.Decision.LimitReached) {
            return AddAccountResult.LimitReached
        }
        val now = System.currentTimeMillis()
        val accountId = existing?.id ?: UUID.randomUUID().toString()
        sessions.save(accountId, listOf(cookieHeader))
        db.accountDao().upsert(
            AccountEntity(
                id = accountId,
                schoolFid = schoolFid,
                upstreamUid = session.upstreamUid,
                displayName = session.displayName,
                schoolName = session.schoolName.orEmpty(),
                sessionState = SessionState.Active.name,
                createdAt = existing?.createdAt ?: now,
                lastValidatedAt = now,
            ),
        )
        settings.setActiveAccountId(accountId)
        return AddAccountResult.Added(accountId, replaced = existing != null)
    }

    suspend fun switchTo(accountId: String) {
        settings.setActiveAccountId(accountId)
    }

    suspend fun accountsSnapshot(): List<AccountEntity> = db.accountDao().all()

    suspend fun cookieFor(accountId: String): String? =
        runCatching { sessions.load(accountId).firstOrNull() }.getOrNull()?.takeIf { it.isNotBlank() }

    /** M4 stored one unnamed session; adopt it before the first M5 launch. */
    suspend fun legacyCookie(): String? =
        runCatching { sessions.load(LEGACY_ACCOUNT_KEY).firstOrNull() }.getOrNull()?.takeIf { it.isNotBlank() }

    suspend fun clearLegacySession() {
        runCatching { sessions.delete(LEGACY_ACCOUNT_KEY) }
    }

    suspend fun markValidated(accountId: String) {
        db.accountDao().updateSession(accountId, SessionState.Active.name, System.currentTimeMillis())
    }

    /** Only the affected account is paused; other sessions remain usable. */
    suspend fun markExpired(accountId: String, displayName: String) {
        db.accountDao().updateSession(accountId, SessionState.Expired.name, System.currentTimeMillis())
        val delivered = messages.post(
            deliveryKey = "session-expired:$accountId:${System.currentTimeMillis() / DAY_MS}",
            type = MessageType.Session,
            title = "登录已失效",
            body = "“$displayName”需要重新登录。其他账号不受影响。",
            accountId = accountId,
            accountLabel = displayName,
        )
        if (delivered) notifier.notifySessionExpired(displayName)
    }

    suspend fun markMissing(accountId: String) {
        db.accountDao().updateSession(accountId, SessionState.Missing.name, null)
    }

    /**
     * Removes everything scoped to the account: encrypted session, cached
     * courses and academic rows, messages, statistics, and alarms.
     */
    suspend fun delete(accountId: String) {
        reminders.cancelForAccount(accountId)
        sessions.delete(accountId)
        db.withTransaction {
            db.academicDao().deleteForAccount(accountId)
            db.courseDao().deleteForAccount(accountId)
            db.messageDao().deleteForAccount(accountId)
            db.reminderDao().deleteForAccount(accountId)
            db.statDao().deleteForAccount(accountId)
            db.attendanceDao().deleteForAccount(accountId)
            db.learningDao().deleteForAccount(accountId)
            db.learningDao().deleteRunsForAccount(accountId)
            if (db.learningDao().running() == null) {
                db.learningDao().clearLock(System.currentTimeMillis())
            }
            db.accountDao().delete(accountId)
        }
        if (settingsActiveId() == accountId) {
            settings.setActiveAccountId(null)
        }
    }

    suspend fun ensureActiveAccount(): String? {
        val active = settingsActiveId()
        if (active != null && db.accountDao().byId(active) != null) return active
        val first = db.accountDao().all().firstOrNull()
        settings.setActiveAccountId(first?.id)
        return first?.id
    }

    suspend fun restoreMissingSessions() {
        db.accountDao().all().forEach { account ->
            val cookie = cookieFor(account.id)
            if (cookie == null && account.sessionState != SessionState.Missing.name) {
                markMissing(account.id)
            }
        }
    }

    private suspend fun settingsActiveId(): String? = settings.activeAccountId.first()

    private companion object {
        const val DAY_MS = 24L * 60L * 60L * 1000L
        const val LEGACY_ACCOUNT_KEY = "active"
    }
}

sealed interface AddAccountResult {
    data class Added(val accountId: String, val replaced: Boolean) : AddAccountResult
    data object LimitReached : AddAccountResult
    data class Failed(val message: String) : AddAccountResult
}
