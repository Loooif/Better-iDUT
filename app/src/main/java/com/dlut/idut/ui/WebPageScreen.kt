package com.dlut.idut.ui

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.dlut.idut.Config

/**
 * i大工 客户端 UA
 *
 * 玉兰卡 card.m 用 `dkywcommon.js` 检测：
 *   ua.toLowerCase().indexOf("weishao") != -1
 * 所以必须包含小写 weishao。
 */
/**
 * 读取图书馆页面的 userid
 *
 * Egret 编译后全局对象名可能被压缩，这里按优先级依次尝试，
 * 最后兜底扫描所有全局对象的 userid 字段。
 */
private const val READ_UID_JS = """
(function(){
  try {
    // 顺便把真实接口地址打印出来（便于定位 baseURL）
    try {
      if (window.DataManager && window.DataManager.Shared) {
        var dm2 = window.DataManager.Shared();
        window.__idutProbe && window.__idutProbe(
          'baseURL=' + (dm2.baseURL || '?') +
          ' libid=' + (dm2.libid || '?') +
          ' userid=' + (dm2.userid || '?') +
          ' cfg=' + JSON.stringify(dm2.cfg || {}).slice(0, 300)
        );
      }
    } catch(e) {}
    // ① 最常见：window.DataManager
    if (window.DataManager && window.DataManager.Shared) {
      var u = window.DataManager.Shared().userid;
      if (u && String(u) !== '-1') return String(u);
    }
    // ② localStorage / sessionStorage
    var keys = ['userid','userId','USERID','uid','USER_ID'];
    for (var i = 0; i < keys.length; i++) {
      try {
        var v = localStorage.getItem(keys[i]) || sessionStorage.getItem(keys[i]);
        if (v && v !== '-1' && /^[0-9]+$/.test(v)) return v;
      } catch(e){}
    }
    // ③ 扫描全局对象（Egret 可能挂在别的名字上）
    for (var k in window) {
      try {
        var o = window[k];
        if (o && typeof o === 'object' && o.userid !== undefined) {
          var s2 = String(o.userid);
          if (s2 !== '-1' && /^[0-9]+$/.test(s2)) return s2;
        }
      } catch(e){}
    }
    return '';
  } catch(e) { return ''; }
})();
"""

/**
 * Egret 3D 场景修复
 *
 * 【问题】
 *   虚拟图书馆用 Egret（白鹭）引擎渲染 1280×720 横屏 3D 场景。
 *   在 WebView 里有两个坑：
 *     ① 容器 div 高度算成 0（body/html 没设 100%），Canvas 不渲染 → 全黑
 *     ② Egret 按竖屏比例初始化，stage 尺寸错误
 *
 * 【做法】
 *   1. 强制 html/body/.egret-player 占满并给明确尺寸
 *   2. 触发 window resize，让 Egret 重新计算 stage
 *   3. 若 canvas 尺寸为 0，手动设置并按屏幕比例调整
 *   4. 兜底：拦下 Egret 的 scaleMode，改成等宽缩放
 */
private const val EGRET_FIX_JS = """
(function(){
  try {
    var w = window.innerWidth || document.documentElement.clientWidth;
    var h = window.innerHeight || document.documentElement.clientHeight;

    // ① 强制布局占满
    var style = document.getElementById('__idut_egret');
    if (!style) {
      style = document.createElement('style');
      style.id = '__idut_egret';
      style.innerHTML = ''
        + 'html,body{margin:0;padding:0;width:100%;height:100%;overflow:hidden;background:#000;}'
        + '.egret-player{width:100%!important;height:100%!important;position:absolute;left:0;top:0;}'
        + 'canvas{display:block!important;}';
      (document.head || document.documentElement).appendChild(style);
    }

    // ② 给容器明确尺寸
    var player = document.querySelector('.egret-player');
    if (player) {
      // 必须给**绝对像素高度**：父元素的百分比高度链断了（body/html 未定高），
      // 用 100% 会算出 0，这就是黑屏的直接原因。
      player.style.position = 'absolute';
      player.style.left = '0';
      player.style.top = '0';
      player.style.width = w + 'px';
      player.style.height = h + 'px';
      player.style.minHeight = h + 'px';
      player.setAttribute('data-scale-mode', 'exactFit');
      player.setAttribute('data-content-width', String(w));
      player.setAttribute('data-content-height', String(h));
    }

    // 强制 html/body 定高，修复百分比链
    document.documentElement.style.height = h + 'px';
    document.body.style.height = h + 'px';
    document.body.style.margin = '0';
    document.body.style.padding = '0';

    // ③ 修 canvas 尺寸
    var cs = document.getElementsByTagName('canvas');
    for (var i = 0; i < cs.length; i++) {
      var c = cs[i];
      if (c.width <= 1 || c.height <= 1) {
        c.width = w;
        c.height = h;
      }
      c.style.width = '100%';
      c.style.height = '100%';
    }

    // ④ 触发 resize，让 Egret 重算 stage
    window.dispatchEvent(new Event('resize'));

    // ⑤ 诊断信息
    var info = [];
    // WebGL 支持
    try {
      var tc = document.createElement('canvas');
      var gl = tc.getContext('webgl') || tc.getContext('experimental-webgl');
      info.push('webgl=' + (gl ? 'YES' : 'NO'));
    } catch(e) { info.push('webgl=ERR'); }

    // Egret 全局
    info.push('egret=' + (window.egret ? 'YES' : 'NO'));
    info.push('eui=' + (window.eui ? 'YES' : 'NO'));
    info.push('main=' + (window.Main ? 'YES' : 'NO'));

    // canvas 详细
    if (cs.length) {
      info.push('canvasW=' + cs[0].width + ' canvasH=' + cs[0].height);
      info.push('canvasCss=' + cs[0].style.width + 'x' + cs[0].style.height);
    }

    // 页面里的错误提示元素
    var errEl = document.querySelector('.egret-player');
    if (errEl) info.push('playerH=' + errEl.offsetHeight);



    return 'ok w=' + w + ' h=' + h + ' | ' + info.join(' ');
  } catch(e) { return 'err:' + e.message; }
})();
"""

/**
 * 拦截「请使用微信客户端或i大工客户端进入」弹窗
 *
 * 三重保险：
 *   ① 覆盖 mh_dialogShow（此时 mhdialog.js 已加载，不会被重置）
 *   ② 用 CSS 强制隐藏遮罩层 mh_layer 和对话框 mhdialog
 *   ③ 用 MutationObserver 监听，一旦出现就立刻隐藏
 *
 * 同时补上 Whistle 容器协议，让页面认为自己在 i大工 客户端里。
 */
private const val KILL_DIALOG_JS = """
(function(){
  try {
    // ① 覆盖弹窗函数
    var noop = function(){ return true; };
    window.mh_dialogShow = noop;
    window.mh_alert = noop;
    window.mh_warning = noop;

    // ② 补 Whistle 容器协议（页面用它判断是不是 i大工 客户端）
    window.WeixinJSBridge = window.WeixinJSBridge || { invoke: function(){} };
    window.__nativeWhistleProxy = window.__nativeWhistleProxy || {
      invoke: function(){},
      call: function(){}
    };
    window.JSNativeProxy = window.JSNativeProxy || {
      invoke: function(){},
      call: function(){}
    };
    if (!window.Whistle) {
      window.Whistle = {
        __onReady: function(){},
        __onScanCallback: function(){},
        getVersion: function(){ return { whistle_version: '3.3.12' }; },
        checkJsApi: function(o){ if(o && o.success) o.success({checkResult:{}}); },
        notifyUser: noop,
        httpRequestData: noop,
        startNativePage: noop,
        closeWindow: noop,
        getNetworkType: function(o){ if(o && o.success) o.success({networkType:'wifi'}); },
        getDeviceId: function(o){ if(o && o.success) o.success({deviceId:'android'}); },
        setOrientation: noop,
        configApp: function(){ return true; }
      };
    } else {
      window.Whistle.configApp = function(){ return true; };
      window.Whistle.__onReady = function(){};
    }

    // ③ CSS 强制隐藏弹窗层
    var css = document.createElement('style');
    css.id = '__idut_kill_dialog';
    css.innerHTML = '#mh_layer, #mhdialog, .mh_layer, .mh_dialog { display: none !important; visibility: hidden !important }';
    if (!document.getElementById('__idut_kill_dialog')) {
      (document.head || document.documentElement).appendChild(css);
    }

    // ④ 监听 DOM，出现就隐藏
    if (!window.__idutObserver) {
      window.__idutObserver = new MutationObserver(function(){
        ['mh_layer','mhdialog'].forEach(function(id){
          var el = document.getElementById(id);
          if (el && el.style.display !== 'none') {
            el.style.display = 'none';
            el.style.visibility = 'hidden';
          }
        });
      });
      window.__idutObserver.observe(document.body, {
        childList: true, subtree: true, attributes: true,
        attributeFilter: ['style','class']
      });
    }

    return 'ok';
  } catch(e) { return 'err:' + e.message; }
})();
"""

/**
 * 微哨 UA 后缀
 *
 * 官方 i大工 的做法是：用 WebView 的**系统默认 UA**，在末尾追加这段标记。
 * 不能硬编码成某个固定机型的完整 UA——那样 UA 里的机型会和设备指纹对不上，
 * 容易被风控判定为伪造客户端。
 */
private const val WEISHAO_UA_SUFFIX = " weishao(3.3.12.75026)"

/**
 * 通用网页容器
 *
 * 用于打开校园各项服务（图书馆、办事大厅、玉兰卡…）。
 *
 * 关键点：
 *   CookieManager 是全局单例，所有 WebView 共享 Cookie。
 *   所以只要用户登录过一次，打开这些站点都是**已登录状态**，
 *   不会再弹 CAS 登录页。
 */
@SuppressLint("SetJavaScriptEnabled")
/**
 * 处理 window.open 抛出来的 URL
 *
 * @return true 表示已由自己消费（外部唤起 or 已转交主窗口），
 *         调用方应 stopLoading；false 表示不是 http(s)，让系统自己处理。
 */
private fun handlePopupUrl(
    context: android.content.Context,
    url: String,
    onHttp: ((String) -> Unit)? = null
): Boolean {
    val scheme = runCatching { android.net.Uri.parse(url).scheme ?: "" }
        .getOrDefault("")
        .lowercase()

    // weixin:// alipays:// tel: mailto: 等 → 交给系统
    if (scheme !in listOf("http", "https", "about", "javascript", "data", "")) {
        runCatching {
            context.startActivity(
                android.content.Intent(
                    android.content.Intent.ACTION_VIEW,
                    android.net.Uri.parse(url)
                ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }.onFailure {
            android.util.Log.w("IDUT_URL", "外部唤起失败: $url", it)
        }
        return true
    }

    if (scheme == "http" || scheme == "https") {
        onHttp?.invoke(url)
        return true
    }
    return false
}

@Composable
fun WebPageScreen(
    url: String,
    title: String,
    onBack: () -> Unit,
    /**
     * 该站点在 CAS 中注册的 service 地址。
     *
     * 传入后，打开前会先用 CASTGC 换一张 ST 票据，
     * 拼成 `<service>?ticket=ST-xxx` 直接免密进入，
     * 用户看不到登录页。
     *
     * 不传则直接打开原 URL（依赖 Cookie 共享）。
     */
    casService: String? = null,
    /**
     * 是否自动填充微哨登录表单（api.m.dlut.edu.cn）。
     *
     * 该站点支持 username/password 直接 POST 登录，
     * 我们有保存的凭证时可以自动完成，用户无感。
     */
    autoFillWeishao: Boolean = false,
    /**
     * 使用 i大工 客户端 UA。
     *
     * 玉兰卡（card.m.dlut.edu.cn）会检测 UA，
     * 非微信/i大工 客户端会弹出「请使用微信客户端或i大工客户端进入」。
     * 置为 true 可绕过该校验。
     */
    useIdagongUa: Boolean = false
) {
    val context = LocalContext.current
    var webView by remember { mutableStateOf<WebView?>(null) }
    var progress by remember { mutableIntStateOf(0) }
    // 教务 uniapp 白屏降级只做一次，避免循环
    var jxglFallbackDone by remember { mutableStateOf(false) }
    var currentUrl by remember { mutableStateOf(url) }
    var pageTitle by remember { mutableStateOf(title) }
    // 实际加载地址（可能已带 ticket）
    var loadTarget by remember { mutableStateOf<String?>(null) }

    // ★ 系统返回键：网页能后退就后退，否则关闭网页回到 App 页面
    androidx.activity.compose.BackHandler(enabled = true) {
        if (webView?.canGoBack() == true) {
            webView?.goBack()
        } else {
            onBack()
        }
    }

    // ★ 虚拟图书馆是 3D 横屏场景，进入时自动切横屏
    val activity = context as? android.app.Activity
    val isEgretPage = url.contains("smart.lib.dlut.edu.cn")
    androidx.compose.runtime.DisposableEffect(url) {
        if (isEgretPage && activity != null) {
            activity.requestedOrientation =
                android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE

            // ★ 沉浸式全屏：隐藏状态栏与导航栏
            //   图书馆 3D 场景需要真正的全屏（横屏下总高度很宝贵）
            runCatching {
                val window = activity.window
                androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
                val controller = androidx.core.view.WindowInsetsControllerCompat(
                    window, window.decorView
                )
                controller.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
                // ★ 不允许边缘上滑唤出系统栏
                //   全面屏手势下上滑本身就是"回桌面"，两者会冲突，
                //   所以这里设为 BEHAVIOR_DEFAULT（不响应唤出手势）。
                controller.systemBarsBehavior =
                    androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_DEFAULT
            }
            android.util.Log.i("IDUT_WEB", "图书馆：已切换横屏 + 沉浸全屏")
        }

        onDispose {
            if (isEgretPage && activity != null) {
                activity.requestedOrientation =
                    android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED

                // ── 退出时恢复系统栏，必须和 App 的 edge-to-edge 一致 ──
                //
                //   ★ 之前这里写的是 setDecorFitsSystemWindows(window, true)，
                //     那是错的：MainActivity 用 enableEdgeToEdge() 启动，
                //     全 App 的前提就是 DecorFits = false。
                //     设成 true 会把内容压到状态栏下方，状态栏变回不透明，
                //     图标深浅也和内容对不上 —— 这就是退出后状态栏异常的原因。
                //
                //   正确做法：恢复 false + show 系统栏 + 重置图标深浅。
                runCatching {
                    val window = activity.window
                    androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)

                    val controller = androidx.core.view.WindowInsetsControllerCompat(
                        window, window.decorView
                    )
                    // 恢复正常的系统栏行为（允许边缘上滑唤出）
                    controller.systemBarsBehavior =
                        androidx.core.view.WindowInsetsControllerCompat
                            .BEHAVIOR_DEFAULT
                    controller.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())

                    // ★ 图标深浅也要重置：图书馆是深色背景，
                    //   横屏期间若被系统改成浅色图标，退出后不重置就会
                    //   在白色背景上出现白图标（看不见）
                    val appIsDark = (activity.resources.configuration.uiMode and
                        android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
                        android.content.res.Configuration.UI_MODE_NIGHT_YES
                    controller.isAppearanceLightStatusBars = !appIsDark
                    controller.isAppearanceLightNavigationBars = !appIsDark
                }
            }
        }
    }

    // ── 打开页面前：先注入全部登录态 ──
    //
    //   ★ 这是"所有页面都进不去"的根因。
    //
    //   参考 my-dut 的 WebActivity：加载页面前先做三件事：
    //     1. SessionRefresher.ensure   —— CAS 票过期就换
    //     2. SessionRefresher.ensureSkey —— skey 过期就续
    //     3. AuthManager.injectSession —— whistlekey + TGT 写入 CookieManager
    //   然后才 loadUrl。
    //
    //   我们有 WhistleSession.injectAll（whistlekey + TGT 注入），
    //   但 WebPageScreen 从来没调它。页面打开时没有 whistlekey Cookie，
    //   JS 调 service.m.dlut.edu.cn 的接口全 401，
    //   表现就是按钮变灰、内容空白、"下一步"点了没反应。
    // 会话注入加 5 分钟缓存，避免每次打开页面都做网络请求
    var lastSessionInject by remember { mutableStateOf(0L) }

    LaunchedEffect(url) {
        val now = System.currentTimeMillis()
        if (now - lastSessionInject < 5 * 60 * 1000L) {
            android.util.Log.i("IDUT_WEB", "会话注入跳过（5分钟内已注入）")
            return@LaunchedEffect
        }
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                kotlinx.coroutines.withTimeoutOrNull(3_000) {
                    com.dlut.idut.data.SessionRefresher.ensure(context)
                    com.dlut.idut.data.SessionRefresher.ensureSkey(context)
                }
                com.dlut.idut.data.WhistleSession.injectAll(context)
                lastSessionInject = now
                android.util.Log.i("IDUT_WEB", "会话已注入")
            }.onFailure {
                android.util.Log.w("IDUT_WEB", "会话注入失败", it)
            }
        }
    }

    // 预览：先用 CASTGC 换票，得到带 ticket 的免密地址
    LaunchedEffect(url, casService) {
        loadTarget = if (casService != null) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                // 先注入会话，再换票
                runCatching { com.dlut.idut.data.WhistleSession.injectAll(context) }
                val ticket = com.dlut.idut.data.AuthRenewer.casLogin(casService)
                if (ticket != null) {
                    android.util.Log.i("IDUT_WEB", "免密进入 $title: ticket=${ticket.take(20)}…")

                    // ★ 关键：先用 ticket 在 WebView 里完成一次握手建立会话，
                    //   然后打开**干净的** service 地址（不带 ticket）。
                    //   否则 URL 里残留的已消费 ticket 会让页面内部的 AJAX 重新校验失败。
                    val sep = if (casService.contains("?")) "&" else "?"
                    val handshake = "$casService${sep}ticket=$ticket"

                    // 静默请求一次，让服务端把会话写进 Cookie
                    runCatching {
                        val conn = (java.net.URL(handshake).openConnection()
                                as java.net.HttpURLConnection)
                        conn.instanceFollowRedirects = true
                        conn.connectTimeout = 12000
                        conn.readTimeout = 15000
                        val ck = android.webkit.CookieManager.getInstance()
                            .getCookie(casService) ?: ""
                        if (ck.isNotBlank()) {
                            conn.setRequestProperty("Cookie", ck)
                        }
                        conn.responseCode   // 触发请求

                        // ★ 关键：把服务端下发的 Set-Cookie 写回 WebView
                        //   图书馆、教务这类站点换票后会下发自己的会话 Cookie，
                        //   不回写的话 WebView 打开时没有会话，又会跳回登录页。
                        val setCookies = conn.headerFields.entries
                            .firstOrNull { it.key.equals("Set-Cookie", ignoreCase = true) }
                            ?.value.orEmpty()
                        val cm = android.webkit.CookieManager.getInstance()
                        setCookies.forEach { raw ->
                            // 每条都写到 service 的 host 上（保留 Path 属性）
                            runCatching { cm.setCookie(casService, raw) }
                        }
                        if (setCookies.isNotEmpty()) {
                            android.util.Log.i("IDUT_WEB", "握手写入 ${setCookies.size} 条 Cookie")
                        }
                        cm.flush()

                        conn.inputStream?.close()

                        // 跟随一次重定向，确保会话真正建立
                        runCatching {
                            val cd = conn.headerFields.entries
                                .firstOrNull {
                                    it.key.equals("Location", ignoreCase = true)
                                }?.value?.firstOrNull()
                            if (!cd.isNullOrBlank()) {
                                val finalUrl = java.net.URL(java.net.URL(handshake), cd)
                                val c2 = (finalUrl.openConnection()
                                        as java.net.HttpURLConnection)
                                c2.instanceFollowRedirects = true
                                c2.connectTimeout = 12000
                                c2.readTimeout = 15000
                                val ck2 = android.webkit.CookieManager.getInstance()
                                    .getCookie(casService) ?: ""
                                if (ck2.isNotBlank()) c2.setRequestProperty("Cookie", ck2)
                                c2.responseCode
                                c2.headerFields.entries
                                    .firstOrNull {
                                        it.key.equals("Set-Cookie", ignoreCase = true)
                                    }?.value.orEmpty()
                                    .forEach { raw ->
                                        runCatching { cm.setCookie(casService, raw) }
                                    }
                                c2.inputStream?.close()
                                c2.disconnect()
                                cm.flush()
                            }
                        }

                        conn.disconnect()
                    }

                    // 打开干净的首页，靠 Cookie 维持登录态
                    casService
                } else {
                    android.util.Log.w("IDUT_WEB", "换票失败，直接打开 $url")
                    url
                }
            }
        } else {
            url
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(
                if (url.contains("smart.lib.dlut.edu.cn")) androidx.compose.ui.graphics.Color.Black
                else MaterialTheme.colorScheme.background
            )
    ) {
        // ===== 顶栏 =====
        //   Egret 3D 场景（图书馆）横屏满屏时，顶栏会挤占画面高度，
        //   所以这里压成一行极简条（只用图标按钮，无标题）。
        // Egret 3D 场景（图书馆）：完全全屏，不显示任何 App 顶栏
        // 返回靠系统手势（侧滑），刷新用系统下拉或重新进入
        if (isEgretPage) {
            // 什么都不渲染，直接让网页铺满
        } else {
        Surface(color = MaterialTheme.colorScheme.surface) {
            Column {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 4.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = {
                        if (webView?.canGoBack() == true) webView?.goBack() else onBack()
                    }) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            "返回",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            pageTitle,
                            fontSize = 15.sp,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            currentUrl.substringAfter("://").substringBefore("/"),
                            fontSize = 10.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = { webView?.reload() }) {
                        Icon(
                            Icons.Filled.Refresh,
                            "刷新",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (progress in 1..99) {
                    LinearProgressIndicator(
                        progress = { progress / 100f },
                        modifier = Modifier.fillMaxWidth().height(2.dp),
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
        }

        // ===== 网页 =====
        if (loadTarget == null) {
            Box(Modifier.fillMaxSize().weight(1f), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(
                    modifier = Modifier.size(28.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            return@Column
        }

        AndroidView(
            modifier = Modifier
                .fillMaxSize()
                .weight(1f)
                // ★ 明确声明：本组件自己消费所有触摸事件，
                //   不让外层 Pager / 侧滑返回抢走（图书馆 3D 滑动选座需要）。
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            awaitPointerEvent()
                        }
                    }
                },
            factory = { ctx ->
                WebView(ctx).apply {
                    // ── 先把 WebView 自身背景刷成页面底色 ──
                    //
                    //   WebView 默认背景是纯白，页面加载完成前会先画这块白底，
                    //   暗色模式下就是一道白光。必须在创建时就改掉，
                    //   否则 setBackgroundColor 要等 onPageStarted 才生效。
                    @SuppressLint("SetJavaScriptEnabled")
                    val darkPage = (ctx.resources.configuration.uiMode and
                        android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
                        android.content.res.Configuration.UI_MODE_NIGHT_YES
                    setBackgroundColor(
                        if (darkPage) android.graphics.Color.BLACK
                        else android.graphics.Color.WHITE
                    )

                    // ★ 虚拟图书馆是 Egret 3D 场景（固定 1280×720 横屏）。
                    //   WebView 若按竖屏宽度初始化，Egret 算不出缩放比，Canvas 变 0 → 全黑。
                    //   这里给它一个 1280 宽的虚拟视口，再用 setInitialScale
                    //   缩到屏幕宽度，让它按横向布局渲染。
                    val isEgret = url.contains("smart.lib.dlut.edu.cn")
                    if (isEgret) {
                        // 让页面以为自己有 1280px 宽（横屏桌面级视口）
                        setInitialScale(1)
                        settings.useWideViewPort = true
                        settings.loadWithOverviewMode = true
                    }

                    settings.apply {
                        javaScriptEnabled = true

                        // ── 暗色模式：网页跟着反色，避免白底刺眼 ──
                        //   FORCE_DARK_STRATEGY 只影响「没适配暗色的网页」，
                        //   自带 prefers-color-scheme 的站点会自己响应，不受影响。
                        if (android.os.Build.VERSION.SDK_INT >= 33) {
                            if (darkPage) {
                                settings.isAlgorithmicDarkeningAllowed = true
                            }
                        } else if (android.os.Build.VERSION.SDK_INT >= 29) {
                            // API 29-32 走旧的 forceDark
                            @Suppress("DEPRECATION")
                            run {
                                android.webkit.WebSettings::class.java
                                forceDark = if (darkPage) {
                                    android.webkit.WebSettings.FORCE_DARK_ON
                                } else {
                                    android.webkit.WebSettings.FORCE_DARK_OFF
                                }
                            }
                        }
                        domStorageEnabled = true
                        databaseEnabled = true
                        loadsImagesAutomatically = true
                        mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                        // 启用缓存，重复打开同一页面时不重新下载
                        cacheMode = WebSettings.LOAD_DEFAULT
                        // ★ 微信支付靠 window.open 唤起 weixin://，
                        //   必须开启多窗口 + 允许 JS 打开窗口，否则点了没反应。
                        setSupportMultipleWindows(true)
                        javaScriptCanOpenWindowsAutomatically = true
                        // ───────── UA 策略（与 i大工 一致）─────────
                        //
                        // ★ 关键：不能硬编码桌面 UA！
                        //   学校系统（教务、办事大厅）看到桌面 UA 会下发 PC 布局，
                        //   手机上就变成「左边一条、要横着拖」的灾难。
                        //   i大工 的做法是保留 WebView 默认 UA，但清掉两个标记：
                        //     ; wv           → 暴露"这是嵌入式 WebView"
                        //     Version/x.y    → 老式 WebView 标识
                        //   清掉后服务端会按普通手机浏览器下发移动端页面。
                        //
                        // ★ 玉兰卡则必须额外追加 weishao 标记，否则 dkywcommon.js
                        //   判定不是 i大工 客户端，直接跳错误页。
                        userAgentString = if (useIdagongUa) {
                            android.webkit.WebSettings.getDefaultUserAgent(context)
                                .trim() + WEISHAO_UA_SUFFIX
                        } else {
                            android.webkit.WebSettings.getDefaultUserAgent(context)
                                .trim()
                                .replace("; wv", "")
                                .replace(Regex(" Version/\\d+\\.\\d+"), "")
                                .trim()
                        }
                        // ── viewport 策略 ──
                        //
                        //   ★ 教务 uniapp 白屏的根因就在这里。
                        //
                        //   loadWithOverviewMode=true 会让 WebView 先按"桌面宽度"
                        //   排版再整体缩放，页面的视口高度变得不确定。
                        //   uniapp 的 <web-view> 组件靠父容器 clientHeight 算高度，
                        //   拿到 0 → iframe 高度也变成 0 → 内容加载了但看不见。
                        //
                        //   实测日志：
                        //     UNI-WEB-VIEW  w=360 h=0
                        //     IFRAME        w=360 h=0   ← src 正常，就是没高度
                        //
                        //   现在：不用 overview，让页面按设备真实视口排版，
                        //   vh / 100% 这类高度计算才准确。
                        useWideViewPort = true
                        loadWithOverviewMode = false

                        setSupportZoom(true)
                        builtInZoomControls = true
                        displayZoomControls = false
                        textZoom = 100
                        // 允许混合内容（很多校园站还是 http）
                        mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                        // 允许 JS 自动打开窗口（部分校园站点需要）
                        javaScriptCanOpenWindowsAutomatically = true
                        displayZoomControls = false

                        // ★ 虚拟图书馆（smart.lib）是 Egret 引擎的 3D 场景：
                        //   固定 1280×720 横屏 + WebGL 渲染，竖屏下 Canvas 尺寸为 0 → 全黑。
                        //   这里放宽视口与缩放，并允许加载跨域 3D 资源。
                        if (url.contains("smart.lib.dlut.edu.cn")) {
                            useWideViewPort = true
                            loadWithOverviewMode = true
                            builtInZoomControls = false
                            setSupportZoom(false)
                            allowFileAccess = true
                            allowContentAccess = true
                            mediaPlaybackRequiresUserGesture = false
                            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                            domStorageEnabled = true
                            databaseEnabled = true
                        }
                    }

                    // 共享全局 Cookie，保持登录态
                    CookieManager.getInstance().setAcceptCookie(true)
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

                    // ★ 接收图书馆 userid（用于预约状态轮询）
                    if (url.contains("smart.lib.dlut.edu.cn")) {
                        val appCtx = context.applicationContext
                        addJavascriptInterface(object {
                            @android.webkit.JavascriptInterface
                            fun probe(info: String) {
                                android.util.Log.i("IDUT_SEAT_PROBE", info)
                            }
                        }, "__idutProbe")
                        addJavascriptInterface(object {
                            @android.webkit.JavascriptInterface
                            fun save(uid: String) {
                                android.util.Log.i("IDUT_SEAT", "拿到 userid=$uid")
                                appCtx.getSharedPreferences(
                                    "lib_seat", android.content.Context.MODE_PRIVATE
                                ).edit().putString("userid", uid).apply()
                            }
                        }, "__idutSaveUserId")
                    }

                    // ★★ 注册微哨原生桥（玉兰卡 H5 的必需条件）
                    //    whistle.js 会检测 __nativeWhistleProxy / JSNativeProxy，
                    //    这两个对象只能通过 addJavascriptInterface 注入，
                    //    JS 伪造的普通对象会被 configApp 握手识破。
                    if (useIdagongUa) {
                        val bridge = WhistleBridge(this)
                        addJavascriptInterface(bridge, "__nativeWhistleProxy")
                        addJavascriptInterface(bridge, "JSNativeProxy")
                        android.util.Log.i("IDUT_WEB", "已注册微哨原生桥")
                    }

                    webViewClient = object : WebViewClient() {
                        override fun onPageStarted(view: WebView, u: String, favicon: android.graphics.Bitmap?) {
                            super.onPageStarted(view, u, favicon)
                            android.util.Log.i("IDUT_URL", "▶ 开始加载: $u")

                            // ★ 在页面 JS 执行前覆盖 navigator.userAgent
                            //   card.m 的检测读 window.navigator.userAgent，
                            //   某些 WebView 版本上 userAgentString 不会立即生效，
                            //   这里用 defineProperty 强制覆盖。
                            if (useIdagongUa) {
                                val realUa = android.webkit.WebSettings.getDefaultUserAgent(
                                    view.context
                                ).trim() + WEISHAO_UA_SUFFIX
                                val quoted = org.json.JSONObject.quote(realUa)
                                val js = """
                                    (function(){
                                      try{
                                        Object.defineProperty(navigator,'userAgent',{
                                          get:function(){return $quoted;},
                                          configurable:true
                                        });
                                        Object.defineProperty(navigator,'appVersion',{
                                          get:function(){return $quoted;},
                                          configurable:true
                                        });
                                      }catch(e){}
                                    })();
                                """.trimIndent()
                                view.evaluateJavascript(js, null)
                            }
                        }

                        override fun shouldOverrideUrlLoading(
                            view: WebView,
                            request: WebResourceRequest
                        ): Boolean {
                            val u = request.url.toString()
                            android.util.Log.i("IDUT_URL", "→ 跳转: $u")

                            // ★ 微哨登录后跳到 card.m 时可能丢失 openid 参数，
                            //   此时从 Cookie 或页面里补上，否则玉兰卡会返回 errorPage
                            if (u.contains("card.m.dlut.edu.cn") &&
                                !u.contains("openid=") && !u.contains("code=")
                            ) {
                                android.util.Log.w("IDUT_URL", "⚠ 跳到 card.m 但缺少 openid/code")
                            }
                            // ★ 非 http(s) 协议必须交给系统 Intent 处理。
                            //
                            //   之前直接 `return !u.startsWith("http")` —— 只是拦住了请求，
                            //   但没有真的把它交给系统，所以微信支付（weixin://）
                            //   点了没反应。必须显式 startActivity。
                            if (!u.startsWith("http")) {
                                runCatching {
                                    val ctx = view.context
                                    val intent = android.content.Intent(
                                        android.content.Intent.ACTION_VIEW,
                                        android.net.Uri.parse(u)
                                    ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                                    ctx.startActivity(intent)
                                    android.util.Log.i("IDUT_URL", "✓ 已唤起外部应用: $u")
                                }.onFailure {
                                    android.util.Log.e("IDUT_URL", "✗ 无法唤起 $u", it)
                                }
                                return true
                            }
                            return false
                        }

                        override fun onPageFinished(view: WebView, u: String) {
                            super.onPageFinished(view, u)
                            android.util.Log.i("IDUT_URL", "✓ 完成: $u")
                            currentUrl = u
                            CookieManager.getInstance().flush()

                            // ── 教务 uniapp 白屏修复 ──
                            //
                            //   实测（Pixel 5 / Android 14）：
                            //     vh=692  docH=692  bodyH=44   ← body 塌成 44px
                            //     UNI-APP→44, UNI-PAGE-WRAPPER→0, IFRAME→0
                            //   JS 无报错。
                            //
                            //   根因：uniapp 的 .uni-app--maxwidth 依赖
                            //   html/body 是 100% 高度，但学校这份 CSS 没写，
                            //   在 WebView 里 body 只按内容撑到顶栏那么高（44px），
                            //   往下所有 flex:1 的子树全塌成 0。
                            //
                            //   修复：注入一段 CSS 把 html/body/#app 撑满视口，
                            //   不动页面任何逻辑，只是补上它缺的高度基准。
                            if (u.contains("jxgl.dlut.edu.cn") && u.contains("/uniapp/")) {
                                // 多次注入：uniapp 的 JS 会在不同时机重算高度
                                // 一次性注入会被覆盖，持续注入 + MutationObserver 双保险
                                for (delay in listOf(0L, 500L)) {
                                    view.postDelayed({
                                        view.evaluateJavascript(FIX_UNIAPP_HEIGHT_JS, null)
                                    }, delay)
                                }

                                // 把真实 DOM 结构 dump 到文件，一次性看清全貌
                                view.postDelayed({
                                    view.evaluateJavascript(PROBE_DOM_JS) { r ->
                                        runCatching {
                                            val f = java.io.File(
                                                view.context.getExternalFilesDir(null),
                                                "dom_probe.txt"
                                            )
                                            f.writeText(r)
                                            android.util.Log.i(
                                                "IDUT_DIAG",
                                                "DOM 已写入 ${f.absolutePath} (${r.length} chars)"
                                            )
                                        }.onFailure {
                                            android.util.Log.e("IDUT_DIAG", "写文件失败", it)
                                        }
                                    }
                                }, 2200)
                            }



                            // ★ 微哨页面：优先用原生 whistlekey 登录态
                            //   若已有 whistlekey，直接跳玉兰卡，无需走网页登录
                            if (autoFillWeishao && u.contains("api.m.dlut.edu.cn")) {
                                val cm = CookieManager.getInstance()
                                val ck = cm.getCookie("https://service.m.dlut.edu.cn") ?: ""
                                if (ck.contains("whistlekey=")) {
                                    android.util.Log.i("IDUT_WEB", "已有 whistlekey，直接进入玉兰卡")
                                    view.loadUrl(com.dlut.idut.CampusLinks.CARD_HOME)
                                    return
                                }
                            }

                            // ★ 微哨登录页：自动填入账号密码并提交
                            if (autoFillWeishao && (u.contains("api.m.dlut.edu.cn/login") ||
                                        u.contains("api.m.dlut.edu.cn/oauth/authorize"))
                            ) {
                                val cred = com.dlut.idut.data.CredentialStore.load(view.context)
                                if (cred != null) {
                                    val (un, pw) = cred
                                    val uq = org.json.JSONObject.quote(un)
                                    val pq = org.json.JSONObject.quote(pw)

                                    // 微哨的按钮启用状态绑定在 keyup 事件上，
                                    // 只改 value 不会触发，必须派发 input + keyup + change
                                    val js = """
                                        (function(){
                                          try{
                                            var f=document.getElementById('formmobile')||document.getElementById('formpc');
                                            if(!f) return 'nofom';
                                            var u=document.getElementById('username');
                                            var p=document.getElementById('password');
                                            if(!u||!p) return 'noinput';

                                            function fire(el,v){
                                              var setter=Object.getOwnPropertyDescriptor(
                                                window.HTMLInputElement.prototype,'value').set;
                                              setter.call(el,v);
                                              ['input','keyup','keydown','change','blur'].forEach(function(t){
                                                el.dispatchEvent(new Event(t,{bubbles:true}));
                                              });
                                            }
                                            fire(u,$uq);
                                            fire(p,$pq);

                                            var btn=document.getElementById('submit');
                                            var btnpc=document.getElementById('btnpc');
                                            [btn,btnpc].forEach(function(b){
                                              if(b){
                                                b.removeAttribute('disabled');
                                                b.setAttribute('style','background:#0073bd');
                                                b.disabled=false;
                                              }
                                            });

                                            // 不用 f.submit()（WebView 里常被拦截），
                                            // 改为真实点击按钮，走页面原有的 submit 流程
                                            setTimeout(function(){
                                              var target = btn || btnpc;
                                              if(target){
                                                target.click();
                                              } else {
                                                try{ f.submit(); }catch(e){}
                                              }
                                            }, 400);
                                            return 'ok';
                                          }catch(e){ return 'err:'+e; }
                                        })()
                                    """.trimIndent()

                                    view.evaluateJavascript(js) { r ->
                                        android.util.Log.i("IDUT_WEB", "微哨自动填充结果: $r")
                                    }
                                } else {
                                    android.util.Log.w("IDUT_WEB", "微哨登录页：未保存凭证，需手动输入")
                                }
                            }

                            // ★ Egret 3D 场景（虚拟图书馆）修复
                            //   问题：容器尺寸为 0 或竖屏比例，Egret 不渲染。
                            //   做法：强制容器占满、按可用尺寸重算 stage，并触发 resize。
                            if (url.contains("smart.lib.dlut.edu.cn")) {
                                view.postDelayed({
                                    view.evaluateJavascript(EGRET_FIX_JS) { r ->
                                        android.util.Log.i("IDUT_WEB", "Egret 修复: $r")
                                    }
                                }, 500)

                                // 轮询读 userid：Egret 初始化 + 登录需要时间，
                                // 每 2 秒试一次，拿到就停
                                var uidTries = 0
                                fun pollUid() {
                                    if (uidTries >= 20) return
                                    uidTries++
                                    view.evaluateJavascript(READ_UID_JS) { raw ->
                                        val uid = raw?.trim()?.trim('"').orEmpty()
                                        if (uid.matches(Regex("""\d+""")) && uid != "-1") {
                                            android.util.Log.i("IDUT_SEAT", "✓ userid=$uid")
                                            val ctx2 = view.context.applicationContext
                                            ctx2.getSharedPreferences(
                                                "lib_seat",
                                                android.content.Context.MODE_PRIVATE
                                            ).edit().putString("userid", uid).apply()
                                            // 立刻拉一次预约状态
                                            com.dlut.idut.data.LibrarySeatPoller.start(ctx2)
                                        } else {
                                            view.postDelayed({ pollUid() }, 2000)
                                        }
                                    }
                                }
                                view.postDelayed({ pollUid() }, 2000)
                            }

                            // ★ 拦截"请使用微信客户端或i大工客户端进入"弹窗
                            //   放在 onPageFinished，此时 mhdialog.js 已加载完，
                            //   覆盖 mh_dialogShow 才不会被重新定义掉。
                            if (useIdagongUa) {
                                view.postDelayed({
                                    view.evaluateJavascript(KILL_DIALOG_JS) { r ->
                                        android.util.Log.i("IDUT_WEB", "弹窗拦截: $r")
                                    }
                                }, 300)
                            }

                            // 内容宽度超出屏幕时，按比例整体缩放（适配 PC 版校园系统）
                            view.postDelayed({
                                view.evaluateJavascript(
                                    "(function(){" +
                                        "try{" +
                                        "  var docW=Math.max(" +
                                        "    document.documentElement.scrollWidth||0," +
                                        "    document.body?document.body.scrollWidth:0);" +
                                        "  var vw=window.innerWidth||0;" +
                                        "  if(docW>vw && vw>0){" +
                                        "    var s=(vw/docW);" +
                                        "    if(s<1 && s>0.25){" +
                                        "      document.documentElement.style.zoom=s.toFixed(3);" +
                                        "    }" +
                                        "  }" +
                                        "  window.scrollTo(0,0);" +
                                        "}catch(e){}" +
                                        "})()", null
                                )
                            }, 900)

                            // 注入兼容性修复：
                            //   部分校园系统（如综合教学管理系统）用 PC 布局，
                            //   在窄屏下 body 高度塌陷导致内容不可见。
                            //   强制恢复滚动与最小宽度，并允许横向滚动。
                            view.postDelayed({
                                view.evaluateJavascript(
                                    "(function(){" +
                                        "try{" +
                                        "  var st=document.createElement('style');" +
                                        "  st.innerHTML='html,body{height:auto!important;min-height:100%!important;overflow:auto!important;}" +
                                        "  .e-home,.e-main,.e-content,.e-body{height:auto!important;min-height:auto!important;overflow:visible!important;}" +

                                        "  ';" +
                                        "  document.head.appendChild(st);" +
                                        "  window.scrollTo(0,0);" +
                                        "}catch(e){}" +
                                        "})()", null
                                )
                            }, 400)
                        }

                        override fun onReceivedError(
                            view: WebView,
                            request: WebResourceRequest,
                            error: android.webkit.WebResourceError
                        ) {
                            super.onReceivedError(view, request, error)
                        }
                    }

                    webChromeClient = object : WebChromeClient() {
                        // 把 JS 运行时错误露出来（白屏十有八九在这里）
                        override fun onConsoleMessage(
                            m: android.webkit.ConsoleMessage?
                        ): Boolean {
                            m ?: return false
                            val lvl = m.messageLevel()
                            if (lvl == android.webkit.ConsoleMessage.MessageLevel.ERROR) {
                                android.util.Log.e(
                                    "IDUT_JS",
                                    "${m.message()} @${m.sourceId()}:${m.lineNumber()}"
                                )
                            }
                            return false
                        }

                        // ★ 微信支付常通过 window.open("weixin://...") 唤起，
                        //   不开多窗口支持会静默失败。
                        override fun onCreateWindow(
                            view: WebView?,
                            isDialog: Boolean,
                            isUserGesture: Boolean,
                            resultMsg: android.os.Message?
                        ): Boolean {
                            // ── window.open / target=_blank 的处理 ──
                            //
                            //   教务、选课这类系统大量用 window.open
                            //   （「我的课表」「选课」「下一步」都是）。
                            //
                            //   ★ 之前的 bug：这里创建了一个脱离视图树的临时
                            //     WebView 接收 URL，它不显示、不渲染，
                            //     用户点「下一步」看起来就是完全没反应。
                            //
                            //   现在的策略：
                            //     · 拿到 popup 的 URL
                            //     · http/https → 直接在主 WebView 里加载（单窗口）
                            //     · 其他 scheme（weixin:// alipays:// 等）→ 外部唤起
                            //
                            //   单窗口而不是真弹窗：教务的流程是「点下一步 → 填表 →
                            //   提交 → 返回」，多窗口会让返回键行为混乱，
                            //   主窗口内跳转最顺手。
                            val ctx = view?.context ?: return false
                            val transport = resultMsg?.obj as? WebView.WebViewTransport
                                ?: return false

                            val receiver = WebView(ctx).apply {
                                webViewClient = object : WebViewClient() {
                                    override fun shouldOverrideUrlLoading(
                                        v: WebView,
                                        req: WebResourceRequest
                                    ): Boolean {
                                        val u = req.url.toString()
                                        android.util.Log.i("IDUT_URL", "→ popup: $u")
                                        return handlePopupUrl(ctx, u) { target ->
                                            android.util.Log.i("IDUT_URL", "→ 主窗口加载: $target")
                                            webView?.loadUrl(target)
                                        }
                                    }

                                    override fun onPageStarted(
                                        v: WebView,
                                        url: String?,
                                        favicon: android.graphics.Bitmap?
                                    ) {
                                        super.onPageStarted(v, url, favicon)
                                        url?.let { u ->
                                            if (handlePopupUrl(ctx, u) { target ->
                                                    webView?.loadUrl(target)
                                                }
                                            ) {
                                                v.stopLoading()
                                            }
                                        }
                                    }
                                }
                                // 不显示这个 WebView，只是借它拿到目标 URL
                                visibility = android.view.View.GONE
                            }

                            transport.webView = receiver
                            resultMsg.sendToTarget()
                            return true
                        }

                        // ★ 拦截 JS 原生弹窗（alert / confirm）
                        //   玉兰卡 H5 的「请使用微信客户端或i大工客户端进入」
                        //   就是通过 dialog 弹出来的，直接吞掉不显示。
                        override fun onJsAlert(
                            v: WebView?,
                            url: String?,
                            message: String?,
                            result: android.webkit.JsResult?
                        ): Boolean {
                            android.util.Log.i("IDUT_WEB", "拦截 JS alert: ${message?.take(60)}")
                            result?.confirm()   // 直接点确定，但不显示弹窗
                            return true
                        }

                        override fun onJsConfirm(
                            v: WebView?,
                            url: String?,
                            message: String?,
                            result: android.webkit.JsResult?
                        ): Boolean {
                            android.util.Log.i("IDUT_WEB", "拦截 JS confirm: ${message?.take(60)}")
                            result?.confirm()
                            return true
                        }

                        override fun onJsBeforeUnload(
                            v: WebView?,
                            url: String?,
                            message: String?,
                            result: android.webkit.JsResult?
                        ): Boolean {
                            result?.confirm()
                            return true
                        }

                        override fun onProgressChanged(v: WebView?, newProgress: Int) {
                            progress = newProgress
                        }

                        override fun onReceivedTitle(v: WebView?, t: String?) {
                            if (!t.isNullOrBlank()) pageTitle = t
                        }
                    }

                    webView = this
                    loadUrl(loadTarget ?: url)
                }
            }
        )

        // ── 加载遮罩：网页真正渲染出来之前盖住白屏 ──
        //
        //   进度到 100 只代表主文档加载完，DOM 还要排版一次，
        //   这中间仍会闪白。所以用一个 fadeOut 延迟 180ms 再消失，
        //   让「内容已就绪」和「遮罩消失」有个重叠，视觉上不会闪。
        val showLoading = progress < 100
        androidx.compose.animation.AnimatedVisibility(
            visible = showLoading,
            enter = androidx.compose.animation.fadeIn(
                androidx.compose.animation.core.tween(0)
            ),
            exit = androidx.compose.animation.fadeOut(
                androidx.compose.animation.core.tween(260)
            ),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(32.dp),
                        strokeWidth = 2.5.dp,
                        color = com.dlut.idut.ui.theme.IOSDesign.Blue
                    )
                    Spacer(Modifier.height(14.dp))
                    Text(
                        "正在加载…",
                        fontSize = 13.sp,
                        color = com.dlut.idut.ui.theme.secondaryLabelColor()
                    )
                }
            }
        }
    }
}

/**
 * 修复教务 uniapp 页面 body 高度塌陷
 *
 * 学校的 uniapp 产物缺了 html/body { height:100% } 这条基础样式。
 * 桌面浏览器会自动撑开，WebView 里则塌到顶栏高度（实测 44px），
 * 于是 uni-page-wrapper 下的 flex:1 子树全变 0 ——
 * 页面结构完整但完全看不见。
 *
 * 只补高度基准，不覆盖业务样式，也不改 JS 逻辑。
 */
private val FIX_UNIAPP_HEIGHT_JS: String = buildString {
    append("(function(){")
    append("try{")
    // 1. CSS 兜底：把整条高度链撑满
    append("if(!document.getElementById('__idut_fix_h')){")
    append("var st=document.createElement('style');st.id='__idut_fix_h';")
    append("st.textContent=")
    append("'html,body,uni-app,uni-page,uni-page-wrapper,uni-page-body'+")
    append("'{height:100%!important;min-height:100%!important;max-height:none!important;}'+")
    append("'.uni-app--maxwidth{height:100%!important;max-width:100%!important;}'+")
    append("'uni-page-wrapper,uni-page-body{flex:1 1 auto!important;height:auto!important;}';")
    append("(document.head||document.documentElement).appendChild(st);}")
    // 2. JS 直接写像素高度（覆盖 uniapp 自己算出的 0）
    append("var vh=window.innerHeight;")
    append("var els=['uni-app','uni-page','uni-page-wrapper','uni-page-body'];")
    append("for(var i=0;i<els.length;i++){")
    append("  var e=document.querySelector(els[i]);")
    append("  if(e){e.style.height=vh+'px';e.style.minHeight=vh+'px';}")
    append("}")
    // 3. iframe 也撑满
    append("var ifr=document.querySelectorAll('iframe');")
    append("for(var j=0;j<ifr.length;j++){")
    append("  ifr[j].style.height=vh+'px';ifr[j].style.minHeight=vh+'px';}")
    // 4. MutationObserver：uniapp 可能之后再算一次高度覆盖掉，持续维持
    append("if(!window.__idutMo){")
    append("window.__idutMo=1;")
    append("new MutationObserver(function(){")
    append("  var h=window.innerHeight;")
    append("  var e2=document.querySelector('uni-page-wrapper');")
    append("  if(e2&&e2.clientHeight<h/2){e2.style.height=h+'px';e2.style.minHeight=h+'px';}")
    append("}).observe(document.body,{childList:true,subtree:true,attributes:true});}")
    append("}catch(e){}")
    append("})();")
}

/**
 * 把页面的真实布局状态导出来，用来定位"结构在但看不见"的原因。
 */
private val PROBE_DOM_JS: String = buildString {
    append("(function(){")
    append("try{")
    append("var o={};")
    append("o.vw=window.innerWidth;o.vh=window.innerHeight;")
    append("o.docH=document.documentElement.clientHeight;")
    append("o.bodyH=document.body?document.body.clientHeight:-1;")
    append("o.bodyStyle=document.body?document.body.getAttribute('style'):'';")
    append("o.bodyCls=document.body?document.body.className:'';")
    // 逐级列出关键容器
    append("var sel=['uni-app','uni-page','uni-page-wrapper','uni-page-body','uni-view',")
    append("'uni-web-view','iframe'];")
    append("o.nodes=[];")
    append("for(var i=0;i<sel.length;i++){")
    append("  var e=document.querySelector(sel[i]);")
    append("  if(!e){o.nodes.push({t:sel[i],missing:true});continue;}")
    append("  var cs=window.getComputedStyle(e);")
    append("  o.nodes.push({t:sel[i],")
    append("    h:e.clientHeight,w:e.clientWidth,")
    append("    disp:cs.display,pos:cs.position,ht:cs.height,")
    append("    flex:cs.flex,ovf:cs.overflow,vis:cs.visibility,op:cs.opacity,")
    append("    tf:cs.transform});")
    append("}")
    // html/body 的 CSS 规则，看有没有 height:100%
    append("o.sheets=[];")
    append("for(var j=0;j<document.styleSheets.length;j++){")
    append("  try{var rs=document.styleSheets[j].cssRules;")
    append("    for(var k=0;k<rs.length && k<400;k++){")
    append("      var tx=rs[k].cssText||'';")
    append("      if(/html|body|uni-app/i.test(tx) && /height/i.test(tx)) o.sheets.push(tx.slice(0,160));")
    append("    }}catch(e2){}")
    append("}")
    append("o.inlineH=[];")
    append("var all=document.querySelectorAll('[style*=height]');")
    append("for(var m=0;m<all.length && m<10;m++){")
    append("  o.inlineH.push(all[m].tagName+':'+all[m].getAttribute('style').slice(0,80));}")
    append("return JSON.stringify(o);")
    append("}catch(e){return 'ERR:'+e.message}})")
    append("})();")
}
