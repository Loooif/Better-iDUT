package com.dlut.idut.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Material Design 3 主题（Google 官方规范）
 *
 * 色板按 M3 的语义角色定义：
 *   primary / onPrimary / primaryContainer / onPrimaryContainer
 *   surface / surfaceVariant / onSurface / onSurfaceVariant
 *   outline / error ...
 *
 * 蓝白配色的 M3 主题，品牌色 #1B4C8F。
 * 所有组件（Card / Button / NavigationBar）都会自动使用这些令牌。
 */
val IdutLightColors = lightColorScheme(
    // 强调色：iOS systemBlue
    primary = IOSDesign.Blue,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCEBFF),
    onPrimaryContainer = Color(0xFF003A75),

    secondary = IOSDesign.Gray,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE9E9EE),
    onSecondaryContainer = Color(0xFF1C1C1E),

    tertiary = IOSDesign.Indigo,
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFE5E4F7),
    onTertiaryContainer = Color(0xFF1B1A3D),

    error = IOSDesign.Red,
    onError = Color.White,
    errorContainer = Color(0xFFFFE5E3),
    onErrorContainer = Color(0xFF5C0000),

    // iOS 分组背景 + 白色卡片
    background = IOSDesign.Light.Background,
    onBackground = IOSDesign.Light.Label,
    surface = IOSDesign.Light.Card,
    onSurface = IOSDesign.Light.Label,

    surfaceVariant = Color(0xFFEDEDF2),
    onSurfaceVariant = IOSDesign.Light.SecondaryLabel,

    outline = IOSDesign.Light.TertiaryLabel,
    outlineVariant = IOSDesign.Light.Separator.copy(alpha = 0.4f),

    inverseSurface = Color(0xFF1C1C1E),
    inverseOnSurface = Color.White,
    inversePrimary = Color(0xFF6FB3FF),

    surfaceTint = IOSDesign.Blue,
    scrim = Color.Black
)

val IdutDarkColors = darkColorScheme(
    primary = Color(0xFF0A84FF),
    onPrimary = Color.White,
    primaryContainer = Color(0xFF003A75),
    onPrimaryContainer = Color(0xFFDCEBFF),

    secondary = IOSDesign.Gray,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFF2C2C2E),
    onSecondaryContainer = Color(0xFFEBEBF5),

    tertiary = Color(0xFF7D7AFF),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFF2A2A55),
    onTertiaryContainer = Color(0xFFE5E4F7),

    error = Color(0xFFFF453A),
    onError = Color.White,
    errorContainer = Color(0xFF5C0000),
    onErrorContainer = Color(0xFFFFE5E3),

    // iOS 纯黑背景 + 1C1C1E 卡片
    background = IOSDesign.Dark.Background,
    onBackground = IOSDesign.Dark.Label,
    surface = IOSDesign.Dark.Card,
    onSurface = IOSDesign.Dark.Label,

    surfaceVariant = Color(0xFF2C2C2E),
    onSurfaceVariant = IOSDesign.Dark.SecondaryLabel,

    outline = IOSDesign.Dark.TertiaryLabel,
    outlineVariant = IOSDesign.Dark.Separator.copy(alpha = 0.5f),

    inverseSurface = Color(0xFFEBEBF5),
    inverseOnSurface = Color(0xFF1C1C1E),
    inversePrimary = IOSDesign.Blue,

    surfaceTint = Color(0xFF0A84FF),
    scrim = Color.Black
)

/**
 * App 主题入口
 *
 * 自动跟随系统深色模式。所有页面必须包在这里面，
 * 否则会拿不到正确的 colorScheme。
 */
@Composable
fun IdutTheme(
    darkTheme: Boolean = androidx.compose.foundation.isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) IdutDarkColors else IdutLightColors,
        typography = IdutTypography,
        content = content
    )
}

/**
 * 字体：映射到 iOS Dynamic Type 层级
 *
 * 大字号用负字距（如 Title2 -0.26、Headline -0.41），
 * 这是 iOS 排版的标志性细节——大标题紧凑有力，不松垮。
 */
val IdutTypography = Typography(
    displayLarge = IOSDesign.LargeTitle,
    displayMedium = IOSDesign.Title1,
    displaySmall = IOSDesign.Title1,

    headlineLarge = IOSDesign.Title1,
    headlineMedium = IOSDesign.Title2,
    headlineSmall = IOSDesign.Title3,

    titleLarge = IOSDesign.Title2,
    titleMedium = IOSDesign.Headline,
    titleSmall = IOSDesign.Subhead,

    bodyLarge = IOSDesign.Body,
    bodyMedium = IOSDesign.Callout,
    bodySmall = IOSDesign.Footnote,

    labelLarge = IOSDesign.Headline,
    labelMedium = IOSDesign.Footnote,
    labelSmall = IOSDesign.Caption2
)
