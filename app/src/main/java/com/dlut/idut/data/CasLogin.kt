package com.dlut.idut.data

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * CAS 账号密码登录（复刻 i大工 的 pword 机制）
 *
 * 【机制说明】（2026-11-30 从官方 login12.js 逆向确认）
 *
 *   CAS 登录表单关键字段：
 *     un      用户名（明文）
 *     pd      密码（明文，仅本地，不上送）
 *     lt      登录票据（每次访问登录页新生成）
 *     ul      = 用户名长度
 *     pl      = 密码长度
 *     sl      = 0（密码登录）/ 1（短信登录）
 *     rsa     = strEnc(un + pd + lt, '1', '2', '3')   ← ★ 这就是 pword
 *     execution = e1s1
 *     _eventId  = submit
 *
 *   strEnc 是标准 3DES（密钥分别为 "1"、"2"、"3"）。
 *
 * 【为什么这样能"顶掉"其他客户端】
 *   每次调用都走完整的 CAS 登录流程，服务端会：
 *     1. 签发新的 CASTGC（TGT）
 *     2. 原 TGT 若绑定会话策略为"独占"，旧客户端随即失效
 *   这正是 i大工 官方客户端能做到"登录后其他端下线"的原因。
 */
object CasLogin {

    private const val TAG = "IDUT_CASLOGIN"
    private const val CAS = "https://sso.dlut.edu.cn/cas"
    private const val UA =
        "Mozilla/5.0 (Linux; Android 14; PJU110 Build/UKQ1.231003.002) " +
                "AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 " +
                "Chrome/120.0.6099.144 Mobile Safari/537.36 iDaGong/5.1.0"

    /** 登录结果 */
    data class Result(
        val ok: Boolean,
        val castgc: String? = null,
        val message: String = ""
    )

    /**
     * 用账号密码登录 CAS
     *
     * @param service 登录成功后要跳转的 service（可为空，仅取 CASTGC）
     * @return 是否成功 + 新的 CASTGC
     */
    suspend fun login(
        context: Context,
        username: String,
        password: String,
        service: String? = null
    ): Result = withContext(Dispatchers.IO) {
        runCatching {
            // ---------- ① 取登录页，拿 lt / execution ----------
            val loginUrl = if (service.isNullOrBlank()) "$CAS/login"
            else "$CAS/login?service=${URLEncoder.encode(service, "UTF-8")}"

            val pageConn = URL(loginUrl).openConnection() as HttpURLConnection
            pageConn.requestMethod = "GET"
            pageConn.instanceFollowRedirects = false
            pageConn.connectTimeout = 12000
            pageConn.readTimeout = 15000
            pageConn.setRequestProperty("User-Agent", UA)

            val cookies = LinkedHashMap<String, String>()
            pageConn.headerFields["Set-Cookie"]?.forEach { raw ->
                val first = raw.substringBefore(';')
                val n = first.substringBefore('=', "")
                val v = first.substringAfter('=', "")
                if (n.isNotBlank()) cookies[n] = v
            }
            val page = pageConn.inputStream?.bufferedReader()?.use { it.readText() } ?: ""
            val status = pageConn.responseCode
            pageConn.disconnect()

            // 已经登录（302 到 service 带 ticket）
            if (status in 300..399) {
                val existing = cookies["CASTGC"]
                if (!existing.isNullOrBlank()) {
                    return@runCatching Result(true, existing, "已登录")
                }
            }

            val lt = Regex("""id="lt"[^>]*value="([^"]+)"""").find(page)?.groupValues?.get(1)
                ?: Regex("""name="lt"[^>]*value="([^"]+)"""").find(page)?.groupValues?.get(1)
            val execution = Regex("""name="execution"[^>]*value="([^"]+)"""")
                .find(page)?.groupValues?.get(1) ?: "e1s1"

            if (lt.isNullOrBlank()) {
                Log.w(TAG, "未取到 lt，可能页面结构变化")
                return@runCatching Result(false, null, "无法获取登录票据")
            }

            // ---------- ② 计算 pword ----------
            val rsa = Des3.strEnc(username + password + lt, "1", "2", "3")

            // ---------- ③ 提交登录 ----------
            val postBody = buildString {
                append("username=").append(URLEncoder.encode(username, "UTF-8"))
                append("&password=").append(URLEncoder.encode(password, "UTF-8"))
                append("&ul=").append(username.length)
                append("&pl=").append(password.length)
                append("&sl=0")
                append("&rsa=").append(URLEncoder.encode(rsa, "UTF-8"))
                append("&lt=").append(URLEncoder.encode(lt, "UTF-8"))
                append("&execution=").append(URLEncoder.encode(execution, "UTF-8"))
                append("&_eventId=submit")
            }.replace("username=", "un=")   // 表单字段名是 un

            val postConn = URL("$CAS/login" +
                    (if (service.isNullOrBlank()) "" else
                        "?service=${URLEncoder.encode(service, "UTF-8")}"))
                .openConnection() as HttpURLConnection

            postConn.requestMethod = "POST"
            postConn.instanceFollowRedirects = false
            postConn.doOutput = true
            postConn.connectTimeout = 15000
            postConn.readTimeout = 20000
            postConn.setRequestProperty("User-Agent", UA)
            postConn.setRequestProperty(
                "Content-Type",
                "application/x-www-form-urlencoded; charset=UTF-8"
            )
            postConn.setRequestProperty("Referer", loginUrl)
            if (cookies.isNotEmpty()) {
                postConn.setRequestProperty(
                    "Cookie",
                    cookies.entries.joinToString("; ") { "${it.key}=${it.value}" }
                )
            }
            postConn.outputStream.use { it.write(postBody.toByteArray(Charsets.UTF_8)) }

            val code = postConn.responseCode
            val location = postConn.getHeaderField("Location") ?: ""
            val newCookies = LinkedHashMap(cookies)
            postConn.headerFields["Set-Cookie"]?.forEach { raw ->
                val first = raw.substringBefore(';')
                val n = first.substringBefore('=', "")
                val v = first.substringAfter('=', "")
                if (n.isNotBlank()) newCookies[n] = v
            }
            postConn.disconnect()

            val castgc = newCookies["CASTGC"]

            when {
                castgc.isNullOrBlank() -> {
                    Log.w(TAG, "登录失败：未拿到 CASTGC（HTTP $code, Location=${location.take(80)}）")
                    Result(false, null, "账号或密码不正确")
                }
                else -> {
                    Log.i(TAG, "✓ CAS 登录成功，CASTGC=${castgc.take(28)}…")
                    // 写回 CookieManager，供 WebView 使用
                    runCatching {
                        val cm = android.webkit.CookieManager.getInstance()
                        cm.setCookie(
                            "https://sso.dlut.edu.cn",
                            "CASTGC=$castgc; Path=/; Domain=.dlut.edu.cn; " +
                                    "Max-Age=31536000; Secure"
                        )
                        cm.flush()
                    }
                    Result(true, castgc, "登录成功")
                }
            }
        }.getOrElse {
            Log.e(TAG, "登录异常", it)
            Result(false, null, "网络错误：${it.message}")
        }
    }
}
