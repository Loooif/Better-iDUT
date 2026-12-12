package com.dlut.idut.data

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * 图书馆座位状态前台服务
 *
 * 【为什么必须是 Service】
 *   ColorOS 的流体云只对「前台服务通知」生效：
 *     系统设置 fluid_seeding_notification 里登记的全是
 *     闹钟 / 录屏 / 录音 / 互传 —— 都由前台服务持有通知。
 *   只靠 NotificationManager.notify() 发的普通常驻通知，
 *   即使结构完全符合 Live Updates 规范，也不会进流体云列表。
 *
 *   所以这里起一个前台服务，在服务里轮询并刷新通知。
 */
class LibrarySeatService : Service() {

    private val scope = CoroutineScope(Dispatchers.IO)
    private var job: Job? = null
    private var foregroundStarted = false
    /** 上一次拉到的预约，用于秒级重绘时不必再请求网络 */
    private var lastOrders: List<LibrarySeatRepo.SeatOrder>? = null
    /** 上次已推送的文案指纹：内容没变就不 notify（避免被系统限流） */
    private var lastNotifiedStamp: String? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val uid = LibrarySeatPoller.userId(this)

        if (uid.isBlank()) {
            Log.i(TAG, "没有 userid，服务不启动")
            shutdown()
            return START_NOT_STICKY
        }

        // ① 立刻以前台服务身份启动，先挂一个占位通知
        //   （Android 12+ 要求 startForeground 必须带通知）
        val placeholder = LibrarySeatNotifier.buildPlaceholder(this)
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(
                LibrarySeatNotifier.NOTI_ID,
                placeholder,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(LibrarySeatNotifier.NOTI_ID, placeholder)
        }

        // ② 挂上心跳闹钟：ColseOS 会冻结/回收前台服务，
        //   实测重启间隔能到 20~50 分钟，期间流体云完全不更新
        LibrarySeatHeartbeat.schedule(this)

        // ③ 开始轮询，每次刷新都走 startForeground
        if (job?.isActive != true) {
            job = scope.launch {
                Log.i(TAG, "前台服务开始轮询 userid=$uid")
                while (isActive) {
                    runCatching {
                        logFile("轮询开始 uid=$uid")
                        LibrarySeatRepo.diagSink = filesDir
                        when (val r = LibrarySeatRepo.fetch(uid)) {
                            is LibrarySeatRepo.Result.Ok -> {
                                lastOrders = r.orders
                                logFile("fetch OK 记录=${r.orders.size}")
                                if (r.orders.isEmpty()) {
                                    shutdown()
                                    return@launch
                                }

                                // ★ 在馆状态只挂 5 分钟：
                                //   刚入馆要找座位，过了这 5 分钟就没价值了，
                                //   挂着反而占流体云位置。
                                val primary = r.orders.firstOrNull { it.needComeBack }
                                    ?: r.orders.firstOrNull { it.needSignIn }
                                    ?: r.orders.firstOrNull()
                                val inHall = primary != null &&
                                        !primary.needComeBack && !primary.needSignIn

                                if (inHall) {
                                    if (InHallTimer.expired(this@LibrarySeatService, primary!!)) {
                                        logFile("在馆已超 5 分钟，收掉通知")
                                        shutdown()
                                        return@launch
                                    }
                                } else {
                                    // 不再是在馆（暂离/待签到）→ 重置计时
                                    InHallTimer.reset(this@LibrarySeatService)
                                }

                                // ★ 用 startForeground 更新通知 → 才会被流体云收录
                                val n = LibrarySeatNotifier.build(
                                    this@LibrarySeatService, r.orders
                                )
                                logFile("build 结果=${n != null}")
                                if (n != null) {
                                    if (!foregroundStarted) {
                                        // 第一次：建立前台服务身份
                                        if (Build.VERSION.SDK_INT >= 34) {
                                            startForeground(
                                                LibrarySeatNotifier.NOTI_ID,
                                                n,
                                                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                                            )
                                        } else {
                                            startForeground(LibrarySeatNotifier.NOTI_ID, n)
                                        }
                                        foregroundStarted = true
                                        logFile("startForeground 首次设置")
                                    } else {
                                        // 后续：用 notify 刷新内容
                                        //   startForeground 重复调用不会更新内容，
                                        //   但 notify 同一 ID 会保留 FOREGROUND_SERVICE 标记
                                        getSystemService(android.app.NotificationManager::class.java)
                                            .notify(LibrarySeatNotifier.NOTI_ID, n)
                                    }
                                } else {
                                    // 没有可展示的记录 → 收工，不要留占位通知
                                    Log.i(TAG, "无可展示记录，停止服务")
                                    shutdown()
                                    return@launch
                                }
                            }
                            is LibrarySeatRepo.Result.NeedUserId -> {
                                Log.w(TAG, "userid 失效")
                                shutdown()
                                return@launch
                            }
                            is LibrarySeatRepo.Result.Error -> {
                                logFile("fetch ERROR: ${r.message}")
                                Log.w(TAG, "拉取失败: ${r.message}")
                            }
                        }
                    }.onFailure { Log.e(TAG, "异常: ${it.message}") }

                    // 倒计时已交给系统 chronometer（SystemUI 每秒自己走），
                    // 服务这里不再需要秒级重绘 —— 只按间隔重新取数。
                    //   原来每秒 notify 的做法有两个问题：
                    //     ① 进程被冻结秒数就停住（用户看到的"停顿不更新"）
                    //     ② 每秒推同一 ID 会被系统限流，反而更慢
                    delay(NETWORK_INTERVAL_MS)
                }
            }
        }

        return START_STICKY
    }

    /**
     * 正确停止：必须显式移除前台通知
     *
     * 坑：stopSelf() 只停服务，前台通知会残留成普通通知继续挂在那里。
     *     Android 要求先 stopForeground(STOP_FOREGROUND_REMOVE) 才能真正撤掉。
     */
    private fun shutdown() {
        logFile("shutdown：移除通知并停止服务")
        // 别再让心跳把服务拉回来了
        LibrarySeatHeartbeat.cancel(this)
        runCatching {
            if (Build.VERSION.SDK_INT >= 24) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
        }
        // 双保险：直接 cancel 同一 ID
        LibrarySeatNotifier.cancel(this)
        stopSelf()
    }

    /** 诊断日志写文件（logcat 在本机被限制，改用文件更可靠） */
    private fun logFile(msg: String) {
        runCatching {
            val f = java.io.File(filesDir, "seat_svc.log")
            f.appendText("${java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.CHINA).format(java.util.Date())} $msg\n")
            // 保留最近 100 行
            val lines = f.readLines()
            if (lines.size > 100) f.writeText(lines.takeLast(100).joinToString("\n") + "\n")
        }
    }

    override fun onDestroy() {
        job?.cancel()
        super.onDestroy()
        Log.i(TAG, "前台服务停止")
    }

    companion object {
        private const val TAG = "IDUT_SEAT_SVC"
        /** 两次网络请求之间的秒级重绘次数（60 = 每分钟请求一次，每秒重绘一次） */
        /** 两次网络请求的间隔：30 秒（原来是 60 秒，平台状态变化要等太久） */
        private const val NETWORK_INTERVAL_MS = 30_000L

        /** 通知 extras 里的文案指纹 key，与 LibrarySeatNotifier 约定 */
        const val KEY_TEXT_STAMP = "idut_text_stamp"

        /** 启动服务（有 userid 时才真正启动） */
        fun start(context: Context) {
            if (LibrarySeatPoller.userId(context).isBlank()) {
                Log.i(TAG, "无 userid，跳过")
                return
            }
            runCatching {
                val i = Intent(context, LibrarySeatService::class.java)
                if (Build.VERSION.SDK_INT >= 26) {
                    context.startForegroundService(i)
                } else {
                    context.startService(i)
                }
            }.onFailure { Log.w(TAG, "启动失败: ${it.message}") }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, LibrarySeatService::class.java)) }
        }
    }
}
