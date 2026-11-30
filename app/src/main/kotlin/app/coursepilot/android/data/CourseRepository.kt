package app.coursepilot.android.data

import androidx.room.withTransaction
import app.coursepilot.chaoxing.ChaoxingCourseSource
import app.coursepilot.database.CourseEntity
import app.coursepilot.database.CoursePilotDatabase
import app.coursepilot.model.Course
import app.coursepilot.model.CourseCache
import app.coursepilot.model.OperationError
import app.coursepilot.model.OperationResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class CourseRepository(
    private val db: CoursePilotDatabase,
    private val source: ChaoxingCourseSource = ChaoxingCourseSource(),
) {

    fun observe(accountId: String): Flow<CourseCache> =
        kotlinx.coroutines.flow.combine(
            db.courseDao().observeForAccount(accountId),
            db.statDao().observeLastSync(accountId),
        ) { rows, lastSync ->
            CourseCache.of(
                courses = rows.map { it.toModel() },
                cachedAt = listOfNotNull(rows.maxOfOrNull { it.cachedAt }, lastSync).maxOrNull(),
            )
        }

    suspend fun courseCount(accountId: String): Int = db.courseDao().forAccount(accountId).size

    /**
     * Refreshes the cache only on success. A failed sync keeps the previous
     * snapshot readable and marked with its original cache time.
     */
    suspend fun refresh(accountId: String, cookieHeader: String): OperationResult<Int> =
        when (val result = source.loadCourses(cookieHeader)) {
            is OperationResult.Success -> {
                val now = System.currentTimeMillis()
                val rows = result.value.map { it.toEntity(accountId, now) }
                db.withTransaction {
                    db.courseDao().deleteForAccount(accountId)
                    db.courseDao().insertAll(rows)
                }
                OperationResult.Success(rows.size)
            }
            is OperationResult.Failure -> OperationResult.Failure(result.error)
        }

    private fun Course.toEntity(accountId: String, cachedAt: Long): CourseEntity = CourseEntity(
        id = "$accountId|$remoteId|${classId.orEmpty()}",
        accountId = accountId,
        remoteId = remoteId,
        type = "course",
        name = name,
        teacher = teacher,
        progressPercent = progressPercent,
        classId = classId,
        cpi = cpi,
        cachedAt = cachedAt,
    )
}

internal fun OperationError.category(): String = when (this) {
    OperationError.NoNetwork, OperationError.Timeout -> "network"
    OperationError.SessionExpired -> "session"
    OperationError.RateLimited -> "rate"
    OperationError.Parse, OperationError.Unsupported,
    OperationError.TeacherLocationUnavailable -> "parse"
    is OperationError.Http -> "http"
    is OperationError.Unknown -> "unknown"
}
