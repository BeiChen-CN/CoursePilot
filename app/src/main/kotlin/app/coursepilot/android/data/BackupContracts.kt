package app.coursepilot.android.data

import app.coursepilot.android.ui.AppSettings
import kotlinx.coroutines.flow.Flow

interface SettingsStore : ActiveAccountStore {
    val settings: Flow<AppSettings>
    suspend fun update(settings: AppSettings)
}

interface ReminderMaintenance {
    suspend fun cancelAll()
    suspend fun rebuildAll()
}
