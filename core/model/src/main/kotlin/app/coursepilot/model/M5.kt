package app.coursepilot.model

enum class AcademicItemType(val label: String) {
    TaskPoint("任务点"),
    Material("资料"),
    Assignment("作业"),
    Exam("考试"),
    Grade("成绩"),
    Discussion("讨论"),
}

data class AcademicItem(
    val id: String,
    val accountId: String,
    val courseRemoteId: String,
    val type: AcademicItemType,
    val remoteId: String,
    val title: String,
    val subtitle: String? = null,
    val dueAt: Long? = null,
    val submitted: Boolean = false,
    val startsAt: Long? = null,
    val durationMinutes: Int? = null,
    val completed: Boolean = false,
    val progressPercent: Int? = null,
    val score: String? = null,
    val weight: String? = null,
    val author: String? = null,
    val replies: Int? = null,
    val sizeLabel: String? = null,
    val cachedAt: Long,
)

data class CourseCache(
    val courses: List<Course> = emptyList(),
    val cachedAt: Long? = null,
    val stale: Boolean = false,
) {
    companion object {
        const val TTL_MS = 24L * 60L * 60L * 1000L
        val Empty = CourseCache()

        fun of(courses: List<Course>, cachedAt: Long?, now: Long = System.currentTimeMillis()): CourseCache {
            if (courses.isEmpty()) return CourseCache(emptyList(), cachedAt, false)
            return CourseCache(courses, cachedAt, cachedAt == null || now - cachedAt > TTL_MS)
        }
    }
}

enum class MessageType(val label: String) {
    Attendance("签到"),
    Deadline("截止日期"),
    Study("学习任务"),
    Service("后台服务"),
    Session("账号"),
}

data class AppMessage(
    val id: String,
    val deliveryKey: String,
    val accountId: String?,
    val accountLabel: String?,
    val type: MessageType,
    val title: String,
    val body: String,
    val createdAt: Long,
    val read: Boolean,
)

data class LocalStatistics(
    val weekStudyMinutes: Long = 0,
    val attendanceTotal: Int = 0,
    val attendanceSucceeded: Int = 0,
    val failures: Map<String, Int> = emptyMap(),
)

/** Account creation rules, pure so they can be asserted without Android. */
object AccountPolicy {
    const val MAX_ACCOUNTS = 5

    sealed interface Decision {
        data object Create : Decision
        data object Replace : Decision
        data object LimitReached : Decision
    }

    fun key(schoolFid: String, upstreamUid: String): String = "$schoolFid\u0000$upstreamUid"

    fun decide(existingCount: Int, existingKeys: Set<String>, candidateKey: String): Decision = when {
        candidateKey in existingKeys -> Decision.Replace
        existingCount >= MAX_ACCOUNTS -> Decision.LimitReached
        else -> Decision.Create
    }
}

enum class ReminderState(val value: String) {
    Scheduled("scheduled"),
    Fired("fired"),
}

data class PlannedReminder(
    val id: String,
    val accountId: String,
    val itemKey: String,
    val dueVersion: Long,
    val offsetMinutes: Int,
    val triggerAt: Long,
    val dueAt: Long,
    val title: String,
)

/**
 * Due-date reminder planning. The identity is stable across rebuilds:
 * `itemKey + dueVersion + offsetMinutes`. A changed due date yields a new
 * version, so old alarms are cancelled during reconciliation.
 */
object ReminderPlanner {
    val OFFSET_MINUTES = listOf(72 * 60, 24 * 60, 2 * 60)

    fun itemKey(item: AcademicItem): String = when (item.type) {
        AcademicItemType.Assignment -> "assignment:${item.courseRemoteId}:${item.remoteId}"
        AcademicItemType.Exam -> "exam:${item.courseRemoteId}:${item.remoteId}"
        else -> "${item.type.name.lowercase()}:${item.courseRemoteId}:${item.remoteId}"
    }

    fun identity(itemKey: String, dueVersion: Long, offsetMinutes: Int): String =
        "$itemKey|$dueVersion|$offsetMinutes"

    fun plan(item: AcademicItem, now: Long): List<PlannedReminder> {
        if (item.type != AcademicItemType.Assignment && item.type != AcademicItemType.Exam) return emptyList()
        val dueAt = item.dueAt ?: return emptyList()
        if (item.submitted || dueAt <= now) return emptyList()
        val key = itemKey(item)
        return OFFSET_MINUTES.mapNotNull { offset ->
            val triggerAt = dueAt - offset * 60_000L
            if (triggerAt <= now) return@mapNotNull null
            PlannedReminder(
                id = identity(key, dueAt, offset),
                accountId = item.accountId,
                itemKey = key,
                dueVersion = dueAt,
                offsetMinutes = offset,
                triggerAt = triggerAt,
                dueAt = dueAt,
                title = item.title,
            )
        }
    }
}
