package app.coursepilot.android.data.attendance

import app.coursepilot.chaoxing.ChaoxingAttendanceSource
import app.coursepilot.model.AttendanceFingerprint
import app.coursepilot.model.AttendanceKind
import app.coursepilot.model.OperationError
import app.coursepilot.model.OperationResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Adapter from the Chaoxing discovery endpoint to the account-scoped domain.
 * Failures stay typed; a parse failure for one course never becomes an empty
 * list that would hide new activities.
 */
class ChaoxingAttendanceAdapter(
    private val source: ChaoxingAttendanceSource = ChaoxingAttendanceSource(),
) : AttendanceSource {

    override suspend fun discover(
        accountId: String,
        accountLabel: String,
        cookieHeader: String,
        courses: List<CourseRef>,
    ): OperationResult<List<DiscoveredAttendance>> = withContext(Dispatchers.IO) {
        if (courses.isEmpty()) return@withContext OperationResult.Success(emptyList())
        val discovered = LinkedHashMap<String, DiscoveredAttendance>()
        var lastFailure: OperationError? = null
        for (course in courses.take(MAX_COURSES_PER_CYCLE)) {
            when (val list = source.loadActivities(cookieHeader, course.remoteId, course.classId)) {
                is OperationResult.Failure -> {
                    lastFailure = list.error
                    if (list.error == OperationError.SessionExpired ||
                        list.error == OperationError.RateLimited ||
                        list.error == OperationError.NoNetwork
                    ) {
                        return@withContext OperationResult.Failure(list.error)
                    }
                }
                is OperationResult.Success -> {
                    for (activity in list.value) {
                        val info = source.loadActivityInfo(cookieHeader, activity.activeId)
                        if (info is OperationResult.Failure &&
                            (info.error == OperationError.SessionExpired ||
                                info.error == OperationError.RateLimited ||
                                info.error == OperationError.NoNetwork)
                        ) {
                            return@withContext OperationResult.Failure(info.error)
                        }
                        val details = (info as? OperationResult.Success)?.value
                        val kind = if (details?.isSignOut == true) {
                            AttendanceKind.SignOut
                        } else {
                            ChaoxingAttendanceSource.kindOf(
                                details?.otherId ?: activity.otherId,
                                details?.ifPhoto ?: activity.ifPhoto,
                            )
                        } ?: continue
                        val fingerprint = AttendanceFingerprint.of(
                            kind = kind,
                            courseId = course.remoteId,
                            activityId = activity.activeId,
                            startedAt = activity.startTime,
                            signature = course.teacher ?: course.name,
                        )
                        discovered[activity.activeId] = DiscoveredAttendance(
                            accountId = accountId,
                            accountLabel = accountLabel,
                            upstreamId = activity.activeId,
                            fingerprint = fingerprint,
                            courseRemoteId = course.remoteId,
                            classId = course.classId,
                            courseName = course.name,
                            title = activity.title,
                            kind = kind,
                            startedAt = activity.startTime,
                            expiresAt = activity.expiresAt,
                        )
                    }
                }
            }
        }
        if (discovered.isEmpty() && lastFailure == OperationError.Parse) {
            OperationResult.Failure(OperationError.Parse)
        } else {
            OperationResult.Success(discovered.values.toList())
        }
    }

    private companion object {
        const val MAX_COURSES_PER_CYCLE = 20
    }
}
