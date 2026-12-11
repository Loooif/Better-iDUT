package com.dlut.idut.data

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.launch

/**
 * 图书馆座位监测心跳
 *
 * ─────────── 为什么需要 ───────────
 *   实测 seat_svc.log：服务会「轮询开始 → 被系统杀掉 → 隔二三十分钟才重启」。
 *   重启间隔就是用户看到的「流体云不更新」。
 *
 *   ColorOS 在「智能限制后台活动」下会冻结甚至回收前台服务，
 *   协程和普通 delay 一起停摆。校园跑那边用同一套方案解决过：
 *     ① 每次数据有变化才刷新（不 limit 也算轻）
 *     ② 用 setAlarmClock 排心跳，被冻结也能顶一次刷新
 *     ③ 心跳在广播里直接取数 + notify，不依赖「后台启动前台服务」
 */
object LibrarySeatHeartbeat {

    private const val TAG = "IDUT_SEAT_POLL"

    const val ACTION_TICK = "com.dlut.idut.action.LIB_SEAT_TICK"
    private const val REQ_TICK = 9201
    private const val REQ_SHOW = 9202

    /** 心跳间隔：比服务内的 60 秒轮询稀疏，只作保底 */
    private const val INTERVAL_MS = 5 * 60 * 1000L

    fun schedule(context: Context) {
        val manager = context.getSystemService(AlarmManager::class.java) ?: return
        val showIntent = PendingIntent.getActivity(
            context, REQ_SHOW,
            Intent(context, Class.forName("com.dlut.idut.MainActivity")),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        runCatching {
            manager.setAlarmClock(
                AlarmManager.AlarmClockInfo(System.currentTimeMillis() + INTERVAL_MS, showIntent),
                broadcast(context)
            )
        }.onFailure { e ->
            Log.w(TAG, "setAlarmClock 失败，退回 allow-while-idle: ${e.message}")
            runCatching {
                manager.setAndAllowWhileIdle(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    SystemClock.elapsedRealtime() + INTERVAL_MS,
                    broadcast(context)
                )
            }
        }
    }

    fun cancel(context: Context) {
        runCatching {
            context.getSystemService(AlarmManager::class.java)?.cancel(broadcast(context))
        }
    }

    private fun broadcast(context: Context): PendingIntent =
        PendingIntent.getBroadcast(
            context, REQ_TICK,
            Intent(context, LibrarySeatHeartbeatReceiver::class.java)
                .setAction(ACTION_TICK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
}

class LibrarySeatHeartbeatReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != LibrarySeatHeartbeat.ACTION_TICK) return

        // 监测已被关掉 → 清空所有闹钟
        val uid = LibrarySeatPoller.userId(context)
        if (uid.isBlank()) {
            LibrarySeatHeartbeat.cancel(context)
            return
        }

        // 先排下一拍，避免本次失败把链条断掉
        LibrarySeatHeartbeat.schedule(context)

        val pending = goAsync()
        val scope = kotlinx.coroutines.CoroutineScope(
            kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO
        )
        kotlinx.coroutines.CoroutineScope(scope.coroutineContext).launch {
            var lock: PowerManager.WakeLock? = null
            try {
                lock = runCatching {
                    context.getSystemService(PowerManager::class.java)
                        ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "iDUT:SeatHeartbeat")
                        ?.apply { setReferenceCounted(false); acquire(25_000L) }
                }.getOrNull()

                when (val r = LibrarySeatRepo.fetch(uid)) {
                    is LibrarySeatRepo.Result.Ok -> {
                        // 在馆状态超 5 分钟就不再挂通知（心跳不能绕过这条规则）
                        val primary = r.orders.firstOrNull { it.needComeBack }
                            ?: r.orders.firstOrNull { it.needSignIn }
                            ?: r.orders.firstOrNull()
                        val inHall = primary != null &&
                                !primary.needComeBack && !primary.needSignIn
                        if (inHall && InHallTimer.expired(context, primary!!)) {
                            LibrarySeatNotifier.cancel(context)
                            return@launch
                        }
                        if (!inHall) InHallTimer.reset(context)

                        LibrarySeatNotifier.build(context, r.orders)?.let { n ->
                            runCatching {
                                context.getSystemService(android.app.NotificationManager::class.java)
                                    .notify(LibrarySeatNotifier.NOTI_ID, n)
                            }
                        } ?: run {
                            // 记录没了 → 通知本来就该消失
                            LibrarySeatNotifier.cancel(context)
                        }
                        // 服务如果还活着，这一发只是补一次；如果被杀了，顺手拉起来
                        runCatching { LibrarySeatService.start(context) }
                    }

                    is LibrarySeatRepo.Result.NeedUserId -> {
                        LibrarySeatHeartbeat.cancel(context)
                    }

                    is LibrarySeatRepo.Result.Error -> {
                        Log.w("IDUT_SEAT_POLL", "心跳取数失败: ${r.message}")
                    }
                }
            } catch (e: Throwable) {
                Log.w("IDUT_SEAT_POLL", "心跳异常: ${e.message}")
            } finally {
                runCatching { lock?.let { if (it.isHeld) it.release() } }
                pending.finish()
            }
        }
    }
}
