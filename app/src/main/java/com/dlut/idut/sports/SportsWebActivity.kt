package com.dlut.idut.sports

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Surface
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.dlut.idut.data.WhistleSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.json.JSONTokener

/**
 * 体育平台登录与 token 抓取
 *
 * ─────────── 为什么必须开网页 ───────────
 *   智慧体育平台（iSCP）没有开放登录接口，token 是平台前端登录成功后
 *   写进 localStorage / 请求头的。原生侧唯一可行的路径：
 *     ① WebView 打开平台（校内直连 202.118.65.138:8081，校外走 WebVPN 隧道）
 *     ② 拦截平台自身 XHR 的请求头，取 Authorization / tokenMobile
 *     ③ 同时用 JS 扫 localStorage / sessionStorage 兜底
 *     ④ 拿 token 调 findExeRule 探活，返回 PASS 才算真的可用
 *
 * ─────────── 校外关键点 ───────────
 *   平台把内网地址写死在页面里，所以走 WebVPN 时必须把
 *   mobile-server-config.js 替换成隧道地址，否则页面自己发出的
 *   XHR 仍然打向 202.118.65.138，隧道建了也不通。
 */
class SportsWebActivity : ComponentActivity() {

    private lateinit var webView: WebView

    private var statusText by mutableStateOf("正在打开体育平台…")
    private var progress by mutableFloatStateOf(0f)

    /**
     * 「就绪度」——加载遮罩真正显示的进度。
     *
     * ★ 不能直接用 WebView 的 progress：
     *   它到 100% 只代表「页面框架加载完」，此时 token 还没抓到、
     *   接口还没探活，用户还可能被要求手动点「健身长跑」。
     *   进度条先满然后干等，语义就错了。
     *
     *   这里按阶段推进，100% 只表示「一切就绪、即将自动关闭」：
     *     0.04 启动 → 0.15 开始加载入口 → 0.60 平台页面就绪
     *     → 0.75 抓到登录态 → 0.92 探活通过 → 1.00 收尾
     */
    private var readiness by mutableFloatStateOf(0.04f)

    /** 停在需要用户手动登录的页面时，隐藏遮罩，否则挡住输入框 */
    private var needsUserAction by mutableStateOf(false)

    /** 「自动点开健身长跑」只做一次，避免 newLogin/index 两次页面回调重复点击 */
    private var autoEntered = false

    private fun stage(v: Float) {
        if (v > readiness) readiness = v
    }

    /**
     * 体质测评模式：页面加载完就把控制权交给用户
     *
     * 不需要抓 token、不需要等待 —— 用户要的是「点开就能看到页面」。
     * 之前白屏正是因为它被当成校园跑处理（等 token + 自动点跑操）。
     */
    private fun handOverToUser() {
        finished = true
        needsUserAction = false
        stage(1f)
        statusText = ""
    }

    private var webVpnMode = false
    private var targetRequested = false
    private var targetLoaded = false
    private var finished = false
    private var sessionAccepted = false

    private var captureAttempts = 0
    private var authWaits = 0
    private var probeFailures = 0

    private var networkAuth: String? = null
    private var networkUserId: String? = null
    private var networkAuthAt = 0L
    private var networkApiBase: String? = null
    private var networkApiPathBase: String? = null

    /** 官方下发的入口类型（websso / proxy），决定 verify 怎么拼 */
    private var officialType: String? = null

    /** 官方下发的体育平台地址（优先于硬编码路径） */
    private var officialUrl: String? = null
    private var entryResolved = false

    private var watchdog: Runnable? = null
    /** WebVPN 网关是否已经重试过登录（避免 403 无限循环） */
    private var webVpnAuthFailed = false
    private val scope = CoroutineScope(Dispatchers.Main)


    @OptIn(ExperimentalMaterial3Api::class)
    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // ★ 和主界面同一套 edge-to-edge + 状态栏图标策略
        //   之前这里什么都没设置，用的是系统默认值：
        //   状态栏是主题色（蓝色）、图标深浅不跟随 App 的暗色开关。
        val appIsDark = (resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        enableEdgeToEdge(
            statusBarStyle = androidx.activity.SystemBarStyle.auto(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT
            ) { appIsDark },
            navigationBarStyle = androidx.activity.SystemBarStyle.auto(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT
            ) { appIsDark }
        )
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            window.isNavigationBarContrastEnforced = false
        }
        androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !appIsDark
            isAppearanceLightNavigationBars = !appIsDark
        }

        // ★ 必须先灌注 CAS / 微哨 Cookie：
        //   WebVPN 与平台的统一认证都靠 sso.dlut.edu.cn 的 CASTGC，
        //   WebView 是独立存储，不注入就会一直停在登录页。
        runCatching { WhistleSession.injectAll(this) }

        setContent {
            // 用主 App 的主题，暗色模式、配色、字体才和「首页/应用」一致
            com.dlut.idut.ui.theme.IdutTheme {
                // ★ 系统返回键：网页能后退就后退（比如 体质测评 → 课外锻炼 退回体质测评），
                //   退不动了才关闭这个 Activity。
                //   之前没拦返回键，系统直接 finish()，在小应用里点返回就整个退出了。
                androidx.activity.compose.BackHandler(enabled = true) {
                    val wv = if (::webView.isInitialized) webView else null
                    if (wv != null && wv.canGoBack()) wv.goBack() else finish()
                }

                // 顶栏样式和 WebPageScreen 完全一致：
                //   Surface + Row 自定义条（不是 Material TopAppBar），
                //   高度、内边距、字号、图标按钮全都对齐，看起来才是一个 App。
                Column(
                    Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                ) {
                    Surface(color = MaterialTheme.colorScheme.surface) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .statusBarsPadding()
                                .padding(horizontal = 4.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(onClick = {
                                val wv = if (::webView.isInitialized) webView else null
                                if (wv != null && wv.canGoBack()) wv.goBack() else finish()
                            }) {
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowBack,
                                    "返回",
                                    tint = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Column(Modifier.weight(1f)) {
                                Text(
                                    if (autoEnterRun) "校园跑" else "体质测评",
                                    fontSize = 15.sp,
                                    fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    "体育平台",
                                    fontSize = 10.sp,
                                    maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            // 体测不需要刷新（页面自带），只有校园跑抓取失败时才用得上
                            if (autoEnterRun) {
                                IconButton(onClick = { restart() }) {
                                    Icon(
                                        Icons.Filled.Refresh,
                                        "刷新",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                    Box(Modifier.fillMaxSize()) {
                        AndroidView(
                            factory = { ctx ->
                                WebView(ctx).apply {
                                    webView = this
                                    layoutParams = ViewGroup.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.MATCH_PARENT
                                    )
                                    configure()
                                    resolveEntryThenLoad()
                                }
                            },
                            modifier = Modifier.fillMaxSize()
                        )

                        // ★ 遮罩只在「真的还没就绪」时显示，且进度是阶段进度
                        //   needsUserAction：停在登录页时让出界面，别挡住输入框
                        androidx.compose.animation.AnimatedVisibility(
                            // 体质测评模式从第一帧就不显示遮罩 —— 它只负责打开页面，
                            //   不需要「连接并加载数据」这种校园跑专属的引导。
                            visible = autoEnterRun &&
                                    !finished && !needsUserAction && readiness < 0.999f,
                            enter = androidx.compose.animation.fadeIn(),
                            exit = androidx.compose.animation.fadeOut(),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            com.dlut.idut.ui.SportsLoadingOverlay(
                                title = com.dlut.idut.ui.sportsLoadingTitle(statusText),
                                progress = readiness
                            )
                        }
                    }
                }
            }
        }
    }

    /**
     * 先拉学校下发的服务列表，找到「体质测评 / 校园跑」的真实地址再打开。
     *
     * 为什么不能硬编码：平台把入口写在服务端配置里，路径会变
     * （/mobile/#/physica 与 /mobile/#/extExercise 是两个页面）。
     * 官方客户端的做法就是点哪个模块就用哪个模块下发的 url。
     */
    /**
     * 当前模式
     *
     * 体质测评等页面**不能**自动点「健身长跑」——那会强行把用户
     * 从体质测评跳到跑操页，看起来就是「进不去」。
     */
    private val mode: String by lazy {
        intent?.getStringExtra(EXTRA_MODE) ?: MODE_CAMPUS_RUN
    }

    private val autoEnterRun: Boolean
        get() = mode == MODE_CAMPUS_RUN

    private fun resolveEntryThenLoad() {
        if (entryResolved) {
            loadDirect()
            return
        }
        statusText = "正在获取体育平台入口…"
        scope.launch {
            val res = runCatching {
                com.dlut.idut.data.OfficialServiceRepository.load(this@SportsWebActivity)
            }.getOrNull()

            if (res is com.dlut.idut.data.OfficialServiceResult.Ok) {
                // 学校接口里没有「校园跑」，只有「体质测评」——
                // 校园跑是体质测评页面里的一个子页，入口只能从体质测评拿。
                val entry = res.entries.firstOrNull {
                    it.url.startsWith("http") && it.name.contains("体质")
                }
                if (entry != null) {
                    officialUrl = entry.url
                    officialType = entry.type.takeIf { t -> t.isNotBlank() }
                }
            }
            entryResolved = true
            diag("入口解析: url=${officialUrl ?: "无"} type=${officialType ?: "无"}")
            if (!finished) loadDirect()
        }
    }

    private fun restart() {
        sessionAccepted = false
        finished = false
        captureAttempts = 0
        authWaits = 0
        probeFailures = 0
        networkAuth = null
        networkAuthAt = 0L
        webVpnMode = false
        targetLoaded = false
        loadDirect()
    }

    private fun reload() {
        loadDirect()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun WebView.configure() {
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.databaseEnabled = true
        settings.loadWithOverviewMode = true
        settings.useWideViewPort = true
        settings.userAgentString =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36 weishao(3.3.12.75026)"
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

        webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView,
                request: WebResourceRequest
            ): WebResourceResponse? {
                captureNetworkAuth(request)
                val url = request.url.toString()
                if (webVpnMode &&
                    url.startsWith(SportsPlatform.WEBVPN_ORIGIN) &&
                    url.contains("mobile-server-config.js")
                ) {
                    return WebResourceResponse(
                        "application/javascript",
                        "UTF-8",
                        webVpnConfigScript().byteInputStream(Charsets.UTF_8)
                    )
                }
                return null
            }

            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                networkAuth = null
                networkUserId = null
                networkAuthAt = 0L
                authWaits = 0
            }

            override fun onPageFinished(view: WebView, url: String) {
                cancelWatchdog()
                CookieManager.getInstance().flush()
                if (finished || url == "about:blank") return
                diag("页面完成: ${url.take(120)} vpn=$webVpnMode")
                if (webVpnMode) handleWebVpnPage(view, url) else handleDirectPage(view, url)
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: android.webkit.WebResourceError
            ) {
                if (request.isForMainFrame && !webVpnMode) switchToWebVpn()
            }

            /**
             * HTTP 状态码层错误处理
             *
             * ★ onReceivedError 只捕获网络层失败（DNS、超时、拒绝连接）。
             *   401/403 这类"服务器正常响应但拒绝访问"不会触发它，
             *   必须单独处理，否则 WebVPN 会话失效时会一直卡在错误页。
             */
            override fun onReceivedHttpError(
                view: WebView,
                request: WebResourceRequest,
                response: android.webkit.WebResourceResponse
            ) {
                if (!request.isForMainFrame) return
                val code = response.statusCode
                diag("HTTP $code: ${request.url.toString().take(100)} vpn=$webVpnMode")
                if (code == 401 || code == 403) {
                    if (!webVpnMode) {
                        switchToWebVpn()
                    } else if (!webVpnAuthFailed) {
                        // WebVPN 只拿到匿名 ticket，CAS 其实没登录成功。
                        // 清掉网关 ticket 重走一次登录，别把 403 当成平台故障。
                        webVpnAuthFailed = true
                        clearWebVpnTicket()
                        statusText = "需要重新登录校园网关，正在跳转…"
                        view.postDelayed({
                            if (!finished) view.loadUrl(SportsPlatform.WEBVPN_LOGIN)
                        }, 300)
                    } else {
                        statusText = "校园网关拒绝了体育平台访问，请稍后重试"
                    }
                }
            }

        }

        // 进度、页面标题等在 WebChromeClient 里
        webChromeClient = object : android.webkit.WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                this@SportsWebActivity.progress = newProgress / 100f
                // 页面加载只占 0.15 → 0.60 这一段
                // （后面还有「抓到登录态 / 探活通过」两步，不能给满）
                val page = 0.15f + (newProgress / 100f) * 0.45f
                stage(page)
            }
        }
    }

    private fun webVpnConfigScript(): String {
        val base = SportsPlatform.wrap(SportsPlatform.DIRECT_ORIGIN + "/")
        val base2 = SportsPlatform.wrap(SportsPlatform.DIRECT_ORIGIN + "/serviceGui/")
        val ftp = SportsPlatform.wrap("http://202.118.65.138:8000/image")
        return """
            const serverConfig = {
              BASE_URL: "$base",
              BASE_URL2: "$base2",
              BASE_URL_FTP: "$ftp",
              BASE_URL_IMG: "$ftp",
              VER_CODE: true,
              MOCK: false,
              COLLEGE: "DLLG"
            };
        """.trimIndent()
    }

    private fun loadDirect() {
        webVpnMode = false
        targetRequested = true
        targetLoaded = false
        captureAttempts = 0
        statusText = "正在打开体育平台…"
        val url = entryUrl()
        diag("加载入口: $url")
        if (SportsPlatform.isWebVpn(url)) {
            webVpnMode = true
            diag("已是 WebVPN 地址，直接加载")
            webView.loadUrl(url)
            return
        }
        webView.loadUrl(url)
        armWatchdog()
    }

    /**
     * 体育平台入口
     *
     * ★ 关键：必须追加 ip=service.m.dlut.edu.cn&verify=<verify>，
     *   平台靠这两个参数识别已登录的微哨会话，直接开裸地址会卡在登录页。
     *   这是官方 WhistleUtils 的真实行为，漏了就是「进不去」。
     */
    private fun entryUrl(): String {
        // ── 统一走学校下发的入口 ──
        //
        // ★ 之前体质测评模式用的是硬编码 DIRECT_ORIGIN（202.118.65.138:8081），
        //   那是**内网 IP**，校外 / 5G 下永远连不上，只能靠切 WebVPN 兜底，
        //   而切换链路又没接上 —— 表现就是「体质测评进不去」。
        //
        //   校园跑一直能用，是因为它优先用了 officialUrl（学校下发的
        //   mobileCheckJump 地址，自带 webvpn 隧道前缀和票据）。
        //
        //   两者本来就是同一个平台，入口完全一样，不该分叉。
        //   统一：先 officialUrl → 再按模式兜底硬编码路径。
        val raw = officialUrl?.takeIf { it.startsWith("http") }
            ?: (
                if (autoEnterRun) SportsPlatform.directUrl(SportsPlatform.PATH_RUN)
                else SportsPlatform.directUrl(SportsPlatform.PATH_PHYSIQUE)
                )
        return SportsPlatform.officialUrl(
            raw,
            officialType ?: "websso",
            WhistleSession.verify(this)
        )
    }

    /** 校外直连内网常常静默卡住，5 秒无进展就切隧道 */
    private fun armWatchdog(delayMs: Long = 5_000, force: Boolean = false) {
        cancelWatchdog()
        val r = Runnable {
            if (finished || webVpnMode || targetLoaded) return@Runnable
            if (!force && this@SportsWebActivity.progress >= 0.25f) {
                armWatchdog(15_000, true)
                return@Runnable
            }
            switchToWebVpn()
        }
        watchdog = r
        webView.postDelayed(r, delayMs)
    }

    private fun cancelWatchdog() {
        watchdog?.let { webView.removeCallbacks(it) }
        watchdog = null
    }

    /**
     * 清掉 WebVPN 网关的临时票
     *
     * WebVPN 会话没建立时会下发一个匿名 wengine_vpn_ticket，
     * 带着这个票再请求永远是 403。清掉后重走 CAS 才能拿到有效票。
     */
    private fun clearWebVpnTicket() {
        runCatching {
            val cm = android.webkit.CookieManager.getInstance()
            listOf(
                "wengine_vpn_ticket",
                "wengine_vpn_ticketwebvpn_dlut_edu_cn",
                "wengine_vpn_ticketwebvpn"
            ).forEach { name ->
                // 置空 + 过期，才能从 CookieManager 里彻底移除
                cm.setCookie(
                    SportsPlatform.WEBVPN_ORIGIN,
                    "$name=; Path=/; Max-Age=0"
                )
            }
            cm.flush()
            diag("已清除 WebVPN 临时票")
        }
    }

    private fun switchToWebVpn() {
        cancelWatchdog()
        if (webVpnMode) {
            statusText = "页面打不开，请检查网络后重试"
            return
        }
        diag("直连失败，切 WebVPN")
        statusText = "校园网直连不可用，正在切换校园网关…"
        webView.postDelayed({
            if (!finished) {
                // 切隧道前重新灌注登录态，保证 CAS 能静默登录
                runCatching { WhistleSession.injectAll(this@SportsWebActivity) }
                webVpnMode = true
                targetRequested = false
                targetLoaded = false
                captureAttempts = 0
                webView.loadUrl(SportsPlatform.WEBVPN_LOGIN)
            }
        }, 400)
    }

    private fun loadTarget() {
        if (finished) return
        targetRequested = true
        stage(0.15f)
        statusText = "正在打开体育平台…"
        val url = entryUrl()
        val target = when {
            SportsPlatform.isWebVpn(url) -> url
            webVpnMode -> SportsPlatform.wrap(url)
            else -> url
        }
        webView.loadUrl(target)
        if (webVpnMode || SportsPlatform.isWebVpn(target)) cancelWatchdog() else armWatchdog()

        // 兜底：12 秒还没就绪就把界面让给用户（遮罩会挡操作）
        webView.postDelayed({
            if (!finished && !sessionAccepted) {
                needsUserAction = true
                statusText = "加载较慢，请在页面上手动进入「健身长跑」"
            }
        }, 12_000L)
    }

    private fun handleDirectPage(view: WebView, url: String) {
        if (isLoginPage(url)) {
            // 停在统一认证页：必须让用户自己输入，遮罩要撤掉
            needsUserAction = true
            statusText = "请在页面完成统一身份认证登录"
            return
        }
        needsUserAction = false
        if (isPlatformPage(url)) {
            targetLoaded = true
            stage(0.60f)
            statusText = "正在读取平台信息…"
            captureAttempts = 0
            // 只有校园跑模式才自动点「健身长跑」并等待抓 token；
            // 体质测评模式什么都不做，页面加载好就直接交给用户。
            if (autoEnterRun) {
                autoEnterRunPage(attempt = 0)
                captureOrWait()
            } else {
                handOverToUser()
            }
        } else if (!targetRequested) {
            view.postDelayed({ if (!finished && !targetLoaded) loadTarget() }, 600)
        }
    }

    /**
     * 自动点开「健身长跑」
     *
     * 平台是 SPA，token 只在该页面的 XHR 里出现。用户进来后如果停在
     * 首页不点，我们就一直抓不到登录态（表现为「卡住不关」）。
     * 这里用 JS 找到入口点一下，把用户那一步省掉。
     */
    private fun autoEnterRunPage(attempt: Int) {
        if (finished || sessionAccepted || attempt > 5) return
        // newLogin / index 两个 URL 都会命中平台页判断，只点一次就够
        if (autoEntered) return

        // 只有校园跑模式才自动点「健身长跑」；
        // 体质测评模式下什么都不点，登录后直接把页面交给用户。
        val keysJson = "[\"健身长跑\",\"校园跑\",\"长跑\",\"课外锻炼\"]"
        val js = """
            (function(){
              try {
                var keys = $keysJson;
                var nodes = document.querySelectorAll('div,span,a,li,p,h1,h2,h3,h4,button');
                for (var k=0;k<keys.length;k++){
                  for (var i=0;i<nodes.length;i++){
                    var el = nodes[i];
                    var t = (el.innerText||'').replace(/\s+/g,'').trim();
                    if (!t) continue;
                    if (t === keys[k] || (t.indexOf(keys[k]) === 0 && t.length <= 8)) {
                      var target = el.closest('a,li,button') || el.parentElement || el;
                      target.click();
                      return 'clicked:' + keys[k];
                    }
                  }
                }
                return 'notfound';
              } catch(e) { return 'err:' + e.message; }
            })();
        """.trimIndent()
        webView.evaluateJavascript(js) { result ->
            diag("自动进入跑操页[$attempt]: $result")
            if (result != null && result.contains("clicked")) {
                autoEntered = true
                return@evaluateJavascript
            }
            // 没找到（SPA 还没渲染出来）就隔一会儿再试
            if (result != null && result.contains("notfound") && !finished) {
                webView.postDelayed({ autoEnterRunPage(attempt + 1) }, 900)
            }
        }
    }

    private fun handleWebVpnPage(view: WebView, url: String) {
        // ── WebVPN 登录页 / 平台登录页 ──
        //
        // ★ 这里不能无脑停下等用户：
        //   切隧道后我们加载的是 WEBVPN_LOGIN，它会在 CAS 已登录时
        //   自动跳转（静默）。但如果直接 return，就再也没有人调 loadTarget()，
        //   页面永远停在网关页 / 平台 #/newLogin —— 用户看到的就是「进不去」。
        //
        //   正确做法：登录页到达后延迟再试一次 loadTarget()，
        //   此时 webVpnMode=true，target 会被 SportsPlatform.wrap() 包成隧道地址。
        if (isLoginPage(url)) {
            // WebVPN 网关自己会静默登录，等它跳完再进平台
            if (url.contains("webvpn.dlut.edu.cn")) {
                statusText = "正在通过校园网关登录…"
                view.postDelayed({
                    if (!finished && !targetLoaded && webVpnMode) {
                        diag("网关登录页已过，重新进入平台")
                        loadTarget()
                    }
                }, 1_500)
                return
            }
            // 平台自己的 #/newLogin：CAS 票没带过去，重走一次
            needsUserAction = true
            statusText = "请先完成校园登录"
            return
        }
        if (!url.startsWith(SportsPlatform.WEBVPN_ORIGIN)) {
            handleDirectPage(view, url)
            return
        }
        needsUserAction = false
        if (isPlatformPage(url)) {
            targetLoaded = true
            stage(0.60f)
            statusText = "正在读取平台信息…"
            captureAttempts = 0
            // 体质测评模式：不点入口、不等 token，直接交给用户
            if (autoEnterRun) {
                autoEnterRunPage(attempt = 0)
                captureOrWait()
            } else {
                handOverToUser()
            }
        } else if (!targetRequested) {
            statusText = "正在进入体育平台…"
            view.postDelayed({ if (!finished && !targetLoaded) loadTarget() }, 1_200)
        } else if (!autoEnterRun) {
            // 体质测评模式：任何 WebVPN 页面到达都算就绪，撤掉弹窗
            //   （否则会一直挂着「正在连接并加载数据」）
            handOverToUser()
        }
    }

    private fun isPlatformPage(url: String): Boolean {
        val path = url.substringBefore('?').substringBefore('#')
        return path.contains("/mobilenew/") || path.endsWith("/mobilenew") ||
            path.contains("/mobile/") || path.endsWith("/mobile")
    }

    private fun isLoginPage(url: String): Boolean =
        url.contains("/cas/login") || url.contains("sso.dlut.edu.cn") ||
            url.contains("webvpn.dlut.edu.cn/login") ||
            // 平台自己的登录页：WebVPN 隧道建立后会话没通时，
            // 会落到 mobilenew/#/newLogin。之前没识别它，
            // 被当成"平台页面已就绪"直接交给用户 → 看到白屏/登录页。
            url.contains("/newLogin", ignoreCase = true)

    /**
     * 抓取主循环
     *
     * 关键点：页面刚加载时 localStorage 里可能还是上一轮登录的旧 token。
     * 必须等平台自己先发出一次接口请求，用请求头里那份才可靠，
     * 否则探活一定 abnormal=TIMEOUT。
     */
    private fun captureOrWait() {
        if (finished || sessionAccepted) return

        if (networkAuthAt == 0L && authWaits < 15) {
            authWaits++
            statusText = "正在等平台完成登录…"
            webView.postDelayed({ captureOrWait() }, 500)
            return
        }
        if (captureAttempts >= 60) {
            statusText = "登录没有完成，请点右上角刷新重试"
            return
        }
        captureAttempts++

        webView.evaluateJavascript(SESSION_SCRIPT) { raw ->
            if (finished) return@evaluateJavascript
            val session = parseSession(raw) ?: fallbackSession()
            if (session != null) {
                acceptSession(session)
            } else {
                statusText = "等待平台登录完成…"
                webView.postDelayed({ captureOrWait() }, 1_200)
            }
        }
    }

    private fun acceptSession(session: SessionCapture) {
        scope.launch {
            val probe = runCatching {
                SportsRepository.probe(
                    this@SportsWebActivity,
                    token = session.token,
                    userId = session.userId,
                    apiBase = session.apiBase
                )
            }.getOrNull()

            if (finished) return@launch

            if (probe == null || probe.state == SportsProbeState.REJECTED) {
                probeFailures++
                if (probeFailures >= 12) {
                    statusText = "平台登录态过期，请点右上角刷新后重试"
                    return@launch
                }
                networkAuth = null
                networkAuthAt = 0L
                captureAttempts = 0
                authWaits = 0
                statusText = "登录态需要刷新，正在重新抓取…"
                webView.postDelayed({ captureOrWait() }, if (probeFailures <= 3) 800L else 4_000L)
                return@launch
            }

            if (probe.state != SportsProbeState.OK) {
                probeFailures++
                if (probeFailures >= 4) {
                    statusText = "连不上平台接口：${probe.detail.take(60)}"
                    return@launch
                }
                statusText = "平台接口暂时没响应，重试中…"
                webView.postDelayed({ captureOrWait() }, 2_500)
                return@launch
            }

            probeFailures = 0
            SportsSessionStore.save(
                this@SportsWebActivity,
                token = session.token,
                userId = probe.userId,
                apiBase = probe.apiBase
            )
            sessionAccepted = true
            statusText = "已连接体育平台"
            // 探活通过 = 真的就绪，这时候才该到 100%
            stage(1f)
            webView.postDelayed({
                if (!finished) {
                    setResult(RESULT_OK, Intent().putExtra("connected", true))
                    finish()
                }
            }, 700)
        }
    }

    /**
     * 从页面回传的原始字符串里解析登录态。
     *
     * 这个串可能是 JSON 对象，也可能被多包了一层字符串字面量，两种都拆一次。
     * token 来源优先级：拦截到的请求头 > JSON 字段；
     * userId 依次退化：JSON > 请求体 > token 内嵌 > 学号 > 站内 id。
     */
    private fun parseSession(raw: String?): SessionCapture? {
        if (raw.isNullOrBlank()) return null
        return runCatching {
            val decoded = (JSONTokener(raw).nextValue() as? String) ?: raw
            val json = JSONObject(decoded)

            val token = networkAuth?.trim()?.takeIf { it.isNotEmpty() }
                ?: json.optString("token").trim()

            val uid = firstNonBlank(
                json.optString("userId").trim(),
                networkUserId?.trim(),
                userIdFromToken(token),
                WhistleSession.studentNumber(this),
                WhistleSession.userId(this)
            )

            val base = firstNonBlank(
                networkApiPathBase,
                networkApiBase,
                json.optString("apiBase").trim(),
                currentApiBase()
            )

            if (token.isEmpty() || base.isEmpty()) null
            else SessionCapture(token, uid, base)
        }.getOrNull()
    }

    /** 返回第一个非空白值；全空时返回空串 */
    private fun firstNonBlank(vararg candidates: String?): String =
        candidates.firstOrNull { !it.isNullOrBlank() }?.trim().orEmpty()

    /** localStorage 里拿不到时，用请求头或 Cookie 兜底 */
    /**
     * 兜底取会话：页面脚本没抓到时，从拦截记录和 Cookie 里凑一份。
     *
     * token 太短（< 8）视为噪声，宁可放弃也不要拿个假 token 去打接口。
     */
    private fun fallbackSession(): SessionCapture? {
        val fromCookie = cookieSession()

        val token = networkAuth?.trim()?.takeIf { it.length >= MIN_TOKEN_LEN }
            ?: fromCookie?.first
            ?: return null

        val uid = firstNonBlank(
            networkUserId?.trim(),
            fromCookie?.second,
            userIdFromToken(token),
            WhistleSession.studentNumber(this),
            WhistleSession.userId(this)
        )

        val base = firstNonBlank(networkApiPathBase, networkApiBase, currentApiBase())
        if (base.isEmpty()) return null

        return SessionCapture(token, uid, base)
    }

    /**
     * 从页面 Cookie 里找 token / userId。
     *
     * Cookie 名大小写和分隔符都不固定（`tokenMobile` / `token_mobile` / `TOKEN`），
     * 所以统一压成小写只留字母数字再比对。
     */
    private fun cookieSession(): Pair<String, String>? {
        val url = webView.url ?: return null
        val raw = CookieManager.getInstance().getCookie(url).orEmpty()

        var token = ""
        var uid = ""

        raw.split(';').forEach { pair ->
            val eqAt = pair.indexOf('=')
            if (eqAt < 0) return@forEach

            val key = pair.take(eqAt).trim().lowercase().filter { it.isLetterOrDigit() }
            val value = runCatching { Uri.decode(pair.substring(eqAt + 1)) }.getOrDefault("")
            if (value.isBlank()) return@forEach

            when (key) {
                in TOKEN_KEYS -> token = value
                in USER_KEYS -> uid = value
            }
        }

        return if (token.isBlank() || uid.isBlank()) null else token to uid
    }

    /**
     * 从当前页面 URL 反推接口根地址。
     *
     * 平台用 hash 路由（`#/xxx`），路径部分要先把 fragment 切掉。
     * `/mobilenew` 优先于 `/mobile` —— 前者是新版路由，后者是旧的。
     */
    private fun currentApiBase(): String? {
        val url = webView.url ?: return null
        return try {
            val uri = Uri.parse(url.substringBefore('#'))
            val path = uri.path ?: return null

            val isNewRoute = path.contains("/mobilenew")
            val marker = if (isNewRoute) "/mobilenew/" else "/mobile/"
            val at = path.indexOf(marker.removeSuffix("/"))
            if (at < 0) return null

            "${uri.scheme}://${uri.authority}${path.substring(0, at)}$marker"
        } catch (_: Exception) {
            null
        }
    }

    /** 平台自己的请求头是最可靠的 token 来源 */
    private fun captureNetworkAuth(request: WebResourceRequest) {
        val cleanUrl = request.url.toString().substringBefore('#')
        val headers = request.requestHeaders ?: return
        val looksLikePlatform = cleanUrl.contains("/mobile") || cleanUrl.contains("/extExercise")
        if (!looksLikePlatform && headers.keys.none { it.equals("tokenMobile", true) }) return

        val exerciseIndex = cleanUrl.indexOf("/extExercise")
        val mobileNewIndex = cleanUrl.indexOf("/mobilenew")
        val mobileIndex = cleanUrl.indexOf("/mobile")

        if (exerciseIndex >= 0 && networkApiPathBase == null) {
            networkApiPathBase = cleanUrl.substring(0, exerciseIndex + 1)
        }
        networkApiBase = when {
            mobileNewIndex >= 0 -> cleanUrl.substring(0, mobileNewIndex) + "/mobilenew/"
            exerciseIndex >= 0 -> cleanUrl.substring(0, exerciseIndex) + "/"
            mobileIndex >= 0 -> cleanUrl.substring(0, mobileIndex) + "/mobile/"
            else -> networkApiBase
        }

        for ((key, value) in headers) {
            val name = key.lowercase()
            if (value.isBlank()) continue
            when {
                name == "authorization" || name == "tokenmobile" || name == "token" -> {
                    networkAuth = value
                    networkAuthAt = System.currentTimeMillis()
                    // 抓到平台自己的请求头 = 登录态已就绪，进入 0.75
                    stage(0.75f)
                }
                name == "userid" || name == "uid" -> networkUserId = value
            }
        }
    }

    private fun userIdFromToken(token: String): String? {
        if (token.isBlank()) return null
        val parts = token.split('.')
        if (parts.size < 2) return null
        return runCatching {
            val payload = String(
                android.util.Base64.decode(
                    parts[1],
                    android.util.Base64.URL_SAFE or android.util.Base64.NO_PADDING
                ),
                Charsets.UTF_8
            )
            val obj = JSONObject(payload)
            for (k in listOf("userId", "userid", "uid", "sub", "id")) {
                val v = obj.optString(k)
                if (v.isNotBlank()) return v
            }
            null
        }.getOrNull()
    }

    /** 诊断落盘：用户测一次，读文件即可定位卡在哪一步 */
    private fun diag(msg: String) {
        runCatching {
            val f = java.io.File(filesDir, "sports_diag.log")
            f.appendText(
                "[" + java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.CHINA)
                    .format(java.util.Date()) + "] " + msg + "\n"
            )
            val lines = f.readLines()
            if (lines.size > 80) f.writeText(lines.takeLast(80).joinToString("\n") + "\n")
        }
        android.util.Log.i("IDUT_SPORT_WEB", msg)
    }

    override fun onDestroy() {
        finished = true
        cancelWatchdog()
        runCatching { webView.destroy() }
        super.onDestroy()
    }

    data class SessionCapture(val token: String, val userId: String, val apiBase: String)

    companion object {
        /** 短于这个长度的 token 基本是噪声 */
        private const val MIN_TOKEN_LEN = 8

        private val TOKEN_KEYS = setOf(
            "tokenmobile", "token", "accesstoken", "authorization", "authtoken", "satoken"
        )
        private val USER_KEYS = setOf(
            "userid", "uid", "studentnumber", "studentid", "studentcode"
        )

        /** 只登录抓 token，不自动点「健身长跑」 */
        const val MODE_LOGIN_ONLY = "login_only"
        /** 登录 + 自动进入健身长跑（校园跑用） */
        const val MODE_CAMPUS_RUN = "campus_run"

        const val EXTRA_MODE = "extra_mode"

        fun intent(
            context: Context,
            mode: String = MODE_CAMPUS_RUN
        ): Intent =
            Intent(context, SportsWebActivity::class.java)
                .putExtra(EXTRA_MODE, mode)
    }
}

private const val SESSION_SCRIPT = """
            (function() {
              function dump(store) {
                var out = {};
                try {
                  for (var i = 0; i < store.length; i++) {
                    var k = store.key(i);
                    out[k] = store.getItem(k);
                  }
                } catch (e) {}
                return out;
              }
              function merge(target, src) {
                for (var k in src) {
                  if (target[k] == null) target[k] = src[k];
                }
              }
              function norm(k) {
                return String(k || '').toLowerCase().replace(/[^a-z0-9]/g, '');
              }
              var local = {};
              var session = {};
              var frameLocal = {};
              try { local = dump(localStorage); } catch (e) {}
              try { session = dump(sessionStorage); } catch (e) {}
              try {
                for (var fi = 0; fi < window.frames.length; fi++) {
                  try {
                    var fl = dump(window.frames[fi].localStorage);
                    for (var fk in fl) {
                      if (frameLocal[fk] == null) frameLocal[fk] = fl[fk];
                    }
                  } catch (e2) {}
                }
              } catch (e3) {}
              var merged = {};
              merge(merged, frameLocal);
              merge(merged, session);
              merge(merged, local);

              function pickString(obj, names, minLength) {
                var best = '';
                for (var k in obj) {
                  var value = obj[k];
                  if (typeof value !== 'string') continue;
                  var nk = norm(k);
                  for (var i = 0; i < names.length; i++) {
                    if (nk === names[i] || nk.indexOf(names[i]) >= 0) {
                      var v = value.trim();
                      if (v.length >= minLength && v.toLowerCase() !== 'null' &&
                          v.toLowerCase() !== 'undefined') {
                        if (nk === names[i]) return v;
                        if (!best) best = v;
                      }
                    }
                  }
                }
                return best;
              }

              function scanObject(obj, names, minLength, depth) {
                if (!obj || depth > 3) return '';
                if (typeof obj === 'string') {
                  var text = obj.trim();
                  if ((text.indexOf('{') === 0) || (text.indexOf('[') === 0)) {
                    try { return scanObject(JSON.parse(text), names, minLength, depth + 1); } catch (e) {}
                  }
                  return '';
                }
                if (typeof obj !== 'object') return '';
                var direct = pickString(obj, names, minLength);
                if (direct) return direct;
                for (var k in obj) {
                  var v = obj[k];
                  if (typeof v === 'string' && (v.indexOf('{') === 0 || v.indexOf('[') === 0)) {
                    try {
                      var nested = scanObject(JSON.parse(v), names, minLength, depth + 1);
                      if (nested) return nested;
                    } catch (e) {}
                  } else if (v && typeof v === 'object') {
                    var nested2 = scanObject(v, names, minLength, depth + 1);
                    if (nested2) return nested2;
                  }
                }
                return '';
              }

              var tokenNames = [
                'tokenmobile', 'token', 'accesstoken', 'authorization',
                'authtoken', 'satoken', 'iscptoken', 'xtoken'
              ];
              var userNames = [
                'userid', 'userid', 'uid', 'studentnumber', 'studentid',
                'studentcode', 'useraccount'
              ];
              var native = {};
              try { native = window.__iscpAuth || {}; } catch (e4) {}
              var token = pickString(merged, tokenNames, 8);
              if (!token) token = scanObject(merged, tokenNames, 8, 0);
              if (!token) token = pickString(native, ['token', 'authorization', 'tokenmobile'], 8);
              var userId = pickString(merged, userNames, 1);
              if (!userId) userId = scanObject(merged, userNames, 1, 0);
              if (!userId) userId = pickString(native, ['userid', 'user_id', 'uid'], 1);

              function cookieValue(names) {
                var result = '';
                try {
                  var parts = (document.cookie || '').split(';');
                  for (var i = 0; i < parts.length; i++) {
                    var part = parts[i].trim();
                    var eq = part.indexOf('=');
                    if (eq < 0) continue;
                    var key = norm(part.substring(0, eq));
                    for (var j = 0; j < names.length; j++) {
                      if (key === names[j] || key.indexOf(names[j]) >= 0) {
                        var value = decodeURIComponent(part.substring(eq + 1));
                        if (value && value.length >= 1) result = value;
                      }
                    }
                  }
                } catch (e5) {}
                return result;
              }
              if (!token) token = cookieValue(tokenNames);
              if (!userId) userId = cookieValue(userNames);

              var path = '';
              try { path = location.pathname || ''; } catch (e6) {}
              var marker = path.indexOf('/mobilenew');
              var prefix = '/mobilenew/';
              if (marker >= 0) {
                prefix = path.substring(0, marker) + '/mobilenew/';
              } else {
                marker = path.indexOf('/mobile');
                if (marker >= 0) {
                  prefix = path.substring(0, marker) + '/mobile/';
                } else {
                  prefix = '/mobile/';
                }
              }
              var apiBase = '';
              try { apiBase = location.origin + prefix; } catch (e7) {}
              var localKeys = [];
              try { localKeys = Object.keys(local).slice(0, 40); } catch (e8) {}
              var sessionKeys = [];
              try { sessionKeys = Object.keys(session).slice(0, 40); } catch (e9) {}
              return JSON.stringify({
                token: token,
                userId: userId,
                apiBase: apiBase,
                localKeys: localKeys,
                sessionKeys: sessionKeys,
                hasNativeToken: !!(native && (native.token || native.authorization)),
                url: String(location.href || '')
              });
            })();
        """
