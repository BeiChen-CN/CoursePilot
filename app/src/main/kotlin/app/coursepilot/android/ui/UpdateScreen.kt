package app.coursepilot.android.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import app.coursepilot.android.BuildConfig
import app.coursepilot.android.R
import app.coursepilot.android.data.UpdateCheck
import app.coursepilot.android.data.UpdateChecker
import app.coursepilot.android.data.UpdateDownload
import java.io.File
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

private sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data class Done(val result: UpdateCheck) : UpdateState
    data object Downloading : UpdateState
    data class Downloaded(val file: File) : UpdateState
    data class Failed(val reason: String) : UpdateState
}

@Composable
fun UpdateScreen(modifier: Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val checker = remember(context) {
        UpdateChecker(
            context = context,
            owner = BuildConfig.UPDATE_REPO_OWNER,
            repo = BuildConfig.UPDATE_REPO_NAME,
        )
    }
    var state by remember { mutableStateOf<UpdateState>(UpdateState.Idle) }
    var installError by remember { mutableStateOf<String?>(null) }
    val version = remember(context) { installedVersion(context) }

    fun install(file: File) {
        installError = null
        runCatching {
            if (!context.packageManager.canRequestPackageInstalls()) {
                context.startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:${context.packageName}"),
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
                installError = "允许安装未知应用后，返回此处再次点击安装"
                return
            }
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", file)
            context.startActivity(
                Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }.onFailure { installError = it.message ?: "无法打开系统安装器" }
    }

    LazyColumn(
        modifier = modifier,
        contentPadding = ScreenContentPadding(bottom = 40.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { SectionTitle("已安装版本") }
        item {
            InfoCard {
                Text(context.getString(R.string.app_name), style = MiuixTheme.textStyles.title3)
                KeyValueRow("版本", version)
                KeyValueRow("包名", context.packageName)
                if (BuildConfig.DEBUG) {
                    PreferenceNote("调试构建不允许安装更新，请使用正式签名版本。")
                }
            }
        }
        item { SectionTitle("更新渠道") }
        item {
            InfoCard {
                Text("公开 GitHub Releases", style = MiuixTheme.textStyles.title4)
                PreferenceNote("仅在点击检查时联网。下载后必须先通过 SHA-256、包名、版本号和签名指纹校验，才会打开系统安装器。")
                if (!checker.configured) {
                    PreferenceNote("当前构建未配置发布仓库；应用不会猜测更新地址，也不会在后台定时检查。")
                }
                Button(
                    onClick = {
                        state = UpdateState.Checking
                        scope.launch {
                            state = UpdateState.Done(checker.check())
                        }
                    },
                    enabled = checker.configured && state != UpdateState.Checking && !BuildConfig.DEBUG,
                    colors = ButtonDefaults.buttonColorsPrimary(),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) { Text(if (state == UpdateState.Checking) "正在检查…" else "检查更新") }
            }
        }
        when (val current = state) {
            is UpdateState.Done -> when (val result = current.result) {
                is UpdateCheck.Unavailable -> item {
                    InfoCard { PreferenceNote("无法检查更新：${result.reason}") }
                }
                is UpdateCheck.UpToDate -> item {
                    InfoCard { Text("已是最新版本 ${result.versionName}", style = MiuixTheme.textStyles.title4) }
                }
                is UpdateCheck.Available -> item {
                    InfoCard {
                        val info = result.info
                        Text("发现 ${info.versionName}", style = MiuixTheme.textStyles.title4)
                        KeyValueRow("标签", info.tag)
                        KeyValueRow("大小", formatBytes(info.sizeBytes))
                        KeyValueRow("SHA-256", info.sha256)
                        if (info.notes.isNotBlank()) {
                            PreferenceNote(info.notes)
                        }
                        Button(
                            onClick = {
                                state = UpdateState.Downloading
                                scope.launch {
                                    state = when (val download = checker.download(info)) {
                                        is UpdateDownload.Ready -> UpdateState.Downloaded(download.file)
                                        is UpdateDownload.Failed -> UpdateState.Failed(download.reason)
                                    }
                                }
                            },
                            enabled = state != UpdateState.Downloading,
                            colors = ButtonDefaults.buttonColorsPrimary(),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) { Text(if (state == UpdateState.Downloading) "正在下载并校验…" else "下载并校验") }
                    }
                }
            }
            is UpdateState.Downloaded -> item {
                InfoCard {
                    Text("校验通过", style = MiuixTheme.textStyles.title4, color = MiuixTheme.colorScheme.primary)
                    PreferenceNote("APK 的 SHA-256、包名、版本号和签名指纹均与当前应用一致。")
                    Button(
                        onClick = { install(current.file) },
                        colors = ButtonDefaults.buttonColorsPrimary(),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) { Text("打开系统安装器") }
                    PreferenceNote("应用不会静默安装；系统安装器仍会请求确认。")
                }
            }
            is UpdateState.Downloading -> item {
                InfoCard { PreferenceNote("正在下载，完成后会自动校验；失败文件会被删除。") }
            }
            is UpdateState.Failed -> item {
                InfoCard {
                    Text("更新失败", style = MiuixTheme.textStyles.title4, color = MiuixTheme.colorScheme.error)
                    PreferenceNote(current.reason)
                }
            }
            else -> Unit
        }
        installError?.let { message ->
            item {
                Text(
                    message,
                    modifier = Modifier.fillMaxWidth(),
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.error,
                )
            }
        }
    }
}

private fun formatBytes(bytes: Long): String = when {
    bytes <= 0 -> "未知"
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "${bytes / 1024} KB"
    else -> String.format(java.util.Locale.US, "%.1f MB", bytes / 1024.0 / 1024.0)
}
