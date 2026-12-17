package com.dlut.idut.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.background
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import com.dlut.idut.ui.theme.layerBackdropReal
import dev.chrisbanes.haze.hazeSource
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val BrandBlue = Color(0xFF1F4E8C)

private data class Tab(val label: String, val icon: ImageVector)

private val tabs = listOf(
    Tab("首页", Icons.Filled.Home),
    Tab("应用", Icons.Filled.GridView),
    Tab("课表", Icons.Filled.CalendarMonth),
    Tab("我的", Icons.Filled.Person)
)

@Composable
fun MainScreen(
    loggedIn: Boolean = false,
    onLogout: () -> Unit,
    onRequestLogin: () -> Unit = {}
) {
    val context = androidx.compose.ui.platform.LocalContext.current

    // 页面索引与 Pager 双向同步
    val pagerState = androidx.compose.foundation.pager.rememberPagerState(
        initialPage = 0,
        pageCount = { tabs.size }
    )
    val scope = rememberCoroutineScope()

    // ★ 待更新版本：App 启动时后台检查，拿到就显示在首页
    val detectedUpdate by com.dlut.idut.App.latestUpdate
        .collectAsState()
    // 用户点「忽略」后本地隐藏，不必等下次启动
    var dismissedTag by remember { mutableStateOf<String?>(null) }
    val pendingUpdate = detectedUpdate?.takeIf { it.tagName != dismissedTag }

    // ★ 全局网页容器：任何页面都可以打开校园网站
    var webUrl by remember { mutableStateOf<String?>(null) }
    var webTitle by remember { mutableStateOf("") }

    // 原生子页面路由（非空时整页覆盖，和 webUrl 同模式）
    var route by remember { mutableStateOf<String?>(null) }

    // ★ 网页显示时，整页用 Box 覆盖（含底栏与 Pager），
    //   否则 HorizontalPager 会抢走横向滑动手势——
    //   图书馆 3D 场景的「滑动选座」就会被误当成翻页。
    val rawUrl = webUrl
    if (rawUrl != null) {
        val u = com.dlut.idut.CampusLinks.fixKnownUrl(rawUrl)
        Box(Modifier.fillMaxSize()) {
            com.dlut.idut.ui.WebPageScreen(
                url = u,
                title = webTitle,
                onBack = { webUrl = null },
                casService = com.dlut.idut.CampusLinks.casServiceFor(u),
                autoFillWeishao = u.contains("api.m.dlut.edu.cn"),
                // 玉兰卡链路（微哨 + card.m）需要冒充 i大工 客户端
                useIdagongUa = u.contains("api.m.dlut.edu.cn") ||
                        u.contains("card.m.dlut.edu.cn")
            )
        }
        return
    }

    // ★ 模块路由：内置模块走原生页面/特定网页，学校服务直接开网页
    val openModule: (com.dlut.idut.data.CampusModule) -> Unit = { m ->
        when (m.route) {
            "schedule" -> scope.launch { pagerState.animateScrollToPage(2) }
            "campus_run" -> route = "campus_run"
            // 体质测评：学校下发的是 mobileCheckJump（官方 App 的验证跳转，
            //   不指向具体页面）。平台页面地址固定，交给 SportsWebActivity 打开：
            //   它会先试内网直连、不行再走 WebVPN，并把 WebVPN 会话建好。
            //   MODE_LOGIN_ONLY = 不抓 token、不点任何入口、不弹窗，加载完直接交给用户。
            else -> if (m.url.contains("mobileCheckJump")) {
                context.startActivity(
                    com.dlut.idut.sports.SportsWebActivity.intent(
                        context,
                        com.dlut.idut.sports.SportsWebActivity.MODE_LOGIN_ONLY
                    )
                )
            } else {
                webUrl = m.url
                webTitle = m.name
            }
        }
    }

    // 原生子页面：整页覆盖（含底栏），返回即关闭
    val currentRoute = route
    if (currentRoute != null) {
        Box(Modifier.fillMaxSize()) {
            when (currentRoute) {
                "campus_run" -> {
                    CampusRunScreen(Modifier.fillMaxSize())
                    // 校园跑是原生页，没有网页历史，返回键直接关掉
                    androidx.activity.compose.BackHandler { route = null }
                }
                else -> com.dlut.idut.ui.WebPageScreen(
                    url = com.dlut.idut.data.ServiceCatalog.byId(currentRoute)?.url.orEmpty(),
                    title = com.dlut.idut.data.ServiceCatalog.byId(currentRoute)?.name.orEmpty(),
                    onBack = { route = null }
                )
            }
        }
        return
    }

    // ★ 系统返回键：
    //   不在首页时 → 回到首页；
    //   已在首页 → 交给系统（退出或退到后台）
    androidx.activity.compose.BackHandler(enabled = pagerState.currentPage != 0) {
        scope.launch { pagerState.animateScrollToPage(0) }
    }

    // Pager 滚动 → 更新底栏选中状态
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.currentPage }.collect { selected ->
            // 仅用于刷新底栏高亮，实际状态以 pagerState 为准
        }
    }

    // ── iOS 26 风格：内容铺满，底部浮一层玻璃胶囊 Tab Bar ──
    // hazeState 让 TabBar 能采样到下方页面的真实内容并模糊
    val hazeState = dev.chrisbanes.haze.rememberHazeState()

    // 真折射玻璃的采样源（AGSL 镜片，Android 13+）
    val glassBackdrop = com.kyant.backdrop.backdrops.rememberLayerBackdrop()

    // 两个独立状态：
    // 编辑态是全局的：首页和应用页共享，任意一页点「完成」都退出
    //   homeEditing  → 首页原地编辑（拖动排序 / 点红减号删除）
    //   pickerMode   → 应用页选择模式（显示 ⊕ 增删）
    //   两者其实是同一个「编辑中」的状态，从首页「+」格进入应用页时开启
    var homeEditing by remember { mutableStateOf(false) }
    var pickerMode by remember { mutableStateOf(false) }

    // 提供 hazeState + backdrop 给所有玻璃组件
    // （分类按钮需要真实模糊和 AGSL 折射）
    androidx.compose.runtime.CompositionLocalProvider(
        com.dlut.idut.ui.theme.LocalHazeState provides hazeState,
        com.dlut.idut.ui.theme.LocalBackdrop provides glassBackdrop
    ) {
        Box(Modifier.fillMaxSize().background(com.dlut.idut.ui.theme.pageBackground())) {
        androidx.compose.foundation.pager.HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .fillMaxSize()
                .hazeSource(state = hazeState)
                // 同时作为真折射玻璃的采样源
                .then(
                    if (android.os.Build.VERSION.SDK_INT >= 33) {
                        Modifier.layerBackdropReal(glassBackdrop)
                    } else Modifier
                ),
            beyondViewportPageCount = 1,
            userScrollEnabled = pagerState.currentPage != 2
        ) { page ->
            when (page) {
                0 -> HomeScreen(
                    Modifier,
                    onGotoApps = { scope.launch { pagerState.animateScrollToPage(1) } },
                    onGotoSchedule = { scope.launch { pagerState.animateScrollToPage(2) } },
                    onGotoProfile = { scope.launch { pagerState.animateScrollToPage(3) } },
                    onOpenWeb = { url, name -> webUrl = url; webTitle = name },
                    onOpenModule = openModule,
                    onRequestLogin = onRequestLogin,
                    loggedIn = loggedIn,
                    editing = homeEditing,
                    onEditChange = {
                        // 任意一页点完成都退出编辑（联动 pickerMode）
                        homeEditing = it
                        pickerMode = it
                    },
                    onAddService = {
                        // 「+」格：去应用页挑选，此页此时才显示 ⊕
                        pickerMode = true
                        scope.launch { pagerState.animateScrollToPage(1) }
                    },
                    availableUpdate = pendingUpdate,
                    onUpdate = {
                        pendingUpdate?.let {
                            com.dlut.idut.data.UpdateNotifier.openRelease(context, it.downloadUrl)
                        }
                    },
                    onDismissUpdate = {
                        pendingUpdate?.let {
                            com.dlut.idut.data.UpdateChecker.skip(context, it.tagName)
                            dismissedTag = it.tagName
                        }
                    }
                )
                1 -> AppsScreen(
                    Modifier,
                    onOpenModule = openModule,
                    onOpenUrl = { url, name -> webUrl = url; webTitle = name },
                    loggedIn = loggedIn,
                    onNeedLogin = onRequestLogin,
                    editing = pickerMode,
                    onEditChange = { on ->
                        // 任意一页点完成都退出编辑（联动 homeEditing）
                        pickerMode = on
                        homeEditing = on
                        // 点完成自动回首页看效果
                        if (!on) scope.launch { pagerState.animateScrollToPage(0) }
                    }
                )
                2 -> ScheduleScreen(Modifier)
                3 -> ProfileScreen(
                    Modifier,
                    loggedIn = loggedIn,
                    onLogout = onLogout,
                    onRequestLogin = onRequestLogin
                )
            }
        }

        // 底部渐变：从下到上的白，让底栏和内容之间有"退晕"
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(150.dp)
                .background(
                    androidx.compose.ui.graphics.Brush.verticalGradient(
                        listOf(
                            androidx.compose.ui.graphics.Color.Transparent,
                            if (androidx.compose.foundation.isSystemInDarkTheme())
                                androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.55f)
                            else androidx.compose.ui.graphics.Color.White.copy(alpha = 0.75f)
                        )
                    )
                )
        )

        // 悬浮玻璃 Tab Bar
        com.dlut.idut.ui.theme.FloatingTabBar(
            tabs = tabs.map { it.label to it.icon },
            selectedIndex = pagerState.currentPage,
            onSelect = { idx ->
                scope.launch {
                    // ★ 拖动松手后不能用 animateScrollToPage：
                    //   Pager 会从「拖动中被拖到的位置」开始播放一次 settle 动画，
                    //   currentPageOffsetFraction 跟着变 → 胶囊从旧位置重播一遍。
                    //   直接 snapToPage，位移全部交给胶囊自己的 spring 完成。
                    pagerState.scrollToPage(idx)
                }
            },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                // iOS 浮动 Tab Bar 两侧留白，不贴边
                // 四周留白相等才和谐（iOS 浮动条也是等距）
                .padding(horizontal = 22.dp)
                .padding(bottom = 22.dp),
            hazeState = hazeState,
            backdrop = glassBackdrop,
            // 连续位置：胶囊跟着滑动实时移动，而不是切完页才跳
            pageOffset = pagerState.currentPage +
                pagerState.currentPageOffsetFraction,

        )
    }
    }
}

/** 未使用的占位，保持文件结构完整 */
private fun noop() {}
