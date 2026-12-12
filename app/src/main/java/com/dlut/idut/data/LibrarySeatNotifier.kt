package com.dlut.idut.data

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.Log
import kotlin.math.max

/**
 * 图书馆座位状态通知
 *
 * ─────────── 状态机（回校实测对照表） ───────────
 *
 *  服务端字段          我们的显示
 *  ─────────────────────────────────────────────────────
 *  needsignin=true     待签到        倒计时 → signinendtime
 *  needcomeback=true   暂离中·需返馆  倒计时 → templeaveendtime
 *  needsignout=true    在馆中        无倒计时（进度条隐藏）
 *  resvstate=已签退    通知自动消失
 *  resvstate=已取消    通知自动消失
 *  列表为空            通知自动消失
 *
 *  优先级：暂离 > 待签到 > 在馆
 *    暂离期间 needsignin 可能仍为 true，所以必须优先判断 needcomeback。
 *
 * ─────────── 设计方案 ───────────
 *
 *  主标题   令希图书馆401阅览室006        （座位，最显眼，只出现一次）
 *  副标题   系统倒计时 45:20 → 自动跳秒   （精确到秒）
 *  灰色注释 待签到                        （状态）
 *  缩略胶囊 42分钟                        （状态栏只显示时间）
 *  进度条   淡灰轨道 + 左侧蓝色已流逝段    （走的越多蓝越多）
 *  右上图标 小钟表
 *  圆点     不要
 *
 * ─────────── 流体云（ColorOS 实时更新）条件 ───────────
 *  · POST_PROMOTED_NOTIFICATIONS 权限           ✅ Manifest
 *  · requestPromotedOngoing = true              ✅
 *  · ongoing                                    ✅
 *  · 有 contentTitle                            ✅
 *  · 渠道 importance > MIN                      ✅ 用新渠道 id
 *  · vis = PUBLIC                               ✅
 *  · 不用 ProgressStyle（系统会强加标记）        ✅ 用 setProgress
 */
object LibrarySeatNotifier {

    private const val TAG = "IDUT_SEAT_NOTI"

    /** 通知 ID：前台服务与通知共用 */
    const val NOTI_ID = 20001

    /**
     * 渠道 ID 带版本号。
     * Android 里渠道创建后 importance 无法修改，
     * 所以一旦参数要变，必须换新 id，否则永远停在旧设置上。
     */
    private const val CHANNEL_ID = "library_seat_v2"

    /** 签到窗口：预约后 1 小时 */
    private const val SIGN_IN_WINDOW_MS = 60L * 60 * 1000
    /** 暂离窗口：暂离后 2 小时 */
    private const val TEMP_LEAVE_WINDOW_MS = 2L * 60 * 60 * 1000

    private const val BRAND_BLUE = 0xFF0A63D6.toInt()

    // ─────────────────────────── 对外接口 ───────────────────────────

    /** 前台服务启动瞬间的占位通知（必须和正式通知同渠道，避免闪一下掉级别） */
    fun buildPlaceholder(context: Context): Notification {
        ensureChannel(context)
        return baseBuilder(context)
            .setContentTitle("正在读取座位状态")
            .setSubText(null)
            .build()
    }

    /** 构建正式通知；没有有效记录返回 null */
    fun build(context: Context, orders: List<LibrarySeatRepo.SeatOrder>): Notification? {
        // 优先级：暂离中(需返馆) > 待签到 > 其他在馆
        //   暂离时 needSignIn 可能仍为 true，必须优先看 needComeBack
        val order = orders.firstOrNull { it.needComeBack }
            ?: orders.firstOrNull { it.needSignIn }
            ?: orders.firstOrNull()
            ?: return null

        ensureChannel(context)

        // ① 截止时间
        //
        //   平台实际返回里**没有** templeaveendtime / signinendtime，
        //   只有 validtime（预约生效）/ resvtime（预约区间）/ resvstate。
        //
        //   三级校准，优先用可信度最高的：
        //
        //   【一级】平台明确给了截止时间 → 直接用
        //
        //   【二级】签到：resvtime 的起点 + 60 分钟
        //     校方规则是「预约生效后 60 分钟内必须签到」，
        //     所以截止时刻 = 预约开始 + 60min，这是确定值，不靠观察。
        //
        //   【三级】暂离：只能用「首次观测到 needComeBack」的时刻 + 120 分钟
        //     平台不给暂离开始时间，也无法从其他字段推出。
        //     误差取决于监测是否一直在跑（见 LastState 注释）。
        val windowMs = if (order.needComeBack) TEMP_LEAVE_WINDOW_MS else SIGN_IN_WINDOW_MS

        val deadlineFromPlatform = when {
            order.needComeBack -> order.comeBackDeadline?.takeIf { it.isNotBlank() }
            order.needSignIn -> order.signInDeadline?.takeIf { it.isNotBlank() }
            else -> null
        }

        // 二级校准：签到用预约开始时间
        val reserveStartMs = order.reserveTime
            ?.substringBefore('-')?.trim()
            ?.let { parseDeadline(it) }

        val observedStartMs = LastState.startMillis(context, order)

        val startMs = when {
            order.needSignIn && reserveStartMs != null -> reserveStartMs
            else -> observedStartMs
        }

        // ★ 核心：截止时刻一旦算出来就持久化，App 重启复用同一个值。
        //
        //   否则重启会用「现在 + 120 分钟」重推一遍，倒计时被往后推，
        //   进度条也就跟着错 —— 这正是「重启后不准」的根因。
        //
        //   只有这几种情况才重算：
        //     · 平台明确下发了截止时间
        //     · 换了座位
        //     · 状态种类变了（签到 ←→ 暂离）
        val kind = when {
            order.needComeBack -> "comeback"
            order.needSignIn -> "signin"
            else -> "hall"
        }

        val observedDeadlineMs = startMs?.plus(windowMs)

        val deadlineMs: Long? = when {
            deadlineFromPlatform != null -> parseDeadline(deadlineFromPlatform)
            kind == "hall" -> null
            else -> {
                // 已存过就复用，没存过才用本次观测值并落盘
                LastState.savedDeadline(context, order.roomName, kind)
                    ?: observedDeadlineMs?.also {
                        LastState.saveDeadline(context, order.roomName, kind, it)
                    }
            }
        }

        // 兜底：任何路径下都必须有一个 deadline，否则进度条不画
        val finalDeadlineMs = deadlineMs ?: observedDeadlineMs

        val deadline = finalDeadlineMs?.let { epochToPlatformString(it) }
        val remainMs = finalDeadlineMs?.let { it - System.currentTimeMillis() }


        // ② 主标题：精简到「馆名 + 房间号-座位号」
        //
        //   平台原始 seatinfo 形如
        //     「令希图书馆601外文图书阅览室018」
        //     「令希图书馆401阅览室263」
        //   中间的阅览室名字对「我要去哪个座位」没有帮助，反而把标题挤爆。
        //
        //   目标：「令希图书馆601-018」
        val seatDesc = shortSeatTitle(order.roomName)

        // ③ 状态文案
        //
        //   在馆中不再显示两行重复的「在馆中」：
        //   只保留一行状态，并且流体云在馆只挂 5 分钟就去掉（见 InHallTimer）。
        val stateText = when {
            order.needComeBack -> "暂离中 · 需返馆"
            order.needSignIn -> "待签到"
            else -> order.status.ifBlank { "在馆" }
        }

        // 正文行：状态（倒计时交给系统 chronometer，不再手写秒数）
        // 正文只放「异常补充」，状态统一交给 subText。
        //
        //   ⚠️ 之前两处都写 stateText，在馆状态（没有进度条时）
        //      contentText 与 subText 同时可见 → 「已签到」重复两行。
        //   现在：状态只写 subText；contentText 只承载「已超时」这类额外信息。
        val overdueText = if (remainMs != null && remainMs <= 0) "已超时" else null

        val b = baseBuilder(context)
            .setContentTitle(seatDesc.ifBlank { "图书馆座位" })
            // 状态在 subText（流体云与锁屏都会读它）
            .setSubText(stateText)

        // 只有真需要补充时才占用正文行
        if (overdueText != null) {
            b.setContentText(overdueText)
        } else {
            b.setContentText(null)
        }

        // ④ 倒计时交给系统 chronometer，**不再靠 App 每秒 notify**
        //
        //   原来每秒 notify 一次，进程一被冻结秒数就停住（用户看到的现象）。
        //   改成 setWhen(截止时刻) + setUsesChronometer + setChronometerCountDown，
        //   由 SystemUI 自己走秒，零次 App 刷新 —— 和校园跑同一套方案。
        val deadlineEpoch = deadline?.let { parseDeadline(it) }
        if (deadlineEpoch != null && remainMs != null && remainMs > 0) {
            b.setWhen(deadlineEpoch)
                .setUsesChronometer(true)
                .setChronometerCountDown(true)
                .setShowWhen(true)
        } else {
            b.setShowWhen(false)
        }

        // ⑤ 缩略胶囊
        //
        //   胶囊空间只有几个字，必须放「最能帮到用户」的信息：
        //     · 有倒计时（待签到 / 暂离）→ 剩余时间
        //     · 在馆（无倒计时）→ 座位号「601-018」
        //       这时候用户正在找座位，看到「已签到」毫无用处。
        // 只取「房间号-座位号」这一段。
        //   不用正则贪婪匹配馆名（「图书馆分馆」这类会出错），
        //   直接找形如 601-018 / 401-263 的末段。
        val seatShort = Regex("(\\d{3,4})-(\\d{3})").find(seatDesc)
            ?.value
            ?: seatDesc.substringAfterLast(' ')

        val shortText = when {
            remainMs != null && remainMs > 0 -> formatShort(remainMs)
            remainMs != null -> "已超时"
            else -> seatShort
        }
        runCatching { b.setShortCriticalText(shortText) }
            .onFailure { Log.w(TAG, "setShortCriticalText: ${it.message}") }

        // ⑥ 进度条：必须用 ProgressStyle，否则流体云不画条
        //   设计 = 一条完整轨道，前段蓝（已流逝）、后段灰（剩余）
        //   不设 tracker 图标、不设 point → 没有圆点
        //
        // ⚠️ 窗口长度不能写死。
        //
        //   之前用固定 60min / 120min，起点按「截止 - 固定窗口」反推，
        //   但平台真实起点是 validtime（例如 17:19 生效、22:00 到期），
        //   反推出来的起点和真实起点差一截 → 进度条和秒数对不上。
        //
        //   正确做法：total = 截止时刻 - 真实起点。只有在拿不到
        //   startTime 时才退回固定窗口兜底。
        remainMs?.let { r ->
            // 窗口 = 固定窗口（60 / 120 分钟）
            val total = windowMs.toInt()

            // 进度与倒计时必须用同一个基准：都以 finalDeadlineMs 为准。
            //
            //   start = deadline - window，elapsed = now - start。
            //   这样「已流逝 %」和「剩余时间」天然自洽：
            //     进度 = (总时长 - 剩余) / 总时长
            //
            //   （不要用 LastState 记录的时刻算进度 ——
            //     那是观测值，可能与真实起点差很多，会让两者打架。）
            val startFromDeadline = finalDeadlineMs?.minus(windowMs)
            val elapsed = if (startFromDeadline != null) {
                (System.currentTimeMillis() - startFromDeadline).toInt()
            } else {
                (total - r).toInt()
            }.coerceIn(0, total)

            // 单色蓝填充：整条轨道只有一段蓝色，
            // 已流逝部分由 setProgress 决定填到哪里，右侧留空。
            //
            // 与双色版的唯一区别：不再追加灰色 Segment。
            // 透明 tracker 图标保留 —— 它才是顶掉系统默认三角/圆点的关键。
            val totalWeight = 1000
            val elapsedWeight = ((elapsed.toLong() * totalWeight) / total)
                .toInt().coerceIn(0, totalWeight)

            val style = Notification.ProgressStyle()
                .setStyledByProgress(true)
                .setProgress(elapsedWeight)
                .setProgressTrackerIcon(
                    android.graphics.drawable.Icon.createWithResource(
                        context, com.dlut.idut.R.drawable.ic_tracker_blank
                    )
                )
                .addProgressSegment(
                    Notification.ProgressStyle.Segment(totalWeight).setColor(BRAND_BLUE)
                )
            b.setStyle(style)
        }

        // ⑦ 申请提升为实时更新（流体云）
        b.addExtras(
            Bundle().apply { putBoolean("android.requestPromotedOngoing", true) }
        )

        // ⑧ 文案指纹：调用方据此判断「内容有没有变」，
        //   没变就不重复 notify —— 每秒推同一条会被系统限流，反而更慢
        b.addExtras(
            Bundle().apply {
                putString(
                    LibrarySeatService.KEY_TEXT_STAMP,
                    "$shortText|$stateText|$overdueText"
                )
            }
        )

        return b.build()
    }

    fun cancel(context: Context) {
        runCatching {
            context.getSystemService(NotificationManager::class.java).cancel(NOTI_ID)
        }
    }

    // ─────────────────────────── 内部实现 ───────────────────────────

    /** 所有通知共用的基础属性，保证占位与正式完全一致 */
    private fun baseBuilder(context: Context): Notification.Builder {
        @Suppress("DEPRECATION")
        return Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(com.dlut.idut.R.drawable.ic_stat_seat)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setColor(BRAND_BLUE)
            .setColorized(false)
            .setContentIntent(openLibIntent(context))
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
    }

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return

        val ch = NotificationChannel(
            CHANNEL_ID,
            "图书馆座位状态",
            // ★ 必须是 DEFAULT 级：LOW(2) 虽然能用，
            //   但锁屏与流体云的展示优先级会被压低
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "显示座位签到、暂离返馆倒计时"
            setShowBadge(false)
            enableVibration(false)
            setSound(null, null)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        nm.createNotificationChannel(ch)
        Log.i(TAG, "已创建渠道 $CHANNEL_ID importance=DEFAULT")
    }

    private fun openLibIntent(context: Context): PendingIntent {
        val i = Intent(context, Class.forName("com.dlut.idut.MainActivity")).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("open_url", "https://smart.lib.dlut.edu.cn/?sso=1")
        }
        return PendingIntent.getActivity(
            context, 100, i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /**
     * 座位标题精简
     *
     *   「令希图书馆601外文图书阅览室018」 → 「令希图书馆601-018」
     *   「令希图书馆401阅览室263」        → 「令希图书馆401-263」
     *   「令希图书馆601阅览室 018」       → 「令希图书馆601-018」
     *
     * 规则：
     *   ① 去掉「XX阅览室」「XX室」这类中间段
     *   ② 馆名 + 房间号 用 - 连座位号
     *   ③ 实在解析不出来就原样返回（宁可长，也不要丢信息）
     */
    private fun shortSeatTitle(raw: String): String {
        val s = raw.trim()
        if (s.isEmpty()) return s

        // ① 去掉中间的「XX阅览室 / 自习室 / 书库」
        val cleaned = s
            .replace(Regex("[\\u4e00-\\u9fa5]{0,8}(阅览室|借阅室|自习室|研讨室|书库|阅览区|服务区)"),
                "")
            // ② 「504室」这种只带一个「室」字的，去掉「室」保留数字
            .replace(Regex("(\\d{3,4})\\s*室"), "$1")
            .replace(Regex("\\s+"), "")

        // ② 匹配「馆名 + 房间号 + 座位号」
        //    馆名 = 以「图书馆/馆/楼」结尾；房间号 = 3~4 位数字；座位号 = 3 位数字
        val m = Regex("^(.+?(?:图书馆|馆|楼))?(\\d{3,4})(\\d{3})$").find(cleaned)
        if (m != null) {
            val hall = m.groupValues[1]
            val room = m.groupValues[2]
            val seat = m.groupValues[3]
            return if (hall.isNotBlank()) "$hall$room-$seat" else "$room-$seat"
        }

        // ③ 只有「馆名 + 数字串」的情况
        val m2 = Regex("^(.+?(?:图书馆|馆|楼))?(\\d{3,4})\\s*-?\\s*(\\d{3})$").find(cleaned)
        if (m2 != null) {
            val hall = m2.groupValues[1]
            return if (hall.isNotBlank()) "$hall${m2.groupValues[2]}-${m2.groupValues[3]}"
            else "${m2.groupValues[2]}-${m2.groupValues[3]}"
        }

        // ④ 解析失败：丢掉阅览室名，但保留原始信息
        return cleaned.ifBlank { s }
    }

    /** epoch 毫秒 → 与平台一致的 "yyyy-MM-dd HH:mm:ss"（北京时间） */
    private fun epochToPlatformString(ms: Long): String {
        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.CHINA)
        fmt.timeZone = java.util.TimeZone.getTimeZone("Asia/Shanghai")
        return fmt.format(java.util.Date(ms))
    }

    /** 解析服务端时间字符串（北京时间） */
    private fun parseDeadline(raw: String): Long? {
        val patterns = listOf(
            "yyyy-MM-dd HH:mm:ss",
            "yyyy/MM/dd HH:mm:ss",
            "yyyy-MM-dd HH:mm",
            "yyyy/MM/dd HH:mm"
        )
        for (p in patterns) {
            runCatching {
                val fmt = java.text.SimpleDateFormat(p, java.util.Locale.CHINA)
                fmt.isLenient = false
                fmt.timeZone = java.util.TimeZone.getTimeZone("Asia/Shanghai")
                return fmt.parse(raw)?.time
            }
        }
        raw.toLongOrNull()?.let { return if (it < 100000000000L) it * 1000 else it }
        return null
    }

    /** 正文倒计时：53:20 / 1:05:30 */
    private fun formatCountdown(ms: Long): String {
        val totalSec = max(0, (ms / 1000).toInt())
        val h = totalSec / 3600
        val m = (totalSec % 3600) / 60
        val sec = totalSec % 60
        return if (h > 0) {
            String.format(java.util.Locale.CHINA, "%d:%02d:%02d", h, m, sec)
        } else {
            String.format(java.util.Locale.CHINA, "%02d:%02d", m, sec)
        }
    }

    /** 缩略态用：45分钟 / 1小时20分 */
    private fun formatShort(ms: Long): String {
        val totalMin = max(1, (ms / 60000).toInt())
        val h = totalMin / 60
        val m = totalMin % 60
        return when {
            h > 0 && m > 0 -> "${h}小时${m}分"
            h > 0 -> "${h}小时"
            else -> "${m}分钟"
        }
    }
}
