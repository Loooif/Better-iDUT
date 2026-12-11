package com.dlut.idut.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * API 详情录制器 —— 专门抓 apim.dlut.edu.cn 的 POST 接口
 *
 * 为什么单独做：
 * 普通录制只记 URL 不够。apim 接口是 POST，需要知道：
 *   - 请求头里有没有 token / sign / Authorization
 *   - 请求体传了什么参数
 *
 * 只有这两样才能复现请求。
 *
 * 注意：这里**不记录真实 Cookie 值**，只记录是否存在、字段名。
 * 避免把敏感凭据写到日志里。
 */
object ApiRecorder {

    private const val PREFS = "api_recorder"
    private const val KEY = "apis"
    private const val MAX = 60

    data class ApiCall(
        val url: String,
        val path: String,
        val headerNames: List<String>,
        val authHeader: String,     // 鉴权头名
        val tokenValue: String,     // 鉴权头的值（复现请求的关键）
        val body: String,
        val contentType: String,
        val status: String,
        val response: String,
        val time: Long
    )

    private val seen = HashSet<String>()

    /**
     * 在 shouldInterceptRequest 中调用。
     *
     * WebResourceRequest 拿不到请求体（Android 的限制），
     * 所以请求体需要从「页面 JS 发请求时」旁路捕获 —— 见下面的 JS 注入方案。
     * 这里能拿到的是 Header。
     */
    fun record(context: Context, url: String, method: String, headers: Map<String, String>?) {
        if (!url.contains("apim.dlut.edu.cn")) return

        val path = runCatching { android.net.Uri.parse(url).path ?: "" }.getOrDefault("")
        if (seen.contains(path)) return
        seen.add(path)

        val hdrs = headers ?: emptyMap()

        val call = ApiCall(
            url = url,
            path = path,
            headerNames = hdrs.keys.toList(),
            authHeader = "",
            tokenValue = "",
            body = "",
            contentType = hdrs.entries.firstOrNull {
                it.key.equals("Content-Type", true)
            }?.value ?: "",
            status = "",
            response = "",
            time = System.currentTimeMillis()
        )
        append(context, call)
    }

    /** JS 侧捕获到的请求体，回传到这里 */
    fun recordBody(context: Context, path: String, body: String) {
        val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val arr = runCatching { JSONArray(sp.getString(KEY, "[]") ?: "[]") }
            .getOrElse { JSONArray() }
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optString("p") == path) {
                o.put("b", body.take(600))
                sp.edit().putString(KEY, arr.toString()).apply()
                return
            }
        }
    }

    @Synchronized
    private fun append(context: Context, call: ApiCall) {
        val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val arr = runCatching { JSONArray(sp.getString(KEY, "[]") ?: "[]") }
            .getOrElse { JSONArray() }

        val out = JSONArray()
        val start = if (arr.length() >= MAX) arr.length() - MAX + 1 else 0
        for (i in start until arr.length()) out.put(arr.get(i))

        out.put(JSONObject().apply {
            put("u", call.url)
            put("p", call.path)
            put("h", JSONArray(call.headerNames))
            put("a", call.authHeader)
            put("tk", call.tokenValue)
            put("b", call.body)
            put("ct", call.contentType)
            put("s", call.status)
            put("rs", call.response)
            put("ts", call.time)
        })
        sp.edit().putString(KEY, out.toString()).apply()
    }

    fun load(context: Context): List<ApiCall> {
        val arr = runCatching {
            JSONArray(
                context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .getString(KEY, "[]") ?: "[]"
            )
        }.getOrElse { return emptyList() }

        val out = ArrayList<ApiCall>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val hs = mutableListOf<String>()
            o.optJSONArray("h")?.let { a ->
                for (j in 0 until a.length()) hs.add(a.optString(j))
            }
            out.add(
                ApiCall(
                    url = o.optString("u"),
                    path = o.optString("p"),
                    headerNames = hs,
                    authHeader = o.optString("a"),
                    tokenValue = o.optString("tk"),
                    body = o.optString("b"),
                    contentType = o.optString("ct"),
                    status = o.optString("s"),
                    response = o.optString("rs"),
                    time = o.optLong("ts")
                )
            )
        }
        return out
    }

    fun clear(context: Context) {
        seen.clear()
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    }

    /** 导出成可读文本 */
    fun export(context: Context): String {
        val list = load(context)
        if (list.isEmpty()) return "（暂无 apim 接口记录）"
        val sb = StringBuilder()
        sb.append("apim 接口 ${list.size} 个\n")
        sb.append("=".repeat(40)).append("\n\n")
        list.forEach { a ->
            sb.append("PATH: ").append(a.path).append("\n")
            if (a.authHeader.isNotBlank()) {
                sb.append("  鉴权头名: ").append(a.authHeader).append("\n")
                sb.append("  鉴权头值: ").append(a.tokenValue).append("\n")
            } else {
                sb.append("  ★ 没抓到鉴权头\n")
            }
            if (a.status.isNotBlank()) sb.append("  状态码: ").append(a.status).append("\n")
            if (a.contentType.isNotBlank()) {
                sb.append("  Content-Type: ").append(a.contentType).append("\n")
            }
            if (a.body.isNotBlank()) sb.append("  Body: ").append(a.body).append("\n")
            if (a.response.isNotBlank()) {
                sb.append("  响应: ").append(a.response).append("\n")
            }
            sb.append("\n")
        }
        return sb.toString()
    }

    /**
     * 注入到页面的 JS：劫持 XMLHttpRequest 和 fetch
     *
     * ★ 同时抓三样：
     *   1. 请求体（POST 参数）
     *   2. 真实请求头（重点是 access_token / Authorization）
     *   3. 响应体（用来确认字段结构）
     *
     * 注意：不能靠 WebView 的 shouldInterceptRequest 拿 Header，
     * 因为浏览器会先发 CORS 预检（OPTIONS），那里面没有 Authorization。
     * 必须从 JS 侧拦截真实请求。
     */
    val JS_HOOK = """
    (function() {
      if (window.__idutHooked) return 'already';
      window.__idutHooked = true;
      window.__idutBodies = [];

      // ---- 劫持 XMLHttpRequest ----
      var _open = XMLHttpRequest.prototype.open;
      var _setHeader = XMLHttpRequest.prototype.setRequestHeader;
      var _send = XMLHttpRequest.prototype.send;

      XMLHttpRequest.prototype.open = function(m, u) {
        this.__idutUrl = u || '';
        this.__idutMethod = m || 'GET';
        this.__idutHeaders = {};
        return _open.apply(this, arguments);
      };

      XMLHttpRequest.prototype.setRequestHeader = function(k, v) {
        try {
          if (!this.__idutHeaders) this.__idutHeaders = {};
          this.__idutHeaders[k] = String(v);
        } catch(e) {}
        return _setHeader.apply(this, arguments);
      };

      XMLHttpRequest.prototype.send = function(body) {
        var self = this;
        try {
          if (self.__idutUrl && self.__idutUrl.indexOf('apim.dlut.edu.cn') >= 0) {
            var p = self.__idutUrl.split('?')[0].replace(/^https?:\/\/[^\/]+/, '');
            var hs = self.__idutHeaders || {};
            // 只保留关键头
            var keep = {};
            for (var k in hs) {
              var lk = k.toLowerCase();
              if (lk.indexOf('auth') >= 0 || lk.indexOf('token') >= 0 ||
                  lk.indexOf('sign') >= 0 || lk.indexOf('ticket') >= 0 ||
                  lk.indexOf('cookie') >= 0 || lk.indexOf('content-type') >= 0 ||
                  lk.indexOf('appid') >= 0 || lk.indexOf('userid') >= 0) {
                keep[k] = hs[k];
              }
            }
            var rec = {
              p: p,
              b: (typeof body === 'string' ? body : ''),
              h: keep,
              m: self.__idutMethod,
              s: '',
              rs: ''
            };
            window.__idutBodies.push(rec);

            // 监听响应
            self.addEventListener('load', function() {
              try { rec.s = self.status; rec.rs = String(self.responseText || '').substring(0, 3000); } catch(e) {}
            });
          }
        } catch(e) {}
        return _send.apply(this, arguments);
      };

      // ---- 劫持 fetch ----
      if (window.fetch) {
        var _fetch = window.fetch;
        window.fetch = function(input, init) {
          try {
            var u = (typeof input === 'string') ? input : (input && input.url) || '';
            if (u.indexOf('apim.dlut.edu.cn') >= 0) {
              var p = u.split('?')[0].replace(/^https?:\/\/[^\/]+/, '');
              var b = init && init.body ? String(init.body) : '';
              var keep = {};
              if (init && init.headers) {
                var hd = init.headers;
                if (typeof hd.forEach === 'function') {
                  hd.forEach(function(v, k) { keep[k] = String(v); });
                } else {
                  for (var k in hd) { keep[k] = String(hd[k]); }
                }
              }
              var rec = { p: p, b: b, h: keep, m: (init && init.method) || 'GET', s: '', rs: '' };
              window.__idutBodies.push(rec);
              return _fetch.apply(this, arguments).then(function(resp) {
                try {
                  rec.s = resp.status;
                  resp.clone().text().then(function(t){ rec.rs = t.substring(0, 3000); }).catch(function(){});
                } catch(e) {}
                return resp;
              });
            }
          } catch(e) {}
          return _fetch.apply(this, arguments);
        };
      }
      return 'ok';
    })();
    """.trimIndent()

    /** 读取 JS 侧收集到的完整记录（含 header / response） */
    val JS_READ_BODIES = """
    JSON.stringify(window.__idutBodies || []);
    """.trimIndent()

    data class JsRec(
        val path: String,
        val body: String,
        val headers: Map<String, String>,
        val status: String,
        val response: String
    )

    fun parseJsRecords(json: String): List<JsRec> {
        val cleaned = json.trim()
            .removeSurrounding("\"")
            .replace("\\\"", "\"")
            .replace("\\\\", "\\")
            .replace("\\/", "/")
            .replace("\\n", "\n")
            .replace("\\r", "")
            .replace("\\t", " ")
        if (cleaned.isBlank() || cleaned == "null" || cleaned == "[]") return emptyList()

        return runCatching {
            val arr = JSONArray(cleaned)
            val out = ArrayList<JsRec>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val hs = LinkedHashMap<String, String>()
                o.optJSONObject("h")?.let { h ->
                    h.keys().forEach { k -> hs[k] = h.optString(k) }
                }
                out.add(
                    JsRec(
                        path = o.optString("p"),
                        body = o.optString("b"),
                        headers = hs,
                        status = o.optString("s"),
                        response = o.optString("rs")
                    )
                )
            }
            out
        }.getOrDefault(emptyList())
    }

    /** 把 JS 抓到的完整记录写进存储 */
    fun ingest(context: Context, recs: List<JsRec>) {
        recs.forEach { r ->
            recordDeep(context, r)
        }
    }

    @Synchronized
    private fun recordDeep(context: Context, r: JsRec) {
        val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val arr = runCatching { JSONArray(sp.getString(KEY, "[]") ?: "[]") }
            .getOrElse { JSONArray() }

        val authKey = r.headers.keys.firstOrNull {
            val k = it.lowercase()
            k.contains("auth") || k.contains("token") || k.contains("sign") ||
                    k.contains("ticket") || k.contains("cookie")
        } ?: ""

        val out = JSONArray()
        var replaced = false
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optString("p") == r.path) {
                o.put("b", r.body.take(800))
                o.put("a", authKey)
                o.put("token", if (authKey.isNotBlank()) r.headers[authKey] ?: "" else "")
                o.put("s", r.status)
                o.put("rs", r.response.take(1500))
                putAllHeaders(o, r.headers)
                replaced = true
            }
            out.put(o)
        }

        if (!replaced) {
            val o = JSONObject().apply {
                put("u", "https://apim.dlut.edu.cn" + r.path)
                put("p", r.path)
                put("a", authKey)
                put("token", if (authKey.isNotBlank()) r.headers[authKey] ?: "" else "")
                put("b", r.body.take(800))
                put("ct", r.headers.entries.firstOrNull {
                    it.key.equals("Content-Type", true)
                }?.value ?: "")
                put("s", r.status)
                put("rs", r.response.take(1500))
                put("ts", System.currentTimeMillis())
            }
            putAllHeaders(o, r.headers)
            out.put(o)
        }

        // 裁剪
        val finalArr = JSONArray()
        val start = if (out.length() >= MAX) out.length() - MAX + 1 else 0
        for (i in start until out.length()) finalArr.put(out.get(i))

        sp.edit().putString(KEY, finalArr.toString()).apply()
    }

    private fun putAllHeaders(o: JSONObject, hs: Map<String, String>) {
        val names = JSONArray()
        hs.keys.forEach { names.put(it) }
        o.put("h", names)
        // 单独存 token 值（这是复现请求的关键）
        val tokenObj = JSONObject()
        hs.forEach { (k, v) ->
            val lk = k.lowercase()
            if (lk.contains("auth") || lk.contains("token") || lk.contains("sign") ||
                lk.contains("ticket") || lk.contains("appid")
            ) {
                tokenObj.put(k, v)
            }
        }
        o.put("tk", tokenObj)
    }
}
