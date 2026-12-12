package com.dlut.idut.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.roundToInt
import androidx.compose.ui.unit.sp
import com.dlut.idut.ui.theme.IOSDesign
import com.dlut.idut.ui.theme.contentCard
import com.dlut.idut.ui.theme.fadingEdgeTop
import com.dlut.idut.ui.theme.layerBackdropReal
import com.dlut.idut.data.Course
import com.dlut.idut.data.CourseStore
import com.dlut.idut.data.HomeRepo
import com.dlut.idut.data.IdutApi
import com.dlut.idut.data.Repo
import kotlinx.coroutines.launch

// ===== 排版常量（统一间距，避免手写魔法数字导致不一致）=====
private val PagePadH = 16.dp      // 页面左右边距
private val CardGapV = 5.dp       // 卡片垂直间距
private val CardGapH = 10.dp      // 卡片水平间距
private val CardPad = 16.dp       // 卡片内边距
private val CardRadius = 20.dp    // 卡片圆角

/**
 * 首页 —— Material Design 3
 *
 * 数据全部来自 i大工 apim 接口（真实值，2026-11-29 已验证）：
 *   玉兰卡余额  /weChat/getPassCard       {"balance":"145.0"}
 *   校园网流量  /weChat/getWlzzList       {"dynamicRemainFlow":"146.32","fee":"0"}
 *   网盘空间    /weChat/getMyCloudInfo    {"quota":"200 GB"}
 *   借书数      /weChat/getBookNumber     {"books":0}
 *   用户信息    /weChat/getMyInfo         {"USER_NAME":"卢意方"}
 *   教学周      /weChat/getLearnweekbyDate {"learnWeek":"13"}
 *
 * 同步时不显示任何 WebView，只在顶部转小圈。
 */
@Composable
fun HomeScreen(
    modifier: Modifier = Modifier,
    onGotoApps: () -> Unit,
    onGotoSchedule: () -> Unit = {},
    onGotoProfile: () -> Unit = {},
    /**
     * 打开网页
     *
     * ★ 统一由 MainScreen 渲染，不在 HomeScreen 内部渲染。
     *   嵌套在 Scaffold + HorizontalPager 里会导致：
     *     · 底栏一直挡住网页底部
     *     · Pager 抢走横向滑动，图书馆 3D 场景的滑动选座失效
     */
    onOpenWeb: (String, String) -> Unit = { _, _ -> },
    /** 打开内置模块（课表/玉兰卡/图书馆等原生页面） */
    onOpenModule: (com.dlut.idut.data.CampusModule) -> Unit = { m ->
        onOpenWeb(m.url, m.name)
    },
    /** 未登录时点「登录」直接跳登录页，省得去「我的」页找 */
    onRequestLogin: () -> Unit = {},
    /** 当前是否已登录（决定是否提示开启免密） */
    loggedIn: Boolean = false,
    /** 编辑态（由 MainScreen 持有，与应用页共享） */
    editing: Boolean = false,
    /** 切换编辑态；同时由 MainScreen 决定是否跳到应用页 */
    onEditChange: (Boolean) -> Unit = {},
    /** 「+」格：去应用页挑选服务 */
    onAddService: () -> Unit = {},
    /** 待更新版本；null 表示已是最新 */
    availableUpdate: com.dlut.idut.data.UpdateChecker.UpdateInfo? = null,
    /** 点「更新」按钮 */
    onUpdate: () -> Unit = {},
    /** 点「忽略」按钮 */
    onDismissUpdate: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // 常用服务：与「全部服务」页共用 HomeShortcutStore
    // 订阅 revision：应用页点 ⊕ 后首页立即刷新，无需重启
    val shortcutRevision by com.dlut.idut.data.HomeShortcutStore
        .revision.collectAsState()
    var shortcutIds by remember(shortcutRevision) {
        mutableStateOf(
            // 老版本可能存了 >8 个，这里立刻截断并落盘，
            // 否则每次启动都要在内存里再截一次，编辑页也可能看到多余项
            run {
                val loaded = com.dlut.idut.data.HomeShortcutStore.load(context)
                val capped = loaded.take(com.dlut.idut.data.HomeShortcutStore.MAX_COUNT)
                if (capped.size != loaded.size) {
                    com.dlut.idut.data.HomeShortcutStore.save(context, capped)
                }
                capped
            }
        )
    }
    // 编辑态由外部持有，与应用页共享同一个开关
    val editingServices = editing

    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current

    // 内置模块 + 用户添加的学校服务，合并成可选全集
    val allModules = remember(shortcutIds) {
        com.dlut.idut.data.ServiceCatalog.modules +
                com.dlut.idut.data.OfficialServiceStore.load(context)
    }
    val shortcuts = remember(shortcutIds, allModules) {
        // 最多 8 个：首页不滚动，第 3 行会被底栏压住。
        // 老数据可能存了更多，这里截断保证版面稳定。
        shortcutIds
            .take(com.dlut.idut.data.HomeShortcutStore.MAX_COUNT)
            .mapNotNull { id -> allModules.firstOrNull { it.id == id } }
    }
    val updateShortcuts: (List<String>) -> Unit = { ids ->
        // 保存时也截断，避免编辑页加进来第 9 个
        val capped = ids.take(com.dlut.idut.data.HomeShortcutStore.MAX_COUNT)
        shortcutIds = capped
        com.dlut.idut.data.HomeShortcutStore.save(context, capped)
    }

    // ★ 使用进程级缓存：切换页面不重复请求，3 分钟内复用
    val cached by com.dlut.idut.data.HomeCache.data.collectAsState()
    var snapshot by remember { mutableStateOf(cached ?: HomeRepo.HomeSnapshot()) }
    var loading by remember { mutableStateOf(false) }
    var todayCourses by remember { mutableStateOf<List<Course>>(emptyList()) }
    var week by remember { mutableIntStateOf(0) }
    // 当前打开的校园网站（非空时显示 WebPageScreen）
    // 玉兰卡原生详情页
    var showCardDetail by remember { mutableStateOf(false) }

    // 今日/明日课程（20:00 后自动切到明日）
    var isEvening by remember { mutableStateOf(false) }
    var allFinished by remember { mutableStateOf(false) }
    // 明天的课程数，用于「今天课上完了」时显示副标题
    var tomorrowCount by remember { mutableIntStateOf(0) }

    fun refreshTodayCourses() {
        val all = CourseStore.load(context)
        val now = java.util.Calendar.getInstance()
        val hour = now.get(java.util.Calendar.HOUR_OF_DAY)
        isEvening = hour >= 20  // 20:00 后显示明日课程

        // 20:00 后取明天，否则取今天
        val today = Repo.todayDayOfWeek()
        val targetDay = if (isEvening) (today % 7) + 1 else today

        val w = week.takeIf { it in 1..30 }
            ?: IdutApi.getSavedWeek(context).takeIf { it in 1..30 }
            ?: Repo.currentWeek(context)
        week = w
        todayCourses = all
            .filter { it.dayOfWeek == targetDay && IdutApi.hasClassInWeek(it, w) }
            .distinctBy { it.startSection }
            .sortedBy { it.startSection }

        // ── allFinished：判断「今天」的课是否都上完了 ──
        //
        //   ⚠️ 关键：isEvening（20:00+）时展示的是**明天**的课程，
        //   不能用今天的时间去判断明天的课有没有上完 ——
        //   22 点时 currentSection=12，明天所有课都会被误判成"已结束"，
        //   导致明明有课却显示「今天没课了」。
        //
        //   正确逻辑：
        //     · isEvening=true（明日课）→ 永远 allFinished=false，课还没开始
        //     · isEvening=false（今日课）→ 按当前节次判断是否都下课
        val currentSection = when {
            hour < 8 -> 0
            hour < 10 -> 2   // 1-2 节
            hour < 12 -> 4   // 3-4 节
            hour < 14 -> 4   // 午休
            hour < 16 -> 6   // 5-6 节
            hour < 18 -> 8   // 7-8 节
            hour < 20 -> 10  // 9-10 节
            else -> 12       // 晚上
        }
        allFinished = !isEvening &&
            todayCourses.isNotEmpty() &&
            todayCourses.all { (it.startSection + it.sectionCount - 1) < currentSection }

        // 计算明天的课程数（用于今天没课/上完时的副标题）
        val tomorrowDay = (today % 7) + 1
        tomorrowCount = all
            .filter { it.dayOfWeek == tomorrowDay && IdutApi.hasClassInWeek(it, w) }
            .distinctBy { it.startSection }
            .size
    }

    suspend fun sync(force: Boolean = false) {
        // 缓存新鲜时不显示 loading，避免闪一下
        val needFetch = force || !com.dlut.idut.data.HomeCache.isFresh()
        if (needFetch) loading = true

        snapshot = com.dlut.idut.data.HomeCache.load(context, force = force)
        week = snapshot.week.takeIf { it in 1..30 }
            ?: IdutApi.getSavedWeek(context).takeIf { it in 1..30 }
            ?: Repo.currentWeek(context)
        refreshTodayCourses()
        loading = false
    }

    // 首次进入：先渲染缓存，缓存不新鲜才后台刷新
    // 打开校园服务网页（交给 MainScreen 渲染，避免被 Pager/底栏干扰）
    fun openWeb(u: String, t: String) {
        onOpenWeb(u, t)
    }

    // 玉兰卡原生详情页
    if (showCardDetail) {
        CardDetailScreen(
            card = snapshot.card,
            userName = snapshot.user?.name ?: "",
            studentId = snapshot.user?.studentId ?: "",
            onBack = { showCardDetail = false },
            onOpenWeb = { u, t -> showCardDetail = false; openWeb(u, t) }
        )
        return
    }

    LaunchedEffect(Unit) {
        cached?.let { snapshot = it }
        refreshTodayCourses()
        sync()
    }

    // ── 用 Column + verticalScroll 而不是 LazyColumn ──
    //
    //   原因：LazyLayout 的子项按索引绘制，zIndex 对它们无效，
    //   编辑态拖起的图标会被下方卡片盖住。
    //   Column 是普通布局，zIndex 正常生效。
    //   首页只有十来个区块，不需要 Lazy 的回收。
    // 常用服务网格的玻璃采样源
    //   只把「网格区域」标记为采样源，按钮留在标题行里自然对齐。
    //   ⚠️ 按钮在 Row（标题行）里，网格在另一个 run 块里 —— 两个独立子树，
    //      所以按钮采样网格的 backdrop 不会成环。
    val gridBackdrop = com.kyant.backdrop.backdrops.rememberLayerBackdrop()

    Column(
        modifier = modifier
            .fillMaxSize()
            // ★ 顺序很重要：先 background 再 statusBarsPadding
            //   反过来背景只铺到状态栏下方，状态栏区域露系统色 → 出现色带
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
    ) {
        // ===== 顶部：姓名 + 日期 + 刷新 =====
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = PagePadH, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    "${greetingPrefix()}，${
                        snapshot.user?.name?.takeIf { it.isNotBlank() } ?: "iDUT"
                    }",
                    style = com.dlut.idut.ui.theme.IOSDesign.LargeTitle,
                    color = com.dlut.idut.ui.theme.labelColor()
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    buildString {
                        append(todayHeaderText())
                        if (week > 0) append(" · 第 ${week} 周")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = com.dlut.idut.ui.theme.secondaryLabelColor()
                )
            }
            // 玻璃圆形刷新按钮
            com.dlut.idut.ui.theme.GlassCircleButton(
                size = 36.dp,
                backdrop = gridBackdrop,
                onClick = { if (!loading) scope.launch { sync(force = true) } }
            ) {
                if (loading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = com.dlut.idut.ui.theme.IOSDesign.Blue
                    )
                } else {
                    Icon(
                        Icons.Filled.Refresh,
                        contentDescription = "刷新",
                        modifier = Modifier.size(17.dp),
                        tint = com.dlut.idut.ui.theme.secondaryLabelColor()
                    )
                }
            }
        }


        // ===== 新版本提示 =====
        //
        // 和下面的错误提示同一套样式（淡色底 + 同色文字 + 胶囊按钮），
        // 保持首页的视觉语言一致。
        if (availableUpdate != null) {
            val dark = androidx.compose.foundation.isSystemInDarkTheme()
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(
                        if (dark) Color(0x330A84FF) else Color(0x140A84FF)
                    )
                    .padding(start = 14.dp, end = 10.dp, top = 10.dp, bottom = 10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Filled.SystemUpdate, null,
                        Modifier.size(15.dp),
                        tint = if (dark) Color(0xFF64B5F6) else Color(0xFF0A84FF)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "新版本 " + availableUpdate.version + " 可用",
                        fontSize = 13.sp,
                        lineHeight = 17.sp,
                        color = if (dark) Color(0xFF9ECBFF) else Color(0xFF0A5FCC),
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "忽略",
                        fontSize = 12.sp,
                        color = if (dark) Color(0xFF9ECBFF).copy(alpha = 0.7f)
                        else Color(0xFF0A5FCC).copy(alpha = 0.7f),
                        modifier = Modifier.clickable { onDismissUpdate() }
                    )
                    Spacer(Modifier.width(10.dp))
                    com.dlut.idut.ui.theme.CapsuleButton(
                        text = "更新",
                        onClick = onUpdate,
                        prominent = true
                    )
                }
            }
        }

        // ===== 错误提示 =====
        //
        // 用 iOS 的「淡色底 + 同色文字 + 胶囊按钮」，
        // 而不是 M3 的 errorContainer（那个红偏暗偏脏）
        if (snapshot.error.isNotBlank()) {
            run {
                val dark = androidx.compose.foundation.isSystemInDarkTheme()
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(
                            if (dark) Color(0x33FF453A) else Color(0x14FF3B30)
                        )
                        .padding(start = 14.dp, end = 10.dp, top = 10.dp, bottom = 10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Filled.Info, null,
                            Modifier.size(15.dp),
                            tint = if (dark) Color(0xFFFF453A) else Color(0xFFFF3B30)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            snapshot.error,
                            fontSize = 13.sp,
                            lineHeight = 17.sp,
                            color = if (dark) Color(0xFFFFB4AB) else Color(0xFFB3261E),
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(8.dp))
                        com.dlut.idut.ui.theme.CapsuleButton(
                            text = "登录",
                            onClick = onRequestLogin,
                            prominent = true
                        )
                    }
                }
            }
        }

        // ===== 今日课程 / 玉兰卡 =====
        run {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = PagePadH, vertical = CardGapV),
                horizontalArrangement = Arrangement.spacedBy(CardGapH)
            ) {
                InfoCard(
                    modifier = Modifier.weight(1f),
                    // 20:00 后显示「明日课程」，00:00 后变回「今日课程」
                    title = if (isEvening) "明日课程" else "今日课程",
                    onClick = onGotoSchedule
                ) {
                    if (todayCourses.isEmpty() || allFinished) {
                        Text(
                            if (week <= 0) "课表未连接"
                            else "无",
                            fontSize = if (week <= 0) 15.sp else 26.sp,
                            fontWeight = if (week <= 0) FontWeight.Medium else FontWeight.SemiBold,
                            color = if (week <= 0) com.dlut.idut.ui.theme.labelColor()
                            else com.dlut.idut.ui.theme.IOSDesign.Blue
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            if (week <= 0) "点此同步"
                            else if (isEvening) "好好休息"
                            else if (tomorrowCount > 0) "明天${tomorrowCount}节"
                            else "明天没课",
                            fontSize = 11.sp,
                            color = com.dlut.idut.ui.theme.secondaryLabelColor()
                        )
                    } else {
                        Text(
                            "${todayCourses.size} 节",
                            fontSize = 26.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = com.dlut.idut.ui.theme.IOSDesign.Blue
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            todayCourses.first().name,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = com.dlut.idut.ui.theme.secondaryLabelColor()
                        )
                    }
                }

                InfoCard(
                    modifier = Modifier.weight(1f),
                    title = "玉兰卡余额",
                    // 直接打开官方玉兰卡页面（原生桥已打通，页面完整可用）
                    onClick = { openWeb(com.dlut.idut.CampusLinks.CARD_WEISHAO, "玉兰卡") }
                ) {
                    val bal = snapshot.card?.balance
                    Text(
                        if (bal != null) "¥${formatMoney(bal)}" else "点击同步",
                        fontSize = if (bal != null) 24.sp else 15.sp,
                        fontWeight = if (bal != null) FontWeight.SemiBold else FontWeight.Medium,
                        color = com.dlut.idut.ui.theme.IOSDesign.Blue
                    )
                    if (bal == null) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            "点击同步",
                            fontSize = 11.sp,
                            color = com.dlut.idut.ui.theme.secondaryLabelColor()
                        )
                    }
                }
            }
        }

        // ===== 校园网流量（环形进度，自设计）=====
        run {
            val netNow = snapshot.net
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = PagePadH, vertical = CardGapV)
                    .clip(RoundedCornerShape(CardRadius))
                    .clickable {
                        openWeb(com.dlut.idut.CampusLinks.NET_FEE, "缴网费")
                    }
                    // 与四个小卡用同一个卡片材质，保证描边/圆角/底色完全一致
                    .contentCard(CardRadius)
            ) {
                Row(
                    Modifier.padding(CardPad),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // 环形进度
                    val remain = netNow?.remainGb?.toDoubleOrNull() ?: 0.0
                    val used = netNow?.usedGb?.toDoubleOrNull() ?: 0.0
                    val total = (remain + used).takeIf { it > 0 } ?: 200.0
                    val ratio = (used / total).toFloat().coerceIn(0f, 1f)

                    Box(
                        Modifier.size(62.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            progress = { ratio },
                            modifier = Modifier.fillMaxSize(),
                            strokeWidth = 5.dp,
                            color = com.dlut.idut.ui.theme.IOSDesign.Blue,
                            trackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                            strokeCap = androidx.compose.ui.graphics.StrokeCap.Round
                        )
                        // 文字在圆环内垂直居中（CircularProgressIndicator 自身有内边距，需手动补偿）
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                            modifier = Modifier.fillMaxSize()
                        ) {
                            Text(
                                if (netNow != null) "${(ratio * 100).toInt()}%"
                                else "--",
                                fontSize = 13.sp,
                                lineHeight = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = com.dlut.idut.ui.theme.IOSDesign.Blue
                            )
                            Text(
                                "已用",
                                fontSize = 8.sp,
                                lineHeight = 10.sp,
                                color = com.dlut.idut.ui.theme.secondaryLabelColor()
                            )
                        }
                    }

                    Spacer(Modifier.width(16.dp))

                    Column(Modifier.weight(1f)) {
                        Text(
                            "校园网流量",
                            fontSize = 12.sp,
                            color = com.dlut.idut.ui.theme.secondaryLabelColor()
                        )
                        Spacer(Modifier.height(6.dp))
                        // 主信息：剩余流量
                        Text(
                            if (netNow != null) "剩余 ${netNow.remainGb} GB" else "点击同步",
                            fontSize = 18.sp,
                            lineHeight = 22.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = com.dlut.idut.ui.theme.labelColor()
                        )
                        if (netNow != null) {
                            Spacer(Modifier.height(5.dp))
                            // 副信息：已用 + 余额（余额必须保留）
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "已用 ${netNow.usedGb} GB",
                                    fontSize = 11.sp,
                                    color = com.dlut.idut.ui.theme.secondaryLabelColor()
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    "·",
                                    fontSize = 11.sp,
                                    color = com.dlut.idut.ui.theme.secondaryLabelColor().copy(alpha = 0.5f)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    "余额 ¥${formatMoney(netNow.fee)}",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = com.dlut.idut.ui.theme.IOSDesign.Blue
                                )
                            }
                        }
                    }
                }
            }
        }

        // ===== 网盘 / 借书 =====
        run {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = PagePadH, vertical = CardGapV),
                horizontalArrangement = Arrangement.spacedBy(CardGapH)
            ) {
                InfoCard(
                    modifier = Modifier.weight(1f),
                    title = "校园网盘",
                    height = 104.dp,
                    onClick = {
                        openWeb(com.dlut.idut.CampusLinks.CLOUD_DISK, "大工云盘")
                    }
                ) {
                    Text(
                        snapshot.cloud?.quota ?: "—",
                        fontSize = 19.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = com.dlut.idut.ui.theme.labelColor()
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        snapshot.cloud?.let { "已用 ${it.used}" } ?: "点击同步",
                        fontSize = 11.sp,
                        color = com.dlut.idut.ui.theme.secondaryLabelColor()
                    )
                }
                InfoCard(
                    modifier = Modifier.weight(1f),
                    title = "借阅图书",
                    height = 104.dp,
                    onClick = {
                        openWeb(com.dlut.idut.CampusLinks.LIB_OPAC, "我的图书馆")
                    }
                ) {
                    Text(
                        "${snapshot.books} 本",
                        fontSize = 19.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = com.dlut.idut.ui.theme.labelColor()
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "在借",
                        fontSize = 11.sp,
                        color = com.dlut.idut.ui.theme.secondaryLabelColor()
                    )
                }
            }
        }

        // ===== 常用服务 =====
        //
        // 交互（无中转列表）：
        //   普通态  → 点图标直接打开
        //   编辑态  → 右上角红减号直接移除；长按图标可拖动排序；显示备注
        //   添加     → 去「应用」页点 ⊕，直接进首页
        run {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = PagePadH, end = PagePadH, top = 18.dp, bottom = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "常用服务",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    if (editingServices) {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "长按拖动排序",
                            fontSize = 11.sp,
                            color = com.dlut.idut.ui.theme.secondaryLabelColor()
                        )
                    }
                }
                com.dlut.idut.ui.theme.CapsuleButton(
                    text = if (editingServices) "完成" else "编辑",
                    backdrop = gridBackdrop,
                    onClick = {
                        haptic.performHapticFeedback(
                            androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress
                        )
                        onEditChange(!editingServices)
                    },
                    prominent = editingServices
                )
            }
        }

        run {
            // 编辑态才多一个「+」格 —— 但满了 8 个就不显示，
            //   否则会排出第 3 行，被底栏压住点不到。
            val maxCount = com.dlut.idut.data.HomeShortcutStore.MAX_COUNT
            val showAddCell = editingServices && shortcuts.size < maxCount
            val cellCount = shortcuts.size + if (showAddCell) 1 else 0
            val rows = (cellCount + 3) / 4

            // ── 常用服务网格：非 Lazy 的 4 列布局 ──
            //
            //   为什么不用 LazyVerticalGrid：
            //     LazyLayout 的子项按索引绘制，zIndex 无效，
            //     编辑态拖起的图标会被相邻格子/下方卡片遮住。
            //   这里用 Column + Row 手排（格子数很少，不需要回收），
            //   拖动的格子靠 zIndex 就能真正浮到最上层。
            //
            //   拖拽排序也是自己实现的：
            //     长按 → 记录起拖索引与位移 → 按位移算出目标格 → 交换列表
            val cellH = CELL_HEIGHT

            // 拖动状态：集中管理（手势在容器上，item 只读这两个值）
            var dragIndex by remember { mutableStateOf<Int?>(null) }
            var dragOffset by remember {
                mutableStateOf(androidx.compose.ui.geometry.Offset.Zero)
            }

            androidx.compose.foundation.layout.BoxWithConstraints(
                // 和页面边距一致（之前没有 padding，格子贴边 → 看起来没对齐）
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = PagePadH)
                    // 标记为折射采样源：上面的「编辑」按钮采样这里
                    .layerBackdropReal(gridBackdrop)
            ) {
            // 真实可用宽度（BoxWithConstraints 的 maxWidth 已扣除 padding）
            val cellW = maxWidth / 4

            Column(
                Modifier
                    .fillMaxWidth()
                    .graphicsLayer { clip = false }
                    .zIndex(if (editingServices) 20f else 0f)
                    // ★ 手势挂在「容器」上，不是每个 item 上。
                    //
                    //   挂在 item 上会「乱飘」：手指跨过格子边界时手势被销毁重建，
                    //   累积位移被打断，视觉上就是图标乱跳。
                    //
                    //   正确做法（参考字节/官方示例）：
                    //     · 手势集中在一个 pointerInput
                    //     · 拖动中只改 graphicsLayer（视觉位置）
                    //     · 松手时才一次性交换列表
                    .pointerInput(editingServices) {
                        if (!editingServices) return@pointerInput

                        val cellWPx = cellW.toPx()
                        val cellHPx = cellH.toPx()

                        detectDragGesturesAfterLongPress(
                            onDragStart = { offset ->
                                // 落点 → 起始格
                                val col = (offset.x / cellWPx).toInt().coerceIn(0, 3)
                                val row = (offset.y / cellHPx).toInt()
                                val idx = row * 4 + col
                                if (idx >= 0 && idx < shortcuts.size) {
                                    dragIndex = idx
                                    dragOffset = androidx.compose.ui.geometry.Offset.Zero
                                    haptic.performHapticFeedback(
                                        androidx.compose.ui.hapticfeedback
                                            .HapticFeedbackType.LongPress
                                    )
                                }
                            },
                            onDragEnd = {
                                dragIndex = null
                                dragOffset = androidx.compose.ui.geometry.Offset.Zero
                            },
                            onDragCancel = {
                                dragIndex = null
                                dragOffset = androidx.compose.ui.geometry.Offset.Zero
                            }
                        ) { change, amount ->
                            change.consume()
                            // 实时交换：拖动时其他图标让位
                            // ⚠️ 不要限制 dragOffset 范围 —— 限制会导致目标格计算错误 → 乱跳
                            dragOffset += amount

                            val from = dragIndex ?: return@detectDragGesturesAfterLongPress
                            val dCol = (dragOffset.x / cellWPx).roundToInt()
                            val dRow = (dragOffset.y / cellHPx).roundToInt()
                            val target = (from + dRow * 4 + dCol)
                                .coerceIn(0, shortcuts.size - 1)

                            if (target != from) {
                                // 交换列表
                                updateShortcuts(
                                    com.dlut.idut.data.HomeShortcutStore
                                        .move(context, from, target)
                                )
                                // ★ 关键：减去「这次移动的位移」，不是总位移
                                //   之前减 total 会导致后续计算错误 → 乱跳
                                val moveCol = (target % 4) - (from % 4)
                                val moveRow = (target / 4) - (from / 4)
                                dragOffset = androidx.compose.ui.geometry.Offset(
                                    dragOffset.x - moveCol * cellWPx,
                                    dragOffset.y - moveRow * cellHPx
                                )
                                dragIndex = target
                                haptic.performHapticFeedback(
                                    androidx.compose.ui.hapticfeedback
                                        .HapticFeedbackType.TextHandleMove
                                )
                            }
                        }
                    }
            ) {
                // 只有编辑态才显示「+」格（平时不显示）
                val total = if (editingServices) shortcuts.size + 1 else shortcuts.size
                val rowCount = (total + 3) / 4

                for (r in 0 until rowCount) {
                    // 左上对齐：固定宽度格子，不用 weight（weight 会让不满一行时居中）
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
                        for (c in 0 until 4) {
                            val idx = r * 4 + c
                            // ★ 关键：超出 total 的格子直接跳过
                            if (idx >= total) continue

                            if (idx < shortcuts.size) {
                                val m = shortcuts[idx]
                                val isDragging = dragIndex == idx

                                Box(
                                    Modifier
                                        .width(cellW)
                                        .height(cellH)
                                        .zIndex(if (isDragging) 100f else 0f)
                                        .graphicsLayer {
                                            // 拖动中的格子跟手偏移，其余归零
                                            if (isDragging) {
                                                translationX = dragOffset.x
                                                translationY = dragOffset.y
                                                scaleX = 1.1f
                                                scaleY = 1.1f
                                            } else {
                                                translationX = 0f
                                                translationY = 0f
                                                scaleX = 1f
                                                scaleY = 1f
                                            }
                                        }
                                ) {
                                    HomeShortcutCell(
                                        module = m,
                                        editing = editingServices,
                                        dragging = isDragging,
                                        modifier = Modifier.fillMaxWidth(),
                                        onClick = { if (!editingServices) onOpenModule(m) },
                                        onRemove = {
                                            updateShortcuts(
                                                com.dlut.idut.data.HomeShortcutStore
                                                    .remove(context, m.id)
                                            )
                                        }
                                    )
                                }
                            } else if (showAddCell && idx == shortcuts.size) {
                                Box(Modifier.width(cellW).height(cellH)) {
                                    AddServiceCell(
                                        modifier = Modifier.fillMaxWidth(),
                                        onClick = onAddService
                                    )
                                }
                            } else {
                                Box(Modifier.width(cellW).height(cellH))
                            }
                        }
                    }
                }
            }
            }   // BoxWithConstraints
        }

        // 底部留白：底栏是悬浮的（约 76dp），内容不能贴到底
        Spacer(Modifier.height(96.dp))
    }
}

@Composable
private fun AddServiceCell(
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        modifier
            .height(CELL_HEIGHT)
            .padding(vertical = 6.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier
                .size(ICON_BOX)
                // 先 clip 再 clickable：涟漪才会是圆角矩形，而不是铺满整格的方块
                .clip(RoundedCornerShape(ICON_BOX_RADIUS))
                .clickable(onClick = onClick)
                .background(com.dlut.idut.ui.theme.fillGray())
                .border(
                    1.dp,
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                    RoundedCornerShape(ICON_BOX_RADIUS)
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Filled.Add, "添加服务",
                Modifier.size(ICON_GLYPH),
                tint = com.dlut.idut.ui.theme.secondaryLabelColor().copy(alpha = 0.7f)
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "添加",
            fontSize = 11.sp,
            maxLines = 1,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            color = com.dlut.idut.ui.theme.secondaryLabelColor().copy(alpha = 0.7f)
        )
    }
}

/**
 * 首页常用服务格子
 *
 * 普通态：点一下直接打开。
 * 编辑态：右上角红减号立即移除；长按拖动即时换位；图标下方显示备注。
 *
 * 图标规格：圆角矩形底座 + 居中偏小的图标，避免图标顶满边框。
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun HomeShortcutCell(
    module: com.dlut.idut.data.CampusModule,
    editing: Boolean,
    dragging: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onRemove: () -> Unit
) {
    Column(
        modifier
            // 必须撑满 cell：LazyGrid 的 item 不定宽会按内容宽度靠左排列，
            // 视觉上就是整行图标偏左、看着"歪"
            .fillMaxWidth()
            .graphicsLayer {
                // 拖起时微微放大，配合阴影形成"抓起"的手感
                val scale = if (dragging) 1.06f else 1f
                scaleX = scale
                scaleY = scale
            }
            .clickable(enabled = !editing) { onClick() }
            .height(CELL_HEIGHT)
            .padding(vertical = 6.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box {
            // 底座：圆角矩形
            //
            // ⚠️ 底色用「显式常量」而不是 fillGray()：
            //   拖动时列表会频繁重排，MaterialTheme 构造的 Color 在
            //   graphicsLayer 变换下可能取到不一致的值 → 底色消失。
            // iOS 的做法：图标底座用「服务主题色的浅调」，不是中性灰。
            //   灰色 #F0F0F3 在白底上几乎看不出边界，显得脏、没层次。
            //   浅调底色既能把图标衬出来，又自带色相辨识度。
            val accent = com.dlut.idut.data.serviceColor(
                module.name,
                androidx.compose.foundation.isSystemInDarkTheme()
            )
            val cellBg = if (dragging) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
            } else if (androidx.compose.foundation.isSystemInDarkTheme()) {
                // 暗色：主题色压暗到很低透明度，叠在深色卡片上有微光感
                accent.copy(alpha = 0.18f)
            } else {
                // 浅色：主题色 12% —— 淡但看得见边界
                accent.copy(alpha = 0.12f)
            }
            Box(
                Modifier
                    .size(ICON_BOX)
                    // 先 background 再 clip：顺序反了图形层可能裁掉填充
                    .background(cellBg, RoundedCornerShape(ICON_BOX_RADIUS))
                    .then(
                        if (dragging) {
                            Modifier.shadow(
                                8.dp,
                                RoundedCornerShape(ICON_BOX_RADIUS),
                                ambientColor = Color.Black.copy(alpha = 0.35f)
                            )
                        } else Modifier
                    ),
                contentAlignment = Alignment.Center
            ) {
                // 图标比方框小一圈，四周留白才不显拥挤
                ModuleIcon(
                    module = module,
                    size = ICON_GLYPH,
                    // 图标本身用服务主题色，和底座同色系（iOS 标志性做法）
                    tint = accent,
                    cornerRadius = 7.dp
                )
            }

            // 编辑态：右上角移除按钮
            if (editing) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 4.dp, y = (-3).dp)
                        .size(18.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.error)
                        .clickable { onRemove() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Filled.Remove, "移除",
                        Modifier.size(12.dp),
                        tint = MaterialTheme.colorScheme.onError
                    )
                }
            }
        }

        Spacer(Modifier.height(5.dp))
        Text(
            module.name,
            fontSize = 11.sp,
            maxLines = 1,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            color = com.dlut.idut.ui.theme.secondaryLabelColor()
        )

        if (editing) {
            Text(
                module.description,
                fontSize = 9.sp,
                lineHeight = 11.sp,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                color = com.dlut.idut.ui.theme.secondaryLabelColor().copy(alpha = 0.5f)
            )
        }
    }
}

/** 图标底座尺寸（圆角矩形） */
private val ICON_BOX = 44.dp
// iOS app icon 圆角 ≈ 边长 × 22.4%（44dp → 10dp）
private val ICON_BOX_RADIUS = 10.dp

/** 图标本体尺寸：比底座小 40%，留足呼吸感 */
private val ICON_GLYPH = 26.dp

/** 格子固定高度：拖动按它换算行偏移 */
private val CELL_HEIGHT = 82.dp

private data class ServiceItem(
    val name: String,
    val icon: ImageVector,
    val color: Color,
    /** 在 App 内跳转（如课表页） */
    val action: (() -> Unit)? = null,
    /** 打开外部网页 */
    val url: String? = null
)

@Composable
private fun InfoCard(
    modifier: Modifier = Modifier,
    title: String,
    height: Dp = 112.dp,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    // iOS 卡片风格（纯白 + 26dp 圆角 + 轻阴影）
    //   注意：不要在外面再包 .clip()，否则 contentCard 内部 shadow 会被裁掉
    Box(
        modifier
            .height(height)
            .contentCard(CardRadius)
            .then(
                if (onClick != null) Modifier.clickable { onClick() } else Modifier
            )
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 15.dp, vertical = 13.dp)
        ) {
            // 标题固定在上方
            Text(
                title,
                fontSize = 12.sp,
                lineHeight = 15.sp,
                color = com.dlut.idut.ui.theme.secondaryLabelColor()
            )
            // 内容区垂直居中，保证不同卡片视觉重心一致
            Column(
                Modifier.weight(1f),
                verticalArrangement = Arrangement.Center
            ) {
                content()
            }
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            label,
            fontSize = 13.sp,
            color = com.dlut.idut.ui.theme.secondaryLabelColor()
        )
        Text(
            value,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = com.dlut.idut.ui.theme.labelColor()
        )
    }
}

/** "145.0" → "145.00" */
private fun formatMoney(v: String): String {
    val d = v.toDoubleOrNull() ?: return v
    return String.format("%.2f", d)
}

/**
 * 按当前时间返回问候语
 *   5-11 上午好   11-13 中午好   13-18 下午好
 *   18-23 晚上好  23-5 夜深了
 */
private fun greetingPrefix(): String {
    val h = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
    return when (h) {
        in 5..10 -> "上午好"
        in 11..12 -> "中午好"
        in 13..17 -> "下午好"
        in 18..22 -> "晚上好"
        else -> "夜深了"
    }
}

/** "11月29日 星期日" */
private fun todayHeaderText(): String {
    val c = java.util.Calendar.getInstance()
    val m = c.get(java.util.Calendar.MONTH) + 1
    val d = c.get(java.util.Calendar.DAY_OF_MONTH)
    val names = listOf("日", "一", "二", "三", "四", "五", "六")
    val w = names[c.get(java.util.Calendar.DAY_OF_WEEK) - 1]
    return "${m}月${d}日 星期$w"
}
