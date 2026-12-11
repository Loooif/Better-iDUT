package com.dlut.idut.ui

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.dlut.idut.Config
import com.dlut.idut.data.SessionManager

private val BrandBlue = Color(0xFF1F4E8C)

/**
 * 登录页 —— 直接用 WebView 打开学校的统一认证页面
 *
 * 为什么不自己画输入框？
 *  因为学校的认证流程可能有多步（密码 + 短信验证 + 二次确认），
 *  自己画界面要处理每一步的接口，且密码加密方式也要逆向。
 *  用 WebView 加载官方登录页，用户看到的是熟悉界面，兼容任何验证方式。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun LoginScreen(onSuccess: () -> Unit, onCancel: (() -> Unit)? = null) {
    val context = LocalContext.current
    var progress by remember { mutableIntStateOf(0) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    // 从 WebView 捕获到的账号密码（用户输一次，之后自动复用）
    var capturedUser by remember { mutableStateOf("") }
    var capturedPass by remember { mutableStateOf("") }
    var checking by remember { mutableStateOf(false) }
    var loadError by remember { mutableStateOf("") }

    // 返回键：优先网页历史，退不动就退出登录页
    androidx.activity.compose.BackHandler {
        val wv = webView
        if (wv != null && wv.canGoBack()) wv.goBack() else onCancel?.invoke()
    }

    // 判断是否登录成功
    //
    // 真实情况：登录后会跳到 portal.dlut.edu.cn 的 h5 页面，
    // 但这些 URL 本身就含 "login"（如 loginHome.html），
    // 所以不能用"URL 含 login 就排除"这种粗糙规则。
    //
    // 改为：只要离开了 sso 认证域、且 cookie 有内容，就认为登录成功。
    fun checkLoggedIn(url: String, view: WebView) {
        val cookie = CookieManager.getInstance().getCookie(url) ?: ""

        val leftSso = !url.contains("sso.dlut.edu.cn", ignoreCase = true) &&
                !url.contains("/cas/login", ignoreCase = true)

        val hasSession = cookie.contains("JSESSIONID", ignoreCase = true) ||
                cookie.contains("iPlanetDirectoryPro", ignoreCase = true) ||
                cookie.contains("CASTGC", ignoreCase = true) ||
                cookie.contains("SESSION", ignoreCase = true)

        val onPortal = url.contains("portal.dlut.edu.cn", ignoreCase = true) ||
                url.contains("dlut.edu.cn/tp/", ignoreCase = true)

        val hit = leftSso && (hasSession || onPortal)

        if (hit && !checking) {
            checking = true
            // 等 1.2 秒让 cookie（尤其是 accessToken）全部落盘
            view.postDelayed({
                CookieManager.getInstance().flush()
                SessionManager.markLoggedIn(context, cookie)

                // ★ 从 portal 域读 accessToken 并保存（带重试，cookie 可能延迟写入）
                fun readToken(): String? {
                    val portalCookie = CookieManager.getInstance()
                        .getCookie("https://portal.dlut.edu.cn") ?: ""
                    return portalCookie
                        .split(";")
                        .map { it.trim() }
                        .firstOrNull { it.startsWith("accessToken=") }
                        ?.substringAfter("accessToken=")
                        ?.takeIf { it.isNotBlank() && it.length > 100 }
                }

                fun finishLogin() {
                    // ★ 自动保存凭证（不再弹框问用户）
                    //
                    //   用户已经明确要求：免密登录是默认行为，不该再问。
                    //   密码来自 WebView 注入脚本捕获的输入值（见 CAPTURE_CRED_JS）。
                    val un = capturedUser
                    val pw = capturedPass
                    if (un.isNotBlank() && pw.isNotBlank()) {
                        val ok = com.dlut.idut.data.CredentialStore.save(context, un, pw)
                        android.util.Log.i("IDUT_CRED", "自动保存凭证: ${if (ok) "成功" else "失败"}")
                    } else {
                        android.util.Log.w(
                            "IDUT_CRED",
                            "未捕获到账号密码，跳过自动保存（user=${un.isNotBlank()} pass=${pw.isNotBlank()}）"
                        )
                    }

                    // 登录后清空缓存，确保拿到新账号数据
                    com.dlut.idut.data.HomeCache.invalidate()
                    // 持久化 CASTGC 等票据（1 年有效期）
                    val persisted = com.dlut.idut.data.CookieKeeper.persist(context)
                    android.util.Log.i(
                        "IDUT_TOKEN",
                        "已持久化 $persisted 个票据\n" +
                                com.dlut.idut.data.CookieKeeper.diagnose()
                    )
                    onSuccess()
                }

                fun retryRead(attempt: Int) {
                    CookieManager.getInstance().flush()
                    val token = readToken()
                    if (token != null) {
                        com.dlut.idut.data.IdutApi.saveToken(context, token)
                        val u = com.dlut.idut.data.IdutApi.decodeToken(token)
                        android.util.Log.i(
                            "IDUT_TOKEN",
                            "✓ 已保存 token(len=${token.length}), 用户=${u?.name} " +
                                    "学号=${u?.studentId} 学院=${u?.college}"
                        )
                        finishLogin()
                    } else if (attempt < 6) {
                        android.util.Log.i("IDUT_TOKEN", "等待 accessToken… ($attempt/6)")
                        view.postDelayed({ retryRead(attempt + 1) }, 400)
                    } else {
                        android.util.Log.e("IDUT_TOKEN", "✗ portal 域里读不到 accessToken")
                        finishLogin()
                    }
                }

                retryRead(1)
            }, 1200)
        }
    }

    Column(Modifier.fillMaxSize().background(Color.White)) {
        // 顶部品牌区
        Box(
            Modifier
                .fillMaxWidth()
                .background(BrandBlue)
                .statusBarsPadding()
                .padding(vertical = 14.dp)
        ) {
            // 左侧返回
            if (onCancel != null) {
                IconButton(
                    onClick = { onCancel() },
                    modifier = Modifier.align(Alignment.CenterStart).padding(start = 4.dp)
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack, "返回",
                        tint = Color.White
                    )
                }
            }

            Column(
                Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    "登录",
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Medium
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    "学号 + 统一身份认证密码",
                    color = Color.White.copy(alpha = 0.78f),
                    fontSize = 11.sp
                )
            }

            // 右侧手动跳过：登录成功后如果没自动跳转，点这里
            TextButton(
                onClick = {
                    val cookie = CookieManager.getInstance()
                        .getCookie("https://portal.dlut.edu.cn") ?: ""
                    CookieManager.getInstance().flush()
                    SessionManager.markLoggedIn(context, cookie)

                    val token = cookie
                        .split(";")
                        .map { it.trim() }
                        .firstOrNull { it.startsWith("accessToken=") }
                        ?.substringAfter("accessToken=")
                    if (!token.isNullOrBlank()) {
                        com.dlut.idut.data.IdutApi.saveToken(context, token)
                    }

                    onSuccess()
                },
                modifier = Modifier.align(Alignment.CenterEnd).padding(end = 4.dp)
            ) {
                Text("已登录", color = Color.White.copy(alpha = 0.9f), fontSize = 12.sp)
            }
        }

        if (progress in 1..99) {
            LinearProgressIndicator(
                progress = { progress / 100f },
                modifier = Modifier.fillMaxWidth().height(2.dp),
                color = Color(0xFF5B8FF9),
                trackColor = Color.Transparent
            )
        }

        // 加载错误提示 + 重试
        if (loadError.isNotBlank()) {
            Surface(color = Color(0xFFFFEBE9)) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        loadError,
                        fontSize = 11.sp,
                        color = Color(0xFFBA1A1A),
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = {
                        loadError = ""
                        progress = 0
                        webView?.loadUrl(Config.LOGIN_URL)
                    }) {
                        Text("重试", fontSize = 11.sp, color = Color(0xFFBA1A1A))
                    }
                }
            }
        }

        AndroidView(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            factory = { ctx ->
                WebView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        databaseEnabled = true
                        useWideViewPort = true
                        loadWithOverviewMode = true
                        builtInZoomControls = true
                        displayZoomControls = false
                        cacheMode = WebSettings.LOAD_NO_CACHE
                        mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                        allowFileAccess = false
                        userAgentString = Config.userAgent()
                    }

                    CookieManager.getInstance().setAcceptCookie(true)

                    webViewClient = object : WebViewClient() {
                        // ★ 拦截所有请求，记录完整 URL（找 checkCasService / pword）
                        override fun shouldInterceptRequest(
                            view: WebView,
                            request: WebResourceRequest
                        ): android.webkit.WebResourceResponse? {
                            val u = request.url.toString()
                            // 只记录接口类请求，跳过静态资源
                            val isApi = !u.matches(
                                Regex(""".*\.(css|js|png|jpg|jpeg|gif|svg|woff2?|ttf|ico)(\?.*)?$""")
                            )
                            if (isApi && request.isForMainFrame || u.contains("cas") ||
                                u.contains("ticket") || u.contains("token") ||
                                u.contains("pword") || u.contains("Service")
                            ) {
                                android.util.Log.i("IDUT_NET", "${request.method} $u")
                            }
                            return null
                        }

                        override fun onPageFinished(view: WebView, url: String) {
                            super.onPageFinished(view, url)
                            progress = 100
                            CookieManager.getInstance().flush()

                            // ── 注入凭证捕获脚本 ──
                            //
                            //   目的：用户只输一次密码，之后票据过期能自动重登。
                            //
                            //   做法：在 SSO 登录页的 input 上挂 input 监听，
                            //   值一变就通过 JsBridge 回传原生侧。
                            //   为什么不读 DOM 取值：CAS 登录页的密码框是
                            //   type=password，Android 默认禁止 JS 读取其 value，
                            //   但 input 事件里用户敲的值可以拿到。
                            if (url.contains("sso.dlut.edu.cn", ignoreCase = true)) {
                                view.evaluateJavascript(CAPTURE_CRED_JS, null)
                            }

                            // 每次页面加载后打印所有 Cookie（找 token）
                            val cm = CookieManager.getInstance()
                            listOf(
                                "https://portal.dlut.edu.cn",
                                "https://apim.dlut.edu.cn",
                                "https://sso.dlut.edu.cn"
                            ).forEach { d ->
                                val ck = cm.getCookie(d) ?: ""
                                android.util.Log.i(
                                    "IDUT_COOKIE",
                                    "[$d] ${if (ck.isBlank()) "无" else ck.take(400)}"
                                )
                                if (ck.contains("accessToken", true)) {
                                    android.util.Log.i("IDUT_COOKIE", "★★ 找到 accessToken 在 $d")
                                }
                            }

                            checkLoggedIn(url, view)
                        }

                        override fun onReceivedError(
                            view: WebView,
                            request: WebResourceRequest,
                            error: android.webkit.WebResourceError
                        ) {
                            super.onReceivedError(view, request, error)
                            if (request.isForMainFrame) {
                                progress = 100
                                loadError = "加载失败：${error.description}"
                            }
                        }

                        override fun onReceivedHttpError(
                            view: WebView,
                            request: WebResourceRequest,
                            errorResponse: android.webkit.WebResourceResponse
                        ) {
                            super.onReceivedHttpError(view, request, errorResponse)
                            if (request.isForMainFrame) {
                                progress = 100
                                loadError = "服务器返回 ${errorResponse.statusCode}"
                            }
                        }

                        override fun shouldOverrideUrlLoading(
                            view: WebView,
                            request: WebResourceRequest
                        ): Boolean = !request.url.toString().startsWith("http")
                    }

                    webChromeClient = object : WebChromeClient() {
                        override fun onProgressChanged(view: WebView?, newProgress: Int) {
                            progress = newProgress
                        }
                    }

                    // 凭证捕获桥：JS 侧调 IDUTCred.onInput(kind, value)
                    addJavascriptInterface(object {
                        @android.webkit.JavascriptInterface
                        fun onInput(kind: String, value: String) {
                            if (value.isBlank()) return
                            when (kind) {
                                "user" -> capturedUser = value
                                "pass" -> capturedPass = value
                            }
                        }
                    }, "IDUTCred")

                    webView = this
                    loadUrl(Config.LOGIN_URL)
                }
            }
        )

        // 底部提示
        Surface(color = Color(0xFFF5F7FA)) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp)
            ) {
                Text(
                    "登录信息仅保存在本机，不会上传到任何第三方服务器",
                    fontSize = 10.sp,
                    color = Color(0xFF9AA3AE),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "非官方客户端 · 仅用于个人学习使用",
                    fontSize = 10.sp,
                    color = Color(0xFFB8BFC7),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webView?.stopLoading()
            webView?.destroy()
            webView = null
        }
    }
}

/**
 * 凭证捕获脚本
 *
 * 在 SSO 登录页注入，监听学号/密码输入框，用户一敲就把值回传给原生。
 *
 * 为什么不用「页面加载后读 DOM value」：
 *   CAS 登录页的密码框是 <input type="password">，
 *   JS 读取它的 value 在部分 WebView 版本会返回空串。
 *   但 input 事件回调里的 event.target.value 是可靠的 ——
 *   那是用户真实键入的字符。
 *
 * 用 'input' 而不是 'change'：change 要等失焦才触发，
 * 用户输完直接点登录按钮时可能来不及捕获。
 */
private const val CAPTURE_CRED_JS = """
(function() {
    if (window.__idutCredHooked) return;
    window.__idutCredHooked = true;

    function notify(kind, val) {
        try {
            if (window.IDUTCred && window.IDUTCred.onInput) {
                window.IDUTCred.onInput(kind, String(val || ''));
            }
        } catch (e) {}
    }

    function attach() {
        var inputs = document.querySelectorAll('input');
        for (var i = 0; i < inputs.length; i++) {
            (function(el) {
                if (el.__idutBound) return;
                el.__idutBound = true;
                var type = (el.getAttribute('type') || '').toLowerCase();
                var name = (el.getAttribute('name') || '').toLowerCase();
                var id = (el.getAttribute('id') || '').toLowerCase();
                var isPwd = type === 'password' || name.indexOf('pwd') >= 0 ||
                            id.indexOf('pwd') >= 0 || name.indexOf('pass') >= 0;
                var isUser = type === 'text' && (
                    name.indexOf('user') >= 0 || id.indexOf('user') >= 0 ||
                    name.indexOf('account') >= 0 || id.indexOf('account') >= 0 ||
                    name.indexOf('name') >= 0);
                if (!isPwd && !isUser) return;

                el.addEventListener('input', function(e) {
                    notify(isPwd ? 'pass' : 'user', e.target.value);
                }, true);
                el.addEventListener('blur', function(e) {
                    notify(isPwd ? 'pass' : 'user', e.target.value);
                }, true);
                // 已预填的情况也上报一次
                if (el.value) notify(isPwd ? 'pass' : 'user', el.value);
            })(inputs[i]);
        }
    }

    attach();
    // CAS 页可能有动态渲染，稍后再扫一次
    setTimeout(attach, 800);
    setTimeout(attach, 2000);
})();
"""
