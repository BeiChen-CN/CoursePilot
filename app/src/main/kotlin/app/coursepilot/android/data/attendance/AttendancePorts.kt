package app.coursepilot.android.data.attendance

import app.coursepilot.model.OperationResult

data class DiscoveredAttendance(
    val accountId: String,
    val accountLabel: String,
    val upstreamId: String?,
    val fingerprint: String,
    val courseRemoteId: String,
    val classId: String?,
    val courseName: String,
    val title: String,
    val kind: app.coursepilot.model.AttendanceKind,
    val startedAt: Long,
    val expiresAt: Long?,
)

/** Upstream status answer used to leave Unknown without resubmitting. */
enum class AttendanceUpstreamStatus { Signed, NotSigned, Unknown }

sealed interface AttendanceSubmitResult {
    data object Signed : AttendanceSubmitResult
    data object Expired : AttendanceSubmitResult
    data class Rejected(val message: String) : AttendanceSubmitResult
    data object Ambiguous : AttendanceSubmitResult
}

interface AttendanceSource {
    suspend fun discover(
        accountId: String,
        accountLabel: String,
        cookieHeader: String,
        courses: List<CourseRef>,
    ): OperationResult<List<DiscoveredAttendance>>
}

data class CourseRef(
    val remoteId: String,
    val classId: String,
    val name: String,
    val teacher: String?,
)

data class AttendanceAccount(
    val accountId: String,
    val upstreamUid: String,
    val schoolFid: String,
    val displayName: String,
)

data class LocationRequirement(
    val latitude: Double,
    val longitude: Double,
    val address: String?,
    val rangeMeters: Float?,
)

data class AttendanceTarget(
    val courseRemoteId: String,
    val classId: String?,
    val activeId: String,
    val account: AttendanceAccount,
)

data class BatchAccountResult(
    val accountId: String,
    val accountLabel: String,
    val state: app.coursepilot.model.AttendanceState,
    val message: String?,
)

data class AttendanceStatusQuery(    val eventId: String,
    val upstreamId: String?,
    val courseRemoteId: String,
    val classId: String?,
    val account: AttendanceAccount,
)

interface AttendanceSubmitter {
    suspend fun submit(
        claim: app.coursepilot.model.AttendanceClaim,
        account: AttendanceAccount,
        cookieHeader: String,
    ): AttendanceSubmitResult

    suspend fun queryStatus(query: AttendanceStatusQuery, cookieHeader: String): AttendanceUpstreamStatus

    suspend fun loadLocationRequirement(
        target: AttendanceTarget,
        cookieHeader: String,
    ): app.coursepilot.model.OperationResult<LocationRequirement>
}
