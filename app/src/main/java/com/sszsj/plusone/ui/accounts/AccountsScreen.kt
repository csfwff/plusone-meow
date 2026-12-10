package com.sszsj.plusone.ui.accounts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Login
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sszsj.plusone.automation.web.AccountAccuracy
import com.sszsj.plusone.automation.web.AccountInfo
import com.sszsj.plusone.automation.web.AccountState
import com.sszsj.plusone.automation.web.Accounts
import com.sszsj.plusone.di.ServiceLocator
import com.sszsj.plusone.domain.Platform
import com.sszsj.plusone.ui.web.WebViewSessionCleaner

/**
 * 统一的「账号与登录」页。
 *
 * 一个地方看五个平台的登录态、在这里登录、在这里清掉。
 * 判定精度不一样就直说：Steam 精确，其余启发式，判不出来写"未知"。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountsScreen(
    onBack: () -> Unit,
    onOpenLogin: (url: String, title: String) -> Unit,
) {
    var infos by remember { mutableStateOf<List<AccountInfo>>(emptyList()) }

    fun refresh() {
        infos = Accounts.inspectAll()
    }

    // 从登录页返回时会重建本页，于是自动重新检测
    LaunchedEffect(Unit) { refresh() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("账号与登录") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    TextButton(onClick = { refresh() }) { Text("刷新") }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Text(
                    "登录态只保存在本机，不读取也不上传任何凭证。Steam 为精确判定，其余平台按 Cookie 启发式判断。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            }

            items(infos, key = { it.id }) { info ->
                AccountCard(
                    info = info,
                    onLogin = { onOpenLogin(info.loginUrl, "${info.label} 登录") },
                    onOpenHome = { onOpenLogin(info.homeUrl, info.label) },
                    onClear = {
                        WebViewSessionCleaner.clear(platformOf(info.id))
                        ServiceLocator.ownedProbe.invalidate()
                        refresh()
                    },
                )
            }

            item {
                Spacer(Modifier.padding(bottom = 24.dp))
            }
        }
    }
}

@Composable
private fun AccountCard(
    info: AccountInfo,
    onLogin: () -> Unit,
    onOpenHome: () -> Unit,
    onClear: () -> Unit,
) {
    val (stateText, stateColor) = when (info.state) {
        AccountState.LOGGED_IN -> "已登录" to MaterialTheme.colorScheme.primary
        AccountState.LOGGED_OUT -> "未登录" to MaterialTheme.colorScheme.error
        AccountState.UNKNOWN -> "未知" to MaterialTheme.colorScheme.onSurfaceVariant
    }

    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors()) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(info.label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Text(stateText, style = MaterialTheme.typography.labelSmall, color = stateColor)
            }

            Spacer(Modifier.padding(top = 4.dp))

            Text(
                info.evidence,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (info.accuracy == AccountAccuracy.HEURISTIC) {
                Text(
                    "启发式判断，可能不准",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            // 判不出时把实际的 Cookie 名列出来，方便校准探测规则（只有名字，没有值）
            if (info.state == AccountState.UNKNOWN && info.cookieNames.isNotEmpty()) {
                Text(
                    "已发现 Cookie：" + info.cookieNames.joinToString(", "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Spacer(Modifier.padding(top = 4.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onLogin) {
                    Icon(Icons.Default.Login, contentDescription = null, modifier = Modifier.padding(end = 4.dp))
                    Text(if (info.state == AccountState.LOGGED_IN) "重新登录" else "登录")
                }
                TextButton(onClick = onOpenHome) { Text("打开首页") }
                TextButton(onClick = onClear) {
                    Icon(Icons.Default.DeleteOutline, contentDescription = null, modifier = Modifier.padding(end = 4.dp))
                    Text("清除")
                }
            }
        }
    }
}

private fun platformOf(id: String): Platform = when (id) {
    "steam" -> Platform.STEAM
    "epic" -> Platform.EPIC
    "gog" -> Platform.GOG
    "itch" -> Platform.ITCH
    "indiegala" -> Platform.INDIEGALA
    else -> Platform.OTHER
}
