package app.coursepilot.android.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import app.coursepilot.android.data.AppGraph
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Boot restores only the attendance `specialUse` service. Learning runs are
 * converted to the paused queue and never auto-started.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            return
        }
        val pending = goAsync()
        val app = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val graph = AppGraph.get(app)
                graph.learningRepository.recoverInterrupted()
                graph.reminders.rebuildAll()
                val settings = graph.settings.settings.first()
                val canNotify = NotificationManagerCompat.from(app).areNotificationsEnabled()
                if (settings.automation.monitorRequested && canNotify) {
                    runCatching { AttendanceMonitorService.start(app) }
                }
            } finally {
                pending.finish()
            }
        }
    }
}
