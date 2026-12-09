package com.sszsj.plusone.ui.diagnostics

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sszsj.plusone.automation.steam.PageShape
import com.sszsj.plusone.automation.steam.PurchasePageShape
import com.sszsj.plusone.automation.steam.describe
import com.sszsj.plusone.di.ServiceLocator
import kotlinx.coroutines.launch
import java.io.File

/**
 * 诊断页。
 *
 * 这条链路存在的唯一理由：Steam 的「添加到库」包号、以及 -100% 页面的真实 DOM，
 * 无法离线确证。让用户在真机上登录一次、抓一次页面，比在代码里猜十次都强。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiagnosticsScreen(
    initialAppId: String = "",
    onBack: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onOpenCapture: (String) -> Unit,
) {
    var appId by rememberSaveable { mutableStateOf(initialAppId.filter { it.isDigit() }) }
    var claiming by remember { mutableStateOf(false) }
    var showClaimConfirm by remember { mutableStateOf(false) }
    var claimMessage by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    var shape by remember { mutableStateOf<PurchasePageShape?>(null) }
    var htmlSize by remember { mutableStateOf(0) }
    var message by remember { mutableStateOf<String?>(null) }
    var loggedIn by remember { mutableStateOf(false) }
    var quotaText by remember { mutableStateOf("") }
    var captures by remember { mutableStateOf<List<File>>(emptyList()) }
    val scope = rememberCoroutineScope()
    val context = ServiceLocator.context()

    fun reloadCaptures() {
        captures = com.sszsj.plusone.automation.web.CaptureStore.list(context)
    }

    fun runParse(id: String) {
        loading = true
        message = null
        shape = null
        scope.launch {
            val result = ServiceLocator.steamEngine.inspectPage(id)
            if (result == null) {
                message = "拉不到商店页（未登录 / 网络失败 / 区域不可见）"
            } else {
                shape = result.first
                htmlSize = result.second.length
                loggedIn = ServiceLocator.steamEndpoint.isLoggedIn()
            }
            loading = false
        }
    }

    LaunchedEffect(Unit) {
        loggedIn = ServiceLocator.steamEndpoint.isLoggedIn()
        val quota = ServiceLocator.steamEngine.quotaSnapshot()
        quotaText = "已用 ${quota.used}/${quota.limit}，${if (quota.allowed) "可继续" else quota.reason}"
        reloadCaptures()
        // 从深链进来（带 app id）时直接开始解析，省一次点击
        if (appId.isNotBlank()) runParse(appId)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("诊断") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("环境", style = MaterialTheme.typography.titleMedium)
                    Text("Steam 登录态：${if (loggedIn) "已登录（检测到 steamLoginSecure）" else "未登录"}")
                    Text("配额：$quotaText")
                    Text("抓取目录：${com.sszsj.plusone.automation.web.CaptureStore.dir(context).absolutePath}")
                }
            }

            HorizontalDivider()

            Text("购买区形态探测", style = MaterialTheme.typography.titleMedium)
            Text(
                "输入 app id（例如 570 / 730 / 4790710），App 会带登录态拉一次商店页并解析购买区。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = appId,
                onValueChange = { appId = it.filter { ch -> ch.isDigit() } },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("app id") },
                singleLine = true,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    enabled = appId.isNotBlank() && !loading,
                    onClick = { runParse(appId) },
                ) { Text(if (loading) "解析中…" else "解析") }
                OutlinedButton(onClick = { onOpenUrl("https://store.steampowered.com/app/$appId/") }) {
                    Text("打开商店页")
                }
            }

            message?.let {
                Text(it, color = MaterialTheme.colorScheme.error)
            }

            shape?.let { s ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("页面形态：${shapeLabel(s.shape)}", style = MaterialTheme.typography.titleMedium)
                        Text("HTML 长度：$htmlSize")
                        DiagnosticLine("加购 section id", s.addToCartSectionIds)
                        DiagnosticLine("form name 里的包号", s.formSubIds)
                        DiagnosticLine("form 内 input[subid]", s.formInputSubIds)
                        DiagnosticLine("AddFreeLicense() 参数", s.addFreeLicenseArgs)
                        DiagnosticLine("data-packageid", s.dataPackageIds)
                        DiagnosticLine("免费区 app id", s.freeSectionAppIds)
                        DiagnosticLine("steam://run 的 app id", s.freeRunAppIds)
                        Text(
                            "候选包号（按可信度）：${s.candidateSubIds.joinToString().ifBlank { "无" }}",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Text(
                            "通道二可用包号：${s.channelTwoSubIds.joinToString().ifBlank { "无" }}",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        val wouldSend = s.addFreeLicenseArgs.firstOrNull()
                            ?: s.dataPackageIds.firstOrNull()
                            ?: s.formInputSubIds.firstOrNull()
                        Text(
                            text = if (wouldSend != null) {
                                "若开启自动入库，将发送：\nPOST https://store.steampowered.com/freelicense/addfreelicense/$wouldSend"
                            } else {
                                "没有可用包号，不会发送任何请求（只能手动领取）"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        if (wouldSend != null) {
                            Spacer(Modifier.height(8.dp))
                            Button(
                                enabled = !claiming,
                                onClick = { showClaimConfirm = true },
                            ) {
                                Text(if (claiming) "执行中…" else "执行一次入库（真的会发请求）")
                            }
                        }
                    }
                }
            }

            HorizontalDivider()

            Text("登录态抓取", style = MaterialTheme.typography.titleMedium)
            Text(
                "这条链路才是决定「通道二」成不成立的关键：用登录态打开下面任意一个 F2P 页面，" +
                    "点右上角下载图标，App 会把整页 + 购买区一起存下来，我用 adb pull 出来看真实 DOM。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    "570" to "Dota 2",
                    "730" to "CS2",
                    "4790710" to "山海幻境",
                ).forEach { (id, name) ->
                    OutlinedButton(onClick = { onOpenCapture("https://store.steampowered.com/app/$id/") }) {
                        Text("抓 $id")
                    }
                }
            }
            if (appId.isNotBlank()) {
                Button(onClick = { onOpenCapture("https://store.steampowered.com/app/$appId/") }) {
                    Text("用登录态打开 app $appId 并抓取")
                }
            }

            HorizontalDivider()

            Text("抓取记录", style = MaterialTheme.typography.titleMedium)
            if (captures.isEmpty()) {
                Text(
                    "还没有抓取记录。在 WebView 页面里点右上角的下载图标即可保存购买区 HTML。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                captures.take(10).forEach { file ->
                    Text(
                        "${file.name} · ${file.length() / 1024} KB",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                OutlinedButton(onClick = { reloadCaptures() }) { Text("刷新列表") }
            }
        }
    }

    if (showClaimConfirm) {
        AlertDialog(
            onDismissRequest = { showClaimConfirm = false },
            title = { Text("真的执行一次入库？") },
            text = {
                Text(
                    "App 会带你的登录态发送一次真实请求：\n" +
                        "POST /freelicense/addfreelicense/$appId 对应的包号\n\n" +
                        "会消耗 1 次配额（0/25），失败或已拥有都可能返回；成功后授权会加到你的账号。\n" +
                        "需要先在设置里确认风险并打开「Steam 自动入库」和「通道二」。",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showClaimConfirm = false
                    claiming = true
                    scope.launch {
                        val outcome = ServiceLocator.steamEngine.claimApp(appId)
                        claimMessage = outcome.describe()
                        claiming = false
                        val quota = ServiceLocator.steamEngine.quotaSnapshot()
                        quotaText = "已用 ${quota.used}/${quota.limit}，${if (quota.allowed) "可继续" else quota.reason}"
                    }
                }) { Text("确认执行") }
            },
            dismissButton = {
                TextButton(onClick = { showClaimConfirm = false }) { Text("取消") }
            },
        )
    }

    claimMessage?.let { message ->
        AlertDialog(
            onDismissRequest = { claimMessage = null },
            title = { Text("入库结果") },
            text = { Text(message) },
            confirmButton = {
                TextButton(onClick = { claimMessage = null }) { Text("知道了") }
            },
        )
    }
}

@Composable
private fun DiagnosticLine(label: String, values: List<String>) {
    Text(
        "$label：${values.joinToString().ifBlank { "无" }}",
        style = MaterialTheme.typography.bodyMedium,
    )
}

private fun shapeLabel(shape: PageShape): String = when (shape) {
    PageShape.ADD_TO_CART_FORM -> "有加购表单（可能是限免，也可能是付费包，需外部校验）"
    PageShape.FREE_SECTION_ONLY -> "只有免费卡（常驻 F2P）"
    PageShape.UNKNOWN -> "无法识别"
}
