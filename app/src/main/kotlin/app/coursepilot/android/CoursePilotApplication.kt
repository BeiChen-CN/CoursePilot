package app.coursepilot.android

import android.app.Application
import app.coursepilot.android.data.AppGraph
import app.coursepilot.android.service.MaintenanceWorker
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

@HiltAndroidApp
class CoursePilotApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        AppGraph.init(this)
        val graph = AppGraph.get(this)
        graph.notifier.ensureChannels()
        MaintenanceWorker.enqueue(this)
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            runCatching { graph.accounts.restoreMissingSessions() }
            runCatching { graph.messages.prune() }
            runCatching { graph.stats.prune() }
            runCatching { graph.reminders.rebuildAll() }
            runCatching { graph.attendanceRepository.expireDue() }
            runCatching { graph.attendanceRepository.recoverInterrupted() }
            runCatching { graph.learningRepository.recoverInterrupted() }
        }
    }
}
