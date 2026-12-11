package com.astrlocal.ai.ui.theme

import android.app.Activity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.astrlocal.ai.core.ThemeState

/**
 * 调色板。
 *
 * 全部成员都是 `get()` 属性，颜色随 [ThemeState] 变化 —— 切换主题色或明暗之后，
 * 已经画过的界面会自己重组换色，不需要重启。
 */
object Palette {
    private val dark get() = ThemeState.dark

    /** 给需要按明暗微调透明度的地方用。 */
    val isDark get() = ThemeState.dark

    // 背景层次
    val Bg get() = if (dark) Color(0xFF06080E) else Color(0xFFF1F4FA)
    val BgElevated get() = if (dark) Color(0xFF0B101B) else Color(0xFFFFFFFF)
    val Surface get() = if (dark) Color(0xFF111726) else Color(0xFFFFFFFF)
    val SurfaceHigh get() = if (dark) Color(0xFF161E30) else Color(0xFFF6F8FD)
    val Stroke get() = if (dark) Color(0xFF25304A) else Color(0xFFDCE3F0)

    // 卡片渐变两端
    val CardTop get() = if (dark) Color(0xFF141C2D) else Color(0xFFFFFFFF)
    val CardBottom get() = if (dark) Color(0xFF0D1320) else Color(0xFFF3F6FC)

    // 细线与玻璃填充
    val Hairline get() = if (dark) Color(0x12FFFFFF) else Color(0x0F0B1220)
    val GlassFill get() = if (dark) Color(0x0DFFFFFF) else Color(0x0A2B3A55)

    // 强调色（随预设变化）
    val Violet get() = ThemeState.accent
    val VioletSoft get() = ThemeState.accentSoft
    val Teal get() = ThemeState.secondary

    // 语义色
    val Amber get() = if (dark) Color(0xFFFFB86B) else Color(0xFFD98A2B)
    val Rose get() = if (dark) Color(0xFFFF6B8A) else Color(0xFFE0455F)
    val Green get() = if (dark) Color(0xFF4ADE80) else Color(0xFF16A34A)

    // 文字
    val Text get() = if (dark) Color(0xFFE9EEF9) else Color(0xFF121826)
    val TextDim get() = if (dark) Color(0xFF9AA6BF) else Color(0xFF5A6478)
    val TextFaint get() = if (dark) Color(0xFF63708C) else Color(0xFF8C96A8)
}

val AccentGradient: Brush
    get() = Brush.linearGradient(listOf(Palette.Violet, Palette.Teal))

val AccentGradientSoft: Brush
    get() = Brush.linearGradient(
        listOf(Palette.Violet.copy(alpha = 0.22f), Palette.Teal.copy(alpha = 0.12f))
    )

val CardGradient: Brush
    get() = Brush.linearGradient(listOf(Palette.CardTop, Palette.CardBottom))

/** 强调色的柔光，用来做按钮外发光、标题下的短横线 */
val AccentGlow: Brush
    get() = Brush.verticalGradient(
        listOf(Palette.Violet.copy(alpha = 0.35f), Color.Transparent)
    )

private val AstrTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 30.sp,
        lineHeight = 38.sp,
        letterSpacing = (-0.6).sp
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 23.sp,
        lineHeight = 30.sp,
        letterSpacing = (-0.3).sp
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 17.sp,
        lineHeight = 23.sp,
        letterSpacing = 0.1.sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 15.sp,
        lineHeight = 21.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 15.sp,
        lineHeight = 23.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 13.5.sp,
        lineHeight = 20.sp
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        letterSpacing = 0.2.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 11.5.sp,
        letterSpacing = 0.3.sp
    )
)

@Composable
private fun colorsFor(dark: Boolean) = if (dark) {
    darkColorScheme(
        primary = Palette.Violet,
        onPrimary = Color.White,
        primaryContainer = Palette.Violet.copy(alpha = 0.18f),
        onPrimaryContainer = Palette.VioletSoft,
        secondary = Palette.Teal,
        onSecondary = Color(0xFF04221F),
        secondaryContainer = Palette.Teal.copy(alpha = 0.14f),
        onSecondaryContainer = Palette.Teal,
        tertiary = Palette.Amber,
        background = Palette.Bg,
        onBackground = Palette.Text,
        surface = Palette.Surface,
        onSurface = Palette.Text,
        surfaceVariant = Palette.SurfaceHigh,
        onSurfaceVariant = Palette.TextDim,
        outline = Palette.Stroke,
        outlineVariant = Palette.Stroke.copy(alpha = 0.6f),
        error = Palette.Rose,
        onError = Color.White
    )
} else {
    lightColorScheme(
        primary = Palette.Violet,
        onPrimary = Color.White,
        primaryContainer = Palette.Violet.copy(alpha = 0.12f),
        onPrimaryContainer = Palette.Violet,
        secondary = Palette.Teal,
        onSecondary = Color.White,
        secondaryContainer = Palette.Teal.copy(alpha = 0.12f),
        onSecondaryContainer = Palette.Teal,
        tertiary = Palette.Amber,
        background = Palette.Bg,
        onBackground = Palette.Text,
        surface = Palette.Surface,
        onSurface = Palette.Text,
        surfaceVariant = Palette.SurfaceHigh,
        onSurfaceVariant = Palette.TextDim,
        outline = Palette.Stroke,
        outlineVariant = Palette.Stroke.copy(alpha = 0.7f),
        error = Palette.Rose,
        onError = Color.White
    )
}

@Composable
fun AstrTheme(content: @Composable () -> Unit) {
    val view = LocalView.current
    val dark = ThemeState.dark
    if (!view.isInEditMode) {
        SideEffect {
            val activity = view.context as? Activity
            val window = activity?.window
            if (window != null) {
                WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
        }
    }
    MaterialTheme(
        colorScheme = colorsFor(dark),
        typography = AstrTypography,
        content = content
    )
}
