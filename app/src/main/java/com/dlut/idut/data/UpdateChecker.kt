package com.dlut.idut.data

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import com.dlut.idut.Version

/**
 * 版本更新检查
 *
 * 从 GitHub Releases 拉最新版本号，和本地 [Version.NAME] 比对。
 * 只在后台静默跑，失败不打扰用户 —— 检查更新失败不该影响正常使用。
 */
object UpdateChecker {

    private const val TAG = "IDUT_UPDATE"

    private const val API_URL =
        "https://api.github.com/repos/Loooif/Better-iDUT/releases/latest"

    private const val TIMEOUT_MS = 8_000

    /** 一台设备一天最多查一次，避免触发 GitHub 限流（未认证 60 次/小时/IP） */
    private const val CHECK_INTERVAL_MS = 24 * 60 * 60 * 1000L

    private const val PREFS = "update_check"
    private const val KEY_LAST_AT = "last_check_at"
    private const val KEY_SKIP_TAG = "skip_tag"

    /** 新版本信息 */
    data class UpdateInfo(
        val version: String,      // 形如 "1.0.2"
        val tagName: String,      // 形如 "v1.0.2"
        val notes: String,        // Release 正文
        val downloadUrl: String,  // APK 直链
        val releaseUrl: String    // Release 页面
    )

    /**
     * 检查是否有新版本。
     *
     * @param force 忽略 24 小时缓存，手动点击「检查更新」时传 true
     * @return 有新版本时返回信息，否则 null
     */
    suspend fun check(context: Context, force: Boolean = false): UpdateInfo? =
        withContext(Dispatchers.IO) {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

            if (!force) {
                val last = prefs.getLong(KEY_LAST_AT, 0L)
                val elapsed = System.currentTimeMillis() - last
                if (elapsed in 0 until CHECK_INTERVAL_MS) {
                    Log.i(TAG, "距上次检查不足 24 小时，跳过")
                    return@withContext null
                }
            }

            runCatching { fetchLatest() }
                .onSuccess { prefs.edit().putLong(KEY_LAST_AT, System.currentTimeMillis()).apply() }
                .onFailure { Log.w(TAG, "检查更新失败: ${it.message}") }
                .getOrNull()
                ?.takeIf { isNewer(it.version, Version.NAME) }
                ?.takeIf { it.tagName != prefs.getString(KEY_SKIP_TAG, null) }
        }

    /** 用户选择「忽略此版本」 */
    fun skip(context: Context, tagName: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_SKIP_TAG, tagName).apply()
    }

    // ─────────────────────────── 网络 ───────────────────────────

    private fun fetchLatest(): UpdateInfo? {
        val conn = (URL(API_URL).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "iDUT-Android")
        }

        try {
            if (conn.responseCode != 200) {
                Log.w(TAG, "GitHub API 返回 ${conn.responseCode}")
                return null
            }

            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val json = JSONObject(body)

            val tag = json.optString("tag_name").trim()
            if (tag.isEmpty()) return null

            // APK 直链从 assets 里找；找不到就退回 Release 页面
            val apkUrl = json.optJSONArray("assets")
                ?.let { assets ->
                    (0 until assets.length())
                        .mapNotNull { assets.optJSONObject(it) }
                        .firstOrNull { it.optString("name").endsWith(".apk", ignoreCase = true) }
                        ?.optString("browser_download_url")
                }
                ?.takeIf { it.isNotBlank() }

            val pageUrl = json.optString("html_url").takeIf { it.isNotBlank() } ?: ""

            return UpdateInfo(
                version = tag.removePrefix("v").removePrefix("V"),
                tagName = tag,
                notes = json.optString("body").trim(),
                downloadUrl = apkUrl ?: pageUrl,
                releaseUrl = pageUrl
            )
        } finally {
            runCatching { conn.disconnect() }
        }
    }

    // ─────────────────────────── 版本比较 ───────────────────────────

    /**
     * 判断 [remote] 是否比 [local] 新。
     *
     * 逐段比较数字，缺的段按 0 处理：1.0.2 > 1.0，1.1 > 1.0.9。
     * 带 -Beta / -rc 这类后缀的一律视为更旧（预发布版不该覆盖正式版）。
     */
    internal fun isNewer(remote: String, local: String): Boolean {
        val r = parse(remote) ?: return false
        val l = parse(local) ?: return false

        if (r.prerelease && !l.prerelease) return false

        val size = maxOf(r.nums.size, l.nums.size)
        for (i in 0 until size) {
            val a = r.nums.getOrElse(i) { 0 }
            val b = l.nums.getOrElse(i) { 0 }
            if (a != b) return a > b
        }
        return false
    }

    private data class Parsed(val nums: List<Int>, val prerelease: Boolean)

    private fun parse(version: String): Parsed? {
        val cleaned = version.trim().removePrefix("v").removePrefix("V")
        if (cleaned.isEmpty()) return null

        val core = cleaned.takeWhile { it.isDigit() || it == '.' }
        val suffix = cleaned.drop(core.length)

        val nums = core.split('.').map { it.toIntOrNull() ?: 0 }
        if (nums.isEmpty()) return null

        return Parsed(nums, suffix.isNotBlank())
    }
}
