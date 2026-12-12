package com.dlut.idut.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.Calendar

/**
 * 数据仓库
 *
 * 现在的策略：全部改为「真实请求 + 失败时显示 --」，不再造假数据。
 * 未接入的接口返回 error 状态，界面会显示「未接入」提示，而不是假数字。
 */
object Repo {

    /** 本学期开学日期（第一周的周一）。用户可在「我的」页改，存 SharedPreferences */
    private const val PREFS = "repo_prefs"
    private const val KEY_TERM_START = "term_start_millis"

    fun termStart(context: android.content.Context): Long {
        val saved = context.getSharedPreferences(PREFS, 0).getLong(KEY_TERM_START, 0L)
        if (saved > 0L) return saved
        // 默认值：2026 秋季学期推测为 9 月 7 日开学
        val c = Calendar.getInstance().apply {
            set(2026, Calendar.SEPTEMBER, 7, 0, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return c.timeInMillis
    }

    fun setTermStart(context: android.content.Context, millis: Long) {
        context.getSharedPreferences(PREFS, 0).edit().putLong(KEY_TERM_START, millis).apply()
    }

    /** 当前第几周 */
    fun currentWeek(context: android.content.Context): Int {
        val start = termStart(context)
        val now = System.currentTimeMillis()
        if (now < start) return 1
        val week = ((now - start) / (7L * 24 * 60 * 60 * 1000)).toInt() + 1
        return week.coerceIn(1, 30)
    }

    /** 今天是周几（1=周一 … 7=周日） */
    fun todayDayOfWeek(): Int {
        val c = Calendar.getInstance().get(Calendar.DAY_OF_WEEK)
        return if (c == Calendar.SUNDAY) 7 else c - 1
    }

    /**
     * 首页概览
     *
     * 三个余额目前都返回 null，界面上显示「未接入」。
     * 等你抓到真实接口后，填进 fetchCardBalance / fetchNetBalance 即可。
     */
    suspend fun loadDashboard(context: android.content.Context): DashboardData =
        withContext(Dispatchers.IO) {
            val week = IdutApi.getSavedWeek(context).let {
                if (it in 1..30) it else currentWeek(context)
            }
            val today = todayDayOfWeek()
            val all = CourseStore.load(context)
            val todayCourses = all
                .filter { it.dayOfWeek == today && it.isActiveIn(week) }
                .sortedBy { it.startSection }

            DashboardData(
                cardBalance = null,
                cardNumber = null,
                netBalance = null,
                netUsed = null,
                electricity = null,
                weekNo = week,
                todayCourses = todayCourses,
                todos = null,
                loading = false,
                error = null
            )
        }

    // ==================== 真实接口位置 ====================

    /**
     * 【1】玉兰卡余额
     *
     * 抓包步骤：
     *   1. 手机装 Reqable，开启抓包
     *   2. 打开 i大工 → 点「玉兰卡」
     *   3. 在 Reqable 里找那个返回 JSON 的请求，复制 URL
     *   4. 把 URL 粘到下面，重新运行
     *
     * 返回 null 表示未接入，界面显示「--」
     */
    suspend fun fetchCardBalance(): String? {
        return null
        // 接入示例（取消注释并改成真实地址）：
        //
        // val url = "https://card.dlut.edu.cn/api/balance"
        // val cookie = SessionManager.cookieFor(url)
        // val client = OkHttpClient()
        // val req = Request.Builder()
        //     .url(url)
        //     .addHeader("Cookie", cookie)
        //     .addHeader("User-Agent", Config.userAgent())
        //     .build()
        // val body = client.newCall(req).execute().use { it.body?.string() } ?: return null
        // val jo = JSONObject(body)
        // return jo.getJSONObject("data").getString("balance")
    }

    /** 【2】网费余额 —— 同上 */
    suspend fun fetchNetBalance(): String? = null

    /** 【3】宿舍电费 —— 同上 */
    suspend fun fetchElectricity(): String? = null

    /** 【4】待办数量 —— 同上 */
    suspend fun fetchTodoCount(): Int? = null
}
