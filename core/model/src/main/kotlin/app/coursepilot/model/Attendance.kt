package app.coursepilot.model

import java.security.MessageDigest

enum class AttendanceKind(val label: String) {
    Normal("普通签到"),
    Code("签到码"),
    Location("位置签到"),
    Photo("拍照签到"),
    Gesture("手势签到"),
    Qr("二维码签到"),
    SignOut("签退"),
}

sealed interface AttendancePayload {
    data object Normal : AttendancePayload
    data class Code(val code: String) : AttendancePayload
    data class Location(
        val latitude: Double,
        val longitude: Double,
        val accuracyMeters: Float?,
        val address: String?,
    ) : AttendancePayload
    data class Photo(val path: String) : AttendancePayload
    data class Gesture(val pattern: String) : AttendancePayload
    data class Qr(val raw: String) : AttendancePayload
    data object SignOut : AttendancePayload

    fun summary(): String = when (this) {
        AttendancePayload.Normal -> "普通签到，无额外信息"
        is AttendancePayload.Code -> "签到码 ${code.take(2)}****"
        is AttendancePayload.Location -> "坐标 ${"%.5f".format(latitude)}, ${"%.5f".format(longitude)}"
        is AttendancePayload.Photo -> "现场拍摄的照片"
        is AttendancePayload.Gesture -> "手势路径 ${pattern.length} 个点"
        is AttendancePayload.Qr -> "二维码载荷 ${raw.take(6)}…"
        AttendancePayload.SignOut -> "确认签退"
    }
}

/** Only a claim created after an explicit user confirmation can reach the executor. */
data class AttendanceClaim(
    val eventId: String,
    val accountId: String,
    val confirmationId: String,
    val attempt: Int,
    val kind: AttendanceKind,
    val payload: AttendancePayload,
    val upstreamEventId: String?,
    val fingerprint: String,
    val courseRemoteId: String,
    val classId: String?,
    val title: String,
    val expiresAt: Long?,
    val submittedAt: Long,
)

data class AttendanceEvent(
    val id: String,
    val accountId: String,
    val accountLabel: String?,
    val upstreamEventId: String?,
    val fingerprint: String,
    val courseRemoteId: String,
    val classId: String?,
    val courseName: String,
    val title: String,
    val kind: AttendanceKind,
    val state: AttendanceState,
    val discoveredAt: Long,
    val expiresAt: Long?,
    val submittedAt: Long? = null,
    val resultMessage: String? = null,
    val payload: AttendancePayload? = null,
    val attempt: Int = 0,
) {
    val isPending: Boolean
        get() = state == AttendanceState.Discovered ||
            state == AttendanceState.AwaitingConfirmation ||
            state == AttendanceState.Unknown
}

object AttendanceStateMachine {
    private val allowed: Map<AttendanceState, Set<AttendanceState>> = mapOf(
        AttendanceState.Discovered to setOf(AttendanceState.AwaitingConfirmation, AttendanceState.Expired),
        AttendanceState.AwaitingConfirmation to setOf(AttendanceState.Submitting, AttendanceState.Expired),
        AttendanceState.Submitting to setOf(
            AttendanceState.Succeeded,
            AttendanceState.Failed,
            AttendanceState.Expired,
            AttendanceState.Unknown,
        ),
        // Leaving Unknown is only legal after an upstream status query:
        // signed -> Succeeded, explicitly not signed -> AwaitingConfirmation,
        // query failure keeps Unknown.
        AttendanceState.Unknown to setOf(
            AttendanceState.Succeeded,
            AttendanceState.Failed,
            AttendanceState.AwaitingConfirmation,
            AttendanceState.Expired,
        ),
        AttendanceState.Succeeded to emptySet(),
        AttendanceState.Failed to emptySet(),
        AttendanceState.Expired to emptySet(),
    )

    fun canTransition(from: AttendanceState, to: AttendanceState): Boolean =
        allowed[from]?.contains(to) == true

    val terminal: Set<AttendanceState> = setOf(
        AttendanceState.Succeeded,
        AttendanceState.Failed,
        AttendanceState.Expired,
    )
}

object AttendancePayloadRules {
    /** Returns a user-facing reason when the payload cannot be submitted. */
    fun validate(kind: AttendanceKind, payload: AttendancePayload?): String? {
        if (payload == null) return "请填写签到信息"
        val matching = when (kind) {
            AttendanceKind.Normal -> payload is AttendancePayload.Normal
            AttendanceKind.Code -> payload is AttendancePayload.Code
            AttendanceKind.Location -> payload is AttendancePayload.Location
            AttendanceKind.Photo -> payload is AttendancePayload.Photo
            AttendanceKind.Gesture -> payload is AttendancePayload.Gesture
            AttendanceKind.Qr -> payload is AttendancePayload.Qr
            AttendanceKind.SignOut -> payload is AttendancePayload.SignOut
        }
        if (!matching) return "签到信息类型与活动不匹配"
        return when (payload) {
            is AttendancePayload.Code -> if (payload.code.isBlank()) "请输入签到码" else null
            is AttendancePayload.Location -> when {
                payload.latitude !in -90.0..90.0 || payload.longitude !in -180.0..180.0 -> "定位结果无效"
                payload.latitude == 0.0 && payload.longitude == 0.0 -> "定位结果无效"
                else -> null
            }
            is AttendancePayload.Photo -> if (payload.path.isBlank()) "请先拍摄照片" else null
            is AttendancePayload.Gesture -> when {
                payload.pattern.length < 4 -> "手势至少连接 4 个点"
                payload.pattern.toSet().size != payload.pattern.length -> "手势不能重复经过同一点"
                payload.pattern.any { it !in '1'..'9' } -> "手势包含无效点位"
                else -> null
            }
            is AttendancePayload.Qr -> if (payload.raw.isBlank()) "请扫描或输入二维码内容" else null
            else -> null
        }
    }
}

object AttendanceFingerprint {
    private val whitespace = Regex("\\s+")

    /**
     * ADR-006: type | courseId | activityId | 5-minute UTC bucket | signature.
     * The value is computed once at discovery and never rewritten.
     */
    fun of(
        kind: AttendanceKind,
        courseId: String,
        activityId: String,
        startedAt: Long,
        signature: String,
    ): String {
        fun normalize(value: String) = value.trim().lowercase().replace(whitespace, " ")
        val bucket = startedAt / FIVE_MINUTES_MS
        val raw = listOf(
            kind.name,
            normalize(courseId),
            normalize(activityId),
            bucket.toString(),
            normalize(signature),
        ).joinToString("|")
        return MessageDigest.getInstance("SHA-256")
            .digest(raw.toByteArray())
            .joinToString("") { "%02x".format(it) }
    }

    private const val FIVE_MINUTES_MS = 5L * 60L * 1000L
}
