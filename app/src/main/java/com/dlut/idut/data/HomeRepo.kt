package com.dlut.idut.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * 首页数据仓库
 *
 * 全部数据来自 i大工 apim 接口，已用真实 token 验证通过（2026-11-29 22:19）：
 *
 *   POST /weChat/getPassCard       → 玉兰卡  {"balance":"145.0","effectdate":"2030-08-25"}
 *   POST /weChat/getWlzzList       → 校园网  {"dynamicUsedFlow":"3.68","dynamicRemainFlow":"146.32","fee":"0"}
 *   POST /weChat/getMyCloudInfo    → 网盘    {"quota":"200 GB","used":"0 bytes","groups":["航拍素材","DUT-GW"]}
 *   POST /weChat/getBookNumber     → 借书    {"books":0,"pregs":0,"flag":"正常"}
 *   POST /weChat/getMyInfo         → 用户    {"USER_NAME":"卢意方","ID_NUMBER":"...","UNIT_NAME":"..."}
 *   POST /weChat/getLearnweekbyDate→ 周次    {"schoolYear":"2026-2027","learnWeek":"13","semester":"1"}
 */
object HomeRepo {

    private const val BASE = "https://apim.dlut.edu.cn/sems-tp-nup"

    /** 玉兰卡 */
    data class CardInfo(
        val balance: String,
        val expireDate: String,
        val yesterday: String
    )

    /** 校园网 */
    data class NetInfo(
        val usedGb: String,
        val remainGb: String,
        val fee: String
    )

    /** 网盘 */
    data class CloudInfo(
        val quota: String,
        val used: String,
        val groups: List<String>
    )

    /** 用户 */
    data class UserProfile(
        val name: String,
        val studentId: String,
        val sex: String,
        val college: String,
        val email: String
    )

    /** 首页聚合数据 */
    data class HomeSnapshot(
        val card: CardInfo? = null,
        val net: NetInfo? = null,
        val cloud: CloudInfo? = null,
        val user: UserProfile? = null,
        val books: Int = 0,
        val week: Int = 0,
        val error: String = ""
    )

    /**
     * POST 请求（token 失效时自动续期重试一次）
     *
     * 有些情况下预检认为 token 有效，但服务端已经判定失效（时钟偏差、
     * 服务端提前失效等），此时返回 401。这里捕获到 401 就强制续期重试。
     */
    private suspend fun postWithRetry(
        context: Context,
        path: String,
        token: String
    ): JSONObject? {
        val first = post(path, token)
        if (first != null) return first

        // 可能是 token 刚失效，强制续期后重试一次
        val fresh = AuthRenewer.renew(context) ?: return null
        android.util.Log.i("IDUT_HOME", "$path 首次失败，已续期，重试中")
        return post(path, fresh)
    }

    private fun post(path: String, token: String): JSONObject? {
        return runCatching {
            val conn = URL("$BASE$path").openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.connectTimeout = 12000
            conn.readTimeout = 15000
            conn.setRequestProperty("Content-Type", "application/json;charset=utf-8")
            conn.setRequestProperty("Authorization", "Bearer $token")
            conn.setRequestProperty("Origin", "https://portal.dlut.edu.cn")
            conn.setRequestProperty("Referer", "https://portal.dlut.edu.cn/")
            conn.setRequestProperty(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 14; PJU110) AppleWebKit/537.36 " +
                        "(KHTML, like Gecko) Chrome/120.0.6099.144 Mobile Safari/537.36 iDaGong/5.1.0"
            )
            conn.outputStream.use { it.write("{}".toByteArray()) }

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
            conn.disconnect()

            android.util.Log.i("IDUT_HOME", "$path → HTTP $code | ${text.take(200)}")
            if (code !in 200..299) null
            else {
                val o = JSONObject(text)
                if (o.optInt("code") == 200) o else null
            }
        }.getOrNull()
    }

    /**
     * 拉取全部首页数据
     *
     * 任何一个接口失败都不影响其他数据，各自独立。
     */
    suspend fun fetchAll(context: Context): HomeSnapshot = withContext(Dispatchers.IO) {
        // ★ 自动续期：token 过期时用 Cookie 静默换新 token，不需要用户重新登录
        var token = AuthRenewer.ensureToken(context)

        // 兜底：续期失败但 Cookie 里还留着有效 token，直接取来用
        if (token.isNullOrBlank()) {
            val fromCookie = runCatching {
                android.webkit.CookieManager.getInstance()
                    .getCookie("https://portal.dlut.edu.cn") ?: ""
            }.getOrDefault("")
                .split(";").map { it.trim() }
                .firstOrNull { it.startsWith("accessToken=") }
                ?.substringAfter("accessToken=")
                ?.takeIf { it.length > 100 }

            if (!fromCookie.isNullOrBlank()) {
                IdutApi.saveToken(context, fromCookie)
                token = fromCookie
                android.util.Log.i("IDUT_HOME", "从 Cookie 补回 token")
            }
        }

        if (token.isNullOrBlank()) {
            return@withContext HomeSnapshot(error = "登录已失效，请重新登录")
        }

        // 玉兰卡
        val card = postWithRetry(context, "/weChat/getPassCard", token)?.optJSONObject("data")?.let {
            CardInfo(
                balance = it.optString("balance", "0"),
                expireDate = it.optString("effectdate", ""),
                yesterday = it.optString("yesterdaybalance", "0")
            )
        }

        // 校园网
        val net = postWithRetry(context, "/weChat/getWlzzList", token)?.optJSONObject("data")?.let {
            NetInfo(
                usedGb = it.optString("dynamicUsedFlow", "0"),
                remainGb = it.optString("dynamicRemainFlow", "0"),
                fee = it.optString("fee", "0")
            )
        }

        // 网盘
        val cloud = postWithRetry(context, "/weChat/getMyCloudInfo", token)?.optJSONObject("data")?.let {
            val g = it.optJSONArray("groups")
            val list = ArrayList<String>()
            if (g != null) for (i in 0 until g.length()) list.add(g.optString(i))
            CloudInfo(
                quota = it.optString("quota", ""),
                used = it.optString("used", ""),
                groups = list
            )
        }

        // 借书
        val books = postWithRetry(context, "/weChat/getBookNumber", token)
            ?.optJSONObject("data")?.optInt("books", 0) ?: 0

        // 用户
        val user = postWithRetry(context, "/weChat/getMyInfo", token)?.optJSONObject("data")?.let {
            UserProfile(
                name = it.optString("USER_NAME", ""),
                studentId = it.optString("ID_NUMBER", ""),
                sex = it.optString("USER_SEX", ""),
                college = it.optString("UNIT_NAME", ""),
                email = it.optString("EMAIL", "")
            )
        }

        // 周次
        val week = postWithRetry(context, "/weChat/getLearnweekbyDate", token)
            ?.optJSONObject("data")?.optString("learnWeek")?.toIntOrNull() ?: 0

        HomeSnapshot(
            card = card,
            net = net,
            cloud = cloud,
            user = user,
            books = books,
            week = week,
            error = if (card == null && net == null) "数据获取失败，token 可能已过期" else ""
        )
    }
}
