package com.sszsj.plusone.ui.web

import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.sszsj.plusone.automation.web.WebViewSession
import com.sszsj.plusone.automation.web.unquoteJsResult
import com.sszsj.plusone.ui.components.WebLoadingBar
import kotlinx.coroutines.launch
import java.io.File

/**
 * WebView 宿主：登录、打开领取页、诊断抓取都在这里。
 *
 * 红线：页面上的登录/2FA 全由用户完成，App 只负责让 Cookie 留在本机。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WebScreen(
    url: String,
    title: String,
    allowCapture: Boolean,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val session = remember(url) { WebViewSession(containerId = "default", context = context) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var currentUrl by remember { mutableStateOf(url) }
    var progress by remember { mutableStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    BackHandler {
        val wv = webView
        if (wv != null && wv.canGoBack()) wv.goBack() else onBack()
    }

    LaunchedEffect(url) {
        webView?.loadUrl(url)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(title, style = MaterialTheme.typography.titleMedium)
                        Text(
                            currentUrl,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    IconButton(onClick = {
                        val wv = webView ?: return@IconButton
                        wv.evaluateJavascript("window.location.href") { result ->
                            currentUrl = unquoteJsResult(result ?: "")
                        }
                    }) {
                        Icon(Icons.Default.ContentCopy, contentDescription = "记录当前地址")
                    }
                    if (allowCapture) {
                        IconButton(onClick = {
                            val wv = webView ?: return@IconButton
                            capturePage(wv, context) { message ->
                                scope.launch { snackbar.showSnackbar(message) }
                            }
                        }) {
                            Icon(Icons.Default.Download, contentDescription = "抓取当前页面")
                        }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) { Snackbar(it) } },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            WebLoadingBar(progress)
            AndroidView(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                factory = { ctx ->
                    session.create(
                        onProgress = { value -> progress = value },
                        onPageFinished = { finished ->
                            currentUrl = finished
                            loading = false
                            session.flushCookies()
                        },
                    ).also { created ->
                        webView = created
                        created.loadUrl(url)
                    }
                },
                update = { view ->
                    webView = view
                },
            )
        }
    }
}

/**
 * 抓取当前页面。
 *
 * 同时存两份：
 * - `purchase_*.html`：`#game_area_purchase` 的外部 HTML（每次请求都在动的那块）；
 * - `page_*.html`：整页 HTML（当"添加到库"按钮不在购买区里、或包号藏在别处时需要它）。
 * 外加一份 `meta_*.txt` 记录 url/title/大小，方便立刻判断抓的是哪个页面、有没有登录态。
 */
private fun capturePage(webView: WebView, context: android.content.Context, onDone: (String) -> Unit) {
    val dir = com.sszsj.plusone.automation.web.CaptureStore.dir(context)
    val stamp = System.currentTimeMillis()

    val purchaseScript = """
        (function(){try{var el=document.querySelector('#game_area_purchase');return el?el.outerHTML:'';}catch(e){return '';}})()
    """.trimIndent()

    webView.evaluateJavascript(purchaseScript) { rawPurchase ->
        val purchase = unquoteJsResult(rawPurchase ?: "")
        if (purchase.isNotBlank()) {
            runCatching { File(dir, "purchase_$stamp.html").writeText(purchase) }
        }

        val pageScript = """(function(){try{return document.documentElement.outerHTML;}catch(e){return '';}})()"""
        webView.evaluateJavascript(pageScript) { rawPage ->
            val page = unquoteJsResult(rawPage ?: "")
            if (page.isNotBlank()) {
                runCatching { File(dir, "page_$stamp.html").writeText(page) }
            }
            val meta = buildString {
                appendLine("url=" + webView.url.orEmpty())
                appendLine("title=" + webView.title.orEmpty())
                appendLine("purchase_bytes=" + purchase.length)
                appendLine("page_bytes=" + page.length)
                appendLine("captured_at=$stamp")
            }
            runCatching { File(dir, "meta_$stamp.txt").writeText(meta) }
            onDone(
                "已保存：整页 ${page.length / 1024}KB + 购买区 ${purchase.length / 1024}KB\n" +
                    "路径：${dir.absolutePath}",
            )
        }
    }
}
