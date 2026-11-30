package app.coursepilot.android.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.coursepilot.android.BuildConfig
import app.coursepilot.android.R
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun AccountsScreen(
    modifier: Modifier,
    accounts: List<app.coursepilot.model.Account>,
    activeAccountId: String?,
    onAddAccount: () -> Unit,
    onSwitch: (String) -> Unit,
    onDelete: (String) -> Unit,
) {
    var pendingDelete by remember { mutableStateOf<app.coursepilot.model.Account?>(null) }
    LazyColumn(
        modifier = modifier,
        contentPadding = ScreenContentPadding(bottom = 40.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (accounts.isEmpty()) {
            item {
                EmptyState(
                    title = "还没有账号",
                    description = "通过学习通官方登录页登录，成功后可查看自己的课程。最多保存 5 个账号。",
                    actionLabel = "登录账号",
                    onAction = onAddAccount,
                )
            }
        } else {
            item { SectionTitle("已保存账号 · ${accounts.size}/5") }
            items(items = accounts, key = { it.id }, contentType = { "account" }) { account ->
                AccountCard(
                    account = account,
                    active = account.id == activeAccountId,
                    onSwitch = { onSwitch(account.id) },
                    onDelete = { pendingDelete = account },
                )
            }
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    ArrowPreference(
                        title = "添加或重新登录账号",
                        summary = "同一账号重新登录会更新会话，不新增副本",
                        onClick = onAddAccount,
                    )
                }
            }
            item {
                PreferenceNote(
                    "每个账号使用独立的加密会话与课程缓存，切换账号不会混用数据。登录失效只会暂停对应账号，" +
                        "不会影响其他账号。删除账号会同时清除其会话、课程缓存、消息、提醒和统计。",
                    Modifier.padding(horizontal = 12.dp),
                )
            }
        }
    }
    pendingDelete?.let { account ->
        OverlayDialog(
            show = true,
            title = "删除账号？",
            summary = "将清除“${account.displayName}”的登录会话、课程缓存、消息、提醒和统计，无法撤销。",
            onDismissRequest = { pendingDelete = null },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { pendingDelete = null }, modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColorsPrimary()) { Text("保留账号") }
                Button(
                    onClick = {
                        onDelete(account.id)
                        pendingDelete = null
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("删除账号") }
            }
        }
    }
}

@Composable
private fun AccountCard(
    account: app.coursepilot.model.Account,
    active: Boolean,
    onSwitch: () -> Unit,
    onDelete: () -> Unit,
) {
    val stateLabel = when (account.sessionState) {
        app.coursepilot.model.SessionState.Active -> if (active) "当前使用中" else "会话有效"
        app.coursepilot.model.SessionState.Expired -> "登录已失效，需重新登录"
        app.coursepilot.model.SessionState.Missing -> "缺少登录会话，恢复备份后需重新登录"
    }
    val stateColor = when (account.sessionState) {
        app.coursepilot.model.SessionState.Active -> MiuixTheme.colorScheme.primary
        else -> MiuixTheme.colorScheme.error
    }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(account.displayName, style = MiuixTheme.textStyles.title4)
            Text(
                account.schoolName.takeIf { it.isNotBlank() } ?: "学校信息未提供",
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            Text(stateLabel, style = MiuixTheme.textStyles.footnote1, color = stateColor)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!active) {
                    Button(onClick = onSwitch, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                        Text("切换使用")
                    }
                }
                Button(
                    onClick = onDelete,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) { Text("删除") }
            }
        }
    }
}

@Suppress("DEPRECATION")
private fun installedPackage(context: Context): PackageInfo? = try {
    if (Build.VERSION.SDK_INT >= 33) {
        context.packageManager.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
    } else {
        context.packageManager.getPackageInfo(context.packageName, 0)
    }
} catch (_: PackageManager.NameNotFoundException) {
    null
}

internal fun installedVersion(context: Context): String {
    val info = installedPackage(context) ?: return "无法读取已安装版本"
    return "${info.versionName ?: "未提供版本名"} (${info.longVersionCode})"
}

private fun openProjectLink(context: Context, url: String): String? = try {
    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    null
} catch (_: ActivityNotFoundException) {
    "未找到可打开网页的应用，请使用浏览器访问下方项目地址。"
} catch (_: SecurityException) {
    "系统限制了网页跳转，请使用浏览器访问下方项目地址。"
}

@Composable
fun AboutScreen(modifier: Modifier, onCheckForUpdates: () -> Unit) {
    val context = LocalContext.current
    val version = remember(context) { installedVersion(context) }
    val repoOwner = BuildConfig.UPDATE_REPO_OWNER
    val repoName = BuildConfig.UPDATE_REPO_NAME
    val repository = "$repoOwner/$repoName"
    var linkError by remember { mutableStateOf<String?>(null) }
    LazyColumn(
        modifier = modifier,
        contentPadding = ScreenContentPadding(bottom = 40.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            InfoCard {
                Text(context.getString(R.string.app_name), style = MiuixTheme.textStyles.title3)
                Text("课程与学习任务管理 · 非官方", style = MiuixTheme.textStyles.body1)
                PreferenceNote("版本 $version")
                PreferenceNote("用于查看自己学习通账号的课程信息，不代表学习通或学校，也不提供官方支持。")
            }
        }
        item { SectionTitle("项目与使用") }
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                if (repoOwner.isNotBlank() && repoName.isNotBlank()) {
                    ArrowPreference(
                        title = "GitHub 发布仓库",
                        summary = repository,
                        onClick = { linkError = openProjectLink(context, "https://github.com/$repository") },
                    )
                }
                ArrowPreference(title = "检查更新", onClick = onCheckForUpdates)
                ArrowPreference(
                    title = "学习通官方页面", summary = "i.chaoxing.com",
                    onClick = { linkError = openProjectLink(context, "https://i.chaoxing.com") },
                )
            }
        }
        item { SectionTitle("开源组件与许可") }
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                ArrowPreference(
                    title = "Miuix", summary = "compose-miuix-ui 贡献者 · Apache-2.0\ngithub.com/compose-miuix-ui/miuix",
                    onClick = { linkError = openProjectLink(context, "https://github.com/compose-miuix-ui/miuix/blob/main/LICENSE") },
                )
                ArrowPreference(
                    title = "Compose Multiplatform", summary = "JetBrains 与贡献者 · Apache-2.0\ngithub.com/JetBrains/compose-multiplatform",
                    onClick = { linkError = openProjectLink(context, "https://github.com/JetBrains/compose-multiplatform/blob/master/LICENSE.txt") },
                )
                ArrowPreference(
                    title = "AndroidX", summary = "Android Open Source Project · Apache-2.0\n包含 Lifecycle、DataStore、Room 等组件",
                    onClick = { linkError = openProjectLink(context, "https://android.googlesource.com/platform/frameworks/support/+/androidx-main/LICENSE.txt") },
                )
                ArrowPreference(
                    title = "OkHttp", summary = "Square 与贡献者 · Apache-2.0\ngithub.com/square/okhttp",
                    onClick = { linkError = openProjectLink(context, "https://github.com/square/okhttp/blob/master/LICENSE.txt") },
                )
                ArrowPreference(
                    title = "jsoup", summary = "Jonathan Hedley 与贡献者 · MIT\njsoup.org/license",
                    onClick = { linkError = openProjectLink(context, "https://jsoup.org/license") },
                )
            }
        }
        item { SectionTitle("界面参考") }
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                ArrowPreference(
                    title = "Miuix 官方示例", summary = "组件、设置分组与交互参考",
                    onClick = { linkError = openProjectLink(context, "https://github.com/compose-miuix-ui/miuix/tree/main/example") },
                )
                ArrowPreference(
                    title = "KernelSU", summary = "布局参考 · 根许可 GPL-3.0，具体文件以各自声明为准\ngithub.com/tiann/KernelSU",
                    onClick = { linkError = openProjectLink(context, "https://github.com/tiann/KernelSU/blob/main/LICENSE") },
                )
            }
        }
        linkError?.let { message -> item { PreferenceNote(message, Modifier.padding(horizontal = 12.dp)) } }
    }
}
