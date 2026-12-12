package com.dlut.idut.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * iOS 26 设计令牌
 *
 * ─────────── 设计依据 ───────────
 * Apple 在 iOS 26 引入 Liquid Glass，核心约束是：
 *   「玻璃只用于控件层，不要用在内容层」
 *   （Liquid Glass forms a functional layer for controls and navigation
 *     that floats above the content layer. Don't use Liquid Glass in
 *     the content layer.）
 *
 * 所以这里的层级是：
 *   ① 背景层  groupedBackground —— 系统分组灰
 *   ② 内容层  cardSurface —— 不透明卡片，靠圆角与留白分组
 *   ③ 控件层  glass —— 半透明 + 高光描边，浮在内容之上
 *
 * ─────────── 与 Material 的差异 ───────────
 *   · 圆角更大更连续（卡片 26dp 起）
 *   · 字距收紧（大字号负字距是 iOS 的显著特征）
 *   · 分区靠「卡片 + 留白」，不靠分割线
 *   · 动效统一用弹簧，不用线性缓动
 */
object IOSDesign {

    // ───────────────────────── 色彩 ─────────────────────────

    /** 系统强调色（iOS systemBlue） */
    val Blue = Color(0xFF007AFF)
    val Green = Color(0xFF34C759)
    val Red = Color(0xFFFF3B30)
    val Orange = Color(0xFFFF9500)
    val Yellow = Color(0xFFFFCC00)
    val Purple = Color(0xFFAF52DE)
    val Teal = Color(0xFF30B0C7)
    val Pink = Color(0xFFFF2D55)
    val Indigo = Color(0xFF5856D6)
    val Mint = Color(0xFF00C7BE)
    val Gray = Color(0xFF8E8E93)

    /** 浅色模式 */
    object Light {
        /** 页面背景（iOS groupedBackground） */
        val Background = Color(0xFFF2F2F7)
        /** 卡片表面（iOS secondaryGroupedBackground） */
        val Card = Color(0xFFFFFFFF)
        /** 次级卡片 / 输入框底色 */
        val CardElevated = Color(0xFFFFFFFF)
        /** 分组内嵌底色（如列表行分组） */
        val Inset = Color(0xFFF2F2F7)

        val Label = Color(0xFF000000)
        val SecondaryLabel = Color(0x993C3C43)   // 60% 黑
        val TertiaryLabel = Color(0x4D3C3C43)    // 30% 黑
        val QuaternaryLabel = Color(0x2E3C3C43)  // 18% 黑

        /** 分隔线（iOS separator） */
        val Separator = Color(0x4A3C3C43)

        /** 玻璃层填充 */
        val GlassFill = Color(0xB3FFFFFF)        // 70% 白
        val GlassFillStrong = Color(0xE6FFFFFF)  // 90% 白
        /** 玻璃高光描边（上亮下暗，模拟折射） */
        val GlassStrokeTop = Color(0xE6FFFFFF)
        val GlassStrokeBottom = Color(0x33FFFFFF)

        /** 浮起阴影 */
        val Shadow = Color(0x1A000000)
    }

    /** 深色模式 */
    object Dark {
        val Background = Color(0xFF000000)
        val Card = Color(0xFF1C1C1E)
        val CardElevated = Color(0xFF2C2C2E)
        val Inset = Color(0xFF1C1C1E)

        val Label = Color(0xFFFFFFFF)
        val SecondaryLabel = Color(0x99EBEBF5)
        val TertiaryLabel = Color(0x4DEBEBF5)
        val QuaternaryLabel = Color(0x2EEBEBF5)

        val Separator = Color(0x5A545458)

        val GlassFill = Color(0x991C1C1E)
        val GlassFillStrong = Color(0xD91C1C1E)
        val GlassStrokeTop = Color(0x2EFFFFFF)
        val GlassStrokeBottom = Color(0x0DFFFFFF)

        val Shadow = Color(0x40000000)
    }

    // ───────────────────────── 圆角 ─────────────────────────

    /**
     * iOS 的圆角偏大，且卡片/控件分层明确。
     * 26dp 用于内容卡片，13dp 用于控件，胶囊用于按钮与标签。
     */
    val RadiusCard = 26.dp
    val RadiusCardSmall = 20.dp
    val RadiusControl = 13.dp
    val RadiusChip = 18.dp
    val RadiusIcon = 13.dp

    // ───────────────────────── 间距 ─────────────────────────

    val Spacing2 = 2.dp
    val Spacing4 = 4.dp
    val Spacing6 = 6.dp
    val Spacing8 = 8.dp
    val Spacing12 = 12.dp
    val Spacing16 = 16.dp
    val Spacing20 = 20.dp
    val Spacing24 = 24.dp
    val Spacing32 = 32.dp

    /** 页面左右边距（iOS 常用 16~20） */
    val PagePadding = 16.dp
    /** 卡片内边距 */
    val CardPadding = 16.dp

    // ───────────────────────── 字号 ─────────────────────────

    /**
     * 对应 iOS 的 Dynamic Type 层级。
     * 注意大字号用负字距 —— 这是 iOS 排版的标志性细节，
     * 大标题会显得紧凑、有力，而不是松垮。
     */
    /**
     * 页面大标题
     *
     * iOS 原生 Large Title 是 34pt Bold，但直接照搬到 Android 上会显得"傻大"：
     *   · Android 的字体（思源黑体）比 SF Pro 更粗、字面更大
     *   · 同样 34sp 在 DPR 更高的屏上占的视觉重量更足
     * 所以降到 30sp + SemiBold，并把字距收到 -0.5，
     * 保留大标题的气势，但不压场。
     */
    val LargeTitle = TextStyle(
        fontSize = 30.sp, lineHeight = 36.sp,
        letterSpacing = (-0.5).sp, fontWeight = FontWeight.SemiBold
    )
    val Title1 = TextStyle(
        fontSize = 28.sp, lineHeight = 34.sp,
        letterSpacing = 0.36.sp, fontWeight = FontWeight.Bold
    )
    val Title2 = TextStyle(
        fontSize = 22.sp, lineHeight = 28.sp,
        letterSpacing = (-0.26).sp, fontWeight = FontWeight.SemiBold
    )
    val Title3 = TextStyle(
        fontSize = 20.sp, lineHeight = 25.sp,
        letterSpacing = (-0.45).sp, fontWeight = FontWeight.SemiBold
    )
    val Headline = TextStyle(
        fontSize = 17.sp, lineHeight = 22.sp,
        letterSpacing = (-0.41).sp, fontWeight = FontWeight.SemiBold
    )
    val Body = TextStyle(
        fontSize = 17.sp, lineHeight = 22.sp,
        letterSpacing = (-0.41).sp, fontWeight = FontWeight.Normal
    )
    val Callout = TextStyle(
        fontSize = 16.sp, lineHeight = 21.sp,
        letterSpacing = (-0.32).sp, fontWeight = FontWeight.Normal
    )
    val Subhead = TextStyle(
        fontSize = 15.sp, lineHeight = 20.sp,
        letterSpacing = (-0.24).sp, fontWeight = FontWeight.Normal
    )
    val Footnote = TextStyle(
        fontSize = 13.sp, lineHeight = 18.sp,
        letterSpacing = (-0.08).sp, fontWeight = FontWeight.Normal
    )
    val Caption1 = TextStyle(
        fontSize = 12.sp, lineHeight = 16.sp,
        letterSpacing = 0.sp, fontWeight = FontWeight.Normal
    )
    val Caption2 = TextStyle(
        fontSize = 11.sp, lineHeight = 13.sp,
        letterSpacing = 0.07.sp, fontWeight = FontWeight.Normal
    )

    // ───────────────────────── 尺寸 ─────────────────────────

    /** 首页服务图标底座 */
    val IconBox = 46.dp
    /** 图标本体 */
    val IconGlyph = 26.dp
    /** 网格单元高度 */
    val GridCellHeight = 84.dp
    /** 触控最小尺寸（Apple 44pt 规范） */
    val MinTouch = 44.dp
}

/** 语义色：按分类取 iOS 系统色，用于图标着色 */
fun iosAccentFor(name: String): Color {
    // 强语义色（用户直觉映射）
    val fixed = when {
        name.contains("玉兰卡") || name.contains("缴费") || name.contains("支付") ||
                name.contains("充值") -> IOSDesign.Orange
        name.contains("图书馆") || name.contains("图书") || name.contains("借阅") ->
            IOSDesign.Purple
        name.contains("跑") || name.contains("体质") || name.contains("体育") ||
                name.contains("场馆") -> IOSDesign.Green
        name.contains("心理") -> IOSDesign.Pink
        name.contains("网络") || name.contains("流量") -> IOSDesign.Teal
        else -> null
    }
    if (fixed != null) return fixed

    // 色相环取色：47 个服务配 10 个色必然撞，改用色相分散
    var h = 17
    for (c in name) {
        h = h * 131 + c.code
        if (h < 0) h = -h
        h %= 100000
    }
    return Color.hsl(
        hue = (h % 360).toFloat(),
        saturation = 0.60f,
        lightness = 0.50f
    )
}
