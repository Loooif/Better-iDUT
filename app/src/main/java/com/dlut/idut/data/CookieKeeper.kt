package com.dlut.idut.data

import android.content.Context
import android.util.Log
import android.webkit.CookieManager

/**
 * Cookie 持久化
 *
 * 【问题根因】
 *   CAS 的 CASTGC 票据默认是 **session cookie**（不带 Max-Age/Expires），
 *   WebView 在会话结束后会丢弃它。CASTGC 一丢，SSO 就没法免密续期，
 *   表现为「每次打开 App 都要重新登录」。
 *
 * 【修复思路】
 *   登录成功后，主动把 CASTGC / JSESSIONIDCAS 等重要票据**重写一遍**，
 *   显式带上 Max-Age=31536000（1 年），强制变成持久化 cookie。
 *   CookieManager 以最后一次 setCookie 为准，所以重写能覆盖原值。
 *
 * 同时也保存一份到 SharedPreferences 作为兜底，
 * 万一 WebView 的 cookie 被系统清理，还能还原。
 */
object CookieKeeper {

    private const val TAG = "IDUT_COOKIE"
    private const val PREFS = "cookie_backup"
    private const val ONE_YEAR = 365L * 24 * 3600

    /**
     * 需要长期保留的关键票据
     *
     * ★ 注意：**不包含 accessToken**
     *   accessToken 是 JWT，长度 913 字符且含 '.'、'-'、'_' 等字符，
     *   用 setCookie 重写容易破坏格式。它由 AuthRenewer 单独管理，
     *   失效时用 CASTGC 换新的即可，不需要持久化到 cookie 里。
     */
    private val KEY_COOKIES = listOf(
        "sso.dlut.edu.cn" to "CASTGC",
        "sso.dlut.edu.cn" to "JSESSIONIDCAS",
        "portal.dlut.edu.cn" to "JSESSIONID"
    )

    /** 可以从备份里恢复的完整域列表 */
    private val BACKUP_HOSTS = listOf(
        "sso.dlut.edu.cn",
        "portal.dlut.edu.cn",
        "apim.dlut.edu.cn",
        "jxgl.dlut.edu.cn"
    )

    /**
     * 把关键票据改写成持久化 cookie
     *
     * 登录成功后立刻调用。
     * @return 成功持久化的票据个数
     */
    fun persist(context: Context): Int {
        val cm = CookieManager.getInstance()
        var count = 0

        KEY_COOKIES.forEach { (host, name) ->
            val url = "https://$host"
            val raw = cm.getCookie(url) ?: return@forEach
            val value = raw.split(";")
                .map { it.trim() }
                .firstOrNull { it.startsWith("$name=") }
                ?.substringAfter("=")
                ?: return@forEach

            if (value.isBlank()) return@forEach

            // 重写：附带 1 年有效期
            val rewritten = buildString {
                append("$name=$value")
                append("; Path=/")
                append("; Max-Age=$ONE_YEAR")
                append("; Expires=Wed, 01 Jan 2031 00:00:00 GMT")
                if (host == "sso.dlut.edu.cn") append("; Domain=.dlut.edu.cn")
                append("; Secure")
            }
            cm.setCookie(url, rewritten)
            count++
            Log.i(TAG, "持久化 $host / $name (len=${value.length})")
        }

        cm.flush()

        // 备份完整 cookie 串
        val backup = BACKUP_HOSTS.associateWith { cm.getCookie("https://$it") ?: "" }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .apply {
                backup.forEach { (host, value) -> putString(host, value) }
            }
            .apply()

        Log.i(TAG, "持久化完成，共 $count 个关键票据")
        return count
    }

    /**
     * 从备份恢复 cookie
     *
     * 启动时调用。如果 WebView 的 cookie 丢了但备份还在，可以还原 SSO 会话。
     * @return 恢复了几个域的 cookie
     */
    fun restore(context: Context): Int {
        val cm = CookieManager.getInstance()
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        var count = 0

        BACKUP_HOSTS.forEach { host ->
            val current = cm.getCookie("https://$host") ?: ""
            val saved = prefs.getString(host, "") ?: ""

            // 只在当前为空、备份有值时恢复
            if (current.isBlank() && saved.isNotBlank()) {
                saved.split(";").map { it.trim() }.filter { it.contains("=") }.forEach { pair ->
                    val name = pair.substringBefore("=")
                    val value = pair.substringAfter("=")
                    if (name.isBlank() || value.isBlank()) return@forEach
                    val rewritten = "$name=$value; Path=/; Max-Age=$ONE_YEAR" +
                            if (host == "sso.dlut.edu.cn") "; Domain=.dlut.edu.cn" else ""
                    cm.setCookie("https://$host", rewritten)
                }
                count++
                Log.i(TAG, "从备份恢复 $host")
            }
        }

        cm.flush()
        return count
    }

    /** 诊断：关键票据是否齐全 */
    fun diagnose(): String {
        val cm = CookieManager.getInstance()
        return buildString {
            KEY_COOKIES.forEach { (host, name) ->
                val c = cm.getCookie("https://$host") ?: ""
                val has = c.contains("$name=")
                append("$name: ${if (has) "✓" else "✗"}\n")
            }
        }
    }

    /** 清除所有备份 */
    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
        CookieManager.getInstance().removeAllCookies(null)
        CookieManager.getInstance().flush()
    }
}
