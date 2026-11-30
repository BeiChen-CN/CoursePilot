package app.coursepilot.android.data

import androidx.room.withTransaction
import app.coursepilot.chaoxing.ChaoxingAcademicSource
import app.coursepilot.database.CoursePilotDatabase
import app.coursepilot.model.AcademicItemType
import app.coursepilot.model.Course
import app.coursepilot.model.OperationResult

class AcademicRepository(
    private val db: CoursePilotDatabase,
    private val reminders: ReminderMaintenance,
    private val source: ChaoxingAcademicSource = ChaoxingAcademicSource(),
) {
    /**
     * Refreshes the read-only academic index for one course: assignments,
     * exams, materials, grades and discussions. Task points are written by the
     * learning task-point loader. Categories not returned by upstream are
     * left empty rather than filled with guesses.
     */
    suspend fun refresh(
        accountId: String,
        course: Course,
        cookieHeader: String,
    ): OperationResult<Int> {
        val result = source.loadCourseItems(accountId, course, cookieHeader)
        if (result is OperationResult.Failure) return result
        val snapshot = (result as OperationResult.Success).value
        db.withTransaction {
            snapshot.loadedTypes.forEach { type ->
                db.academicDao().deleteCategory(accountId, course.remoteId, type.name)
            }
            if (snapshot.items.isNotEmpty()) {
                db.academicDao().insertAll(snapshot.items.map { it.toEntity() })
            }
        }
        reminders.rebuildAll()
        return OperationResult.Success(snapshot.items.size)
    }
}
