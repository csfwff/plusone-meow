package com.sszsj.plusone.ui.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * WebView 加载进度条。
 *
 * 只用 `onProgressChanged` 的百分比判断，**不要**掺 `onPageFinished`：
 * 真机日志证明不少站点在进度 10% 时就回调 `onPageFinished`（主文档先到、子资源还在拉），
 * 拿它当"加载结束"会让进度条在第一帧就消失。
 *
 * 进度 1~99 显示确定进度，0 和 100 都不显示——0 是还没开始，100 是已经结束。
 */
@Composable
fun WebLoadingBar(progress: Int, modifier: Modifier = Modifier, forceVisible: Boolean = false) {
    if (forceVisible && progress !in 1..99) {
        LinearProgressIndicator(modifier = modifier.fillMaxWidth())
        return
    }
    if (progress in 1..99) {
        LinearProgressIndicator(
            progress = { progress / 100f },
            modifier = modifier.fillMaxWidth(),
        )
    }
}
