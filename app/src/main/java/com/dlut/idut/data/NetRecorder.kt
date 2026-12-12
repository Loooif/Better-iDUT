package com.dlut.idut.data

import android.content.Context
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * 网络请求录制器
 *
 * 原理：WebViewClient.shouldInterceptRequest 会在每个请求发出前被调用。
 * 我们在这里记录 URL、方法、类型，然后返回 null 让请求照常进行（不改变任何行为）。
 *
 * 用途：用户正常使用 i大工 页面时，自动把背后的接口全部收集下来。
 * 之后开发者从这些记录里挑出真正的数据接口，改写进 Repo.kt。
 */
object NetRecorder {

    private const val PREFS = "net_recorder"
    private const val KEY_RECORDS = "records"

    /** 最多保留多少条，防止内存/磁盘爆掉 */
    private const val MAX_RECORDS = 400

    /** 去重用：url+method */
    private val seen = ConcurrentHashMap<String, Long>()

    data class Record(
        val method: String,
        val url: String,
        val host: String,
        val path: String,
        val resourceType: String,
        val time: Long
    )

    /**
     * 在 shouldInterceptRequest 里调用。
     * 返回 null 表示"不拦截，让请求正常走"。
     */
    fun onRequest(context: Context, request: WebResourceRequest): WebResourceResponse? {
        runCatching {
            val url = request.url.toString()
            val method = request.method ?: "GET"

            // 过滤掉静态资源和无意义的请求
            if (!isInteresting(url)) return null

            val key = "$method $url"
            if (seen.containsKey(key)) return null

            seen[key] = System.currentTimeMillis()

            val rec = Record(
                method = method,
                url = url,
                host = request.url.host ?: "",
                path = request.url.path ?: "",
                resourceType = guessType(url),
                time = System.currentTimeMillis()
            )
            append(context, rec)
        }
        return null
    }

    /** 只记录可能是数据接口的请求 */
    private fun isInteresting(url: String): Boolean {
        val lower = url.lowercase()

        // 排除静态资源
        val skipExt = listOf(
            ".css", ".png", ".jpg", ".jpeg", ".gif", ".svg", ".webp", ".ico",
            ".woff", ".woff2", ".ttf", ".eot", ".mp4", ".mp3", ".map"
        )
        if (skipExt.any { lower.endsWith(it) || lower.contains("$it?") }) return false

        // 排除常见埋点/统计
        val skipWords = listOf(
            "analytics", "beacon", "sentry", "umeng", "gtag", "collect?",
            "log?", "ping", "tracker", "monitor"
        )
        if (skipWords.any { lower.contains(it) }) return false

        // 只要这些域名的请求
        return lower.contains("dlut.edu.cn") || lower.contains("portal")
    }

    private fun guessType(url: String): String {
        val lower = url.lowercase()
        return when {
            lower.contains(".json") -> "json"
            lower.contains("query") || lower.contains("get") ||
                    lower.contains("list") || lower.contains("info") -> "api?"
            lower.contains(".html") -> "html"
            lower.endsWith(".js") || lower.contains(".js?") -> "js"
            else -> "other"
        }
    }

    @Synchronized
    private fun append(context: Context, rec: Record) {
        val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = sp.getString(KEY_RECORDS, "[]") ?: "[]"
        val arr = runCatching { JSONArray(raw) }.getOrElse { JSONArray() }

        // 超过上限，丢掉最旧的
        val out = JSONArray()
        val start = if (arr.length() >= MAX_RECORDS) arr.length() - MAX_RECORDS + 1 else 0
        for (i in start until arr.length()) out.put(arr.get(i))

        out.put(JSONObject().apply {
            put("m", rec.method)
            put("u", rec.url)
            put("h", rec.host)
            put("p", rec.path)
            put("t", rec.resourceType)
            put("ts", rec.time)
        })

        sp.edit().putString(KEY_RECORDS, out.toString()).apply()
    }

    /** 读取全部记录，新的在前 */
    fun load(context: Context): List<Record> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_RECORDS, "[]") ?: "[]"
        val arr = runCatching { JSONArray(raw) }.getOrElse { return emptyList() }
        val out = ArrayList<Record>(arr.length())
        for (i in arr.length() - 1 downTo 0) {
            val o = arr.optJSONObject(i) ?: continue
            out.add(
                Record(
                    method = o.optString("m", "GET"),
                    url = o.optString("u"),
                    host = o.optString("h"),
                    path = o.optString("p"),
                    resourceType = o.optString("t"),
                    time = o.optLong("ts")
                )
            )
        }
        return out
    }

    fun clear(context: Context) {
        seen.clear()
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().remove(KEY_RECORDS).apply()
    }

    fun count(context: Context): Int = load(context).size

    /**
     * 导出成精简文本，方便直接粘贴给他人。
     * 按 host 分组，只保留路径，去掉冗长的查询参数。
     */
    fun export(context: Context): String {
        val list = load(context)
        if (list.isEmpty()) return "（暂无记录）"

        val sb = StringBuilder()
        sb.append("共 ${list.size} 条请求\n")
        sb.append("=".repeat(40)).append("\n\n")

        list.groupBy { it.host }.forEach { (host, items) ->
            sb.append("【").append(host).append("】\n")
            items.distinctBy { it.path }.forEach { r ->
                sb.append(r.method).append("  ").append(r.path)
                if (r.resourceType != "other") sb.append("   [").append(r.resourceType).append("]")
                sb.append("\n")
            }
            sb.append("\n")
        }
        return sb.toString()
    }
}
