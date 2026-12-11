package com.dlut.idut.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DirectionsRun
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dlut.idut.ui.theme.IOSDesign
import com.dlut.idut.ui.theme.contentCard
import com.dlut.idut.ui.theme.labelColor
import com.dlut.idut.ui.theme.secondaryLabelColor
import com.dlut.idut.ui.theme.tertiaryLabelColor

/**
 * 连接体育平台时的加载遮罩
 *
 * ─────────── 为什么要有 ───────────
 *   原来只有一条 1dp 的进度条 + 底部一行小字，用户不知道
 *   「卡住了」还是「在等」，尤其校外走 WebVPN 时会有好几秒空白。
 *
 * ─────────── 设计 ───────────
 *   · 跑者图标：呼吸缩放 + 左右轻微浮动，给出「正在进行」的直觉
 *   · 三颗弹跳点：明确表示在等
 *   · 进度条 + 百分比：给出确定的进度感
 *   · 文案分两行：主状态（发生什么）+ 辅助（要不要等）
 */
@Composable
fun SportsLoadingOverlay(
    title: String,
    progress: Float,
    modifier: Modifier = Modifier
) {
    // 呼吸缩放
    val infinite = rememberInfiniteTransition(label = "pulse")
    val pulse by infinite.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulseScale"
    )
    // 三点的相位
    val phase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 3f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "dots"
    )

    Box(
        modifier
            .fillMaxSize()
            // 用「暗化」而不是「白化」：白色卡片放在白色蒙层上会完全看不见边界
            .background(
                if (androidx.compose.foundation.isSystemInDarkTheme())
                    Color(0xB3000000) else Color(0x52000000)
            ),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier
                .width(290.dp)
                .contentCard(26.dp)
                .padding(horizontal = 22.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // 跑者图标
            Box(
                Modifier
                    .size(64.dp)
                    .scale(pulse)
                    .clip(CircleShape)
                    .background(IOSDesign.Blue.copy(alpha = 0.10f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Filled.DirectionsRun, null,
                    Modifier.size(30.dp),
                    tint = IOSDesign.Blue
                )
            }

            Spacer(Modifier.height(16.dp))

            Text(
                title,
                style = IOSDesign.Headline,
                color = labelColor(),
                textAlign = TextAlign.Center
            )

            Spacer(Modifier.height(6.dp))

            Text(
                "请保持网络连接，不要关闭本页",
                style = IOSDesign.Footnote,
                color = secondaryLabelColor(),
                textAlign = TextAlign.Center,
                lineHeight = 18.sp
            )

            Spacer(Modifier.height(18.dp))

            // 自己的圆角进度条（不用 M3 的 1dp 细条）
            val safeProgress = progress.coerceIn(0f, 1f)
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(CircleShape)
                    .background(IOSDesign.Blue.copy(alpha = 0.14f))
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(safeProgress.coerceAtLeast(0.04f))
                        .height(6.dp)
                        .clip(CircleShape)
                        .background(IOSDesign.Blue)
                )
            }

            Spacer(Modifier.height(8.dp))

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                // 三颗弹跳点
                Row(verticalAlignment = Alignment.CenterVertically) {
                    repeat(3) { i ->
                        val d = ((phase - i).coerceIn(0f, 1f))
                        val lift = (1f - d) * -4f
                        Box(
                            Modifier
                                .padding(end = 4.dp)
                                .offset(y = lift.dp)
                                .size(5.dp)
                                .clip(CircleShape)
                                .background(IOSDesign.Blue.copy(alpha = 0.35f + 0.5f * (1f - d)))
                        )
                    }
                }
                Text(
                    "${(safeProgress * 100).toInt()}%",
                    style = IOSDesign.Caption2,
                    color = tertiaryLabelColor()
                )
            }
        }
    }
}

/**
 * 把内部技术文案翻译成用户能看懂的话。
 *
 * 原状态串都是面向调试写的（"正在切换校园网关"这种），
 * 用户看了只会更困惑。
 */
fun friendlySportsStep(raw: String): String = when {
    raw.contains("入口") -> "正在获取平台入口地址"
    raw.contains("网关") || raw.contains("直连") -> "校内直连不通，正在切换网络通道"
    raw.contains("读取平台信息") -> "正在读取你的跑步记录"
    raw.contains("进入") -> "正在进入体育平台"
    raw.contains("登录") -> "正在等待平台完成登录"
    raw.contains("抓取") || raw.contains("刷新") -> "正在更新登录状态"
    raw.contains("打开") -> "正在打开体育平台"
    else -> raw
}

/**
 * 遮罩主标题
 *
 * 用户看的是「整件事在干嘛」，不是内部阶段名。
 * 所以统一说「正在连接并加载数据」，只有确实需要人介入时才换说法。
 */
fun sportsLoadingTitle(raw: String): String = when {
    // 这些情况确实卡在等人操作
    raw.contains("请先完成") || raw.contains("请完成") -> "需要你登录一次"
    raw.contains("手动进入") -> "请在页面上进入「健身长跑」"
    raw.contains("失败") || raw.contains("过期") || raw.contains("打不开") -> "连接失败"
    // 其余一律是自动流程，不要细分
    else -> "正在连接并加载数据"
}
