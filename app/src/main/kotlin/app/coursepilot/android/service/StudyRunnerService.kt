package app.coursepilot.android.service

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import app.coursepilot.android.MainActivity
import app.coursepilot.android.R
import app.coursepilot.android.data.AppGraph
import app.coursepilot.android.data.AppNotifier
import app.coursepilot.android.data.learning.LearningRuntime
import app.coursepilot.model.LearningState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * `dataSync` foreground service for the single learning run. Android 15 caps
 * dataSync at 6 hours per 24 hours; we stop and notify before the cap.
 */
class StudyRunnerService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var graph: AppGraph
    private var observeJob: Job? = null
    private var limitJob: Job? = null
    private var started = false

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph.get(this)
        startForeground(NOTIFICATION_ID, buildNotification(graph.learningRunner.observeRuntime().value))
        observeJob = scope.launch {
            graph.learningRunner.observeRuntime().collect { runtime ->
                val manager = getSystemService(android.app.NotificationManager::class.java)
                manager.notify(NOTIFICATION_ID, buildNotification(runtime))
                if (started && runtime.task?.state != app.coursepilot.model.LearningState.Running) {
                    stopSelf()
                }
            }
        }
        limitJob = scope.launch {
            while (true) {
                delay(60_000L)
                val used = graph.stats.studyMinutesToday()
                if (used >= DAILY_LIMIT_MINUTES) {
                    graph.learningRunner.pause()
                    getSystemService(android.app.NotificationManager::class.java).notify(
                        LIMIT_NOTIFICATION_ID,
                        NotificationCompat.Builder(this@StudyRunnerService, AppNotifier.CHANNEL_SERVICE)
                            .setSmallIcon(R.drawable.ic_notification)
                            .setContentTitle("学习已暂停")
                            .setContentText("今日学习已达到 6 小时上限，断点已保存。")
                            .setAutoCancel(true)
                            .build(),
                    )
                    stopSelf()
                    return@launch
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val taskId = intent.getStringExtra(EXTRA_TASK_ID)
                if (taskId != null) {
                    scope.launch {
                        val used = graph.stats.studyMinutesToday()
                        if (used >= DAILY_LIMIT_MINUTES) {
                            getSystemService(android.app.NotificationManager::class.java).notify(
                                LIMIT_NOTIFICATION_ID,
                                NotificationCompat.Builder(this@StudyRunnerService, AppNotifier.CHANNEL_SERVICE)
                                    .setSmallIcon(R.drawable.ic_notification)
                                    .setContentTitle("今日学习已达上限")
                                    .setContentText("已累计学习 6 小时，请明天继续。")
                                    .setAutoCancel(true)
                                    .build(),
                            )
                            stopSelf()
                            return@launch
                        }
                        val result = graph.learningRunner.start(taskId)
                        if (result is app.coursepilot.android.data.learning.StartResult.Started) {
                            started = true
                        } else {
                            stopSelf()
                        }
                    }
                }
            }
            ACTION_PAUSE -> scope.launch { graph.learningRunner.pause() }
            ACTION_RESUME -> scope.launch { graph.learningRunner.resume() }
            ACTION_STOP -> scope.launch {
                graph.learningRunner.stop()
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        observeJob?.cancel()
        limitJob?.cancel()
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun buildNotification(runtime: LearningRuntime): Notification {
        val task = runtime.task
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val pause = PendingIntent.getService(
            this, 1,
            Intent(this, StudyRunnerService::class.java).setAction(ACTION_PAUSE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val resume = PendingIntent.getService(
            this, 2,
            Intent(this, StudyRunnerService::class.java).setAction(ACTION_RESUME),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this, 3,
            Intent(this, StudyRunnerService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val running = task?.state == LearningState.Running
        val builder = NotificationCompat.Builder(this, AppNotifier.CHANNEL_STUDY)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(if (running) "正在学习" else "学习已暂停")
            .setContentText(
                task?.let { "${it.courseName} · ${it.title}" }
                    ?: runtime.message ?: "学习任务",
            )
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
        if (running) builder.addAction(0, "暂停", pause) else builder.addAction(0, "继续", resume)
        builder.addAction(0, "停止", stop)
        return builder.build()
    }

    companion object {
        const val ACTION_START = "app.coursepilot.android.action.START_LEARNING"
        const val ACTION_PAUSE = "app.coursepilot.android.action.PAUSE_LEARNING"
        const val ACTION_RESUME = "app.coursepilot.android.action.RESUME_LEARNING"
        const val ACTION_STOP = "app.coursepilot.android.action.STOP_LEARNING"
        private const val EXTRA_TASK_ID = "task_id"
        private const val NOTIFICATION_ID = 4201
        private const val LIMIT_NOTIFICATION_ID = 4202
        private const val DAILY_LIMIT_MINUTES = 360L

        fun start(context: Context, taskId: String) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, StudyRunnerService::class.java)
                    .setAction(ACTION_START)
                    .putExtra(EXTRA_TASK_ID, taskId),
            )
        }

        fun pause(context: Context) {
            context.startService(Intent(context, StudyRunnerService::class.java).setAction(ACTION_PAUSE))
        }

        fun resume(context: Context) {
            context.startService(Intent(context, StudyRunnerService::class.java).setAction(ACTION_RESUME))
        }

        fun stop(context: Context) {
            context.startService(Intent(context, StudyRunnerService::class.java).setAction(ACTION_STOP))
        }
    }
}
