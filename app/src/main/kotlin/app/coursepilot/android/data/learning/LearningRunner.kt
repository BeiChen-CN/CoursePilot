package app.coursepilot.android.data.learning

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import app.coursepilot.android.data.AccountManager
import app.coursepilot.android.data.SettingsRepository
import app.coursepilot.android.data.StatsRepository
import app.coursepilot.database.CoursePilotDatabase
import app.coursepilot.model.LearningSettings
import app.coursepilot.model.LearningState
import app.coursepilot.model.LearningTask
import app.coursepilot.model.LearningTaskType
import app.coursepilot.model.LearningPolicyEngine
import app.coursepilot.model.OperationResult
import app.coursepilot.model.PolicyDecision
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Calendar

data class LearningRuntime(
    val task: LearningTask? = null,
    val message: String? = null,
    val fallbackUrl: String? = null,
)

/**
 * The single global learning runner. Only one task can hold the DB lock at a
 * time; every state change is persisted before the next network request.
 */
class LearningRunner(
    private val context: Context,
    private val db: CoursePilotDatabase,
    private val repository: LearningRepository,
    private val source: LearningSource,
    private val accounts: AccountManager,
    private val settings: SettingsRepository,
    private val stats: StatsRepository,
    private val tickMillis: Long = 30_000L,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mutex = Mutex()
    private var job: Job? = null
    private val runtime = MutableStateFlow(LearningRuntime())

    fun observeRuntime(): kotlinx.coroutines.flow.StateFlow<LearningRuntime> = runtime

    suspend fun start(taskId: String): StartResult = mutex.withLock {
        if (job?.isActive == true) return@withLock StartResult.Rejected("已有学习任务正在运行")
        val result = repository.start(taskId)
        if (result is StartResult.Rejected) return@withLock result
        val task = (result as StartResult.Started).task
        runtime.value = LearningRuntime(task = task)
        job = scope.launch { runTask(task) }
        result
    }

    suspend fun pause() = mutex.withLock {
        job?.cancel()
        job = null
        val task = runtime.value.task ?: return@withLock
        repository.pause(task.id)
        runtime.value = runtime.value.copy(task = repository.byId(task.id), message = "已暂停")
    }

    suspend fun stop() = mutex.withLock {
        job?.cancel()
        job = null
        val task = runtime.value.task ?: return@withLock
        repository.pauseForStop(task.id, "用户停止")
        runtime.value = LearningRuntime(task = repository.byId(task.id), message = "已停止")
    }

    suspend fun resume() {
        val task = runtime.value.task ?: return
        start(task.id)
    }

    suspend fun clearFallback() {
        runtime.value = runtime.value.copy(fallbackUrl = null)
    }

    private suspend fun runTask(task: LearningTask) {
        try {
            when (task.type) {
                LearningTaskType.Video, LearningTaskType.Audio -> runVideo(task)
                LearningTaskType.Reading -> runReading(task)
                LearningTaskType.Document -> runDocument(task)
                LearningTaskType.Quiz, LearningTaskType.Live -> runManual(task)
            }
        } catch (_: kotlinx.coroutines.CancellationException) {
            throw kotlinx.coroutines.CancellationException()
        } catch (t: Throwable) {
            repository.fail(task.id, t.message ?: "学习失败")
            runtime.value = runtime.value.copy(message = t.message ?: "学习失败")
        }
    }

    private suspend fun runVideo(task: LearningTask) {
        val accountRow = db.accountDao().byId(task.accountId)
        val cookie = accounts.cookieFor(task.accountId)
        if (accountRow == null || cookie == null) {
            repository.pauseForStop(task.id, "缺少登录会话，请重新登录")
            runtime.value = runtime.value.copy(
                task = repository.byId(task.id),
                message = "缺少登录会话，请重新登录",
            )
            return
        }
        val learningAccount = LearningAccount(
            accountId = accountRow.id,
            upstreamUid = accountRow.upstreamUid,
            schoolFid = accountRow.schoolFid,
            displayName = accountRow.displayName,
        )
        var checkpoint = task.checkpointSeconds
        var last = System.currentTimeMillis()
        var accumulatedSeconds = 0.0
        while (scope.isActive) {
            delay(tickMillis)
            val current = repository.byId(task.id)
            if (current == null) {
                runtime.value = LearningRuntime(message = "任务已被删除")
                return
            }
            if (current.state != LearningState.Running) {
                runtime.value = runtime.value.copy(task = current)
                return
            }
            val now = System.currentTimeMillis()
            val elapsed = now - last
            last = now
            val settingsValue = currentSettings()
            val policy = evaluatePolicy(settingsValue)
            if (policy is PolicyDecision.Blocked) {
                repository.block(task.id, policy.reason)
                runtime.value = runtime.value.copy(
                    task = repository.byId(task.id),
                    message = policy.reason,
                )
                return
            }
            val speed = current.speed.coerceIn(1f, 2f)
            checkpoint = (checkpoint + LearningPolicyEngine.advanceSeconds(elapsed, speed).toInt())
                .coerceAtLeast(0)
            val duration = current.durationSeconds
            if (duration != null) {
                checkpoint = checkpoint.coerceAtMost(duration)
            }
            val progress = duration?.takeIf { it > 0 }?.let { (checkpoint * 100 / it).coerceIn(0, 100) }
            repository.progress(task.id, checkpoint, progress)
            accumulatedSeconds += elapsed / 1000.0
            val wholeMinutes = (accumulatedSeconds / 60.0).toInt()
            if (wholeMinutes > 0) {
                stats.recordStudyMinutes(task.accountId, wholeMinutes)
                accumulatedSeconds -= wholeMinutes * 60.0
            }
            runtime.value = runtime.value.copy(task = repository.byId(task.id))
            when (
                val result = source.heartbeat(current, learningAccount, cookie, checkpoint)
            ) {
                is OperationResult.Failure -> {
                    repository.pauseForStop(task.id, result.error.message)
                    runtime.value = runtime.value.copy(
                        task = repository.byId(task.id),
                        message = result.error.message,
                    )
                    return
                }
                is OperationResult.Success -> when (val beat = result.value) {
                    HeartbeatResult.Completed -> {
                        repository.complete(task.id, checkpoint)
                        finishAndMaybeNext()
                        return
                    }
                    HeartbeatResult.Progressed -> {
                        if (duration != null && checkpoint >= duration) {
                            repository.fail(task.id, "已到时长但上游未确认完成")
                            runtime.value = runtime.value.copy(
                                task = repository.byId(task.id),
                                message = "上游未确认完成",
                            )
                            return
                        }
                    }
                    is HeartbeatResult.Rejected -> {
                        repository.fail(task.id, beat.message)
                        runtime.value = runtime.value.copy(
                            task = repository.byId(task.id),
                            message = beat.message,
                        )
                        return
                    }
                    HeartbeatResult.SessionExpired -> {
                        accounts.markExpired(accountRow.id, accountRow.displayName)
                        repository.pauseForStop(task.id, "登录已失效")
                        runtime.value = runtime.value.copy(
                            task = repository.byId(task.id),
                            message = "登录已失效",
                        )
                        return
                    }
                    is HeartbeatResult.Blocked -> {
                        repository.block(task.id, beat.reason)
                        runtime.value = runtime.value.copy(
                            task = repository.byId(task.id),
                            message = beat.reason,
                        )
                        return
                    }
                }
            }
        }
    }

    private suspend fun runReading(task: LearningTask) {
        val accountRow = db.accountDao().byId(task.accountId)
        val cookie = accounts.cookieFor(task.accountId)
        if (accountRow == null || cookie == null) {
            repository.pauseForStop(task.id, "缺少登录会话，请重新登录")
            runtime.value = runtime.value.copy(
                task = repository.byId(task.id),
                message = "缺少登录会话，请重新登录",
            )
            return
        }
        val learningAccount = LearningAccount(
            accountId = accountRow.id,
            upstreamUid = accountRow.upstreamUid,
            schoolFid = accountRow.schoolFid,
            displayName = accountRow.displayName,
        )
        when (val result = source.completeReading(task, learningAccount, cookie)) {
            is OperationResult.Failure -> blockReading(task, result.error.message)
            is OperationResult.Success -> when (val reading = result.value) {
                ReadingResult.Completed -> {
                    repository.complete(task.id, task.checkpointSeconds)
                    finishAndMaybeNext()
                }
                is ReadingResult.Rejected -> blockReading(task, reading.message)
                ReadingResult.SessionExpired -> {
                    accounts.markExpired(accountRow.id, accountRow.displayName)
                    repository.pauseForStop(task.id, "登录已失效")
                    runtime.value = runtime.value.copy(
                        task = repository.byId(task.id),
                        message = "登录已失效",
                    )
                }
                is ReadingResult.Blocked -> blockReading(task, reading.reason)
            }
        }
    }

    private suspend fun runDocument(task: LearningTask) {
        val accountRow = db.accountDao().byId(task.accountId)
        val cookie = accounts.cookieFor(task.accountId)
        if (accountRow == null || cookie == null) {
            repository.pauseForStop(task.id, "缺少登录会话，请重新登录")
            runtime.value = runtime.value.copy(
                task = repository.byId(task.id),
                message = "缺少登录会话，请重新登录",
            )
            return
        }
        val learningAccount = LearningAccount(
            accountId = accountRow.id,
            upstreamUid = accountRow.upstreamUid,
            schoolFid = accountRow.schoolFid,
            displayName = accountRow.displayName,
        )
        when (val result = source.completeDocument(task, learningAccount, cookie)) {
            is OperationResult.Failure -> blockReading(task, result.error.message)
            is OperationResult.Success -> when (val document = result.value) {
                ReadingResult.Completed -> {
                    repository.complete(task.id, task.checkpointSeconds)
                    finishAndMaybeNext()
                }
                is ReadingResult.Rejected -> blockReading(task, document.message)
                ReadingResult.SessionExpired -> {
                    accounts.markExpired(accountRow.id, accountRow.displayName)
                    repository.pauseForStop(task.id, "登录已失效")
                    runtime.value = runtime.value.copy(
                        task = repository.byId(task.id),
                        message = "登录已失效",
                    )
                }
                is ReadingResult.Blocked -> blockReading(task, document.reason)
            }
        }
    }

    private suspend fun runManual(task: LearningTask) {
        blockReading(task, "请在官方页面手动完成${task.type.label}任务")
    }

    private suspend fun blockReading(task: LearningTask, reason: String) {
        val fallback = fallbackUrl(task)
        repository.block(task.id, "$reason；请打开页面继续")
        runtime.value = runtime.value.copy(
            task = repository.byId(task.id),
            message = reason,
            fallbackUrl = fallback,
        )
    }

    private suspend fun finishAndMaybeNext() {
        runtime.value = runtime.value.copy(task = null, message = "任务完成，队列中的下一个任务需手动开始")
        job = null
    }

    private suspend fun currentSettings(): LearningSettings {
        val app = settings.settings.first()
        return LearningSettings(
            speed = app.automation.speed,
            wifiOnly = app.automation.wifiOnly,
            minimumBattery = app.automation.minimumBattery,
            startHour = app.automation.startHour,
            endHour = app.automation.endHour,
            stopWhenDone = app.automation.stopWhenDone,
        )
    }

    private fun evaluatePolicy(settingsValue: LearningSettings): PolicyDecision {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val capabilities = connectivity?.getNetworkCapabilities(connectivity.activeNetwork)
        val wifi = capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        val battery = context.getSystemService(BatteryManager::class.java)
            ?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            ?.takeIf { it in 0..100 }
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return LearningPolicyEngine.evaluate(
            settings = settingsValue,
            now = System.currentTimeMillis(),
            wifiConnected = wifi,
            batteryPercent = battery,
            hour = hour,
        )
    }

    private fun fallbackUrl(task: LearningTask): String =
        "https://mooc1.chaoxing.com/mycourse/studentstudy?chapterId=" +
            java.net.URLEncoder.encode(task.chapterId.orEmpty(), "UTF-8") +
            "&courseId=" + java.net.URLEncoder.encode(task.courseRemoteId, "UTF-8") +
            "&clazzid=" + java.net.URLEncoder.encode(task.clazzId.orEmpty(), "UTF-8") +
            "&cpi=" + java.net.URLEncoder.encode(task.cpi.orEmpty(), "UTF-8") +
            "&mooc2=1"
}
