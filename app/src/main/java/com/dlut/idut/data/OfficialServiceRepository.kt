package com.dlut.idut.data

import android.content.Context
import android.util.Log
import android.webkit.CookieManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * 「全部服务」数据源：学校下发的原版服务列表
 *
 * ─────────── 接口契约（对齐官方 App）───────────
 *   GET https://service.m.dlut.edu.cn/whistlenew/index.php
 *       ?m=app&a=opening&offset=0&limit=45
 *       &list_type=opening&type=popularity&category=all
 *       &verify=<verify>&school=dlut&device_type=android&platform=android
 *       &uid=0&app_version=3.3.12&aid=<user_id>&city_id=10
 *       &identity=student&student_number=<学号>
 *
 *   Header:
 *     Cookie: whistlekey=<skey>
 *     trideskey: <skey>          ← 缺这个会被当成未登录
 *     sign/nonce/timestamp ...   ← WhistleSigner.apply，参数取完整 query
 *
 *   响应:
 *     data.list_data[]                    ← 主要字段（不是 list！）
 *     item.app_name / item.url|card_url / item.icon / item.describe
 *
 *   ⚠️ 这几个点错一个就「接口未返回数据」：
 *     ① 少 verify / aid / student_number 等参数 → 服务端直接不返列表
 *     ② 少 trideskey header → 认证失败
 *     ③ 读 list 而不是 list_data → 解析出 0 条
 *     ④ icon 是相对路径 → 必须拼 store.m.dlut.edu.cn 才能显示
 */
data class OfficialAppEntry(
    val appId: String,
    val name: String,
    val type: String,
    val url: String,
    val openWith: String?,
    val icon: String?,
    val category: String?,
    val description: String
)

sealed class OfficialServiceResult {
    data class Ok(
        val entries: List<OfficialAppEntry>,
        val fromCache: Boolean,
        val savedAt: Long
    ) : OfficialServiceResult()

    data class Failure(
        val message: String,
        val needLogin: Boolean = false
    ) : OfficialServiceResult()
}

object OfficialServiceRepository {

    private const val TAG = "IDUT_SERVICE"
    private const val BASE_URL = "https://service.m.dlut.edu.cn/whistlenew/index.php"
    private const val ICON_HOST = "https://store.m.dlut.edu.cn/"
    private const val CACHE_FILE = "official_services_v2.json"
    private const val PAGE_SIZE = 45
    private const val MAX_PAGES = 10
    private const val APP_VERSION = "3.3.12"

    /** 列表筛选组合，逐个试到有数据为止 */
    private data class Variant(val listType: String, val filters: String)

    private val VARIANTS = listOf(
        Variant("opening", "&type=popularity&category=all"),
        Variant("opening", "&type=time&category=all"),
        Variant("opening", ""),
        Variant("all", "&type=popularity&category=all")
    )

    private class NeedLoginException : Exception()
    private class VariantFailedException : Exception()

    suspend fun load(context: Context, force: Boolean = false): OfficialServiceResult =
        withContext(Dispatchers.IO) {
            if (!force) {
                readCache(context)?.let { (entries, savedAt) ->
                    if (entries.isNotEmpty()) {
                        return@withContext OfficialServiceResult.Ok(entries, true, savedAt)
                    }
                }
            }

            // 先确保登录态新鲜：skey 过了半衰期就续，
            //   否则这里拿到的 skey 可能已经被服务端判过期，列表直接返回未登录。
            SessionRefresher.ensure(context)

            val skey = WhistleSession.skey(context)?.takeIf { it.isNotBlank() }
            val verify = WhistleSession.verify(context)?.takeIf { it.isNotBlank() }
            val webCookie = webCookie()

            if (skey == null && verify == null && webCookie.isBlank()) {
                return@withContext OfficialServiceResult.Failure(
                    "请先登录后再查看全部服务", needLogin = true
                )
            }

            val entries = mutableListOf<OfficialAppEntry>()
            var offset = 0
            var total = -1
            var pages = 0
            var chosen: Variant? = null
            var lastSig: String? = null

            while (pages < MAX_PAGES) {
                val page = try {
                    if (chosen == null) {
                        var first: Pair<List<OfficialAppEntry>, Int>? = null
                        for (v in VARIANTS) {
                            val cand = try {
                                fetchPage(context, skey, webCookie, offset, v)
                            } catch (_: VariantFailedException) {
                                continue
                            }
                            if (cand.first.isNotEmpty()) {
                                chosen = v
                                first = cand
                                break
                            }
                        }
                        first ?: return@withContext OfficialServiceResult.Failure(
                            "服务端没有接受列表请求，请重新登录后重试"
                        )
                    } else {
                        fetchPage(context, skey, webCookie, offset, chosen!!)
                    }
                } catch (_: NeedLoginException) {
                    return@withContext OfficialServiceResult.Failure(
                        "登录态已失效，请退出后重新登录", needLogin = true
                    )
                } catch (e: Exception) {
                    Log.w(TAG, "拉取异常: ${e.message}")
                    return@withContext OfficialServiceResult.Failure(
                        "服务列表拉取失败，请检查网络后重试"
                    )
                }

                val sig = page.first.take(3).joinToString("|") { "${it.appId}:${it.name}:${it.url}" }
                if (sig == lastSig) break
                lastSig = sig

                entries.addAll(page.first)
                if (page.second > 0) total = page.second
                if (page.first.isEmpty()) break
                if (total > 0 && offset + page.first.size >= total) break
                if (page.first.size < PAGE_SIZE) break
                offset += PAGE_SIZE
                pages++
            }

            if (entries.isEmpty()) {
                return@withContext OfficialServiceResult.Failure(
                    "学校服务端这次没有返回列表，请稍后重试"
                )
            }

            val savedAt = System.currentTimeMillis()
            writeCache(context, entries, savedAt)
            Log.i(TAG, "拉取成功 ${entries.size} 项")
            OfficialServiceResult.Ok(entries, false, savedAt)
        }

    private fun fetchPage(
        context: Context,
        skey: String?,
        webCookie: String,
        offset: Int,
        variant: Variant
    ): Pair<List<OfficialAppEntry>, Int> {
        val query = "m=app&a=opening&offset=$offset&limit=$PAGE_SIZE" +
                "&list_type=${variant.listType}${variant.filters}"

        // ★ 这些附加参数缺一不可，服务端靠它们识别身份与客户端版本
        val extra = buildString {
            WhistleSession.verify(context)?.takeIf { it.isNotBlank() }?.let {
                append("verify=").append(enc(it)).append('&')
            }
            append("school=dlut")
            append("&device_type=android")
            append("&platform=android")
            append("&uid=0")
            append("&app_version=").append(APP_VERSION)
            WhistleSession.userId(context)?.let { append("&aid=").append(enc(it)) }
            append("&city_id=10")
            append("&identity=").append(
                enc(WhistleSession.identity(context).orEmpty().ifBlank { "student" })
            )
            append("&stu_identity=")
            WhistleSession.studentNumber(context)?.let {
                append("&student_number=").append(enc(it))
            }
        }

        val fullUrl = "$BASE_URL?$query&$extra"
        val cookie = if (!skey.isNullOrBlank()) "whistlekey=$skey" else webCookie

        val conn = (URL(fullUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8_000
            readTimeout = 10_000
            useCaches = false
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "Android/${android.os.Build.VERSION.RELEASE}")
            if (cookie.isNotBlank()) setRequestProperty("Cookie", cookie)
            // ★ 官方客户端特有 header，缺了会被判未登录
            if (!skey.isNullOrBlank()) setRequestProperty("trideskey", skey)
            // 签名参数取完整 query（不含 BASE_URL）
            WhistleSigner.apply(this, fullUrl.substringAfter('?'))
        }

        try {
            val code = conn.responseCode
            diag(context, "REQ query=$query&$extra\nCODE=$code")

            if (code == 401 || code == 403) {
                diag(context, "→ 401/403 未登录")
                throw NeedLoginException()
            }
            if (code !in 200..299) throw IllegalStateException("HTTP $code")

            val text = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            diag(context, "RESP ${text.take(600)}")
            val root = JSONObject(text)

            // 校准服务端时间，保证后续签名 timestamp 正确
            WhistleSigner.updateServerTime(root)

            val errcode = root.optInt("errcode", 0)
            val errmsg = root.optString("errmsg").orEmpty()
            if (errcode != 0) {
                Log.w(TAG, "errcode=$errcode errmsg=$errmsg")
                if (errcode in 10000..10001 || errmsg.contains("verify", true)) {
                    throw NeedLoginException()
                }
                throw VariantFailedException()
            }
            if (root.has("ret") && root.optInt("ret", 0) != 0) throw VariantFailedException()

            val data = root.optJSONObject("data") ?: root
            // ★ 主字段是 list_data
            val array = data.optJSONArray("list_data")
                ?: data.optJSONArray("list")
                ?: data.optJSONArray("apps")
                ?: JSONArray()
            val total = data.optInt("total", -1)

            val list = (0 until array.length()).mapNotNull { i ->
                val item = array.optJSONObject(i) ?: return@mapNotNull null
                val name = item.optString("app_name")
                    .ifBlank { item.optString("name") }
                    .trim()
                if (name.isBlank()) return@mapNotNull null
                val target = item.optString("url")
                    .ifBlank { item.optString("card_url") }
                    .trim()
                OfficialAppEntry(
                    appId = item.optString("app_id").trim(),
                    name = name,
                    type = item.optString("type").trim(),
                    url = target,
                    openWith = item.optString("open_with").takeIf { it.isNotBlank() },
                    icon = normalizeIcon(item.optString("icon")),
                    category = item.optString("category").takeIf { it.isNotBlank() },
                    description = item.optString("describe").trim()
                )
            }
            return list to total
        } finally {
            conn.disconnect()
        }
    }

    /** 图标可能是相对路径，必须拼到 store.m.dlut.edu.cn 才能访问 */
    private fun normalizeIcon(raw: String): String? {
        val v = raw.trim()
        if (v.isBlank()) return null
        return when {
            v.startsWith("http://") || v.startsWith("https://") -> v
            v.startsWith("//") -> "https:$v"
            else -> ICON_HOST + v.trimStart('/')
        }
    }

    private fun enc(v: String): String = URLEncoder.encode(v, "UTF-8")

    /** 诊断日志落盘：用户测一次，读文件即可定位 */
    private fun diag(context: Context, msg: String) {
        runCatching {
            val f = File(context.filesDir, "service_diag.log")
            f.appendText("[" + java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.CHINA)
                .format(java.util.Date()) + "] " + msg + "\n")
            val lines = f.readLines()
            if (lines.size > 60) f.writeText(lines.takeLast(60).joinToString("\n") + "\n")
        }
        Log.i(TAG, msg)
    }

    private fun webCookie(): String = runCatching {
        CookieManager.getInstance().getCookie(BASE_URL).orEmpty()
    }.getOrDefault("")

    // ───────── 缓存 ─────────

    private fun cacheFile(context: Context) = File(context.filesDir, CACHE_FILE)

    private fun readCache(context: Context): Pair<List<OfficialAppEntry>, Long>? {
        val f = cacheFile(context)
        if (!f.exists()) return null
        return runCatching {
            val root = JSONObject(f.readText(Charsets.UTF_8))
            val arr = root.optJSONArray("entries") ?: return null
            val list = (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val name = o.optString("name").trim()
                if (name.isBlank()) return@mapNotNull null
                OfficialAppEntry(
                    appId = o.optString("app_id"),
                    name = name,
                    type = o.optString("type"),
                    url = o.optString("url"),
                    openWith = o.optString("open_with").takeIf { it.isNotBlank() },
                    icon = o.optString("icon").takeIf { it.isNotBlank() },
                    category = o.optString("category").takeIf { it.isNotBlank() },
                    description = o.optString("describe")
                )
            }
            if (list.isEmpty()) return null
            list to root.optLong("saved_at", 0L)
        }.getOrNull()
    }

    private fun writeCache(context: Context, entries: List<OfficialAppEntry>, savedAt: Long) {
        runCatching {
            val arr = JSONArray()
            entries.forEach { e ->
                arr.put(
                    JSONObject()
                        .put("app_id", e.appId)
                        .put("name", e.name)
                        .put("type", e.type)
                        .put("url", e.url)
                        .put("open_with", e.openWith)
                        .put("icon", e.icon)
                        .put("category", e.category)
                        .put("describe", e.description)
                )
            }
            val target = cacheFile(context)
            val temp = File(context.filesDir, "$CACHE_FILE.tmp")
            temp.writeText(
                JSONObject()
                    .put("saved_at", savedAt)
                    .put("entries", arr)
                    .toString(),
                Charsets.UTF_8
            )
            if (target.exists()) target.delete()
            temp.renameTo(target)
        }
    }
}
