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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sszsj.plusone.data.remote.RepoSpec
import com.sszsj.plusone.di.ServiceLocator
import com.sszsj.plusone.domain.Platform
import com.sszsj.plusone.ui.web.WebViewSessionCleaner
import kotlinx.coroutines.launch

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
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {

            SectionTitle("数据源")
            OutlinedTextField(
                value = repoText,
                onValueChange = { repoText = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("owner/repo") },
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

            HorizontalDivider()

            SectionTitle("自动化")
            if (!settings.riskAccepted) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Text("自动化尚未启用", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(6.dp))
                        Button(onClick = { showRiskDialog = true }) { Text("阅读并确认风险") }
                    }
                }
            }

            ToggleRow(
                title = "Steam 自动入库",
                subtitle = "仅 keep + 高可信 + 当前确实 -100%",
                checked = settings.steamAutoClaimEnabled,
                enabled = settings.riskAccepted,
                onChange = { ServiceLocator.settings.setSteamAutoClaim(it) },
            )
            ToggleRow(
                title = "Steam 通道二",
                subtitle = "登录后页面出现「添加到库」才生效",
                checked = settings.steamChannelTwoEnabled,
                enabled = settings.riskAccepted,
                onChange = { ServiceLocator.settings.setSteamChannelTwo(it) },
            )
            ToggleRow(
                title = "Epic 自动领取",
                subtitle = "点一次并观察，跨域结算交还给你",
                checked = settings.epicAutoClaimEnabled,
                enabled = settings.riskAccepted,
                onChange = { ServiceLocator.settings.setEpicAutoClaim(it) },
            )
            ToggleRow(
                title = "GOG / IndieGala / itch.io",
                subtitle = "按按钮文案匹配，认不出就交还给你",
                checked = settings.webAutoClaimEnabled,
                enabled = settings.riskAccepted,
                onChange = { ServiceLocator.settings.setWebAutoClaim(it) },
            )
            ToggleRow(
                title = "诊断模式",
                subtitle = "允许在 WebView 里抓取页面",
                checked = settings.debugDiagnostics,
                enabled = true,
                onChange = { ServiceLocator.settings.setDebugDiagnostics(it) },
            )

            HorizontalDivider()

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    if (quota.allowed) "配额 ${quota.used}/25 · 90 分钟" else quota.reason,
                    style = MaterialTheme.typography.bodyMedium,
                )
                OutlinedButton(onClick = {
                    ServiceLocator.quotaStore.clear()
                    showDialog = "配额与冷却已重置"
                }) { Text("重置") }
            }

            HorizontalDivider()

            SectionTitle("登录状态")
            var steamLoggedIn by remember { mutableStateOf<Boolean?>(null) }
            var probing by remember { mutableStateOf(false) }
            val probeScope = rememberCoroutineScope()

            fun probeSteam() {
                if (probing) return
                probing = true
                probeScope.launch {
                    // 读 Cookie 判断，秒级完成；顺便拉一次 userdata 让服务端有机会续期
                    steamLoggedIn = runCatching {
                        ServiceLocator.steamEndpoint.isLoggedIn().also { logged ->
                            if (logged) ServiceLocator.ownedProbe.owned()
                        }
                    }.getOrDefault(false)
                    probing = false
                }
            }

            androidx.compose.runtime.LaunchedEffect(Unit) { probeSteam() }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    when (steamLoggedIn) {
                        null -> "Steam：检测中…"
                        true -> "Steam：已登录"
                        false -> "Steam：未登录（去领取时会打开登录页）"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
                OutlinedButton(onClick = { probeSteam() }, enabled = !probing) { Text("刷新") }
            }
            Text(
                "Epic / GOG / itch.io / IndieGala：打开领取页时自动判断",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            HorizontalDivider()

            SectionTitle("登录数据")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    WebViewSessionCleaner.clear(Platform.STEAM)
                    ServiceLocator.ownedProbe.invalidate()
                    showDialog = "已清除 Steam 登录数据"
                }) { Text("清除 Steam") }
                OutlinedButton(onClick = {
                    WebViewSessionCleaner.clear(Platform.EPIC)
                    showDialog = "已清除 Epic 登录数据"
                }) { Text("清除 Epic") }
            }

            HorizontalDivider()

            OutlinedButton(onClick = onOpenDiagnostics) { Text("打开诊断页") }

            Text(
                "喜加一喵 0.6.0 · 自用版\n数据来自公开仓库，不代管账号、不上传 Cookie。",
                style = MaterialTheme.typography.labelSmall,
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
                    "自动领取可能违反平台用户协议，最坏结果是账号受限，风险自负。\n" +
                        "所有请求只在本机发起，不读取也不上传密码、Cookie、2FA；" +
                        "验证码一律由你手动完成；任何无法判定的情况都会交还给你。",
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
