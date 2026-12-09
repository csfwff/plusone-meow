package com.sszsj.plusone.ui.manual

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp
import com.sszsj.plusone.automation.search.SearchOutcome
import com.sszsj.plusone.automation.search.SearchResult
import com.sszsj.plusone.di.ServiceLocator
import com.sszsj.plusone.domain.Platform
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

        scope.launch {
            // 两个平台并行，谁先回来谁先上屏：
            // Steam 通常 1 秒内就有结果，不能因为 Epic 的 GraphQL 慢而一起等。
            val steamJob = async {
                runCatching { ServiceLocator.storeSearch.searchSteam(term) }
                    .getOrElse { SearchOutcome.Failed(it.message ?: "网络异常") }
            }
            val epicJob = async {
                runCatching { ServiceLocator.storeSearch.searchEpic(term) }
                    .getOrElse { SearchOutcome.Failed(it.message ?: "网络异常") }
            }

            consume(Platform.STEAM, steamJob.await())
            consume(Platform.EPIC, epicJob.await())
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
                label = { Text("游戏名，或直接粘贴链接") },
                singleLine = true,
            )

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
    Platform.OTHER -> "其他"
}
