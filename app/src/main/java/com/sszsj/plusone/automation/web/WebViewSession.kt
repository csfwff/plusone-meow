package com.sszsj.plusone.automation.web

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * 一个 WebView 会话容器。
 *
 * 从 M1 就抽象出来（`WebViewSession(containerId)`），因为 M5 的多账号隔离
 * 需要独立进程 + `setDataDirectorySuffix()`，届时调用方不用改（规格 §4.3）。
 *
 * 红线：这里只负责让用户**自己**登录，不读取、不导出任何凭证。
 */
class WebViewSession(
    val containerId: String,
    private val context: Context,
) {

    @SuppressLint("SetJavaScriptEnabled")
    fun create(onPageFinished: (String) -> Unit = {}): WebView {
        val webView = WebView(context)
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            // 直接设标准 Chrome UA，而不是从默认值里删 "; wv"
            userAgentString = UserAgents.STANDARD_CHROME_MOBILE
            // 关键：不要强制宽视口。
            // useWideViewPort 会把没有 / 忽略 meta viewport 的站点按 ~980px 排版再缩放，
            // 于是 GOG 那种"居中一张登录卡"的页面在手机上就变成屏幕中间一个小框。
            useWideViewPort = false
            loadWithOverviewMode = false
            textZoom = 100
            builtInZoomControls = true
            displayZoomControls = false
            mediaPlaybackRequiresUserGesture = true
            setSupportMultipleWindows(true)
        }

        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(webView, true)
        }

        // 关掉 Android 的"算法化深色"。
        // 已踩坑：GOG 登录页 DOM 完整（输入框、按钮、邮箱都在），但屏幕上只有一个小框、
        // 文字全看不见 —— 典型就是自动深色把前景色反转成白字白底。
        runCatching {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
                WebSettingsCompat.setAlgorithmicDarkeningAllowed(webView.settings, false)
            }
        }
        // 混合内容放宽到"兼容模式"：部分站点资源走 http，严格模式会让 CSS 只加载一半，
        // 表现同样是有 DOM 没样式。
        runCatching {
            webView.settings.mixedContentMode =
                android.webkit.WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        }
        webView.setBackgroundColor(android.graphics.Color.WHITE)

        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                CookieManager.getInstance().flush()
                url?.let(onPageFinished)
            }
        }
        return webView
    }

    fun flushCookies() {
        runCatching { CookieManager.getInstance().flush() }
    }

    /**
     * 按域名清理 Cookie + WebStorage，不做全量清库（规格 §4.3），
     * 免得清 Steam 登录态时把别的平台一起带走。
     */
    fun clearForDomains(domains: List<String>) {
        val manager = CookieManager.getInstance()
        domains.forEach { domain ->
            val bases = listOf("https://$domain", "https://www.$domain", "https://store.$domain")
            bases.forEach { base ->
                runCatching { manager.getCookie(base) }
                    .getOrNull()
                    ?.split(';')
                    ?.map { it.substringBefore('=').trim() }
                    ?.filter { it.isNotEmpty() }
                    ?.forEach { name ->
                        runCatching { manager.setCookie(base, "$name=; Max-Age=0; Path=/") }
                    }
            }
        }
        runCatching { WebStorage.getInstance().deleteAllData() }
        manager.flush()
    }

    companion object {
        /** 诊断需要：允许 chrome://inspect 连上来。Release 也不关，靠入口隐藏。 */
        fun enableWebViewDebugging() {
            runCatching { WebView.setWebContentsDebuggingEnabled(true) }
        }
    }
}

/** 基于 WebView 的 [PageDriver]，负责把回调式 API 包成挂起函数。 */
class WebViewPageDriver(private val webView: WebView) : PageDriver {

    private val mainHandler = Handler(Looper.getMainLooper())

    override suspend fun load(url: String) {
        val latch = kotlinx.coroutines.CompletableDeferred<Unit>()
        mainHandler.post {
            webView.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, finishedUrl: String?) {
                    super.onPageFinished(view, finishedUrl)
                    CookieManager.getInstance().flush()
                    latch.complete(Unit)
                }
            }
            webView.loadUrl(url)
        }
        // 页面加载失败也要继续，交给后续的等待步骤去判定
        kotlinx.coroutines.withTimeoutOrNull(PAGE_LOAD_TIMEOUT) { latch.await() }
        settle(500)
    }

    override suspend fun eval(script: String): String = suspendCancellableCoroutine { continuation ->
        mainHandler.post {
            runCatching {
                webView.evaluateJavascript(script) { result ->
                    if (continuation.isActive) continuation.resume(result ?: "null")
                }
            }.onFailure {
                if (continuation.isActive) continuation.resume("null")
            }
        }
    }

    override suspend fun settle(millis: Long) {
        kotlinx.coroutines.delay(millis)
    }

    companion object {
        private const val PAGE_LOAD_TIMEOUT = 20_000L
    }
}
