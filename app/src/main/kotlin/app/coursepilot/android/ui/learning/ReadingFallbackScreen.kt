package app.coursepilot.android.ui.learning

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import app.coursepilot.android.ui.EmptyState
import app.coursepilot.network.ChaoxingCookies
import app.coursepilot.network.WebViewGate
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * Visible reading fallback: the official Chaoxing page is shown in a real,
 * attached WebView. Leaving the screen stops loading and drops the WebView
 * together with its cache.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun ReadingFallbackScreen(
    modifier: Modifier = Modifier,
    url: String,
    cookieHeader: String?,
    cookieLoading: Boolean = false,
    onClose: () -> Unit,
) {
    val holder = remember { ReadingWebViewHolder() }
    val ownsGate = remember { WebViewGate.acquire() }
    var progress by remember { mutableIntStateOf(0) }
    var loadFailed by remember { mutableStateOf(false) }

    BackHandler(onBack = onClose)
    DisposableEffect(Unit) {
        onDispose {
            holder.release()
            if (ownsGate) WebViewGate.release()
        }
    }
    if (!ownsGate) {
        EmptyState(
            title = "页面正在使用",
            description = "同一时间只能打开一个学习通网页。请先关闭登录页或其他阅读页。",
            actionLabel = "返回",
            onAction = onClose,
        )
        return
    }
    if (cookieLoading) {
        EmptyState(
            title = "正在读取登录会话",
            description = "请稍候，正在为该账号准备阅读页面。",
            actionLabel = "返回",
            onAction = onClose,
        )
        return
    }
    if (cookieHeader.isNullOrBlank()) {
        EmptyState(
            title = "无法打开阅读页面",
            description = "该任务所属账号的登录会话不可用，请重新登录后再试。",
            actionLabel = "返回",
            onAction = onClose,
        )
        return
    }

    Column(modifier = modifier.fillMaxSize()) {
        Button(
            onClick = onClose,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 12.dp)
                .heightIn(min = 48.dp),
            colors = ButtonDefaults.buttonColorsPrimary(),
        ) {
            Text("停止并返回")
        }
        Text(
            "页面由学习通官方提供，完成后返回任务页。",
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        if (progress in 1..99) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.15f)),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(progress / 100f)
                        .height(2.dp)
                        .background(MiuixTheme.colorScheme.primary),
                )
            }
        }
        if (loadFailed) {
            Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("页面暂时无法打开", style = MiuixTheme.textStyles.title4)
                    Text(
                        "检查网络与学习通登录状态后重新加载。",
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                    Button(
                        onClick = {
                            loadFailed = false
                            holder.reload()
                        },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text("重新加载")
                    }
                }
            }
        }
        AndroidView(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            factory = { context ->
                WebView(context).apply {
                    tag = url
                    holder.attach(this)
                    configureForReading(
                        onProgress = { progress = it },
                        onFailure = { loadFailed = true },
                    )
                    prepareAndLoad(this, url, cookieHeader)
                }
            },
            update = { view ->
                if (view.tag != url) {
                    view.tag = url
                    loadFailed = false
                    view.loadUrl(url)
                }
            },
        )
    }
}

private class ReadingWebViewHolder {
    private var webView: WebView? = null

    fun attach(view: WebView) {
        webView = view
    }

    fun reload() {
        webView?.reload()
    }

    fun release() {
        val view = webView ?: return
        webView = null
        view.stopLoading()
        view.loadUrl("about:blank")
        view.clearHistory()
        view.clearFormData()
        view.clearCache(true)
        view.destroy()
        WebStorage.getInstance().deleteAllData()
        CookieManager.getInstance().removeAllCookies(null)
        CookieManager.getInstance().flush()
    }
}

private fun prepareAndLoad(webView: WebView, url: String, cookieHeader: String) {
    val manager = CookieManager.getInstance()
    manager.setAcceptCookie(true)
    manager.setAcceptThirdPartyCookies(webView, false)
    manager.removeAllCookies {
        val pageHost = runCatching { java.net.URI(url).host }.getOrNull()
        val hosts = buildSet {
            add("chaoxing.com")
            add("i.chaoxing.com")
            add("mooc1.chaoxing.com")
            add("mobilelearn.chaoxing.com")
            add("passport2.chaoxing.com")
            pageHost?.takeIf { it.endsWith("chaoxing.com") }?.let(::add)
        }
        ChaoxingCookies.parse(cookieHeader).forEach { cookie ->
            val value = "${cookie.name}=${cookie.value}; path=/"
            hosts.forEach { host ->
                manager.setCookie("https://$host", value)
            }
        }
        manager.flush()
        webView.post {
            runCatching { webView.loadUrl(url) }
        }
    }
}

private fun isChaoxingHost(host: String?): Boolean {
    if (host.isNullOrBlank()) return false
    val normalized = host.lowercase()
    return normalized == "chaoxing.com" || normalized.endsWith(".chaoxing.com")
}

private fun WebView.configureForReading(
    onProgress: (Int) -> Unit,
    onFailure: () -> Unit,
) {
    settings.apply {
        // Chaoxing's reader requires JavaScript. No JavaScript bridge is
        // registered, and file/content access plus mixed content stay off.
        javaScriptEnabled = true
        domStorageEnabled = true
        databaseEnabled = false
        allowFileAccess = false
        allowContentAccess = false
        allowFileAccessFromFileURLs = false
        allowUniversalAccessFromFileURLs = false
        setSupportMultipleWindows(false)
        javaScriptCanOpenWindowsAutomatically = false
        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        builtInZoomControls = false
        displayZoomControls = false
        useWideViewPort = true
        loadWithOverviewMode = true
    }

    webViewClient = object : WebViewClient() {
        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
            onProgress(10)
        }

        override fun onPageFinished(view: WebView, url: String?) {
            view.clearFocus()
            onProgress(100)
        }

        override fun onReceivedError(
            view: WebView,
            request: WebResourceRequest,
            error: WebResourceError,
        ) {
            if (request.isForMainFrame) onFailure()
        }

        override fun shouldOverrideUrlLoading(
            view: WebView,
            request: WebResourceRequest,
        ): Boolean = !isChaoxingHost(request.url.host)
    }

    webChromeClient = object : WebChromeClient() {
        override fun onProgressChanged(view: WebView?, newProgress: Int) {
            onProgress(newProgress)
        }
    }
}
