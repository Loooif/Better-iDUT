package com.dlut.idut.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextAlign
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.material3.ripple
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.getValue
import kotlinx.coroutines.launch
import androidx.compose.runtime.remember
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.draw.drawWithContent
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.HazeState
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.height
import kotlin.math.roundToInt
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.unit.dp

/**
 * Liquid Glass 材质
 *
 * ─────────── 规范约束 ───────────
 * Apple 明确要求玻璃只用于「控件层」（导航栏、工具栏、按钮、浮层），
 * 不能铺在内容卡片上——内容层该用标准材质，靠圆角和留白分组。
 *
 * 所以这里提供两个不同层级的容器：
 *   · liquidGlass()  → 控件层，半透明 + 高光描边 + 浮起阴影
 *   · contentCard()  → 内容层，不透明卡片 + 极细分隔描边
 *
 * ─────────── Android 上的实现取舍 ───────────
 * iOS 的玻璃有真实的背景折射与模糊，Android 的 Modifier.blur 只能模糊
 * 自身内容、无法采样背后，强行用 RenderEffect 代价高且容易掉帧。
 *
 * 这里用「高透明度 + 上亮下暗的双向描边 + 柔和外阴影」模拟，
 * 在静止状态下观感接近，且滚动时性能稳定。
 */

/** 玻璃层填充色 */
@Composable
fun glassFill(strong: Boolean = false): Color {
    val dark = isSystemInDarkTheme()
    return when {
        dark && strong -> IOSDesign.Dark.GlassFillStrong
        dark -> IOSDesign.Dark.GlassFill
        strong -> IOSDesign.Light.GlassFillStrong
        else -> IOSDesign.Light.GlassFill
    }
}

/**
 * 控件层玻璃修饰符
 *
 * 描边做成上亮下暗的渐变 —— 这是模拟玻璃边缘折射的关键细节，
 * 纯色描边会显得像"磨砂塑料"。
 */
@Composable
fun Modifier.liquidGlass(
    radius: Dp = IOSDesign.RadiusCard,
    strong: Boolean = false,
    elevation: Dp = 12.dp
): Modifier {
    val dark = isSystemInDarkTheme()
    val fill = if (strong) {
        if (dark) IOSDesign.Dark.GlassFillStrong else IOSDesign.Light.GlassFillStrong
    } else {
        if (dark) IOSDesign.Dark.GlassFill else IOSDesign.Light.GlassFill
    }
    val strokeTop = if (dark) IOSDesign.Dark.GlassStrokeTop else IOSDesign.Light.GlassStrokeTop
    val strokeBottom =
        if (dark) IOSDesign.Dark.GlassStrokeBottom else IOSDesign.Light.GlassStrokeBottom
    val shadowColor = if (dark) IOSDesign.Dark.Shadow else IOSDesign.Light.Shadow
    val shape = RoundedCornerShape(radius)

    return this
        .shadow(
            elevation = elevation,
            shape = shape,
            ambientColor = shadowColor,
            spotColor = shadowColor
        )
        .clip(shape)
        .background(fill)
        .border(
            width = 0.75.dp,
            brush = Brush.verticalGradient(listOf(strokeTop, strokeBottom)),
            shape = shape
        )
}

/**
 * 玻璃表面（真模糊版）
 *
 * ─────────── 与模拟版的区别 ───────────
 *   模拟版 = 半透明填充 + 描边，本质是「磨砂塑料」。
 *   这一版用 Haze 采样页面内容做真实高斯模糊，再叠加：
 *     ① 双向渐变描边（上亮下暗，模拟玻璃边缘折射）
 *     ② 顶部内高光（specular highlight）
 *     ③ 柔和外阴影（浮起感）
 *
 * 这正是 ColorOS「凝光视效」的三层结构：
 *   高斯模糊打底 → 轮廓光凸显立体 → 材质光融合出本体光感。
 *
 * ★ 顺序很重要：必须先 clip 再模糊，否则模糊会溢出圆角。
 */
@Composable
fun Modifier.glassSurface(
    radius: Dp = IOSDesign.RadiusCard,
    hazeState: dev.chrisbanes.haze.HazeState? = null,
    elevation: Dp = 16.dp,
    fillAlpha: Float = 0.55f,
    blurRadius: Dp = 26.dp
): Modifier {
    val dark = isSystemInDarkTheme()
    val shape = RoundedCornerShape(radius)
    val shadowColor = if (dark) IOSDesign.Dark.Shadow else IOSDesign.Light.Shadow

    val base = this
        .shadow(elevation, shape, ambientColor = shadowColor, spotColor = shadowColor)
        .clip(shape)

    // 真实模糊（Android 12+ 生效，低版本自动退化为半透明）
    val blurred = if (hazeState != null) {
        base.then(
            Modifier.hazeEffect(
                state = hazeState,
                style = dev.chrisbanes.haze.HazeStyle(
                    backgroundColor = if (dark) IOSDesign.Dark.Card
                    else Color.White,
                    tints = listOf(
                        dev.chrisbanes.haze.HazeTint(
                            if (dark) Color.White.copy(alpha = fillAlpha * 0.5f)
                            else Color.White.copy(alpha = fillAlpha)
                        )
                    ),
                    blurRadius = blurRadius,
                    noiseFactor = 0.04f
                )
            )
        )
    } else {
        base.background(
            if (dark) Color(0xCC1C1C1E) else Color(0xCCFFFFFF)
        )
    }

    return blurred
        // 顶部内高光：一条从白到透明的竖向渐变，模拟受光面
        .drawWithContent {
            drawContent()
            drawRect(
                brush = Brush.verticalGradient(
                    0f to Color.White.copy(alpha = if (dark) 0.10f else 0.55f),
                    0.35f to Color.Transparent
                )
            )
        }
        // 边缘描边：上亮下暗，玻璃厚度的视觉暗示
        .border(
            width = 1.dp,
            brush = Brush.verticalGradient(
                listOf(
                    Color.White.copy(alpha = if (dark) 0.22f else 0.95f),
                    Color.White.copy(alpha = if (dark) 0.04f else 0.35f),
                    Color.Black.copy(alpha = if (dark) 0.18f else 0.06f)
                )
            ),
            shape = shape
        )
}

/**
 * 内容层卡片
 *
 * 按要求不用玻璃：不透明底色 + 26dp 大圆角 + 极细描边，
 * 层次靠留白与色差区分，而不是靠阴影堆叠。
 */
@Composable
fun Modifier.contentCard(
    radius: Dp = IOSDesign.RadiusCard,
    elevated: Boolean = false,
    bordered: Boolean = false
): Modifier {
    val dark = isSystemInDarkTheme()
    // iOS 设计：纯白卡片 + 26dp 圆角 + 无描边
    //   iOS 靠「背景灰 vs 卡片白」的色差分层，不加边框
    val fill = when {
        dark && elevated -> IOSDesign.Dark.CardElevated
        dark -> IOSDesign.Dark.Card
        elevated -> IOSDesign.Light.CardElevated
        else -> IOSDesign.Light.Card
    }
    val shape = RoundedCornerShape(radius)

    return this
        // ★ 顺序必须是「阴影 → 裁剪 → 填充」
        //   反过来（background 再 shadow）阴影会画在卡片上层，
        //   看起来就是卡片外面套了一个灰色矩形框。
        .shadow(
            3.dp, shape,
            ambientColor = Color.Black.copy(alpha = if (dark) 0.45f else 0.05f),
            spotColor = Color.Black.copy(alpha = if (dark) 0.40f else 0.04f)
        )
        .clip(shape)
        .background(fill)
}

/**
 * 页面背景色
 *
 * 用 iOS 的 groupedBackground（中性灰白 / 纯黑），不是之前那套「蓝白」。
 *
 * 为什么必须换：
 *   iOS 的分层完全靠「背景灰 vs 卡片白」的色差。
 *   卡片是纯白 0xFFFFFFFF，如果背景是浅蓝 0xFFF0F6FF：
 *     · 白卡片和蓝背景的对比不干净，卡片像浮着一层
 *     · 顶部渐变要做「同色渐隐」时，蓝底覆盖白卡片会显出色偏
 *   F2F2F7 是 Apple 自己的 groupedBackground，和纯白卡片是配套的一对。
 */
@Composable
fun pageBackground(): Color =
    if (isSystemInDarkTheme()) IOSDesign.Dark.Background else IOSDesign.Light.Background

/** 主文本色 */
@Composable
fun labelColor(): Color =
    if (isSystemInDarkTheme()) IOSDesign.Dark.Label else IOSDesign.Light.Label

/** 次级文本色 */
@Composable
fun secondaryLabelColor(): Color =
    if (isSystemInDarkTheme()) IOSDesign.Dark.SecondaryLabel else IOSDesign.Light.SecondaryLabel

/** 三级文本色 */
@Composable
fun tertiaryLabelColor(): Color =
    if (isSystemInDarkTheme()) IOSDesign.Dark.TertiaryLabel else IOSDesign.Light.TertiaryLabel

/**
 * 胶囊按钮（iOS 风格）
 *
 * 用于"编辑""完成""登录"这类次级操作。
 */
@Composable
fun CapsuleButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    prominent: Boolean = false,
    /**
     * 折射采样源。
     *
     * 传了就用真折射（和分类按钮完全一致的材质）；
     * 不传则退化为安全玻璃（无 blur）。
     *
     * ⚠️ 传之前必须确认这个 backdrop 的 layerBackdrop 标记
     *    在按钮的「兄弟节点」上，不能在按钮的祖先子树内（会引用环崩溃）。
     */
    backdrop: com.kyant.backdrop.backdrops.LayerBackdrop? = null
) {
    // ★ 所有按钮统一用 GlassPill 的玻璃材质（和分类按钮相同参数）
    //   传了 backdrop 就是完全一样的真折射
    GlassPill(
        modifier = modifier,
        selected = prominent,
        backdrop = backdrop,
        onClick = onClick
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Icon(
                    icon, null, Modifier.size(15.dp),
                    tint = if (prominent) Color.White else labelColor()
                )
                Spacer(Modifier.width(5.dp))
            }
            Text(
                text,
                style = IOSDesign.Subhead,
                color = if (prominent) Color.White else labelColor()
            )
        }
    }
}

/** 图标底座（圆角方形，iOS app icon 的缩小版） */
@Composable
fun IconTile(
    icon: ImageVector,
    tint: Color,
    size: Dp = IOSDesign.IconBox,
    glyph: Dp = IOSDesign.IconGlyph,
    radius: Dp = IOSDesign.RadiusIcon,
    modifier: Modifier = Modifier,
    fillOverride: Color? = null
) {
    val dark = isSystemInDarkTheme()
    val fill = fillOverride ?: if (dark) {
        tint.copy(alpha = 0.18f)
    } else {
        tint.copy(alpha = 0.12f)
    }

    Box(
        modifier
            .clip(RoundedCornerShape(radius))
            .background(fill),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, null, Modifier.size(glyph), tint = tint)
    }
}

/**
 * iOS 26 浮动玻璃 Tab Bar
 *
 * ─────────── 与旧底栏的区别 ───────────
 *   · 不再是贴底的整条栏，而是悬浮在内容之上的胶囊
 *   · 选中项用「玻璃胶囊高亮 + 蓝色图标」表达，不用 Material 的 pill indicator
 *   · 未选中图标用次级灰，选中态才上色（iOS 的克制用色）
 *   · 图标 + 文字竖排，字号 10sp 贴近 iOS tab bar
 *
 * 尺寸按 Apple HIG：触控区不小于 44pt，胶囊总高约 58dp。
 */
@Composable
fun FloatingTabBar(
    tabs: List<Pair<String, ImageVector>>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    hazeState: dev.chrisbanes.haze.HazeState? = null,
    backdrop: com.kyant.backdrop.backdrops.LayerBackdrop? = null,
    pageOffset: Float = selectedIndex.toFloat()
) {
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    val dark = isSystemInDarkTheme()

    val tabHeight = 52.dp
    val iconSize = 24.dp

    // 拖动位移（单位：格）。全部状态提到这里，手势层和绘制层共用。
    var dragValue by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    val animScope = androidx.compose.runtime.rememberCoroutineScope()

    // 兜底校正：只要不在拖动，且 400ms 内 dragValue 仍未归零，强制归零。
    // 防止动画被打断后胶囊永久停在错误位置。
    androidx.compose.runtime.LaunchedEffect(dragging) {
        if (!dragging) {
            kotlinx.coroutines.delay(400)
            if (!dragging && kotlin.math.abs(dragValue) > 0.001f) {
                dragValue = 0f
            }
        }
    }

    // 胶囊形变（UIKitCore 逆向参数：Lift 0.625 / Unlift 0.70）
    val lensScaleX = remember { androidx.compose.animation.core.Animatable(1f) }
    val lensScaleY = remember { androidx.compose.animation.core.Animatable(1f) }

    androidx.compose.runtime.LaunchedEffect(dragging) {
        if (dragging) {
            launch {
                lensScaleX.animateTo(
                    1.15f,
                    androidx.compose.animation.core.spring(
                        dampingRatio = 0.625f,
                        stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow
                    )
                )
            }
            lensScaleY.animateTo(
                1.08f,
                androidx.compose.animation.core.spring(
                    dampingRatio = 0.625f,
                    stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow
                )
            )
        } else {
            launch {
                lensScaleX.animateTo(
                    1f,
                    androidx.compose.animation.core.spring(
                        dampingRatio = 0.70f,
                        stiffness = androidx.compose.animation.core.Spring.StiffnessMedium
                    )
                )
            }
            lensScaleY.animateTo(
                1f,
                androidx.compose.animation.core.spring(
                    dampingRatio = 0.70f,
                    stiffness = androidx.compose.animation.core.Spring.StiffnessMedium
                )
            )
        }
    }

    BoxWithConstraints(
        modifier
            .then(
                if (backdrop != null && android.os.Build.VERSION.SDK_INT >= 33) {
                    Modifier.liquidGlassReal(
                        backdrop = backdrop,
                        radius = 999.dp,
                        blurRadius = 8f,
                        // 折射再加强：边缘更"弯"，液态感更足
                        refractionHeight = 24f,
                        refractionAmount = 34f,
                        chromatic = false
                    )
                } else {
                    Modifier.glassBar(
                        radius = 999.dp,
                        hazeState = hazeState,
                        fillAlpha = if (dark) 0.34f else 0.48f,
                        blurRadius = 10.dp
                    )
                }
            )
            .padding(horizontal = 6.dp, vertical = 6.dp)
    ) {
        // ★ maxWidth 已经是「内容宽度」—— modifier 链里的 .padding(6.dp)
        //   已经把 padding 扣掉了，再减 12dp 就小了一截。
        //   结果：4 个 tab 只占了内层宽度的一部分，整体往左偏。
        val tabWidth = maxWidth / tabs.size
        val tabWidthPx = with(density) { tabWidth.toPx() }
        val lastIndex = tabs.size - 1

        // ★ 手势块里必须读「最新」的 pageOffset。
        //   pointerInput 只在 key 变化时重建，直接闭包捕获会拿到创建时的旧快照，
        //   结果就是「在 A 页拖动、却按 B 页的边界算」→ 方向/落点全错。
        val latestPageOffset by androidx.compose.runtime.rememberUpdatedState(pageOffset)
        val latestSelected by androidx.compose.runtime.rememberUpdatedState(selectedIndex)
        val latestOnSelect by androidx.compose.runtime.rememberUpdatedState(onSelect)

        // 硬性约束：胶囊永远不许滑出底栏。
        // 留 0.5% 的余量给半圆端，视觉上贴边但不越界。
        // 校验：只要不在拖动、且没有残余位移，
        // 胶囊位置就必须严格等于当前页索引。
        // 这一条是兜底 —— 防止动画被打断后胶囊停在两页之间。
        // 停止态：取「最近整页」而不是 currentPage。
        //
        //   pagerState.currentPage 只在跨过半页时才更新，
        //   所以滑回原页但没超过 0.5 时，currentPage 仍是旧值 ——
        //   这就是「胶囊停位和页面对不上」的根因。
        //   pageOffset 是连续值，取整才是真正落定的页。
        val settledPage = pageOffset.roundToInt().coerceIn(0, lastIndex)

        // 拖动中：完全跟手（pageOffset + dragValue）
        // 松手后：从「松手时的位置」平滑 spring 到目标格
        //
        //   之前非拖动时直接写 settledPage.toFloat() —— 瞬间跳过去，
        //   看起来像"重新加载一次"。
        //   现在用一个独立的动画值，让位移永远是连续的。
        val dragVisual = (pageOffset + dragValue).coerceIn(0f, lastIndex.toFloat())

        // animateFloatAsState：值变化时自动 spring 过渡，不打断、不重播
        val visual by androidx.compose.animation.core.animateFloatAsState(
            targetValue = if (dragging) dragVisual else settledPage.toFloat(),
            animationSpec = if (dragging) {
                // 拖动中要 1:1 跟手，不能有插值延迟
                androidx.compose.animation.core.tween(durationMillis = 0)
            } else {
                androidx.compose.animation.core.spring(
                    dampingRatio = 0.90f,
                    stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow
                )
            },
            label = "capsuleX"
        )

        Box(
            Modifier
                .height(tabHeight)
                .fillMaxWidth()
                // ★ 手势挂在「整条」容器上，不是每个 tab 上。
                //   每个 tab 各挂一个手势区时，手指跨过 tab 边界会中断手势，
                //   表现就是「时好时坏、拖不动」。
                .pointerInput(tabs.size, tabWidthPx, lastIndex) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        // 速度追踪：决定松手后的惯性落点
                        val tracker = androidx.compose.ui.input.pointer.util
                            .VelocityTracker()
                        tracker.addPosition(down.uptimeMillis, down.position)

                        // ★ 指下即抬：按住哪个 tab，胶囊立刻跳过去，
                        //   但页面不翻（翻不翻看松手位置）。
                        //   这正是 iOS 26「选择是一枚可拖动的透镜」的行为：
                        //   按下时透镜直接出现在手指处，而不是从旧选中项滑过来。
                        val downIdx = (down.position.x / tabWidthPx)
                            .toInt().coerceIn(0, lastIndex)
                        var liftJob: kotlinx.coroutines.Job? = null
                        if (downIdx != latestSelected) {
                            // ★ 按下时胶囊「滑」到手指位置，不是瞬移。
                            //   iOS 的 lens 抬升是一段约 250ms 的形变过渡。
                            //   同样按「中心对齐」计算。
                            val target =
                                (down.position.x / tabWidthPx - 0.5f) - latestPageOffset
                            val from = dragValue
                            liftJob = animScope.launch {
                                androidx.compose.animation.core.animate(
                                    initialValue = from,
                                    targetValue = target,
                                    animationSpec =
                                        androidx.compose.animation.core.spring(
                                            dampingRatio = 0.80f,
                                            stiffness = androidx.compose.animation.core
                                                .Spring.StiffnessMediumLow
                                        )
                                ) { v, _ -> dragValue = v }
                            }
                        }

                        var dx = 0f
                        var dragged = false

                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull() ?: break
                            if (!change.pressed) break
                            tracker.addPosition(change.uptimeMillis, change.position)
                            val delta = change.positionChange().x
                            dx += delta

                            if (!dragged &&
                                kotlin.math.abs(dx) > viewConfiguration.touchSlop
                            ) {
                                // 一开始拖就接管位置
                                liftJob?.cancel()
                                // ★ 关键：把 dragValue 重置为「手指当前所在格」。
                                //   否则会从抬升动画中途的残值开始累加，
                                //   方向相反时误差会被放大，位置就跑飞了。
                                // 胶囊的 x 是「左边缘」，手指是「中心点」，
                                // 要减半个 tab 才能让胶囊中心落在手指下
                                val fingerCells =
                                    (down.position.x + dx) / tabWidthPx - 0.5f
                                dragValue = fingerCells - latestPageOffset
                                dragged = true
                                dragging = true
                                haptic.performHapticFeedback(
                                    androidx.compose.ui.hapticfeedback
                                        .HapticFeedbackType.LongPress
                                )
                            }
                            if (dragged) {
                                change.consume()
                                // 严格跟手：手指左移(delta<0) → 胶囊左移
                                val page = latestPageOffset
                                val raw = dragValue + delta / tabWidthPx
                                val lo = -page
                                val hi = lastIndex - page

                                // iOS 橡皮筋：渐进阻尼，不是固定比例。
                                //
                                // 公式来自 UIScrollView 的 rubber band：
                                //   f(x) = (1 - 1/(x * c / d + 1)) * d / c
                                // 拖得越远，边际位移越小 —— 手感是「越拉越紧」，
                                // 而不是线性地一直拖得动。
                                fun band(over: Float): Float {
                                    val c = 0.55f
                                    val d = 1f          // 以「一格」为维度
                                    val x = kotlin.math.abs(over)
                                    return (1f - 1f / (x * c / d + 1f)) * d / c
                                }

                                dragValue = when {
                                    raw < lo -> lo - band(lo - raw)
                                    raw > hi -> hi + band(raw - hi)
                                    else -> raw
                                }
                            }
                        }

                        // ★ 落点只看「手指离开时的位置」，不做速度投掷。
                        //
                        //   之前把速度投影 0.12s 叠加上去，一甩就飞到两端，
                        //   完全不是想要的手感。这里直接吸附最近格。
                        val settled = if (dragged) {
                            (latestPageOffset + dragValue)
                                .roundToInt().coerceIn(0, lastIndex)
                        } else {
                            // 纯点击：目标就是按下的那个 tab
                            downIdx
                        }

                        dragging = false

                        if (settled != latestSelected) {
                            latestOnSelect(settled)
                        } else if (!dragged) {
                            haptic.performHapticFeedback(
                                androidx.compose.ui.hapticfeedback
                                    .HapticFeedbackType.TextHandleMove
                            )
                        }

                        // ★ 两种情况都要把 dragValue 收回去。
                        //
                        //   点击时如果漏了这一步：按下把胶囊推到了手指位置，
                        //   松手后 pageOffset 翻过去，dragValue 还留着原值，
                        //   visual = pageOffset + dragValue 就叠加错位。
                        if (dragValue != 0f) {
                            val from = dragValue
                            animScope.launch {
                                // 用 spring 与 Pager 的翻页动画同族，
                                // 两边时长接近 → visual 平滑收敛到 settled
                                androidx.compose.animation.core.animate(
                                    initialValue = from,
                                    targetValue = 0f,
                                    animationSpec = androidx.compose.animation.core.spring(
                                        dampingRatio = 0.92f,
                                        stiffness = androidx.compose.animation.core
                                            .Spring.StiffnessMedium
                                    )
                                ) { v, _ -> dragValue = v }
                                // ★ 强制收尾：动画被中途打断时 dragValue 会卡在
                                //   半路，胶囊就会停错。这里保证最终一定 = 0。
                                dragValue = 0f
                            }
                        }

                        down.consume()
                    }
                }
        ) {
            // ① 选中胶囊
            Box(
                Modifier
                    // 用 Dp 计算位置，避免 float→Px 舍入让胶囊偏离 tab 中心
                    .offset { 
                        androidx.compose.ui.unit.IntOffset(
                            (visual * tabWidthPx).roundToInt(), 0
                        )
                    }
                    .graphicsLayer {
                        scaleX = lensScaleX.value
                        scaleY = lensScaleY.value
                    }
                    .width(tabWidth)
                    .fillMaxHeight()
                    .padding(horizontal = 3.dp)
                    .clip(RoundedCornerShape(percent = 50))
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                Color.White.copy(alpha = if (dragging) 0.95f else 0.86f),
                                Color.White.copy(alpha = if (dragging) 0.75f else 0.66f)
                            )
                        )
                    )
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                IOSDesign.Blue.copy(alpha = if (dragging) 0.15f else 0.09f),
                                IOSDesign.Blue.copy(alpha = 0.03f)
                            )
                        )
                    )
                    .border(
                        width = 0.9.dp,
                        brush = Brush.verticalGradient(
                            listOf(
                                Color.White.copy(alpha = 1f),
                                Color.White.copy(alpha = 0.30f),
                                IOSDesign.Blue.copy(alpha = 0.12f)
                            )
                        ),
                        shape = RoundedCornerShape(percent = 50)
                    )
            )

            // ② tab 内容（无手势，事件穿透到上面的容器）
            Row(Modifier.fillMaxSize()) {
                tabs.forEachIndexed { index, (label, icon) ->
                    val active = (1f - kotlin.math.abs(visual - index))
                        .coerceIn(0f, 1f)

                    Box(
                        Modifier
                            .width(tabWidth)
                            .fillMaxHeight(),
                        contentAlignment = Alignment.Center
                    ) {
                        androidx.compose.foundation.layout.Column(
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                icon, label,
                                Modifier.size(iconSize),
                                // 未选中用 labelColor（黑/白），比 secondaryLabel 深一档
                                tint = androidx.compose.ui.graphics.lerp(
                                    labelColor(), IOSDesign.Blue, active
                                )
                            )
                            Spacer(Modifier.size(2.dp))
                            Text(
                                label,
                                fontSize = 10.sp,
                                lineHeight = 12.sp,
                                fontWeight = if (active > 0.5f) FontWeight.SemiBold
                                else FontWeight.Normal,
                                color = androidx.compose.ui.graphics.lerp(
                                    labelColor(), IOSDesign.Blue, active
                                )
                            )
                        }
                    }
                }
            }
        }
    }
}


/**
 * 玻璃条（底栏专用）
 *
 * 比通用 glassSurface 更透，并叠四层光学效果模拟折射：
 *   ① 顶部高光带   受光面
 *   ② 底部反光     环境光在玻璃下沿的反射
 *   ③ 左侧斜向折射 光从左上射入后在边缘聚集
 *   ④ 内阴影描边   玻璃厚度
 */
@Composable
fun Modifier.glassBar(
    radius: Dp,
    hazeState: dev.chrisbanes.haze.HazeState?,
    fillAlpha: Float,
    blurRadius: Dp
): Modifier {
    val dark = isSystemInDarkTheme()
    // 底栏玻璃条永远是半圆端
    val shape = RoundedCornerShape(percent = 50)

    val base = this
        .shadow(
            26.dp, shape,
            // 阴影加深一点，让底栏从内容中"浮起来"
            ambientColor = if (dark) Color.Black.copy(alpha = 0.70f)
            else Color.Black.copy(alpha = 0.17f),
            spotColor = if (dark) Color.Black.copy(alpha = 0.65f)
            else Color.Black.copy(alpha = 0.14f)
        )
        .clip(shape)

    val blurred = if (hazeState != null) {
        base.hazeEffect(
            state = hazeState,
            style = dev.chrisbanes.haze.HazeStyle(
                backgroundColor = if (dark) Color(0xFF1C1C1E) else Color.White,
                tints = listOf(
                    dev.chrisbanes.haze.HazeTint(
                        if (dark) Color.White.copy(alpha = fillAlpha * 0.6f)
                        else Color.White.copy(alpha = fillAlpha)
                    )
                ),
                blurRadius = blurRadius,
                noiseFactor = 0.035f
            )
        )
    } else {
        base.background(if (dark) Color(0xCC1C1C1E) else Color(0xCCFFFFFF))
    }

    return blurred
        .drawWithContent {
            drawContent()
            drawRect(
                brush = Brush.verticalGradient(
                    0f to Color.White.copy(alpha = if (dark) 0.16f else 0.75f),
                    0.22f to Color.White.copy(alpha = if (dark) 0.02f else 0.10f),
                    0.55f to Color.Transparent
                )
            )
            drawRect(
                brush = Brush.verticalGradient(
                    0.82f to Color.Transparent,
                    1f to Color.White.copy(alpha = if (dark) 0.04f else 0.16f)
                )
            )
            drawRect(
                brush = Brush.horizontalGradient(
                    0f to Color.White.copy(alpha = if (dark) 0.10f else 0.35f),
                    0.12f to Color.Transparent
                )
            )
            drawRoundRect(
                brush = Brush.verticalGradient(
                    0f to Color.Transparent,
                    0.5f to Color.Black.copy(alpha = if (dark) 0.10f else 0.02f),
                    1f to Color.Black.copy(alpha = if (dark) 0.14f else 0.04f)
                ),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(
                    radius.toPx(), radius.toPx()
                ),
                style = androidx.compose.ui.graphics.drawscope.Stroke(
                    width = 2.dp.toPx()
                )
            )
        }
        .border(
            width = 0.9.dp,
            brush = Brush.verticalGradient(
                listOf(
                    // iOS 26 的玻璃只有「亮边」，没有暗色描边
                    Color.White.copy(alpha = if (dark) 0.32f else 0.95f),
                    Color.White.copy(alpha = if (dark) 0.08f else 0.45f),
                    Color.White.copy(alpha = if (dark) 0.02f else 0.18f)
                )
            ),
            shape = shape
        )
}

/**
 * iOS 风格 App 图标：彩色渐变底 + 白色图标
 *
 * iOS 的 app icon 不是「浅底 + 深色线框」，而是渐变底 + 白图标。
 * 学校下发了位图且用户选了「学校图标」时优先用位图。
 */
@Composable
fun AppIconTile(
    icon: ImageVector,
    tint: Color,
    size: Dp = IOSDesign.IconBox,
    glyph: Dp = IOSDesign.IconGlyph,
    radius: Dp = IOSDesign.RadiusIcon,
    iconUrl: String? = null,
    preferOfficial: Boolean = false,
    contentDescription: String? = null,
    modifier: Modifier = Modifier
) {
    val showBitmap = preferOfficial && !iconUrl.isNullOrBlank()

    if (showBitmap) {
        Box(
            modifier
                .size(size)
                .clip(RoundedCornerShape(radius))
                .background(Color.White),
            contentAlignment = Alignment.Center
        ) {
            com.dlut.idut.ui.RemoteServiceIcon(
                iconUrl = iconUrl,
                fallback = icon,
                size = size * 0.82f,
                tint = tint,
                contentDescription = contentDescription,
                cornerRadius = radius
            )
        }
    } else {
        Box(
            modifier
                .size(size)
                .clip(RoundedCornerShape(radius))
                .background(
                    // iOS app icon 是饱和实色渐変，不是半透明。
                    // 用 alpha 会在白底上「褪色」，看起来发灰。
                    Brush.linearGradient(
                        colors = listOf(
                            tint,
                            tint.shade(0.14f)
                        )
                    )
                ),
            contentAlignment = Alignment.Center
        ) {
            Box(
                Modifier
                    .matchParentSize()
                    .background(
                        Brush.verticalGradient(
                            0f to Color.White.copy(alpha = 0.24f),
                            0.55f to Color.Transparent
                        )
                    )
            )
            Icon(icon, contentDescription, Modifier.size(glyph), tint = Color.White)
        }
    }
}

/**
 * iOS 26 风格卡片弹窗
 *
 * 300dp 宽、26dp 圆角、顶部抓取条、内高光、主按钮为胶囊。
 */
@Composable
fun IOSAlertDialog(
    title: String,
    onDismiss: () -> Unit,
    confirmText: String = "好",
    dismissText: String? = null,
    onDismissClick: (() -> Unit)? = null,
    content: @Composable () -> Unit = {}
) {
    val dark = isSystemInDarkTheme()

    androidx.compose.ui.window.Dialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(
            usePlatformDefaultWidth = false
        )
    ) {
        Column(
            Modifier
                .width(300.dp)
                .shadow(
                    32.dp, RoundedCornerShape(26.dp),
                    ambientColor = Color.Black.copy(alpha = 0.3f),
                    spotColor = Color.Black.copy(alpha = 0.25f)
                )
                .clip(RoundedCornerShape(26.dp))
                // 半透明玻璃底：能透出背后的遮罩与页面，不是死白
                .background(
                    if (dark) Color(0xD92C2C2E) else Color(0xE6FAFAFC)
                )
                .drawWithContent {
                    drawContent()
                    drawRect(
                        brush = Brush.verticalGradient(
                            0f to Color.White.copy(alpha = if (dark) 0.14f else 0.85f),
                            0.18f to Color.Transparent
                        )
                    )
                }
                .border(
                    0.8.dp,
                    Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = if (dark) 0.22f else 1f),
                            Color.White.copy(alpha = if (dark) 0.02f else 0.25f)
                        )
                    ),
                    RoundedCornerShape(26.dp)
                )
                .padding(horizontal = 20.dp)
        ) {
            Box(
                Modifier.fillMaxWidth().padding(top = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    Modifier
                        .width(36.dp)
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(
                            if (dark) Color.White.copy(alpha = 0.22f)
                            else Color.Black.copy(alpha = 0.12f)
                        )
                )
            }

            Spacer(Modifier.height(14.dp))

            Text(
                title,
                fontSize = 19.sp,
                lineHeight = 24.sp,
                letterSpacing = (-0.3).sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                color = labelColor(),
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(14.dp))

            content()

            Spacer(Modifier.height(18.dp))

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (dismissText != null) {
                    Box(
                        Modifier
                            .weight(1f)
                            .height(46.dp)
                            .clip(RoundedCornerShape(50))
                            .background(
                                if (dark) Color.White.copy(alpha = 0.10f)
                                else Color.Black.copy(alpha = 0.05f)
                            )
                            .clickable { onDismissClick?.invoke() ?: onDismiss() },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            dismissText,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Medium,
                            color = labelColor()
                        )
                    }
                }
                Box(
                    Modifier
                        .weight(1f)
                        .height(46.dp)
                        .clip(RoundedCornerShape(50))
                        .background(IOSDesign.Blue)
                        .clickable { onDismiss() },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        confirmText,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White
                    )
                }
            }

            Spacer(Modifier.height(18.dp))
        }
    }
}

/** iOS 风格信息行：左灰色标签，右值 */
@Composable
fun IOSInfoRow(label: String, value: String) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 7.dp)
    ) {
        Text(
            label,
            Modifier.width(46.dp),
            fontSize = 14.sp,
            color = tertiaryLabelColor()
        )
        Text(
            value,
            fontSize = 14.sp,
            lineHeight = 19.sp,
            color = labelColor()
        )
    }
}


/** 把颜色按比例压暗，用于图标渐变的下端 */
internal fun Color.shade(f: Float): Color = Color(
    red = (red * (1f - f)).coerceIn(0f, 1f),
    green = (green * (1f - f)).coerceIn(0f, 1f),
    blue = (blue * (1f - f)).coerceIn(0f, 1f),
    alpha = alpha
)

/**
 * 「需要登录」提示卡片
 *
 * 首页和应用页共用同一个组件，保证两处提示完全一致：
 * 淡蓝底 + 蓝图标 + 蓝胶囊按钮，20dp 圆角。
 */
@Composable
fun LoginRequiredCard(
    onGoLogin: () -> Unit,
    text: String = "登录后可查看学校下发的全部服务"
) {
    val dark = isSystemInDarkTheme()

    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(
                IOSDesign.Blue.copy(alpha = if (dark) 0.18f else 0.08f)
            )
            .padding(start = 14.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            Icons.Filled.Info,
            null,
            Modifier.size(15.dp),
            tint = IOSDesign.Blue
        )
        Spacer(Modifier.size(8.dp))
        Text(
            text,
            fontSize = 13.sp,
            lineHeight = 17.sp,
            color = if (dark) Color(0xFF8AB8FF) else Color(0xFF1B5FBF),
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.size(8.dp))
        CapsuleButton(text = "去登录", onClick = onGoLogin, prominent = true)
    }
}

/**
 * iOS 的灰色填充（tertiarySystemFill）
 *
 * 浅色 #E9E9EB / 深色 #1C1C1E。
 * 用来替代 M3 的 surfaceVariant —— 那个带透明度，
 * 在不同背景上色值不稳定，视觉上永远差一口气。
 */
@Composable
fun fillGray(): Color {
    val dark = isSystemInDarkTheme()
    return if (dark) Color(0xFF1C1C1E) else Color(0xFFE9E9EB)
}

/**
 * iOS 风格大标题容器
 *
 * ─────────── 交互模型 ───────────
 *
 *   ┌────────────────────────────────┐
 *   │  应用                    [动作] │ ← 标题固定，滚动时轻微收窄
 *   │  (玻璃分类条)                  │ ← 可选：玻璃态副标题区，也固定
 *   │  ░░░░░░░░░░░░░░░░░░░░░░░░░░░░ │ ← 白色→透明渐变（从上到下）
 *   │   （内容从渐变后方穿过）       │
 *   └────────────────────────────────┘
 *
 * 标题字号随滚动从 30sp 收缩到 23sp（ColorOS / iOS 的大标题行为）。
 */
/**
 * 顶部渐变遮罩的高度
 *
 * 必须盖住标题区（大标题 36 + 日期 18 + 内边距）并向下多留一段，
 * 让内容在标题下方还有约一个卡片顶边的过渡距离，否则会看到硬边。
 */
/**
 * 顶部渐变的高度（从标题下沿往下算）
 *
 * ── 为什么是 110dp ──
 *
 *   这个值直接决定「内容被遮住多深」：
 *     · 150dp（含状态栏/标题，可视仅 58dp）→ 过渡太短，看起来是硬边
 *     · 200dp → 过渡够柔，但把前两张卡片整块盖住，顶部空得发慌
 *     · 110dp → 衰减集中在标题下沿约 1.5 个卡片顶边的高度，
 *               既没有硬边，也不会吃掉内容
 *
 *   色标与「我的」页保持一致（7 档，原生 Brush）：
 *   渐变从屏幕顶端起算，前段被状态栏和标题自然遮住，
 *   剩下的才是可见的过渡区。不要给它加 statusBarsPadding —— 那会把
 *   过渡区压到卡片上，反而出现硬边。
 */
/**
 * 顶部渐变高度（与「我的」页完全一致：150dp，从屏幕顶端起算）
 *
 * 配合：调用方 contentPadding/padding(top) = 98dp
 *       （「我的」页就是这个配对，已验证可用）
 */
private val FADE_HEIGHT = 150.dp



/**
 * 强 ease-out 曲线（DESIGN.md §1.3）
 *
 * Compose 内置的 FastOutSlowInEasing 偏弱，按压反馈不够"跟手"。
 * 这条曲线起步极快、尾部平缓，正是 UI 反馈需要的。
 */
private val EaseOutStrong = androidx.compose.animation.core.CubicBezierEasing(
    0.23f, 1f, 0.32f, 1f
)

/**
 * 标题收缩进度：0 = 完整大标题，1 = 收缩后
 *
 * 滚动 180px 内完成过渡。所有用 LargeTitleScaffold 的页面共用这一条曲线，
 * 保证三个 Tab 手感一致。
 */
fun titleShrink(scrollOffset: Int): Float =
    (scrollOffset / 180f).coerceIn(0f, 1f)

/** 按收缩进度换算标题字号：30sp → 23sp */
fun titleSizeSp(shrink: Float): Float = 30f - 7f * shrink

/** 标准大标题（单行），会随滚动收缩 */
@Composable
fun LargeTitleText(title: String, scrollOffset: Int = 0) {
    val size = titleSizeSp(titleShrink(scrollOffset))
    Text(
        title,
        fontSize = size.sp,
        lineHeight = (size * 1.2f).sp,
        letterSpacing = (-0.5).sp,
        fontWeight = FontWeight.SemiBold,
        color = labelColor()
    )
}

/**
 * 顶部渐隐修饰符 —— 让内容自身在顶部淡出
 *
 * ── 为什么不用「叠一层同色遮罩」──
 *
 *   遮罩用的是页面底色，盖在内容上时：
 *     · 内容区底色和遮罩色完全相同 → 没有色差，看不出遮罩
 *     · 卡片是白色，被遮罩半透明覆盖 → 灰了一点点，仍能分辨
 *   结果就是「卡片边缘有一条线，但整体没有渐变感」。
 *
 * ── 这个修饰符做了什么 ──
 *
 *   直接把渐变写进内容的 alpha 通道（BlendMode.DstIn）：
 *   内容顶部真的变成半透明，透出下面的背景。
 *   只有一层，没有额外遮罩，也就没有图层边界。
 *
 *   ⚠️ DstIn 必须配合离屏合成，否则 alpha 不被尊重（Compose 默认关闭 alpha 合成）。
 *
 * 用法：加在滚动容器上
 *   Column(Modifier.fadingEdgeTop(150.dp, bg) { scrollState.value } ...)
 *
 * @param height 渐隐区高度
 * @param fromAlpha 顶部保留的 alpha（0 = 完全透明）。留 0 最干净。
 */
fun Modifier.fadingEdgeTop(
    height: Dp,
    fromAlpha: Float = 0f
): Modifier = this.then(
    Modifier
        .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
        .drawWithContent {
            drawContent()
            val fadePx = height.toPx()
            if (fadePx <= 0f) return@drawWithContent
            drawRect(
                brush = Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = fromAlpha),
                    0.35f to Color.Black.copy(alpha = 0.35f),
                    0.65f to Color.Black.copy(alpha = 0.75f),
                    1f to Color.Black,
                    startY = 0f,
                    endY = fadePx
                ),
                size = androidx.compose.ui.geometry.Size(size.width, fadePx),
                blendMode = BlendMode.DstIn
            )
        }
)

/** 大标题页面骨架 —— 三个 Tab 共用同一套行为
 *
 * 提供三件事（保证各页手感一致，不要各页自己写一套）：
 *   ① 大标题随滚动收缩：30sp → 23sp，180px 内完成
 *   ② 顶部渐变遮罩：内容向上「隐入」标题区，不出现硬边
 *   ③ 标题吸顶：scrollOffset 变化只影响字号，不影响位置
 *
 * @param title 单行标题。需要两行（如首页「问候语 + 日期」）时用 [titleContent]
 * @param scrollOffset 内容滚动偏移（px）。verticalScroll 传 scrollState.value，
 *                     LazyColumn 传 firstVisibleItemIndex*约值 + offset
 * @param titleContent 自定义标题区域，给了就忽略 [title]
 */
@Composable
fun LargeTitleScaffold(
    modifier: Modifier = Modifier,
    scrollOffset: Int = 0,
    title: String? = null,
    belowTitle: @Composable (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    titleContent: (@Composable () -> Unit)? = null,
    /**
     * 页面底色 —— 渐变遮罩会用它来「吞掉」滚动上来的内容。
     *
     * 必须和调用方实际画的底色**完全一致**，否则渐变会变成一块色差明显的膜，
     * 看起来是压了层灰，而不是内容隐入背景。
     * 默认取 [pageBackground]，自定义了底色的页面要显式传。
     */
    pageBg: Color? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val dark = isSystemInDarkTheme()
    // ★ 渐变必须用页面的**真实底色**，不能另取一个近似色。
    //   只要有哪怕几点的色差，遮罩就会显形为一块「膜」。
    val bg = pageBg ?: pageBackground()

    // 标题收缩：30sp → 23sp（滚动 180px 内完成过渡）
    val shrink = titleShrink(scrollOffset)

    // ★ 根容器必须自己铺底色（与「我的」页一致）
    //
    //   「我的」页：Box(fillMaxSize().background(bg)) { 内容 / 渐变 / 标题 }
    //   渐变是在这块底色之上做 alpha 混合的。
    //
    //   这里之前没加背景，指望调用方在 content 里画。但渐变层是 content
    //   的**兄弟节点**，位于 content 之后绘制 —— 它拿到的是透明底，
    //   alpha 混合的结果和预期完全不同，视觉上就是「没有渐变」。
    Box(modifier.fillMaxSize().background(bg)) {
        // ① 内容
        content()

        // ② 顶部渐变遮罩：内容上滑时"隐入"标题
        //
        //   参数取自「我的」页（那一页效果已被验证）：
        //   150dp 高度、7 档色标、原生 Brush。
        //
        //   渐变从屏幕顶端起算，前段被状态栏和标题自然遮住，
        //   剩下的部分才是可见过渡区 —— 不要给它加 statusBarsPadding，
        //   那会把过渡区压到卡片上，反而出现硬边。
        Box(
            Modifier
                .fillMaxWidth()
                .height(FADE_HEIGHT)
                .background(
                    Brush.verticalGradient(
                        listOf(
                            bg,
                            bg.copy(alpha = 0.99f),
                            bg.copy(alpha = 0.92f),
                            bg.copy(alpha = 0.72f),
                            bg.copy(alpha = 0.38f),
                            bg.copy(alpha = 0.12f),
                            Color.Transparent
                        )
                    )
                )
                .zIndex(50f)
        )

        // ③ 标题 + 可选的玻璃分类条
        Column(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .zIndex(100f)
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    // 与「我的」页一致
                    .padding(start = 20.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.weight(1f)) {
                    if (titleContent != null) {
                        titleContent()
                    } else {
                        // 默认标题：单行文字，随滚动收缩
                        val size = titleSizeSp(shrink)
                        Text(
                            title.orEmpty(),
                            fontSize = size.sp,
                            lineHeight = (size * 1.2f).sp,
                            letterSpacing = (-0.5).sp,
                            fontWeight = FontWeight.SemiBold,
                            color = labelColor()
                        )
                    }
                }
                actions()
            }

            if (belowTitle != null) {
                // 不做外框 —— 只让每个按钮自带玻璃（由调用方在按钮上加 glassBar）
                Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
                    belowTitle()
                }
            }
        }
    }
}


/**
 * 玻璃圆形图标按钮
 *
 * 材质与 [GlassPill] **完全一致**（同一组 GlassSpec 参数），只是形状为圆形、
 * 内容是单个图标。用于标题栏右侧这类「只有一个图标」的动作。
 *
 * 按压反馈遵循 iOS skill 的规则：
 *   · 在**按下瞬间**就缩小（不等松手），让界面立刻有回应
 *   · 幅度 0.94 —— 圆形比胶囊小，同样的比例更易感知，但不能超过
 *     0.92 否则显得廉价
 *   · 时长 140ms + 强 ease-out，不用 spring（高频动作不该有回弹）
 */
@Composable
fun GlassCircleButton(
    modifier: Modifier = Modifier,
    size: Dp = 36.dp,
    backdrop: com.kyant.backdrop.backdrops.LayerBackdrop? = null,
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    val dark = isSystemInDarkTheme()
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.94f else 1f,
        animationSpec = tween(140, easing = EaseOutStrong),
        label = "glassCirclePress"
    )

    // 正圆：宽高相等 + 50% 圆角
    val shape = CircleShape

    Box(
        modifier
            .size(size)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .then(
                // 材质与 GlassPill 同一组参数（GlassSpec），只是形状改圆、内容居中
                if (backdrop != null && android.os.Build.VERSION.SDK_INT >= 33) {
                    Modifier
                        .shadow(
                            8.dp, shape,
                            ambientColor = Color.Black.copy(alpha = if (dark) 0.50f else 0.14f),
                            spotColor = Color.Black.copy(alpha = if (dark) 0.45f else 0.11f)
                        )
                        .drawBackdrop(
                            backdrop = backdrop,
                            shape = { shape },
                            effects = {
                                blur(GlassSpec.BLUR)
                                lens(GlassSpec.LENS_HEIGHT, GlassSpec.LENS_AMOUNT, false, false)
                            }
                        )
                        .background(
                            color = if (dark) GlassSpec.TintDark else GlassSpec.TintLight,
                            shape = shape
                        )
                } else {
                    Modifier
                        .shadow(
                            8.dp, shape,
                            ambientColor = Color.Black.copy(alpha = if (dark) 0.50f else 0.14f),
                            spotColor = Color.Black.copy(alpha = if (dark) 0.45f else 0.11f)
                        )
                        .clip(shape)
                        .background(if (dark) GlassSpec.TintDark else GlassSpec.TintLight)
                        .background(
                            Brush.verticalGradient(
                                0f to Color.White.copy(alpha = if (dark) 0.12f else 0.30f),
                                1f to Color.Transparent
                            ),
                            shape = shape
                        )
                }
            )
            // 点击区内缩到圆形本身，不要溢出到方形四角
            .clip(shape)
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick
            ),
        // ★ 关键：内容在正圆里居中。GlassPill 靠 padding 排版，
        //   用在圆形上会把图标推到偏上偏左。
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}

/**
 * 玻璃胶囊按钮（和底栏同视觉）
 *
 * 底栏的 glassBar 需要 hazeState 才能做真实背景模糊，
 * 这里用「多层光学模拟」达到一致的视觉：
 *
 *   ① 顶高光  白 32% → 0（从上到下）
 *   ② 底反光  白 12%（贴底边）
 *   ③ 侧折射  白 20%（左右边缘渐变）
 *   ④ 填充    玻璃色（浅 52% / 深 38%）
 *
 * 视觉上和底栏是同一套材质。
 */
/**
 * 玻璃光学参数（全局唯一来源）
 *
 * 底栏是目前效果最好的参照物，所有玻璃按钮都对齐这组值：
 *   blur 8 / lens(24, 34) / 玻璃色 #FAFAFF 42%
 *
 * 改这里 = 全局所有玻璃一起变。
 */
object GlassSpec {
    const val BLUR = 8f
    const val LENS_HEIGHT = 24f
    const val LENS_AMOUNT = 34f
    /** 玻璃本体色（浅色） */
    val TintLight = Color(0x6BFAFAFF)   // #FAFAFF @ 42%
    /** 玻璃本体色（暗色） */
    val TintDark = Color(0x941C1C1E)    // #1C1C1E @ 58%
}

@Composable
fun GlassPill(
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    backdrop: com.kyant.backdrop.backdrops.LayerBackdrop? = null,
    onClick: () -> Unit = {},
    /** 外部传入时，调用方可自行读取按压/悬停态做反馈 */
    interactionSource: androidx.compose.foundation.interaction.MutableInteractionSource? = null,
    content: @Composable () -> Unit
) {
    val dark = isSystemInDarkTheme()
    val shape = RoundedCornerShape(percent = 50)

    Box(
        modifier
            .then(
                // 有 backdrop：完全复用底栏的材质参数（唯一差异只是尺寸小）
                if (backdrop != null && android.os.Build.VERSION.SDK_INT >= 33) {
                    Modifier
                        .shadow(
                            8.dp, shape,
                            ambientColor = Color.Black.copy(alpha = if (dark) 0.50f else 0.14f),
                            spotColor = Color.Black.copy(alpha = if (dark) 0.45f else 0.11f)
                        )
                        .drawBackdrop(
                            backdrop = backdrop,
                            shape = { shape },
                            effects = {
                                blur(GlassSpec.BLUR)
                                lens(GlassSpec.LENS_HEIGHT, GlassSpec.LENS_AMOUNT, false, false)
                            }
                        )
                        .background(
                            color = when {
                                selected -> if (dark) Color(0xFF0055CC).copy(alpha = 0.90f)
                                else IOSDesign.Blue.copy(alpha = 0.88f)
                                dark -> GlassSpec.TintDark
                                else -> GlassSpec.TintLight
                            },
                            shape = shape
                        )
                } else {
                    // 无 backdrop（首页在 Pager 内，不能自引用采样）：
                    // 用同一组参数的「静态近似」——色调、阴影、边缘都和上面一致
                    Modifier
                        .shadow(
                            8.dp, shape,
                            ambientColor = Color.Black.copy(alpha = if (dark) 0.50f else 0.14f),
                            spotColor = Color.Black.copy(alpha = if (dark) 0.45f else 0.11f)
                        )
                        .clip(shape)
                        .background(
                            color = when {
                                selected -> if (dark) Color(0xFF0055CC).copy(alpha = 0.90f)
                                else IOSDesign.Blue.copy(alpha = 0.88f)
                                dark -> GlassSpec.TintDark
                                else -> GlassSpec.TintLight
                            }
                        )
                        // 底栏那层半透明白 + 模糊的视觉近似：顶部一层很淡的白
                        .background(
                            Brush.verticalGradient(
                                0f to Color.White.copy(alpha = if (dark) 0.12f else 0.30f),
                                0.5f to Color.Transparent
                            )
                        )
                        .border(
                            0.6.dp,
                            Color.White.copy(alpha = if (dark) 0.20f else 0.60f),
                            shape
                        )
                }
            )
            .then(
                if (interactionSource != null) {
                    // 玻璃材质上不要水波纹（会显脏），只要按压缩放
                    Modifier.clickable(
                        interactionSource = interactionSource,
                        indication = null,
                        onClick = onClick
                    )
                } else {
                    Modifier.clickable(onClick = onClick)
                }
            )
            .padding(
                // 圆形按钮：靠 size 撑开，不要额外内边距把图标挤小
                horizontal = if (interactionSource != null) 0.dp else 14.dp,
                vertical = if (interactionSource != null) 0.dp else 7.dp
            )
    ) {
        content()
    }
}


/**
 * 全局 HazeState
 *
 * 玻璃组件（分类按钮、卡片等）需要采样下方内容做真实模糊。
 * 用 CompositionLocal 传递，避免层层传参。
 */
val LocalHazeState = androidx.compose.runtime.staticCompositionLocalOf<dev.chrisbanes.haze.HazeState?> { null }

/**
 * 全局 Backdrop（AGSL 折射采样源）
 *
 * 和 LocalHazeState 一样，用 CompositionLocal 传递，
 * 让分类按钮等小玻璃也能用 liquidGlassReal 做真折射。
 */
val LocalBackdrop = androidx.compose.runtime.staticCompositionLocalOf<com.kyant.backdrop.backdrops.LayerBackdrop?> { null }
