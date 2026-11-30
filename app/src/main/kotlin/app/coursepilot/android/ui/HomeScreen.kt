package app.coursepilot.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.coursepilot.model.CourseCache
import app.coursepilot.model.LocalStatistics
import app.coursepilot.model.SessionState
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun HomeScreen(
    modifier: Modifier,
    sessionLabel: String?,
    schoolName: String?,
    accountCount: Int,
    sessionState: SessionState?,
    validating: Boolean,
    loginError: String?,
    courseCache: CourseCache,
    courseError: String?,
    syncing: Boolean,
    stats: LocalStatistics,
    onSyncCourses: () -> Unit,
    onManageAccounts: () -> Unit,
    onLogin: () -> Unit,
    onOpenCourse: (app.coursepilot.model.Course) -> Unit,
    onOpenCourses: (() -> Unit)? = null,
    onOpenAttendance: (() -> Unit)? = null,
    onOpenTasks: (() -> Unit)? = null,
) {
    val courses = courseCache.courses
    val cachedAt = courseCache.cachedAt
    LazyColumn(
        modifier = modifier,
        contentPadding = ScreenContentPadding(bottom = 150.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        when {
            validating && sessionLabel == null -> item(key = "validating") {
                InfoCard {
                    Text("正在恢复登录状态…", style = MiuixTheme.textStyles.title4)
                    Text(
                        "正在确认账号信息，请稍候。",
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            }
            sessionLabel == null -> {
                item(key = "welcome") {
                    InfoCard {
                        Text("登录学习通账号", style = MiuixTheme.textStyles.title3)
                        Text(
                            "登录后同步课程。密码仅在官方页面输入，应用不会保存。",
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                        Button(
                            onClick = onLogin,
                            colors = ButtonDefaults.buttonColorsPrimary(),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) { Text("登录学习通") }
                    }
                }
                if (loginError != null) {
                    item(key = "loginError") { LoginIssueCard(loginError = loginError, onLogin = onLogin) }
                }
            }
            else -> {
                if (loginError != null) {
                    item(key = "loginError") { LoginIssueCard(loginError = loginError, onLogin = onLogin) }
                }
                if (sessionState == SessionState.Expired || sessionState == SessionState.Missing) {
                    item(key = "sessionIssue") {
                        InfoCard {
                            Text("需要重新登录", style = MiuixTheme.textStyles.title4)
                            Text(
                                if (sessionState == SessionState.Missing) {
                                    "此账号没有保存的登录会话，恢复备份后需要重新登录。"
                                } else {
                                    "学习通会话已失效。该账号已暂停同步，其他账号不受影响。"
                                },
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.error,
                            )
                            Button(
                                onClick = onManageAccounts,
                                colors = ButtonDefaults.buttonColorsPrimary(),
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            ) { Text("管理账号并重新登录") }
                        }
                    }
                }
                item(key = "account") {
                    SectionTitle("当前账号")
                    Card(modifier = Modifier.fillMaxWidth()) {
                        ArrowPreference(
                            title = sessionLabel,
                            summary = buildString {
                                append(schoolName?.takeIf { it.isNotBlank() } ?: "学习通账号")
                                if (accountCount > 1) append(" · 共 $accountCount 个账号")
                                append(" · 点击切换")
                            },
                            onClick = onManageAccounts,
                        )
                    }
                }
                item(key = "stats") {
                    SectionTitle("本地统计 · 本周")
                    InfoCard {
                        KeyValueRow("学习时长", "${stats.weekStudyMinutes} 分钟")
                        KeyValueRow(
                            "签到",
                            if (stats.attendanceTotal == 0) "暂无记录" else "${stats.attendanceSucceeded}/${stats.attendanceTotal} 成功",
                        )
                        KeyValueRow(
                            "同步失败",
                            stats.failures.takeIf { it.isNotEmpty() }
                                ?.entries?.joinToString(" · ") { "${it.key} ${it.value}" }
                                ?: "无",
                        )
                        Text(
                            "统计来自本机记录。学习时长会在学习任务接入后累计。",
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                }
                item(key = "coursesOverview") {
                    InfoCard {
                        Text("我的课程", style = MiuixTheme.textStyles.title3)
                        Text(
                            when {
                                courses.isEmpty() && courseCache.cachedAt != null -> "上次同步没有课程"
                                courses.isEmpty() -> "同步课程，开始查看学习内容。"
                                else -> "已载入 ${courses.size} 门课程"
                            },
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                        if (cachedAt != null) {
                            Text(
                                cacheLabel(cachedAt, courseCache.stale),
                                style = MiuixTheme.textStyles.footnote1,
                                color = if (courseCache.stale) MiuixTheme.colorScheme.error
                                else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        }
                        Button(
                            onClick = onSyncCourses,
                            enabled = !syncing,
                            colors = ButtonDefaults.buttonColorsPrimary(),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) { Text(if (syncing) "正在同步课程…" else "同步课程") }
                    }
                }
                if (courseError != null) {
                    item(key = "courseError") {
                        InfoCard {
                            Text("课程同步未完成", style = MiuixTheme.textStyles.title4)
                            Text(courseError, style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.error)
                            Text(
                                "可以再次同步。已载入的课程仍可查看。",
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        }
                    }
                }
                if (onOpenAttendance != null || onOpenTasks != null) {
                    item(key = "shortcuts") {
                        SectionTitle("快捷入口")
                        Card(modifier = Modifier.fillMaxWidth()) {
                            if (onOpenAttendance != null) {
                                ArrowPreference(
                                    title = "签到",
                                    summary = "查看待处理活动与签到方式",
                                    onClick = onOpenAttendance,
                                )
                            }
                            if (onOpenTasks != null) {
                                ArrowPreference(
                                    title = "学习任务",
                                    summary = "运行中、队列与学习记录",
                                    onClick = onOpenTasks,
                                )
                            }
                        }
                    }
                }
                if (courses.isEmpty() && !syncing && courseError == null) {
                    item(key = "emptyCourses") {
                        EmptyState(title = "还没有课程", description = "点击上方“同步课程”，获取当前账号的课程列表。")
                    }
                }
                if (courses.isNotEmpty()) {
                    item(key = "courseTitle") { SectionTitle("课程速览") }
                    items(
                        items = if (onOpenCourses != null) courses.take(3) else courses,
                        key = { courseListKey(it) },
                        contentType = { "course" },
                    ) { course ->
                        CourseCard(course = course, onClick = { onOpenCourse(course) })
                    }
                    if (onOpenCourses != null) {
                        item(key = "allCourses") {
                            Card(modifier = Modifier.fillMaxWidth()) {
                                ArrowPreference(
                                    title = "查看全部课程",
                                    summary = "搜索课程、筛选进度并查看课程内容",
                                    onClick = onOpenCourses,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LoginIssueCard(loginError: String, onLogin: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("登录需要处理", style = MiuixTheme.textStyles.title4)
            Text(loginError, style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.error)
            Button(onClick = onLogin, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("重新登录") }
        }
    }
}
