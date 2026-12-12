package com.dlut.idut.data

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat

/**
 * 新版本通知
 *
 * 点通知直接打开 Release 下载页，用系统浏览器接管 ——
 * 没有安装权限，只能引导用户手动点安装。
 */
object UpdateNotifier {

    private const val TAG = "IDUT_UPDATE"

    private const val CHANNEL_ID = "app_update_v1"
    private const val NOTI_ID = 30001

    const val ACTION_DISMISS = "com.dlut.idut.action.UPDATE_DISMISS"

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return

        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "版本更新",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "有新版本时提醒"
                setShowBadge(true)
                // 更新提示值得响一下，但不要震动打扰
                enableVibration(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
        )
    }

    /** 发一条「发现新版本」通知 */
    fun notify(context: Context, info: UpdateChecker.UpdateInfo) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        ensureChannel(context)

        val open = PendingIntent.getActivity(
            context,
            0,
            Intent(Intent.ACTION_VIEW, Uri.parse(info.downloadUrl))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val dismiss = PendingIntent.getBroadcast(
            context,
            1,
            Intent(context, UpdateDismissReceiver::class.java)
                .setAction(ACTION_DISMISS)
                .putExtra("tag", info.tagName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("发现新版本 ${info.tagName}")
            .setContentText("点击下载更新")
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText(summarize(info.notes).ifBlank { "点击下载更新" })
            )
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(open)
            .addAction(0, "忽略此版本", dismiss)
            .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()

        runCatching { nm.notify(NOTI_ID, notification) }
            .onFailure { Log.w(TAG, "发更新通知失败: ${it.message}") }
    }

    fun cancel(context: Context) {
        context.getSystemService(NotificationManager::class.java)?.cancel(NOTI_ID)
    }

    /** Release 正文太长，通知里只取前几行 */
    private fun summarize(notes: String): String =
        notes.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .take(3)
            .joinToString("\n")
            .take(180)

    /** 打开 Release 页面；没有浏览器就静默失败 */
    fun openRelease(context: Context, url: String) {
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(url))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }.onFailure { e: Throwable ->
            if (e is ActivityNotFoundException) Log.w(TAG, "没有可用的浏览器")
            else Log.w(TAG, "打开链接失败: ${e.message}")
        }
    }
}

/** 「忽略此版本」按钮的接收器 */
class UpdateDismissReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val tag = intent?.getStringExtra("tag").orEmpty()
        if (tag.isNotBlank()) {
            UpdateChecker.skip(context, tag)
        }
        UpdateNotifier.cancel(context)
    }
}
