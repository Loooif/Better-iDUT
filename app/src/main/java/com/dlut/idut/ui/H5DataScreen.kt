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
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.dlut.idut.Config
import com.dlut.idut.data.H5Extractor
import com.dlut.idut.data.NetRecorder

private val BrandBlue = Color(0xFF1F4E8C)

/**
 * H5 首页数据抓取页
 *
 * 打开 i大工 的 H5 首页，隐藏它的底部导航，
 * 然后在页面加载完后自动注入 JS 把余额/课表/网费读出来。
 *
 * 用户看到的是 i大工 的内容，数据被我们拿到手了。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun H5DataScreen(
    onData: (H5Extractor.HomeData) -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    var webView by remember { mutableStateOf<WebView?>(null) }
    var progress by remember { mutableIntStateOf(0) }
    var hint by remember { mutableStateOf("正在加载 i大工…") }
    var done by remember { mutableStateOf(false) }

    fun tryExtract(view: WebView, attempt: Int = 0) {
        view.evaluateJavascript(H5Extractor.JS_EXTRACT_HOME) { result ->
            val data = H5Extractor.parse(result ?: "")
            if (data != null && (data.cardBalance != null || data.courseTexts.isNotEmpty())) {
                done = true
                hint = "已读取数据"
                onData(data)
            } else if (attempt < 6) {
                // 页面可能还没渲染完，重试
                hint = "等待数据加载…（${attempt + 1}/6）"
                view.postDelayed({ tryExtract(view, attempt + 1) }, 1200)
            } else {
                hint = "没能读到数据，可能页面结构有变化"
            }
        }
    }

    Column(Modifier.fillMaxSize().background(Color.White)) {
        Surface(color = BrandBlue) {
            Row(
                Modifier.fillMaxWidth().statusBarsPadding().padding(standardPadding()),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "读取 i大工 数据",
                        color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium
                    )
                    Text(hint, color = Color.White.copy(alpha = 0.75f), fontSize = 9.sp)
                }
                IconButton(onClick = { webView?.reload() }) {
                    Icon(Icons.Filled.Refresh, "刷新", tint = Color.White)
                }
                if (done) {
                    TextButton(onClick = onClose) {
                        Text("完成", color = Color.White, fontSize = 12.sp)
                    }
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
                        userAgentString = Config.userAgent()
                    }
                    CookieManager.getInstance().setAcceptCookie(true)

                    webViewClient = object : WebViewClient() {
                        override fun shouldInterceptRequest(
                            view: WebView, request: WebResourceRequest
                        ): android.webkit.WebResourceResponse? {
                            NetRecorder.onRequest(ctx, request)
                            // 记录 apim 接口的 header 情况
                            runCatching {
                                val hs = mutableMapOf<String, String>()
                                request.requestHeaders?.forEach { (k, v) ->
                                    hs[k] = if (k.lowercase().contains("cookie")) {
                                        "(已隐藏)"
                                    } else v
                                }
                                com.dlut.idut.data.ApiRecorder.record(
                                    ctx, request.url.toString(), request.method ?: "GET", hs
                                )
                            }
                            return null
                        }

                        override fun onPageStarted(
                            view: WebView?, url: String?, favicon: Bitmap?
                        ) {
                            super.onPageStarted(view, url, favicon)
                            progress = 5
                            // 尽早注入 hook，才能抓到页面发出的 apim 请求
                            view?.evaluateJavascript(com.dlut.idut.data.ApiRecorder.JS_HOOK, null)
                        }

                        override fun onPageFinished(view: WebView, url: String) {
                            super.onPageFinished(view, url)
                            progress = 100
                            CookieManager.getInstance().flush()

                            // 把 JS 抓到的完整记录（body + header + 响应）写进录制器
                            view.evaluateJavascript(
                                com.dlut.idut.data.ApiRecorder.JS_READ_BODIES
                            ) { r ->
                                val recs = com.dlut.idut.data.ApiRecorder.parseJsRecords(r ?: "")
                                if (recs.isNotEmpty()) {
                                    com.dlut.idut.data.ApiRecorder.ingest(context, recs)
                                }
                            }

                            // 等 Vue 渲染完再抽数据
                            view.postDelayed({ tryExtract(view) }, 1500)
                        }

                        override fun shouldOverrideUrlLoading(
                            view: WebView, request: WebResourceRequest
                        ): Boolean = !request.url.toString().startsWith("http")
                    }

                    webChromeClient = object : WebChromeClient() {
                        override fun onProgressChanged(view: WebView?, newProgress: Int) {
                            progress = newProgress
                        }
                    }

                    webView = this
                    loadUrl(Config.H5_HOME)
                }
            }
        )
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

private fun standardPadding() = androidx.compose.ui.unit.Dp(6f)
