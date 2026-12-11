package com.dlut.idut.data

import android.content.Context
import android.util.Log
import org.json.JSONArray

/**
 * 微哨登录态管理
 *
 * 【登录后要保存的东西】
 *   skey    → 写 whistlekey Cookie，所有微哨接口的通用凭证
 *   verify  → lightapp 接口令牌，玉兰卡余额靠它
 *   tgtinfo → 各业务域的 CAS Cookie（教务、图书馆、办事大厅等）
 *   pword   → checkCasService 换票令牌（票据快过期时用它换新票，不用密码）
 *
 * 【Cookie 注入】
 *   whistlekey 写到 .dlut.edu.cn（全站可用）
 *   TGT 按 tgtinfo 里各自的域名逐个写入 CookieManager
 *   每次打开网页前都需要重新灌注，因为 WebView 的 Cookie 会被系统清理
 *
 * ─────────── 关于「时间长了会掉登录」───────────
 *
 *   登录态由三个凭证共同维持，任何一个过期都会表现为「掉登录」：
 *
 *     ① skey（whistlekey Cookie）  —— 有效期来自响应里的 expires_skey（通常 7 小时）
 *     ② TGT（各域 CAS Cookie）     —— 每张票有自己的 expires（通常 8 小时）
 *     ③ accessToken（JWT）        —— 自带 exp
 *
 *   中心策略：**不等过期，用过一半就换**（官方 App 的做法）。
 *   票据年龄超过 expires / 2 就主动续期，这样永远不会踩到临界点。
 */
object WhistleSession {

    private const val TAG = "IDUT_SESSION"
    private const val PREFS = "whistle_session"

    private const val K_SKEY = "skey"
    private const val K_VERIFY = "verify"
    private const val K_TGT = "tgtinfo"
    private const val K_PWORD = "pword"
    private const val K_NAME = "name"
    private const val K_NUM = "student_number"
    private const val K_TGT_TIME = "tgt_time"
    private const val K_IDENTITY = "identity"
    private const val K_USER_ID = "user_id"

    // ── 续期所需的时间戳与有效期 ──
    /** skey 拿到的时间（毫秒） */
    private const val K_SKEY_TIME = "skey_time"
    /** 响应里的 expires_skey，单位小时 */
    private const val K_SKEY_EXPIRES = "skey_expires_hours"
    /** 最近一次续期结果，给诊断面板看 */
    private const val K_REFRESH_STATUS = "refresh_status"

    /** 官方默认 skey 有效期：7 小时。响应没给时用这个。 */
    private const val DEFAULT_SKEY_HOURS = 7
    /** 官方默认 TGT 有效期：8 小时（28800 秒）。 */
    private const val DEFAULT_TGT_SECONDS = 28_800L

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** 保存登录结果 */
    fun save(context: Context, r: WhistleAuth.LoginResult) {
        val now = System.currentTimeMillis()
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(K_SKEY, r.skey)
            .putString(K_VERIFY, r.verify)
            .putString(K_TGT, r.tgtJson)
            .putString(K_PWORD, r.pword)
            .putString(K_NAME, r.name)
            .putString(K_NUM, r.studentNumber)
            .putLong(K_TGT_TIME, now)
            .putString(K_IDENTITY, r.identity)
            .putString(K_USER_ID, r.userId)
            // ★ 记录 skey 的获取时刻和有效期 —— 续期判断靠这两个值
            .putLong(K_SKEY_TIME, now)
            .putString(K_SKEY_EXPIRES, (r.skeyExpiresHours ?: DEFAULT_SKEY_HOURS).toString())
            .apply()

        injectAll(context)
        Log.i(TAG, "登录态已保存并注入 Cookie（skey 有效期 ${skeyExpiresHours(context)}h）")
    }

    fun skey(context: Context): String? =
        prefs(context).getString(K_SKEY, null)?.takeIf { it.isNotBlank() }

    fun verify(context: Context): String? =
        prefs(context).getString(K_VERIFY, null)?.takeIf { it.isNotBlank() }

    fun pword(context: Context): String? =
        prefs(context).getString(K_PWORD, null)?.takeIf { it.isNotBlank() }

    fun studentNumber(context: Context): String? =
        prefs(context).getString(K_NUM, null)?.takeIf { it.isNotBlank() }

    /** 身份类型：student / teacher，服务端列表接口要带 */
    fun identity(context: Context): String? =
        prefs(context).getString(K_IDENTITY, null)?.takeIf { it.isNotBlank() }

    /** 官方 aid（服务端下发的 user_id），不是 Android ID */
    fun userId(context: Context): String? =
        prefs(context).getString(K_USER_ID, null)?.takeIf { it.isNotBlank() }

    fun name(context: Context): String? =
        prefs(context).getString(K_NAME, null)?.takeIf { it.isNotBlank() }

    fun tgtJson(context: Context): String? =
        prefs(context).getString(K_TGT, null)?.takeIf { it.isNotBlank() }

    fun isLoggedIn(context: Context): Boolean = !skey(context).isNullOrBlank()

    // ─────────────────── 续期判断 ───────────────────

    /** skey 有效期（小时），响应没给过就用官方默认 7 小时 */
    fun skeyExpiresHours(context: Context): Int =
        prefs(context).getString(K_SKEY_EXPIRES, null)
            ?.toIntOrNull()
            ?.takeIf { it > 0 }
            ?: DEFAULT_SKEY_HOURS

    /** skey 拿到的时间戳；0 表示未知（老版本存的登录态） */
    fun skeySavedAt(context: Context): Long =
        prefs(context).getLong(K_SKEY_TIME, 0L)

    /**
     * skey 是否该续期
     *
     * 规则（复刻官方 e.p()）：距上次拿到 skey 超过 expires_skey / 2 就续。
     * 比如 7 小时的 skey，过 3.5 小时就换新的。
     *
     * 为什么不用「快过期才续」：
     *   临界点续期会和用户的请求抢时间，网络一慢就掉线。
     *   用一半就换，永远有充足余量。
     */
    fun skeyRefreshDue(context: Context): Boolean {
        if (skey(context).isNullOrBlank()) return false
        val savedAt = skeySavedAt(context)
        // 老版本存的数据没有时间戳：无法判断年龄，续一次把时间补上
        if (savedAt <= 0L) return true
        val halfLifeMs = skeyExpiresHours(context) * 3_600_000L / 2
        return System.currentTimeMillis() - savedAt >= halfLifeMs
    }

    /**
     * TGT 是否该换票
     *
     * 规则：距上次拿到 tgtinfo 超过「第一张票的 expires / 2」就换。
     * 官方把 TGT Cookie 的 Max-Age 写成 expires/2，到期 Cookie 自动消失，
     * 所以本地的 tgt 数据哪怕还在，服务端也已经不认了。
     */
    fun tgtRefreshDue(context: Context): Boolean {
        if (tgtJson(context).isNullOrBlank()) return true
        val savedAt = prefs(context).getLong(K_TGT_TIME, 0L)
        if (savedAt <= 0L) return true
        val expiresSec = firstTgtExpiresSeconds(context)
        val ageSec = (System.currentTimeMillis() - savedAt) / 1000L
        return ageSec > expiresSec / 2
    }

    /** tgtinfo 里第一张票的 expires（秒）；解析失败用 8 小时 */
    private fun firstTgtExpiresSeconds(context: Context): Long {
        val raw = tgtJson(context) ?: return DEFAULT_TGT_SECONDS
        return runCatching {
            val arr = JSONArray(raw)
            arr.optJSONObject(0)?.optString("expires")?.trim()?.toLongOrNull()
        }.getOrNull()?.takeIf { it > 0 } ?: DEFAULT_TGT_SECONDS
    }

    /** skey 剩余有效时间（毫秒）；未知返回 -1 */
    fun skeyRemainingMs(context: Context): Long {
        val savedAt = skeySavedAt(context)
        if (savedAt <= 0L) return -1L
        val total = skeyExpiresHours(context) * 3_600_000L
        return (total - (System.currentTimeMillis() - savedAt)).coerceAtLeast(0L)
    }

    // ─────────────────── 续期结果 ───────────────────

    /** 写一条续期结果，供诊断面板显示 */
    fun markRefreshStatus(context: Context, text: String) {
        prefs(context).edit().putString(K_REFRESH_STATUS, text).apply()
    }

    fun refreshStatus(context: Context): String =
        prefs(context).getString(K_REFRESH_STATUS, null) ?: "尚未续期过"

    /** skey 续期成功后更新（含新的有效期） */
    fun updateSkey(context: Context, newSkey: String, expiresHours: Int?) {
        prefs(context).edit()
            .putString(K_SKEY, newSkey)
            .putLong(K_SKEY_TIME, System.currentTimeMillis())
            .apply()
        if (expiresHours != null && expiresHours > 0) {
            prefs(context).edit().putString(K_SKEY_EXPIRES, expiresHours.toString()).apply()
        }
        // 立刻重铺 Cookie，否则 WebView 里还是旧的那个
        injectAll(context)
    }

    /** 换票成功后更新 tgtinfo（pword 为空时保留旧令牌） */
    fun updateTgt(context: Context, tgtJson: String, newPword: String?) {
        val e = prefs(context).edit()
            .putString(K_TGT, tgtJson)
            .putLong(K_TGT_TIME, System.currentTimeMillis())
        if (!newPword.isNullOrBlank()) e.putString(K_PWORD, newPword)
        e.apply()
        injectAll(context)
    }

    // ─────────────────── Cookie 注入 ───────────────────

    /** 把所有凭证写进 WebView CookieManager */
    fun injectAll(context: Context) {
        val cm = android.webkit.CookieManager.getInstance()

        // ① whistlekey 写到 .dlut.edu.cn
        //
        //   Max-Age 用 skey 的真实有效期，不用硬编码的 14 天 —— 硬编码会让
        //   Cookie 比服务端的 skey 活得更久，界面看着「已登录」但接口全 401。
        skey(context)?.let { key ->
            // Max-Age 用「剩余寿命」而不是「总寿命」：
            //   如果 skey 已经用掉大半，写完整有效期会让 Cookie 比服务端凭证活得更久，
            //   表现为界面显示已登录、接口却全 401。
            //   剩余未知（老数据）时退回总寿命，至少有兜底。
            val remainingMs = skeyRemainingMs(context)
            val maxAge = if (remainingMs > 0L) {
                (remainingMs / 1000L).toInt()
            } else {
                skeyExpiresHours(context) * 3600
            }
            listOf(
                "https://service.m.dlut.edu.cn",
                "https://apps-xiaoyuan.m.dlut.edu.cn",
                "https://api.m.dlut.edu.cn",
                "https://card.m.dlut.edu.cn",
                "https://lightapp.m.dlut.edu.cn",
                "https://portal.dlut.edu.cn",
                "https://ehall.dlut.edu.cn",
                "https://m.dlut.edu.cn"
            ).forEach { host ->
                runCatching {
                    cm.setCookie(
                        host,
                        "whistlekey=$key; Path=/; Domain=.dlut.edu.cn; " +
                                "Max-Age=$maxAge; Secure"
                    )
                }
            }
        }

        // ② TGT 逐个域名注入
        val tgtRaw = tgtJson(context)
        if (!tgtRaw.isNullOrBlank()) {
            runCatching {
                val arr = JSONArray(tgtRaw)
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val domain = o.optString("domain").ifBlank {
                        o.optString("host").ifBlank { o.optString("url") }
                    }
                    val name = o.optString("name").ifBlank { o.optString("key") }
                    val value = o.optString("value").ifBlank { o.optString("cookie") }
                    if (domain.isBlank() || name.isBlank() || value.isBlank()) continue

                    // 每张票用自己的 expires / 2 作为 Max-Age，与官方 synCookies 一致
                    val expires = o.optString("expires").trim().toLongOrNull()
                        ?: DEFAULT_TGT_SECONDS
                    val maxAge = (expires / 2)

                    val host = if (domain.startsWith("http")) domain else "https://$domain"
                    val domainAttr =
                        if (domain.startsWith(".")) "; Domain=$domain" else ""
                    cm.setCookie(
                        host,
                        "$name=$value$domainAttr; Path=/; Max-Age=$maxAge; Secure"
                    )
                    Log.d(TAG, "注入 TGT: $host ← $name (Max-Age=${maxAge}s)")
                }
            }.onFailure { Log.w(TAG, "解析 tgtinfo 失败", it) }
        }

        cm.flush()
    }

    /** 清除登录态 */
    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
        runCatching {
            val cm = android.webkit.CookieManager.getInstance()
            cm.removeAllCookies(null)
            cm.flush()
        }
        Log.i(TAG, "登录态已清除")
    }

    /** 距上次拿到 TGT 的时间（毫秒） */
    fun tgtAge(context: Context): Long {
        val t = prefs(context).getLong(K_TGT_TIME, 0L)
        return if (t <= 0) Long.MAX_VALUE else System.currentTimeMillis() - t
    }
}
