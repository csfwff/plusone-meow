package com.sszsj.plusone.ui.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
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
    onOpenUrl: (String, com.sszsj.plusone.domain.Platform) -> Unit,
    vm: com.sszsj.plusone.ui.list.FreebieListViewModel,
) {
    // 直接订阅列表状态：本地标记一改动，这一页立刻跟着变（不用手动刷新）
    val items by vm.items.collectAsStateWithLifecycle()
    val current = items.firstOrNull { it.id == id }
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
        val data = current ?: return@Scaffold
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(data.title, style = MaterialTheme.typography.titleLarge)

            RemoteImage(
                url = data.imageUrl,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(220.dp)
                    .clip(RoundedCornerShape(14.dp)),
            )

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PlatformBadge(data.platform)
                FreeTypeBadge(data.freeType)
            }

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    InfoRow("状态", claimStatusLabel(data.claimStatus))
                    InfoRow("证据强度", confidenceLabel(data.confidence))
                    InfoRow("领取通道", claimChannelLabel(data))
                    InfoRow("截止时间", data.endAt?.let { TimeUtil.formatFull(it) } ?: "无")
                    InfoRow("剩余", data.remainingText ?: "—")
                    InfoRow("原价", data.originalPrice ?: "—")
                    // Unity 那类要输优惠码才 0 元：直接把码摆在详情页，别让人去页面上找
                    data.coupon?.let { InfoRow("优惠码", it) }
                    InfoRow("来源", data.source.ifBlank { "—" })
                    InfoRow("抓取于", data.fetchedAt?.let { TimeUtil.formatFull(it) } ?: "—")
                    data.appId?.let { InfoRow("App ID", it) }
                    data.subId?.let { InfoRow("Sub ID", it) }
                }
            }

            val autoClaimVisible = data.canAutoClaim && settings.riskAccepted && settings.steamAutoClaimEnabled
            if (!autoClaimVisible) {
                val reason = when {
                    !settings.riskAccepted -> "先在设置里确认风险说明，自动入库按钮才会出现。"
                    !settings.steamAutoClaimEnabled -> "Steam 自动入库默认关闭，请到设置里打开。"
                    else -> data.autoClaimBlockReason()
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
                if (data.canAutoClaim && settings.riskAccepted && settings.steamAutoClaimEnabled) {
                    Button(onClick = { vm.autoClaim(data) }) { Text(data.autoClaimLabel) }
                }
                OutlinedButton(onClick = { onOpenUrl(data.url, data.platform) }) { Text("打开领取页") }
            }

            HorizontalDivider()

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("本地标记", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.width(8.dp))
                // 状态用**常驻标签**表示，不弹 toast：下次进来一眼就知道标过什么
                com.sszsj.plusone.ui.components.Pill(
                    text = claimStatusLabel(data.claimStatus),
                    background = when (data.claimStatus) {
                        ClaimStatus.CLAIMED -> MaterialTheme.colorScheme.primary
                        ClaimStatus.IGNORED -> MaterialTheme.colorScheme.surfaceVariant
                        ClaimStatus.UNCLAIMED -> MaterialTheme.colorScheme.surfaceVariant
                    },
                    contentColor = when (data.claimStatus) {
                        ClaimStatus.CLAIMED -> MaterialTheme.colorScheme.onPrimary
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
            Text(
                "只影响本机提醒，不会改变平台上的状态。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // 当前状态对应的按钮置灰，避免重复点同一件事
                OutlinedButton(
                    onClick = { vm.markClaimed(data.id) },
                    enabled = data.claimStatus != ClaimStatus.CLAIMED,
                ) { Text("标记已领取") }
                OutlinedButton(
                    onClick = { vm.markIgnored(data.id) },
                    enabled = data.claimStatus != ClaimStatus.IGNORED,
                ) { Text("忽略") }
                OutlinedButton(
                    onClick = { vm.markUnclaimed(data.id) },
                    enabled = data.claimStatus != ClaimStatus.UNCLAIMED,
                ) { Text("重置") }
            }

            Spacer(Modifier.height(24.dp))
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
    com.sszsj.plusone.domain.ClaimChannel.API -> "原生接口"
    com.sszsj.plusone.domain.ClaimChannel.PAGE -> "页面取包号"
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
