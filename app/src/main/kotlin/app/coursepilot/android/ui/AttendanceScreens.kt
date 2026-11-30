package app.coursepilot.android.ui

import android.Manifest
import android.location.Location
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.coursepilot.android.data.attendance.BatchAccountResult
import app.coursepilot.android.data.attendance.LocationRequirement
import app.coursepilot.android.ui.attendance.AttendanceLocationReader
import app.coursepilot.android.ui.attendance.CameraCaptureField
import app.coursepilot.android.ui.attendance.GesturePatternView
import app.coursepilot.android.ui.attendance.QrImageDecodeResult
import app.coursepilot.android.ui.attendance.QrImageDecoder
import app.coursepilot.model.Account
import app.coursepilot.model.AttendanceEvent
import app.coursepilot.model.AttendanceKind
import app.coursepilot.model.AttendancePayload
import app.coursepilot.model.AttendancePayloadRules
import app.coursepilot.model.AttendanceState
import app.coursepilot.model.SessionState
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Submitting is included so an in-flight event never disappears from both tabs. */
private val pendingStates = setOf(
    AttendanceState.Discovered,
    AttendanceState.AwaitingConfirmation,
    AttendanceState.Submitting,
    AttendanceState.Unknown,
)

private val editableStates = setOf(
    AttendanceState.Discovered,
    AttendanceState.AwaitingConfirmation,
    AttendanceState.Failed,
)

private val terminalStates = setOf(
    AttendanceState.Succeeded,
    AttendanceState.Expired,
)

@Composable
fun AttendanceScreen(
    modifier: Modifier,
    events: List<AttendanceEvent>,
    monitoring: Boolean,
    monitorError: String?,
    checking: Boolean,
    lastCheckAt: Long?,
    onCheckNow: () -> Unit,
    onOpenEvent: (AttendanceEvent) -> Unit,
    onOpenAutomation: (() -> Unit)?,
) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var exportNotice by remember { mutableStateOf<String?>(null) }
    var exportError by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val now by produceState(initialValue = System.currentTimeMillis()) {
        while (true) {
            delay(15_000)
            value = System.currentTimeMillis()
        }
    }
    val pending = remember(events) {
        events.filter { it.state in pendingStates }
            .sortedBy { it.expiresAt ?: Long.MAX_VALUE }
    }
    val history = remember(events) {
        events.filter { it.state !in pendingStates }
            .sortedByDescending { it.submittedAt ?: it.discoveredAt }
    }
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv"),
    ) { uri ->
        if (uri != null) {
            val snapshot = history
            val content = buildAttendanceCsv(snapshot)
            scope.launch {
                val failure = runCatching {
                    withContext(Dispatchers.IO) {
                        val stream = context.contentResolver.openOutputStream(uri)
                            ?: error("无法打开所选文件")
                        stream.use { output ->
                            output.write(content.toByteArray(Charsets.UTF_8))
                        }
                    }
                }.exceptionOrNull()
                if (failure == null) {
                    exportError = null
                    exportNotice = "已导出 ${snapshot.size} 条历史记录。"
                } else {
                    exportNotice = null
                    exportError = "导出失败：${failure.message?.takeIf { it.isNotBlank() } ?: "无法写入所选文件"}"
                }
            }
        }
    }
    val visible = if (tab == 0) pending else history
    LazyColumn(
        modifier = modifier,
        contentPadding = ScreenContentPadding(bottom = 150.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "stats") {
            AttendanceStatsCard(events = events)
        }
        item(key = "monitor") {
            AttendanceMonitorCard(
                monitoring = monitoring,
                monitorError = monitorError,
                checking = checking,
                lastCheckAt = lastCheckAt,
                onCheckNow = onCheckNow,
                onOpenAutomation = onOpenAutomation,
            )
        }
        item(key = "tabs") {
            ScreenTabs(labels = listOf("待处理", "历史"), selectedIndex = tab, onSelected = { tab = it })
        }
        if (tab == 1) {
            item(key = "export") {
                HistoryExportCard(
                    count = history.size,
                    notice = exportNotice,
                    error = exportError,
                    onExport = {
                        exportNotice = null
                        exportError = null
                        exportLauncher.launch(attendanceCsvFileName())
                    },
                )
            }
        }
        if (visible.isEmpty()) {
            item(key = "empty") {
                when {
                    tab != 0 -> EmptyState(
                        title = "尚无签到记录",
                        description = "签到成功、失败与过期的结果和处理原因会显示在这里。",
                    )
                    !monitoring -> EmptyState(
                        title = "签到监控未开启",
                        description = "开启监控后，应用会在学习通课堂中检查签到活动；发现后会在这里等待你确认。",
                        actionLabel = if (onOpenAutomation != null) "开启监控" else null,
                        onAction = onOpenAutomation,
                    )
                    else -> EmptyState(
                        title = "暂无待处理签到",
                        description = "签到监控运行中，收到活动后会显示在这里。可随时点“立即检查”主动确认。",
                    )
                }
            }
        } else {
            items(items = visible, key = { it.id }, contentType = { if (tab == 0) "pending" else "history" }) { event ->
                if (tab == 0) {
                    PendingEventCard(event = event, now = now, onOpenEvent = onOpenEvent)
                } else {
                    HistoryEventCard(event = event, onOpenEvent = onOpenEvent)
                }
            }
        }
    }
}

@Composable
private fun AttendanceMonitorCard(
    monitoring: Boolean,
    monitorError: String?,
    checking: Boolean,
    lastCheckAt: Long?,
    onCheckNow: () -> Unit,
    onOpenAutomation: (() -> Unit)?,
) {
    InfoCard {
        Text("签到监控", style = MiuixTheme.textStyles.title4)
        Text(
            text = when {
                checking -> "正在检查签到活动…"
                monitoring -> "监控运行中，发现签到后会通知你确认。"
                else -> "签到监控未开启，当前不会自动发现签到。"
            },
            style = MiuixTheme.textStyles.body2,
            color = if (monitoring) MiuixTheme.colorScheme.primary
            else MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        Text(
            text = lastCheckAt?.let { "上次检查：${formatTime(it)}" } ?: "尚未完成首次检查。",
            style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        if (monitorError != null) {
            Text(
                text = "监控异常：$monitorError",
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.error,
            )
        }
        Button(
            onClick = onCheckNow,
            enabled = !checking,
            colors = ButtonDefaults.buttonColorsPrimary(),
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) {
            Text(if (checking) "检查中…" else "立即检查")
        }
        if (onOpenAutomation != null) {
            Button(
                onClick = onOpenAutomation,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) {
                Text("监控与提醒设置")
            }
        }
    }
}

@Composable
private fun AttendanceStatsCard(events: List<AttendanceEvent>) {
    val stats = remember(events) {
        listOf(
            "待处理" to events.count {
                it.state == AttendanceState.Discovered ||
                    it.state == AttendanceState.AwaitingConfirmation ||
                    it.state == AttendanceState.Submitting
            },
            "成功" to events.count { it.state == AttendanceState.Succeeded },
            "失败" to events.count { it.state == AttendanceState.Failed },
            "未知" to events.count { it.state == AttendanceState.Unknown },
            "过期" to events.count { it.state == AttendanceState.Expired },
        )
    }
    InfoCard {
        Text("签到统计", style = MiuixTheme.textStyles.title4)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            stats.chunked(2).forEach { rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    rowItems.forEach { (label, count) ->
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = label,
                                style = MiuixTheme.textStyles.footnote1,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                            Text(
                                text = count.toString(),
                                style = MiuixTheme.textStyles.title4,
                                color = when (label) {
                                    "成功" -> MiuixTheme.colorScheme.primary
                                    "失败", "未知", "过期" -> MiuixTheme.colorScheme.error
                                    else -> MiuixTheme.colorScheme.onSurface
                                },
                            )
                        }
                    }
                    if (rowItems.size == 1) {
                        Box(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun HistoryExportCard(
    count: Int,
    notice: String?,
    error: String?,
    onExport: () -> Unit,
) {
    InfoCard {
        Text("导出记录", style = MiuixTheme.textStyles.title4)
        Text(
            text = "将历史签到记录导出为 CSV 文件，包含账号、课程、标题、类型、状态、发现时间和结果。",
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        Button(
            onClick = onExport,
            enabled = count > 0,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) {
            Text("导出 CSV")
        }
        if (count == 0) {
            Text(
                text = "暂无可导出的历史记录。",
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
        notice?.let { message ->
            Text(
                text = message,
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.primary,
            )
        }
        error?.let { message ->
            Text(
                text = message,
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.error,
            )
        }
    }
}

@Composable
private fun PendingEventCard(
    event: AttendanceEvent,
    now: Long,
    onOpenEvent: (AttendanceEvent) -> Unit,
) {
    val expired = event.expiresAt?.let { it <= now } == true
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "${event.kind.label} · ${attendanceStateLabel(event.state)}",
                style = MiuixTheme.textStyles.footnote1,
                color = attendanceStateColor(event.state),
            )
            Text(event.title, style = MiuixTheme.textStyles.title4)
            Text(
                text = event.courseName,
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            Text(
                text = "发现账号：${attendanceAccountLabel(event)}",
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            Text(
                text = if (event.state == AttendanceState.Unknown) {
                    "提交结果未知，需先重新查询上游状态。"
                } else {
                    remainingTimeText(event.expiresAt, now)
                },
                style = MiuixTheme.textStyles.footnote1,
                color = if (event.state == AttendanceState.Unknown || expired) {
                    MiuixTheme.colorScheme.error
                } else {
                    MiuixTheme.colorScheme.onSurfaceVariantSummary
                },
            )
            event.resultMessage?.takeIf { it.isNotBlank() }?.let { message ->
                Text(
                    text = message,
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
            Button(
                onClick = { onOpenEvent(event) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) {
                Text(
                    when (event.state) {
                        AttendanceState.Unknown -> "查看状态"
                        AttendanceState.Submitting -> "查看进度"
                        else -> "去确认"
                    },
                )
            }
        }
    }
}

@Composable
private fun HistoryEventCard(
    event: AttendanceEvent,
    onOpenEvent: (AttendanceEvent) -> Unit,
) {
    val expired = event.expiresAt?.let { it <= System.currentTimeMillis() } == true
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "${attendanceStateLabel(event.state)} · ${event.kind.label}",
                style = MiuixTheme.textStyles.footnote1,
                color = attendanceStateColor(event.state),
            )
            Text(event.title, style = MiuixTheme.textStyles.title4)
            Text(
                text = event.courseName,
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            Text(
                text = "发现账号：${attendanceAccountLabel(event)}",
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            Text(
                text = event.submittedAt?.let { "提交于 ${formatTime(it)}" }
                    ?: "发现于 ${formatTime(event.discoveredAt)}",
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            val reason = event.resultMessage?.takeIf { it.isNotBlank() }
                ?: defaultResultMessage(event.state)
            Text(
                text = "原因：$reason",
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            if (event.state == AttendanceState.Failed && !expired) {
                Button(
                    onClick = { onOpenEvent(event) },
                    colors = ButtonDefaults.buttonColorsPrimary(),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) { Text("重新签到") }
            }
        }
    }
}

@Composable
fun ConfirmScreen(
    modifier: Modifier,
    event: AttendanceEvent?,
    submitting: Boolean,
    resolving: Boolean,
    actionError: String?,
    accounts: List<Account>,
    batchResults: List<BatchAccountResult>,
    locationRequirement: LocationRequirement?,
    locationRequirementLoading: Boolean,
    locationRequirementError: String?,
    onLoadLocationRequirement: () -> Unit,
    onSubmit: (AttendancePayload, List<String>) -> Unit,
    onResolveUnknown: () -> Unit,
    onReopenAfterManualCheck: () -> Unit,
    onBack: () -> Unit,
    onOpenOfficial: (() -> Unit)? = null,
) {
    if (event == null) {
        LazyColumn(
            modifier = modifier,
            contentPadding = ScreenContentPadding(bottom = 40.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "missing") {
                EmptyState(
                    title = "签到事件不存在",
                    description = "该活动可能已被移除，或不属于当前账号。请返回签到列表查看最新状态。",
                )
            }
            item(key = "back") {
                Button(onClick = onBack, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text("返回签到")
                }
            }
        }
        return
    }
    val current = event
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val now by produceState(initialValue = System.currentTimeMillis()) {
        while (true) {
            delay(15_000)
            value = System.currentTimeMillis()
        }
    }
    // Form state is memory-only; the code, QR payload and gesture are deliberately not saveable.
    var code by remember(current.id) { mutableStateOf("") }
    var qr by remember(current.id) { mutableStateOf("") }
    val qrScanner = rememberLauncherForActivityResult(ScanContract()) { result ->
        result.contents?.takeIf { it.isNotBlank() }?.let { qr = it }
    }
    var qrImageDecoding by remember(current.id) { mutableStateOf(false) }
    var qrImageError by remember(current.id) { mutableStateOf<String?>(null) }
    val qrImagePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            qrImageDecoding = true
            qrImageError = null
            scope.launch {
                when (val result = QrImageDecoder.decode(context, uri)) {
                    is QrImageDecodeResult.Success -> qr = result.text
                    is QrImageDecodeResult.Failure -> qrImageError = result.message
                }
                qrImageDecoding = false
            }
        }
    }
    var gesture by remember(current.id) { mutableStateOf("") }
    var photo by remember(current.id) { mutableStateOf<AttendancePayload.Photo?>(null) }
    var location by remember(current.id) { mutableStateOf<AttendancePayload.Location?>(null) }
    var locating by remember(current.id) { mutableStateOf(false) }
    var locationError by remember(current.id) { mutableStateOf<String?>(null) }
    var hasLocationPermission by remember(current.id) {
        mutableStateOf(AttendanceLocationReader.hasPermission(context))
    }
    var useTeacherLocation by remember(current.id) { mutableStateOf(false) }
    var showSubmitDialog by remember(current.id) { mutableStateOf(false) }
    var showReopenDialog by remember(current.id) { mutableStateOf(false) }
    var backBlockedNotice by remember(current.id) { mutableStateOf(false) }

    suspend fun locate() {
        if (locating) return
        locating = true
        locationError = null
        val result = runCatching { AttendanceLocationReader.current(context) }.getOrNull()
        locating = false
        if (result == null) {
            location = null
            locationError = "未能获取当前定位。请确认系统定位已开启，并授予精确定位或大致定位权限后重试。"
        } else {
            location = result
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        val granted = grants.values.any { it } || AttendanceLocationReader.hasPermission(context)
        hasLocationPermission = granted
        if (granted) {
            scope.launch { locate() }
        } else {
            locationError = "未授予定位权限，无法提交位置签到。"
        }
    }

    LaunchedEffect(current.id) {
        onLoadLocationRequirement()
    }
    LaunchedEffect(locationRequirement, locationRequirementError) {
        if (locationRequirement == null || locationRequirementError != null) {
            useTeacherLocation = false
        }
    }
    LaunchedEffect(current.id, current.kind) {
        if (current.kind == AttendanceKind.Location &&
            current.state in editableStates &&
            !submitting &&
            AttendanceLocationReader.hasPermission(context) &&
            location == null
        ) {
            locate()
        }
    }

    val locked = submitting || current.state == AttendanceState.Submitting
    BackHandler(enabled = locked) { backBlockedNotice = true }
    LaunchedEffect(locked) {
        if (!locked) backBlockedNotice = false
    }

    val teacherRequirement = locationRequirement
    val canUseTeacherLocation = !locationRequirementLoading &&
        locationRequirementError == null &&
        teacherRequirement != null
    val teacherPayload = if (useTeacherLocation &&
        teacherRequirement != null &&
        teacherRequirement.latitude in -90.0..90.0 &&
        teacherRequirement.longitude in -180.0..180.0 &&
        !(teacherRequirement.latitude == 0.0 && teacherRequirement.longitude == 0.0)
    ) {
        AttendancePayload.Location(
            latitude = teacherRequirement.latitude,
            longitude = teacherRequirement.longitude,
            accuracyMeters = null,
            address = teacherRequirement.address,
        )
    } else {
        null
    }
    val payload: AttendancePayload? = when (current.kind) {
        AttendanceKind.Normal -> AttendancePayload.Normal
        AttendanceKind.Code -> AttendancePayload.Code(code)
        AttendanceKind.Location -> if (useTeacherLocation) teacherPayload else location
        AttendanceKind.Photo -> photo
        AttendanceKind.Gesture -> AttendancePayload.Gesture(gesture)
        AttendanceKind.Qr -> AttendancePayload.Qr(qr)
        AttendanceKind.SignOut -> AttendancePayload.SignOut
    }
    val stateBlockReason: String? = when {
        current.kind == AttendanceKind.SignOut -> "上游未提供签退接口，无法在本应用提交签退。"
        current.state == AttendanceState.Unknown -> "提交结果未知，请先重新查询上游状态。"
        locked -> "正在提交，请勿退出。"
        current.state in terminalStates -> "该活动已结束，不能再次提交。"
        current.state !in editableStates -> "当前状态不允许提交。"
        current.expiresAt?.let { it <= now } == true -> "签到已过期，无法提交。"
        else -> null
    }
    val payloadIssue: String? = when {
        stateBlockReason != null -> null
        current.kind == AttendanceKind.Location && useTeacherLocation && teacherPayload == null ->
            "教师坐标不可用，请关闭“使用教室设置的位置”后使用本机定位。"
        current.kind == AttendanceKind.Location && payload == null ->
            if (locating) {
                "正在获取当前位置…"
            } else {
                locationError ?: "请先获取当前位置。"
            }
        current.kind == AttendanceKind.Photo && photo == null -> "请先拍摄照片。"
        current.kind == AttendanceKind.Qr && qr.isBlank() -> "请输入二维码内容。"
        else -> AttendancePayloadRules.validate(current.kind, payload)
    }
    val canSubmit = !locked && stateBlockReason == null && payloadIssue == null && payload != null

    val sourceId = current.accountId
    val sourceAccount = remember(accounts, sourceId) { accounts.firstOrNull { it.id == sourceId } }
    val otherAccounts = remember(accounts, sourceId) { accounts.filter { it.id != sourceId } }
    var excludedAccountIds by remember(current.id) { mutableStateOf<Set<String>>(emptySet()) }
    val selectedAccountIds = remember(otherAccounts, excludedAccountIds, sourceId) {
        buildList {
            add(sourceId)
            otherAccounts.forEach { account ->
                if (account.sessionState == SessionState.Active &&
                    account.id !in excludedAccountIds
                ) {
                    add(account.id)
                }
            }
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = ScreenContentPadding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "event") {
                    InfoCard {
                        Text(current.title, style = MiuixTheme.textStyles.title4)
                        KeyValueRow("课程", current.courseName)
                        KeyValueRow("签到类型", current.kind.label)
                        KeyValueRow("发现账号", attendanceAccountLabel(current))
                        KeyValueRow("有效期", expiryText(current.expiresAt))
                        KeyValueRow("状态", attendanceStateLabel(current.state))
                    }
                }
                if (batchResults.isNotEmpty()) {
                    item(key = "batchResults") {
                        BatchResultsCard(results = batchResults)
                    }
                }
                item(key = "accounts") {
                    InfoCard {
                        Text("提交账号", style = MiuixTheme.textStyles.title4)
                        Text(
                            text = "该活动由 ${attendanceAccountLabel(current)} 发现，发现账号必选且不可取消。" +
                                "其他已登录账号会使用各自会话分别提交，并单独记录结果。",
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                        AccountSelectionRow(
                            name = sourceAccount?.displayName ?: attendanceAccountLabel(current),
                            detail = sourceAccount?.schoolName.orEmpty(),
                            checked = true,
                            enabled = false,
                            note = "发现账号（必选）" + sourceSessionNote(sourceAccount),
                        )
                        if (otherAccounts.isEmpty()) {
                            Text(
                                text = "本机没有其他账号，将只提交发现账号。",
                                style = MiuixTheme.textStyles.footnote1,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        } else {
                            otherAccounts.forEach { account ->
                                val active = account.sessionState == SessionState.Active
                                val checked = active && account.id !in excludedAccountIds
                                AccountSelectionRow(
                                    name = account.displayName,
                                    detail = account.schoolName,
                                    checked = checked,
                                    enabled = active && !locked,
                                    note = when (account.sessionState) {
                                        SessionState.Active -> null
                                        SessionState.Expired -> "登录已过期，无法签到；请重新登录该账号。"
                                        SessionState.Missing -> "账号信息缺失，无法签到。"
                                    },
                                    onToggle = if (active) {
                                        {
                                            excludedAccountIds = if (account.id in excludedAccountIds) {
                                                excludedAccountIds - account.id
                                            } else {
                                                excludedAccountIds + account.id
                                            }
                                        }
                                    } else {
                                        null
                                    },
                                )
                            }
                        }
                    }
                }
                if (actionError != null) {
                    item(key = "actionError") {
                        InfoCard {
                            Text(
                                text = "操作未完成",
                                style = MiuixTheme.textStyles.title4,
                                color = MiuixTheme.colorScheme.error,
                            )
                            Text(
                                text = actionError,
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.error,
                            )
                        }
                    }
                }
                if (backBlockedNotice && locked) {
                    item(key = "backBlocked") {
                        InfoCard {
                            Text(
                                text = "提交进行中，暂时无法返回。请等待结果或使用“重新查询”。",
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.error,
                            )
                        }
                    }
                }
                when {
                    current.state == AttendanceState.Unknown -> item(key = "unknown") {
                        InfoCard {
                            Text(
                                text = "提交结果未知",
                                style = MiuixTheme.textStyles.title4,
                                color = MiuixTheme.colorScheme.error,
                            )
                            Text(
                                text = current.resultMessage
                                    ?: "提交请求已发出，但未能确认上游是否签到成功。",
                                style = MiuixTheme.textStyles.body2,
                            )
                            Text(
                                text = "为避免重复签到，请先查询上游状态；查询失败时不要直接重试。",
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                            Button(
                                onClick = onResolveUnknown,
                                enabled = !resolving,
                                colors = ButtonDefaults.buttonColorsPrimary(),
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            ) {
                                Text(if (resolving) "正在查询…" else "重新查询")
                            }
                            Button(
                                onClick = { showReopenDialog = true },
                                enabled = !resolving,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            ) {
                                Text("我已在官方页面确认未签到")
                            }
                        }
                    }
                    current.state in terminalStates -> item(key = "result") {
                        InfoCard {
                            Text("签到结果", style = MiuixTheme.textStyles.title4)
                            KeyValueRow("状态", attendanceStateLabel(current.state))
                            KeyValueRow(
                                "处理时间",
                                current.submittedAt?.let { formatTime(it) } ?: "未记录提交时间",
                            )
                            KeyValueRow(
                                "说明",
                                current.resultMessage?.takeIf { it.isNotBlank() }
                                    ?: defaultResultMessage(current.state),
                            )
                            current.payload?.let { stored ->
                                KeyValueRow("提交内容", stored.summary())
                            }
                        }
                    }
                    locked -> item(key = "submitting") {
                        InfoCard {
                            Text("正在提交签到", style = MiuixTheme.textStyles.title4)
                            Text(
                                text = "提交进行中，请勿退出应用或返回。若网络中断，结果可能变为“未知”，" +
                                    "届时请在本页重新查询。",
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        }
                    }
                    else -> item(key = "form") {
                        InfoCard {
                            Text("填写签到信息", style = MiuixTheme.textStyles.title4)
                            if (current.state == AttendanceState.Failed) {
                                Text(
                                    text = "上次提交失败：${current.resultMessage ?: "未提供原因"}。核对后可以重新提交。",
                                    style = MiuixTheme.textStyles.body2,
                                    color = MiuixTheme.colorScheme.error,
                                )
                            }
                            when (current.kind) {
                                AttendanceKind.Normal -> Text(
                                    text = "本活动无需填写额外信息，核对课程、账号和有效期后确认提交。",
                                    style = MiuixTheme.textStyles.body2,
                                )
                                AttendanceKind.Code -> {
                                    Text(
                                        text = "输入老师提供的数字签到码。签到码只保存在当前页面内存中，离开页面后需重新输入。",
                                        style = MiuixTheme.textStyles.body2,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    )
                                    TextField(
                                        value = code,
                                        onValueChange = { value ->
                                            code = value.filter { it in '0'..'9' }
                                        },
                                        label = "签到码",
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                    )
                                }
                                AttendanceKind.Location -> {
                                    Text(
                                        text = "位置签到可使用本机真实定位，或在你确认后使用老师设置的位置。",
                                        style = MiuixTheme.textStyles.body2,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    )
                                    Text("教师设置的位置", style = MiuixTheme.textStyles.body1)
                                    when {
                                        locationRequirementLoading -> Text(
                                            text = "正在加载教师设置的位置…",
                                            style = MiuixTheme.textStyles.body2,
                                        )
                                        else -> {
                                            if (locationRequirementError != null) {
                                                Text(
                                                    text = "教师位置加载失败：$locationRequirementError",
                                                    style = MiuixTheme.textStyles.body2,
                                                    color = MiuixTheme.colorScheme.error,
                                                )
                                            }
                                            if (teacherRequirement != null) {
                                                KeyValueRow(
                                                    "教师坐标",
                                                    "%.6f, %.6f".format(
                                                        teacherRequirement.latitude,
                                                        teacherRequirement.longitude,
                                                    ),
                                                )
                                                KeyValueRow(
                                                    "教师地址",
                                                    teacherRequirement.address?.takeIf { it.isNotBlank() }
                                                        ?: "上游未提供地址",
                                                )
                                                KeyValueRow(
                                                    "签到范围",
                                                    teacherRequirement.rangeMeters?.let { "约 ${it.toInt()} 米" }
                                                        ?: "上游未提供范围",
                                                )
                                                KeyValueRow(
                                                    "当前位置距离",
                                                    teacherDistanceText(
                                                        requirement = teacherRequirement,
                                                        current = location,
                                                        locating = locating,
                                                    ),
                                                )
                                            } else if (locationRequirementError == null) {
                                                Text(
                                                    text = "上游未提供教师位置设置，只能使用本机真实定位。",
                                                    style = MiuixTheme.textStyles.body2,
                                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                                )
                                            }
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Column(
                                                    modifier = Modifier.weight(1f),
                                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                                ) {
                                                    Text(
                                                        text = "使用教室设置的位置",
                                                        style = MiuixTheme.textStyles.body1,
                                                    )
                                                    Text(
                                                        text = if (useTeacherLocation) {
                                                            "提交时将使用教师坐标。仍可获取真实定位以核对距离。"
                                                        } else {
                                                            "开启后以教师设置的坐标提交；关闭则使用本机真实定位。"
                                                        },
                                                        style = MiuixTheme.textStyles.footnote1,
                                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                                    )
                                                }
                                                Switch(
                                                    checked = useTeacherLocation,
                                                    onCheckedChange = if (canUseTeacherLocation) {
                                                        { checked -> useTeacherLocation = checked }
                                                    } else {
                                                        null
                                                    },
                                                    enabled = canUseTeacherLocation,
                                                )
                                            }
                                            val teacherDisabledReason = when {
                                                locationRequirementError != null ->
                                                    "教师位置加载失败，开关已禁用，只能使用本机真实定位。"
                                                teacherRequirement == null ->
                                                    "上游未提供教师位置，开关已禁用，只能使用本机真实定位。"
                                                else -> null
                                            }
                                            teacherDisabledReason?.let { reason ->
                                                Text(
                                                    text = reason,
                                                    style = MiuixTheme.textStyles.footnote1,
                                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                                )
                                            }
                                        }
                                    }
                                    Text("本机真实定位", style = MiuixTheme.textStyles.body1)
                                    Text(
                                        text = "只使用设备当前定位，不使用缓存位置或模拟位置；定位失败时无法提交。",
                                        style = MiuixTheme.textStyles.body2,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    )
                                    Text(
                                        text = if (hasLocationPermission) "已获得定位权限。"
                                        else "尚未获得定位权限。",
                                        style = MiuixTheme.textStyles.footnote1,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    )
                                    if (locating) {
                                        Text(
                                            text = "正在获取当前位置…",
                                            style = MiuixTheme.textStyles.body2,
                                        )
                                    }
                                    location?.let { fix ->
                                        KeyValueRow(
                                            "经纬度",
                                            "%.6f, %.6f".format(fix.latitude, fix.longitude),
                                        )
                                        fix.accuracyMeters?.let { accuracy ->
                                            KeyValueRow("精度", "约 ${accuracy.toInt()} 米")
                                        }
                                        fix.address?.takeIf { it.isNotBlank() }?.let { address ->
                                            KeyValueRow("地址", address)
                                        }
                                    }
                                    locationError?.let { message ->
                                        Text(
                                            text = message,
                                            style = MiuixTheme.textStyles.body2,
                                            color = MiuixTheme.colorScheme.error,
                                        )
                                    }
                                    Button(
                                        onClick = {
                                            if (AttendanceLocationReader.hasPermission(context)) {
                                                scope.launch { locate() }
                                            } else {
                                                permissionLauncher.launch(
                                                    arrayOf(
                                                        Manifest.permission.ACCESS_FINE_LOCATION,
                                                        Manifest.permission.ACCESS_COARSE_LOCATION,
                                                    ),
                                                )
                                            }
                                        },
                                        enabled = !locating,
                                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                    ) {
                                        Text(
                                            when {
                                                locating -> "正在获取当前位置…"
                                                location != null -> "重新定位"
                                                else -> "获取当前位置"
                                            },
                                        )
                                    }
                                }
                                AttendanceKind.Photo -> {
                                    Text(
                                        text = "按课堂要求现场拍摄。仅使用 CameraX 当前采集，不读取相册。",
                                        style = MiuixTheme.textStyles.body2,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    )
                                    if (photo == null) {
                                        CameraCaptureField(
                                            onCaptured = { file ->
                                                photo = AttendancePayload.Photo(file.absolutePath)
                                            },
                                        )
                                    } else {
                                        Text(
                                            text = "照片已拍摄，提交前可重拍。",
                                            style = MiuixTheme.textStyles.body2,
                                        )
                                        Button(
                                            onClick = {
                                                photo?.let { captured ->
                                                    java.io.File(captured.path).delete()
                                                }
                                                photo = null
                                            },
                                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                        ) {
                                            Text("重拍")
                                        }
                                    }
                                }
                                AttendanceKind.Gesture -> {
                                    Text(
                                        text = "按老师给出的顺序在下方 3×3 点位图上连续画线，至少连接 4 个不同点位。",
                                        style = MiuixTheme.textStyles.body2,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    )
                                    GesturePatternView(
                                        pattern = gesture,
                                        enabled = !locked,
                                        onPatternChanged = { gesture = it },
                                    )
                                    Text(
                                        text = if (gesture.isEmpty()) {
                                            "尚未绘制手势。"
                                        } else {
                                            "路径：${gesture.toList().joinToString(" → ")}"
                                        },
                                        style = MiuixTheme.textStyles.body2,
                                    )
                                    Text(
                                        text = if (gesture.length < 4) {
                                            "至少连接 4 个不同点位（当前 ${gesture.length} 个）。"
                                        } else {
                                            "已连接 ${gesture.length} 个点位。"
                                        },
                                        style = MiuixTheme.textStyles.footnote1,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    )
                                    if (gesture.isNotEmpty()) {
                                        Button(
                                            onClick = { gesture = "" },
                                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                        ) {
                                            Text("重置路径")
                                        }
                                    }
                                }
                                AttendanceKind.Qr -> {
                                    Text(
                                        text = "扫描老师展示的二维码、从相册图片中识别，或手动粘贴二维码载荷。" +
                                            "二维码可能限时更新。",
                                        style = MiuixTheme.textStyles.body2,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    )
                                    Button(
                                        onClick = {
                                            qrScanner.launch(
                                                ScanOptions()
                                                    .setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                                                    .setPrompt("扫描签到二维码")
                                                    .setBeepEnabled(false)
                                                    .setOrientationLocked(false),
                                            )
                                        },
                                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                    ) { Text("扫描二维码") }
                                    Button(
                                        onClick = {
                                            qrImageError = null
                                            qrImagePicker.launch(
                                                PickVisualMediaRequest(
                                                    ActivityResultContracts.PickVisualMedia.ImageOnly,
                                                ),
                                            )
                                        },
                                        enabled = !qrImageDecoding,
                                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                    ) {
                                        Text(if (qrImageDecoding) "正在识别图片…" else "从图片识别")
                                    }
                                    qrImageError?.let { message ->
                                        Text(
                                            text = message,
                                            style = MiuixTheme.textStyles.body2,
                                            color = MiuixTheme.colorScheme.error,
                                        )
                                    }
                                    TextField(
                                        value = qr,
                                        onValueChange = { qr = it },
                                        label = "二维码内容",
                                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                    )
                                }
                                AttendanceKind.SignOut -> {
                                    Text("签退提醒", style = MiuixTheme.textStyles.body1)
                                    Text(
                                        text = "签退需在学习通官方页面完成。本应用不提供签退提交，也不会自动签退；" +
                                            "请打开官方页面核对课堂状态后自行操作。",
                                        style = MiuixTheme.textStyles.body2,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    )
                                    if (onOpenOfficial != null) {
                                        Button(
                                            onClick = onOpenOfficial,
                                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                        ) {
                                            Text("打开官方页面")
                                        }
                                    } else {
                                        Text(
                                            text = "未配置官方页面入口，请手动打开学习通完成签退。",
                                            style = MiuixTheme.textStyles.footnote1,
                                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            when {
                locked -> Button(
                    onClick = {},
                    enabled = false,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Text("提交中，请勿退出")
                }
                current.state == AttendanceState.Unknown || current.state in terminalStates -> Button(
                    onClick = onBack,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Text("返回签到")
                }
                current.kind == AttendanceKind.SignOut -> Button(
                    onClick = onBack,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Text("返回签到")
                }
                else -> {
                    val hint = stateBlockReason ?: payloadIssue
                    if (hint != null) {
                        Text(
                            text = hint,
                            style = MiuixTheme.textStyles.footnote1,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                    Button(
                        onClick = { showSubmitDialog = true },
                        enabled = canSubmit,
                        colors = ButtonDefaults.buttonColorsPrimary(),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Text(
                            if (selectedAccountIds.size > 1) {
                                "确认提交到 ${selectedAccountIds.size} 个账号"
                            } else {
                                "确认提交"
                            },
                        )
                    }
                }
            }
        }
    }

    if (showSubmitDialog && payload != null) {
        OverlayDialog(
            show = true,
            title = "确认提交签到？",
            summary = "提交后无法撤销。请核对提交账号、签到类型和载荷内容。",
            onDismissRequest = { showSubmitDialog = false },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                KeyValueRow("发现账号", attendanceAccountLabel(current))
                if (selectedAccountIds.size > 1) {
                    KeyValueRow(
                        "批量账号",
                        "共 ${selectedAccountIds.size} 个账号（发现账号必选，其他账号单独提交）",
                    )
                }
                KeyValueRow("签到类型", current.kind.label)
                KeyValueRow("提交内容", payload.summary())
                if (current.kind == AttendanceKind.Location && useTeacherLocation) {
                    KeyValueRow("位置来源", "教室设置的位置")
                }
                Button(
                    onClick = {
                        showSubmitDialog = false
                        onSubmit(payload, selectedAccountIds)
                    },
                    colors = ButtonDefaults.buttonColorsPrimary(),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Text("确认提交")
                }
                Button(
                    onClick = { showSubmitDialog = false },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Text("取消")
                }
            }
        }
    }

    if (showReopenDialog) {
        OverlayDialog(
            show = true,
            title = "确认未签到？",
            summary = "仅当你已在学习通官方页面确认该活动未签到时才继续。若实际已签到，重新提交可能造成重复签到。",
            onDismissRequest = { showReopenDialog = false },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        showReopenDialog = false
                        onReopenAfterManualCheck()
                    },
                    colors = ButtonDefaults.buttonColorsPrimary(),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Text("确认未签到，重新提交")
                }
                Button(
                    onClick = { showReopenDialog = false },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Text("取消")
                }
            }
        }
    }
}

@Composable
private fun AccountSelectionRow(
    name: String,
    detail: String,
    checked: Boolean,
    enabled: Boolean,
    note: String?,
    onToggle: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(
            state = if (checked) ToggleableState.On else ToggleableState.Off,
            onClick = if (enabled) onToggle else null,
            enabled = enabled,
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(name, style = MiuixTheme.textStyles.body1)
            detail.takeIf { it.isNotBlank() }?.let { value ->
                Text(
                    text = value,
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
            note?.let { value ->
                Text(
                    text = value,
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
        }
    }
}

@Composable
private fun BatchResultsCard(results: List<BatchAccountResult>) {
    InfoCard {
        Text("批量提交结果", style = MiuixTheme.textStyles.title4)
        Text(
            text = "共 ${results.size} 个账号，成功 " +
                "${results.count { it.state == AttendanceState.Succeeded }} 个，失败 " +
                "${results.count { it.state == AttendanceState.Failed }} 个，" +
                "未知 ${results.count { it.state == AttendanceState.Unknown }} 个。",
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        results.forEach { result ->
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "${result.accountLabel} · ${attendanceStateLabel(result.state)}",
                    style = MiuixTheme.textStyles.body1,
                    color = attendanceStateColor(result.state),
                )
                result.message?.takeIf { it.isNotBlank() }?.let { message ->
                    Text(
                        text = message,
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            }
        }
    }
}

private fun sourceSessionNote(account: Account?): String = when (account?.sessionState) {
    SessionState.Expired -> "，登录已过期"
    SessionState.Missing -> "，账号信息缺失"
    else -> ""
}

private fun teacherDistanceText(
    requirement: LocationRequirement,
    current: AttendancePayload.Location?,
    locating: Boolean,
): String {
    if (current == null) {
        return if (locating) "正在获取当前位置…" else "尚未获取当前位置，无法计算距离"
    }
    val distance = distanceMeters(
        current.latitude,
        current.longitude,
        requirement.latitude,
        requirement.longitude,
    )
    val range = requirement.rangeMeters
    return buildString {
        append("约 ${distance.toInt()} 米")
        if (range != null) {
            append(if (distance <= range) "，在签到范围内" else "，超出签到范围")
        }
    }
}

private fun distanceMeters(
    fromLatitude: Double,
    fromLongitude: Double,
    toLatitude: Double,
    toLongitude: Double,
): Float {
    val results = FloatArray(1)
    Location.distanceBetween(fromLatitude, fromLongitude, toLatitude, toLongitude, results)
    return results[0]
}

private fun attendanceAccountLabel(event: AttendanceEvent): String =
    event.accountLabel?.takeIf { it.isNotBlank() } ?: "账号 ${event.accountId.take(8)}"

private fun attendanceStateLabel(state: AttendanceState): String = when (state) {
    AttendanceState.Discovered -> "待确认"
    AttendanceState.AwaitingConfirmation -> "待提交"
    AttendanceState.Submitting -> "提交中"
    AttendanceState.Succeeded -> "签到成功"
    AttendanceState.Failed -> "签到失败"
    AttendanceState.Expired -> "已过期"
    AttendanceState.Unknown -> "结果未知"
}

@Composable
private fun attendanceStateColor(state: AttendanceState): Color = when (state) {
    AttendanceState.Succeeded -> MiuixTheme.colorScheme.primary
    AttendanceState.Failed,
    AttendanceState.Expired,
    AttendanceState.Unknown -> MiuixTheme.colorScheme.error
    else -> MiuixTheme.colorScheme.onSurfaceVariantSummary
}

private fun defaultResultMessage(state: AttendanceState): String = when (state) {
    AttendanceState.Succeeded -> "上游已确认签到成功。"
    AttendanceState.Failed -> "签到提交失败，可在活动有效期内重新提交。"
    AttendanceState.Expired -> "活动已过期，未提交签到。"
    else -> "没有更多说明。"
}

private fun expiryText(expiresAt: Long?): String =
    expiresAt?.let { "有效至 ${formatTime(it)}（${remainingTimeText(it, System.currentTimeMillis())}）" }
        ?: "未提供截止时间"

private fun remainingTimeText(expiresAt: Long?, now: Long): String {
    if (expiresAt == null) return "未提供有效期"
    val remaining = expiresAt - now
    if (remaining <= 0L) return "已过期"
    if (remaining < 60_000L) return "剩余不足 1 分钟"
    val totalMinutes = remaining / 60_000L
    return when {
        totalMinutes < 60L -> "剩余 $totalMinutes 分钟"
        totalMinutes < 24L * 60L -> "剩余 ${totalMinutes / 60L} 小时 ${totalMinutes % 60L} 分钟"
        else -> "剩余 ${totalMinutes / (24L * 60L)} 天 ${(totalMinutes % (24L * 60L)) / 60L} 小时"
    }
}

private fun attendanceCsvFileName(): String =
    "CoursePilot-签到记录-${SimpleDateFormat("yyyyMMdd-HHmm", Locale.CHINA).format(Date())}.csv"

/** CSV with a UTF-8 BOM so spreadsheet apps detect the Chinese text. */
private fun buildAttendanceCsv(events: List<AttendanceEvent>): String {
    val builder = StringBuilder("\uFEFF")
    builder.append("账号,课程,标题,类型,状态,发现时间,结果\n")
    events.forEach { event ->
        val values = listOf(
            attendanceAccountLabel(event),
            event.courseName,
            event.title,
            event.kind.label,
            attendanceStateLabel(event.state),
            formatTime(event.discoveredAt),
            event.resultMessage?.takeIf { it.isNotBlank() } ?: defaultResultMessage(event.state),
        )
        builder.append(values.joinToString(",") { csvCell(it) }).append('\n')
    }
    return builder.toString()
}

private fun csvCell(value: String): String {
    val escaped = value.replace("\"", "\"\"")
    return if (escaped.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) {
        "\"$escaped\""
    } else {
        escaped
    }
}
