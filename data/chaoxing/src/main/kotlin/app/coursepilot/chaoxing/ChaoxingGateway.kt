package app.coursepilot.chaoxing

import app.coursepilot.model.Course
import app.coursepilot.model.CourseDetail
import app.coursepilot.model.OperationResult
import app.coursepilot.model.SessionInfo

/**
 * The only entry point to upstream Chaoxing. Every method is account-scoped:
 * the gateway resolves the account's cookie jar and never reuses another
 * account's session.
 */
interface ChaoxingGateway {
    suspend fun validateSession(accountId: String): OperationResult<SessionInfo>
    suspend fun loadCourses(accountId: String): OperationResult<List<Course>>
    suspend fun loadCourseDetail(accountId: String, courseId: String): OperationResult<CourseDetail>
}
