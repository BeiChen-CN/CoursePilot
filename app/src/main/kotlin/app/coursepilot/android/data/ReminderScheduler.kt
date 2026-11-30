package app.coursepilot.android.data

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.room.withTransaction
import app.coursepilot.database.CoursePilotDatabase
import app.coursepilot.database.ReminderEntity
import app.coursepilot.model.AcademicItemType
import app.coursepilot.model.PlannedReminder
import app.coursepilot.model.ReminderPlanner
import app.coursepilot.model.ReminderState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/**
 * Owns AlarmManager identities. Rebuilding is idempotent: entries are keyed by
 * `itemKey + dueVersion + offsetMinutes` and old versions are cancelled first.
 */
class ReminderScheduler(
    private val context: Context,
    private val db: CoursePilotDatabase,
    private val messages: MessageRepository,
    private val notifier: AppNotifier,
    private val settings: SettingsRepository,
) : ReminderCanceller, ReminderMaintenance {
    private val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    val observePendingCount: Flow<Int> = db.reminderDao().observeAll().map { rows ->
        val now = System.currentTimeMillis()
        rows.count { it.state == ReminderState.Scheduled.value && it.triggerAt > now }
    }

    fun canScheduleExact(): Boolean =
        Build.VERSION.SDK_INT < 31 || alarmManager.canScheduleExactAlarms()

    /**
     * Reconciles all due items against stored reminders. Called on app start,
     * boot, time/timezone changes, and package replacement.
     */
    override suspend fun rebuildAll() = rebuildAllAt(System.currentTimeMillis())

    private suspend fun rebuildAllAt(now: Long) {
        val items = db.academicDao().allWithDueDate()
            .filter { it.type == AcademicItemType.Assignment.name || it.type == AcademicItemType.Exam.name }
        val desired = buildMap {
            items.forEach { item ->
                ReminderPlanner.plan(item.toModel(), now).forEach { put(it.id, it) }
            }
        }
        val existing = db.reminderDao().all()
        val stale = existing.filter { it.id !in desired }
        stale.forEach { cancelAlarm(it.id) }
        if (stale.isNotEmpty()) db.reminderDao().deleteAll(stale.map { it.id })

        db.withTransaction {
            desired.values.forEach { plan ->
                scheduleAlarm(plan)
                db.reminderDao().upsert(plan.toEntity(now))
            }
        }
    }

    override suspend fun cancelForAccount(accountId: String) {
        val rows = db.reminderDao().all().filter { it.accountId == accountId }
        rows.forEach { cancelAlarm(it.id) }
        if (rows.isNotEmpty()) db.reminderDao().deleteAll(rows.map { it.id })
    }

    override suspend fun cancelAll() {
        val rows = db.reminderDao().all()
        rows.forEach { cancelAlarm(it.id) }
        if (rows.isNotEmpty()) db.reminderDao().deleteAll(rows.map { it.id })
    }

    /** Fired by [ReminderReceiver]; idempotent across duplicate broadcasts. */
    suspend fun handleAlarm(reminderId: String, now: Long = System.currentTimeMillis()) {
        val row = db.reminderDao().byId(reminderId) ?: return
        if (row.state != ReminderState.Scheduled.value) return
        db.reminderDao().updateState(row.id, ReminderState.Fired.value)
        val label = db.accountDao().byId(row.accountId)?.displayName
        val minutesLeft = ((row.dueAt - now) / 60_000L).coerceAtLeast(0L)
        val body = when {
            minutesLeft >= 60 -> "还有 ${minutesLeft / 60} 小时 ${minutesLeft % 60} 分钟截止"
            else -> "还有 $minutesLeft 分钟截止"
        }
        messages.post(
            deliveryKey = "deadline:${row.id}",
            type = app.coursepilot.model.MessageType.Deadline,
            title = row.title,
            body = "$body。${label?.let { "账号：$it" } ?: ""}".trim(),
            accountId = row.accountId,
            accountLabel = label,
        )
        val notificationSettings = settings.settings.first().notifications
        if (notificationSettings.deadlines) {
            notifier.notifyDeadline(
                reminder = row.toPlanned(),
                body = body,
                quiet = notificationSettings.quietHours && isQuiet(notificationSettings, now),
                hideContent = notificationSettings.hideLockScreenContent,
            )
        }
    }

    private fun isQuiet(value: app.coursepilot.android.ui.NotificationSettings, now: Long): Boolean {
        val calendar = java.util.Calendar.getInstance().apply { timeInMillis = now }
        val hour = calendar.get(java.util.Calendar.HOUR_OF_DAY)
        val start = value.quietStartHour
        val end = value.quietEndHour
        return if (start == end) true else if (start < end) hour in start until end else hour >= start || hour < end
    }

    private fun scheduleAlarm(plan: PlannedReminder) {
        val pending = pendingIntent(plan.id, plan.title)
        if (canScheduleExact()) {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, plan.triggerAt, pending)
        } else {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, plan.triggerAt, pending)
        }
    }

    private fun cancelAlarm(id: String) {
        alarmManager.cancel(pendingIntent(id, ""))
    }

    private fun pendingIntent(id: String, title: String): PendingIntent {
        val intent = Intent(context, ReminderReceiver::class.java)
            .setAction(ACTION_REMINDER)
            .setData(Uri.parse("coursepilot://reminder/${Uri.encode(id)}"))
            .putExtra(EXTRA_REMINDER_ID, id)
            .putExtra(EXTRA_TITLE, title)
        return PendingIntent.getBroadcast(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun PlannedReminder.toEntity(now: Long): ReminderEntity = ReminderEntity(
        id = id,
        accountId = accountId,
        itemKey = itemKey,
        dueVersion = dueVersion,
        offsetMinutes = offsetMinutes,
        triggerAt = triggerAt,
        dueAt = dueAt,
        title = title,
        scheduledAt = now,
        state = ReminderState.Scheduled.value,
    )

    companion object {
        const val ACTION_REMINDER = "app.coursepilot.android.action.REMINDER"
        const val EXTRA_REMINDER_ID = "reminder_id"
        const val EXTRA_TITLE = "reminder_title"
    }
}
