package app.coursepilot.android.service

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.coursepilot.android.data.AppGraph
import app.coursepilot.android.widget.CoursePilotWidget
import androidx.glance.appwidget.updateAll
import java.util.concurrent.TimeUnit

/**
 * Deferred maintenance only: pruning, reminder rebuild and widget refresh.
 * Polling and learning never run inside WorkManager.
 */
class MaintenanceWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val graph = AppGraph.get(applicationContext)
        runCatching { graph.messages.prune() }
        runCatching { graph.stats.prune() }
        runCatching { graph.reminders.rebuildAll() }
        runCatching { CoursePilotWidget().updateAll(applicationContext) }
        return Result.success()
    }

    companion object {
        private const val NAME = "coursepilot-maintenance"

        fun enqueue(context: Context) {
            val request = PeriodicWorkRequestBuilder<MaintenanceWorker>(6, TimeUnit.HOURS)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }
    }
}
