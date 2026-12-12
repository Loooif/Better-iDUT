package com.dlut.idut.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DirectionsRun
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dlut.idut.sports.CampusRunMonitor
import com.dlut.idut.sports.CampusRunSession
import com.dlut.idut.sports.CampusRunSnapshot
import com.dlut.idut.sports.SportsRepository
import com.dlut.idut.sports.SportsSessionMissingException
import com.dlut.idut.sports.SportsSessionStore
import com.dlut.idut.sports.SportsWebActivity
import com.dlut.idut.ui.theme.CapsuleButton
import com.dlut.idut.ui.theme.IOSDesign
import com.dlut.idut.ui.theme.contentCard
import com.dlut.idut.ui.theme.labelColor
import androidx.compose.foundation.clickable
import com.dlut.idut.ui.theme.layerBackdropReal
import com.dlut.idut.ui.theme.pageBackground
import com.dlut.idut.ui.theme.secondaryLabelColor
import com.dlut.idut.ui.theme.tertiaryLabelColor
import kotlinx.coroutines.delay

/**
 * 校园跑
 *
 * 数据来自智慧体育平台的 findExeRule / findExtExercise。
 * 平台没开放登录接口，首次使用要走一次 WebView 登录拿 token。
 *
 * ─────────── 视觉 ───────────
 *   和首页同一套语言：30sp 大标题 / 纯白卡片 / 26dp 圆角 / 玻璃按钮
 *
 * ─────────── 倒计时 ───────────
 *   本地自己走秒（deadline 模型），不等接口。
 *   每次拉数成功就重设 deadline —— 与后台通知里的 chronometer 同一套逻辑，
 *   所以页面和流体云永远同步。
 */
@Composable
fun CampusRunScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current

    var snapshot by remember { mutableStateOf<CampusRunSnapshot?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var connected by remember { mutableStateOf(SportsSessionStore.get(context) != null) }
    var monitoring by remember { mutableStateOf(SportsSessionStore.isMonitoring(context)) }
    var reloadKey by remember { mutableIntStateOf(0) }

    /**
     * 玻璃按钮的折射采样源
     *
     * 必须是一个**不随内容滚动的固定层**：把它标记在可滚动的 Column 上
     * 会让 hwui 陷入渲染递归（实测直接崩溃）。
     */
    val pillBackdrop = com.kyant.backdrop.backdrops.rememberLayerBackdrop()


    // ── 自动连接 ──
    //   进入页面就自检：没连过 / 登录过期 → 自动拉起登录页，不用手动点。
    //   只尝试一次，避免用户在登录页按返回后又被反复弹出来。
    var autoConnectTried by remember { mutableStateOf(false) }
    var needAutoConnect by remember { mutableStateOf(false) }

    val connectLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) { result ->
        // 登录页返回：不论成功与否都重新读一次（成功会拿到新 session）
        connected = SportsSessionStore.get(context) != null
        reloadKey++
    }

    LaunchedEffect(needAutoConnect) {
        if (needAutoConnect && !autoConnectTried) {
            autoConnectTried = true
            needAutoConnect = false
            connectLauncher.launch(SportsWebActivity.intent(context))
        }
    }

    // ── 本地倒计时 ──
    //   deadline 用 elapsedRealtime（不受用户改系统时间影响）
    var deadlineMs by remember { mutableStateOf(0L) }
    var localCountdown by remember { mutableStateOf<Int?>(null) }

    // ── 50 分钟总时限倒计时 ──
    //   起跑时刻由平台「已跑时长」倒推，所以每次取数都能重新校准，
    //   拿到的 totalLimitLeftSeconds 直接换算成 elapsedRealtime 截止点。
    var totalLimitDeadline by remember { mutableStateOf(0L) }
    var localTotalLimit by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(totalLimitDeadline) {
        if (totalLimitDeadline <= 0L) {
            localTotalLimit = null
            return@LaunchedEffect
        }
        while (true) {
            val left = ((totalLimitDeadline - android.os.SystemClock.elapsedRealtime()) / 1000L)
                .toInt().coerceAtLeast(0)
            localTotalLimit = left
            if (left <= 0) break
            delay(500)
        }
    }

    LaunchedEffect(deadlineMs) {
        if (deadlineMs <= 0L) {
            localCountdown = null
            return@LaunchedEffect
        }
        while (true) {
            val left = ((deadlineMs - android.os.SystemClock.elapsedRealtime()) / 1000L)
                .toInt().coerceAtLeast(0)
            localCountdown = left
            if (left <= 0) break
            delay(500)
        }
    }

    // ── 页面常驻轮询 ──
    //   之前只在 connected / reloadKey 变化时加载，导致页面打开后数据是「冻结」的，
    //   要退出重进才更新。这里加一个 5 秒循环，与后台监测同频。
    LaunchedEffect(connected) {
        if (!connected) return@LaunchedEffect
        while (true) {
            delay(5_000)
            reloadKey++
        }
    }

    LaunchedEffect(connected, reloadKey) {
        if (!connected) {
            snapshot = null
            deadlineMs = 0L
            // 本地没有 session → 进来就自动连，省掉手动点那一下
            if (!autoConnectTried) needAutoConnect = true
            return@LaunchedEffect
        }
        loading = true
        error = null
        runCatching { SportsRepository.load(context) }
            .onSuccess { s ->
                snapshot = s
                error = null   // 成功就清掉旧错误（并发加载时可能残留）
                // 每次拿到新数据就校正本地倒计时
                deadlineMs = s.countdownSeconds
                    ?.takeIf { it > 0 }
                    ?.let { android.os.SystemClock.elapsedRealtime() + it * 1000L }
                    ?: 0L

                // 50 分钟总时限：用本地锚点（CampusRunSession），不用平台字段
                //   平台字段会随打卡点重置，实测导致「开跑就剩 30 分钟」的错误
                if (s.isRunning) {
                    com.dlut.idut.sports.CampusRunSession.markStarted(context, s.period)
                    totalLimitDeadline = com.dlut.idut.sports.CampusRunSession.limitLeftSeconds(context)
                        ?.takeIf { it > 0 }
                        ?.let { android.os.SystemClock.elapsedRealtime() + it * 1000L }
                        ?: 0L
                } else {
                    totalLimitDeadline = 0L
                }

                // ── 监测开关的自动决策 ──
                //
                //   规则（用户定义）：
                //     · 今天已打卡        → 不监测（每天只能打一次）
                //     · 不在打卡时段      → 不监测
                //     · 未打卡且在时段内  → 自动开启监测 + 显示流体云「未起跑」
                //   起跑后由 Monitor 自己维持；未起跑超过 5 分钟由 InWindowTimer 自动收掉。
                val shouldMonitor = !s.checkedInToday && s.inCheckInWindow
                // ⚠️ 不能只判断 monitoring 标志 —— 服务可能已被系统杀掉，
                //   但偏好里的 monitoring 仍是 true，于是永远不会重新启动。
                //   这里改为「该监测就确保服务在跑」，start 本身是幂等的。
                if (shouldMonitor) {
                    SportsSessionStore.setMonitoring(context, true)
                    CampusRunMonitor.start(context)
                    monitoring = true
                } else if (!shouldMonitor && monitoring) {
                    // 已打卡 / 不在时段：收掉流体云
                    SportsSessionStore.setMonitoring(context, false)
                    CampusRunMonitor.stop(context)
                    monitoring = false
                }
            }
            .onFailure { e ->
                // 已经有数据时不要用错误盖掉它（旧请求失败不该顶掉新数据）
                if (snapshot == null) {
                    error = when (e) {
                        is SportsSessionMissingException -> "还没连接体育平台"
                        is com.dlut.idut.sports.SportsAuthExpiredException -> "登录已过期，请重新连接"
                        is com.dlut.idut.sports.SportsNetworkException -> "网络不太稳定，稍后自动重试"
                        is com.dlut.idut.sports.SportsServerException -> "体育平台暂时无响应，稍后再试"
                        else -> "读取失败，稍后再试"
                    }
                }
                if (e is SportsSessionMissingException) connected = false
                // 登录失效 / 没连过 → 触发自动重连（每次进入页面只尝试一次）
                if (e is com.dlut.idut.sports.SportsAuthExpiredException ||
                    e is SportsSessionMissingException
                ) {
                    needAutoConnect = true
                }
            }
        loading = false
    }

    // 从体育平台登录页返回时自动刷新
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val resumeObserver = remember(lifecycleOwner) {
        androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                val now = SportsSessionStore.get(context) != null
                if (now != connected) connected = now
                if (now) reloadKey++
            }
        }
    }
    DisposableEffect(lifecycleOwner, resumeObserver) {
        lifecycleOwner.lifecycle.addObserver(resumeObserver)
        onDispose { lifecycleOwner.lifecycle.removeObserver(resumeObserver) }
    }

    Box(modifier.fillMaxSize()) {
    // 固定背景层：既是页面底色，也是玻璃按钮的采样源
    Box(
        Modifier
            .matchParentSize()
            .background(pageBackground())
            .layerBackdropReal(pillBackdrop)
    )

    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
    ) {
        // ===== 大标题 =====
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
            Text("校园跑", style = IOSDesign.LargeTitle, color = labelColor())
            Spacer(Modifier.height(3.dp))
            Text(
                when {
                    loading -> "正在同步…"
                    autoConnectTried && !connected -> "连接失败，请点下方「连接体育平台」重试"
                    !connected -> "正在自动连接体育平台…"
                    else -> "已连接体育平台"
                },
                style = IOSDesign.Footnote,
                color = secondaryLabelColor()
            )
        }

        // ===== 主状态卡 =====
        RunOverviewCard(
            snapshot = snapshot,
            loading = loading,
            error = error,
            connected = connected,
            countdown = localCountdown,
            totalLimit = localTotalLimit,
            modifier = Modifier.padding(horizontal = 16.dp)
        )

        Spacer(Modifier.height(12.dp))

        // ===== 本学期完成次数 =====
        val done = snapshot?.completedCount
        if (done != null) {
            SemesterCard(
                done = done,
                target = snapshot?.targetCount ?: 30,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
            Spacer(Modifier.height(12.dp))
        }

        // ===== 后台监控 =====
        MonitorCard(
            monitoring = monitoring,
            enabled = connected,
            onToggle = { on ->
                monitoring = on
                SportsSessionStore.setMonitoring(context, on)
                if (on) CampusRunMonitor.start(context) else CampusRunMonitor.stop(context)
            },
            modifier = Modifier.padding(horizontal = 16.dp)
        )

        Spacer(Modifier.height(14.dp))

        // ===== 操作按钮 =====
        Row(
            Modifier.padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // 全局统一的玻璃胶囊（与首页「编辑」按钮同一材质）
            // 按内容自适应宽度，整体靠左；不拉伸，避免过长的胶囊
            CapsuleButton(
                text = if (loading) "刷新中…" else "刷新状态",
                onClick = { if (!loading) reloadKey++ },
                backdrop = pillBackdrop
            )
            CapsuleButton(
                text = if (connected) "重新连接" else "连接体育平台",
                onClick = { context.startActivity(SportsWebActivity.intent(context)) },
                backdrop = pillBackdrop
            )
        }

        Spacer(Modifier.height(16.dp))

        Text(
            "登录过期时，点「重新连接」重新登录即可。\n" +
                    "开启后台监控后，每 5 秒同步一次平台状态。\n" +
                    "状态栏会实时显示里程与 50 分钟时限。",
            style = IOSDesign.Caption1,
            lineHeight = 18.sp,
            color = tertiaryLabelColor(),
            modifier = Modifier.padding(horizontal = 16.dp)
        )

        Spacer(Modifier.height(120.dp))
    }
    }
}

// ───────────────────────────── 主卡 ─────────────────────────────

@Composable
private fun RunOverviewCard(
    snapshot: CampusRunSnapshot?,
    loading: Boolean,
    error: String?,
    connected: Boolean,
    countdown: Int?,
    totalLimit: Int?,
    modifier: Modifier = Modifier
) {
    // 没有快照时不要编一个假目标（之前写死 2000，读取失败会显示「— / 2000 米」误导用户）
    val goal = snapshot?.goalMeters?.coerceAtLeast(1)
    val done = snapshot?.distanceMeters?.coerceIn(0, goal ?: 1) ?: 0
    val animated by animateFloatAsState(
        targetValue = if (goal != null) (done.toFloat() / goal).coerceIn(0f, 1f) else 0f,
        animationSpec = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessLow),
        label = "runProgress"
    )

    // 页面强调色统一品牌蓝（iOS 系统蓝），与 App 其他页面一致
    val accent = IOSDesign.Blue

    Column(
        modifier
            .fillMaxWidth()
            .contentCard(26.dp)
            .padding(18.dp)
    ) {
        // 顶部：左边是「时段」（早操/晚操），右边是状态
        //
        //   时段与状态必须来自同一条记录，否则会出现
        //   「已结束·未通过」配「晚操」这种自相矛盾的组合。
        //   Repository 已改成按时段取记录，这里只负责排版。
        val statusText = when {
            error != null -> "读取失败"
            snapshot == null -> if (loading) "读取中" else "暂无数据"
            snapshot.isRunning -> "正在跑步"
            snapshot.checkedInToday -> "今日已打卡"
            snapshot.isCompleted -> "已跑完"
            !snapshot.hasTask -> "今日无任务"
            else -> snapshot.statusLabel.ifBlank { "未起跑" }
        }
        val statusColor = when {
            error != null -> Color(0xFFFF3B30)
            snapshot?.isRunning == true -> IOSDesign.Blue
            snapshot?.isCompleted == true -> Color(0xFF34C759)
            else -> secondaryLabelColor()
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                snapshot?.period?.takeIf { it.isNotBlank() } ?: "校园跑",
                style = IOSDesign.Headline,
                color = labelColor()
            )
            Spacer(Modifier.width(8.dp))
            if (loading) {
                CircularProgressIndicator(
                    Modifier.size(11.dp),
                    strokeWidth = 1.5.dp,
                    color = secondaryLabelColor()
                )
            }
            Spacer(Modifier.weight(1f))
            Text(
                statusText,
                style = IOSDesign.Footnote,
                fontWeight = FontWeight.Medium,
                color = statusColor
            )
        }

        Spacer(Modifier.height(14.dp))

        // 距离大字（无数据时显示占位符，不要拿 0 冒充真实数据）
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                if (snapshot == null) "—" else "$done",
                fontSize = 46.sp,
                lineHeight = 50.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-1.5).sp,
                color = if (snapshot == null) tertiaryLabelColor() else labelColor()
            )
            // 没有目标就不显示后缀，宁可不写也不要编一个数
            if (goal != null) {
                Text(
                    " / $goal 米",
                    style = IOSDesign.Subhead,
                    color = secondaryLabelColor(),
                    modifier = Modifier.padding(bottom = 8.dp, start = 4.dp)
                )
            }
        }

        // 没有数据时不画进度条 —— 空进度条比没有更让人困惑
        if (snapshot != null && goal != null) {
            Spacer(Modifier.height(10.dp))

            Box(
                Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(CircleShape)
                    .background(accent.copy(alpha = 0.15f))
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(animated)
                        .height(8.dp)
                        .clip(CircleShape)
                        .background(accent)
                )
            }

            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    "还差 ${(goal - done).coerceAtLeast(0)} 米",
                    style = IOSDesign.Caption1,
                    color = secondaryLabelColor()
                )
                Text(
                    "${(animated * 100).toInt()}%",
                    style = IOSDesign.Caption1,
                    color = secondaryLabelColor()
                )
            }
        } else {
            Spacer(Modifier.height(8.dp))
            Text(
                when {
                    loading -> "正在从体育平台读取数据…"
                    !connected -> "连接后可查看今日跑步进度"
                    error != null -> "点下方「刷新状态」重试"
                    else -> "暂无跑步记录"
                },
                style = IOSDesign.Caption1,
                color = secondaryLabelColor()
            )
        }

        // 打卡倒计时
        if (countdown != null && countdown > 0) {
            Spacer(Modifier.height(14.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(accent.copy(alpha = 0.08f))
                    .padding(horizontal = 14.dp, vertical = 11.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "距下个打卡点",
                            style = IOSDesign.Caption2,
                            color = secondaryLabelColor()
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            formatMmss(countdown),
                            fontSize = 26.sp,
                            lineHeight = 30.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = (-0.6).sp,
                            color = accent
                        )
                    }
                    Box(
                        Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(accent.copy(alpha = 0.12f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Filled.DirectionsRun, null,
                            Modifier.size(18.dp), tint = accent
                        )
                    }
                }
            }
        }

        // 50 分钟总时限 —— 超时不计成绩，必须显眼
        if (totalLimit != null && totalLimit > 0) {
            val urgent = totalLimit <= 10 * 60   // 最后 10 分钟转为警示色
            val limitColor = if (urgent) Color(0xFFFF9500) else accent

            Spacer(Modifier.height(10.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(limitColor.copy(alpha = 0.08f))
                    .padding(horizontal = 14.dp, vertical = 11.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "距 50 分钟时限",
                            style = IOSDesign.Caption2,
                            color = secondaryLabelColor()
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            formatMmss(totalLimit),
                            fontSize = 26.sp,
                            lineHeight = 30.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = (-0.6).sp,
                            color = limitColor
                        )
                    }
                    Box(
                        Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(limitColor.copy(alpha = 0.12f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Filled.Timer, null,
                            Modifier.size(18.dp), tint = limitColor
                        )
                    }
                }
            }
        }

        // 只有「可操作」的错误才占一行（登录过期 / 未连接）；
        // 一般网络失败上文已有提示，不必重复
        error?.takeIf { it.contains("登录") || it.contains("连接") }?.let {
            Spacer(Modifier.height(10.dp))
            Text(it, style = IOSDesign.Caption1, color = Color(0xFFFF3B30))
        }

        if (!connected) {
            Spacer(Modifier.height(12.dp))
            Text(
                "点下方「连接体育平台」，登录一次即可自动保存登录态。",
                style = IOSDesign.Caption1,
                color = secondaryLabelColor()
            )
        }
    }
}

// ───────────────────────────── 学期进度 ─────────────────────────────

@Composable
private fun SemesterCard(done: Int, target: Int, modifier: Modifier = Modifier) {
    val safeTarget = target.coerceAtLeast(1)
    val animated by animateFloatAsState(
        targetValue = (done.toFloat() / safeTarget).coerceIn(0f, 1f),
        animationSpec = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessLow),
        label = "semesterProgress"
    )
    Column(
        modifier
            .fillMaxWidth()
            .contentCard(20.dp)
            .padding(16.dp)
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("本学期完成", style = IOSDesign.Caption1, color = secondaryLabelColor())
            Text(
                "$done / $safeTarget 次",
                style = IOSDesign.Caption1,
                fontWeight = FontWeight.SemiBold,
                color = labelColor()
            )
        }
        Spacer(Modifier.height(9.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(CircleShape)
                .background(IOSDesign.Blue.copy(alpha = 0.15f))
        ) {
            Box(
                Modifier
                    .fillMaxWidth(animated)
                    .height(6.dp)
                    .clip(CircleShape)
                    .background(IOSDesign.Blue)
            )
        }
    }
}

// ───────────────────────────── 监控开关 ─────────────────────────────

@Composable
private fun MonitorCard(
    monitoring: Boolean,
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier
            .fillMaxWidth()
            .contentCard(20.dp)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                "后台实时监控",
                style = IOSDesign.Subhead,
                fontWeight = FontWeight.SemiBold,
                color = labelColor()
            )
            Spacer(Modifier.height(2.dp))
            Text(
                "跑步时在状态栏显示距离与打卡倒计时",
                style = IOSDesign.Caption2,
                color = secondaryLabelColor()
            )
        }
        Spacer(Modifier.width(10.dp))
        Switch(
            checked = monitoring,
            enabled = enabled,
            onCheckedChange = onToggle,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = IOSDesign.Blue
            )
        )
    }
}

private fun formatMmss(sec: Int): String {
    val s = sec.coerceAtLeast(0)
    return if (s >= 3600) {
        "%d:%02d:%02d".format(s / 3600, (s % 3600) / 60, s % 60)
    } else {
        "%02d:%02d".format(s / 60, s % 60)
    }
}
