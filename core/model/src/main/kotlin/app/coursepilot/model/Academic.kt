package app.coursepilot.model

data class SessionInfo(
    val upstreamUid: String,
    val displayName: String,
    val schoolFid: String?,
    val schoolName: String?,
)

data class Course(
    val remoteId: String,
    val name: String,
    val teacher: String?,
    val progressPercent: Int?,
    val classId: String? = null,
    val cpi: String? = null,
)

data class CourseDetail(
    val remoteId: String,
    val name: String,
    val taskPoints: List<TaskPoint>,
    val materials: List<Material>,
    val assignments: List<Assignment>,
    val exams: List<Exam>,
    val grades: List<GradeItem>,
    val discussions: List<Discussion>,
)

enum class TaskPointType { Video, Reading, Quiz, Live, Audio, Document }

data class TaskPoint(
    val remoteId: String,
    val name: String,
    val type: TaskPointType,
    val completed: Boolean,
    val progressPercent: Int?,
)

data class Material(val remoteId: String, val name: String, val sizeLabel: String?)
data class Assignment(val remoteId: String, val title: String, val dueAt: Long?, val submitted: Boolean)
data class Exam(val remoteId: String, val title: String, val startsAt: Long?, val durationMinutes: Int?)
data class GradeItem(val name: String, val score: String, val weight: String?)
data class Discussion(val remoteId: String, val title: String, val author: String, val replies: Int)
