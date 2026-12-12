package com.dlut.idut.data

import android.content.Context
import android.util.Log

/**
 * 图书馆座位状态调度入口
 *
 * 【职责边界】
 *   本类只负责「决定要不要启动」，不自己发通知。
 *   通知一律由 [LibrarySeatService] 以 startForeground 方式更新，
 *   因为 ColorOS 的流体云只认前台服务持有的通知。
 *
 *   曾经踩过的坑：这里用 nm.notify() 刷新同一个通知 ID，
 *   会把前台服务的通知顶成普通通知，流体云立刻消失。
 */
object LibrarySeatPoller {

    private const val TAG = "IDUT_SEAT_POLL"
    private const val PREFS = "lib_seat"
    private const val KEY_UID = "userid"

    /** 已缓存的 userid（打开过图书馆页面后才有） */
    fun userId(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_UID, "")
            ?.takeIf { it.isNotBlank() && it != "-1" } ?: ""

    /** 开始监测（有 userid 才真正启动服务） */
    fun start(context: Context) {
        val uid = userId(context)
        if (uid.isBlank()) {
            Log.i(TAG, "尚无 userid，跳过（需先打开一次图书馆）")
            return
        }
        LibrarySeatService.start(context)
    }

    /** 停止监测 */
    fun stop(context: Context) {
        LibrarySeatService.stop(context)
        LibrarySeatNotifier.cancel(context)
    }

    /** 清掉缓存的 userid 并停止 */
    fun clearUserId(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().remove(KEY_UID).remove("diag").apply()
        stop(context)
    }
}
