package com.dlut.idut.ui.web

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.dlut.idut.Config
import org.json.JSONArray

private val BrandBlue = Color(0xFF1F4E8C)

data class LinkInfo(val text: String, val href: String)

/**
 * 探索模式 —— 用于"爬"出真实入口地址
 *
 * 打开 i大工 首页后，这个页面会自动扫描页面里所有链接，
 * 列出来给你看。找到需要的那个，点复制，粘到 Config.APPS 里。
 *
 * 这是解决"网址是错的"最直接的办法：不猜，直接问。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun ExploreScreen(
    startUrl: String,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var webView by remember { mutableStateOf<WebView?>(null) }
    var currentUrl by remember { mutableStateOf(startUrl) }
    var pageTitle by remember { mutableStateOf("正在加载") }
    var progress by remember { mutableIntStateOf(0) }
    var links by remember { mutableStateOf<List<LinkInfo>>(emptyList()) }
    var showPanel by remember { mutableStateOf(false) }
    var scanning by remember { mutableStateOf(false) }

    // 扫描页面里所有 a 标签
    fun scan(view: WebView) {
        scanning = true
        val js = """
            (function() {
              var out = [];
              var as = document.querySelectorAll('a[href]');
              for (var i = 0; i < as.length; i++) {
                var t = (as[i].innerText || as[i].title || '').trim();
                var h = as[i].href;
                if (h && h.indexOf('javascript') < 0 && t.length > 0 && t.length < 40) {
                  out.push({text: t, href: h});
                }
                if (out.length > 80) break;
              }
              return JSON.stringify(out);
            })();
        """.trimIndent()
        view.evaluateJavascript(js) { result ->
            scanning = false
            runCatching {
                val cleaned = result
                    .removePrefix("\"")
                    .removeSuffix("\"")
                    .replace("\\\"", "\"")
                    .replace("\\\\", "\\")
                    .replace("\\/", "/")
                val arr = JSONArray(cleaned)
                val list = ArrayList<LinkInfo>()
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    list.add(LinkInfo(o.optString("text"), o.optString("href")))
                }
                links = list.distinctBy { it.href }
            }.onFailure { links = emptyList() }
        }
    }

    BackHandler {
        val wv = webView
        when {
            showPanel -> showPanel = false
            wv != null && wv.canGoBack() -> wv.goBack()
            else -> onBack()
        }
    }

    Column(Modifier.fillMaxSize().background(Color.White)) {
        Surface(color = BrandBlue) {
            Row(
                Modifier.fillMaxWidth().statusBarsPadding().padding(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回", tint = Color.White)
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        pageTitle,
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        currentUrl,
                        color = Color.White.copy(alpha = 0.7f),
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = { webView?.reload() }) {
                    Icon(Icons.Filled.Refresh, "刷新", tint = Color.White)
                }
                IconButton(onClick = { webView?.let { scan(it) }; showPanel = true }) {
                    Icon(Icons.Filled.ContentCopy, "提取链接", tint = Color.White)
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

        // 地址栏：当前页面 URL，一键复制
        Surface(color = Color(0xFFF5F7FA)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    currentUrl,
                    fontSize = 10.sp,
                    color = Color(0xFF6B7684),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(currentUrl))
                        android.widget.Toast.makeText(
                            context, "已复制地址", android.widget.Toast.LENGTH_SHORT
                        ).show()
                    },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                ) {
                    Text("复制", fontSize = 11.sp, color = BrandBlue)
                }
            }
        }

        Box(Modifier.weight(1f)) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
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
                            override fun onPageStarted(
                                view: WebView?, url: String?, favicon: Bitmap?
                            ) {
                                super.onPageStarted(view, url, favicon)
                                progress = 5
                                if (url != null) currentUrl = url
                            }

                            override fun onPageFinished(view: WebView, url: String) {
                                super.onPageFinished(view, url)
                                progress = 100
                                currentUrl = url
                                view.title?.takeIf { it.isNotBlank() }?.let { pageTitle = it }
                                CookieManager.getInstance().flush()
                                scan(view)
                            }

                            override fun shouldOverrideUrlLoading(
                                view: WebView, request: WebResourceRequest
                            ): Boolean = !request.url.toString().startsWith("http")
                        }

                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                progress = newProgress
                            }

                            override fun onReceivedTitle(view: WebView?, t: String?) {
                                if (!t.isNullOrBlank() && t != "about:blank") pageTitle = t
                            }
                        }

                        webView = this
                        loadUrl(startUrl)
                    }
                }
            )

            // 链接列表面板
            if (showPanel) {
                Surface(
                    modifier = Modifier.fillMaxSize().padding(top = 40.dp),
                    color = Color.White,
                    shadowElevation = 8.dp
                ) {
                    Column(Modifier.fillMaxSize()) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    "页面链接（${links.size}）",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    "点一条复制它的地址",
                                    fontSize = 10.sp,
                                    color = Color(0xFF9AA3AE)
                                )
                            }
                            TextButton(onClick = { showPanel = false }) {
                                Text("关闭", fontSize = 12.sp)
                            }
                        }
                        HorizontalDivider(color = Color(0xFFEEF1F5), thickness = 0.5.dp)
                        if (links.isEmpty()) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text(
                                    if (scanning) "正在扫描…" else "没找到链接",
                                    fontSize = 13.sp,
                                    color = Color(0xFF9AA3AE)
                                )
                            }
                        } else {
                            LazyColumn(Modifier.fillMaxSize()) {
                                items(links) { link ->
                                    Column(
                                        Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 8.dp)
                                    ) {
                                        Row(
                                            Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(Modifier.weight(1f)) {
                                                Text(
                                                    link.text,
                                                    fontSize = 13.sp,
                                                    color = Color(0xFF1A1E24),
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    link.href,
                                                    fontSize = 9.sp,
                                                    color = Color(0xFF9AA3AE),
                                                    fontFamily = FontFamily.Monospace,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            TextButton(
                                                onClick = {
                                                    clipboard.setText(AnnotatedString(link.href))
                                                    android.widget.Toast.makeText(
                                                        context,
                                                        "已复制：${link.text}",
                                                        android.widget.Toast.LENGTH_SHORT
                                                    ).show()
                                                },
                                                contentPadding = PaddingValues(horizontal = 6.dp)
                                            ) {
                                                Text("复制", fontSize = 11.sp, color = BrandBlue)
                                            }
                                        }
                                        HorizontalDivider(
                                            color = Color(0xFFF3F5F8), thickness = 0.5.dp
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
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
