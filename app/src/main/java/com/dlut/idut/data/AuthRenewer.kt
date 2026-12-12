package com.dlut.idut.data

import android.content.Context
import android.util.Base64
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * 登录态管理与自动续期
 *
 * 【设计目标】
 *   复刻 i大工 官方客户端（MyDUT）的登录模型，实现「几乎永不掉线」。
 *
 * 【续期优先级】
 *   ① 内存/prefs 中的 accessToken 仍有效 → 直接使用
 *   ② Cookie 中还有有效 accessToken → 取回
 *   ③ **有保存的账号密码 → 重新走 CAS 登录**（等同官方的 pword 机制）
 *   ④ 有 CASTGC → 走 OAuth2 换新 token
 *   ⑤ 都失败 → 返回 null，调用方提示重新登录
 *
 * 【为什么 ③ 最重要】
 *   官方客户端保存 pword（账号+密码的加密凭据），票据过期时用它重新登录。
 *   每次完整登录会让服务端重建会话，这既是"永不掉线"的关键，
 *   也是"登录后其他端下线"的原因。
 *
 * 【OAuth2 换 token 流程】（2026-11-30 实测通过）
 *   CASTGC → GET /cas/oauth2.0/authorize?... → code=ST-xxx
 *          → GET /sems-authc/oauth2/casToken/{code}/nup → accessToken
 */
object AuthRenewer {

    private const val TAG = "IDUT_AUTH"

    /**
     * 提前续期的兜底窗口（秒）
     *
     * 只在「拿不到 iat（签发时间）」时才用这个固定值。
     * 正常情况走下面的「用一半就换」策略 —— 见 [needsRenew]。
     */
    private const val EARLY_RENEW_SECONDS = 300L

    private const val UA =
        "Mozilla/5.0 (Linux; Android 14; PJU110) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/120.0.6099.144 Mobile Safari/537.36"

    // ==================== JWT 有效期 ====================

    /** 解析 JWT 的过期时间戳（秒），失败返回 0 */
    fun tokenExpiry(token: String): Long {
        return runCatching {
            val parts = token.split(".")
            if (parts.size != 3) return 0
            var p = parts[1].replace('-', '+').replace('_', '/')
            while (p.length % 4 != 0) p += "="
            val json = String(Base64.decode(p, Base64.NO_WRAP), Charsets.UTF_8)
            JSONObject(json).optLong("exp", 0)
        }.getOrDefault(0)
    }

    /** 解析 JWT 的签发时间戳（秒），失败返回 0 */
    fun tokenIssuedAt(token: String): Long {
        return runCatching {
            val parts = token.split(".")
            if (parts.size != 3) return 0
            var p = parts[1].replace('-', '+').replace('_', '/')
            while (p.length % 4 != 0) p += "="
            val json = String(Base64.decode(p, Base64.NO_WRAP), Charsets.UTF_8)
            JSONObject(json).optLong("iat", 0)
        }.getOrDefault(0)
    }

    /**
     * token 是否该续期
     *
     * 策略与 SessionRefresher 保持一致：**用过一半就换**，不等快过期。
     *
     *   · 有 iat 和 exp → 已用时间超过总寿命一半就续
     *     （比如 2 小时的 token，过 1 小时就换）
     *   · 只有 exp      → 退化到「剩 5 分钟」兜底
     *
     * 为什么不用固定 5 分钟：用户可能刚好在临界点操作，
     * 网络一慢就撞上过期；而且「快过期才续」会把续期压力集中在最后几分钟。
     */
    fun needsRenew(token: String): Boolean {
        if (token.isBlank()) return true
        val exp = tokenExpiry(token)
        if (exp <= 0) return true

        val nowSec = System.currentTimeMillis() / 1000

        val iat = tokenIssuedAt(token)
        if (iat > 0 && exp > iat) {
            val lifetime = exp - iat
            val used = nowSec - iat
            // 已用超过一半就续；用 0.5 而不是更激进的比例，
            // 避免有效期很短的 token 一直处于「该续期」状态
            return used * 2 >= lifetime
        }

        // 拿不到签发时间，只能按剩余窗口判断
        return exp - nowSec < EARLY_RENEW_SECONDS
    }

    // ==================== Cookie 读取 ====================

    /**
     * 从 WebView Cookie 里读 accessToken
     *
     * 注意：getCookie() 对单个 URL 只返回 path 匹配的 cookie，
     * accessToken 的 path 可能是 /tp，所以要遍历多个 URL。
     */
    fun readTokenFromCookie(): String? {
        val cm = android.webkit.CookieManager.getInstance()
        val urls = listOf(
            "https://portal.dlut.edu.cn",
            "https://portal.dlut.edu.cn/",
            "https://portal.dlut.edu.cn/tp/",
            "https://portal.dlut.edu.cn/tp/h",
            "https://apim.dlut.edu.cn/sems-tp-nup/"
        )
        for (u in urls) {
            val ck = runCatching { cm.getCookie(u) }.getOrNull() ?: continue
            val t = ck.split(";")
                .map { it.trim() }
                .firstOrNull { it.startsWith("accessToken=") }
                ?.substringAfter("accessToken=")
            if (!t.isNullOrBlank() && t.length > 100) return t
        }
        return null
    }

    /** 读取 CASTGC */
    fun readCastgc(): String {
        val cm = android.webkit.CookieManager.getInstance()
        listOf(
            "https://sso.dlut.edu.cn",
            "https://sso.dlut.edu.cn/cas/",
            "https://portal.dlut.edu.cn/tp/"
        ).forEach { u ->
            val ck = runCatching { cm.getCookie(u) }.getOrNull() ?: return@forEach
            val v = ck.split(";")
                .map { it.trim() }
                .firstOrNull { it.startsWith("CASTGC=") }
                ?.substringAfter("CASTGC=")
            if (!v.isNullOrBlank()) return v
        }
        return ""
    }

    // ==================== 续期主流程 ====================

    /**
     * 确保拿到可用 token
     */
    suspend fun ensureToken(context: Context): String? {
        // ① prefs 里有且未过期
        val current = IdutApi.getToken(context)
        if (current.isNotBlank() && !needsRenew(current)) return current

        // ② Cookie 里有有效 token
        val fromCookie = readTokenFromCookie()
        if (!fromCookie.isNullOrBlank() && !needsRenew(fromCookie)) {
            IdutApi.saveToken(context, fromCookie)
            Log.i(TAG, "从 Cookie 取回有效 token(len=${fromCookie.length})")
            return fromCookie
        }

        // ③④ 走续期链
        val renewed = renew(context)
        if (!renewed.isNullOrBlank()) return renewed

        // 兜底：Cookie 里有个快过期的，先用着
        if (!fromCookie.isNullOrBlank()) {
            IdutApi.saveToken(context, fromCookie)
            Log.w(TAG, "续期失败，暂用 Cookie 中的旧 token")
            return fromCookie
        }
        return null
    }

    /**
     * 续期主流程
     */
    suspend fun renew(context: Context): String? = withContext(Dispatchers.IO) {
        // ★ 优先级 1：有保存的账号密码 → 重新走 CAS 登录
        val cred = CredentialStore.load(context)
        if (cred != null) {
            Log.i(TAG, "使用保存的凭证重新登录 CAS…")
            val r = CasLogin.login(context, cred.first, cred.second)
            if (r.ok) {
                Log.i(TAG, "CAS 重登成功，换 token…")
                val t = oauth2Exchange(context)
                if (!t.isNullOrBlank()) return@withContext t
            } else {
                Log.w(TAG, "凭证登录失败：${r.message}")
            }
        }

        // 优先级 2：用 CASTGC 走 OAuth2
        val t2 = oauth2Exchange(context)
        if (!t2.isNullOrBlank()) return@withContext t2

        Log.w(TAG, "续期全部失败")
        null
    }

    /**
     * OAuth2 换 token（用当前 CASTGC）
     *
     * ① GET /cas/oauth2.0/authorize → 302 链 → code=ST-xxx-cas
     * ② GET /sems-authc/oauth2/casToken/{code}/nup → accessToken
     */
    private suspend fun oauth2Exchange(context: Context): String? =
        withContext(Dispatchers.IO) {
            val castgc = readCastgc()
            if (castgc.isBlank()) {
                Log.w(TAG, "OAuth2：CASTGC 不存在")
                return@withContext null
            }

            val result = runCatching {
                // ① 拿 code
                val authorizeUrl =
                    "https://sso.dlut.edu.cn/cas/oauth2.0/authorize" +
                            "?client_id=nup&response_type=code" +
                            "&redirect_uri=" + URLEncoder.encode(
                        "https://portal.dlut.edu.cn/tp/cas.html", "UTF-8"
                    ) +
                            "&scope=all"

                var url = authorizeUrl
                var code: String? = null
                var hops = 0

                while (hops < 6) {
                    hops++
                    val conn = URL(url).openConnection() as HttpURLConnection
                    conn.requestMethod = "GET"
                    conn.instanceFollowRedirects = false
                    conn.connectTimeout = 12000
                    conn.readTimeout = 15000
                    conn.setRequestProperty("Cookie", "CASTGC=$castgc")
                    conn.setRequestProperty("User-Agent", UA)

                    val status = conn.responseCode
                    val loc = conn.getHeaderField("Location") ?: ""
                    conn.disconnect()

                    if (loc.contains("code=")) {
                        code = loc.substringAfter("code=").substringBefore("&")
                        break
                    }
                    if (status in 300..399 && loc.isNotBlank()) {
                        url = if (loc.startsWith("http")) loc
                        else URL(URL(url), loc).toString()
                    } else break
                }

                if (code.isNullOrBlank()) {
                    Log.w(TAG, "OAuth2：未取到 code")
                    return@runCatching null
                }
                Log.i(TAG, "OAuth2 code=${code.take(24)}…")

                // ② 换 token
                val tokenUrl = "https://apim.dlut.edu.cn/sems-authc/oauth2/casToken/" +
                        URLEncoder.encode(code, "UTF-8") + "/nup?casDelegate=null"

                val conn2 = URL(tokenUrl).openConnection() as HttpURLConnection
                conn2.requestMethod = "GET"
                conn2.connectTimeout = 12000
                conn2.readTimeout = 15000
                conn2.setRequestProperty("User-Agent", UA)
                conn2.setRequestProperty("Origin", "https://portal.dlut.edu.cn")
                conn2.setRequestProperty("Referer", "https://portal.dlut.edu.cn/tp/cas.html")

                val body = conn2.inputStream?.bufferedReader()?.use { it.readText() } ?: ""
                conn2.disconnect()

                val obj = JSONObject(body)
                if (obj.optInt("code") != 200) {
                    Log.w(TAG, "OAuth2：casToken 返回 ${obj.optString("msg")}")
                    return@runCatching null
                }
                obj.optJSONObject("data")?.optString("accessToken")
            }.getOrNull()

            if (!result.isNullOrBlank() && result.length > 100) {
                IdutApi.saveToken(context, result)
                runCatching {
                    android.webkit.CookieManager.getInstance().setCookie(
                        "https://portal.dlut.edu.cn/tp/",
                        "accessToken=$result; Path=/; Max-Age=31536000; Secure"
                    )
                    android.webkit.CookieManager.getInstance().flush()
                }
                Log.i(TAG, "✓ OAuth2 换 token 成功(len=${result.length})")
                result
            } else null
        }

    // ==================== CAS 免密登录子系统 ====================

    /**
     * 用 CASTGC 免密登录任意子系统，拿 ST 票据
     *
     * GET https://sso.dlut.edu.cn/cas/login?service=xxx
     *   Cookie: CASTGC=TGT-xxx
     * → 302 Location: xxx?ticket=ST-xxx-cas
     */
    fun casLogin(serviceUrl: String): String? {
        val castgc = readCastgc()
        if (castgc.isBlank()) {
            Log.w(TAG, "casLogin 失败：CASTGC 不存在")
            return null
        }

        return runCatching {
            val encoded = URLEncoder.encode(serviceUrl, "UTF-8")
            val conn = URL("https://sso.dlut.edu.cn/cas/login?service=$encoded")
                .openConnection() as HttpURLConnection
            conn.requestMethod = "GET"
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 12000
            conn.readTimeout = 15000
            conn.setRequestProperty("Cookie", "CASTGC=$castgc")
            conn.setRequestProperty("User-Agent", UA)

            val code = conn.responseCode
            val location = conn.getHeaderField("Location") ?: ""
            conn.disconnect()

            if (code in 300..399 && location.contains("ticket=")) {
                location.substringAfter("ticket=").substringBefore("&").also {
                    Log.i(TAG, "casLogin 成功：$serviceUrl → ${it.take(20)}…")
                }
            } else {
                Log.w(TAG, "casLogin 失败：HTTP $code")
                null
            }
        }.getOrNull()
    }

    // ==================== 诊断 ====================

    /** 当前登录态摘要 */
    fun status(context: Context): String {
        val token = IdutApi.getToken(context)
        val exp = tokenExpiry(token)
        val now = System.currentTimeMillis() / 1000
        val castgc = readCastgc()
        val cred = CredentialStore.has(context)

        return buildString {
            append("token: ")
            if (token.isBlank()) append("无\n")
            else {
                append("${token.take(16)}…\n")
                append("过期: ")
                append(
                    if (exp > now) "还有 ${(exp - now) / 3600} 小时"
                    else "已过期 ${(now - exp) / 3600} 小时"
                )
                append("\n")
            }
            append("CASTGC: ${if (castgc.isNotBlank()) "有" else "无"}\n")
            // 微哨 skey 的状态 —— 这一环之前没人管，是掉登录的主因
            append("微哨: ").append(SessionRefresher.health(context))
        }
    }
}
