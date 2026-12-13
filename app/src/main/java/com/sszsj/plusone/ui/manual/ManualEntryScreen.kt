package com.sszsj.plusone.ui.manual

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp
import com.sszsj.plusone.automation.search.SearchOutcome
import com.sszsj.plusone.automation.search.SearchResult
import com.sszsj.plusone.di.ServiceLocator
import com.sszsj.plusone.domain.Platform
import com.sszsj.plusone.ui.components.RemoteImage
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

/**
 * 手动逃生舱（规格 §4.2）。
 *
 * 存在的意义：采集必然有盲区，用户需要一个**完全不依赖采集端**的入口。
 * 这里的结果只在内存里，不落库、不进通知（规格 D10）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ManualEntryScreen(
    onBack: () -> Unit,
    onOpenUrl: (String) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf<List<SearchResult>>(emptyList()) }
    var notes by remember { mutableStateOf<List<String>>(emptyList()) }
    var fallbackUrl by remember { mutableStateOf<String?>(null) }
    var owned by remember { mutableStateOf<Set<Long>?>(null) }
    /** null = 全部平台；选定后只搜这一个，结果直接能点开。 */
    var selectedPlatform by remember { mutableStateOf<Platform?>(null) }
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current

    LaunchedEffect(Unit) {
        owned = ServiceLocator.ownedProbe.owned()
    }

    val looksLikeUrl = query.trim().startsWith("http://") || query.trim().startsWith("https://")

    fun runSearch() {
        if (query.isBlank() || loading) return
        // 键盘会挡住结果，搜之前先收起来
        keyboard?.hide()
        loading = true
        results = emptyList()
        notes = emptyList()
        fallbackUrl = null
        val term = query.trim()

        suspend fun consume(platform: Platform, outcome: SearchOutcome) {
            when (outcome) {
                is SearchOutcome.Found ->
                    if (outcome.results.isEmpty()) {
                        notes = notes + "${platformName(platform)}：没有搜到结果"
                    } else {
                        results = results + outcome.results
                    }

                is SearchOutcome.Fallback -> {
                    fallbackUrl = outcome.url
                    notes = notes + outcome.reason
                }

                is SearchOutcome.Failed ->
                    notes = notes + "${platformName(platform)}：${outcome.message}"
            }
        }

        // GOG / itch.io 没有免登录的公开搜索接口，直接给它们自己的搜索页
        val encoded = java.net.URLEncoder.encode(term, "UTF-8")
        val chosen = selectedPlatform
        if (chosen == Platform.GOG || chosen == Platform.ITCH) {
            fallbackUrl = if (chosen == Platform.GOG) {
                "https://www.gog.com/en/games?query=$encoded"
            } else {
                "https://itch.io/search?q=$encoded"
            }
            notes = listOf("${platformName(chosen!!)} 没有公开搜索接口，已切到它的搜索页")
            loading = false
            return
        }

        scope.launch {
            // 选定了平台就只搜那一个；没选就两个并行、谁先回来谁先上屏
            val steamJob = async {
                if (chosen != null && chosen != Platform.STEAM) return@async null
                runCatching { ServiceLocator.storeSearch.searchSteam(term) }
                    .getOrElse { SearchOutcome.Failed(it.message ?: "网络异常") }
            }
            val epicJob = async {
                if (chosen != null && chosen != Platform.EPIC) return@async null
                runCatching { ServiceLocator.storeSearch.searchEpic(term) }
                    .getOrElse { SearchOutcome.Failed(it.message ?: "网络异常") }
            }

            steamJob.await()?.let { consume(Platform.STEAM, it) }
            epicJob.await()?.let { consume(Platform.EPIC, it) }
            loading = false
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("手动入口") },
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
                .padding(horizontal = 12.dp),
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                label = {
                    Text(
                        if (selectedPlatform == null) "游戏名，或直接粘贴链接"
                        else "在 ${platformName(selectedPlatform!!)} 搜索",
                    )
                },
                singleLine = true,
            )

            Spacer(Modifier.height(8.dp))

            // 选平台 → 只搜这一个，结果点开就是对应商店页
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilterChip(
                    selected = selectedPlatform == null,
                    onClick = { selectedPlatform = null },
                    label = { Text("全部") },
                )
                listOf(
                    Platform.STEAM,
                    Platform.EPIC,
                    Platform.GOG,
                    Platform.ITCH,
                ).forEach { platform ->
                    FilterChip(
                        selected = selectedPlatform == platform,
                        onClick = {
                            selectedPlatform = if (selectedPlatform == platform) null else platform
                        },
                        label = { Text(platformName(platform)) },
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (looksLikeUrl) {
                    Button(onClick = { onOpenUrl(query.trim()) }) {
                        Icon(Icons.Default.OpenInNew, contentDescription = null)
                        Spacer(Modifier.height(0.dp))
                        Text("  直接打开")
                    }
                } else {
                    Button(onClick = ::runSearch, enabled = query.isNotBlank() && !loading) {
                        Icon(Icons.Default.Search, contentDescription = null)
                        Text("  搜索")
                    }
                }
                if (loading) {
                    CircularProgressIndicator(Modifier.padding(12.dp))
                }
            }

            if (notes.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(10.dp)) {
                        notes.forEach {
                            Text(it, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }

            fallbackUrl?.let { url ->
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = { onOpenUrl(url) }) { Text("打开 Epic 商店搜索结果页") }
            }

            Spacer(Modifier.height(8.dp))

            LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(results, key = { "${it.platform.raw}-${it.url}" }) { result ->
                    val ownedBadge = result.appId?.toLongOrNull()?.let { owned?.contains(it) }
                    ListItem(
                        leadingContent = {
                            if (!result.imageUrl.isNullOrBlank()) {
                                RemoteImage(
                                    url = result.imageUrl,
                                    modifier = Modifier
                                        .size(56.dp)
                                        .clip(RoundedCornerShape(8.dp)),
                                )
                            }
                        },
                        headlineContent = { Text(result.title) },
                        supportingContent = {
                            Text(
                                buildString {
                                    append(platformName(result.platform))
                                    result.priceText?.let { append(" · ").append(it) }
                                },
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        },
                        trailingContent = {
                            if (ownedBadge == true) {
                                Icon(
                                    Icons.Default.CheckCircle,
                                    contentDescription = "已在库",
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            } else {
                                TextButton(onClick = { onOpenUrl(result.url) }) { Text("打开") }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

private fun platformName(platform: Platform): String = when (platform) {
    Platform.STEAM -> "Steam"
    Platform.EPIC -> "Epic"
    Platform.GOG -> "GOG"
    Platform.ITCH -> "itch.io"
    Platform.INDIEGALA -> "IndieGala"
    Platform.FANATICAL -> "Fanatical"
    Platform.FAB -> "Fab"
    Platform.STOVE -> "Stove"
    Platform.UNITY -> "Unity"
    Platform.UBISOFT -> "Ubisoft"
    Platform.MICROSOFT -> "Microsoft"
    Platform.OTHER -> "其他"
}
