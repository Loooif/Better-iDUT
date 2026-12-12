package com.dlut.idut.sports

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.util.Log

/**
 * 校园跑通知（含流体云）
 *
 * ─────────── 读秒为什么不会停 ───────────
 *   不用「每秒 notify 改文本」——那会被系统限流，而且进程一冻结就停。
 *   正确做法是交给系统的 chronometer：
 *
 *     setWhen(打卡截止时刻)
 *     setUsesChronometer(true)
 *     setChronometerCountDown(true)
 *
 *   之后由 SystemUI 自己每秒走秒，**零次 App 刷新**，
 *   进程被冻结也照样在走。
 *
 * ─────────── 流体云必要条件 ───────────
 *   · POST_PROMOTED_NOTIFICATIONS                  ✅
 *   · requestPromotedOngoing = true                ✅
 *   · ongoing + CATEGORY_PROGRESS                  ✅
 *   · 有 contentTitle，无自定义 RemoteViews         ✅
 *   · 渠道 importance = DEFAULT                    ✅
 *   · setColorized(false)                          ✅
 *
 * ─────────── 形态 ───────────
 *   主标题：已跑 1200 米
 *   正文  ：距下个打卡点 04:32 · 还差 1800 米
 *   chronometer：系统原生倒计时（自动走秒）
 *   缩略胶囊：1200米
 *   进度条：蓝已跑段 + 灰未跑段
 *   按钮  ：刷新 / 停止
 */
object CampusRunNotifier {

    private const val TAG = "IDUT_RUN"

    const val NOTI_ID = 20002

    /** 渠道 id 带版本号：渠道创建后 importance 不可改，改参数必须换 id */
    private const val CHANNEL_ID = "campus_run_v2"

    private const val BRAND_BLUE = 0xFF0A63D6.toInt()
    /** 进度条用品牌蓝，与 App 全局强调色一致 */
    private const val BRAND_GREEN = 0xFF0A63D6.toInt()

    const val ACTION_STOP = "com.dlut.idut.action.CAMPUS_RUN_STOP"
    const val ACTION_REFRESH = "com.dlut.idut.action.CAMPUS_RUN_REFRESH"

    // ─────────────────────────── 对外 ───────────────────────────

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "校园跑实时状态",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "跑步期间显示距离与打卡倒计时"
                setShowBadge(false)
                setSound(null, null)
                enableVibration(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
        )
        Log.i(TAG, "已创建渠道 $CHANNEL_ID")
    }

    /** 前台服务启动瞬间的占位（必须同渠道，避免闪一下掉级） */
    fun buildPlaceholder(context: Context): Notification =
        base(context)
            .setContentTitle("校园跑")
            .setContentText("正在读取状态…")
            .build()

    /**
     * 待起跑状态
     *
     * ★ 必须区分两种情况，它们含义完全不同：
     *
     *   · 未起跑：平台没有任何这一场跑步记录 —— 操场机器还没检测到你
     *             → 标题「未起跑」，缩略「未起跑」
     *
     *   · 0 米  ：平台已经有记录、计时在走（你已经上跑道了），只是还没跑出距离
     *             → 标题「0 米 · 计时中」，缩略「0米」
     *
     *   判据：snapshot.isRunning（平台下发了 running_countdown_time）
     */
    fun buildIdle(context: Context, s: CampusRunSnapshot?): Notification {
        val startedButZero = s != null &&
                s.isRunning &&
                s.distanceMeters <= 0

        val title = if (startedButZero) "0 米 · 计时中" else "未起跑"
        val shortText = if (startedButZero) "0米" else "未起跑"

        val cd = s?.countdownSeconds?.takeIf { it > 0 }

        val body = buildString {
            if (startedButZero) {
                // 倒计时交给右侧 chronometer，正文只说事，不写秒数
                append("已检测到起跑  ·  距下个打卡点")
            } else {
                // 不写「目标 3000 米」——空轨道已经表达了目标，重复反而啰嗦
                append("操场起跑后自动开始计里程")
            }
        }

        val b = base(context)
            .setContentTitle(title)
            // 正文只写一次：contentText 与 subText 同时写会显示两遍
            .setSubText(body)
            .setShortCriticalText(shortText)

        // 0 米状态：倒计时交给系统 chronometer，秒级自走
        //   未起跑（还没上跑道）没有倒计时可言，不设 when
        if (startedButZero && cd != null) {
            b.setWhen(System.currentTimeMillis() + cd * 1000L)
                .setUsesChronometer(true)
                .setChronometerCountDown(true)
                .setShowWhen(true)
        } else {
            b.setShowWhen(false)
        }

        // 未起跑也画一条空轨道：进度 0，提示「目标 3000 米」还剩多少
        //   setStyledByProgress(true) + progress=0 → 整条都是空轨道，无填充
        if (Build.VERSION.SDK_INT >= 36) {
            runCatching {
                val goal = s?.goalMeters?.coerceAtLeast(1)
                if (goal != null) {
                    val style = Notification.ProgressStyle()
                        .setStyledByProgress(true)
                        .setProgress(0)
                        .setProgressTrackerIcon(
                            Icon.createWithResource(
                                context, com.dlut.idut.R.drawable.ic_tracker_blank
                            )
                        )
                        .addProgressSegment(
                            Notification.ProgressStyle.Segment(1000).setColor(BRAND_GREEN)
                        )
                    b.setStyle(style)
                }
            }
        }

        return b.apply {
                addAction(actionRefresh(context))
                addAction(actionStop(context))
            }
            .build()
    }

    /** 取数失败时的通知（保留错误原因，便于用户判断要不要重连） */
    fun buildIdleError(context: Context, message: String): Notification =
        base(context)
            .setContentTitle("校园跑")
            .setSubText(message)
            .setShortCriticalText("异常")
            .apply {
                addAction(actionRefresh(context))
                addAction(actionStop(context))
            }
            .build()

    fun buildFinished(context: Context, s: CampusRunSnapshot): Notification =
        base(context)
            .setContentTitle(if (s.checkedInToday) "今日已打卡" else "校园跑已结束")
            .setContentText(
                listOfNotNull(
                    "${s.distanceMeters} 米",
                    s.statusLabel.takeIf { it.isNotBlank() }
                ).joinToString(" · ")
            )
            .apply { addAction(actionRefresh(context)) }
            .build()

    /**
     * 跑步中。核心是 chronometer —— 系统自己走秒。
     */
    fun buildActive(context: Context, s: CampusRunSnapshot): Notification {
        val goal = s.goalMeters.coerceAtLeast(1)
        val done = s.distanceMeters.coerceIn(0, goal)
        val remain = (goal - done).coerceAtLeast(0)

        val cd = s.countdownSeconds?.takeIf { it > 0 }
        val limit = s.totalLimitLeftSeconds?.takeIf { it > 0 }

        // 分工：
        //   · 右上角 chronometer → 距下个打卡点，**秒级实时读秒**（系统自走）
        //   · 胶囊                → 同上，锁屏/状态栏也能看到秒
        //   · 正文                → 里程 + 50 分钟剩多少（精确到分钟即可）
        val body = buildString {
            append("还差 ").append(remain).append(" 米")
            if (limit != null) {
                append("  ·  限时剩 ").append(formatMinutes(limit))
            }
        }

        val b = base(context)
            .setContentTitle("已跑 ${s.distanceMeters} 米")
            // 只写 subText，避免与 contentText 重复显示
            .setSubText(body)
            // 胶囊：跑步中显示**里程**（用户最关心跑了多少），不显示时间
            //   倒计时已经在右上角 chronometer 实时走了，胶囊再放时间就重复
            .setShortCriticalText(
                if (s.checkedInToday) "已打卡" else "${s.distanceMeters}米"
            )

        // ★ 关键：系统原生倒计时，auto-tick，不依赖 App 刷新
        if (cd != null && cd > 0) {
            b.setWhen(System.currentTimeMillis() + cd * 1000L)
                .setUsesChronometer(true)
                .setChronometerCountDown(true)
                .setShowWhen(true)
        } else {
            b.setShowWhen(false)
        }

        // 进度条（Android 16+ 才画在流体云里，低版本自动忽略）
        if (Build.VERSION.SDK_INT >= 36) {
            runCatching {
                // 单色绿填充：整条轨道只有一段绿色，
                // 已跑距离由 setProgress 决定填到哪里，右侧留空。
                //
                // setProgress 与 Segment 同单位，getProgressMax() = 各段长度之和，
                // 所以用 1000 分制最直观。
                val doneW = ((done.toLong() * 1000) / goal).toInt().coerceIn(0, 1000)

                val style = Notification.ProgressStyle()
                    .setStyledByProgress(true)
                    .setProgress(doneW)
                    // 透明图标顶掉系统默认的圆点/三角
                    .setProgressTrackerIcon(
                        Icon.createWithResource(context, com.dlut.idut.R.drawable.ic_tracker_blank)
                    )
                    .addProgressSegment(
                        Notification.ProgressStyle.Segment(1000).setColor(BRAND_GREEN)
                    )
                b.setStyle(style)
            }.onFailure {
                b.setProgress(goal, done, false)
            }
        } else {
            b.setProgress(goal, done, false)
        }

        b.addAction(actionRefresh(context))
        b.addAction(actionStop(context))

        return b.build()
    }

    /** 直接把指定快照推到通知栏（心跳快捷刷新用） */
    fun post(context: Context, s: CampusRunSnapshot) {
        ensureChannel(context)
        val n = if (s.isCompleted) buildFinished(context, s)
        else if (s.isRunning) buildActive(context, s)
        else buildIdle(context, s)
        runCatching {
            context.getSystemService(NotificationManager::class.java).notify(NOTI_ID, n)
        }
    }

    fun cancel(context: Context) {
        runCatching {
            context.getSystemService(NotificationManager::class.java).cancel(NOTI_ID)
        }
    }

    // ─────────────────────────── 内部 ───────────────────────────

    private fun base(context: Context): Notification.Builder {
        @Suppress("DEPRECATION")
        return Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(com.dlut.idut.R.drawable.ic_stat_seat)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setColor(BRAND_BLUE)
            .setColorized(false)
            .setContentIntent(openApp(context))
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            // ★ 必须在这里加：buildIdle / buildActive 各自独立构建，
            //   只在 build() 里加 extras 会导致它们缺 PROMOTED_ONGOING，
            //   结果只显示成普通通知卡，进不了流体云。
            .addExtras(
                Bundle().apply { putBoolean("android.requestPromotedOngoing", true) }
            )
    }

    private fun actionRefresh(context: Context): Notification.Action =
        Notification.Action.Builder(
            Icon.createWithResource(context, android.R.drawable.ic_menu_rotate),
            "刷新",
            PendingIntent.getService(
                context,
                301,
                Intent(context, CampusRunMonitor::class.java).setAction(ACTION_REFRESH),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        ).build()

    private fun actionStop(context: Context): Notification.Action =
        Notification.Action.Builder(
            Icon.createWithResource(context, android.R.drawable.ic_menu_close_clear_cancel),
            "停止",
            PendingIntent.getService(
                context,
                302,
                Intent(context, CampusRunMonitor::class.java).setAction(ACTION_STOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        ).build()

    private fun openApp(context: Context): PendingIntent {
        val i = Intent(context, Class.forName("com.dlut.idut.MainActivity")).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("open_route", "campus_run")
        }
        return PendingIntent.getActivity(
            context, 300, i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /** 精确到分钟，如「47分」「1小时02分」—— 50 分钟总时限用 */
    fun formatMinutes(sec: Int): String {
        // 向下取整：剩 42:01 显示「42分」才是真实剩余，
        // 向上取整成「43分」会让人误以为还有余量
        val totalMin = sec.coerceAtLeast(0) / 60
        return if (totalMin >= 60) {
            "%d小时%02d分".format(totalMin / 60, totalMin % 60)
        } else {
            "${totalMin}分"
        }
    }

    /** 胶囊用短格式：5:32 */
    fun formatShort(sec: Int): String {
        val t = sec.coerceAtLeast(0)
        return if (t >= 60) "%d:%02d".format(t / 60, t % 60) else "${t}s"
    }

    /** 04:32 */
    fun formatMmss(sec: Int): String {
        val s = sec.coerceAtLeast(0)
        return "%02d:%02d".format(s / 60, s % 60)
    }
}
