package com.dlut.idut.data

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * 玉兰卡余额读取
 *
 * 【数据源】
 *   GET https://lightapp.m.dlut.edu.cn/api/library/library/ecard?verify={verify}
 *
 *   verify 来自账号登录响应（WhistleAuth.LoginResult.verify）。
 *   网页 CAS 登录拿不到 verify，所以只有账号登录才能用这条接口。
 *
 * 【返回格式】
 *   { "errcode": 0, "data": [ { "title": "余额", "value": "145.00" } ] }
 *
 * 【能力边界】
 *   这个接口只给余额（和少量卡片信息）。
 *   充值、消费流水、挂失、虚拟卡都只在官方玉兰卡 H5 里，
 *   需要通过 card.m.dlut.edu.cn 打开（需 whistle 容器协议）。
 */
object CardRepository {

    private const val TAG = "IDUT_CARD"
    private const val LIGHTAPP_URL = "https://lightapp.m.dlut.edu.cn/api/library/library/ecard"

    private const val UA =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/122.0.0.0 Mobile Safari/537.36"

    /** 玉兰卡信息 */
    data class CardInfo(
        val balance: String,
        val items: List<Pair<String, String>>,
        val lastTime: String?,
        val source: String
    )

    sealed class Result {
        data class Ok(val info: CardInfo) : Result()
        data class NeedLogin(val message: String) : Result()
        data class Error(val message: String, val debug: String) : Result()
    }

    /**
     * 从玉兰卡 H5 页面的可见文本里提取余额
     *
     * 用于没有 verify 的场景（网页登录）。
     * 做法：把 JS 注入页面，读取 body 文本，用正则找「余额」后面的金额。
     *
     * @param pageText WebView 拿到的页面纯文本
     */
    fun parseBalanceFromText(pageText: String): String? {
        if (pageText.isBlank()) return null

        // 优先匹配「余额: ¥145.00」这类
        val patterns = listOf(
            Regex("""余额[:：\s]*[¥￥]?\s*(-?\d+(?:\.\d{1,2})?)"""),
            Regex("""[¥￥]\s*(-?\d+(?:\.\d{1,2})?)"""),
            Regex("""余额[^\d]{0,10}(-?\d+(?:\.\d{1,2})?)""")
        )
        for (p in patterns) {
            val m = p.find(pageText)?.groupValues?.getOrNull(1)
            if (!m.isNullOrBlank()) return m
        }
        return null
    }

    /**
     * 读取玉兰卡
     *
     * @param verify 账号登录返回的 verify 令牌
     */
    suspend fun load(context: Context, verify: String?): Result =
        withContext(Dispatchers.IO) {
            val debug = StringBuilder()

            val url = if (verify.isNullOrBlank()) {
                debug.appendLine("没有 verify，改用仅带 whistlekey Cookie 的请求")
                LIGHTAPP_URL
            } else {
                "$LIGHTAPP_URL?verify=${URLEncoder.encode(verify, "UTF-8")}"
            }

            val resp = request(url, debug)

            if (resp.code in 200..299) {
                parse(resp.body)?.let {
                    Log.i(TAG, "✓ 玉兰卡余额 ${it.balance}")
                    return@withContext Result.Ok(it)
                }
                debug.appendLine("接口返回了，但没解析到余额")
                debug.appendLine(resp.body.take(200))
            } else {
                debug.appendLine("HTTP ${resp.code}")
                if (resp.code == 401) {
                    return@withContext Result.NeedLogin("登录态已失效，请重新登录")
                }
            }

            if (verify.isNullOrBlank()) {
                Result.NeedLogin("需要账号登录后才能读取玉兰卡（网页登录没有 verify 令牌）")
            } else {
                Result.Error("没读到余额，学校接口可能临时不可用", debug.toString())
            }
        }

    private fun parse(body: String): CardInfo? {
        val json = runCatching { JSONObject(body) }.getOrNull() ?: return null
        if (json.optInt("errcode", 0) != 0) return null

        val data = json.opt("data") ?: return null
        val items: List<JSONObject> = when (data) {
            is JSONArray -> (0 until data.length()).mapNotNull { data.optJSONObject(it) }
            is JSONObject -> listOf(data)
            else -> emptyList()
        }
        if (items.isEmpty()) return null

        val pairs = items.mapNotNull { o ->
            val t = o.optString("title")
            val v = o.optString("value")
            if (t.isBlank() && v.isBlank()) null else t to v
        }

        val chosen = items.firstOrNull {
            it.optString("title").contains("余额") || it.optString("title").contains("玉兰")
        } ?: items.first()

        val balance = cleanMoney(chosen.optString("value"))
        if (balance.isBlank()) return null

        val lastTime = listOf("last_time", "lastTime", "update_time", "time")
            .map { chosen.optString(it) }
            .firstOrNull { it.isNotBlank() }

        return CardInfo(balance, pairs, lastTime, "玉兰卡接口")
    }

    private fun cleanMoney(raw: String): String {
        val cleaned = raw
            .replace("\"", "").replace("'", "")
            .replace("¥", "").replace("￥", "").replace("元", "").replace(",", "")
            .trim()
        return Regex("""-?\d+(?:\.\d{1,2})?""").find(cleaned)?.value.orEmpty()
    }

    private data class Resp(val code: Int, val body: String)

    private fun request(url: String, debug: StringBuilder): Resp {
        var current = url
        var lastCode = -1
        var lastBody = ""

        for (attempt in 0 until 6) {
            val conn = (URL(current).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 20_000
                instanceFollowRedirects = false
                requestMethod = "GET"
                setRequestProperty("User-Agent", UA)
                setRequestProperty("Accept", "application/json, text/html;q=0.9,*/*;q=0.8")
                setRequestProperty("Referer", "https://card.m.dlut.edu.cn/")
                android.webkit.CookieManager.getInstance().getCookie(current)
                    ?.takeIf { it.isNotBlank() }
                    ?.let { setRequestProperty("Cookie", it) }
            }

            val code = try {
                conn.responseCode
            } catch (e: Exception) {
                conn.disconnect()
                debug.appendLine("请求失败: ${e.message.orEmpty().take(100)}")
                return Resp(-1, "")
            }
            lastCode = code

            if (code in 300..399) {
                val loc = conn.getHeaderField("Location")
                conn.disconnect()
                if (loc.isNullOrBlank()) break
                current = runCatching { URL(URL(current), loc).toString() }.getOrNull() ?: break
                continue
            }

            lastBody = try {
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            } catch (e: Exception) {
                ""
            }
            conn.disconnect()
            break
        }
        return Resp(lastCode, lastBody)
    }
}
