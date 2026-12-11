package com.dlut.idut.data

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Color
import android.view.Gravity
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.util.Log

/**
 * 用隐藏 WebView 从玉兰卡 H5 同步余额
 *
 * 【为什么需要】
 *   官方 lightapp 接口需要 verify 令牌（只有账号登录才有）。
 *   如果用户用网页登录，或 verify 失效，就靠这个方法：
 *   在屏幕外挂一个 WebView 打开玉兰卡 H5，轮询读取页面文本，
 *   用正则提取「余额: 145.00」。
 *
 * 【关键点】
 *   - UA 必须追加 weishao 后缀，否则 H5 拒绝渲染
 *   - 不能因为页面中间报错就放弃：OAuth 跳转过程中会有 errorPage，
 *     但最终会落到正常页面，所以要持续轮询
 *   - 最多 24 次 × 700ms ≈ 17 秒
 */
class CardBalanceWebReader(
    private val activity: Activity,
    private val onBalance: (String) -> Unit,
    private val onFailure: (String) -> Unit
) {

    private val tag = "IDUT_CARDWEB"
    private var webView: WebView? = null
    private var attempts = 0
    private var finished = false

    @SuppressLint("SetJavaScriptEnabled")
    fun start() {
        if (finished) return

        val view = WebView(activity)
        webView = view

        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(view, true)
        }

        // 注入登录态 Cookie
        WhistleSession.injectAll(activity)

        with(view.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            cacheMode = WebSettings.LOAD_DEFAULT
            // ★ UA 必须追加 weishao 后缀（系统默认 UA + 后缀）
            userAgentString = WebSettings.getDefaultUserAgent(activity).trim() +
                    " weishao(3.3.12.75026)"
            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            useWideViewPort = true
            loadWithOverviewMode = true
        }

        view.setBackgroundColor(Color.TRANSPARENT)
        view.alpha = 0.01f
        view.isClickable = false
        view.isFocusable = false

        view.webViewClient = object : WebViewClient() {
            override fun onPageFinished(v: WebView, url: String?) {
                Log.d(tag, "页面完成: $url")
                if (!finished) v.postDelayed({ poll(v) }, 800)
            }
        }

        // 360×640dp 视口，移出屏幕
        val density = activity.resources.displayMetrics.density
        val width = (360 * density).toInt()
        val height = (640 * density).toInt()
        val params = FrameLayout.LayoutParams(width, height).apply {
            gravity = Gravity.TOP or Gravity.START
            leftMargin = -width
        }
        activity.addContentView(view, params)
        view.translationX = -10000f

        Log.i(tag, "开始加载玉兰卡 H5")
        view.loadUrl(com.dlut.idut.CampusLinks.CARD_WEISHAO)
    }

    private fun poll(view: WebView) {
        if (finished || view !== webView) return
        if (attempts >= MAX_ATTEMPTS) {
            fail("同步超时")
            return
        }
        attempts += 1

        view.evaluateJavascript(SCRIPT) { raw ->
            if (finished) return@evaluateJavascript
            val value = raw?.trim()?.trim('"')?.trim().orEmpty()
            if (value.matches(Regex("""-?\d+(\.\d{1,2})?"""))) {
                Log.i(tag, "✓ 读到余额: $value")
                finish(value)
            } else {
                view.postDelayed({ poll(view) }, INTERVAL_MS)
            }
        }
    }

    private fun finish(balance: String) {
        if (finished) return
        finished = true
        onBalance(balance)
        destroy()
    }

    private fun fail(message: String) {
        if (finished) return
        finished = true
        Log.w(tag, "失败: $message")
        onFailure(message)
        destroy()
    }

    fun cancel() {
        finished = true
        destroy()
    }

    private fun destroy() {
        webView?.let { v ->
            runCatching {
                v.stopLoading()
                v.loadUrl("about:blank")
                (v.parent as? ViewGroup)?.removeView(v)
                v.destroy()
            }
        }
        webView = null
    }

    companion object {
        private const val MAX_ATTEMPTS = 24
        private const val INTERVAL_MS = 700L

        /** 从页面文本里提取余额 */
        private val SCRIPT = """
            (function() {
              try {
                var text = document.body ? document.body.innerText : '';
                for (var i = 0; i < window.frames.length; i++) {
                  try { text += '\n' + window.frames[i].document.body.innerText; } catch (e) {}
                }
                var m = text.match(/余额\s*(?:（元）)?\s*[：:]?\s*(?:[¥￥]\s*)?([0-9,]+(?:\.[0-9]{1,2})?)/);
                return m ? m[1].replace(/,/g, '') : '';
              } catch (e) {
                return '';
              }
            })();
        """.trimIndent()
    }
}
