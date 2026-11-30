package app.coursepilot.android.data

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import app.coursepilot.android.ui.AppSettings
import app.coursepilot.android.ui.BarStyle
import app.coursepilot.android.ui.MotionLevel
import app.coursepilot.android.ui.NotificationSettings
import app.coursepilot.android.ui.AutomationSettings
import app.coursepilot.android.ui.ThemeMode
import app.coursepilot.design.GlassStyle
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.io.File

class SettingsRepository(context: Context) : SettingsStore {
    private val store = obtainStore(context.applicationContext)

    override val activeAccountId: Flow<String?> = store.data.map { it[ACTIVE_ACCOUNT] }

    override suspend fun setActiveAccountId(accountId: String?) {
        store.edit { prefs ->
            if (accountId == null) prefs.remove(ACTIVE_ACCOUNT) else prefs[ACTIVE_ACCOUNT] = accountId
        }
    }

    override val settings: Flow<AppSettings> = store.data.map { prefs ->
        AppSettings(
            themeMode = prefs[THEME]?.let { name ->
                ThemeMode.entries.firstOrNull { it.name == name }
            } ?: ThemeMode.System,
            accentColor = prefs[ACCENT]?.let { Color(it) },
            glassStyle = prefs[GLASS]?.let { name ->
                GlassStyle.entries.firstOrNull { it.name == name }
            } ?: GlassStyle.Liquid,
            motion = prefs[MOTION]?.let { name ->
                MotionLevel.entries.firstOrNull { it.name == name }
            } ?: MotionLevel.Balanced,
            barStyle = prefs[BAR_STYLE]?.let { name ->
                BarStyle.entries.firstOrNull { it.name == name }
            } ?: BarStyle.Floating,
            useDynamicColor = prefs[DYNAMIC_COLOR] ?: false,
            appLockEnabled = prefs[APP_LOCK] ?: false,
            notifications = NotificationSettings(
                attendance = prefs[NOTIFY_ATTENDANCE] ?: true,
                deadlines = prefs[NOTIFY_DEADLINES] ?: true,
                study = prefs[NOTIFY_STUDY] ?: true,
                services = prefs[NOTIFY_SERVICES] ?: true,
                session = prefs[NOTIFY_SESSION] ?: true,
                quietHours = prefs[QUIET_HOURS] ?: false,
                quietStartHour = (prefs[QUIET_START] ?: 23).coerceIn(0, 23),
                quietEndHour = (prefs[QUIET_END] ?: 7).coerceIn(0, 23),
                hideLockScreenContent = prefs[HIDE_LOCK_SCREEN] ?: true,
            ),
            automation = AutomationSettings(
                monitorRequested = prefs[MONITOR_REQUESTED] ?: false,
                wifiOnly = prefs[WIFI_ONLY] ?: true,
                stopWhenDone = prefs[STOP_WHEN_DONE] ?: true,
                minimumBattery = (prefs[MINIMUM_BATTERY] ?: 20).coerceIn(0, 100),
                startHour = (prefs[STUDY_START] ?: 0).coerceIn(0, 23),
                endHour = (prefs[STUDY_END] ?: 0).coerceIn(0, 23),
                speed = (prefs[STUDY_SPEED] ?: 10).coerceIn(10, 20) / 10f,
            ),
        )
    }

    override suspend fun update(settings: AppSettings) {
        store.edit { prefs ->
            prefs[THEME] = settings.themeMode.name
            val accent = settings.accentColor
            if (accent != null) {
                prefs[ACCENT] = accent.toArgb()
            } else {
                prefs.remove(ACCENT)
            }
            prefs[GLASS] = settings.glassStyle.name
            prefs[MOTION] = settings.motion.name
            prefs[BAR_STYLE] = settings.barStyle.name
            prefs[DYNAMIC_COLOR] = settings.useDynamicColor
            prefs[APP_LOCK] = settings.appLockEnabled
            with(settings.notifications) {
                prefs[NOTIFY_ATTENDANCE] = attendance
                prefs[NOTIFY_DEADLINES] = deadlines
                prefs[NOTIFY_STUDY] = study
                prefs[NOTIFY_SERVICES] = services
                prefs[NOTIFY_SESSION] = session
                prefs[QUIET_HOURS] = quietHours
                prefs[QUIET_START] = quietStartHour.coerceIn(0, 23)
                prefs[QUIET_END] = quietEndHour.coerceIn(0, 23)
                prefs[HIDE_LOCK_SCREEN] = hideLockScreenContent
            }
            with(settings.automation) {
                prefs[MONITOR_REQUESTED] = monitorRequested
                prefs[WIFI_ONLY] = wifiOnly
                prefs[STOP_WHEN_DONE] = stopWhenDone
                prefs[MINIMUM_BATTERY] = minimumBattery.coerceIn(0, 100)
                prefs[STUDY_START] = startHour.coerceIn(0, 23)
                prefs[STUDY_END] = endHour.coerceIn(0, 23)
                prefs[STUDY_SPEED] = (speed.coerceIn(1f, 2f) * 10).toInt()
            }
        }
    }

    private companion object {
        @Volatile
        private var sharedStore: DataStore<Preferences>? = null

        fun obtainStore(context: Context): DataStore<Preferences> = sharedStore ?: synchronized(this) {
            sharedStore ?: PreferenceDataStoreFactory.create(
                produceFile = { File(context.filesDir, "coursepilot_settings.preferences_pb") },
            ).also { sharedStore = it }
        }

        val ACTIVE_ACCOUNT = stringPreferencesKey("active_account_id")
        val THEME = stringPreferencesKey("theme_mode")
        val ACCENT = intPreferencesKey("accent_color")
        val GLASS = stringPreferencesKey("glass_style")
        val MOTION = stringPreferencesKey("motion")
        val BAR_STYLE = stringPreferencesKey("bar_style")
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        val APP_LOCK = booleanPreferencesKey("app_lock_enabled")
        val NOTIFY_ATTENDANCE = booleanPreferencesKey("notify_attendance")
        val NOTIFY_DEADLINES = booleanPreferencesKey("notify_deadlines")
        val NOTIFY_STUDY = booleanPreferencesKey("notify_study")
        val NOTIFY_SERVICES = booleanPreferencesKey("notify_services")
        val NOTIFY_SESSION = booleanPreferencesKey("notify_session")
        val QUIET_HOURS = booleanPreferencesKey("quiet_hours")
        val QUIET_START = intPreferencesKey("quiet_start_hour")
        val QUIET_END = intPreferencesKey("quiet_end_hour")
        val HIDE_LOCK_SCREEN = booleanPreferencesKey("hide_lock_screen_content")
        val MONITOR_REQUESTED = booleanPreferencesKey("monitor_requested")
        val WIFI_ONLY = booleanPreferencesKey("wifi_only")
        val STOP_WHEN_DONE = booleanPreferencesKey("stop_when_done")
        val MINIMUM_BATTERY = intPreferencesKey("minimum_battery")
        val STUDY_START = intPreferencesKey("study_start_hour")
        val STUDY_END = intPreferencesKey("study_end_hour")
        val STUDY_SPEED = intPreferencesKey("study_speed_tenths")
    }
}
