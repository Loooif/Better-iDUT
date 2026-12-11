package com.dlut.idut.sports

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 校园跑心跳闹钟
 *
 * ─────────── 为什么需要 ───────────
 *   ColorOS「智能限制后台活动」会把进程整个冻结，前台服务的协程、
 *   网络请求、普通 delay 一起停摆 —— 表现就是「流体云读秒停了，
 *   必须回 App 手动刷新」。
 *
 *   两条防线：
 *     ① WAKE_LOCK：跑步期间持有 PARTIAL_WAKE_LOCK，进程不被休眠
 *     ② 心跳闹钟（setAlarmClock）：系统视其为最高优先级，
 *        必要时退出低功耗模式。收到后直接在广播里发一次请求 + notify，
 *        不依赖「从后台启动前台服务」（Android 12+ 会拒）。
 */
object CampusRunHeartbeat {

    private const val TAG = "IDUT_RUN"

    const val ACTION_HEARTBEAT = "com.dlut.idut.action.CAMPUS_RUN_HEARTBEAT"
    const val ACTION_RESTART = "com.dlut.idut.action.CAMPUS_RUN_RESTART"

    /** 心跳间隔：只用于「防冻结兜底」，不承担正常刷新（正常靠服务的 10 秒轮询） */
    private const val HEARTBEAT_INTERVAL_MS = 60_000L

    private const val REQ_HEARTBEAT = 9101
    private const val REQ_RESTART = 9102
    private const val REQ_SHOW = 9103

    fun schedule(context: Context) {
        scheduleClock(context, HEARTBEAT_INTERVAL_MS)
    }

    /**
     * 闹钟级排队。代价是状态栏会出现一个闹钟图标，
     * 只在「确认为跑步中」时挂上，结束即取消。
     */
    private fun scheduleClock(context: Context, delayMs: Long) {
        val manager = context.getSystemService(AlarmManager::class.java) ?: return
        val triggerAt = System.currentTimeMillis() + delayMs
        val showIntent = PendingIntent.getActivity(
            context,
            REQ_SHOW,
            Intent(context, Class.forName("com.dlut.idut.MainActivity")),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        try {
            manager.setAlarmClock(
                AlarmManager.AlarmClockInfo(triggerAt, showIntent),
                broadcast(context, ACTION_HEARTBEAT, REQ_HEARTBEAT)
            )
        } catch (e: Throwable) {
            Log.w(TAG, "setAlarmClock 失败，退回 allow-while-idle: ${e.message}")
            setAllowWhileIdle(
                context,
                SystemClock.elapsedRealtime() + delayMs,
                ACTION_HEARTBEAT,
                REQ_HEARTBEAT
            )
        }
    }

    fun cancelHeartbeat(context: Context) {
        val manager = context.getSystemService(AlarmManager::class.java) ?: return
        runCatching {
            manager.cancel(broadcast(context, ACTION_HEARTBEAT, REQ_HEARTBEAT))
        }
    }

    fun cancelAll(context: Context) {
        val manager = context.getSystemService(AlarmManager::class.java) ?: return
        runCatching {
            manager.cancel(broadcast(context, ACTION_HEARTBEAT, REQ_HEARTBEAT))
            manager.cancel(broadcast(context, ACTION_RESTART, REQ_RESTART))
        }
    }

    /** 用户从最近任务划掉 App 后，尽快把监测服务拉回来 */
    fun scheduleRestart(context: Context, delayMs: Long = 2_000L) {
        setAllowWhileIdle(
            context,
            SystemClock.elapsedRealtime() + delayMs,
            ACTION_RESTART,
            REQ_RESTART
        )
    }

    private fun setAllowWhileIdle(
        context: Context,
        triggerAt: Long,
        action: String,
        requestCode: Int
    ) {
        val manager = context.getSystemService(AlarmManager::class.java) ?: return
        val pending = broadcast(context, action, requestCode)
        try {
            val canExact = Build.VERSION.SDK_INT < 31 || manager.canScheduleExactAlarms()
            if (canExact) {
                manager.setExactAndAllowWhileIdle(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pending
                )
            } else {
                manager.setAndAllowWhileIdle(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pending
                )
            }
        } catch (e: Throwable) {
            runCatching {
                manager.set(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pending)
            }
            Log.w(TAG, "排闹钟失败: ${e.message}")
        }
    }

    private fun broadcast(context: Context, action: String, requestCode: Int): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            requestCode,
            Intent(context, CampusRunHeartbeatReceiver::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
}

/**
 * 心跳接收器
 *
 * 收到心跳后不依赖「拉起前台服务」，而是在广播里直接完成一次
 * 取数 + 发通知。这样即使进程被冻结，通知也能被顶上去。
 */
class CampusRunHeartbeatReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        // 用户关了监测 / 登录态没了 → 清掉所有闹钟
        if (!SportsSessionStore.isMonitoring(context) || SportsSessionStore.get(context) == null) {
            CampusRunHeartbeat.cancelAll(context)
            return
        }
        if (action == CampusRunHeartbeat.ACTION_HEARTBEAT) {
            // 先把下一拍排上，避免这次刷新耗时/失败把链条断掉
            CampusRunHeartbeat.schedule(context)
        }

        val pending = goAsync()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope.launch {
            var lock: PowerManager.WakeLock? = null
            try {
                lock = holdCpu(context)
                CampusRunQuickRefresh.refresh(context)
            } catch (e: Throwable) {
                Log.w("IDUT_RUN", "心跳刷新失败: ${e.message}")
            } finally {
                runCatching { lock?.let { if (it.isHeld) it.release() } }
                pending.finish()
            }
        }

        // 顺便尝试把前台服务拉起来（能起来就恢复 10 秒轮询）
        runCatching { CampusRunMonitor.start(context) }
    }

    private fun holdCpu(context: Context): PowerManager.WakeLock? = try {
        context.getSystemService(PowerManager::class.java)
            ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "iDUT:CampusRunHeartbeat")
            ?.apply {
                setReferenceCounted(false)
                acquire(25_000L)
            }
    } catch (_: Throwable) {
        null
    }
}

/** 不经过前台服务的一条快捷刷新路径 */
object CampusRunQuickRefresh {

    suspend fun refresh(context: Context) {
        val snapshot = runCatching { SportsRepository.load(context) }.getOrNull() ?: return
        // 只有在跑的时候才抢更新；空闲交给服务的 60 秒轮询
        if (!snapshot.isRunning) return
        CampusRunNotifier.post(context, snapshot)
    }
}
