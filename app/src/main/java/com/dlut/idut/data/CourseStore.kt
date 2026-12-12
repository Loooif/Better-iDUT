package com.dlut.idut.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * 课表数据仓库
 *
 * 设计原则：用户登录后应自动获得课表，不需要手动导入。
 *
 * 数据来源优先级：
 *   1. 缓存（上次抓到的，直接显示，秒开）
 *   2. WebView 注入 JS 从教务页面自动抓取（无需抓包，见 CourseScraper）
 *   3. 都没有 → 显示"去教务系统"引导
 */
object CourseStore {

    private const val PREFS = "course_prefs"
    private const val KEY_COURSES = "courses_json"
    private const val KEY_LAST_FETCH = "last_fetch_time"

    /** 内存里的课表，供 UI 观察 */
    private val _courses = MutableStateFlow<List<Course>>(emptyList())
    val courses: StateFlow<List<Course>> = _courses.asStateFlow()

    private val _syncing = MutableStateFlow(false)
    val syncing: StateFlow<Boolean> = _syncing.asStateFlow()

    /** 启动时从磁盘载入缓存 */
    fun init(context: android.content.Context) {
        _courses.value = load(context)
    }

    fun load(context: android.content.Context): List<Course> {
        val raw = context.getSharedPreferences(PREFS, 0)
            .getString(KEY_COURSES, null) ?: return emptyList()
        return runCatching { parse(raw) }.getOrDefault(emptyList())
    }

    fun lastFetchTime(context: android.content.Context): Long =
        context.getSharedPreferences(PREFS, 0).getLong(KEY_LAST_FETCH, 0L)

    fun save(context: android.content.Context, list: List<Course>) {
        if (list.isEmpty()) return
        context.getSharedPreferences(PREFS, 0).edit()
            .putString(KEY_COURSES, toJson(list))
            .putLong(KEY_LAST_FETCH, System.currentTimeMillis())
            .apply()
        _courses.value = list
    }

    fun clear(context: android.content.Context) {
        context.getSharedPreferences(PREFS, 0).edit().clear().apply()
        _courses.value = emptyList()
    }

    fun setSyncing(v: Boolean) {
        _syncing.value = v
    }

    fun hasData(context: android.content.Context): Boolean = load(context).isNotEmpty()

    // ---------- 序列化 ----------

    private fun toJson(list: List<Course>): String {
        val arr = JSONArray()
        list.forEach { c ->
            arr.put(JSONObject().apply {
                put("name", c.name)
                put("teacher", c.teacher)
                put("location", c.location)
                put("day", c.dayOfWeek)
                put("start", c.startSection)
                put("count", c.sectionCount)
                put("startWeek", c.startWeek)
                put("endWeek", c.endWeek)
                put("type", c.weekType)
                put("color", c.colorIndex)
                // ★ 必须存 SKZC 位图，否则重启后无法精确判断某周是否有课
                put("mask", c.rawWeeks)
            })
        }
        return arr.toString()
    }

    private fun parse(raw: String): List<Course> {
        val arr = JSONArray(raw)
        val out = ArrayList<Course>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            out.add(
                Course(
                    name = o.optString("name"),
                    teacher = o.optString("teacher"),
                    location = o.optString("location"),
                    dayOfWeek = o.optInt("day", 1),
                    startSection = o.optInt("start", 1),
                    sectionCount = o.optInt("count", 2),
                    startWeek = o.optInt("startWeek", 1),
                    endWeek = o.optInt("endWeek", 20),
                    weekType = o.optInt("type", 0),
                    colorIndex = o.optInt("color", i % 8),
                    rawWeeks = o.optString("mask")
                )
            )
        }
        return out
    }
}
