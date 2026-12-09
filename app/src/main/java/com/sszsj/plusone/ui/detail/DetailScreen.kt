package com.sszsj.plusone.ui.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sszsj.plusone.core.TimeUtil
import com.sszsj.plusone.di.ServiceLocator
import com.sszsj.plusone.domain.ClaimStatus
import com.sszsj.plusone.domain.FreebieView
import com.sszsj.plusone.ui.components.FreeTypeBadge
import com.sszsj.plusone.ui.components.PlatformBadge
import com.sszsj.plusone.ui.components.RemoteImage
import com.sszsj.plusone.ui.components.claimStatusLabel
import com.sszsj.plusone.ui.components.confidenceLabel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailScreen(
    id: String,
    onBack: () -> Unit,
    onOpenUrl: (String) -> Unit,
    vm: com.sszsj.plusone.ui.list.FreebieListViewModel,
) {
    val item by produceState<FreebieView?>(initialValue = null, id) {
        value = ServiceLocator.repository.byId(id)
    }
    val settings by vm.settingsState.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("详情") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        },
    ) { padding ->
        val current = item ?: return@Scaffold
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(current.title, style = MaterialTheme.typography.titleLarge)

            RemoteImage(
                url = current.imageUrl,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(180.dp)
                    .clip(RoundedCornerShape(14.dp)),
            )

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PlatformBadge(current.platform)
                FreeTypeBadge(current.freeType)
            }

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    InfoRow("状态", claimStatusLabel(current.claimStatus))
                    InfoRow("证据强度", confidenceLabel(current.confidence))
                    InfoRow("领取通道", claimChannelLabel(current))
                    InfoRow("截止时间", current.endAt?.let { TimeUtil.formatFull(it) } ?: "无")
                    InfoRow("剩余", current.remainingText ?: "—")
                    InfoRow("原价", current.originalPrice ?: "—")
                    InfoRow("来源", current.source.ifBlank { "—" })
                    InfoRow("抓取于", current.fetchedAt?.let { TimeUtil.formatFull(it) } ?: "—")
                    current.appId?.let { InfoRow("App ID", it) }
                    current.subId?.let { InfoRow("Sub ID", it) }
                }
            }

            val autoClaimVisible = current.canAutoClaim && settings.riskAccepted && settings.steamAutoClaimEnabled
            if (!autoClaimVisible) {
                val reason = when {
                    !settings.riskAccepted -> "先在设置里确认风险说明，自动入库按钮才会出现。"
                    !settings.steamAutoClaimEnabled -> "Steam 自动入库默认关闭，请到设置里打开。"
                    else -> current.autoClaimBlockReason()
                }
                if (reason != null) {
                    Text(
                        text = reason,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // 只有真的能发请求时才给「自动入库」，否则只留「打开领取页」
                if (current.canAutoClaim && settings.riskAccepted && settings.steamAutoClaimEnabled) {
                    Button(onClick = { vm.autoClaim(current) }) { Text(current.autoClaimLabel) }
                }
                OutlinedButton(onClick = { onOpenUrl(current.url) }) { Text("打开领取页") }
            }

            HorizontalDivider()

            Text("本地标记（只影响本机提醒，不改变平台上的一切）", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { vm.markClaimed(current.id) }) { Text("标记已领取") }
                OutlinedButton(onClick = { vm.markIgnored(current.id) }) { Text("忽略") }
                OutlinedButton(onClick = { vm.markUnclaimed(current.id) }) { Text("重置") }
            }

            Spacer(Modifier.height(24.dp))
            Text(
                text = "说明：自动入库只在本机发起，不代管账号、不保存密码。" +
                    "成功时也只写「授权已添加」——F2P 包产生的授权不一定会出现在库列表里。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        vm.claimMessage?.let { message ->
            androidx.compose.material3.AlertDialog(
                onDismissRequest = vm::clearClaimMessage,
                title = { Text("领取结果") },
                text = { Text(message) },
                confirmButton = {
                    androidx.compose.material3.TextButton(onClick = vm::clearClaimMessage) { Text("知道了") }
                },
            )
        }
    }
}

private fun claimChannelLabel(item: FreebieView): String = when (item.claimChannel) {
    com.sszsj.plusone.domain.ClaimChannel.API -> "原生端点（采集端已给包号）"
    com.sszsj.plusone.domain.ClaimChannel.PAGE -> "页面取包号（通道二）"
    com.sszsj.plusone.domain.ClaimChannel.MANUAL -> "只能人工"
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(start = 12.dp),
        )
    }
}
