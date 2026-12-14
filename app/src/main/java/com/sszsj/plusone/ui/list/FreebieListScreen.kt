package com.sszsj.plusone.ui.list

import androidx.compose.foundation.background
import androidx.compose.ui.draw.rotate
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material3.Checkbox
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sszsj.plusone.domain.ClaimStatus
import com.sszsj.plusone.domain.FreebieFiltering
import com.sszsj.plusone.domain.FreebieView
import com.sszsj.plusone.domain.Platform
import com.sszsj.plusone.ui.components.FreeTypeBadge
import com.sszsj.plusone.ui.components.FreebieMetaLine
import com.sszsj.plusone.ui.components.PlatformBadge
import com.sszsj.plusone.ui.components.RemoteImage
import com.sszsj.plusone.ui.components.SyncLine
import com.sszsj.plusone.ui.components.claimStatusLabel
import com.sszsj.plusone.ui.components.platformLabel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FreebieListScreen(
    vm: FreebieListViewModel,
    onOpenDetail: (String) -> Unit,
    onOpenManual: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenUrl: (String, Platform) -> Unit,
    onOpenLogin: (String) -> Unit,
) {
    val items by vm.items.collectAsStateWithLifecycle()
    val sync by vm.sync.collectAsStateWithLifecycle()
    val settings by vm.settingsState.collectAsStateWithLifecycle()

    val filtered = remember(items, vm.filter) { FreebieFiltering.apply(items, vm.filter) }
    val expiring = remember(items) {
        FreebieFiltering.expiringSoon(items, settings.expiryBannerHours)
    }
    // 只有真的能发请求时才给批量入口：自动化没开、或没确认风险时显示这个按钮只会骗人点一下
    val batchEnabled = settings.riskAccepted && settings.steamAutoClaimEnabled
    val autoClaimable = remember(items, batchEnabled) {
        if (batchEnabled) items.filter { it.canAutoClaim } else emptyList()
    }

    var showSort by remember { mutableStateOf(false) }
    var showPlatforms by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("喜加一喵", fontWeight = FontWeight.SemiBold)
                        SyncLine(
                            updatedAt = sync.updatedAt,
                            endpoint = sync.endpoint,
                            usingSeedData = sync.usingSeedData,
                            hasError = sync.error.isNotEmpty(),
                            inProgress = sync.inProgress,
                            placeholder = sync.placeholder,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { vm.refresh(force = true) }) {
                        if (sync.inProgress) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                            )
                        } else {
                            Icon(Icons.Default.Refresh, contentDescription = "刷新")
                        }
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Default.Settings, contentDescription = "设置")
                    }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onOpenManual,
                icon = { Icon(Icons.Default.Search, contentDescription = null) },
                text = { Text("手动入口") },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 12.dp),
        ) {
            OutlinedTextField(
                value = vm.filter.query,
                onValueChange = vm::setQuery,
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("搜游戏名") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
            )

            Spacer(Modifier.height(8.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // 平台筛选：一个入口 + 多选面板。
                // 原来是平铺 chip，只放了 5 个平台；现在有 8 个，平铺会挤成一行滚不完。
                AssistChip(
                    onClick = { showPlatforms = true },
                    label = { Text(platformSummary(vm.filter.platforms)) },
                    leadingIcon = {
                        if (vm.filter.platforms.isNotEmpty()) {
                            Icon(
                                Icons.Default.FilterList,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    },
                )
                FilterChip(
                    selected = vm.filter.showExpired,
                    onClick = { vm.setShowExpired(!vm.filter.showExpired) },
                    label = { Text("已结束") },
                )
                AssistChip(
                    onClick = { showSort = true },
                    label = {
                        Text(
                            when (vm.filter.sort) {
                                com.sszsj.plusone.domain.SortMode.ENDING_SOON -> "按截止"
                                com.sszsj.plusone.domain.SortMode.NEWEST -> "按最新"
                                com.sszsj.plusone.domain.SortMode.TITLE -> "按名称"
                            },
                        )
                    },
                )
                if (autoClaimable.isNotEmpty()) {
                    AssistChip(
                        onClick = { vm.autoClaimAll(autoClaimable) },
                        label = { Text("一键领取 ${autoClaimable.size}") },
                        leadingIcon = {
                            Icon(Icons.Default.SmartToy, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                    )
                }
            }

            if (expiring.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                ExpiryBanner(expiring)
            }

            if (sync.error.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(10.dp)) {
                        Text(
                            "同步失败，正在用本地缓存",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                        sync.error.take(3).forEach {
                            Text(
                                text = "· $it",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            // 下拉刷新：和右上角刷新按钮共用同一个 refreshing 状态
            androidx.compose.material3.pulltorefresh.PullToRefreshBox(
                isRefreshing = vm.refreshing,
                onRefresh = { vm.refresh(force = true) },
                modifier = Modifier.fillMaxWidth(),
            ) {
            if (filtered.isEmpty()) {
                EmptyState(hasAny = items.isNotEmpty())
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 96.dp),
                ) {
                    items(filtered, key = { it.id }) { item ->
                        FreebieCard(
                            item = item,
                            claiming = vm.claimingId == item.id,
                            autoClaimUnlocked = batchEnabled,
                            owned = vm.isOwned(item),
                            onClick = { onOpenDetail(item.id) },
                            onAutoClaim = { vm.autoClaim(item) },
                            onOpenUrl = {
                                if (item.platform == Platform.STEAM && !settings.steamAutoClaimEnabled) {
                                    onOpenLogin(item.url)
                                } else {
                                    onOpenUrl(item.url, item.platform)
                                }
                            },
                        )
                    }
                }
            }
            }
        }
    }

    if (showSort) {
        AlertDialog(
            onDismissRequest = { showSort = false },
            title = { Text("排序方式") },
            text = {
                Column {
                    listOf(
                        com.sszsj.plusone.domain.SortMode.ENDING_SOON to "按截止时间（最快结束在前）",
                        com.sszsj.plusone.domain.SortMode.NEWEST to "按抓取时间（最新在前）",
                        com.sszsj.plusone.domain.SortMode.TITLE to "按名称",
                    ).forEach { (mode, label) ->
                        Text(
                            text = label,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    vm.setSort(mode)
                                    showSort = false
                                }
                                .padding(vertical = 12.dp),
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSort = false }) { Text("关闭") }
            },
        )
    }

    if (showPlatforms) {
        // 多选平台：一次看全所有平台，还能组合筛选
        AlertDialog(
            onDismissRequest = { showPlatforms = false },
            title = { Text("筛选平台") },
            text = {
                // 平台多了以后会超出对话框高度，必须能滚，否则最后几项被「完成」压住
                Column(
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .heightIn(max = 420.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        TextButton(onClick = {
                            vm.setPlatforms(Platform.entries.toSet())
                        }) { Text("全选") }
                        TextButton(onClick = { vm.setPlatforms(emptySet()) }) { Text("清空") }
                    }
                    Platform.entries.forEach { platform ->
                        val checked = platform in vm.filter.platforms
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { vm.togglePlatform(platform) }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = checked, onCheckedChange = { vm.togglePlatform(platform) })
                            Text(platformLabel(platform))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showPlatforms = false }) { Text("完成") }
            },
        )
    }
    vm.claimMessage?.let { message ->
        AlertDialog(
            onDismissRequest = vm::clearClaimMessage,
            title = { Text("领取结果") },
            text = { Text(message) },
            confirmButton = {
                TextButton(onClick = vm::clearClaimMessage) { Text("知道了") }
            },
        )
    }
}

@Composable
private fun ExpiryBanner(expiring: List<FreebieView>) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(10.dp)) {
            Text(
                text = "${expiring.size} 个条目即将结束",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            expiring.take(2).forEach { item ->
                Text(
                    text = "· ${item.title}（${item.remainingText ?: "未知"}）",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun EmptyState(hasAny: Boolean) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = if (hasAny) "没有符合条件的条目" else "还没有数据",
                style = MaterialTheme.typography.titleMedium,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = if (hasAny) "放宽筛选条件试试" else "下拉刷新，或到设置里填数据仓库地址",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun FreebieCard(
    item: FreebieView,
    claiming: Boolean,
    autoClaimUnlocked: Boolean,
    /** 来自本地落盘缓存：Steam 库里已有 */
    owned: Boolean = false,
    onClick: () -> Unit,
    onAutoClaim: () -> Unit,
    onOpenUrl: () -> Unit,
) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            // 没有图就不占位：一排灰方块比没有更难看
            if (!item.imageUrl.isNullOrBlank()) {
                RemoteImage(
                    url = item.imageUrl,
                    modifier = Modifier
                        .size(96.dp)
                        .clip(RoundedCornerShape(12.dp)),
                )
                Spacer(Modifier.width(12.dp))
            }

            Column(Modifier.weight(1f)) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )

                Spacer(Modifier.height(6.dp))

                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PlatformBadge(item.platform)
                    FreeTypeBadge(item.freeType)
                    if (item.isF2pConversion) {
                        // 短标签：写全「F2P 转付费」会把这一行挤到换行
                        Pill2("F2P")
                    }
                    if (item.isMobile) {
                        Pill2("手游")
                    }
                }

                Spacer(Modifier.height(6.dp))
                FreebieMetaLine(item)
            }

            // 卡片右侧：已标记 → 盖个章；未标记 → 领取按钮（不压封面图）
            if (item.claimStatus != ClaimStatus.UNCLAIMED) {
                Spacer(Modifier.width(10.dp))
                ClaimStamp(claimStatusLabel(item.claimStatus), item.claimStatus)
            } else if (item.isWorthClaiming || item.canAutoClaim) {
                Spacer(Modifier.width(8.dp))
                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    // 没确认风险 / 没打开开关时不出现自动按钮：点一下再被拒是坏体验
                    if (item.canAutoClaim && autoClaimUnlocked) {
                        Button(
                            onClick = onAutoClaim,
                            enabled = !claiming,
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                                horizontal = 10.dp,
                                vertical = 4.dp,
                            ),
                        ) {
                            if (claiming) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(13.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                )
                            } else {
                                Icon(
                                    Icons.Default.SmartToy,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                            Spacer(Modifier.width(4.dp))
                            Text("入库", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    OutlinedButton(
                        onClick = onOpenUrl,
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(
                            horizontal = 10.dp,
                            vertical = 4.dp,
                        ),
                    ) {
                        Icon(
                            Icons.Default.OpenInNew,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("领取", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}


/**
 * 本地标记的"盖章"样式：倾斜描边 + 半透明，放在卡片右侧原来按钮的位置。
 * 不压封面图（用户要求），像盖在卡片上的橡皮章。
 */
@Composable
private fun ClaimStamp(text: String, status: ClaimStatus) {
    val color = if (status == ClaimStatus.CLAIMED) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.outline
    }
    androidx.compose.foundation.layout.Box(
        modifier = Modifier
            .rotate(-12f)
            .border(2.dp, color.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
            .padding(horizontal = 9.dp, vertical = 4.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = color.copy(alpha = 0.85f),
        )
    }
}

/** 筛选入口上显示的摘要：没选=全部平台；选 1 个=名字；多个=N 个。 */
private fun platformSummary(selected: Set<Platform>): String = when (selected.size) {
    0 -> "全部平台"
    1 -> platformLabel(selected.first())
    else -> "${platformLabel(selected.first())} 等 ${selected.size} 个"
}

@Composable
private fun Pill2(text: String) {
    androidx.compose.foundation.layout.Box(
        modifier = Modifier
            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(6.dp))
            .padding(horizontal = 7.dp, vertical = 2.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
