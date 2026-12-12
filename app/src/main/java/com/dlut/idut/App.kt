package com.dlut.idut

import android.app.Application
import android.util.Log
import com.dlut.idut.data.SessionRefresher
import com.dlut.idut.data.WhistleSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class App : Application() {

    override fun onCreate() {
        super.onCreate()
        instance = this
        refreshSessionInBackground()
        checkUpdateInBackground()
    }

    /**
     * 启动时检查新版本
     *
     * 24 小时最多查一次，避免触发 GitHub 限流。
     * 有新版就发通知；首页的提示条走另一条路径（读 [latestUpdate]）。
     */
    private fun checkUpdateInBackground() {
        appScope.launch {
            runCatching {
                val info = com.dlut.idut.data.UpdateChecker.check(this@App)
                if (info != null) {
                    latestUpdate.value = info
                    com.dlut.idut.data.UpdateNotifier.notify(this@App, info)
                    Log.i(TAG, "发现新版本 ${info.tagName}")
                }
            }.onFailure {
                Log.w(TAG, "检查更新异常: ${it.message}")
            }
        }
    }

    /**
     * 启动时静默续期一次
     *
     * 为什么在启动时做：用户可能隔了一两天才打开 App，
     * 此时 skey 早就过了半衰期甚至完全过期。如果等到用户点进某个页面才续，
     * 那个页面会先闪一下「未登录」，体验很差。
     *
     * 这里在后台线程跑，不阻塞启动；失败也不打扰用户 ——
     * 真正的兜底在 SessionRefresher.ensure()，会按需重试。
     */
    private fun refreshSessionInBackground() {
        // ★ 不要在这里判断 skey 为空就退出。
        //   skey 丢失正是需要恢复的时候 —— 只要存过账号密码，
        //   SessionRefresher.ensure() 会用凭证自动重登。
        //   之前这里直接 return，导致冷启动时 skey 丢了就彻底没救。
        appScope.launch {
            runCatching {
                val healthy = SessionRefresher.ensure(this@App)
                Log.i(TAG, "启动续期: healthy=$healthy · ${SessionRefresher.health(this@App)}")
            }.onFailure {
                Log.w(TAG, "启动续期异常: ${it.message}")
            }
        }
    }

    companion object {
        private const val TAG = "IDUT_APP"

        lateinit var instance: App
            private set

        /** 发现的新版本，首页据此显示提示条；null 表示已是最新 */
        val latestUpdate = kotlinx.coroutines.flow.MutableStateFlow<
            com.dlut.idut.data.UpdateChecker.UpdateInfo?>(null)

        /** 应用级协程作用域：存活到进程结束，适合一次性后台任务 */
        private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
