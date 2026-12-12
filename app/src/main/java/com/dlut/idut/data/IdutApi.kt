package com.dlut.idut.data

import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * i大工 接口客户端
 *
 * 已通过真机验证（2026-11-29 21:48）
 *
 * 鉴权：Authorization: Bearer <portal.dlut.edu.cn 域的 accessToken Cookie>
 * token 是 JWT，payload 含 user_name / sub(学号) / unit_name(学院)
 *
 * 接口：
 *   POST /sems-tp-nup/weChat/getLearnweekbyDate   → 当前周次
 *   POST /sems-tp-nup/weChat/getClassbyUserInfo   → 课表
 *
 * 已确认的课表字段：
 *   KCMC  课程名      JSXM 教师       JXDD 地点（校区,楼,房间）
 *   SKXQ  星期(1-7)   SKJC 起始节     CXJC 连上几节
 *   SKZC  周次位图（24位字符串，'1'=有课）
 *   QSZ   起始周      ZZZ  终止周     KCH  课程号
 */
object IdutApi {

    private const val BASE = "https://apim.dlut.edu.cn/sems-tp-nup"

    data class WeekInfo(
        val schoolYear: String,
        val semester: String,
        val learnWeek: Int,
        val isHoliday: Boolean,
        val date: String
    )

    /** 从 token 里解析用户信息 */
    data class UserInfo(
        val name: String,
        val studentId: String,
        val college: String,
        val email: String
    )

    fun decodeToken(token: String): UserInfo? {
        return runCatching {
            val parts = token.split(".")
            if (parts.size != 3) return null
            var p = parts[1].replace('-', '+').replace('_', '/')
            while (p.length % 4 != 0) p += "="
            val json = String(Base64.decode(p, Base64.NO_WRAP), Charsets.UTF_8)
            val o = JSONObject(json)
            UserInfo(
                name = o.optString("user_name"),
                studentId = o.optString("sub"),
                college = o.optString("unit_name"),
                email = o.optString("email")
            )
        }.getOrNull()
    }

    /** 从 SharedPreferences 读缓存 token */
    fun getToken(context: Context): String {
        val sp = context.getSharedPreferences("auth", Context.MODE_PRIVATE)
        return sp.getString("access_token", "") ?: ""
    }

    fun saveToken(context: Context, token: String) {
        context.getSharedPreferences("auth", Context.MODE_PRIVATE)
            .edit().putString("access_token", token).apply()
    }

    /** 缓存接口返回的真实周次（优先于本地推算） */
    fun getSavedWeek(context: Context): Int {
        val sp = context.getSharedPreferences("auth", Context.MODE_PRIVATE)
        return sp.getInt("learn_week", 0)
    }

    private fun saveWeek(context: Context, week: Int) {
        context.getSharedPreferences("auth", Context.MODE_PRIVATE)
            .edit().putInt("learn_week", week).apply()
    }

    /**
     * 通用 POST
     */
    private fun post(path: String, body: String, token: String): JSONObject? {
        return runCatching {
            val url = URL("$BASE$path")
            val conn = url.openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.connectTimeout = 15000
            conn.readTimeout = 20000
            conn.setRequestProperty("Content-Type", "application/json;charset=utf-8")
            conn.setRequestProperty("Authorization", "Bearer $token")
            conn.setRequestProperty("Origin", "https://portal.dlut.edu.cn")
            conn.setRequestProperty("Referer", "https://portal.dlut.edu.cn/")
            conn.setRequestProperty(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 14; PJU110) AppleWebKit/537.36 " +
                        "(KHTML, like Gecko) Version/4.0 Chrome/120.0.6099.144 " +
                        "Mobile Safari/537.36 iDaGong/5.1.0"
            )
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
            conn.disconnect()

            if (code !in 200..299) null
            else JSONObject(text)
        }.getOrNull()
    }

    /** 查当前周次 */
    suspend fun fetchWeek(context: Context): WeekInfo? = withContext(Dispatchers.IO) {
        // ★ 自动续期：token 过期时会用 Cookie 静默换新 token
        val token = AuthRenewer.ensureToken(context)
            ?: return@withContext null

        val res = post("/weChat/getLearnweekbyDate", "{}", token) ?: return@withContext null
        if (res.optInt("code") != 200) return@withContext null

        val d = res.optJSONObject("data") ?: return@withContext null
        val wk = d.optString("learnWeek").toIntOrNull() ?: 1
        saveWeek(context, wk)
        WeekInfo(
            schoolYear = d.optString("schoolYear"),
            semester = d.optString("semester"),
            learnWeek = wk,
            isHoliday = d.optString("isHoliday") == "y",
            date = d.optString("date")
        )
    }

    /** 查课表（原始 JSON 数组） */
    suspend fun fetchCourses(context: Context, week: WeekInfo): JSONArray? =
        withContext(Dispatchers.IO) {
            val token = AuthRenewer.ensureToken(context)
                ?: return@withContext null

            val body = JSONObject().apply {
                put("schoolYear", week.schoolYear)
                put("semester", week.semester)
                put("learnWeek", week.learnWeek.toString())
            }.toString()

            val res = post("/weChat/getClassbyUserInfo", body, token) ?: return@withContext null
            if (res.optInt("code") != 200) return@withContext null
            res.optJSONArray("data")
        }

    /**
     * 课表 JSON → Course 列表
     *
     * ★ 必须按学年/学期过滤！
     *   接口会返回**所有历史学期**的记录（实测 146 条里 126 条是往年）：
     *     2025-2026 学期1: 106 条
     *     2025-2026 学期2:   8 条
     *     2025-2026 学期3:  12 条
     *     2026-2027 学期1:  20 条  ← 只有这部分是当前学期
     *   用 KKXND(开课学年) + KKXQM(开课学期) 过滤。
     *
     * 去重：同课同时间同地点只保留一条（不同教师分组会产生重复）
     */
    fun parseCourses(
        arr: JSONArray,
        schoolYear: String,
        semester: String
    ): List<Course> {
        val out = LinkedHashMap<String, Course>()
        // 课程名 → 颜色索引（首次出现顺序分配，超过 8 门才循环）
        val colorMap = LinkedHashMap<String, Int>()

        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue

            // ★ 按学年/学期过滤，排除历史学期的课
            val kkxnd = o.optString("KKXND").trim()
            val kkxqm = o.optString("KKXQM").trim()
            if (kkxnd.isNotBlank() && schoolYear.isNotBlank() && kkxnd != schoolYear) continue
            if (kkxqm.isNotBlank() && semester.isNotBlank() && kkxqm != semester) continue

            val name = o.optString("KCMC").trim()
            if (name.isBlank()) continue

            val day = o.optString("SKXQ").toIntOrNull() ?: continue
            if (day !in 1..7) continue

            val start = o.optString("SKJC").toIntOrNull() ?: continue
            if (start !in 1..12) continue

            var dur = o.optString("CXJC").toIntOrNull() ?: 2
            if (dur < 1) dur = 1

            val teacher = o.optString("JSXM").trim()

            // 地点：JXDD 形如 "凌水主校区,建筑艺术馆,建筑艺术馆 建312"
            val jxdd = o.optString("JXDD").trim()
            val parts = jxdd.split(",").map { it.trim() }.filter { it.isNotBlank() }
            val location = when {
                parts.size >= 3 -> parts[2]
                parts.size == 2 -> parts[1]
                parts.isNotEmpty() -> parts[0]
                else -> ""
            }

            val skzc = o.optString("SKZC")
            val qsz = o.optString("QSZ").toIntOrNull() ?: 1
            val zzz = o.optString("ZZZ").toIntOrNull() ?: 20

            // ★ 去重键必须包含周次位图！
            //   同一门课同一时间可能由不同教师在**不同周次**授课：
            //     王圆圆 周2第7节 mask=111111000000（第1-6周）
            //     刘鹏飞 周2第7节 mask=000000111111（第7-12周）
            //   若只按 名称+星期+节次+地点 去重，后一段会被整个丢掉，
            //   导致第 7 周之后这门课在课表上消失。
            // 同一门课沿用已分配的颜色；新课程取下一个未用颜色
            val colorIdx = colorMap.getOrPut(name) { colorMap.size % CourseColors.size }

            // 去重：完全相同的记录（名称+星期+节次+地点+周次位图+教师）才跳过
            val key = "$name|$day|$start|$location|$skzc|$teacher"
            if (out.containsKey(key)) continue

            out[key] = Course(
                name = name,
                teacher = teacher,
                location = location,
                dayOfWeek = day,
                startSection = start,
                sectionCount = dur,
                startWeek = qsz.coerceAtLeast(1),
                endWeek = zzz.coerceAtLeast(qsz),
                weekType = 0,
                colorIndex = colorIdx,
                rawWeeks = skzc
            )
        }

        return out.values.sortedWith(compareBy({ it.dayOfWeek }, { it.startSection }))
    }

    /**
     * 判断某节课在第 week 周是否有课
     *
     * SKZC 是 24 位字符串，第 n 位为 '1' 表示第 n 周有课。
     * 长度不足时退回 startWeek/endWeek 判断。
     */
    fun hasClassInWeek(c: Course, week: Int): Boolean {
        val mask = c.rawWeeks
        if (mask.isNotEmpty() && mask.length >= week && week >= 1) {
            return mask[week - 1] == '1'
        }
        return week in c.startWeek..c.endWeek
    }
}
