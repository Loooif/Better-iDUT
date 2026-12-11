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
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.dlut.idut.Config
import com.dlut.idut.data.CourseScraper
import com.dlut.idut.data.CourseStore

private val BrandBlue = Color(0xFF1F4E8C)

/**
 * 课表同步页
 *
 * 流程：打开教务/门户 → 用户自己登录并点到课表页 → App 自动识别表格并抓取
 *
 * 关键设计：不要求用户手动导入，也不需要抓包。
 * 用户只需要"点到能看到课表的位置"，剩下全自动。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun CourseSyncScreen(
    onDone: () -> Unit,
    onCancel: () -> Unit
) {
    val context = LocalContext.current
    var webView by remember { mutableStateOf<WebView?>(null) }
    var currentUrl by remember { mutableStateOf(Config.H5_HOME) }
    var progress by remember { mutableIntStateOf(0) }
    var hint by remember { mutableStateOf("正在打开…") }
    var scanning by remember { mutableStateOf(false) }
    var autoTried by remember { mutableStateOf(false) }
    var showDump by remember { mutableStateOf(false) }
    var domDump by remember { mutableStateOf("") }
    var lastRaw by remember { mutableStateOf("") }
    var fetching by remember { mutableStateOf(false) }

    // ============ 自动抓取：读正方课表 DOM ============
    //
    // 已验证的页面结构（真机抓取）：
    //   .time-table-body .columns.weekday × 7
    //     .card-view → 文本含 "课程名 楼 房间 (周次) 星期 (节次)"
    //
    // 每 1.5 秒检查一次，看到卡片就抓走。
    fun startAutoFetch(view: WebView) {
        if (fetching) return
        fetching = true
        hint = "正在等待课表…"
        var tick = 0

        fun loop() {
            if (!fetching) return
            tick++

            view.evaluateJavascript(CourseScraper.JS_SCRAPE) { r ->
                val list = CourseScraper.parse(r ?: "")
                if (list.isNotEmpty()) {
                    fetching = false
                    CourseStore.save(context, list)
                    hint = "已导入 ${list.size} 节课"
                    onDone()
                } else {
                    if (tick % 4 == 0) {
                        hint = if (tick < 12) "等待课表出现…" else "还没检测到课表"
                    }
                    view.postDelayed({ loop() }, 1500)
                }
            }
        }
        loop()
    }

    // 手动重试
    fun tryScrape(view: WebView, manual: Boolean) {
        fetching = false
        startAutoFetch(view)
    }

    BackHandler {
        val wv = webView
        if (showDump) showDump = false
        else if (wv != null && wv.canGoBack()) wv.goBack()
        else onCancel()
    }

    if (showDump) {
        val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
        AlertDialog(
            onDismissRequest = { showDump = false },
            title = { Text("页面结构", fontSize = 15.sp) },
            text = {
                Box(Modifier.heightIn(max = 400.dp)) {
                    androidx.compose.foundation.text.selection.SelectionContainer {
                        Text(
                            domDump.ifBlank { "（空）" },
                            fontSize = 9.sp,
                            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                            lineHeight = 13.sp
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    clipboard.setText(androidx.compose.ui.text.AnnotatedString(domDump))
                    android.widget.Toast.makeText(
                        context, "已复制，粘给我", android.widget.Toast.LENGTH_LONG
                    ).show()
                    showDump = false
                }) { Text("复制") }
            },
            dismissButton = {
                TextButton(onClick = { showDump = false }) { Text("关闭") }
            }
        )
    }

    Column(Modifier.fillMaxSize().background(Color.White)) {
        // 顶栏
        Surface(color = BrandBlue) {
            Row(
                Modifier.fillMaxWidth().statusBarsPadding().padding(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onCancel) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回", tint = Color.White)
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        "导入课表",
                        color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium
                    )
                    Text(
                        currentUrl,
                        color = Color.White.copy(alpha = 0.7f),
                        fontSize = 9.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = { webView?.reload() }) {
                    Icon(Icons.Filled.Refresh, "刷新", tint = Color.White)
                }
                IconButton(onClick = { webView?.let { tryScrape(it, true) } }) {
                    Icon(Icons.Filled.Autorenew, "抓取课表", tint = Color.White)
                }
                // 查看当前页面的课表诊断（调试用）
                TextButton(
                    onClick = {
                        val wv = webView ?: return@TextButton
                        wv.evaluateJavascript(CourseScraper.JS_DIAG) { r ->
                            domDump = com.dlut.idut.data.CourseScraper
                                .decodeJsString(r ?: "")
                            showDump = true
                        }
                    },
                    contentPadding = PaddingValues(horizontal = 5.dp)
                ) {
                    Text("结果", color = Color.White, fontSize = 11.sp)
                }
                // 导出页面结构（调试用：把 DOM 骨架发给开发者改选择器）
                TextButton(
                    onClick = {
                        val wv = webView ?: return@TextButton
                        wv.evaluateJavascript(CourseScraper.JS_STRUCTURE) { r ->
                            val txt = com.dlut.idut.data.CourseScraper
                                .decodeJsString(r ?: "")
                            domDump = txt
                            showDump = true
                        }
                    },
                    contentPadding = PaddingValues(horizontal = 5.dp)
                ) {
                    Text("结构", color = Color.White, fontSize = 11.sp)
                }
                // 查看接口原始返回
                if (lastRaw.isNotBlank()) {
                    TextButton(
                        onClick = {
                            domDump = lastRaw
                            showDump = true
                        },
                        contentPadding = PaddingValues(horizontal = 6.dp)
                    ) {
                        Text("原始", color = Color.White, fontSize = 11.sp)
                    }
                }
            }
        }

        // 操作提示条
        Surface(color = Color(0xFFE8F0FA)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    hint,
                    fontSize = 11.sp,
                    color = Color(0xFF1F4E8C),
                    modifier = Modifier.weight(1f),
                    lineHeight = 15.sp
                )
                if (scanning) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 1.5.dp,
                        color = BrandBlue
                    )
                }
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
                        cacheMode = WebSettings.LOAD_DEFAULT
                        mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                        allowFileAccess = false
                        // ★ iframe 内也要能执行 JS（正方课表常在 iframe 里）
                        javaScriptCanOpenWindowsAutomatically = true
                        setSupportMultipleWindows(false)
                        userAgentString = Config.userAgent()
                    }
                    CookieManager.getInstance().setAcceptCookie(true)

                    webViewClient = object : WebViewClient() {
                        override fun onPageStarted(
                            view: WebView?, url: String?, favicon: Bitmap?
                        ) {
                            super.onPageStarted(view, url, favicon)
                            progress = 5
                            if (url != null) currentUrl = url
                            // 页面切换 → 允许新的抓取
                            fetching = false
                        }

                        override fun onPageFinished(view: WebView, url: String) {
                            super.onPageFinished(view, url)
                            progress = 100
                            currentUrl = url
                            CookieManager.getInstance().flush()

                            if (!autoTried) {
                                autoTried = true
                                hint = "请点到课表页面，会自动导入"
                            }
                            // 页面加载完自动抓取（只跑一次，接口方案很快）
                            if (!fetching) {
                                // 先跑完整诊断，结果直接写 logcat
                                view.evaluateJavascript(
                                    com.dlut.idut.data.JsDebug.JS_FULL_DIAG
                                ) { r ->
                                    val txt = com.dlut.idut.data.CourseScraper
                                        .decodeJsString(r ?: "")
                                    txt.split("\n").forEach {
                                        android.util.Log.i("IDUT_DIAG", it)
                                    }
                                    domDump = txt
                                }
                                view.postDelayed({ startAutoFetch(view) }, 2500)
                            }
                        }

                        override fun shouldOverrideUrlLoading(
                            view: WebView, request: WebResourceRequest
                        ): Boolean = !request.url.toString().startsWith("http")
                    }

                    // 调试桥：JS 的 console.log 会打进 logcat（tag=IDUT_JS）
                    webChromeClient = com.dlut.idut.data.DebugChromeClient { p ->
                        progress = p
                    }

                    webView = this
                    loadUrl(Config.H5_HOME)

                    // ★ 不管页面事件是否触发，每 2 秒跑一次诊断
                    // 目的是拿到课表页真实的 DOM 结构
                    val diagHandler = android.os.Handler(android.os.Looper.getMainLooper())
                    var diagCount = 0
                    val diagTask = object : Runnable {
                        override fun run() {
                            diagCount++
                            evaluateJavascript(
                                com.dlut.idut.data.JsDebug.JS_FULL_DIAG
                            ) { r ->
                                val txt = com.dlut.idut.data.CourseScraper
                                    .decodeJsString(r ?: "")
                                // 只在有内容时打印，避免刷屏
                                if (txt.contains("card-view 数量: 0").not()) {
                                    android.util.Log.i("IDUT_DIAG", "===== 第 $diagCount 次 =====")
                                    txt.split("\n").forEach {
                                        android.util.Log.i("IDUT_DIAG", it)
                                    }
                                    domDump = txt
                                } else {
                                    android.util.Log.i(
                                        "IDUT_DIAG",
                                        "第 $diagCount 次: 还没有 card-view"
                                    )
                                }
                            }
                            if (diagCount < 30) {
                                diagHandler.postDelayed(this, 2000)
                            }
                        }
                    }
                    diagHandler.postDelayed(diagTask, 2000)
                }
            }
        )

        // 底部提示
        Surface(color = Color(0xFFF5F7FA)) {
            Text(
                "登录后点进「我的课表」，App 会自动识别并保存",
                modifier = Modifier.fillMaxWidth().navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                fontSize = 10.sp,
                color = Color(0xFF9AA3AE)
            )
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            CookieManager.getInstance().flush()
            webView?.let {
                it.stopLoading()
                it.destroy()
            }
            webView = null
        }
    }
}

    /** 从 evaluateJavascript 的转义 JSON 里取字段 */
private fun extractField(raw: String, key: String): String {
        val cleaned = raw
            .removeSurrounding("\"")
            .replace("\\\"", "\"")
            .replace("\\\\", "\\")
            .replace("\\/", "/")
        val marker = "\"$key\":\""
        val i = cleaned.indexOf(marker)
        if (i < 0) return ""
        val start = i + marker.length
        val end = cleaned.indexOf("\",", start)
        return if (end < 0) cleaned.substring(start).removeSuffix("\"}").removeSuffix("\"")
        else cleaned.substring(start, end)
    }
