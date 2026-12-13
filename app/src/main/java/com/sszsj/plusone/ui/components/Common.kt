package com.sszsj.plusone.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sszsj.plusone.core.TimeUtil
import com.sszsj.plusone.domain.ClaimStatus
import com.sszsj.plusone.domain.Confidence
import com.sszsj.plusone.domain.FreeType
import com.sszsj.plusone.domain.FreebieView
import com.sszsj.plusone.domain.Platform

@Composable
fun Pill(
    text: String,
    background: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .background(background, RoundedCornerShape(6.dp))
            .padding(horizontal = 7.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.Center,
    ) {
        Text(
            text = text,
            color = contentColor,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
fun PlatformBadge(platform: Platform) {
    // 饱和度拉满 + 白字：五个平台一眼能分开，不靠细看文字
    val bg = when (platform) {
        Platform.STEAM -> Color(0xFF1B6E9E)     // 蓝
        Platform.EPIC -> Color(0xFF3C3C46)      // 石墨
        Platform.GOG -> Color(0xFF8B2FC9)       // 紫
        Platform.ITCH -> Color(0xFFE5484D)      // 红
        Platform.INDIEGALA -> Color(0xFF1F8A4C) // 绿
        Platform.FANATICAL -> Color(0xFFE0482B) // 橘红
        Platform.FAB -> Color(0xFF5B5BD6)       // 靛蓝
        Platform.STOVE -> Color(0xFF3A6FD8)     // 蓝
        Platform.UNITY -> Color(0xFF0E7C86)     // 青
        Platform.UBISOFT -> Color(0xFF0070FF)   // 亮蓝
        Platform.MICROSOFT -> Color(0xFF107C10) // Xbox 绿
        Platform.OTHER -> Color(0xFF6E6E78)     // 灰
    }
    Pill(platformLabel(platform), bg, Color.White)
}

fun platformLabel(platform: Platform): String = when (platform) {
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

fun freeTypeLabel(type: FreeType): String = when (type) {
    FreeType.KEEP -> "永久保留"
    FreeType.LIMITED -> "限时试玩"
    FreeType.KEY -> "领 Key"
    FreeType.DLC -> "DLC/OST"
    FreeType.UNKNOWN -> "未识别"
}

fun confidenceLabel(confidence: Confidence): String = when (confidence) {
    Confidence.HIGH -> "高可信"
    Confidence.MEDIUM -> "中等"
    Confidence.LOW -> "仅线索"
}

fun claimStatusLabel(status: ClaimStatus): String = when (status) {
    ClaimStatus.UNCLAIMED -> "未领取"
    ClaimStatus.CLAIMED -> "已领取"
    ClaimStatus.IGNORED -> "已忽略"
}

@Composable
fun FreeTypeBadge(type: FreeType) {
    val (bg, fg) = when (type) {
        FreeType.KEEP -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        FreeType.LIMITED -> Color(0xFFE8F0FE) to Color(0xFF1A3A6B)
        FreeType.KEY -> Color(0xFFE9F5E4) to Color(0xFF27501F)
        FreeType.DLC -> MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
        FreeType.UNKNOWN -> MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
    }
    Pill(freeTypeLabel(type), bg, fg)
}

/** 顶部状态：数据更新于 X 分钟前 / 离线 / 样例数据。 */
@Composable
fun SyncLine(
    updatedAt: Long?,
    endpoint: String?,
    usingSeedData: Boolean,
    hasError: Boolean,
    inProgress: Boolean = false,
    placeholder: Boolean = false,
) {
    val now = System.currentTimeMillis()
    val minutes = TimeUtil.minutesSince(updatedAt, now)
    val text = when {
        placeholder -> "未配置数据源 · 显示内置样例"
        inProgress -> "同步中…"
        usingSeedData && updatedAt == null -> "显示内置样例数据（还没连上数据源）"
        minutes == null -> "尚未同步"
        minutes < 1 -> "刚刚更新"
        minutes < 60 -> "$minutes 分钟前更新"
        else -> "${minutes / 60} 小时前更新"
    }
    val suffix = when {
        placeholder -> ""
        hasError -> " · 同步失败，沿用本地缓存"
        endpoint != null -> " · $endpoint"
        else -> ""
    }
    Text(
        text = text + suffix,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
fun FreebieMetaLine(item: FreebieView) {
    val remaining = item.remainingText
    val text = when {
        item.isExpired -> "已结束"
        remaining != null -> "剩 $remaining"
        else -> "无截止时间"
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = if (item.isExpired) MaterialTheme.colorScheme.onSurfaceVariant
            else MaterialTheme.colorScheme.primary,
        )
        item.originalPrice?.let { price ->
            Text(
                text = "原价 $price",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
