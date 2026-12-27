package com.sszsj.plusone.ui.epic

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sszsj.plusone.automation.epic.EpicClaimFlow
import com.sszsj.plusone.automation.steam.describe
import com.sszsj.plusone.automation.web.WebViewPageDriver
import com.sszsj.plusone.automation.web.WebViewSession
import com.sszsj.plusone.di.ServiceLocator
import kotlinx.coroutines.launch

/**
 * Epic 领取页：WebView + 可选的自动流程。
 *
 * 自动流程默认关闭；即使打开，也只自动到"点一次并观察"，跨域结算一律交还用户。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EpicClaimScreen(
    slug: String,
    url: String,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val session = remember(url) { WebViewSession(containerId = "default", context = context) }
    var webView by remember { mutableStateOf<android.webkit.WebView?>(null) }
    var stepText by remember { mutableStateOf<String?>(null) }
    var resultText by remember { mutableStateOf<String?>(null) }
    var running by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(0) }
    var pageFinished by remember { mutableStateOf(false) }
    var needBrowser by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    val settings by ServiceLocator.settings.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    fun startFlow() {
        val wv = webView ?: return

        // 防手滑：同一款 10 分钟内不重复自动尝试；上次需人工则 24 小时静默
        val limiter = com.sszsj.plusone.di.ServiceLocator.attemptLimiter
        val verdict = limiter.check("epic-$slug", "epic")
        if (!verdict.allowed) {
            com.sszsj.plusone.di.ServiceLocator.runLog.line("限制", verdict.reason)
            resultText = verdict.reason
            return
        }

        running = true
        resultText = null
        scope.launch {
            val flow = EpicClaimFlow(
                driver = WebViewPageDriver(wv),
                config = ServiceLocator.epicConfig(),
            )
            val outcome = flow.claim(
                productSlug = slug,
                autoEnabled = settings.epicAutoClaimEnabled,
            ) { step ->
                stepText = step.message
                com.sszsj.plusone.di.ServiceLocator.runLog.line("Epic", step.message)
            }
            val ok = outcome is com.sszsj.plusone.automation.steam.ClaimOutcome.Claimed ||
                outcome is com.sszsj.plusone.automation.steam.ClaimOutcome.AlreadyOwned
            limiter.record("epic-$slug", "epic", needsManual = !ok)
            com.sszsj.plusone.di.ServiceLocator.runLog.line("Epic 结果", outcome.describe())

            stepText = null
            resultText = outcome.describe()
            running = false
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Epic 领取") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    IconButton(onClick = {
                        val wv = webView ?: return@IconButton
                        com.sszsj.plusone.ui.web.capturePage(wv, context) { msg ->
                            stepText = msg
                        }
                    }) {
                        Icon(Icons.Default.Download, contentDescription = "抓取当前页面")
                    }
                    IconButton(onClick = { startFlow() }, enabled = !running) {
                        Icon(Icons.Default.SmartToy, contentDescription = "自动领取")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { startFlow() }, enabled = !running) {
                            Text(if (running) "执行中…" else "开始自动领取")
                        }
                    }
                    if (running) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    stepText?.let {
                        Text(it, style = MaterialTheme.typography.bodyMedium)
                    }
                    resultText?.let {
                        Text(it, style = MaterialTheme.typography.bodyMedium)
                    }
                    if (!settings.epicAutoClaimEnabled) {
                        Text(
                            "自动流程未开启：只检查页面状态，不点击。",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            com.sszsj.plusone.ui.components.WebLoadingBar(progress, forceVisible = running)
            com.sszsj.plusone.ui.components.WebLoadingHint(visible = !pageFinished)

            AndroidView(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                factory = { ctx ->
                    // desktopMode：Epic 领取走桌面版页面（EpicFree 实测路线），
                    // DOM 稳定且验证码多为复选框；图片挑战仍停手交给人
                    session.create(
                        onProgress = { value -> progress = value },
                        onPageFinished = { loading = false },
                        desktopMode = true,
                    ).also { created ->
                        webView = created
                        created.loadUrl(url)
                    }
                },
                update = { webView = it },
            )
        }
    }
}
