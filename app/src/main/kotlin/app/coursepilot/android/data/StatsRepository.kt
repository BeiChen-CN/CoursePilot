package app.coursepilot.android.data

import app.coursepilot.database.CoursePilotDatabase
import app.coursepilot.database.StatEventEntity
import app.coursepilot.model.LocalStatistics
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import java.util.Calendar
import java.util.UUID

class StatsRepository(private val db: CoursePilotDatabase) {

    fun observe(now: Long = System.currentTimeMillis()): Flow<LocalStatistics> {
        val weekStart = startOfWeek(now)
        return combine(
            db.statDao().observeSum(KIND_STUDY_MINUTES, weekStart),
            db.attendanceDao().observeTotalCount(),
            db.attendanceDao().observeCountByState("Succeeded"),
            db.statDao().observeFailures(weekStart),
        ) { study, total, succeeded, failures ->
            LocalStatistics(
                weekStudyMinutes = study,
                attendanceTotal = total,
                attendanceSucceeded = succeeded,
                failures = failures.associate { failure ->
                    failureLabel(failure.kind) to failure.count
                },
            )
        }
    }

    suspend fun recordFailure(
        accountId: String?,
        category: String,
        now: Long = System.currentTimeMillis(),
    ) {
        db.statDao().insert(
            StatEventEntity(
                id = UUID.randomUUID().toString(),
                accountId = accountId,
                kind = "failure.$category",
                value = 1,
                occurredAt = now,
                // One per minute per category keeps the distribution readable.
                dedupeKey = "failure:$category:${now / 60_000L}",
            ),
        )
    }

    suspend fun recordCourseSync(accountId: String, courseCount: Int, now: Long = System.currentTimeMillis()) {
        db.statDao().insert(
            StatEventEntity(
                id = UUID.randomUUID().toString(),
                accountId = accountId,
                kind = KIND_COURSE_SYNC,
                value = courseCount.toLong(),
                occurredAt = now,
                dedupeKey = "sync:$accountId:${now / 60_000L}",
            ),
        )
    }

    suspend fun recordStudyMinutes(accountId: String, minutes: Int, now: Long = System.currentTimeMillis()) {
        if (minutes <= 0) return
        db.statDao().insert(
            StatEventEntity(
                id = UUID.randomUUID().toString(),
                accountId = accountId,
                kind = KIND_STUDY_MINUTES,
                value = minutes.toLong(),
                occurredAt = now,
                dedupeKey = "study:$accountId:${now / 60_000L}",
            ),
        )
    }

    suspend fun deleteForAccount(accountId: String) = db.statDao().deleteForAccount(accountId)

    suspend fun studyMinutesToday(now: Long = System.currentTimeMillis()): Long {
        val calendar = Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return db.statDao().sumSince(KIND_STUDY_MINUTES, calendar.timeInMillis)
    }

    suspend fun prune(now: Long = System.currentTimeMillis()) {
        db.statDao().deleteOlderThan(now - RETENTION_MS)
    }

    companion object {
        const val KIND_STUDY_MINUTES = "study_minutes"
        const val KIND_COURSE_SYNC = "course_sync"
        private const val RETENTION_MS = 365L * 24L * 60L * 60L * 1000L

        private fun failureLabel(kind: String): String = when (kind.removePrefix("failure.")) {
            "network" -> "网络"
            "http" -> "服务响应"
            "parse" -> "页面解析"
            "session" -> "登录失效"
            "rate" -> "请求频繁"
            else -> "其他"
        }

        fun startOfWeek(now: Long): Long {
            val calendar = Calendar.getInstance().apply {
                timeInMillis = now
                firstDayOfWeek = Calendar.MONDAY
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
                while (get(Calendar.DAY_OF_WEEK) != Calendar.MONDAY) {
                    add(Calendar.DAY_OF_MONTH, -1)
                }
            }
            return calendar.timeInMillis
        }
    }
}
