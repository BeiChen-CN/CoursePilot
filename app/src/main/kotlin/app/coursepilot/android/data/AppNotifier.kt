package app.coursepilot.android.data

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import app.coursepilot.android.MainActivity
import app.coursepilot.android.R
import app.coursepilot.model.AttendanceEvent
import app.coursepilot.model.AttendanceState
import app.coursepilot.model.PlannedReminder

/**
 * Five fixed channels from the plan. M5 uses deadline and session; the other
 * three exist so their IDs and user switches are stable for M6-M8.
 */
class AppNotifier(private val context: Context) : SessionExpiryNotifier {
    private val manager = NotificationManagerCompat.from(context)
    @Volatile
    private var notificationSettings = app.coursepilot.android.ui.NotificationSettings()

    fun updateNotificationSettings(value: app.coursepilot.android.ui.NotificationSettings) {
        notificationSettings = value
    }

    init {
        ensureChannels()
    }

    fun ensureChannels() {
        if (Build.VERSION.SDK_INT < 26) return
        val system = context.getSystemService(NotificationManager::class.java)
        listOf(
            Channel(CHANNEL_ATTENDANCE, "签到提醒", "签到发现与处理结果"),
            Channel(CHANNEL_DEADLINE, "截止提醒", "作业与考试在 72、24、2 小时前提醒"),
            Channel(CHANNEL_STUDY, "学习任务", "任务暂停、阻断与完成"),
            Channel(CHANNEL_SERVICE, "后台服务", "后台运行受限提醒"),
            Channel(CHANNEL_SESSION, "登录状态", "需要重新登录的账号"),
        ).forEach { channel ->
            system.createNotificationChannel(
                NotificationChannel(channel.id, channel.name, NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = channel.description
                },
            )
        }
    }

    fun notifyDeadline(reminder: PlannedReminder, body: String, quiet: Boolean, hideContent: Boolean) {
        val label = when {
            reminder.offsetMinutes >= 72 * 60 -> "72 小时后截止"
            reminder.offsetMinutes >= 24 * 60 -> "24 小时后截止"
            else -> "2 小时后截止"
        }
        val notification = baseBuilder(CHANNEL_DEADLINE, reminder.title)
            .setContentTitle(reminder.title)
            .setContentText(if (hideContent) label else "$body · $label")
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText(if (hideContent) label else "$body · $label"),
            )
            .setVisibility(if (hideContent) NotificationCompat.VISIBILITY_SECRET else NotificationCompat.VISIBILITY_PRIVATE)
            .setOnlyAlertOnce(true)
        if (quiet) notification.setSilent(true)
        post(reminder.id.hashCode(), notification.build())
    }

    fun notifyAttendancePending(event: AttendanceEvent) {
        if (!notificationSettings.attendance) return
        val remaining = event.expiresAt?.let { expires ->
            val minutes = ((expires - System.currentTimeMillis()) / 60_000L).coerceAtLeast(0L)
            "剩余 $minutes 分钟"
        }
        val heading = if (event.kind == app.coursepilot.model.AttendanceKind.SignOut) {
            "收到签退：${event.title}"
        } else {
            "收到签到：${event.title}"
        }
        val notification = baseBuilder(CHANNEL_ATTENDANCE, "签到通知")
            .setContentTitle(heading)
            .setContentText(listOfNotNull(event.courseName, event.accountLabel, remaining).joinToString(" · "))
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    listOfNotNull(event.courseName, event.accountLabel, remaining).joinToString(" · "),
                ),
            )
            .setOnlyAlertOnce(true)
            .setAutoCancel(false)
            .apply {
                if (isQuietNow()) setSilent(true)
                setVisibility(
                    if (notificationSettings.hideLockScreenContent) {
                        NotificationCompat.VISIBILITY_SECRET
                    } else {
                        NotificationCompat.VISIBILITY_PRIVATE
                    },
                )
            }
        post(attendanceId(event.id), notification.build())
    }

    fun notifyAttendanceResult(event: AttendanceEvent) {
        if (!notificationSettings.attendance) return
        val label = when (event.state) {
            AttendanceState.Succeeded -> "签到成功"
            AttendanceState.Failed -> "签到失败"
            AttendanceState.Expired -> "签到已过期"
            AttendanceState.Unknown -> "签到结果未知，需在学习通确认"
            else -> "签到状态更新"
        }
        val notification = baseBuilder(CHANNEL_ATTENDANCE, "签到结果")
            .setContentTitle("${event.title} · $label")
            .setContentText(listOfNotNull(event.courseName, event.resultMessage).joinToString(" · "))
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .apply {
                if (isQuietNow()) setSilent(true)
                setVisibility(
                    if (notificationSettings.hideLockScreenContent) {
                        NotificationCompat.VISIBILITY_SECRET
                    } else {
                        NotificationCompat.VISIBILITY_PRIVATE
                    },
                )
            }
        post(attendanceId(event.id), notification.build())
    }

    private fun attendanceId(eventId: String): Int = eventId.hashCode() and 0x0FFFFFFF

    override fun notifySessionExpired(displayName: String) {
        if (!notificationSettings.session) return
        val notification = baseBuilder(CHANNEL_SESSION, "登录已失效")
            .setContentTitle("登录已失效")
            .setContentText("“$displayName”需要重新登录")
            .setStyle(NotificationCompat.BigTextStyle().bigText("“$displayName”需要重新登录。其他账号不受影响。"))
            .apply {
                if (isQuietNow()) setSilent(true)
                setVisibility(
                    if (notificationSettings.hideLockScreenContent) {
                        NotificationCompat.VISIBILITY_SECRET
                    } else {
                        NotificationCompat.VISIBILITY_PRIVATE
                    },
                )
            }
            .setAutoCancel(true)
        post(SESSION_NOTIFICATION_ID, notification.build())
    }

    private fun isQuietNow(): Boolean {
        if (!notificationSettings.quietHours) return false
        val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
        val start = notificationSettings.quietStartHour
        val end = notificationSettings.quietEndHour
        return if (start == end) true else if (start < end) hour in start until end else hour >= start || hour < end
    }

    private fun baseBuilder(channel: String, title: String): NotificationCompat.Builder {
        val open = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pending = PendingIntent.getActivity(
            context,
            0,
            open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentIntent(pending)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setSubText(title)
    }

    private fun post(id: Int, notification: android.app.Notification) {
        if (!manager.areNotificationsEnabled()) return
        runCatching { manager.notify(id, notification) }
    }

    private data class Channel(val id: String, val name: String, val description: String)

    companion object {
        const val CHANNEL_ATTENDANCE = "attendance"
        const val CHANNEL_DEADLINE = "deadline"
        const val CHANNEL_STUDY = "study"
        const val CHANNEL_SERVICE = "service"
        const val CHANNEL_SESSION = "session"
        private const val SESSION_NOTIFICATION_ID = 3001
    }
}
