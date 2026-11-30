package app.coursepilot.android.ui

import android.Manifest
import android.app.AlarmManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.coursepilot.android.R
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun MeScreen(
    modifier: Modifier,
    sessionLabel: String?,
    schoolName: String?,
    appLockEnabled: Boolean,
    onAppLockChange: (Boolean) -> Unit,
    onExportCalendar: () -> Unit,
    onNavigate: (AppPage) -> Unit,
    onAddAccount: () -> Unit,
) {
    val context = LocalContext.current
    val version = remember(context) { installedVersion(context) }
    val biometricAvailable = remember(context) {
        val manager = context.getSystemService(Context.BIOMETRIC_SERVICE) as? android.hardware.biometrics.BiometricManager
        manager != null && if (Build.VERSION.SDK_INT >= 30) {
            manager.canAuthenticate(android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_STRONG) == android.hardware.biometrics.BiometricManager.BIOMETRIC_SUCCESS
        } else {
            manager.canAuthenticate() == android.hardware.biometrics.BiometricManager.BIOMETRIC_SUCCESS
        }
    }
    LazyColumn(
        modifier = modifier,
        contentPadding = ScreenContentPadding(bottom = 150.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(sessionLabel ?: "登录你的学习通账号", style = MiuixTheme.textStyles.title3)
                    PreferenceNote(schoolName ?: if (sessionLabel != null) "已保存当前登录账号" else "查看自己的课程与学习信息")
                    Button(
                        onClick = { if (sessionLabel == null) onAddAccount() else onNavigate(AppPage.Accounts) },
                        colors = ButtonDefaults.buttonColorsPrimary(),
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(if (sessionLabel == null) "登录账号" else "管理账号") }
                }
            }
        }
        item { SectionTitle("偏好设置") }
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                ArrowPreference(title = "外观", summary = "配色、底栏与动效", onClick = { onNavigate(AppPage.Appearance) })
                ArrowPreference(title = "通知", summary = "提醒类型、免打扰与锁屏内容", onClick = { onNavigate(AppPage.Notifications) })
                ArrowPreference(title = "自动化", summary = "签到监控偏好与学习策略", onClick = { onNavigate(AppPage.Automation) })
                ArrowPreference(title = "权限与后台", summary = "查看系统授权与后台限制", onClick = { onNavigate(AppPage.Permissions) })
            }
        }
        item { SectionTitle("安全") }
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                SwitchPreference(
                    title = "应用锁",
                    summary = when {
                        !biometricAvailable -> "设备未设置强生物识别，应用锁不可用"
                        appLockEnabled -> "进入应用或返回前台时需要生物识别"
                        else -> "使用设备生物识别保护界面数据"
                    },
                    checked = appLockEnabled,
                    onCheckedChange = onAppLockChange,
                    enabled = biometricAvailable,
                )
            }
        }
        item { SectionTitle("数据与支持") }
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                ArrowPreference(title = "导出课程日历", summary = "ICS 文件，包含作业与考试时间", onClick = onExportCalendar)
                ArrowPreference(title = "备份与恢复", summary = "加密备份、恢复码与原子恢复", onClick = { onNavigate(AppPage.Backup) })
                ArrowPreference(title = "诊断", summary = "运行能力、环境信息与诊断记录", onClick = { onNavigate(AppPage.Diagnostic) })
                ArrowPreference(title = "检查更新", summary = "当前版本 $version", onClick = { onNavigate(AppPage.Update) })
                ArrowPreference(title = "关于", summary = "应用信息、项目与开源许可", onClick = { onNavigate(AppPage.About) })
            }
        }
    }
}

internal data class PermissionSnapshot(
    val notifications: Boolean,
    val camera: Boolean,
    val fineLocation: Boolean,
    val coarseLocation: Boolean,
    val backgroundLocation: Boolean,
    val exactAlarm: Boolean,
    val batteryExempt: Boolean,
)

private fun readPermissions(context: Context): PermissionSnapshot {
    fun granted(permission: String) = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    return PermissionSnapshot(
        notifications = NotificationManagerCompat.from(context).areNotificationsEnabled() &&
            (Build.VERSION.SDK_INT < 33 || granted(Manifest.permission.POST_NOTIFICATIONS)),
        camera = granted(Manifest.permission.CAMERA),
        fineLocation = granted(Manifest.permission.ACCESS_FINE_LOCATION),
        coarseLocation = granted(Manifest.permission.ACCESS_COARSE_LOCATION),
        backgroundLocation = granted(Manifest.permission.ACCESS_BACKGROUND_LOCATION),
        exactAlarm = Build.VERSION.SDK_INT < 31 ||
            (context.getSystemService(Context.ALARM_SERVICE) as AlarmManager).canScheduleExactAlarms(),
        batteryExempt = (context.getSystemService(Context.POWER_SERVICE) as PowerManager)
            .isIgnoringBatteryOptimizations(context.packageName),
    )
}

@Composable
internal fun rememberPermissions(): PermissionSnapshot {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var snapshot by remember(context) { mutableStateOf(readPermissions(context)) }
    DisposableEffect(owner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) snapshot = readPermissions(context)
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    return snapshot
}

internal fun appDetailsIntent(context: Context): Intent =
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))

internal fun openSettings(context: Context, intent: Intent): String? = try {
    context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    null
} catch (_: ActivityNotFoundException) {
    context.getString(R.string.app_settings_unavailable, context.getString(R.string.app_name))
} catch (_: SecurityException) {
    "系统限制了此设置入口，请手动打开系统设置。"
}

@Composable
fun PermissionsScreen(modifier: Modifier, pendingReminders: Int = 0) {
    val context = LocalContext.current
    val status = rememberPermissions()
    var error by remember { mutableStateOf<String?>(null) }
    val appDetails = { error = openSettings(context, appDetailsIntent(context)) }
    LazyColumn(
        modifier = modifier,
        contentPadding = ScreenContentPadding(bottom = 40.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { SectionTitle("系统权限") }
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                ArrowPreference(
                    title = "通知", summary = if (status.notifications) "系统通知已允许" else "系统通知未允许",
                    onClick = {
                        error = openSettings(context, Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                    },
                )
                ArrowPreference(title = "相机", summary = if (status.camera) "已授予" else "未授予", onClick = appDetails)
                ArrowPreference(
                    title = "定位",
                    summary = when {
                        status.fineLocation && status.backgroundLocation -> "精确定位 · 允许后台访问"
                        status.fineLocation -> "精确定位 · 仅前台访问"
                        status.coarseLocation -> "大致位置 · 精确定位未授予"
                        else -> "未授予"
                    },
                    onClick = appDetails,
                )
                ArrowPreference(
                    title = "精确闹钟",
                    summary = when {
                        status.exactAlarm -> "系统允许精确提醒" + if (pendingReminders > 0) "；已安排 $pendingReminders 个" else "；当前没有待触发提醒"
                        else -> "未授权精确闹钟，提醒会近似触发" + if (pendingReminders > 0) "；已安排 $pendingReminders 个" else ""
                    },
                    onClick = {
                        error = openSettings(context, if (Build.VERSION.SDK_INT >= 31) {
                            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}"))
                        } else appDetailsIntent(context))
                    },
                )
            }
        }
        item { SectionTitle("后台运行") }
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                ArrowPreference(
                    title = "电池优化",
                    summary = if (status.batteryExempt) "已豁免电池优化" else "受系统电池优化管理",
                    onClick = { error = openSettings(context, Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) },
                )
                ArrowPreference(
                    title = "自启动",
                    summary = "系统未提供统一查询方式，请在应用设置中查看",
                    onClick = appDetails,
                )
            }
        }
        item { SectionTitle("OEM 后台限制") }
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                ArrowPreference(
                    title = "HyperOS / 其他品牌自启动",
                    summary = "系统不提供统一开关；请手动允许自启动并设为无限制",
                    onClick = { error = openSettings(context, appDetailsIntent(context)) },
                )
                ArrowPreference(
                    title = "应用设置",
                    summary = "查看电池、自启动与后台限制",
                    onClick = { error = openSettings(context, appDetailsIntent(context)) },
                )
            }
        }
        item {
            PreferenceNote(
                "强制停止后系统不会允许应用自动启动；重启后只恢复签到监控，学习队列保持暂停。" +
                    "允许电池白名单不代表系统不会终止进程。",
                Modifier.padding(horizontal = 12.dp),
            )
        }
        error?.let { message -> item { PreferenceNote(message, Modifier.padding(horizontal = 12.dp)) } }
    }
}

private val hourLabels = List(24) { "${it.toString().padStart(2, '0')}:00" }

@Composable
fun NotificationsScreen(
    modifier: Modifier,
    settings: AppSettings = AppSettings(),
    onSettingsChange: ((AppSettings) -> Unit)? = null,
    pendingReminders: Int = 0,
) {
    val context = LocalContext.current
    val permissions = rememberPermissions()
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { }
    val value = settings.notifications
    val update: (NotificationSettings) -> Unit = { onSettingsChange?.invoke(settings.copy(notifications = it)) }
    var error by remember { mutableStateOf<String?>(null) }
    LazyColumn(
        modifier = modifier,
        contentPadding = ScreenContentPadding(bottom = 40.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                ArrowPreference(
                    title = "系统通知",
                    summary = if (permissions.notifications) "已允许 · 管理系统通知设置" else "未允许 · 前往系统设置",
                    onClick = { error = openSettings(context, Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)) },
                )
                if (!permissions.notifications && Build.VERSION.SDK_INT >= 33) {
                    ArrowPreference(
                        title = "允许通知",
                        summary = "Android 13 及以上需要授权后才能显示提醒",
                        onClick = { permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                    )
                }
                ArrowPreference(
                    title = "截止提醒安排",
                    summary = if (pendingReminders == 0) {
                        "当前没有待触发的提醒"
                    } else {
                        "$pendingReminders 个提醒已按 72 / 24 / 2 小时安排"
                    },
                    onClick = { error = openSettings(context, Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)) },
                )
            }
        }
        item { SectionTitle("提醒类型") }
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                SwitchPreference(title = "签到", summary = "签到发现与处理结果", checked = value.attendance, enabled = onSettingsChange != null, onCheckedChange = { update(value.copy(attendance = it)) })
                SwitchPreference(title = "截止日期", summary = "作业与考试截止提醒", checked = value.deadlines, enabled = onSettingsChange != null, onCheckedChange = { update(value.copy(deadlines = it)) })
                SwitchPreference(title = "学习任务", summary = "任务暂停、阻断与完成", checked = value.study, enabled = onSettingsChange != null, onCheckedChange = { update(value.copy(study = it)) })
                SwitchPreference(title = "后台服务", summary = "后台运行受限提醒", checked = value.services, enabled = onSettingsChange != null, onCheckedChange = { update(value.copy(services = it)) })
                SwitchPreference(title = "登录失效", summary = "需要重新登录的账号", checked = value.session, enabled = onSettingsChange != null, onCheckedChange = { update(value.copy(session = it)) })
            }
        }
        item { SectionTitle("打扰与隐私") }
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                SwitchPreference(title = "免打扰时段", summary = "仅保存应用提醒偏好，不修改系统勿扰模式", checked = value.quietHours, enabled = onSettingsChange != null, onCheckedChange = { update(value.copy(quietHours = it)) })
                if (value.quietHours) {
                    OverlayDropdownPreference(title = "开始时间", summary = hourLabels[value.quietStartHour], showValue = false, items = hourLabels, selectedIndex = value.quietStartHour, enabled = onSettingsChange != null, onSelectedIndexChange = { update(value.copy(quietStartHour = it)) })
                    OverlayDropdownPreference(title = "结束时间", summary = hourLabels[value.quietEndHour] + if (value.quietEndHour <= value.quietStartHour) " · 次日" else "", showValue = false, items = hourLabels, selectedIndex = value.quietEndHour, enabled = onSettingsChange != null, onSelectedIndexChange = { update(value.copy(quietEndHour = it)) })
                }
                SwitchPreference(title = "锁屏隐藏内容", summary = "偏好在锁屏时隐藏账号与课程摘要", checked = value.hideLockScreenContent, enabled = onSettingsChange != null, onCheckedChange = { update(value.copy(hideLockScreenContent = it)) })
            }
        }
        item { PreferenceNote("截止提醒与登录失效通知会遵循免打扰、锁屏隐藏与用途开关。签到、学习与后台服务通知将在对应功能接入后使用相同偏好。", Modifier.padding(horizontal = 12.dp)) }
        error?.let { message -> item { PreferenceNote(message, Modifier.padding(horizontal = 12.dp)) } }
    }
}

@Composable
fun AutomationScreen(
    modifier: Modifier,
    settings: AppSettings = AppSettings(),
    onSettingsChange: ((AppSettings) -> Unit)? = null,
    pendingReminders: Int = 0,
    monitorRunning: Boolean = false,
    monitorError: String? = null,
    onMonitorRequested: ((Boolean) -> Unit)? = null,
) {
    val context = LocalContext.current
    val permissions = rememberPermissions()
    val value = settings.automation
    val update: (AutomationSettings) -> Unit = { onSettingsChange?.invoke(settings.copy(automation = it)) }
    val batteryOptions = listOf(0, 10, 20, 30, 40, 50)
    val speedOptions = listOf(1.0f, 1.1f, 1.2f, 1.3f, 1.4f, 1.5f, 1.6f, 1.7f, 1.8f, 1.9f, 2.0f)
    var error by remember { mutableStateOf<String?>(null) }
    LazyColumn(
        modifier = modifier,
        contentPadding = ScreenContentPadding(bottom = 40.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { SectionTitle("签到") }
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                SwitchPreference(
                    title = "后台签到监控",
                    summary = when {
                        monitorRunning -> "监控运行中 · 所有有效账号同时检查"
                        monitorError != null -> monitorError
                        value.monitorRequested -> "已启用，等待通知授权或服务启动"
                        else -> "关闭时只在下方“立即检查”时查询"
                    },
                    checked = value.monitorRequested,
                    enabled = onSettingsChange != null,
                    onCheckedChange = { enabled ->
                        if (onMonitorRequested != null) {
                            onMonitorRequested(enabled)
                        } else {
                            update(value.copy(monitorRequested = enabled))
                        }
                    },
                )
            }
        }
        item { SectionTitle("学习策略") }
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                SwitchPreference(title = "仅在 Wi-Fi 下学习", checked = value.wifiOnly, enabled = onSettingsChange != null, onCheckedChange = { update(value.copy(wifiOnly = it)) })
                OverlayDropdownPreference(
                    title = "电量下限", summary = "${value.minimumBattery}%", showValue = false,
                    items = batteryOptions.map { "$it%" }, selectedIndex = batteryOptions.indexOf(value.minimumBattery).coerceAtLeast(0),
                    enabled = onSettingsChange != null, onSelectedIndexChange = { update(value.copy(minimumBattery = batteryOptions[it])) },
                )
                OverlayDropdownPreference(title = "每日开始", summary = hourLabels[value.startHour], showValue = false, items = hourLabels, selectedIndex = value.startHour, enabled = onSettingsChange != null, onSelectedIndexChange = { update(value.copy(startHour = it)) })
                OverlayDropdownPreference(title = "每日结束", summary = if (value.startHour == value.endHour) "${hourLabels[value.endHour]} · 相同时间表示全天" else hourLabels[value.endHour] + if (value.endHour < value.startHour) " · 次日" else "", showValue = false, items = hourLabels, selectedIndex = value.endHour, enabled = onSettingsChange != null, onSelectedIndexChange = { update(value.copy(endHour = it)) })
                OverlayDropdownPreference(
                    title = "播放倍速",
                    summary = String.format(java.util.Locale.CHINA, "%.1fx", value.speed),
                    showValue = false,
                    items = speedOptions.map { String.format(java.util.Locale.CHINA, "%.1fx", it) },
                    selectedIndex = speedOptions.indexOf(value.speed).coerceAtLeast(0),
                    enabled = onSettingsChange != null,
                    onSelectedIndexChange = { update(value.copy(speed = speedOptions[it])) },
                )
                SwitchPreference(title = "队列完成后停止", checked = value.stopWhenDone, enabled = onSettingsChange != null, onCheckedChange = { update(value.copy(stopWhenDone = it)) })
            }
        }
        item { PreferenceNote("学习策略与倍速立即生效。任务运行需要课程任务点与已登录账号；课程日历可在“我的”中导出为 ICS。", Modifier.padding(horizontal = 12.dp)) }
        item { SectionTitle("提醒精度") }
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                ArrowPreference(
                    title = "精确提醒",
                    summary = when {
                        pendingReminders == 0 -> if (permissions.exactAlarm) {
                            "系统允许精确闹钟；当前没有待触发的截止提醒"
                        } else {
                            "未授权精确闹钟；当前没有待触发的截止提醒"
                        }
                        permissions.exactAlarm -> "已安排 $pendingReminders 个准点提醒"
                        else -> "已安排 $pendingReminders 个近似提醒 · 系统未授权精确闹钟"
                    },
                    onClick = { error = openSettings(context, if (Build.VERSION.SDK_INT >= 31) Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}")) else appDetailsIntent(context)) },
                )
            }
        }
        error?.let { message -> item { PreferenceNote(message, Modifier.padding(horizontal = 12.dp)) } }
    }
}

@Composable
fun DiagnosticScreen(
    modifier: Modifier,
    accountCount: Int = 0,
    courseCount: Int = 0,
    pendingReminders: Int = 0,
    messageCount: Int = 0,
    lastSyncAt: Long? = null,
    monitorRunning: Boolean = false,
    learningText: String? = null,
) {
    val context = LocalContext.current
    val permissions = rememberPermissions()
    var selectedTab by remember { mutableStateOf(0) }
    LazyColumn(
        modifier = modifier,
        contentPadding = ScreenContentPadding(bottom = 40.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { ScreenTabs(labels = listOf("概览", "记录"), selectedIndex = selectedTab, onSelected = { selectedTab = it }) }
        if (selectedTab == 0) {
            item { SectionTitle("运行能力") }
            item {
                InfoCard {
                    KeyValueRow("签到监控", if (monitorRunning) "specialUse 前台服务运行中" else "未运行")
                    KeyValueRow("学习服务", learningText ?: "无运行任务")
                    KeyValueRow("即时消息", "未接入（EaseMob 凭据需要登录密码）")
                    KeyValueRow("签到轮询", "活跃约 20 秒 / 空闲约 60 秒")
                    KeyValueRow(
                        "精确闹钟",
                        if (permissions.exactAlarm) "系统允许 · 精确提醒" else "未授权 · 近似提醒",
                    )
                    PreferenceNote("监控偏好不代表服务正在运行。以上为服务与系统授权的实时状态。")
                }
            }
            item { SectionTitle("应用环境") }
            item {
                InfoCard {
                    KeyValueRow("版本", installedVersion(context))
                    KeyValueRow("系统", "Android ${Build.VERSION.RELEASE} / API ${Build.VERSION.SDK_INT}")
                    KeyValueRow("通知授权", if (permissions.notifications) "系统允许" else "系统未允许")
                    KeyValueRow("电池优化", if (permissions.batteryExempt) "已豁免" else "未豁免")
                }
            }
            item { SectionTitle("本地数据") }
            item {
                InfoCard {
                    KeyValueRow("账号", "$accountCount / 5")
                    KeyValueRow("当前账号课程", "$courseCount 门")
                    KeyValueRow("最近同步", lastSyncAt?.let { formatTime(it) } ?: "尚未同步")
                    KeyValueRow("待触发提醒", "$pendingReminders 个")
                    KeyValueRow("消息", "$messageCount 条")
                    PreferenceNote("以上为本机数据库统计。诊断日志文件与缓存管理尚未接入，不会把缺少记录显示为运行正常。")
                }
            }
        } else {
            item {
                EmptyState(
                    title = "诊断记录尚不可用",
                    description = "当前版本未接入操作日志、错误分类与协议统计。这里不会把缺少记录显示为运行正常。",
                )
            }
        }
    }
}

@Composable
internal fun PreferenceNote(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier = modifier, style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
}
