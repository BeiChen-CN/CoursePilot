package app.coursepilot.android.data

import android.content.Context
import app.coursepilot.android.data.attendance.AttendanceEngine
import app.coursepilot.android.data.attendance.AttendanceRepository
import app.coursepilot.android.data.attendance.ChaoxingAttendanceAdapter
import app.coursepilot.android.data.attendance.ChaoxingAttendanceSubmitter
import app.coursepilot.android.data.learning.ChaoxingLearningSource
import app.coursepilot.android.data.learning.LearningRepository
import app.coursepilot.android.data.learning.LearningRunner
import app.coursepilot.chaoxing.ChaoxingSessionValidator
import app.coursepilot.database.CoursePilotDatabase
import app.coursepilot.security.EncryptedSessionStore
import app.coursepilot.security.KeystoreCipher
import java.io.File

/**
 * Process-wide dependency graph. A plain singleton keeps the app testable
 * without a service locator framework and matches the single-process design.
 */
class AppGraph private constructor(context: Context) {
    private val appContext = context.applicationContext

    val database: CoursePilotDatabase by lazy { DatabaseProvider.get(appContext) }
    val settings: SettingsRepository by lazy { SettingsRepository(appContext) }
    val notifier: AppNotifier by lazy { AppNotifier(appContext) }
    val messages: MessageRepository by lazy { MessageRepository(database) }
    val stats: StatsRepository by lazy { StatsRepository(database) }
    val reminders: ReminderScheduler by lazy {
        ReminderScheduler(appContext, database, messages, notifier, settings)
    }
    val sessionStore by lazy {
        EncryptedSessionStore(File(appContext.filesDir, "sessions"), KeystoreCipher())
    }
    val accounts: AccountManager by lazy {
        AccountManager(
            db = database,
            sessions = sessionStore,
            settings = settings,
            messages = messages,
            reminders = reminders,
            notifier = notifier,
        )
    }
    val courses: CourseRepository by lazy { CourseRepository(database) }
    val validator: ChaoxingSessionValidator by lazy { ChaoxingSessionValidator() }

    val attendanceSubmitter by lazy { ChaoxingAttendanceSubmitter(context = appContext) }
    val attendanceSource by lazy { ChaoxingAttendanceAdapter() }
    val attendanceRepository by lazy {
        AttendanceRepository(database, messages, notifier, attendanceSubmitter)
    }
    val attendance by lazy {
        AttendanceEngine(database, accounts, attendanceSource, attendanceSubmitter, attendanceRepository)
    }

    val learningSource by lazy { ChaoxingLearningSource() }
    val learningRepository by lazy { LearningRepository(database) }
    val learningRunner by lazy {
        LearningRunner(appContext, database, learningRepository, learningSource, accounts, settings, stats)
    }

    val backupRepository by lazy {
        BackupRepository(database, settings, sessionStore, reminders)
    }

    val academicRepository by lazy {
        AcademicRepository(database, reminders)
    }

    companion object {
        @Volatile
        private var instance: AppGraph? = null

        fun init(context: Context) {
            if (instance == null) {
                synchronized(this) {
                    if (instance == null) instance = AppGraph(context)
                }
            }
        }

        fun get(context: Context): AppGraph {
            init(context)
            return instance!!
        }

        fun scheduler(context: Context): ReminderScheduler = get(context).reminders
    }
}
