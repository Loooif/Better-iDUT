package com.dlut.idut.data

import android.content.Context

/**
 * 在馆状态的「过期自动关闭」
 *
 * ─────────── 需求 ───────────
 *   在馆中不需要倒计时，流体云挂着也没用。
 *   但刚入馆那 5 分钟很重要 —— 要看着座位号找位置。
 *
 *   所以：进入「在馆」状态起算 5 分钟，到点自动收掉通知。
 *   之后如果又暂离，会重新出现（暂离有倒计时，有用）。
 *
 * ─────────── 为什么要单独记 ───────────
 *   服务每 30 秒轮询一次，不能靠「剩余次数」计时（会被冻结打乱）。
 *   直接记「首次进入在馆的时刻」，每次轮询算差值。
 */
object InHallTimer {

    private const val PREFS = "lib_seat_hall"
    private const val KEY_SEAT = "hall_seat"
    private const val KEY_AT = "hall_at"

    /** 在馆状态保留时长：5 分钟 */
    const val HALL_LINGER_MS = 5 * 60 * 1000L

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /**
     * 在馆状态是否已过期。
     * 首次调用会记录时刻，此后的调用按差值判断。
     */
    fun expired(context: Context, order: LibrarySeatRepo.SeatOrder): Boolean {
        val p = prefs(context)
        val seat = p.getString(KEY_SEAT, "").orEmpty()
        val at = p.getLong(KEY_AT, 0L)

        // 换了座位 → 重新开始计时
        if (seat != order.roomName || at <= 0L) {
            p.edit()
                .putString(KEY_SEAT, order.roomName)
                .putLong(KEY_AT, System.currentTimeMillis())
                .apply()
            return false
        }
        return System.currentTimeMillis() - at > HALL_LINGER_MS
    }

    /** 离开在馆状态（暂离 / 签离）→ 清掉计时，下次入馆重新算 */
    fun reset(context: Context) {
        runCatching {
            prefs(context).edit().remove(KEY_SEAT).remove(KEY_AT).apply()
        }
    }
}
