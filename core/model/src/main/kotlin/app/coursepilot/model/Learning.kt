package app.coursepilot.model

enum class LearningState {
    Queued,
    Running,
    Paused,
    Blocked,
    Completed,
    Failed,
}

enum class LearningTaskType(val label: String, val supported: Boolean) {
    Video("视频", true),
    Reading("阅读", true),
    Quiz("测验", true),
    Live("直播", true),
    Audio("音频", true),
    Document("文档", true),
}

data class LearningTask(
    val id: String,
    val accountId: String,
    val accountLabel: String?,
    val courseRemoteId: String,
    val courseName: String,
    val remoteId: String,
    val title: String,
    val type: LearningTaskType,
    val position: Int,
    val state: LearningState,
    val progressPercent: Int?,
    val durationSeconds: Int?,
    val checkpointSeconds: Int,
    val speed: Float,
    val blockedReason: String? = null,
    val errorMessage: String? = null,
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
    val createdAt: Long,
    val updatedAt: Long,
)

data class LearningRun(
    val id: String,
    val taskId: String,
    val accountId: String,
    val courseName: String,
    val title: String,
    val type: LearningTaskType,
    val state: LearningState,
    val elapsedSeconds: Int,
    val checkpointSeconds: Int,
    val startedAt: Long,
    val endedAt: Long?,
    val reason: String?,
)

data class LearningSettings(
    val speed: Float = 1f,
    val wifiOnly: Boolean = true,
    val minimumBattery: Int = 20,
    val startHour: Int = 0,
    val endHour: Int = 0,
    val stopWhenDone: Boolean = true,
) {
    fun normalizedSpeed(): Float = speed.coerceIn(1f, 2f)
}

object LearningStateMachine {
    private val allowed: Map<LearningState, Set<LearningState>> = mapOf(
        LearningState.Queued to setOf(
            LearningState.Running,
            LearningState.Blocked,
            LearningState.Failed,
        ),
        LearningState.Running to setOf(
            LearningState.Paused,
            LearningState.Blocked,
            LearningState.Completed,
            LearningState.Failed,
        ),
        LearningState.Paused to setOf(
            LearningState.Running,
            LearningState.Queued,
            LearningState.Failed,
        ),
        LearningState.Blocked to setOf(
            LearningState.Paused,
            LearningState.Queued,
            LearningState.Failed,
        ),
        LearningState.Completed to emptySet(),
        LearningState.Failed to emptySet(),
    )

    fun canTransition(from: LearningState, to: LearningState): Boolean =
        allowed[from]?.contains(to) == true

    val terminal = setOf(LearningState.Completed, LearningState.Failed)
}

sealed interface PolicyDecision {
    data object Allowed : PolicyDecision
    data class Blocked(val reason: String) : PolicyDecision
}

object LearningPolicyEngine {
    fun evaluate(
        settings: LearningSettings,
        now: Long,
        wifiConnected: Boolean,
        batteryPercent: Int?,
        hour: Int,
    ): PolicyDecision {
        if (settings.wifiOnly && !wifiConnected) {
            return PolicyDecision.Blocked("仅在 Wi-Fi 下学习：当前不是 Wi-Fi")
        }
        if (batteryPercent != null && batteryPercent < settings.minimumBattery) {
            return PolicyDecision.Blocked(
                "电量 ${batteryPercent}% 低于下限 ${settings.minimumBattery}%",
            )
        }
        if (!inWindow(settings.startHour, settings.endHour, hour)) {
            return PolicyDecision.Blocked(
                "当前 ${hour.toString().padStart(2, '0')}:00 不在学习时段内",
            )
        }
        return PolicyDecision.Allowed
    }

    fun inWindow(startHour: Int, endHour: Int, hour: Int): Boolean {
        if (startHour == endHour) return true
        val start = startHour.coerceIn(0, 23)
        val end = endHour.coerceIn(0, 23)
        return if (start < end) hour in start until end else hour >= start || hour < end
    }

    /** Playback position advances by wall-clock time multiplied by speed. */
    fun advanceSeconds(elapsedMillis: Long, speed: Float): Double =
        (elapsedMillis.coerceAtLeast(0L) / 1000.0) * speed.coerceIn(1f, 2f)
}
