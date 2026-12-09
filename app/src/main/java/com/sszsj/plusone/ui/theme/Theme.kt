package com.sszsj.plusone.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * 配色：暖橙 + 米白，呼应"喜加一喵"的猫爪图标。
 * 不用动态取色——品牌色被系统壁纸改掉会让"限时/已领"的状态色失去辨识度。
 */
private val Orange = Color(0xFFF4831F)
private val OrangeDark = Color(0xFFFFB067)
private val Ink = Color(0xFF2B2B2B)
private val Cream = Color(0xFFFFFBF5)
private val CreamDim = Color(0xFF2A2622)

private val LightColors = lightColorScheme(
    primary = Orange,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFE3C8),
    onPrimaryContainer = Color(0xFF3A1D00),
    secondary = Color(0xFF6E5F52),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFF2E3D5),
    onSecondaryContainer = Color(0xFF271A10),
    background = Cream,
    onBackground = Ink,
    surface = Color.White,
    onSurface = Ink,
    surfaceVariant = Color(0xFFF4EDE4),
    onSurfaceVariant = Color(0xFF514740),
    // Card / BottomSheet / Dialog 用的是 surfaceContainer 系列，
    // 不显式给就会被 M3 的默认紫调填满（真机上第一眼就看出来了）。
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFEF8F1),
    surfaceContainer = Color(0xFFFBF2E7),
    surfaceContainerHigh = Color(0xFFF7EDE0),
    surfaceContainerHighest = Color(0xFFF3E8DA),
    surfaceDim = Color(0xFFE8DED2),
    surfaceBright = Color(0xFFFFFBF5),
    error = Color(0xFFB3261E),
    outline = Color(0xFFD8CDC1),
    outlineVariant = Color(0xFFEAE0D4),
)

private val DarkColors = darkColorScheme(
    primary = OrangeDark,
    onPrimary = Color(0xFF3A1D00),
    primaryContainer = Color(0xFF5C3200),
    onPrimaryContainer = Color(0xFFFFDCC0),
    secondary = Color(0xFFD8C7B8),
    onSecondary = Color(0xFF3B2E24),
    background = CreamDim,
    onBackground = Color(0xFFF3E9E0),
    surface = Color(0xFF35302B),
    onSurface = Color(0xFFF3E9E0),
    surfaceVariant = Color(0xFF453E37),
    onSurfaceVariant = Color(0xFFD6C8BC),
    surfaceContainerLowest = Color(0xFF1C1917),
    surfaceContainerLow = Color(0xFF262220),
    surfaceContainer = Color(0xFF2E2925),
    surfaceContainerHigh = Color(0xFF39332E),
    surfaceContainerHighest = Color(0xFF443D37),
    surfaceDim = Color(0xFF1C1917),
    surfaceBright = Color(0xFF4A423B),
    error = Color(0xFFFFB4AB),
    outline = Color(0xFF6B5F55),
    outlineVariant = Color(0xFF4E453D),
)

private val AppTypography = Typography(
    titleLarge = TextStyle(fontSize = 21.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontSize = 13.5.sp, lineHeight = 20.sp),
    labelSmall = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium),
)

@Composable
fun PlusOneTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = AppTypography,
        content = content,
    )
}
