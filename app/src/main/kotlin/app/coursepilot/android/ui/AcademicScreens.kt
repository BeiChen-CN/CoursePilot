package app.coursepilot.android.ui

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.coursepilot.model.Course
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val courseFilters = listOf("全部", "未完成", "已完成", "进度未知")
private val academicCategories = listOf("任务点", "资料", "作业", "考试", "成绩", "讨论")

@Composable
fun CoursesScreen(
    modifier: Modifier,
    courses: List<Course>,
    onOpenCourse: (Course) -> Unit,
    onSyncCourses: (() -> Unit)? = null,
    onLogin: (() -> Unit)? = null,
    syncing: Boolean = false,
    courseError: String? = null,
    cachedAt: Long? = null,
    stale: Boolean = false,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableIntStateOf(0) }
    val visibleCourses = remember(courses, query, filter) {
        val search = query.trim()
        courses.filter { course ->
            val progress = course.progressPercent?.takeIf { it in 0..100 }
            val matchesSearch = search.isEmpty() || course.name.contains(search, ignoreCase = true) ||
                course.teacher.orEmpty().contains(search, ignoreCase = true)
            val matchesFilter = when (filter) {
                1 -> progress != null && progress < 100
                2 -> progress == 100
                3 -> progress == null
                else -> true
            }
            matchesSearch && matchesFilter
        }
    }
    LazyColumn(
        modifier = modifier,
        contentPadding = ScreenContentPadding(bottom = 150.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "search") {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                TextField(
                    value = query,
                    onValueChange = { query = it },
                    label = "搜索课程或教师",
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                )
                ScreenTabs(labels = courseFilters, selectedIndex = filter, onSelected = { filter = it })
            }
        }
        if (cachedAt != null) {
            item(key = "cacheState") {
                Text(
                    cacheLabel(cachedAt, stale),
                    style = MiuixTheme.textStyles.footnote1,
                    color = if (stale) MiuixTheme.colorScheme.error
                    else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
            }
        }
        if (syncing) {
            item(key = "syncing") {
                InfoCard {
                    Text("正在同步课程…", style = MiuixTheme.textStyles.body1)
                    Text(
                        "同步完成后，列表会自动更新。",
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            }
        }
        if (courseError != null) {
            item(key = "syncError") {
                InfoCard {
                    Text("课程同步未完成", style = MiuixTheme.textStyles.title4)
                    Text(courseError, style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.error)
                    if (onSyncCourses != null) {
                        Button(onClick = onSyncCourses, enabled = !syncing, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                            Text("重新同步")
                        }
                    }
                }
            }
        }
        when {
            courses.isEmpty() && !syncing && courseError == null -> item(key = "empty") {
                EmptyState(
                    title = "还没有课程",
                    description = "登录学习通账号并同步课程后，在这里查找课程、查看课程内容。",
                    actionLabel = when {
                        onSyncCourses != null -> "同步课程"
                        onLogin != null -> "登录账号"
                        else -> null
                    },
                    onAction = onSyncCourses ?: onLogin,
                )
            }
            courses.isNotEmpty() && visibleCourses.isEmpty() -> item(key = "noMatches") {
                EmptyState(
                    title = "没有符合条件的课程",
                    description = "试试其他课程名、教师姓名，或清除筛选。进度筛选只使用已同步的课程进度。",
                    actionLabel = "清除搜索与筛选",
                    onAction = { query = ""; filter = 0 },
                )
            }
            visibleCourses.isNotEmpty() -> {
                item(key = "count") { SectionTitle("我的课程 · ${visibleCourses.size}") }
                items(items = visibleCourses, key = { courseListKey(it) }, contentType = { "course" }) { course ->
                    CourseCard(course = course, onClick = { onOpenCourse(course) })
                }
            }
        }
    }
}

internal fun courseListKey(course: Course): String = "${course.remoteId}:${course.classId.orEmpty()}"

@Composable
internal fun CourseCard(course: Course, onClick: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), onClick = onClick) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(course.name, style = MiuixTheme.textStyles.title4)
            Text(
                course.teacher?.takeIf { it.isNotBlank() } ?: "教师信息未提供",
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            CourseProgress(course)
        }
    }
}

@Composable
private fun CourseProgress(course: Course) {
    val progress = course.progressPercent?.takeIf { it in 0..100 }
    if (progress != null) {
        Text("课程进度 $progress%", style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.primary)
        LinearProgressIndicator(progress = progress / 100f, modifier = Modifier.fillMaxWidth())
    } else {
        Text(
            "尚无进度信息",
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
    }
}

@Composable
fun CourseDetailScreen(
    modifier: Modifier,
    course: Course?,
    items: List<app.coursepilot.model.AcademicItem> = emptyList(),
    cachedAt: Long? = null,
    onOpenOfficial: (() -> Unit)? = null,
    learningPoints: List<app.coursepilot.android.data.learning.LearningPoint> = emptyList(),
    learningPointsLoading: Boolean = false,
    learningPointsError: String? = null,
    learningPointsNotice: String? = null,
    onLoadLearningPoints: (() -> Unit)? = null,
    onEnqueuePoint: ((app.coursepilot.android.data.learning.LearningPoint) -> Unit)? = null,
) {
    var category by rememberSaveable(course?.remoteId, course?.classId) { mutableIntStateOf(0) }
    val courseLearningPoints = remember(learningPoints, course?.remoteId) {
        val requested = course?.remoteId
        if (requested == null) emptyList()
        else learningPoints.filter { it.courseRemoteId.isBlank() || it.courseRemoteId == requested }
    }
    val context = LocalContext.current
    val calendarItems = remember(items) {
        items.filter { it.dueAt != null && it.type in setOf(
            app.coursepilot.model.AcademicItemType.Assignment,
            app.coursepilot.model.AcademicItemType.Exam,
        ) }
    }
    val calendarLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/calendar"),
    ) { uri ->
        if (uri != null && course != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { stream ->
                    stream.write(buildCourseIcs(course, calendarItems).toByteArray())
                }
            }
        }
    }
    LazyColumn(
        modifier = modifier,
        contentPadding = ScreenContentPadding(bottom = 40.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (course == null) {
            item(key = "missingCourse") {
                EmptyState(title = "未选择课程", description = "返回课程列表，选择要查看的课程。")
            }
        } else {
            item(key = "overview") {
                InfoCard {
                    Text(course.name, style = MiuixTheme.textStyles.title3)
                    Text(
                        course.teacher?.takeIf { it.isNotBlank() } ?: "教师信息未提供",
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                    CourseProgress(course)
                    if (cachedAt != null) {
                        Text(
                            cacheLabel(cachedAt, false),
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                    if (onOpenOfficial != null) {
                        Button(
                            onClick = onOpenOfficial,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) { Text("打开学习通官方页面") }
                    }
                    if (calendarItems.isNotEmpty()) {
                        Button(
                            onClick = { calendarLauncher.launch("${course.name}-截止.ics") },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) { Text("导出截止日历 (.ics)") }
                    }
                }
            }
            item(key = "learning") {
                InfoCard {
                    Text("学习任务点", style = MiuixTheme.textStyles.title4)
                    Text(
                        "视频、阅读、文档、音频可加入队列；测验和直播需在官方页面手动完成。",
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                    learningPointsNotice?.let {
                        Text(it, style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.primary)
                    }
                    when {
                        learningPointsLoading -> Text(
                            "正在读取任务点…",
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                        learningPointsError != null -> {
                            Text(
                                learningPointsError,
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.error,
                            )
                            if (onLoadLearningPoints != null) {
                                Button(
                                    onClick = onLoadLearningPoints,
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                ) { Text("重新读取任务点") }
                            }
                        }
                        courseLearningPoints.isEmpty() -> {
                            if (onLoadLearningPoints != null) {
                                Button(
                                    onClick = onLoadLearningPoints,
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                ) { Text("读取章节任务点") }
                            }
                        }
                        else -> courseLearningPoints.forEach { point ->
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(point.title, style = MiuixTheme.textStyles.body1)
                                    Text(
                                        buildString {
                                            append(point.type.label)
                                            if (!point.type.supported) append(" · 首版不支持")
                                            if (point.completed) append(" · 已完成")
                                            point.durationSeconds?.let { append(" · ${it / 60} 分钟") }
                                        },
                                        style = MiuixTheme.textStyles.footnote1,
                                        color = if (point.type.supported) {
                                            MiuixTheme.colorScheme.onSurfaceVariantSummary
                                        } else {
                                            MiuixTheme.colorScheme.error
                                        },
                                    )
                                }
                                if (onEnqueuePoint != null && point.type.supported && !point.completed) {
                                    Button(
                                        onClick = { onEnqueuePoint(point) },
                                        modifier = Modifier.heightIn(min = 48.dp),
                                    ) { Text("加入队列") }
                                }
                            }
                        }
                    }
                }
            }
            item(key = "categories") {
                ScreenTabs(labels = academicCategories, selectedIndex = category, onSelected = { category = it })
            }
            val type = academicCategoryTypes[category]
            val visible = items.filter { it.type == type }
            if (visible.isEmpty()) {
                item(key = "categoryEmpty") {
                    val label = academicCategories[category]
                    val guidance = when (category) {
                        0 -> "同步课程后，视频、阅读等任务点的完成状态会显示在这里。"
                        1 -> "课程文件的名称与大小会显示在这里。"
                        2 -> "作业要求、截止时间与提交状态会显示在这里，并用于截止提醒。"
                        3 -> "考试时间、时长与参加方式会显示在这里。"
                        4 -> "成绩与占比以学校或教师发布的结果为准。"
                        else -> "讨论主题与回复数量会显示在这里。"
                    }
                    EmptyState(title = "尚无${label}数据", description = guidance)
                }
            } else {
                item(key = "categoryCount") { SectionTitle("${academicCategories[category]} · ${visible.size}") }
                items(items = visible, key = { it.id }, contentType = { "academic" }) { item ->
                    AcademicItemCard(item)
                }
            }
        }
    }
}

internal fun buildCourseIcs(
    course: Course,
    items: List<app.coursepilot.model.AcademicItem>,
): String {
    val formatter = java.text.SimpleDateFormat("yyyyMMdd'T'HHmmss'Z'", java.util.Locale.US)
        .apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }
    val now = formatter.format(java.util.Date())
    fun escape(value: String): String = value
        .replace("\\", "\\\\")
        .replace(";", "\\;")
        .replace(",", "\\,")
        .replace("\n", "\\n")
    return buildString {
        appendLine("BEGIN:VCALENDAR")
        appendLine("VERSION:2.0")
        appendLine("PRODID:-//CoursePilot//Course Deadline//CN")
        appendLine("CALSCALE:GREGORIAN")
        items.forEach { item ->
            val due = item.dueAt ?: return@forEach
            appendLine("BEGIN:VEVENT")
            appendLine("UID:${item.id.hashCode().toUInt()}@coursepilot")
            appendLine("DTSTAMP:$now")
            appendLine("DTSTART:${formatter.format(java.util.Date(due))}")
            appendLine("DTEND:${formatter.format(java.util.Date(due + 3_600_000L))}")
            appendLine("SUMMARY:${escape(item.title)}")
            appendLine(
                "DESCRIPTION:${escape("${course.name} · ${item.type.label}")}",
            )
            appendLine("END:VEVENT")
        }
        appendLine("END:VCALENDAR")
    }
}

private val academicCategoryTypes = listOf(
    app.coursepilot.model.AcademicItemType.TaskPoint,
    app.coursepilot.model.AcademicItemType.Material,
    app.coursepilot.model.AcademicItemType.Assignment,
    app.coursepilot.model.AcademicItemType.Exam,
    app.coursepilot.model.AcademicItemType.Grade,
    app.coursepilot.model.AcademicItemType.Discussion,
)

@Composable
private fun AcademicItemCard(item: app.coursepilot.model.AcademicItem) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(item.title, style = MiuixTheme.textStyles.title4)
            val detail = buildList {
                item.subtitle?.takeIf { it.isNotBlank() }?.let { add(it) }
                item.dueAt?.let { add("截止 ${formatTime(it)}") }
                if (item.submitted) add("已提交")
                item.startsAt?.let { add("开始 ${formatTime(it)}") }
                item.durationMinutes?.let { add("$it 分钟") }
                item.progressPercent?.let { add("进度 $it%") }
                item.score?.let { add("成绩 $it") }
                item.weight?.let { add("占比 $it") }
                item.author?.let { add("发起人 $it") }
                item.replies?.let { add("$it 条回复") }
                item.sizeLabel?.let { add(it) }
                if (item.completed) add("已完成")
            }
            if (detail.isNotEmpty()) {
                Text(
                    detail.joinToString(" · "),
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
        }
    }
}
