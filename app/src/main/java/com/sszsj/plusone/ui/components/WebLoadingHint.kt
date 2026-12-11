package com.sszsj.plusone.ui.components

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * 页面加载中的一行提示。
 *
 * 之前试过全屏加载层：Compose 画不到 native WebView 之上，只能把 WebView 先设成
 * INVISIBLE——结果页面一旦迟迟不完成（itch/IndieGala 常见），用户就一直看转圈、什么也干不了。
 *
 * 现在改成**不遮挡页面**：加载期间在页面**上方**多显示一行"正在加载…"，
 * 页面本身照常渲染，用户随时能自己操作。
 */
@Composable
fun WebLoadingHint(visible: Boolean, modifier: Modifier = Modifier) {
    if (!visible) return
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
        Spacer(Modifier.width(8.dp))
        Text(
            text = "正在加载页面…",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
