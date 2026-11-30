package app.coursepilot.android

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.coursepilot.android.data.AppGraph
import app.coursepilot.database.AcademicItemEntity
import app.coursepilot.database.AccountEntity
import app.coursepilot.database.CourseEntity
import app.coursepilot.database.MessageEntity
import app.coursepilot.database.StatEventEntity
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Seeds the debug variant only, so the M5 surfaces can be inspected with real
 * rows without fabricating any data in the release build.
 */
@RunWith(AndroidJUnit4::class)
class SeedUiDataTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val graph = AppGraph.get(context)

    @Test
    fun seed() = runBlocking {
        val now = System.currentTimeMillis()
        val hour = 60L * 60L * 1000L
        val first = "seed-account-1"
        val second = "seed-account-2"
        graph.database.accountDao().upsert(
            AccountEntity(first, "seed", "1", "姜北尘", "示例大学", "Expired", now - 10_000, now - 1_000),
        )
        graph.database.accountDao().upsert(
            AccountEntity(second, "seed", "2", "备用账号", "另一所大学", "Active", now - 9_000, now - 500),
        )
        graph.settings.setActiveAccountId(first)
        graph.database.courseDao().insertAll(
            listOf(
                CourseEntity(
                    id = "$first|101|201", accountId = first, remoteId = "101", type = "course",
                    name = "高等数学", teacher = "李老师", progressPercent = 42, classId = "201",
                    cpi = "seedcpi", cachedAt = now - 30 * hour,
                ),
                CourseEntity(
                    id = "$first|102|202", accountId = first, remoteId = "102", type = "course",
                    name = "大学英语", teacher = "王老师", progressPercent = 100, classId = "202",
                    cpi = "seedcpi", cachedAt = now - 30 * hour,
                ),
            ),
        )
        graph.database.academicDao().insertAll(
            listOf(
                AcademicItemEntity("$first|101|Assignment|hw1", first, "101", "Assignment", "hw1", "第一次作业",
                    dueAt = now + 50 * hour, cachedAt = now),
                AcademicItemEntity("$first|101|Assignment|hw2", first, "101", "Assignment", "hw2", "第二次作业",
                    dueAt = now + 100 * hour, submitted = true, cachedAt = now),
                AcademicItemEntity("$first|101|Exam|ex1", first, "101", "Exam", "ex1", "期中考试",
                    dueAt = now + 70 * hour, startsAt = now + 70 * hour, durationMinutes = 90, cachedAt = now),
                AcademicItemEntity("$first|101|Material|mt1", first, "101", "Material", "mt1", "课程讲义.pdf",
                    sizeLabel = "2.4 MB", cachedAt = now),
                AcademicItemEntity("$first|101|Grade|gr1", first, "101", "Grade", "gr1", "平时成绩",
                    score = "88", weight = "30%", cachedAt = now),
                AcademicItemEntity("$first|101|Discussion|ds1", first, "101", "Discussion", "ds1", "第一章讨论",
                    author = "李老师", replies = 12, cachedAt = now),
                AcademicItemEntity("$first|101|TaskPoint|tp1", first, "101", "TaskPoint", "tp1", "第一节视频",
                    completed = true, progressPercent = 100, cachedAt = now),
            ),
        )
        graph.database.messageDao().insert(
            MessageEntity(
                "seed-message-1", "seed-message-1", first, "姜北尘", "Session",
                "登录已失效", "“姜北尘”需要重新登录。其他账号不受影响。", now - 3_600_000, false,
            ),
        )
        graph.database.messageDao().insert(
            MessageEntity(
                "seed-message-2", "seed-message-2", first, "姜北尘", "Deadline",
                "第一次作业", "还有 50 小时截止。", now - 7_200_000, true,
            ),
        )
        graph.database.statDao().insert(
            StatEventEntity("seed-stat-1", first, "course_sync", 2, now - 30 * hour, "seed-sync"),
        )
        graph.database.statDao().insert(
            StatEventEntity("seed-stat-2", first, "study_minutes", 125, now - 3_600_000, "seed-study"),
        )
        graph.database.statDao().insert(
            StatEventEntity("seed-stat-3", first, "failure.network", 2, now - 1_800_000, "seed-failure"),
        )
        graph.database.attendanceDao().insert(
            listOf(
                attendanceSeed("seed-att-1", first, "act-code", "Code", "Discovered", "签到码签到", now, now + 30 * 60_000),
                attendanceSeed("seed-att-2", first, "act-loc", "Location", "AwaitingConfirmation", "位置签到", now, now + 20 * 60_000),
                attendanceSeed("seed-att-3", first, "act-photo", "Photo", "Discovered", "拍照签到", now, now + 15 * 60_000),
                attendanceSeed("seed-att-4", first, "act-gesture", "Gesture", "Discovered", "手势签到", now, now + 25 * 60_000),
                attendanceSeed("seed-att-5", first, "act-qr", "Qr", "Discovered", "二维码签到", now, now + 10 * 60_000),
                attendanceSeed("seed-att-6", first, "act-done", "Normal", "Succeeded", "课堂签到", now - 3_600_000, null)
                    .copy(resultMessage = "签到成功", submittedAt = now - 3_500_000),
                attendanceSeed("seed-att-7", first, "act-fail", "Normal", "Failed", "课堂签到", now - 7_200_000, null)
                    .copy(resultMessage = "上游返回签到失败"),
                attendanceSeed("seed-att-8", first, "act-unknown", "Normal", "Unknown", "课堂签到", now - 600_000, now + 30 * 60_000)
                    .copy(resultMessage = "提交结果未知。上游未提供签到状态查询接口，请在学习通确认。"),
                attendanceSeed("seed-att-9", first, "act-signout", "SignOut", "Discovered", "课堂签退", now, now + 30 * 60_000),
            ),
        )
        graph.reminders.rebuildAll()
        graph.database.learningDao().insert(
            app.coursepilot.database.LearningTaskEntity(
                id = "seed-learn-1", accountId = first, accountLabel = "姜北尘",
                courseRemoteId = "101", courseName = "高等数学", remoteId = "job-1",
                title = "第一节 函数与极限", type = "Video", position = 0, state = "Queued",
                durationSeconds = 1800, checkpointSeconds = 0, speed = 1f,
                chapterId = "1001", clazzId = "201", cpi = "seedcpi",
                objectId = "obj-1", jobId = "job-1", otherInfo = "nodeId_1001-rt_1",
                rt = 0.9f, createdAt = now, updatedAt = now,
            ),
        )
        graph.database.learningDao().insert(
            app.coursepilot.database.LearningTaskEntity(
                id = "seed-learn-2", accountId = first, accountLabel = "姜北尘",
                courseRemoteId = "101", courseName = "高等数学", remoteId = "job-2",
                title = "第二节 导数", type = "Video", position = 1, state = "Paused",
                durationSeconds = 2400, checkpointSeconds = 600, speed = 1.5f,
                chapterId = "1002", clazzId = "201", cpi = "seedcpi",
                objectId = "obj-2", jobId = "job-2", otherInfo = "nodeId_1002-rt_1",
                rt = 0.9f, createdAt = now, updatedAt = now,
            ),
        )
        graph.database.learningDao().insert(
            app.coursepilot.database.LearningTaskEntity(
                id = "seed-learn-3", accountId = first, accountLabel = "姜北尘",
                courseRemoteId = "101", courseName = "高等数学", remoteId = "job-3",
                title = "第三节 阅读材料", type = "Reading", position = 2, state = "Blocked",
                durationSeconds = null, checkpointSeconds = 0, speed = 1f,
                blockedReason = "阅读协议不可用；请打开页面继续",
                chapterId = "1003", clazzId = "201", cpi = "seedcpi",
                jobId = "job-3", jtoken = "jt", createdAt = now, updatedAt = now,
            ),
        )
        graph.database.learningDao().insertRun(
            app.coursepilot.database.LearningRunEntity(
                id = "seed-run-$now", taskId = "seed-learn-0", accountId = first,
                courseName = "高等数学", title = "绪论", type = "Video", state = "Completed",
                elapsedSeconds = 900, checkpointSeconds = 900, startedAt = now - 3_600_000,
                endedAt = now - 2_700_000, reason = "完成",
            ),
        )
    }

    private fun attendanceSeed(
        id: String,
        accountId: String,
        upstreamId: String,
        kind: String,
        state: String,
        title: String,
        discoveredAt: Long,
        expiresAt: Long?,
    ) = app.coursepilot.database.AttendanceEventEntity(
        id = id,
        accountId = accountId,
        upstreamEventId = upstreamId,
        fingerprint = "fp-$id",
        courseRemoteId = "101",
        classId = "201",
        accountLabel = "姜北尘",
        courseName = "高等数学",
        title = title,
        kind = kind,
        state = state,
        discoveredAt = discoveredAt,
        expiresAt = expiresAt,
        deliveryKey = "attendance:pending:$accountId:fp-$id",
    )
}
