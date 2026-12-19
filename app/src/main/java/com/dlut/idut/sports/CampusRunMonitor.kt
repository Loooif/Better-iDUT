package com.dlut.idut.sports

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * 校园跑后台监控
 *
 * ─────────── 为什么要是前台服务 ───────────
 *   ColorOS 流体云只收录「前台服务持有的通知」。普通 notify() 发的
 *   常驻通知即使带 PROMOTED_ONGOING 也进不了流体云列表。
 *
 * ─────────── 刷新策略 ───────────
 *   · 跑步中：每 5 秒拉一次接口 → 校正 chronometer 截止时刻 + 更新距离
 *   · 未起跑：每 60 秒一次即可（省电、也不容易被限流）
 *   · 通知里的倒计时交给系统 chronometer，**不靠服务每秒刷新**
 *   · 通知栏「刷新」按钮 → 立刻补一次（过打卡点后可手动触发）
 *
 * ─────────── 防冻结 ───────────
 *   · 跑步中持有 PARTIAL_WAKE_LOCK
 *   · 60 秒一次心跳闹钟（CampusRunHeartbeat），进程被冻结也能顶一次
 *   · 从最近任务划掉 → 2 秒后闹钟拉起服务
 */
class CampusRunMonitor : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var loopJob: Job? = null
    private var startedAt = 0L
    private var lastWasRunning = false
    /** 最后一次确认「正在跑」的时刻，用于失败超时兜底 */
    private var lastRunningAt = 0L
    /** 首次观测到「未起跑」的时刻；0 表示当前不是未起跑 */
    private var idleSinceAt = 0L

    /** 打卡点倒计时：上次校准时的剩余秒数 */
    private var cdSeconds: Int? = null
    /** 打卡点倒计时：上次校准的时刻（elapsedRealtime） */
    private var cdCalibratedAt = 0L
    private var foregroundStarted = false
    private var wakeLock: PowerManager.WakeLock? = null
    private var heartbeatArmed = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startedAt = SystemClock.elapsedRealtime()
        CampusRunNotifier.ensureChannel(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            CampusRunNotifier.ACTION_STOP -> {
                Log.i(TAG, "收到「停止」")
                shutdown()
                return START_NOT_STICKY
            }

            CampusRunNotifier.ACTION_REFRESH -> {
                Log.i(TAG, "收到「刷新」，重开轮询")
                restartLoop()
                return START_STICKY
            }
        }

        if (SportsSessionStore.get(this) == null) {
            Log.i(TAG, "未连接体育平台，服务不启动")
            shutdown()
            return START_NOT_STICKY
        }

        // 首次必须 startForeground，否则会被系统判定为后台服务而杀掉
        if (!foregroundStarted) {
            startAsForeground(CampusRunNotifier.buildPlaceholder(this))
        }
        if (loopJob?.isActive != true) {
            startLoop()
        }
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // 从最近任务划掉时系统可能顺手清掉服务，排个闹钟拉回来
        if (SportsSessionStore.isMonitoring(this)) {
            CampusRunHeartbeat.scheduleRestart(this)
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        loopJob?.cancel()
        releaseWakeLock()
        runCatching { scope.cancel() }
        runCatching {
            if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE)
            else @Suppress("DEPRECATION") stopForeground(true)
        }
        super.onDestroy()
    }

    // ─────────────────────────── 轮询 ───────────────────────────

    private fun startLoop() {
        loopJob = scope.launch { pollLoop() }
    }

    private fun restartLoop() {
        loopJob?.cancel()
        startLoop()
    }

    private suspend fun pollLoop() {
        while (currentCoroutineContext().isActive) {
            // var：打卡点倒计时需要本地续走（平台漏发时自己往下减）
            var snapshot = try {
                SportsRepository.load(this)
            } catch (e: Exception) {
                // ★ 起跑后如果一直取不到数（断网、走出校园网、平台挂了），
                //   原来的 continue 会跳过所有停止判断，通知就永久挂着关不掉。
                //   这里加一个「最后一次见到跑步中」的超时兜底。
                if (lastWasRunning &&
                    SystemClock.elapsedRealtime() - lastRunningAt > FAIL_AFTER_RUN_MS
                ) {
                    Log.i(TAG, "起跑后连续取数失败超时，自动停止监测")
                    updateForeground(CampusRunNotifier.buildIdle(this, null))
                    delay(3_000)
                    shutdown()
                    return
                }
                if (!handleFailure(e)) return
                continue
            }

            if (snapshot.isRunning) {
                // ── 打卡点倒计时的本地续走 ──
                //
                //   平台可能不下发 running_countdown_time（或偶尔漏发）。
                //   这时不能干等，本地自己往下走，下次刷新再校准：
                //
                //     · 平台给了 → 以平台值重置本地剩余秒数（校准）
                //     · 平台没给 → 用上次校准值减去已过时间，继续倒数
                //   这样即使平台断流，画面也不会卡住或跳变。
                val nowElapsed = SystemClock.elapsedRealtime()
                val platformCd = snapshot.countdownSeconds?.takeIf { it > 0 }
                val localCd = when {
                    // ★ 平台给的 running_countdown_time 不是「剩余秒数」，
                    //   而是「距下个打卡点的倒计时起点值」—— 在同一打卡点内它**不会变**。
                    //   之前每次都拿它当剩余秒数 → 每 5 秒就把 when 往后推 5 秒，
                    //   系统 chronometer 的截止时刻永远不动 → 锁屏流体云看起来「冻住」。
                    //
                    //   正确做法：把平台值当「锚点」记下，之后按已过时间递减。
                    //   一旦平台给了**不同的**值（过期打卡），才重新锚定。
                    platformCd != null -> {
                        val anchor = cdSeconds
                        val passed = if (anchor != null && cdCalibratedAt > 0L)
                            ((nowElapsed - cdCalibratedAt) / 1000L).toInt() else 0

                        if (anchor == null || cdCalibratedAt == 0L) {
                            // 首次见到：直接以平台值作锚点
                            cdCalibratedAt = nowElapsed
                            cdSeconds = platformCd
                            platformCd
                        } else if (kotlin.math.abs(platformCd - anchor) > DRIFT_TOLERANCE_SECONDS) {
                            // 平台值跳变（换了打卡点 / 重新起跑）→ 重锚
                            cdCalibratedAt = nowElapsed
                            cdSeconds = platformCd
                            platformCd
                        } else {
                            // 同一打卡点：按已过时间递减。
                            // 平台偶尔有 1-2 秒的抖动，不能因此重置锚点，否则永远不走。
                            (platformCd - passed).coerceAtLeast(0)
                        }
                    }
                    else -> {
                        // 平台毛没给：用上次校准值继续走
                        val base = cdSeconds
                        val calibratedAt = cdCalibratedAt
                        if (base != null && calibratedAt > 0L) {
                            val passed = ((nowElapsed - calibratedAt) / 1000L).toInt()
                            (base - passed).coerceAtLeast(0)
                        } else {
                            null
                        }
                    }
                }
                if (localCd != null && localCd != snapshot.countdownSeconds) {
                    snapshot = snapshot.copy(countdownSeconds = localCd)
                }

                // 起跑锚点：第一次观测到 running 时记下，之后不再重置
                CampusRunSession.markStarted(this, snapshot.period)
                // ⚠️ 不再用里程校准时间：
                //   里程在打卡点会重置/分段，progress 一掉 diff 就变大，
                //   锚点被往回拉 → 50 分钟越走越多（甚至超过 50）。
                //   速度本来就不均匀，也不该拿里程去推时间。
                //   总时限只信本地锚点。

                // 总时限剩余用本地锚点算，不用平台字段
                snapshot = snapshot.copy(
                    totalLimitLeftSeconds = CampusRunSession.limitLeftSeconds(this)
                )

                lastWasRunning = true
                lastRunningAt = SystemClock.elapsedRealtime()
                idleSinceAt = 0L   // 起跑了，不再算「未起跑」时长
                keepCpuAwake()
                armHeartbeat()
                updateForeground(CampusRunNotifier.buildActive(this, snapshot))
                // ★ 10 秒一次：只需要校正 chronometer 截止时刻和距离，
                //   秒级跳动由系统 chronometer 负责，不占用我们的轮询
                delay(ACTIVE_INTERVAL_MS)
            } else {
                // ★ 不要在 idle 时释放 WakeLock / 心跳：
                //   ColorOS 的 osense 在 App 切到后台约 3 秒后就会 shrink 冻结进程，
                //   而轮询间隔是 5 秒 —— 等下一轮想再拿锁时进程已经停了。
                //   所以只要服务还在监测，就一直持有才行。

                // ★ 判定「本次跑完了」必须同时满足：
                //     ① 本次会话里确实起跑过（lastWasRunning）
                //     ② 已经不在跑
                //     ③ 走到目标距离，或平台明确标记完成
                //   只看 isCompleted 会误判 —— 早上跑完的记录下午也满足 completed，
                //   一开监测就立刻 30 秒自停。
                val reachedGoal = snapshot.goalMeters > 0 &&
                        snapshot.distanceMeters >= snapshot.goalMeters
                val reallyFinished = lastWasRunning &&
                        (snapshot.isCompleted || reachedGoal)

                if (reallyFinished) {
                    // 跑完：通知换成结果，展示 30 秒后自动收掉，
                    // 避免流体云一直挂着又关不掉。
                    Log.i(TAG, "本次已完成，30 秒后自动停止监测")
                    CampusRunSession.clear(this)
                    updateForeground(CampusRunNotifier.buildFinished(this, snapshot))
                    SportsSessionStore.setMonitoring(this, false)
                    delay(FINISHED_LINGER_MS)
                    shutdown()
                    return
                }

                // ── 已打卡 / 不在时段 → 立即收掉，不再挂流体云 ──
                if (snapshot.checkedInToday) {
                    Log.i(TAG, "今日已打卡，停止监测")
                    updateForeground(CampusRunNotifier.buildFinished(this, snapshot))
                    SportsSessionStore.setMonitoring(this, false)
                    delay(FINISHED_LINGER_MS)
                    shutdown()
                    return
                }

                // ── 未起跑超过 5 分钟 → 自动收掉 ──
                //
                //   打开校园跑页会默认开启监测并显示「未起跑」，
                //   但如果用户只是在看，5 分钟内没真去跑，这个提醒就没意义了。
                if (!snapshot.isRunning && idleSinceAt == 0L) {
                    idleSinceAt = SystemClock.elapsedRealtime()
                }
                if (!snapshot.isRunning &&
                    idleSinceAt > 0L &&
                    SystemClock.elapsedRealtime() - idleSinceAt > IDLE_LINGER_MS
                ) {
                    Log.i(TAG, "未起跑超过 5 分钟，停止监测")
                    updateForeground(CampusRunNotifier.buildIdle(this, snapshot))
                    delay(2_000)
                    SportsSessionStore.setMonitoring(this, false)
                    shutdown()
                    return
                }

                // ★ 未起跑也要防冻结：ColorOS 的 osense 一进后台就把进程 shrink 掉，
                //   没有 WakeLock / 心跳的 idle 分支会直接冻死（实测 H7 上约 3 秒后冻结）。
                keepCpuAwake()
                armHeartbeat()
                updateForeground(CampusRunNotifier.buildIdle(this, snapshot))
                delay(IDLE_INTERVAL_MS)
            }

            // 兜底：监测最长 4 小时，防止忘记停止
            if (SystemClock.elapsedRealtime() - startedAt > MAX_MONITOR_MS) {
                Log.i(TAG, "超过 4 小时，自动结束监测")
                updateForeground(CampusRunNotifier.buildIdle(this, null))
                delay(2_000)
                shutdown()
                return
            }
        }
    }

    /**
     * @return true 继续轮询，false 结束服务
     */
    private suspend fun handleFailure(error: Exception): Boolean {
        val message = when (error) {
            is SportsSessionMissingException -> "需要先登录体育平台"
            is SportsAuthExpiredException -> "登录已过期，请重新连接体育平台"
            else -> "暂时无法获取状态"
        }
        Log.w(TAG, "取数失败: $message (${error.message})")
        updateForeground(CampusRunNotifier.buildIdleError(this, message))

        val fatal = error is SportsSessionMissingException ||
                (error is SportsAuthExpiredException && error.strong)
        if (fatal) {
            SportsSessionStore.setMonitoring(this, false)
            delay(3_000)
            shutdown()
            return false
        }
        // 网络类错误：不要停止监测，1 分钟后重试（跑步中断网很常见）
        delay(FAILURE_RETRY_MS)
        return true
    }

    // ─────────────────────────── 唤醒 / 心跳 ───────────────────────────

    private fun keepCpuAwake() {
        if (wakeLock?.isHeld == true) return
        val power = getSystemService(PowerManager::class.java) ?: return
        runCatching {
            wakeLock = power.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK, "iDUT:CampusRun"
            ).apply {
                setReferenceCounted(false)
                acquire(MAX_MONITOR_MS + 60_000L)
            }
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
        wakeLock = null
    }

    private fun armHeartbeat() {
        if (heartbeatArmed) return
        heartbeatArmed = true
        CampusRunHeartbeat.schedule(this)
    }

    private fun disarmHeartbeat() {
        if (!heartbeatArmed) return
        heartbeatArmed = false
        CampusRunHeartbeat.cancelHeartbeat(this)
    }

    // ─────────────────────────── 通知 ───────────────────────────

    private fun startAsForeground(n: android.app.Notification) {
        if (Build.VERSION.SDK_INT >= 29) {
            ServiceCompat.startForeground(
                this, CampusRunNotifier.NOTI_ID, n,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(CampusRunNotifier.NOTI_ID, n)
        }
        foregroundStarted = true
    }

    /** 首次用 startForeground 建立身份，之后用 notify 刷新内容 */
    private fun updateForeground(n: android.app.Notification) {
        if (!foregroundStarted) {
            startAsForeground(n)
        } else {
            runCatching {
                getSystemService(android.app.NotificationManager::class.java)
                    .notify(CampusRunNotifier.NOTI_ID, n)
            }.onFailure {
                Log.w(TAG, "notify 失败: ${it.message}")
            }
        }
    }

    private fun shutdown() {
        SportsSessionStore.setMonitoring(this, false)
        // 监测结束 → 锚点一起清掉，下次跑步从零开始
        CampusRunSession.clear(this)
        loopJob?.cancel()
        releaseWakeLock()
        disarmHeartbeat()
        CampusRunHeartbeat.cancelAll(this)
        runCatching {
            if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE)
            else @Suppress("DEPRECATION") stopForeground(true)
        }
        runCatching { CampusRunNotifier.cancel(this) }
        stopSelf()
    }

    companion object {
        private const val TAG = "IDUT_RUN"

        /** 跑步中：5 秒校正一次（越小越跟得上平台里程，代价是流量/耗电） */
        private const val ACTIVE_INTERVAL_MS = 5_000L

        /** 平台倒计时抖动容忍度：超过这个差值才认为是新打卡点 */
        private const val DRIFT_TOLERANCE_SECONDS = 3
        /** 未起跑：5 秒一次（用户要求与跑步中同频，起跑能立刻被发现） */
        private const val IDLE_INTERVAL_MS = 5_000L
        /** 刚跑完先展示 30 秒结果 */
        private const val FINISHED_LINGER_MS = 30_000L
        /** 网络失败后 1 分钟重试 */
        private const val FAILURE_RETRY_MS = 60_000L
        /** 未起跑多久自动收掉流体云 */
        private const val IDLE_LINGER_MS = 5 * 60 * 1000L
        /** 起跑后连续失败多久自动收掉（防止通知永远关不掉） */
        private const val FAIL_AFTER_RUN_MS = 5 * 60 * 1000L
        /** 最长监测 4 小时 */
        private const val MAX_MONITOR_MS = 4 * 60 * 60 * 1000L

        fun start(context: Context) {
            if (SportsSessionStore.get(context) == null) return
            runCatching {
                ContextCompat.startForegroundService(
                    context, Intent(context, CampusRunMonitor::class.java)
                )
            }.onFailure { Log.w(TAG, "启动失败: ${it.message}") }
        }

        /** 立刻刷新一次（不重置监测状态） */
        fun refresh(context: Context) {
            runCatching {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, CampusRunMonitor::class.java)
                        .setAction(CampusRunNotifier.ACTION_REFRESH)
                )
            }.onFailure { Log.w(TAG, "刷新失败: ${it.message}") }
        }

        fun stop(context: Context) {
            CampusRunHeartbeat.cancelAll(context)
            runCatching {
                context.stopService(Intent(context, CampusRunMonitor::class.java))
            }
        }
    }
}
