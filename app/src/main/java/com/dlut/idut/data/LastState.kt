package com.dlut.idut.data

import android.content.Context

/**
 * 记录「状态首次被观测到」的时刻
 *
 * ─────────── 为什么需要 ───────────
 *   平台不给 templeaveendtime / signinendtime（实测原始 JSON 里没有），
 *   而 validtime 是「预约生效」时刻，不等于用户点暂离的时刻
 *   （实测差 53 分钟，会把进度条窗口拉长成 170 分钟）。
 *
 *   唯一可靠的办法：我们自己记。
 *     · 第一次看到 needComeBack=true → 记下当前时刻 = 暂离起点
 *     · 第一次看到 needSignIn=true   → 记下当前时刻 = 待签到起点
 *     · 状态消失（已签离 / 不再需要返馆）→ 清掉记录
 *
 *   误差最多一个轮询间隔（30 秒），对 60/120 分钟的窗口完全够用。
 */
object LastState {

    private const val PREFS = "lib_seat_state"
    private const val KEY_COMEBACK = "comeback_start"
    private const val KEY_SIGNIN = "signin_start"
    private const val KEY_SEAT = "seat_id"
    private const val KEY_SIGNED_AT = "signed_at"
    private const val KEY_SEAT_SIGNED = "seat_signed"
    private const val KEY_DEADLINE = "deadline_ms"
    private const val KEY_DEADLINE_SEAT = "deadline_seat"
    private const val KEY_DEADLINE_KIND = "deadline_kind"

    /** 签到后至少在馆时长（暂离起点下界） */
    private const val MIN_IN_HALL_MS = 60 * 1000L
    /** 暂离窗口：120 分钟 */
    private const val LEAVE_WINDOW_MS = 120 * 60 * 1000L

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /**
     * 取「当前状态的起算时刻」。
     * 首次调用会记录 now，之后一直返回同一时刻，直到状态结束。
     *
     * ─────────── 暂离的校准 ───────────
     *   暂离一定发生在签到之后，所以：
     *     暂离起点 ∈ [签到完成时刻, 现在]
     *
     *   我们记下「上一次离开暂离/签到状态」的时刻（= 签到完成）。
     *   如果首次观测到 needComeBack 时，距那个时刻已超过窗口，
     *   说明观测太晚，此时以「签到完成时刻」为上界做钳制，
     *   避免倒计时算得比实际偏长。
     */
    fun startMillis(context: Context, order: LibrarySeatRepo.SeatOrder): Long? {
        val which = when {
            order.needComeBack -> KEY_COMEBACK
            order.needSignIn -> KEY_SIGNIN
            else -> {
                // 在馆中 / 无倒计时：记下「此刻已签到完成」，供暂离校准
                markSignedIn(context, order)
                prefs(context).edit()
                    .remove(KEY_COMEBACK)
                    .remove(KEY_SIGNIN)
                    .apply()
                return null
            }
        }

        // 换了座位 → 之前记的不算数
        val p = prefs(context)
        val seat = p.getString(KEY_SEAT, "").orEmpty()
        if (seat != order.roomName) {
            clearAll(context)
        }

        // ★ 签到时刻是校准的基础，必须尽早拿到。
        //   不管当前是什么状态，只要有 validtime 就先记下来 —— 
        //   否则「启动晚 + 直接看到暂离」时，签到时刻永远为空，校准失效。
        val signedAt = p.getLong(KEY_SIGNED_AT, 0L)
        if (signedAt <= 0L) {
            order.startTime?.let { parseLocal(it) }?.let { fromPlatform ->
                p.edit().putLong(KEY_SIGNED_AT, fromPlatform).apply()
            }
        }

        val saved = p.getLong(which, 0L)
        if (saved > 0L) return saved

        val now = System.currentTimeMillis()
        var start = now

        // ★ 暂离起点校准
        //
        //   平台不给暂离时刻，只能估算。可用的确定信息：
        //     ① 签到时刻 signedAt（来自 validtime，是平台确定值）
        //     ② 暂离必定发生在签到之后
        //     ③ 暂离时长固定 120 分钟
        //
        //   如果「现在」距签到已经超过 120 分钟，说明这次暂离
        //   在观测之前就开始了 —— 此时把起点向签到侧靠拢，
        //   取「签到 + 最小在馆时长」，避免倒计时被算得过长。
        if (order.needComeBack) {
            val signedAt = p.getLong(KEY_SIGNED_AT, 0L)
            if (signedAt > 0L) {
                val sinceSign = now - signedAt
                start = when {
                    // 刚签到就暂离（概率低但可能）：起点就是签到后 1 分钟
                    sinceSign < MIN_IN_HALL_MS -> signedAt + MIN_IN_HALL_MS
                    // 观测到得比窗口还晚：说明真实起点更早，尽量靠近签到侧
                    sinceSign > LEAVE_WINDOW_MS -> signedAt + MIN_IN_HALL_MS
                    // 观测及时（在窗口内）：此刻就是合理起点
                    else -> now
                }
            }
        }

        prefs(context).edit()
            .putLong(which, start)
            .putString(KEY_SEAT, order.roomName)
            .apply()
        return start
    }

    /** 记录「座位签到完成」的时刻 */
    private fun markSignedIn(context: Context, order: LibrarySeatRepo.SeatOrder) {
        val p = prefs(context)
        if (p.getString(KEY_SEAT_SIGNED, "").orEmpty() == order.roomName &&
            p.getLong(KEY_SIGNED_AT, 0L) > 0L
        ) {
            return
        }

        // ★ 优先用平台的 validtime，而不是「此刻」。
        //
        //   validtime 是预约生效/签到记录写入的时刻，是确定值。
        //   用它才不会因为「App 后启动」而把签到时刻记晚。
        val fromPlatform = order.startTime?.let { parseLocal(it) }

        p.edit()
            .putLong(KEY_SIGNED_AT, fromPlatform ?: System.currentTimeMillis())
            .putString(KEY_SEAT_SIGNED, order.roomName)
            .apply()
    }

    /** 解析平台时间（北京时间） */
    private fun parseLocal(raw: String): Long? {
        val patterns = listOf(
            "yyyy-MM-dd HH:mm:ss",
            "yyyy-MM-dd HH:mm",
            "yyyy/MM/dd HH:mm:ss",
            "yyyy/MM/dd HH:mm"
        )
        for (pt in patterns) {
            runCatching {
                val fmt = java.text.SimpleDateFormat(pt, java.util.Locale.CHINA)
                fmt.isLenient = false
                fmt.timeZone = java.util.TimeZone.getTimeZone("Asia/Shanghai")
                return fmt.parse(raw)?.time ?: return@runCatching
            }
        }
        return null
    }

    fun clear(context: Context) {
        runCatching {
            prefs(context).edit()
                .remove(KEY_COMEBACK)
                .remove(KEY_SIGNIN)
                .remove(KEY_SEAT)
                .remove(KEY_DEADLINE)
                .remove(KEY_DEADLINE_KIND)
                .apply()
        }
    }

    /**
     * 持久化截止时刻
     *
     * ─────────── 为什么必须存 ───────────
     *   暂离/签到的截止时刻是推算出来的（平台不下发）。
     *   如果只在内存里算，App 一重启就会用「现在 + 120 分钟」重新推一遍，
     *   倒计时被往后推 → 进度条也一起错。
     *
     *   存下来以后：重启复用的是同一个 deadline，
     *   剩余时间不变 → 进度条自然一致。
     *
     * @param kind 状态标识（"comeback" / "signin"），状态变化时才重置
     */
    fun savedDeadline(context: Context, seat: String, kind: String): Long? {
        val p = prefs(context)
        if (p.getString(KEY_DEADLINE_SEAT, "").orEmpty() != seat) return null
        if (p.getString(KEY_DEADLINE_KIND, "").orEmpty() != kind) return null
        val v = p.getLong(KEY_DEADLINE, 0L)
        return v.takeIf { it > 0L }
    }

    fun saveDeadline(context: Context, seat: String, kind: String, deadlineMs: Long) {
        runCatching {
            prefs(context).edit()
                .putLong(KEY_DEADLINE, deadlineMs)
                .putString(KEY_DEADLINE_SEAT, seat)
                .putString(KEY_DEADLINE_KIND, kind)
                .apply()
        }
    }

    /** 连签到时刻一起清（换座位 / 彻底重置时用） */
    fun clearAll(context: Context) {
        runCatching {
            prefs(context).edit()
                .remove(KEY_COMEBACK)
                .remove(KEY_SIGNIN)
                .remove(KEY_SEAT)
                .remove(KEY_SIGNED_AT)
                .remove(KEY_SEAT_SIGNED)
                .apply()
        }
    }
}
