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
    fun create(
        onPageFinished: (String) -> Unit = {},
        onProgress: (Int) -> Unit = {},
        desktopMode: Boolean = false,
    ): WebView {
        val webView = WebView(context)
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            userAgentString = when {
                // Epic 领取流程用桌面 UA（EpicFree 实测路线）：桌面版商店页 DOM 稳定，
                // 且 hCaptcha 对桌面页几乎只出「我是人类」复选框；手机 UA 会领到
                // 图片挑战，而图片挑战在 WebView 里渲染不出来（TRY AGAIN，真机踩过）。
                desktopMode -> UserAgents.DESKTOP_CHROME
                else -> UserAgents.realUa(context)
            }
            // 关键：不要强制宽视口。
            // useWideViewPort 会把没有 / 忽略 meta viewport 的站点按 ~980px 排版再缩放，
            // 于是 GOG 那种"居中一张登录卡"的页面在手机上就变成屏幕中间一个小框。
            useWideViewPort = false
            loadWithOverviewMode = false
            textZoom = 100
            builtInZoomControls = true
            displayZoomControls = false
            mediaPlaybackRequiresUserGesture = true
            // 关掉多窗口：Epic 点「获取」后是用 window.open 打开结算浮层/结算页的。
            // 我们之前开了多窗口却没实现 onCreateWindow，于是弹层只剩半透明遮罩、内容被丢弃
            // —— 表现就是"点了获取，出来一个半透明弹层，点不动"（真机实测 2026-12-10）。
            // 关掉之后 window.open 会在当前 WebView 里打开，浮层能渲染出来。
            setSupportMultipleWindows(false)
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
                val target = url ?: return
                // 新建 WebView 会先加载 about:blank 并触发一次 onPageFinished。
                // 不过滤掉的话，"加载中"状态一上来就被关掉，进度条永远不显示（真机踩过）。
                if (target.startsWith("about:", ignoreCase = true) || target.isBlank()) return
                android.util.Log.d("PlusOneWeb", "finished: $target")
                onPageFinished(target)
            }
        }
        // 进度条：WebView 自身不暴露加载百分比，只能靠 onProgressChanged 上报
        webView.webChromeClient = object : android.webkit.WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                super.onProgressChanged(view, newProgress)
                android.util.Log.d("PlusOneWeb", "progress: $newProgress")
                onProgress(newProgress)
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

    override suspend fun currentUrl(): String {
        val latch = kotlinx.coroutines.CompletableDeferred<String>()
        mainHandler.post {
            latch.complete(webView.url ?: "")
        }
        return kotlinx.coroutines.withTimeoutOrNull(2000) { latch.await() } ?: ""
    }

    override suspend fun eval(script: String): String =
        kotlinx.coroutines.withTimeoutOrNull(EVAL_TIMEOUT) {
            suspendCancellableCoroutine { continuation ->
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
        } ?: "null"

    override suspend fun settle(millis: Long) {
        kotlinx.coroutines.delay(millis)
    }

    companion object {
        private const val PAGE_LOAD_TIMEOUT = 20_000L
        /**
         * evaluateJavascript 在页面跳转途中可能再也不回调（真机踩过：点了「No thanks」后流程卡死）。
         * 必须有超时，让轮询继续到下一页，而不是无限挂起。
         */
        private const val EVAL_TIMEOUT = 4_000L
    }
}
