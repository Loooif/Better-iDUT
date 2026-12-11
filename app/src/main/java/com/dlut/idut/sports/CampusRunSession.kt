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
 * ─────────── 校准 ───────────
 *
 *   平台里程是准的。跑到 3000 米但时间还剩很多 / 已经超时，
 *   说明本地锚点偏了，可以用「里程进度 vs 时间进度」做一次温和校准，
 *   但只有偏差超过阈值才动，避免频繁抖动。
 */
object CampusRunSession {

    private const val PREFS = "campus_run_session"

    /** 单次打卡总时限：50 分钟 */
    const val TOTAL_LIMIT_MS = 50 * 60 * 1000L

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
        val savedPeriod = p.getString(KEY_PERIOD, null)

        // 同一次跑步不重复记录，否则每次刷新都会把倒计时重置回 50 分钟
        if (p.getLong(KEY_RUN_STARTED_AT, 0L) > 0L && savedPeriod == period) return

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

    /**
     * 温和校准
     *
     * 用「里程进度」反推「时间进度应该到哪」，偏差过大时把锚点往回/往前挪一点。
     * 只在跑步中、且有有效目标时调用。
     *
     * @param distance 当前里程
     * @param goal     目标里程
     */
    fun calibrate(context: Context, distance: Int, goal: Int) {
        if (goal <= 0 || distance <= 0) return
        val start = startedAt(context)
        if (start <= 0L) return

        val elapsed = elapsedMs(context)
        val progress = distance.toDouble() / goal           // 0..1
        val expectedMs = (progress * TOTAL_LIMIT_MS).toLong()

        // 偏差超过 5 分钟才校准，避免来回抖
        val diff = elapsed - expectedMs
        if (kotlin.math.abs(diff) < 5 * 60 * 1000L) return

        // 只挪一半，平滑过去，别让倒计时突然跳一下
        val adjusted = start + diff / 2
        prefs(context).edit()
            .putLong(KEY_RUN_STARTED_AT, adjusted)
            .apply()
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
