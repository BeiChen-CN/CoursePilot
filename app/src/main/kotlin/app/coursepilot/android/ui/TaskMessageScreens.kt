package app.coursepilot.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.coursepilot.android.data.learning.LearningRuntime
import app.coursepilot.model.LearningRun
import app.coursepilot.model.LearningState
import app.coursepilot.model.LearningTask
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val taskTabs = listOf("运行中", "队列", "历史")
private val messageTypes = listOf("全部类型", "签到", "截止日期", "学习任务", "后台服务", "账号")
private val taskSpeedOptions = (10..20).map { it / 10f }
private val taskSpeedLabels = taskSpeedOptions.map { String.format(java.util.Locale.CHINA, "%.1fx", it) }
private val queueStates = setOf(LearningState.Queued, LearningState.Paused, LearningState.Blocked)

@Composable
fun TasksScreen(
    modifier: Modifier,
    tasks: List<LearningTask> = emptyList(),
    runs: List<LearningRun> = emptyList(),
    runtime: LearningRuntime = LearningRuntime(),
    onStart: (String) -> Unit = {},
    onPause: () -> Unit = {},
    onResume: () -> Unit = {},
    onStop: () -> Unit = {},
    onMove: (String, Int) -> Unit = { _, _ -> },
    onRemove: (String) -> Unit = {},
    onSpeedChange: (String, Float) -> Unit = { _, _ -> },
    onOpenCourses: (() -> Unit)? = null,
    onOpenAutomation: (() -> Unit)? = null,
    onOpenFallback: (String) -> Unit = {},
) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val currentTask = runtime.task
        ?: tasks.firstOrNull { it.state == LearningState.Running || it.state == LearningState.Paused }
        ?: tasks.firstOrNull { it.state == LearningState.Blocked }
    val queueTasks = tasks.filter { it.state in queueStates }.sortedBy { it.position }
    val history = runs.sortedByDescending { it.startedAt }

    LazyColumn(
        modifier = modifier,
        contentPadding = ScreenContentPadding(bottom = 150.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "tabs") {
            ScreenTabs(labels = taskTabs, selectedIndex = tab, onSelected = { tab = it })
        }
        when (tab) {
            0 -> {
                runtime.message?.let { message ->
                    item(key = "runtime-message") {
                        InfoCard {
                            Text("运行提示", style = MiuixTheme.textStyles.title4)
                            Text(
                                message,
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        }
                    }
                }
                if (currentTask == null) {
                    item(key = "running-empty") {
                        EmptyState(
                            title = if (tasks.isEmpty()) "没有正在运行的任务" else "暂无运行中的任务",
                            description = if (tasks.isEmpty()) {
                                "先查看课程，选择要学习的内容并加入队列。"
                            } else {
                                "从队列开始一个任务；运行中的任务会显示在这里。"
                            },
                            actionLabel = if (onOpenCourses != null) "查看课程" else null,
                            onAction = onOpenCourses,
                        )
                    }
                } else {
                    item(key = "running-task") {
                        RunningTaskCard(
                            task = currentTask,
                            runtime = runtime,
                            onPause = onPause,
                            onResume = onResume,
                            onStop = onStop,
                            onOpenFallback = onOpenFallback,
                        )
                    }
                }
            }
            1 -> {
                if (queueTasks.isEmpty()) {
                    item(key = "queue-empty") {
                        EmptyState(
                            title = "队列为空",
                            description = "尚未添加待执行的学习任务。",
                            actionLabel = if (onOpenCourses != null) "浏览课程" else null,
                            onAction = onOpenCourses,
                        )
                    }
                } else {
                    item(key = "queue-title") { SectionTitle("待执行 · ${queueTasks.size}") }
                    itemsIndexed(
                        items = queueTasks,
                        key = { _, task -> task.id },
                        contentType = { _, _ -> "queue-task" },
                    ) { index, task ->
                        QueueTaskRow(
                            task = task,
                            index = index,
                            count = queueTasks.size,
                            onMove = onMove,
                            onRemove = onRemove,
                            onSpeedChange = onSpeedChange,
                            onStart = onStart,
                        )
                    }
                }
            }
            else -> {
                if (history.isEmpty()) {
                    item(key = "history-empty") {
                        EmptyState(
                            title = "还没有学习记录",
                            description = "完成、暂停或失败的学习任务会记录在这里。",
                            actionLabel = if (onOpenCourses != null) "查看课程进度" else null,
                            onAction = onOpenCourses,
                        )
                    }
                } else {
                    item(key = "history-title") { SectionTitle("学习记录 · ${history.size}") }
                    items(items = history, key = { it.id }, contentType = { "learning-run" }) { run ->
                        LearningRunCard(run)
                    }
                }
            }
        }
        if (onOpenAutomation != null) {
            item(key = "automation") {
                Card(modifier = Modifier.fillMaxWidth()) {
                    ArrowPreference(
                        title = "学习与自动化设置",
                        summary = "网络、电量与学习时段",
                        onClick = onOpenAutomation,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RunningTaskCard(
    task: LearningTask,
    runtime: LearningRuntime,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onStop: () -> Unit,
    onOpenFallback: (String) -> Unit,
) {
    val percent = task.progressPercent
        ?: task.durationSeconds
            ?.takeIf { it > 0 }
            ?.let { (task.checkpointSeconds.coerceAtLeast(0) * 100 / it).coerceIn(0, 100) }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                task.courseName,
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            Text(task.title, style = MiuixTheme.textStyles.title3)
            Text(
                listOfNotNull(task.type.label, task.accountLabel).joinToString(" · "),
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            if (percent != null) {
                TaskProgressBar(percent)
                Text(
                    "进度 $percent%",
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            } else {
                Text(
                    "进度待同步",
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
            Text(
                "已学 ${formatDuration(task.checkpointSeconds)} / 总时长 ${formatDuration(task.durationSeconds)}" +
                    " · ${formatSpeed(task.speed)}",
                style = MiuixTheme.textStyles.body2,
            )
            Text(
                "状态：${learningStateLabel(task.state)}",
                style = MiuixTheme.textStyles.body2,
                color = stateColor(task.state),
            )
            if (task.state == LearningState.Blocked) {
                Text(
                    task.blockedReason ?: task.errorMessage ?: runtime.message ?: "当前策略阻断了任务",
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.error,
                )
            }
            val actions = when (task.state) {
                LearningState.Running -> listOf(
                    TaskAction("暂停", primary = true, onClick = onPause),
                    TaskAction("停止", onClick = onStop),
                )
                LearningState.Paused -> listOf(
                    TaskAction("继续", primary = true, onClick = onResume),
                    TaskAction("停止", onClick = onStop),
                )
                LearningState.Blocked -> buildList {
                    val fallback = runtime.fallbackUrl
                    if (fallback != null) {
                        add(TaskAction("打开页面继续", primary = true) { onOpenFallback(fallback) })
                    }
                    add(TaskAction("停止", onClick = onStop))
                }
                else -> emptyList()
            }
            TaskActionRow(actions)
        }
    }
}

@Composable
private fun TaskProgressBar(percent: Int) {
    val fraction = percent.coerceIn(0, 100) / 100f
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(8.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(MiuixTheme.colorScheme.surfaceVariant),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(fraction)
                .fillMaxHeight()
                .background(MiuixTheme.colorScheme.primary),
        )
    }
}

@Composable
private fun QueueTaskRow(
    task: LearningTask,
    index: Int,
    count: Int,
    onMove: (String, Int) -> Unit,
    onRemove: (String) -> Unit,
    onSpeedChange: (String, Float) -> Unit,
    onStart: (String) -> Unit,
) {
    val currentIndex by rememberUpdatedState(index)
    val currentCount by rememberUpdatedState(count)
    val moveTask by rememberUpdatedState(onMove)
    var rowHeightPx by remember(task.id) { mutableIntStateOf(0) }
    var dragOffset by remember(task.id) { mutableFloatStateOf(0f) }
    val speedIndex = taskSpeedOptions.indexOfFirst { kotlin.math.abs(it - task.speed) < 0.05f }
        .coerceAtLeast(0)

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .onSizeChanged { rowHeightPx = it.height }
            .graphicsLayer { translationY = dragOffset },
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Box(
                    modifier = Modifier
                        .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                        .semantics { contentDescription = "长按拖动排序" }
                        .pointerInput(task.id) {
                            var accumulated = 0f
                            var logicalIndex = currentIndex
                            detectDragGesturesAfterLongPress(
                                onDragStart = {
                                    accumulated = 0f
                                    logicalIndex = currentIndex
                                    dragOffset = 0f
                                },
                                onDragCancel = { dragOffset = 0f },
                                onDragEnd = { dragOffset = 0f },
                                onDrag = { change, amount ->
                                    change.consume()
                                    val threshold = (rowHeightPx / 2f).coerceAtLeast(24f)
                                    accumulated += amount.y
                                    when {
                                        accumulated >= threshold -> {
                                            if (logicalIndex < currentCount - 1) {
                                                moveTask(task.id, 1)
                                                logicalIndex += 1
                                            }
                                            accumulated = 0f
                                            dragOffset = 0f
                                        }
                                        accumulated <= -threshold -> {
                                            if (logicalIndex > 0) {
                                                moveTask(task.id, -1)
                                                logicalIndex -= 1
                                            }
                                            accumulated = 0f
                                            dragOffset = 0f
                                        }
                                        else -> dragOffset = accumulated
                                    }
                                },
                            )
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text("≡", style = MiuixTheme.textStyles.title3)
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        task.courseName,
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                    Text(task.title, style = MiuixTheme.textStyles.title4)
                    Text(
                        "${task.type.label} · ${learningStateLabel(task.state)}" +
                            " · 预计 ${formatDuration(task.durationSeconds)}",
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                    if (!task.type.supported) {
                        Text(
                            "首版不支持",
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.error,
                        )
                    }
                }
            }
            OverlayDropdownPreference(
                title = "倍速",
                summary = taskSpeedLabels.getOrElse(speedIndex) { formatSpeed(task.speed) },
                showValue = false,
                items = taskSpeedLabels,
                selectedIndex = speedIndex,
                onSelectedIndexChange = { onSpeedChange(task.id, taskSpeedOptions[it]) },
            )
            val actions = buildList {
                if (task.type.supported) {
                    add(
                        TaskAction(
                            label = if (task.state == LearningState.Queued) "开始" else "继续",
                            primary = true,
                        ) { onStart(task.id) },
                    )
                }
                add(TaskAction("删除") { onRemove(task.id) })
            }
            TaskActionRow(actions)
        }
    }
}

@Composable
private fun LearningRunCard(run: LearningRun) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                run.courseName,
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            Text(run.title, style = MiuixTheme.textStyles.title4)
            Text(
                "${run.type.label} · ${learningStateLabel(run.state)}",
                style = MiuixTheme.textStyles.body2,
                color = stateColor(run.state),
            )
            Text(
                "已学 ${formatDuration(run.elapsedSeconds)} · ${formatTime(run.startedAt)}",
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            run.reason?.takeIf { it.isNotBlank() }?.let { reason ->
                Text(
                    reason,
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TaskActionRow(actions: List<TaskAction>) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        actions.forEach { action ->
            Button(
                onClick = action.onClick,
                modifier = Modifier.heightIn(min = 48.dp),
                colors = if (action.primary) {
                    ButtonDefaults.buttonColorsPrimary()
                } else {
                    ButtonDefaults.buttonColors()
                },
            ) {
                Text(action.label)
            }
        }
    }
}

private data class TaskAction(
    val label: String,
    val primary: Boolean = false,
    val onClick: () -> Unit,
)

@Composable
private fun stateColor(state: LearningState) = when (state) {
    LearningState.Running -> MiuixTheme.colorScheme.primary
    LearningState.Blocked, LearningState.Failed -> MiuixTheme.colorScheme.error
    else -> MiuixTheme.colorScheme.onSurfaceVariantSummary
}

private fun learningStateLabel(state: LearningState): String = when (state) {
    LearningState.Queued -> "排队中"
    LearningState.Running -> "运行中"
    LearningState.Paused -> "已暂停"
    LearningState.Blocked -> "已阻断"
    LearningState.Completed -> "已完成"
    LearningState.Failed -> "失败"
}

private fun formatDuration(seconds: Int?): String {
    if (seconds == null) return "未知"
    val safeSeconds = seconds.coerceAtLeast(0)
    val hours = safeSeconds / 3600
    val minutes = (safeSeconds % 3600) / 60
    val secs = safeSeconds % 60
    return if (hours > 0) {
        String.format(java.util.Locale.CHINA, "%d:%02d:%02d", hours, minutes, secs)
    } else {
        String.format(java.util.Locale.CHINA, "%02d:%02d", minutes, secs)
    }
}

private fun formatSpeed(speed: Float): String =
    String.format(java.util.Locale.CHINA, "%.1fx", speed.coerceIn(1f, 2f))

@Composable
fun MessagesScreen(
    modifier: Modifier,
    messages: List<app.coursepilot.model.AppMessage> = emptyList(),
    accounts: List<app.coursepilot.model.Account> = emptyList(),
    onMarkRead: (String) -> Unit = {},
    onMarkAllRead: () -> Unit = {},
) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var type by rememberSaveable { mutableIntStateOf(0) }
    var accountIndex by rememberSaveable { mutableIntStateOf(0) }
    val accountOptions = remember(accounts) {
        listOf("全部账号") + accounts.map { it.displayName }
    }
    val selectedAccount = accounts.getOrNull(accountIndex - 1)
    val filteredMessages = messages.filter { message ->
        val unreadMatch = tab == 0 || !message.read
        val typeMatch = type == 0 || message.type == messageTypeEntries[type - 1]
        val accountMatch = selectedAccount == null || message.accountId == null ||
            message.accountId == selectedAccount.id
        unreadMatch && typeMatch && accountMatch
    }
    val filtered = tab != 0 || type != 0 || accountIndex != 0
    val resetFilters = { tab = 0; type = 0; accountIndex = 0 }
    LazyColumn(
        modifier = modifier,
        contentPadding = ScreenContentPadding(bottom = 150.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "tabs") {
            ScreenTabs(labels = listOf("全部", "未读"), selectedIndex = tab, onSelected = { tab = it })
        }
        item(key = "filters") {
            InfoCard {
                Text("筛选消息", style = MiuixTheme.textStyles.title4)
                OverlayDropdownPreference(
                    title = "账号",
                    summary = accountOptions.getOrElse(accountIndex) { "全部账号" },
                    showValue = false,
                    items = accountOptions,
                    selectedIndex = accountIndex.coerceIn(0, accountOptions.lastIndex),
                    onSelectedIndexChange = { accountIndex = it },
                )
                Text("消息类型", style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                OverlayDropdownPreference(
                    title = "类型",
                    summary = messageTypes.getOrElse(type) { "全部类型" },
                    showValue = false,
                    items = messageTypes,
                    selectedIndex = type.coerceIn(0, messageTypes.lastIndex),
                    onSelectedIndexChange = { type = it },
                )
                if (filtered) {
                    Button(onClick = resetFilters, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text("重置筛选")
                    }
                }
            }
        }
        if (messages.any { !it.read }) {
            item(key = "markAll") {
                Button(onClick = onMarkAllRead, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text("全部标为已读")
                }
            }
        }
        if (filteredMessages.isEmpty()) {
            item(key = "empty") {
                EmptyState(
                    title = if (filtered) "没有符合条件的消息" else "暂无消息",
                    description = if (filtered) {
                        "试试其他账号或类型，或重置筛选。"
                    } else {
                        "登录失效、截止提醒与同步失败会汇总在这里。消息保留 90 天。"
                    },
                )
            }
        } else {
            item(key = "count") { SectionTitle("消息 · ${filteredMessages.size}") }
            items(items = filteredMessages, key = { it.id }, contentType = { "message" }) { message ->
                MessageCard(message) { if (!message.read) onMarkRead(message.id) }
            }
        }
    }
}

private val messageTypeEntries = app.coursepilot.model.MessageType.entries

@Composable
private fun MessageCard(message: app.coursepilot.model.AppMessage, onClick: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), onClick = onClick) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    message.title,
                    style = if (message.read) MiuixTheme.textStyles.title4 else MiuixTheme.textStyles.title3,
                    modifier = Modifier.weight(1f),
                )
                if (!message.read) {
                    Text("未读", style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.primary)
                }
            }
            Text(
                message.body,
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            Text(
                listOfNotNull(
                    message.type.label,
                    message.accountLabel,
                    formatTime(message.createdAt),
                ).joinToString(" · "),
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
    }
}
