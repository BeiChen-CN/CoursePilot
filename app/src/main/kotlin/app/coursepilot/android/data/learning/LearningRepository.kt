package app.coursepilot.android.data.learning

import androidx.room.withTransaction
import app.coursepilot.database.CoursePilotDatabase
import app.coursepilot.database.LearningLockEntity
import app.coursepilot.database.LearningRunEntity
import app.coursepilot.database.LearningTaskEntity
import app.coursepilot.model.LearningSettings
import app.coursepilot.model.LearningRun
import app.coursepilot.model.LearningState
import app.coursepilot.model.LearningStateMachine
import app.coursepilot.model.LearningTask
import app.coursepilot.model.LearningTaskType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

data class TaskPointInput(
    val accountId: String,
    val accountLabel: String,
    val courseRemoteId: String,
    val courseName: String,
    val remoteId: String,
    val title: String,
    val type: LearningTaskType,
    val durationSeconds: Int? = null,
    val objectId: String? = null,
    val jobId: String? = null,
    val chapterId: String? = null,
    val enc: String? = null,
    val clazzId: String? = null,
    val cpi: String? = null,
    val otherInfo: String? = null,
    val rt: Float? = null,
    val attDuration: Int? = null,
    val attDurationEnc: String? = null,
    val videoFaceEnc: String? = null,
    val jtoken: String? = null,
)

sealed interface StartResult {
    data class Started(val task: LearningTask) : StartResult
    data class Rejected(val reason: String) : StartResult
}

class LearningRepository(private val db: CoursePilotDatabase) {
    private val dao = db.learningDao()

    fun observeTasks(): Flow<List<LearningTask>> =
        dao.observeAll().map { rows -> rows.map { it.toModel() } }

    fun observeRuns(): Flow<List<LearningRun>> =
        dao.observeRuns().map { rows ->
            rows.map { row ->
                LearningRun(
                    id = row.id,
                    taskId = row.taskId,
                    accountId = row.accountId,
                    courseName = row.courseName,
                    title = row.title,
                    type = LearningTaskType.entries.firstOrNull { it.name == row.type }
                        ?: LearningTaskType.Video,
                    state = LearningState.entries.firstOrNull { it.name == row.state }
                        ?: LearningState.Completed,
                    elapsedSeconds = row.elapsedSeconds,
                    checkpointSeconds = row.checkpointSeconds,
                    startedAt = row.startedAt,
                    endedAt = row.endedAt,
                    reason = row.reason,
                )
            }
        }

    fun observeTask(id: String): Flow<LearningTask?> =
        dao.observeById(id).map { it?.toModel() }

    suspend fun byId(id: String): LearningTask? = dao.byId(id)?.toModel()

    suspend fun enqueue(input: TaskPointInput, settings: LearningSettings): Result<LearningTask> {
        if (!input.type.supported) {
            return Result.failure(IllegalArgumentException("${input.type.label}任务首版不支持"))
        }
        val now = System.currentTimeMillis()
        val position = dao.maxPendingPosition() + 1
        val row = LearningTaskEntity(
            id = "${input.accountId}|${input.courseRemoteId}|${input.remoteId}|${input.type.name}",
            accountId = input.accountId,
            accountLabel = input.accountLabel,
            courseRemoteId = input.courseRemoteId,
            courseName = input.courseName,
            remoteId = input.remoteId,
            title = input.title,
            type = input.type.name,
            position = position,
            state = LearningState.Queued.name,
            durationSeconds = input.durationSeconds,
            speed = settings.normalizedSpeed(),
            objectId = input.objectId,
            jobId = input.jobId,
            chapterId = input.chapterId,
            enc = input.enc,
            clazzId = input.clazzId,
            cpi = input.cpi,
            otherInfo = input.otherInfo,
            rt = input.rt,
            attDuration = input.attDuration,
            attDurationEnc = input.attDurationEnc,
            videoFaceEnc = input.videoFaceEnc,
            jtoken = input.jtoken,
            createdAt = now,
            updatedAt = now,
        )
        val inserted = dao.insert(row)
        if (inserted == -1L) return Result.failure(IllegalStateException("该任务已在队列中"))
        return Result.success(row.toModel())
    }

    suspend fun remove(taskId: String) {
        val task = dao.byId(taskId) ?: return
        if (task.state == LearningState.Running.name) return
        dao.delete(taskId)
    }

    /** Persists a drag reorder as contiguous positions. */
    suspend fun move(from: Int, to: Int) {
        val ordered = dao.all().filter {
            it.state in setOf(
                LearningState.Queued.name,
                LearningState.Paused.name,
                LearningState.Blocked.name,
                LearningState.Running.name,
            )
        }.toMutableList()
        if (from !in ordered.indices || to !in ordered.indices || from == to) return
        val now = System.currentTimeMillis()
        db.withTransaction {
            val moved = ordered.removeAt(from)
            ordered.add(to, moved)
            ordered.forEachIndexed { index, task -> dao.updatePosition(task.id, index, now) }
        }
    }

    suspend fun setSpeed(taskId: String, speed: Float) {
        val task = dao.byId(taskId) ?: return
        dao.updateProgress(
            id = taskId,
            checkpoint = task.checkpointSeconds,
            progress = task.progressPercent,
            speed = speed.coerceIn(1f, 2f),
            now = System.currentTimeMillis(),
        )
    }

    /**
     * Acquires the global single-run lock inside one transaction. A concurrent
     * caller sees the lock and is rejected; the DB is the source of truth.
     */
    suspend fun start(taskId: String): StartResult = db.withTransaction {
        val task = dao.byId(taskId)
            ?: return@withTransaction StartResult.Rejected("任务不存在")
        if (task.state !in setOf(LearningState.Queued.name, LearningState.Paused.name)) {
            return@withTransaction StartResult.Rejected("当前状态不能开始")
        }
        val lock = dao.lock()
        if (lock?.runningTaskId != null && lock.runningTaskId != taskId) {
            return@withTransaction StartResult.Rejected("已有学习任务正在运行")
        }
        val running = dao.running()
        if (running != null && running.id != taskId) {
            return@withTransaction StartResult.Rejected("已有学习任务正在运行")
        }
        val now = System.currentTimeMillis()
        dao.updateState(taskId, LearningState.Running.name, now)
        dao.upsertLock(LearningLockEntity(runningTaskId = taskId, updatedAt = now))
        dao.insertRun(
            LearningRunEntity(
                id = UUID.randomUUID().toString(),
                taskId = taskId,
                accountId = task.accountId,
                courseName = task.courseName,
                title = task.title,
                type = task.type,
                state = LearningState.Running.name,
                elapsedSeconds = 0,
                checkpointSeconds = task.checkpointSeconds,
                startedAt = now,
                endedAt = null,
            ),
        )
        StartResult.Started(dao.byId(taskId)!!.toModel())
    }

    suspend fun pause(taskId: String) = transitionRunning(
        taskId,
        LearningState.Paused,
        reason = null,
    )

    suspend fun block(taskId: String, reason: String) = transitionRunning(
        taskId,
        LearningState.Blocked,
        reason = reason,
    )

    suspend fun progress(taskId: String, checkpointSeconds: Int, progressPercent: Int?) {
        val task = dao.byId(taskId) ?: return
        dao.updateProgress(
            id = taskId,
            checkpoint = checkpointSeconds,
            progress = progressPercent,
            speed = task.speed,
            now = System.currentTimeMillis(),
        )
    }

    suspend fun complete(taskId: String, checkpointSeconds: Int) {
        val now = System.currentTimeMillis()
        db.withTransaction {
            val task = dao.byId(taskId) ?: return@withTransaction
            if (task.state != LearningState.Running.name) return@withTransaction
            dao.updateProgress(taskId, checkpointSeconds, 100, task.speed, now)
            dao.updateState(taskId, LearningState.Completed.name, now)
            dao.clearLock(now)
            closeRun(task, LearningState.Completed, checkpointSeconds, "完成")
        }
    }

    suspend fun fail(taskId: String, reason: String) {
        val now = System.currentTimeMillis()
        db.withTransaction {
            val task = dao.byId(taskId) ?: return@withTransaction
            if (task.state != LearningState.Running.name) return@withTransaction
            dao.updateState(taskId, LearningState.Failed.name, now, reason, reason)
            dao.clearLock(now)
            closeRun(task, LearningState.Failed, task.checkpointSeconds, reason)
        }
    }

    suspend fun pauseForStop(taskId: String, reason: String) {
        val now = System.currentTimeMillis()
        db.withTransaction {
            val task = dao.byId(taskId) ?: return@withTransaction
            if (task.state != LearningState.Running.name) return@withTransaction
            dao.updateState(taskId, LearningState.Paused.name, now, reason, null)
            dao.clearLock(now)
            closeRun(task, LearningState.Paused, task.checkpointSeconds, reason)
        }
    }

    private suspend fun transitionRunning(taskId: String, state: LearningState, reason: String?) {
        val task = dao.byId(taskId) ?: return
        if (task.state != LearningState.Running.name) return
        if (!LearningStateMachine.canTransition(LearningState.Running, state)) return
        val now = System.currentTimeMillis()
        db.withTransaction {
            dao.updateState(taskId, state.name, now, reason, null)
            dao.clearLock(now)
            closeRun(task, state, task.checkpointSeconds, reason)
        }
    }

    private suspend fun closeRun(
        task: LearningTaskEntity,
        state: LearningState,
        checkpoint: Int,
        reason: String?,
    ) {
        val open = dao.openRunId(task.id) ?: return
        val now = System.currentTimeMillis()
        val started = dao.runStartedAt(open) ?: now
        dao.updateRun(
            id = open,
            state = state.name,
            elapsed = ((now - started) / 1000L).toInt(),
            checkpoint = checkpoint,
            endedAt = now,
            reason = reason,
        )
    }

    /** Any Running row without a lock (process death) becomes Paused on startup. */
    suspend fun recoverInterrupted(): Int {
        val running = dao.byState(LearningState.Running.name)
        if (running.isEmpty()) {
            dao.clearLock(System.currentTimeMillis())
            return 0
        }
        val now = System.currentTimeMillis()
        return db.withTransaction {
            var recovered = 0
            running.forEach { task ->
                val current = dao.byId(task.id)
                if (current?.state == LearningState.Running.name) {
                    dao.updateState(
                        task.id,
                        LearningState.Paused.name,
                        now,
                        "应用中断，已保存断点",
                        null,
                    )
                    closeRun(current, LearningState.Paused, current.checkpointSeconds, "应用中断")
                    recovered++
                }
            }
            dao.clearLock(now)
            recovered
        }
    }

    private fun LearningTaskEntity.toModel(): LearningTask = LearningTask(
        id = id,
        accountId = accountId,
        accountLabel = accountLabel,
        courseRemoteId = courseRemoteId,
        courseName = courseName,
        remoteId = remoteId,
        title = title,
        type = LearningTaskType.entries.firstOrNull { it.name == type } ?: LearningTaskType.Video,
        position = position,
        state = LearningState.entries.firstOrNull { it.name == state } ?: LearningState.Queued,
        progressPercent = progressPercent,
        durationSeconds = durationSeconds,
        checkpointSeconds = checkpointSeconds,
        speed = speed,
        blockedReason = blockedReason,
        errorMessage = errorMessage,
        objectId = objectId,
        jobId = jobId,
        chapterId = chapterId,
        enc = enc,
        clazzId = clazzId,
        cpi = cpi,
        otherInfo = otherInfo,
        rt = rt,
        attDuration = attDuration,
        attDurationEnc = attDurationEnc,
        videoFaceEnc = videoFaceEnc,
        jtoken = jtoken,
        createdAt = createdAt,
        updatedAt = updatedAt,
    )
}
