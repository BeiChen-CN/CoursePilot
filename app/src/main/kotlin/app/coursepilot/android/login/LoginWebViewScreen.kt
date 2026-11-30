package app.coursepilot.android.login

import android.annotation.SuppressLint
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.saveable.rememberSaveable
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.navigationBarsPadding
import app.coursepilot.android.ui.EmptyState
import android.webkit.WebResourceError
import android.graphics.Bitmap
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

data class LoginSession(
    val finalUrl: String,
    val rawCookieHeader: String,
)

/**
 * Single official login WebView. Only one instance may exist at a time; the
 * caller must hold WebViewGate for the whole lifetime.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun LoginWebViewScreen(
    onFinished: (LoginSession) -> Unit,
    onCancel: () -> Unit,
) {
    var progress by remember { mutableIntStateOf(0) }
    var finished by remember { mutableStateOf(false) }
    var confirmExit by rememberSaveable { mutableStateOf(false) }
    var loadFailed by remember { mutableStateOf(false) }
    val holder = remember { WebViewHolder() }
    val ownsWebView = remember { app.coursepilot.network.WebViewGate.acquire() }
    BackHandler { confirmExit = true }
    DisposableEffect(Unit) {
        onDispose {
            holder.release()
            if (ownsWebView) app.coursepilot.network.WebViewGate.release()
        }
    }
    if (!ownsWebView) {
        EmptyState(
            title = "登录页正在使用",
            description = "同一时间只能打开一个学习通登录页。请先完成或取消当前登录。",
            actionLabel = "返回",
            onAction = onCancel,
        )
        return
    }

    Scaffold(topBar = {
        SmallTopAppBar(
            title = "登录学习通",
            navigationIcon = {
                IconButton(onClick = { confirmExit = true }) {
                    Text("取消", color = MiuixTheme.colorScheme.primary)
                }
            },
        )
    }) { insets ->
        Column(Modifier.fillMaxSize().padding(insets).navigationBarsPadding()) {
            Text(
                "在学习通官方页面完成登录，应用不会保存密码。",
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            if (progress in 1..99) {
                Box(Modifier.fillMaxWidth().height(2.dp).background(MiuixTheme.colorScheme.primary.copy(alpha = 0.15f))) {
                    Box(Modifier.fillMaxWidth(progress / 100f).height(2.dp).background(MiuixTheme.colorScheme.primary))
                }
            }
            if (loadFailed) {
                EmptyState("登录页面暂时无法打开", "检查网络后重新加载。", "重新加载") {
                    loadFailed = false
                    holder.reload()
                }
            }
            AndroidView(
                modifier = Modifier.fillMaxWidth().weight(1f),
                factory = { context ->
                    WebView(context).apply {
                        var initialUid: String? = null
                        holder.attach(this)
                        configureForLogin(
                            onProgress = { progress = it },
                            onFailure = { loadFailed = true },
                            onLoginDetected = { url ->
                                if (finished) return@configureForLogin
                                val cookie = CookieManager.getInstance().getCookie(url).orEmpty()
                                val uid = cookie.split(';').firstNotNullOfOrNull { part ->
                                    part.trim().takeIf { it.startsWith("_uid=") }
                                        ?.substringAfter('=')?.takeIf { it.isNotBlank() }
                                }
                                if (uid != null && uid != initialUid) {
                                    finished = true
                                    onFinished(LoginSession(url, cookie))
                                }
                            },
                        )
                        val cookies = CookieManager.getInstance()
                        cookies.removeAllCookies {
                            // Chaoxing can also auto-restore the previous account
                            // from WebView local storage; clear both contexts before
                            // opening the next account.
                            android.webkit.WebStorage.getInstance().deleteAllData()
                            cookies.flush()
                            clearCache(true)
                            clearHistory()
                            initialUid = cookies.getCookie(LOGIN_URL)?.let { value ->
                                value.split(';').firstOrNull { it.trim().startsWith("_uid=") }
                                    ?.substringAfter('=')?.trim()?.takeIf { it.isNotBlank() }
                            }
                            post { runCatching { loadUrl(LOGIN_URL) } }
                        }
                    }
                },
            )
        }
        OverlayDialog(
            show = confirmExit,
            title = "退出登录？",
            summary = "尚未完成的登录将被取消。",
            onDismissRequest = { confirmExit = false },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { confirmExit = false }, modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColorsPrimary()) { Text("继续登录") }
                Button(onClick = onCancel, modifier = Modifier.fillMaxWidth()) { Text("退出登录") }
            }
        }
    }
}

private class WebViewHolder {
    private var webView: WebView? = null

    fun attach(view: WebView) {
        webView = view
    }

    fun reload() { webView?.loadUrl(LOGIN_URL) }

    fun release() {
        val view = webView ?: return
        view.stopLoading()
        view.loadUrl("about:blank")
        view.clearHistory()
        view.clearCache(true)
        view.clearFormData()
        view.destroy()
        android.webkit.WebStorage.getInstance().deleteAllData()
        CookieManager.getInstance().removeAllCookies(null)
        CookieManager.getInstance().flush()
        webView = null
    }
}

private fun WebView.configureForLogin(
    onProgress: (Int) -> Unit,
    onLoginDetected: (String) -> Unit,
    onFailure: () -> Unit,
) {
    settings.javaScriptEnabled = true
    settings.domStorageEnabled = true
    settings.databaseEnabled = false
    settings.useWideViewPort = true
    settings.loadWithOverviewMode = false
    settings.builtInZoomControls = false
    settings.displayZoomControls = false
    settings.allowFileAccess = false
    settings.allowContentAccess = false
    settings.setSupportMultipleWindows(false)
    settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
    settings.userAgentString = DESKTOP_UA
    CookieManager.getInstance().setAcceptCookie(true)
    CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)

    webViewClient = object : WebViewClient() {
        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (request.isForMainFrame) onFailure()
        }

        override fun shouldOverrideUrlLoading(
            view: WebView,
            request: WebResourceRequest,
        ): Boolean = !isChaoxingHost(request.url.host)

        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
            onProgress(10)
        }

        override fun onPageFinished(view: WebView, url: String?) {
            view.clearFocus()
            view.postDelayed({
                view.scrollTo(0, 0)
                view.evaluateJavascript(
                    "(function(){window.scrollTo(0,0);" +
                        "document.documentElement.scrollTop=0;document.body.scrollTop=0;})();",
                    null,
                )
            }, 400)
            onProgress(100)
            if (url != null) onLoginDetected(url)
        }
    }
    webChromeClient = object : WebChromeClient() {
        override fun onProgressChanged(view: WebView?, newProgress: Int) {
            onProgress(newProgress)
        }
    }
}

private fun isChaoxingHost(host: String?): Boolean {
    if (host.isNullOrBlank()) return false
    val normalized = host.lowercase()
    return normalized == "chaoxing.com" || normalized.endsWith(".chaoxing.com")
}

private const val LOGIN_URL =
    "https://passport2.chaoxing.com/login?fid=&refer=http%3A%2F%2Fi.chaoxing.com"

private const val DESKTOP_UA =
    "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/128.0.0.0 Mobile Safari/537.36"
