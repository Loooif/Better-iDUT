package com.dlut.idut.data

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 微哨登录态续期
 *
 * ─────────── 为什么需要它 ───────────
 *
 *   登录态由两个凭证共同维持，任何一个过期都会表现为「掉登录」：
 *
 *     · skey —— whistlekey Cookie。服务端按 expires_skey（默认 7h）判过期。
 *               一旦过期，所有 websso / lightapp 类接口都返回未登录。
 *     · TGT  —— 各业务域 CAS Cookie，默认 8h，且官方只写 expires/2 的 Max-Age。
 *
 *   之前的实现只在 accessToken 快过期时才动作，**skey 从来没人续** ——
 *   这就是「时间长了还是会掉」的直接原因。
 *
 * ─────────── 策略：用过一半就换 ───────────
 *
 *   不等过期，票据年龄超过 expires / 2 就续（官方 App 的做法）。
 *
 *     7 小时的 skey  → 用到 3.5 小时就换新
 *     8 小时的 TGT   → 用到 4 小时就换新
 *
 *   为什么不用「快过期再续」：临界点续期会和正在进行的请求抢时间，
 *   网络一慢就掉线。用一半就换，永远有充足余量。
 *
 * ─────────── 两个续期接口 ───────────
 *
 *   ① skey 续期（不需要密码）
 *      GET service.m.dlut.edu.cn/whistlenew/index.php?m=statistics&a=getSkeyInfo
 *      → 用当前 whistlekey 换一个新的 skey 和 expires_skey
 *
 *   ② TGT 换票（不需要密码）
 *      GET ...?m=user&a=checkCasService&tgtinfo=...&pword=...&student_number=...
 *      → 用 pword 令牌换一批新票，同时可能下发新 pword
 *
 *   两个都是 GET，都走 WhistleSigner 签名。
 */
object SessionRefresher {

    private const val TAG = "IDUT_REFRESH"
    private const val BASE = "https://service.m.dlut.edu.cn/whistlenew/index.php"

    /** 同一时刻只允许一个续期在跑，避免并发换票把票据换乱 */
    private val mutex = Mutex()

    // ─────────────────────────── 对外入口 ───────────────────────────

    /**
     * 确保登录态可用
     *
     * 调用时机：打开任何需要登录的页面 / 接口前。
     * 已经新鲜就直接返回 true，不做多余网络请求。
     *
     * @param force 已知登录态失效（接口返回 401）时传 true，跳过年龄判断直接续
     * @return true 表示可以继续访问
     */
    suspend fun ensure(context: Context, force: Boolean = false): Boolean = mutex.withLock {
        withContext(Dispatchers.IO) {
            // ── 没有 skey：先尝试用保存的凭证自动重登 ──
            //
            // 之前这里直接 return false，等于放弃了自愈：
            // skey 一旦丢失（App 被杀、缓存被清、7 天过期），
            // 用户就得手动去「我的」重新登录，体验上就是「老是掉登录」。
            //
            // 现在先看有没有存过账号密码，有就静默重登一次。
            if (WhistleSession.skey(context).isNullOrBlank()) {
                val relogin = reloginWithCredential(context)
                if (!relogin) return@withContext false
                WhistleSession.injectAll(context)
                report(context, "自动重新登录成功")
                return@withContext true
            }

            // 每次进页面都重铺一次 Cookie —— WebView 的 Cookie 会被系统清理
            WhistleSession.injectAll(context)

            var ok = true

            // ① skey：过期就全崩，优先续
            if (force || WhistleSession.skeyRefreshDue(context)) {
                if (!refreshSkey(context)) {
                    // skey 续不上通常意味着彻底失效，但旧的可能还在服务端活着，
                    // 不立刻判死，继续让下面的 TGT 尝试跑
                    ok = false
                }
            }

            // ② TGT：只影响具体业务域（教务/图书馆等）
            if (force || WhistleSession.tgtRefreshDue(context)) {
                if (!refreshTgt(context)) ok = false
            }

            // ── 两道续期都失败：用凭证重登兜底 ──
            //
            // 续期失败可能是 skey 已被服务端彻底注销（比如在别的设备重新登录过），
            // 这时只有完整走一次登录流程才能恢复。
            if (!ok && WhistleSession.skey(context).isNullOrBlank()) {
                if (reloginWithCredential(context)) {
                    WhistleSession.injectAll(context)
                    report(context, "续期失败，已自动重新登录")
                    return@withContext true
                }
            }

            if (ok) report(context, "续期完成")
            ok
        }
    }

    /**
     * 用本地保存的账号密码静默重新登录
     *
     * 只在拿到完整 skey 时算成功。任何异常都吞掉返回 false —
     * 调用方据此决定是否让用户手动登录，不应该因为重登失败而崩溃。
     */
    private suspend fun reloginWithCredential(context: Context): Boolean {
        return try {
            val cred = CredentialStore.load(context) ?: return false
            val (number, password) = cred
            if (number.isBlank() || password.isBlank()) return false

            Log.i(TAG, "凭证可用，尝试自动重新登录: $number")
            val result = WhistleAuth.login(context, number, password)
            WhistleSession.save(context, result)
            Log.i(TAG, "✓ 自动重新登录成功")
            true
        } catch (e: WhistleAuth.CaptchaRequiredException) {
            // 需要验证码，静默重登做不到，交给用户手动处理
            Log.w(TAG, "自动重登需要验证码，放弃")
            false
        } catch (e: Exception) {
            Log.w(TAG, "自动重新登录失败: ${e.message}")
            false
        }
    }

    /** 只续 skey（轻量，可在后台定时调用） */
    suspend fun ensureSkey(context: Context) = mutex.withLock {
        withContext(Dispatchers.IO) {
            if (WhistleSession.skey(context).isNullOrBlank()) return@withContext
            if (WhistleSession.skeyRefreshDue(context)) refreshSkey(context)
        }
    }

    // ─────────────────────────── skey 续期 ───────────────────────────

    /**
     * 用 getSkeyInfo 换一个新 skey
     *
     * 响应结构：
     *   { "errcode": 0, "data": { "skey": "...", "expires_skey": 7 } }
     *
     * 失败时**保留旧 skey** —— 旧的可能还有效，删了反而立刻掉线。
     */
    private fun refreshSkey(context: Context): Boolean {
        val params = linkedMapOf(
            "m" to "statistics",
            "a" to "getSkeyInfo"
        )
        commonParams(context, params)

        val json = call(context, params)
        if (json == null) {
            report(context, "skey 续期失败：无响应")
            Log.w(TAG, "skey 续期失败：请求无响应")
            return false
        }

        val errcode = json.optInt("errcode", -1)
        val data = json.optJSONObject("data")
        val newSkey = data?.optString("skey")?.trim().orEmpty()

        if (errcode != 0 || newSkey.isBlank()) {
            val msg = "skey 续期失败：errcode=$errcode errmsg=${json.optString("errmsg")}"
            report(context, msg)
            Log.w(TAG, msg)
            return false
        }

        val hours = data?.optString("expires_skey")?.trim()?.toIntOrNull()
            ?: data?.optInt("expires_skey", -1)?.takeIf { it > 0 }

        WhistleSession.updateSkey(context, newSkey, hours)
        val msg = "skey 续期成功 · 有效期 ${hours ?: "未知"}h · ${now()}"
        report(context, msg)
        Log.i(TAG, msg)
        return true
    }

    // ─────────────────────────── TGT 换票 ───────────────────────────

    /**
     * 用 checkCasService 换一批新票
     *
     * 需要三样东西：
     *   tgtinfo        —— 当前票据列表
     *   pword          —— 换票令牌（登录时下发的，不是密码）
     *   student_number —— 学号
     *
     * 响应里可能带新的 pword，要更新（官方会滚动更新令牌）。
     */
    private fun refreshTgt(context: Context): Boolean {
        val tgtJson = WhistleSession.tgtJson(context)
        if (tgtJson.isNullOrBlank()) {
            report(context, "换票失败：没有 tgtinfo")
            return false
        }
        val pword = WhistleSession.pword(context)
        val student = WhistleSession.studentNumber(context)

        // pword 缺失时只带 tgtinfo 试一次 —— 有些版本的接口不需要 pword
        val params = linkedMapOf(
            "m" to "user",
            "a" to "checkCasService",
            "tgtinfo" to tgtJson
        )
        if (!pword.isNullOrBlank()) params["pword"] = pword
        if (!student.isNullOrBlank()) params["student_number"] = student
        commonParams(context, params)

        val json = call(context, params)
        if (json == null) {
            report(context, "换票失败：无响应")
            return false
        }

        val errcode = json.optInt("errcode", -1)
        val data = json.optJSONObject("data")

        // 官方 UserLoginResult.needReLogin()：data.code == 401 表示必须重新登录
        val code = data?.optInt("code", 0) ?: 0
        if (code == 401) {
            report(context, "换票失败：pword 已失效，需重新登录")
            Log.w(TAG, "checkCasService: pword 已过期，需重新登录")
            return false
        }

        val newTgt = data?.optJSONArray("tgtinfo")?.toString()
            ?: data?.optString("tgtinfo")?.takeIf { it.startsWith("[") }

        if (errcode != 0 || newTgt.isNullOrBlank()) {
            val msg = "换票失败：errcode=$errcode code=$code"
            report(context, msg)
            Log.w(TAG, msg)
            return false
        }

        val newPword = data.optString("pword").takeIf { it.isNotBlank() }
        WhistleSession.updateTgt(context, newTgt, newPword)

        val count = runCatching { org.json.JSONArray(newTgt).length() }.getOrDefault(-1)
        val msg = "换票成功 · $count 张 · ${now()}"
        report(context, msg)
        Log.i(TAG, msg)
        return true
    }

    // ─────────────────────────── 工具 ───────────────────────────

    /**
     * 补公共参数
     *
     * 服务端会校验 school / platform / device_type 等字段，缺了直接报错。
     * 这里只补调用方没给的那些。
     */
    private fun commonParams(context: Context, into: MutableMap<String, String>) {
        val defaults = linkedMapOf(
            "school" to "dlut",
            "device_type" to "android",
            "platform" to "android",
            "app_version" to "3.3.12",
            "city_id" to "10",
            // 这三个是服务端做设备校验用的，缺了会被判「verify no」
            "equipment_type" to "phone",
            "os_version" to android.os.Build.VERSION.RELEASE.orEmpty(),
            "phone_type" to android.os.Build.MODEL.orEmpty(),
            "stu_identity" to ""
        )
        // uid 必须是官方下发的 user_id，hardcode "0" 过不了校验
        defaults["uid"] = WhistleSession.userId(context) ?: "0"

        WhistleSession.studentNumber(context)?.let { defaults["student_number"] = it }
        WhistleSession.identity(context)?.let { defaults["identity"] = it }

        // ★ 最关键的一个：verify。getSkeyInfo 和 checkCasService 都要它，
        //   缺了直接返回 errcode=10000 【verify no】
        WhistleSession.verify(context)?.let { defaults["verify"] = it }

        for ((k, v) in defaults) {
            if (!into.containsKey(k) && v.isNotBlank()) into[k] = v
        }
    }

    /** 发一次签名 GET，返回解析后的 JSON；失败返回 null */
    private fun call(context: Context, params: Map<String, String>): JSONObject? {
        val query = params.entries.joinToString("&") {
            "${it.key}=${URLEncoder.encode(it.value, "UTF-8").replace("+", "%20")}"
        }
        return runCatching {
            val conn = (URL("$BASE?$query").openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 20_000
                requestMethod = "GET"
                setRequestProperty("User-Agent", "Android")
                setRequestProperty("Accept", "application/json")
                // whistlekey 走 Cookie
                WhistleSession.skey(context)?.let {
                    setRequestProperty("Cookie", "whistlekey=$it")
                }
                // trideskey 同步带一份，部分接口只认这个 header
                WhistleSession.skey(context)?.let {
                    setRequestProperty("trideskey", it)
                }
                WhistleSigner.apply(this, query)
            }

            val body = runCatching {
                conn.inputStream.bufferedReader().use { it.readText() }
            }.getOrElse {
                conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
            }
            conn.disconnect()

            val json = JSONObject(body)
            WhistleSigner.updateServerTime(json)
            json
        }.onFailure { Log.w(TAG, "请求失败: ${it.message}") }.getOrNull()
    }

    private fun report(context: Context, text: String) {
        WhistleSession.markRefreshStatus(context, text)
    }

    private fun now(): String =
        SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(Date())

    // ─────────────────────────── 诊断 ───────────────────────────

    /**
     * 给设置页显示的一句话健康度
     *
     *   健康     → 两个票据都还新鲜
     *   该续期   → 已过一半寿命，下次访问会自动续
     *   即将失效 → 已超过有效期，很可能已经掉登录
     */
    fun health(context: Context): String {
        val skey = WhistleSession.skey(context)
        if (skey.isNullOrBlank()) return "未登录"

        val leftMs = WhistleSession.skeyRemainingMs(context)
        val totalMs = WhistleSession.skeyExpiresHours(context) * 3_600_000L

        val label = when {
            leftMs < 0 -> "未知"
            leftMs <= 0 -> "已失效"
            leftMs < totalMs / 2 -> "该续期"
            else -> "健康"
        }
        val human = when {
            leftMs < 0 -> "—"
            leftMs <= 0 -> "0"
            else -> "${leftMs / 3_600_000}h${(leftMs % 3_600_000) / 60_000}m"
        }
        return "$label · skey 剩 $human · ${WhistleSession.refreshStatus(context)}"
    }
}
