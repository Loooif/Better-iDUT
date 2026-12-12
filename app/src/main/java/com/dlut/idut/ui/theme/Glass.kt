package com.dlut.idut.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 液态玻璃（Liquid Glass）设计系统
 *
 * 视觉要点：
 *   1. 底层渐变背景（提供色彩，让玻璃有东西可以"透"）
 *   2. 半透明白色卡片（alpha 0.35~0.55）
 *   3. 细高光描边（顶部更亮，模拟受光）
 *   4. 大圆角（20~28dp）
 *   5. 极淡的投影
 *
 * 兼容策略：不依赖 Android 12+ 的 RenderEffect.blur，
 * 用"半透明 + 高光边"模拟玻璃感，全机型可用、不卡顿。
 */
object Glass {

    // ===== 品牌色 =====
    val Primary = Color(0xFF1B4C8F)
    val PrimaryDeep = Color(0xFF0F2E5C)
    val Accent = Color(0xFF4A9EFF)

    // ===== 玻璃表面 =====
    /** 主卡片：白色 50% 透明 */
    val CardFill = Color.White.copy(alpha = 0.50f)
    /** 次级卡片：白色 35% */
    val CardFillSoft = Color.White.copy(alpha = 0.35f)
    /** 高亮卡片：白色 65% */
    val CardFillStrong = Color.White.copy(alpha = 0.66f)

    /** 高光描边（顶部亮、底部暗，模拟玻璃边缘） */
    val StrokeTop = Color.White.copy(alpha = 0.85f)
    val StrokeBottom = Color.White.copy(alpha = 0.28f)

    // ===== 文字 =====
    val TextPrimary = Color(0xFF10233D)
    val TextSecondary = Color(0xFF5A6C82)
    val TextTertiary = Color(0xFF95A3B5)
    val TextOnGlass = Color(0xFF1A2C42)

    /** 页面背景渐变（从顶部淡蓝到淡紫） */
    val PageBackground = Brush.linearGradient(
        colors = listOf(
            Color(0xFFE8F0FC),
            Color(0xFFF2ECFB),
            Color(0xFFF7F9FC)
        ),
        start = androidx.compose.ui.geometry.Offset(0f, 0f),
        end = androidx.compose.ui.geometry.Offset(900f, 1800f)
    )

    /** 顶部主色渐变（用于头部区域） */
    val HeaderGradient = Brush.linearGradient(
        colors = listOf(
            Color(0xFF2E6BD6),
            Color(0xFF1B4C8F),
            Color(0xFF3B2E8F)
        ),
        start = androidx.compose.ui.geometry.Offset(0f, 0f),
        end = androidx.compose.ui.geometry.Offset(900f, 600f)
    )
}

/** 通用玻璃圆角 */
val GlassShape = RoundedCornerShape(24.dp)
val GlassShapeSmall = RoundedCornerShape(16.dp)
val GlassShapeTiny = RoundedCornerShape(12.dp)

/**
 * 玻璃卡片修饰符
 *
 * @param radius 圆角
 * @param strong 是否使用更强的不透明度
 * @param borderWidth 描边宽度
 */
fun Modifier.glass(
    radius: Dp = 24.dp,
    strong: Boolean = false,
    borderWidth: Dp = 1.dp
): Modifier = this
    .clip(RoundedCornerShape(radius))
    .background(
        if (strong) Glass.CardFillStrong else Glass.CardFill
    )
    .border(
        width = borderWidth,
        brush = Brush.verticalGradient(
            listOf(Glass.StrokeTop, Glass.StrokeBottom)
        ),
        shape = RoundedCornerShape(radius)
    )

/** 页面背景（渐变） */
@Composable
fun GlassBackground(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().background(Glass.PageBackground)) {
        content()
    }
}

/** 不透明但带玻璃描边的容器（用于 WebView 等需要实底的地方） */
@Composable
fun GlassSurface(
    modifier: Modifier = Modifier,
    radius: Dp = 20.dp,
    color: Color = Color.White.copy(alpha = 0.92f),
    content: @Composable () -> Unit
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(radius),
        color = color,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        content()
    }
}
