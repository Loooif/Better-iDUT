package com.dlut.idut.sports

import android.content.Context
import android.os.SystemClock

/**
 * 单次跑步的本地计时锚点
 *
 * ─────────── 为什么必须本地计时 ───────────
 *
 *   50 分钟总时限是校方规则，平台**不直接下发**。试过两种平台字段，都不可靠：
 *
 *     · running_countdown_time      → 是「距下个打卡点」的倒计时，不是全程
 *     · exercise_run_time_show      → 实测会随打卡点重置
 *                                      （过完一个点又从 20:00 起算，
 *                                       于是 50 分钟被算成 30 分钟）
 *
 *   所以只信一个东西：**本地观测到的起跑时刻**。
 *   起跑瞬间记下 elapsedRealtime，之后无论平台怎么变，总时长都从那一刻算。
 *
 * ─────────── 为什么用 elapsedRealtime ───────────
 *
 *   System.currentTimeMillis() 会被用户改系统时间影响，
 *   elapsedRealtime 只受开机时长影响，适合做「过了多久」的计时基准。
 *
 * ─────────── 不再做里程校准 ───────────
 *
 *   曾用「里程进度 vs 时间进度」反推锚点是否偏移。实测不可靠：
 *   里程在打卡点会重置/分段，progress 一掉 diff 就大，反而把锚点往回拉，
 *   50 分钟越走越多（甚至超过 50 分钟）。
 *   速度本来就不均匀，总时限只信本地锚点，不拿里程推。
 */
object CampusRunSession {

    private const val PREFS = "campus_run_session"

    /** 单次打卡总时限：50 分钟 */
    const val TOTAL_LIMIT_MS = 50 * 60 * 1000L

    /** 超过这个时长还挂在锚点上，视为残留（不是本次跑步） */
    private const val MAX_SESSION_MS = 2 * 60 * 60 * 1000L

    /** 起跑锚点存 pref，应用重启后仍能续上 */
    private const val KEY_RUN_STARTED_AT = "run_started_at_elapsed"
    private const val KEY_RUN_STARTED_WALL = "run_started_at_wall"
    private const val KEY_PERIOD = "run_period"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /**
     * 记录起跑锚点
     *
     * 只在「还没记录」或「换了一次跑步」时写入。
     * @param period 早操/晚操 —— 换了时段说明是新的一次跑步
     */
    fun markStarted(context: Context, period: String?) {
        val p = prefs(context)
        val existing = p.getLong(KEY_RUN_STARTED_AT, 0L)

        // ⚠️ 不能用 period（早操/晚操）判断「是不是同一次跑步」：
        //   11:59 起跑跨过 12:00，period 会从早操变晚操 →
        //   锚点被重置 → 50 分钟从头开始算。
        //
        //   只按时间判断：锚点还在、且没超过 2 小时，就视为同一次跑步。
        //   超过 2 小时基本是上次残留下来的，重新记。
        val stale = existing <= 0L ||
            SystemClock.elapsedRealtime() - existing > MAX_SESSION_MS
        if (!stale) return

        p.edit()
            .putLong(KEY_RUN_STARTED_AT, SystemClock.elapsedRealtime())
            .putLong(KEY_RUN_STARTED_WALL, System.currentTimeMillis())
            .putString(KEY_PERIOD, period)
            .apply()
    }

    /** 起跑时刻（elapsedRealtime）；0 表示当前没有进行中的跑步 */
    fun startedAt(context: Context): Long =
        prefs(context).getLong(KEY_RUN_STARTED_AT, 0L)

    /** 本次跑步已过多久（毫秒） */
    fun elapsedMs(context: Context): Long {
        val start = startedAt(context)
        if (start <= 0L) return 0L
        return (SystemClock.elapsedRealtime() - start).coerceAtLeast(0L)
    }

    /** 距 50 分钟还剩多少秒；没在跑返回 null */
    fun limitLeftSeconds(context: Context): Int? {
        if (startedAt(context) <= 0L) return null
        val left = TOTAL_LIMIT_MS - elapsedMs(context)
        return (left / 1000L).toInt().coerceAtLeast(0)
    }

    /** 跑步结束（打卡完成 / 手动停止）时清掉锚点 */
    fun clear(context: Context) {
        runCatching {
            prefs(context).edit()
                .remove(KEY_RUN_STARTED_AT)
                .remove(KEY_RUN_STARTED_WALL)
                .remove(KEY_PERIOD)
                .apply()
        }
    }
}
