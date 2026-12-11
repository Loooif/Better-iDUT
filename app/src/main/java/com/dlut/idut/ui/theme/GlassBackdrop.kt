package com.dlut.idut.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.backdrops.rememberCanvasBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.drawBackdrop as _unusedDraw
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens

/**
 * 真液态玻璃（backdrop / AGSL 镜片折射）
 *
 * ─────────── 为什么需要它 ───────────
 *   Haze 只能采样背景做高斯模糊，做不出「玻璃边缘把背后内容弯折」的效果。
 *   iOS 的 Liquid Glass 和 ColorOS 的凝光视效，核心都是这个透镜折射。
 *
 *   backdrop 用 AGSL 着色器实现：
 *     · SDF 计算玻璃轮廓
 *     · 边缘按圆形透镜剖面折射背景
 *     · RGB 三通道错位产生色散
 *     · 角度感知的镜面高光
 *
 * ─────────── 版本要求 ───────────
 *   AGSL 需要 Android 13（API 33）+。低版本自动回退为模糊 + 描边。
 */
@Composable
fun Modifier.liquidGlassReal(
    backdrop: com.kyant.backdrop.backdrops.LayerBackdrop?,
    radius: Dp = 27.dp,
    blurRadius: Float = 9f,
    refractionHeight: Float = 13f,
    refractionAmount: Float = 15f,
    chromatic: Boolean = false,
    /** 阴影尺寸：底栏用 20dp，小按钮用 6-8dp */
    shadowElevation: Dp = 20.dp
): Modifier {
    val dark = isSystemInDarkTheme()
    val shape: Shape = RoundedCornerShape(percent = 50)

    if (backdrop != null) {
        return this
            .shadow(
                shadowElevation, shape,
                ambientColor = Color.Black.copy(alpha = if (dark) 0.5f else 0.10f),
                spotColor = Color.Black.copy(alpha = if (dark) 0.45f else 0.08f)
            )
            .drawBackdrop(
                backdrop = backdrop,
                shape = { shape },
                effects = {
                    blur(blurRadius)
                    lens(refractionHeight, refractionAmount, false, false)
                }
            )
            .background(
                // 玻璃本体色：浅色白玻璃 / 暗色黑玻璃
                color = if (dark) Color(0xFF1C1C1E).copy(alpha = 0.58f)
                else Color(0xFFFAFAFF).copy(alpha = 0.42f),
                shape = shape
            )
    }

    // 回退：半透明 + 描边
    return this
        .shadow(
            20.dp, shape,
            ambientColor = Color.Black.copy(alpha = if (dark) 0.5f else 0.10f)
        )
        .clip(shape)
        .background(if (dark) Color(0xCC1C1C1E) else Color(0xCCFFFFFF))
        .border(
            0.9.dp,
            Brush.verticalGradient(
                listOf(
                    Color.White.copy(alpha = if (dark) 0.3f else 1f),
                    Color.White.copy(alpha = if (dark) 0.05f else 0.3f)
                )
            ),
            shape
        )
}


/** 把 Pager 内容标记为折射采样源（Android 13+ 才启用） */
fun Modifier.layerBackdropReal(
    backdrop: com.kyant.backdrop.backdrops.LayerBackdrop
): Modifier = if (android.os.Build.VERSION.SDK_INT >= 33) {
    this.layerBackdrop(backdrop)
} else this
