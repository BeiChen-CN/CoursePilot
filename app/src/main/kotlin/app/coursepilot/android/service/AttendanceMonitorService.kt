package app.coursepilot.android.service

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import app.coursepilot.android.MainActivity
import app.coursepilot.android.R
import app.coursepilot.android.data.AppGraph
import app.coursepilot.android.data.AppNotifier
import app.coursepilot.android.data.attendance.AccountCheck
import app.coursepilot.android.data.attendance.AttendancePollPolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.random.Random

/**
 * `specialUse` foreground service that carries up to five independent polling
 * loops. It is only started after the user enables monitoring in settings.
 */
class AttendanceMonitorService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val loops = mutableMapOf<String, Job>()
    private val networkSignal = Channel<Unit>(Channel.CONFLATED)
    private var connectivity: ConnectivityManager? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private lateinit var graph: AppGraph
    private val policy = AttendancePollPolicy()

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph.get(this)
        startForeground(NOTIFICATION_ID, buildNotification(0))
        AttendanceMonitorState.running.value = true
        registerNetwork()
        startLoops()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_RESTART) {
            startLoops()
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        AttendanceMonitorState.running.value = false
        loops.values.forEach { it.cancel() }
        loops.clear()
        networkCallback?.let { callback ->
            runCatching { connectivity?.unregisterNetworkCallback(callback) }
        }
        scope.cancel()
        super.onDestroy()
    }

    private fun startLoops() {
        scope.launch {
            val accounts = graph.database.accountDao().all()
                .filter { it.sessionState == app.coursepilot.model.SessionState.Active.name }
                .take(MAX_ACCOUNTS)
            accounts.forEach { account ->
                if (loops[account.id]?.isActive == true) return@forEach
                val index = loops.size
                loops[account.id] = scope.launch {
                    delay(index * STAGGER_MS)
                    poll(account.id)
                }
            }
            updateNotification(accounts.size)
        }
    }

    private suspend fun poll(accountId: String) {
        var failures = 0
        while (scope.isActive) {
            val result = runCatching { graph.attendance.checkAccountById(accountId) }
                .getOrElse { AccountCheck.Failure(it.message ?: "检查失败") }
            when (result) {
                is AccountCheck.Success -> {
                    failures = 0
                    AttendanceMonitorState.lastCheckAt.value = System.currentTimeMillis()
                    AttendanceMonitorState.lastError.value = null
                }
                is AccountCheck.Failure -> {
                    failures++
                    AttendanceMonitorState.lastError.value = result.message
                    if (result.message.contains("不可监控") || result.message.contains("会话")) {
                        return
                    }
                }
            }
            val active = isActiveAccount(accountId)
            val wait = if (failures > 0) {
                policy.backoff(failures, Random.nextDouble())
            } else {
                policy.interval(active, Random.nextDouble())
            }
            withTimeoutOrNull(wait) {
                networkSignal.receive()
                failures = 0
            }
        }
    }

    private suspend fun isActiveAccount(accountId: String): Boolean {
        val events = graph.database.attendanceDao().observeForAccount(accountId).first()
        val last = events.maxOfOrNull { it.discoveredAt }
        return policy.isActive(last, System.currentTimeMillis())
    }

    private fun registerNetwork() {
        val manager = getSystemService(ConnectivityManager::class.java) ?: return
        connectivity = manager
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                networkSignal.trySend(Unit)
            }
        }
        networkCallback = callback
        runCatching { manager.registerDefaultNetworkCallback(callback) }
    }

    private fun updateNotification(accountCount: Int) {
        val manager = getSystemService(android.app.NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, buildNotification(accountCount))
    }

    private fun buildNotification(accountCount: Int): Notification {
        val open = Intent(this, MainActivity::class.java)
        val openPending = PendingIntent.getActivity(
            this, 0, open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = Intent(this, AttendanceMonitorService::class.java).setAction(ACTION_STOP)
        val stopPending = PendingIntent.getService(
            this, 1, stop,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, AppNotifier.CHANNEL_SERVICE)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("签到监控运行中")
            .setContentText("正在监控 $accountCount 个账号 · 活跃约 20 秒、空闲约 60 秒")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openPending)
            .addAction(0, "停止监控", stopPending)
            .build()
    }

    companion object {
        const val ACTION_START = "app.coursepilot.android.action.START_ATTENDANCE"
        const val ACTION_STOP = "app.coursepilot.android.action.STOP_ATTENDANCE"
        private const val ACTION_RESTART = "app.coursepilot.android.action.RESTART_ATTENDANCE"
        private const val NOTIFICATION_ID = 4101
        private const val MAX_ACCOUNTS = 5
        private const val STAGGER_MS = 2_500L

        fun start(context: Context) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, AttendanceMonitorService::class.java).setAction(ACTION_START),
            )
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, AttendanceMonitorService::class.java))
        }
    }
}

object AttendanceMonitorState {
    val running = kotlinx.coroutines.flow.MutableStateFlow(false)
    val lastCheckAt = kotlinx.coroutines.flow.MutableStateFlow<Long?>(null)
    val lastError = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
}
