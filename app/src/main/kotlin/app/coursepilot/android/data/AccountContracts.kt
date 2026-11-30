package app.coursepilot.android.data

import app.coursepilot.model.Account
import kotlinx.coroutines.flow.Flow

/** Storage for the currently selected account, independent of the UI settings model. */
interface ActiveAccountStore {
    val activeAccountId: Flow<String?>
    suspend fun setActiveAccountId(accountId: String?)
}

interface SessionExpiryNotifier {
    fun notifySessionExpired(displayName: String)
}

interface ReminderCanceller {
    suspend fun cancelForAccount(accountId: String)
}
