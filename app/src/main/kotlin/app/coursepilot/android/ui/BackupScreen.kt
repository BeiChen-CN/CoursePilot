package app.coursepilot.android.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.coursepilot.android.data.AppGraph
import app.coursepilot.android.data.BackupCounts
import app.coursepilot.android.data.RestorePreview
import app.coursepilot.security.BackupCreation
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun BackupScreen(modifier: Modifier) {
    val context = LocalContext.current
    val graph = remember(context) { AppGraph.get(context) }
    val scope = rememberCoroutineScope()
    val owner = LocalLifecycleOwner.current
    var tab by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var attempted by remember { mutableStateOf(false) }
    var created by remember { mutableStateOf<BackupCreation?>(null) }
    var createdCounts by remember { mutableStateOf<BackupCounts?>(null) }
    var recoveryAck by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf(false) }

    var restoreBytes by remember { mutableStateOf<ByteArray?>(null) }
    var restoreName by remember { mutableStateOf<String?>(null) }
    var restoreSecret by remember { mutableStateOf("") }
    var useRecovery by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<RestorePreview?>(null) }
    var showRestoreConfirm by remember { mutableStateOf(false) }
    var restoredCounts by remember { mutableStateOf<BackupCounts?>(null) }

    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                password = ""
                confirm = ""
                restoreSecret = ""
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }

    val saveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { uri ->
        val bytes = created?.bytes ?: return@rememberLauncherForActivityResult
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                ?: error("无法写入所选文件")
        }.onSuccess { saved = true }
            .onFailure { error = it.message ?: "保存备份失败" }
    }
    val openLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: error("无法读取所选文件")
        }.onSuccess {
            restoreBytes = it
            restoreName = uri.lastPathSegment
            preview = null
            restoredCounts = null
            error = null
        }.onFailure { error = it.message ?: "读取备份失败" }
    }

    val validation = when {
        password.isEmpty() -> "请输入备份密码"
        password.length < 12 -> "密码至少需要 12 个字符"
        confirm.isEmpty() -> "请再次输入密码"
        password != confirm -> "两次输入的密码不一致"
        else -> null
    }
    LazyColumn(
        modifier = modifier,
        contentPadding = ScreenContentPadding(bottom = 40.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            ScreenTabs(
                labels = listOf("创建", "恢复"),
                selectedIndex = tab,
                onSelected = {
                    tab = it
                    error = null
                },
            )
        }
        item {
            PreferenceNote(
                "备份不包含登录会话、Keystore 密钥或 WebView 数据；恢复后账号需要重新登录。",
                Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            )
        }
        if (tab == 0) {
            if (created == null) {
                item { SectionTitle("加密备份") }
                item {
                    InfoCard {
                        PreferenceNote(
                            "使用 Argon2id 派生密码密钥，随机 256 位主密钥封装负载；文件还包含一次性恢复码。",
                        )
                        Text("备份密码", style = MiuixTheme.textStyles.body2)
                        TextField(
                            value = password,
                            onValueChange = { password = it },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        )
                        Text("再次输入密码", style = MiuixTheme.textStyles.body2)
                        TextField(
                            value = confirm,
                            onValueChange = { confirm = it },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        )
                        if (attempted && validation != null) {
                            Text(validation, style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.error)
                        }
                        Button(
                            onClick = {
                                attempted = true
                                if (validation != null || busy) return@Button
                                busy = true
                                error = null
                                scope.launch {
                                    try {
                                        val result = graph.backupRepository.create(password)
                                        created = result.first
                                        createdCounts = result.second
                                        recoveryAck = false
                                        saved = false
                                        password = ""
                                        confirm = ""
                                    } catch (t: Throwable) {
                                        error = t.message ?: "创建备份失败"
                                    } finally {
                                        busy = false
                                    }
                                }
                            },
                            enabled = !busy,
                            colors = ButtonDefaults.buttonColorsPrimary(),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) { Text(if (busy) "正在加密…" else "创建加密备份") }
                    }
                }
            } else {
                item { SectionTitle("恢复码（只展示一次）") }
                item {
                    InfoCard {
                        Text(
                            created?.recoveryCode.orEmpty(),
                            style = MiuixTheme.textStyles.body1,
                            color = MiuixTheme.colorScheme.primary,
                        )
                        PreferenceNote("请立即抄写并离线保存。密码与恢复码都无法从备份文件找回。")
                        SwitchPreference(
                            title = "我已保存恢复码",
                            summary = "未确认前不能保存备份文件",
                            checked = recoveryAck,
                            onCheckedChange = { recoveryAck = it },
                        )
                        createdCounts?.let { counts ->
                            KeyValueRow("账号", "${counts.accounts} 个")
                            KeyValueRow("课程", "${counts.courses} 门")
                            KeyValueRow("学习任务", "${counts.tasks} 个")
                            KeyValueRow("签到记录", "${counts.attendance} 条")
                            KeyValueRow("消息", "${counts.messages} 条")
                        }
                        Button(
                            onClick = {
                                val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmm", java.util.Locale.US)
                                    .format(java.util.Date())
                                saveLauncher.launch("coursepilot-$stamp.cpbak")
                            },
                            enabled = recoveryAck && !busy,
                            colors = ButtonDefaults.buttonColorsPrimary(),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) { Text(if (saved) "再次保存备份文件" else "保存备份文件") }
                        if (saved) {
                            Text("备份文件已保存", style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.primary)
                        }
                        Button(
                            onClick = {
                                created = null
                                createdCounts = null
                                saved = false
                                recoveryAck = false
                                attempted = false
                            },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) { Text("重新创建") }
                    }
                }
            }
        } else {
            item { SectionTitle("恢复备份") }
            item {
                InfoCard {
                    Text(
                        restoreName ?: "尚未选择备份文件",
                        style = MiuixTheme.textStyles.body1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                    Button(
                        onClick = { openLauncher.launch(arrayOf("application/octet-stream", "*/*")) },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) { Text("选择 .cpbak 文件") }
                    if (restoreBytes != null) {
                        SwitchPreference(
                            title = "使用恢复码",
                            summary = "关闭时使用备份密码",
                            checked = useRecovery,
                            onCheckedChange = { useRecovery = it; preview = null },
                        )
                        TextField(
                            value = restoreSecret,
                            onValueChange = { restoreSecret = it; preview = null },
                            label = if (useRecovery) "恢复码" else "备份密码",
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            singleLine = true,
                            visualTransformation = if (useRecovery) androidx.compose.ui.text.input.VisualTransformation.None
                            else PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(
                                keyboardType = if (useRecovery) KeyboardType.Text else KeyboardType.Password,
                            ),
                        )
                        Button(
                            onClick = {
                                val bytes = restoreBytes ?: return@Button
                                busy = true
                                error = null
                                scope.launch {
                                    try {
                                        preview = graph.backupRepository.previewRestore(
                                            bytes,
                                            restoreSecret,
                                            useRecovery,
                                        )
                                    } catch (t: Throwable) {
                                        preview = null
                                        error = t.message ?: "无法解密备份"
                                    } finally {
                                        busy = false
                                    }
                                }
                            },
                            enabled = !busy && restoreSecret.isNotBlank(),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) { Text(if (busy) "正在校验…" else "解密并预览") }
                    }
                    preview?.let { value ->
                        KeyValueRow("备份版本", value.envelope.version.toString())
                        KeyValueRow(
                            "创建时间",
                            formatTime(value.envelope.createdAt),
                        )
                        KeyValueRow("账号", "${value.counts.accounts} 个")
                        KeyValueRow("课程", "${value.counts.courses} 门")
                        KeyValueRow("学习任务", "${value.counts.tasks} 个")
                        KeyValueRow("签到记录", "${value.counts.attendance} 条")
                        KeyValueRow("消息与统计", "${value.counts.messages + value.counts.stats} 条")
                        PreferenceNote("恢复会原子替换本机课程、队列、历史、消息、统计与设置；旧登录会话会被清除。")
                        Button(
                            onClick = { showRestoreConfirm = true },
                            enabled = !busy,
                            colors = ButtonDefaults.buttonColorsPrimary(),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) { Text("恢复此备份") }
                    }
                    restoredCounts?.let { counts ->
                        Text("恢复完成", style = MiuixTheme.textStyles.title4)
                        PreferenceNote(
                            "已恢复 ${counts.accounts} 个账号、${counts.courses} 门课程与 ${counts.tasks} 个学习任务。" +
                                "请重新登录账号；旧会话未包含在备份中。",
                        )
                    }
                }
            }
        }
        error?.let { message ->
            item {
                Text(
                    message,
                    modifier = Modifier.padding(horizontal = 12.dp),
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.error,
                )
            }
        }
    }
    if (showRestoreConfirm) {
        OverlayDialog(
            show = true,
            title = "替换本机数据？",
            summary = "恢复会覆盖当前课程、队列、历史、消息、统计与设置，并清除登录会话。此操作不可撤销。",
            onDismissRequest = { showRestoreConfirm = false },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { showRestoreConfirm = false },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("取消") }
                Button(
                    onClick = {
                        showRestoreConfirm = false
                        val bytes = restoreBytes ?: return@Button
                        busy = true
                        error = null
                        app.coursepilot.android.service.StudyRunnerService.stop(context)
                        app.coursepilot.android.service.AttendanceMonitorService.stop(context)
                        scope.launch {
                            try {
                                restoredCounts = graph.backupRepository.restore(
                                    bytes,
                                    restoreSecret,
                                    useRecovery,
                                )
                                preview = null
                            } catch (t: Throwable) {
                                error = t.message ?: "恢复失败，原数据未修改"
                            } finally {
                                busy = false
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColorsPrimary(),
                ) { Text("恢复并替换") }
            }
        }
    }
}
