package app.coursepilot.model

enum class SessionState { Active, Expired, Missing }

enum class AttendanceState {
    Discovered,
    AwaitingConfirmation,
    Submitting,
    Succeeded,
    Failed,
    Expired,
    Unknown,
}

data class Account(
    val id: String,
    val schoolFid: String,
    val upstreamUid: String,
    val displayName: String,
    val schoolName: String,
    val sessionState: SessionState,
    val createdAt: Long,
)
