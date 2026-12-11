package com.dlut.idut.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import com.dlut.idut.ui.theme.layerBackdropReal
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Today
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dlut.idut.data.Course
import com.dlut.idut.data.CourseColors
import com.dlut.idut.data.CourseStore
import com.dlut.idut.data.Repo
import kotlinx.coroutines.launch

private const val SECTION_COUNT = 12
private const val TOTAL_WEEKS = 20
private val DayNames = listOf("一", "二", "三", "四", "五", "六", "日")

/**
 * 计算第 week 周、星期 dayOfWeek 对应的日期，格式 M/d
 *
 * 基准：2026-2027 学年第一学期第 1 周从 2026-08-31（周一）开始。
 * 如需精确，可由接口返回的期末校准，这里用固定基准已足够。
 */
/**
 * 计算拖动时的实时位移
 *
 * 在第一周往右拖 或 最后一周往左拖时，位移减半（模拟边界阻尼）。
 */
private fun currentWeekExceed(week: Int, dx: Float, screenWidth: Float): Float {
    val atStart = week <= 1 && dx > 0
    val atEnd = week >= TOTAL_WEEKS && dx < 0
    return if (atStart || atEnd) dx * 0.3f else dx.coerceIn(-screenWidth, screenWidth)
}

private fun weekDateText(week: Int, dayOfWeek: Int): String {
    return runCatching {
        val cal = java.util.Calendar.getInstance().apply {
            set(2026, java.util.Calendar.AUGUST, 31, 12, 0, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }
        cal.add(java.util.Calendar.DAY_OF_MONTH, (week - 1) * 7 + (dayOfWeek - 1))
        val m = cal.get(java.util.Calendar.MONTH) + 1
        val d = cal.get(java.util.Calendar.DAY_OF_MONTH)
        "$m/$d"
    }.getOrDefault("")
}

private val BrandBlue = Color(0xFF1F4E8C)
private val RowHeight = 56.dp
private val TimeColWidth = 40.dp

/**
 * 压缩教室名，方便在窄格里显示
 *
 *   "综合教学2号楼 B305"  → "教2 B305"
 *   "建筑艺术馆 312"      → "建艺 312"
 *   "体育*羽毛球馆"       → "羽毛球馆"
 *
 * 完整名称仍在点开课程详情时显示。
 */
private fun shortLocation(raw: String): String {
    var t = raw.trim()
    if (t.isBlank()) return t

    // 常见前缀缩写
    val map = listOf(
        "综合教学1号楼" to "教1",
        "综合教学2号楼" to "教2",
        "综合教学3号楼" to "教3",
        "综合教学楼1号" to "教1",
        "综合教学楼2号" to "教2",
        "综合教学楼3号" to "教3",
        "建筑艺术馆" to "建艺",
        "工程训练中心车间" to "工训",
        "工程训练中心" to "工训",
        "体育*" to "",
        "体育*" to ""
    )
    map.forEach { (k, v) -> t = t.replace(k, v) }

    return t.trim()
}

/**
 * 各节次上课时间
 *
 * 用于左侧时间列显示，让用户不看时钟也知道几点上什么课。
 */
private val SectionTimes = listOf(
    "08:00", "08:50", "10:05", "10:55",
    "13:30", "14:20", "15:35", "16:25",
    "18:00", "18:50", "19:40", "20:30"
)
private val DayColWidth = 46.dp

@Composable
fun ScheduleScreen(modifier: Modifier = Modifier) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var courses by remember { mutableStateOf<List<Course>>(emptyList()) }
    // 优先用接口返回的真实周次，拿不到才用本地推算
    var week by remember {
        val saved = com.dlut.idut.data.IdutApi.getSavedWeek(context)
        mutableIntStateOf(if (saved in 1..30) saved else Repo.currentWeek(context))
    }
    // 真实本周（接口返回的），用于判断"本周"标记和"今天"高亮
    var realWeek by remember {
        val saved = com.dlut.idut.data.IdutApi.getSavedWeek(context)
        mutableIntStateOf(if (saved in 1..30) saved else Repo.currentWeek(context))
    }
    var showSync by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val vScroll = rememberScrollState()
    val hScroll = rememberScrollState()

    // 左右滑动切换周次
    val swipeThreshold = 80f
    val density = androidx.compose.ui.platform.LocalDensity.current
    val thresholdPx = with(density) { swipeThreshold.dp.toPx() }

    var loading by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf("") }
    var needsLogin by remember { mutableStateOf(false) }

    // 从 i大工 接口拉课表（后台静默，不需要打开网页）
    suspend fun refresh() {
        loading = true
        errorMsg = ""
        needsLogin = false

        if (com.dlut.idut.data.IdutApi.getToken(context).isBlank()) {
            loading = false
            needsLogin = true
            courses = CourseStore.load(context)
            return
        }

        val w = com.dlut.idut.data.IdutApi.fetchWeek(context)
        if (w == null) {
            loading = false
            errorMsg = "获取教学周失败，token 可能已过期"
            courses = CourseStore.load(context)
            return
        }

        val arr = com.dlut.idut.data.IdutApi.fetchCourses(context, w)
        if (arr == null) {
            loading = false
            errorMsg = "获取课表失败"
            courses = CourseStore.load(context)
            return
        }

        val list = com.dlut.idut.data.IdutApi.parseCourses(
            arr, w.schoolYear, w.semester
        )
        CourseStore.save(context, list)
        courses = list
        if (w.learnWeek in 1..20) {
            realWeek = w.learnWeek
            week = w.learnWeek
        }
        loading = false
    }

    LaunchedEffect(Unit) {
        courses = CourseStore.load(context)
        refresh()
    }

    // 同步页（备用：仅当接口不可用时用网页抓）
    if (showSync) {
        CourseSyncScreen(
            onDone = {
                showSync = false
                courses = CourseStore.load(context)
            },
            onCancel = { showSync = false }
        )
        return
    }

    val grid = remember(courses, week) {
        // grid[day][section] = course（只放当前周有课的）
        val m = HashMap<Int, MutableMap<Int, Course>>()
        val filtered = courses.filter { com.dlut.idut.data.IdutApi.hasClassInWeek(it, week) }
        android.util.Log.i(
            "IDUT_SCHED",
            "grid 构建: 全部=${courses.size} 第${week}周=${filtered.size}"
        )
        filtered.forEach { c ->
                for (s in c.startSection until c.startSection + c.sectionCount) {
                    m.getOrPut(c.dayOfWeek) { HashMap() }[s] = c
                }
            }
        m
    }

    // 课表内容的玻璃采样源（给「回到本周」按钮做真折射）
    //   标题栏按钮在上方、Pager 在下方 —— 两者是 Column 的兄弟子树，
    //   所以按钮采样 Pager 的 backdrop 不会成环。
    val gridBackdrop = com.kyant.backdrop.backdrops.rememberLayerBackdrop()

    Column(
        modifier
            .fillMaxSize()
            // ★ 顺序很重要：先 background 再 statusBarsPadding
            //   反过来背景只铺到状态栏下方，状态栏区域露系统色 → 出现色带
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
    ) {
        val pagerState = androidx.compose.foundation.pager.rememberPagerState(
            initialPage = (week - 1).coerceIn(0, TOTAL_WEEKS - 1),
            pageCount = { TOTAL_WEEKS }
        )

        // pager 滚动 → 同步到 week
        LaunchedEffect(pagerState) {
            snapshotFlow { pagerState.currentPage }.collect { p ->
                week = p + 1
            }
        }
        // 外部改 week（点箭头/回到本周）→ 同步到 pager
        LaunchedEffect(week) {
            val target = (week - 1).coerceIn(0, TOTAL_WEEKS - 1)
            if (pagerState.currentPage != target) {
                pagerState.animateScrollToPage(target)
            }
        }

        // ===== 标题栏（与首页、应用页同一套排版语言）=====
        //   首页：下午好，卢意方 / 11月30日 星期一 · 第 14 周
        //   课表：第 7 周       / 10月12日 - 10月18日 · 本周
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 8.dp, top = 10.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    "第 $week 周",
                    // 与首页/应用页统一为 iOS Large Title
                    style = com.dlut.idut.ui.theme.IOSDesign.LargeTitle,
                    color = com.dlut.idut.ui.theme.labelColor()
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    when {
                        loading -> "同步中…"
                        errorMsg.isNotBlank() -> errorMsg
                        needsLogin -> "未登录，请到「我的」登录"
                        else -> {
                            val rel = when {
                                week == realWeek -> "本周"
                                week > realWeek -> "${week - realWeek} 周后"
                                else -> "${realWeek - week} 周前"
                            }
                            val a = weekDateText(week, 1)
                            val b = weekDateText(week, 7)
                            if (a.isNotBlank() && b.isNotBlank()) "$a - $b · $rel" else rel
                        }
                    },
                    fontSize = 12.sp,
                    color = if (errorMsg.isNotBlank() || needsLogin) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }

            // 回到本周（仅当不在本周时出现）
            //   统一用 CapsuleButton：和其他页的按钮同一套玻璃材质
            if (week != realWeek) {
                com.dlut.idut.ui.theme.CapsuleButton(
                    text = "回到本周",
                    backdrop = gridBackdrop,
                    onClick = {
                        scope.launch {
                            pagerState.animateScrollToPage(
                                (realWeek - 1).coerceIn(0, TOTAL_WEEKS - 1)
                            )
                        }
                    }
                )
                Spacer(Modifier.width(6.dp))
            }

            IconButton(onClick = { scope.launch { refresh() } }) {
                if (loading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary
                    )
                } else {
                    Icon(
                        Icons.Filled.Refresh, "刷新课表",
                        Modifier.size(20.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // ===== 星期表头（带日期）=====
        Row(
            Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp)
        ) {
            Spacer(Modifier.width(TimeColWidth))
            DayNames.forEachIndexed { i, d ->
                val isToday = week == realWeek && (i + 1) == Repo.todayDayOfWeek()
                // 只取“日”部分的数字，iOS 日历表头显示日期而非月份
                val dayNum = weekDateText(week, i + 1).substringAfter("/")

                Column(
                    Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // 星期：辅助信息，小、灰
                    Text(
                        d,
                        fontSize = 11.sp,
                        letterSpacing = 0.2.sp,
                        color = if (isToday) com.dlut.idut.ui.theme.IOSDesign.Blue
                        else com.dlut.idut.ui.theme.tertiaryLabelColor(),
                        fontWeight = if (isToday) FontWeight.SemiBold
                        else FontWeight.Normal
                    )
                    Spacer(Modifier.height(4.dp))

                    // 日期：主角，大一号；今天用蓝底圆形高亮
                    Box(
                        Modifier
                            .size(26.dp)
                            .clip(RoundedCornerShape(percent = 50))
                            .background(
                                if (isToday) com.dlut.idut.ui.theme.IOSDesign.Blue else Color.Transparent
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            dayNum,
                            fontSize = 14.sp,
                            fontWeight = if (isToday) FontWeight.SemiBold
                            else FontWeight.Medium,
                            color = if (isToday) Color.White
                            else com.dlut.idut.ui.theme.labelColor(),
                            maxLines = 1
                        )
                    }
                }
            }
        }

        // ===== 课表主体 =====
        // 设计要点（对应四条修复）：
        //   1. 对齐：格子与课程块用完全相同的 RowHeight，块不加 padding，
        //      只在内部留文字内边距 → 边缘不缩进
        //   2. 信息完整：课程块内显示 课程名 / 教室 / 教师 / 节次
        //   3. 左右滑动：外层横向 scroll（需要 >7 天宽度时），
        //      并支持整屏水平拖动手势翻周
        //   4. 灰线：背景格之间不画分隔线，改由白色间隙自然分隔；
        //      课程块用不透明底色，避免透出下方线条
        // 用 HorizontalPager 实现跟手翻周：
        //   - 拖动时内容实时跟手
        //   - 松手按速度和位移自动对齐到上一周/下一周
        //   - 边界自然回弹（第 1 周 / 第 20 周）
        Box(
            Modifier
                .weight(1f)
                // 标记为折射采样源：上方「回到本周」按钮采样这里
                .layerBackdropReal(gridBackdrop)
        ) {
            androidx.compose.foundation.pager.HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
                beyondViewportPageCount = 1
            ) { page ->
                val pageWeek = page + 1
                val pageGrid = remember(pageWeek, courses) {
                    val m = HashMap<Int, MutableMap<Int, Course>>()
                    courses
                        .filter { com.dlut.idut.data.IdutApi.hasClassInWeek(it, pageWeek) }
                        .forEach { c ->
                            for (sec in c.startSection until c.startSection + c.sectionCount) {
                                m.getOrPut(c.dayOfWeek) { HashMap() }[sec] = c
                            }
                        }
                    m
                }

                Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(vScroll)
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(RowHeight * SECTION_COUNT)
                    ) {
                        // ---------- 背景：7×12 白格 ----------
                        Row(Modifier.fillMaxSize()) {
                            Column(Modifier.width(TimeColWidth).fillMaxHeight()) {
                                for (sec in 1..SECTION_COUNT) {
                                    Column(
                                        Modifier.fillMaxWidth().height(RowHeight)
                                            .padding(horizontal = 1.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Center
                                    ) {
                                        // 节次
                                        Text(
                                            sec.toString(),
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                                .copy(alpha = 0.65f)
                                        )
                                        // 时间
                                        SectionTimes[sec - 1].takeIf { it.isNotBlank() }?.let { t ->
                                            Text(
                                                t,
                                                fontSize = 8.sp,
                                                lineHeight = 9.sp,
                                                softWrap = false,
                                                maxLines = 1,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    .copy(alpha = 0.55f)
                                            )
                                        }
                                    }
                                }
                            }
                            for (d in 1..7) {
                                Column(Modifier.weight(1f).fillMaxHeight()) {
                                    for (sec in 1..SECTION_COUNT) {
                                        Box(
                                            Modifier
                                                .fillMaxWidth()
                                                .height(RowHeight)
                                                .padding(1.dp)
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(MaterialTheme.colorScheme.surface)
                                        )
                                    }
                                }
                            }
                        }

                        // ---------- 前景：课程块 ----------
                        Row(Modifier.fillMaxSize()) {
                            // 用 Spacer 精确占位，与背景的固定宽度列完全对齐
                            // （用 padding 会改变可用宽度，导致右侧列累积偏移）
                            Spacer(Modifier.width(TimeColWidth))
                            for (day in 1..7) {
                                Box(Modifier.weight(1f).fillMaxHeight()) {
                                    pageGrid[day].orEmpty().values
                                        .distinctBy { it.startSection }
                                        .sortedBy { it.startSection }
                                        .forEach { c ->
                                            Box(
                                                Modifier
                                                    .fillMaxWidth()
                                                    .offset(y = RowHeight * (c.startSection - 1))
                                                    .height(RowHeight * c.sectionCount)
                                                    .padding(horizontal = 1.dp, vertical = 1.dp)
                                            ) {
                                                CourseBlock(c)
                                            }
                                        }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(20.dp))
                }
            }

        }
    }
}

@Composable
private fun CourseBlock(c: Course) {
    // 按课程类型取色：文科暖色 / 理科冷色 / 体育绿色
    val color = com.dlut.idut.data.colorForCourse(c.name)
    var showDetail by remember { mutableStateOf(false) }

    if (showDetail) {
        com.dlut.idut.ui.theme.IOSAlertDialog(
            title = c.name,
            onDismiss = { showDetail = false },
            confirmText = "好"
        ) {
            val wk = if (c.rawWeeks.isNotBlank()) {
                "共 ${c.rawWeeks.count { it == '1' }} 周"
            } else "${c.startWeek}-${c.endWeek} 周"

            Column(Modifier.fillMaxWidth()) {
                com.dlut.idut.ui.theme.IOSInfoRow(
                    "时间",
                    "周${DayNames[c.dayOfWeek - 1]} 第 " +
                            "${c.startSection}-${c.startSection + c.sectionCount - 1} 节"
                )
                if (c.teacher.isNotBlank()) {
                    com.dlut.idut.ui.theme.IOSInfoRow("教师", c.teacher)
                }
                if (c.location.isNotBlank()) {
                    com.dlut.idut.ui.theme.IOSInfoRow("地点", c.location)
                }
                com.dlut.idut.ui.theme.IOSInfoRow("周次", wk)
            }
        }
    }

    // ===== iOS 日历风格 =====
    //
    // iOS 日历的日程块不是饱和色块，而是：
    //   淡色底（同色 12~14% 透明）+ 深色文字 + 左侧 3dp 色条
    // 这样一整周看下去不会花，且文字在任何底色上都清晰。
    val dark = androidx.compose.foundation.isSystemInDarkTheme()

    // 底色必须「不透明」—— 否则格子之间的分隔线会透出来
    //   做法：先用页面底色打底，再叠一层同色淡色
    val pageBg = if (dark) Color(0xFF000000) else Color(0xFFF2F2F7)
    val tintAlpha = if (dark) 0.24f else 0.14f
    val accent = if (dark) color.copy(alpha = 0.95f) else color.copy(alpha = 0.9f)
    val titleColor = if (dark) Color(0xFFF2F6FF) else color.darken(0.45f)
    val subColor = titleColor.copy(alpha = 0.62f)

    Box(
        Modifier
            .fillMaxSize()
            // 圆角和格子统一用 8dp
            .clip(RoundedCornerShape(8.dp))
            // ① 先铺不透明底（挡住下方的网格线）
            .background(pageBg)
            // ② 再叠同色淡色
            .background(color.copy(alpha = tintAlpha))
            .clickable { showDetail = true }
    ) {
        // 左侧色条：iOS 日历的标志性细节
        Box(
            Modifier
                .fillMaxHeight()
                .width(3.dp)
                .background(accent)
        )
        Column(
            Modifier
                .fillMaxSize()
                .padding(start = 7.dp, end = 4.dp, top = 5.dp, bottom = 4.dp)
        ) {
            Text(
                c.name,
                fontSize = 11.sp,
                lineHeight = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = titleColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (c.location.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    c.location,
                    fontSize = 8.5.sp,
                    lineHeight = 10.5.sp,
                    color = subColor,
                    maxLines = 5,
                    overflow = TextOverflow.Clip
                )
            }
        }
    }
}

/** 把颜色按比例压暗，用于在淡色底上做深色文字 */
private fun Color.darken(amount: Float): Color = Color(
    red = red * (1f - amount),
    green = green * (1f - amount),
    blue = blue * (1f - amount),
    alpha = 1f
)

@Composable
private fun InfoLine(label: String, value: String) {
    Row(Modifier.padding(vertical = 3.dp)) {
        Text(
            "$label  ",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(value, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface)
    }
}