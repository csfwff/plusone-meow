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
    var pageFinished by remember { mutableStateOf(false) }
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
            com.sszsj.plusone.ui.components.WebLoadingHint(visible = !pageFinished)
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

