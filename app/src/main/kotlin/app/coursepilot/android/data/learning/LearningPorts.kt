package app.coursepilot.android.data.learning

import app.coursepilot.model.LearningTask
import app.coursepilot.model.LearningTaskType
import app.coursepilot.model.OperationResult

data class LearningAccount(
    val accountId: String,
    val upstreamUid: String,
    val schoolFid: String,
    val displayName: String,
)

data class LearningPoint(
    val remoteId: String,
    val title: String,
    val type: LearningTaskType,
    val completed: Boolean,
    val durationSeconds: Int? = null,
    val objectId: String? = null,
    val jobId: String? = null,
    val chapterId: String? = null,
    val enc: String? = null,
    val otherInfo: String? = null,
    val rt: Float? = null,
    val attDuration: Int? = null,
    val attDurationEnc: String? = null,
    val videoFaceEnc: String? = null,
    val jtoken: String? = null,
    val courseRemoteId: String = "",
)

sealed interface HeartbeatResult {
    data object Progressed : HeartbeatResult
    data object Completed : HeartbeatResult
    data class Rejected(val message: String) : HeartbeatResult
    data object SessionExpired : HeartbeatResult
    data class Blocked(val reason: String) : HeartbeatResult
}

sealed interface ReadingResult {
    data object Completed : ReadingResult
    data class Rejected(val message: String) : ReadingResult
    data object SessionExpired : ReadingResult
    data class Blocked(val reason: String) : ReadingResult
}

interface LearningSource {
    suspend fun loadPoints(
        account: LearningAccount,
        cookieHeader: String,
        courseId: String,
        classId: String,
        cpi: String?,
    ): OperationResult<List<LearningPoint>>

    suspend fun heartbeat(
        task: LearningTask,
        account: LearningAccount,
        cookieHeader: String,
        positionSeconds: Int,
    ): OperationResult<HeartbeatResult>

    suspend fun completeReading(
        task: LearningTask,
        account: LearningAccount,
        cookieHeader: String,
    ): OperationResult<ReadingResult>

    suspend fun completeDocument(
        task: LearningTask,
        account: LearningAccount,
        cookieHeader: String,
    ): OperationResult<ReadingResult>
}
