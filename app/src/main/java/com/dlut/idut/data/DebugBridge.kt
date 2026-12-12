package com.dlut.idut.data

import android.util.Log
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebView

/**
 * WebView 调试桥
 *
 * 目的：把页面里的 JS 输出直接打到 logcat，
 * 这样开发时用 `adb logcat` 就能实时看到，不需要截图或复制。
 *
 * 用法：
 *   webView.webChromeClient = DebugChromeClient()
 *   然后 JS 里 console.log('[IDUT] ...') 就会出现在 logcat 的 IDUT 标签下
 */
class DebugChromeClient(
    private val onProgress: ((Int) -> Unit)? = null
) : WebChromeClient() {

    override fun onConsoleMessage(msg: ConsoleMessage): Boolean {
        val text = msg.message()
        val tag = "IDUT_JS"
        when (msg.messageLevel()) {
            ConsoleMessage.MessageLevel.ERROR -> Log.e(tag, text)
            ConsoleMessage.MessageLevel.WARNING -> Log.w(tag, text)
            else -> Log.i(tag, text)
        }
        return true
    }

    override fun onProgressChanged(view: WebView?, newProgress: Int) {
        onProgress?.invoke(newProgress)
    }
}

/**
 * 诊断脚本
 *
 * 注入后在页面里跑，把所有关键信息通过 console.log 打出来。
 * 输出会直接进 logcat。
 */
object JsDebug {

    /**
     * 完整诊断：
     *   1. Cookie 全量（名字 + 值长度 + 前 30 字）
     *   2. 找 accessToken 并解 JWT
     *   3. 尝试调 getLearnweekbyDate
     *   4. 尝试调 getClassbyUserInfo
     */
    val JS_FULL_DIAG = """
    (function() {
      var out = [];
      function L(m) { out.push(m); }

      L('URL: ' + location.href);
      var cards = document.querySelectorAll('.card-view');
      L('card-view 总数: ' + cards.length);

      var cols = document.querySelectorAll('.time-table-body .columns.weekday');
      L('weekday 列数: ' + cols.length);

      // 遍历每一列，输出该列所有卡片信息
      for (var c = 0; c < cols.length; c++) {
        var col = cols[c];
        var day = c + 1;
        var unit = 1;
        var kids = col.children;
        L('=== 第 ' + day + ' 天（列 ' + c + '）共 ' + kids.length + ' 个子元素 ===');

        for (var i = 0; i < kids.length; i++) {
          var el = kids[i];
          var cls = el.className || '';

          if (cls.indexOf('card-view') >= 0) {
            var txt = (el.innerText || '').replace(/\s+/g, ' ').trim();
            L('  [u' + unit + '] ' + txt.substring(0, 160));
            unit++;
          } else if (cls.indexOf('blank-unit-line') < 0 &&
                     cls.indexOf('rest-time') < 0 &&
                     cls.indexOf('blank-unit') >= 0) {
            unit++;
          }
        }
      }

      return out.join('\\n');
    })();
    """.trimIndent()
}
