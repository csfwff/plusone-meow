package com.sszsj.plusone.ui.settings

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
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sszsj.plusone.data.remote.RepoSpec
import com.sszsj.plusone.di.ServiceLocator
import com.sszsj.plusone.domain.Platform
import com.sszsj.plusone.ui.web.WebViewSessionCleaner

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    vm: com.sszsj.plusone.ui.list.FreebieListViewModel,
) {
    val settings by vm.settingsState.collectAsStateWithLifecycle()
    var repoText by remember(settings.repoInput) { mutableStateOf(settings.repoInput) }
    var showRiskDialog by remember { mutableStateOf(false) }
    var showDialog by remember { mutableStateOf<String?>(null) }

    val quota = remember { ServiceLocator.steamEngine.quotaSnapshot() }
    val endpoints = remember(settings.repoInput) { RepoSpec.parse(settings.repoInput).endpoints() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("设置") },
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
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {

            SectionTitle("数据源")
            OutlinedTextField(
                value = repoText,
                onValueChange = { repoText = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("仓库坐标 owner/repo 或完整 base URL") },
                singleLine = true,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    ServiceLocator.settings.setRepoInput(repoText)
                    ServiceLocator.settings.resetSyncMetadata()
                    vm.refresh(force = true)
                }) { Text("保存并同步") }
                OutlinedButton(onClick = { repoText = RepoSpec.DEFAULT }) { Text("恢复默认") }
            }
            endpoints.forEach { ep ->
                Text(
                    "· ${ep.name}：${ep.baseUrl}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                "降级顺序固定为 raw → Pages → jsDelivr。jsDelivr 缓存最久，只能做第三降级。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            HorizontalDivider()

            SectionTitle("自动化（默认关闭）")

            if (!settings.riskAccepted) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Text("自动化尚未启用", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "自动领取与平台的用户协议可能冲突；所有请求只在本机发起；" +
                                "App 不代管账号、不保存密码、不绕过验证码。风险自负。",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Spacer(Modifier.height(8.dp))
                        Button(onClick = { showRiskDialog = true }) { Text("阅读并确认风险") }
                    }
                }
            }

            ToggleRow(
                title = "Steam 自动入库",
                subtitle = "只对 keep + 高可信 + 当前确实 -100% 的条目生效；请求前会再校验一次价格",
                checked = settings.steamAutoClaimEnabled,
                enabled = settings.riskAccepted,
                onChange = { ServiceLocator.settings.setSteamAutoClaim(it) },
            )
            ToggleRow(
                title = "Steam 通道二（页面取包号）",
                subtitle = "已实测：登录后常驻免费页面会渲染「添加到库」，包号内联在 AddFreeLicense(n) 里" +
                    "（app 2073620 → 1268275）。只对页面确实渲染出该按钮的条目生效。",
                checked = settings.steamChannelTwoEnabled,
                enabled = settings.riskAccepted,
                onChange = { ServiceLocator.settings.setSteamChannelTwo(it) },
            )
            ToggleRow(
                title = "Epic 自动流程",
                subtitle = "四步状态机 + 外置选择器；跨域结算一律交还给你。默认关闭。",
                checked = settings.epicAutoClaimEnabled,
                enabled = settings.riskAccepted,
                onChange = { ServiceLocator.settings.setEpicAutoClaim(it) },
            )
            ToggleRow(
                title = "诊断模式",
                subtitle = "保留 WebView 抓取入口，用于验证页面结构",
                checked = settings.debugDiagnostics,
                enabled = true,
                onChange = { ServiceLocator.settings.setDebugDiagnostics(it) },
            )

            HorizontalDivider()

            SectionTitle("配额")
            Text(
                text = if (quota.allowed) {
                    "正常：${quota.used}/${ServiceLocator.quotaPolicy.config().maxPerWindow} 次 / " +
                        "${ServiceLocator.quotaPolicy.config().windowMinutes} 分钟"
                } else {
                    "受限：${quota.reason}"
                },
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                "硬限来自社区实测：Steam 30 包 / 90 分钟，本 App 保守取 25，包间 5 秒 ±1 秒。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(onClick = {
                ServiceLocator.quotaStore.clear()
                showDialog = "配额与冷却已重置"
            }) { Text("重置配额") }

            HorizontalDivider()

            SectionTitle("登录数据（只在本机）")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    WebViewSessionCleaner.clear(Platform.STEAM)
                    ServiceLocator.ownedProbe.invalidate()
                    showDialog = "已清除 Steam 的 Cookie 与 WebStorage"
                }) { Text("清除 Steam") }
                OutlinedButton(onClick = {
                    WebViewSessionCleaner.clear(Platform.EPIC)
                    showDialog = "已清除 Epic 的 Cookie 与 WebStorage"
                }) { Text("清除 Epic") }
            }

            HorizontalDivider()

            SectionTitle("诊断")
            OutlinedButton(onClick = onOpenDiagnostics) { Text("打开诊断页") }

            HorizontalDivider()

            SectionTitle("关于")
            Text(
                "喜加一喵 0.6.0 · 自用版\n" +
                    "数据来自公开仓库，采集端只跑在 GitHub Actions；App 不会上传任何 Cookie、sessionid 或密码。\n" +
                    "成功文案一律写「授权已添加」：F2P 包产生的授权可能不出现在库列表里，也不承诺永久保留。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    if (showRiskDialog) {
        AlertDialog(
            onDismissRequest = { showRiskDialog = false },
            title = { Text("风险说明") },
            text = {
                Text(
                    "1. 自动领取可能违反 Steam/Epic 的用户协议，最坏结果是账号受限，风险由你承担。\n" +
                        "2. 所有请求只在本机发起，不存在服务器代登录/代领取。\n" +
                        "3. App 不读取、不上传密码、Cookie、2FA；验证码一律由你手动完成。\n" +
                        "4. 任何无法判定的情况都会交还给你，不会盲点。\n" +
                        "5. 自动化随时可以关掉。",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    ServiceLocator.settings.setRiskAccepted(true)
                    showRiskDialog = false
                }) { Text("我已了解，启用") }
            },
            dismissButton = {
                TextButton(onClick = { showRiskDialog = false }) { Text("取消") }
            },
        )
    }

    showDialog?.let { message ->
        AlertDialog(
            onDismissRequest = { showDialog = null },
            title = { Text("提示") },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = { showDialog = null }) { Text("好") } },
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium)
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}
