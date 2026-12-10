package com.sszsj.plusone.ui.web

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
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
import com.sszsj.plusone.automation.steam.describe
import com.sszsj.plusone.automation.web.ClaimProfile
import com.sszsj.plusone.automation.web.ClaimProfiles
import com.sszsj.plusone.automation.web.WebClaimFlow
import com.sszsj.plusone.automation.web.WebViewPageDriver
import com.sszsj.plusone.automation.web.WebViewSession
import com.sszsj.plusone.di.ServiceLocator
import kotlinx.coroutines.launch

/**
 * 通用领取页：GOG / IndieGala / itch.io 共用。
 *
 * 只做两件事：把页面打开、按配置档里的文案点一次并观察。
 * 认不出就停，把页面留给你手动点。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GenericClaimScreen(
    profileId: String,
    url: String,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val profile: ClaimProfile? = remember(profileId) { ClaimProfiles.find(context, profileId) }
    val session = remember(url) { WebViewSession(containerId = "default", context = context) }
    var webView by remember { mutableStateOf<android.webkit.WebView?>(null) }
    var stepText by remember { mutableStateOf<String?>(null) }
    var resultText by remember { mutableStateOf<String?>(null) }
    var running by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(0) }
    var pageFinished by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    val settings by ServiceLocator.settings.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    fun start() {
        val wv = webView ?: return
        val current = profile ?: return

        // 防手滑：同一入口 10 分钟内不重复；上次需人工则 24 小时静默
        val limiter = com.sszsj.plusone.di.ServiceLocator.attemptLimiter
        val verdict = limiter.check("web-${current.id}-$url", current.id)
        if (!verdict.allowed) {
            com.sszsj.plusone.di.ServiceLocator.runLog.line("限制", verdict.reason)
            resultText = verdict.reason
            return
        }

        running = true
        resultText = null
        scope.launch {
            val flow = WebClaimFlow(
                driver = WebViewPageDriver(wv),
                profile = current,
            )
            val outcome = flow.claim(
                // GOG 这类"横幅在首页"的平台，入口页由配置档指定
                url = current.entryUrl ?: url,
                autoEnabled = settings.webAutoClaimEnabled,
            ) { step ->
                stepText = step
                com.sszsj.plusone.di.ServiceLocator.runLog.line("步骤", step)
            }
            val ok = outcome is com.sszsj.plusone.automation.steam.ClaimOutcome.Claimed ||
                outcome is com.sszsj.plusone.automation.steam.ClaimOutcome.AlreadyOwned
            limiter.record("web-${current.id}-$url", current.id, needsManual = !ok)
            com.sszsj.plusone.di.ServiceLocator.runLog.line("${current.label} 结果", outcome.describe())

            stepText = null
            resultText = outcome.describe()
            running = false
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("${profile?.label ?: profileId} 领取") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    IconButton(onClick = { start() }, enabled = !running && profile != null) {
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
                        Button(onClick = { start() }, enabled = !running && profile != null) {
                            Text(if (running) "执行中…" else "开始领取")
                        }
                    }
                    if (running) LinearProgressIndicator(Modifier.fillMaxWidth())
                    stepText?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                    resultText?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                    if (!settings.webAutoClaimEnabled) {
                        Text(
                            "自动领取未开启：现在只会检查页面并提示你手动点。",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            com.sszsj.plusone.ui.components.WebLoadingBar(progress, forceVisible = running)

            androidx.compose.foundation.layout.Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
            AndroidView(
                // 用 weight 占满剩余空间：fillMaxSize 会把上面的说明卡片挤到可视区外
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    session.create(onProgress = { value -> progress = value }, onPageFinished = { loading = false }).also { created ->
                        webView = created
                        created.loadUrl(profile?.entryUrl ?: url)
                    }
                },
                update = { webView = it },
            )
            com.sszsj.plusone.ui.components.WebLoadingOverlay(visible = !pageFinished)
            }
        }
    }
}
