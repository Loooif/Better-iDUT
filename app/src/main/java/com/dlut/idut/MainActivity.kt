package com.dlut.idut

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import com.dlut.idut.data.SessionManager
import com.dlut.idut.ui.AccountLoginScreen
import com.dlut.idut.ui.LoginScreen
import com.dlut.idut.ui.MainScreen
import com.dlut.idut.ui.theme.IdutLightColors
import com.dlut.idut.ui.theme.IdutTypography

private val LightColors = IdutLightColors

/**
 * 启动流程（已按需求调整）
 *
 *   默认 → 直接进应用主界面（首页/应用/课表/我的）
 *   需要登录时 → 从「我的」页点「登录」进入 LoginScreen
 *
 * 不再一打开就强制登录。未登录时主界面照常可用，
 * 只是需要数据的地方会提示去登录。
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 状态栏/导航栏「真正全透明」+ 图标色跟随 App 主题
        //
        //   ⚠️ 两个坑：
        //     ① SystemBarStyle.dark() 会加半透明 scrim → 纯黑页面上出现深蓝色带
        //        （这就是之前的"状态栏异常"）。必须用 light(TRANSPARENT, TRANSPARENT)
        //        才是真透明。
        //     ② auto 的图标色按「系统主题」判断，App 内强制浅色/深色时会不匹配。
        //        所以 detectDarkMode 直接读 App 自己是否暗色。
        val appIsDark = (resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        enableEdgeToEdge(
            statusBarStyle = androidx.activity.SystemBarStyle.auto(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT
            ) { appIsDark },
            navigationBarStyle = androidx.activity.SystemBarStyle.auto(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT
            ) { appIsDark }
        )
        // 三键导航栏默认强制加 scrim，关掉才是真透明
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            window.isNavigationBarContrastEnforced = false
        }
        // 显式设置图标深浅，避免跟随系统主题时闪白/闪黑
        androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !appIsDark
            isAppearanceLightNavigationBars = !appIsDark
        }

        // ★ 预热 CookieManager
        //   WebView 的 CookieManager 是延迟初始化的，App 刚启动时 getCookie()
        //   可能返回空（磁盘上的 cookie 还没载入内存）。先触发一次加载，
        //   再把备份的 cookie 写回去，确保后续读取可用。
        runCatching {
            android.webkit.CookieManager.getInstance().setAcceptCookie(true)
            android.webkit.CookieManager.getInstance().getCookie("https://portal.dlut.edu.cn")
            com.dlut.idut.data.CookieKeeper.restore(this)
            android.webkit.CookieManager.getInstance().flush()
            android.util.Log.i(
                "IDUT_AUTH",
                "启动预热完成，token=" + (com.dlut.idut.data.AuthRenewer.readTokenFromCookie()?.length ?: 0)
            )
        }

        setContent {
            com.dlut.idut.ui.theme.IdutTheme {
                Surface(color = MaterialTheme.colorScheme.background) {
                    val ctx = this@MainActivity

                    // 是否已登录（决定各页显示"去登录"还是真实数据）
                    var loggedIn by remember {
                        mutableStateOf(SessionManager.isLoggedIn(ctx))
                    }

                    // 是否正在显示登录页
                                    var showLogin by remember { mutableStateOf(false) }
                    // false=账号登录（默认），true=网页登录
                    var useWebLogin by remember { mutableStateOf(false) }

                    // ★ 启动时静默续期
                    //   注意：只在 token **确实失效**时才续期，并且续期失败
                    //   也不能把已有 token 清掉（否则会出现"已登录但数据为空"）
                    LaunchedEffect(Unit) {
                        // ★ 未登录时先尝试静默恢复
                        //
                        // 之前这里直接 return，等于"关掉 App 就再也不尝试恢复"，
                        // 所以每次重开都要手动登录。实际上有两条恢复路径：
                        //   ① 保存的账号密码 → 重走 CAS
                        //   ② CASTGC 票据（1 年有效）→ OAuth2 换 token
                        // 两者任一成功就恢复登录态，用户完全无感。
                        if (!loggedIn) {
                            val recovered = runCatching {
                                com.dlut.idut.data.AuthRenewer.renew(ctx)
                            }.getOrNull()
                            if (!recovered.isNullOrBlank()) {
                                com.dlut.idut.data.IdutApi.saveToken(ctx, recovered)
                                com.dlut.idut.data.SessionManager.markLoggedIn(ctx, null)
                                com.dlut.idut.data.HomeCache.invalidate()
                                loggedIn = true
                                android.util.Log.i("IDUT_AUTH", "启动静默恢复登录成功")
                            } else {
                                android.util.Log.i("IDUT_AUTH", "无可用凭证，保持未登录")
                            }
                            return@LaunchedEffect
                        }
                        val token = com.dlut.idut.data.IdutApi.getToken(ctx)
                        if (token.isBlank()) {
                            // 没有 token 但 Cookie 可能有 —— 先尝试从 Cookie 取
                            val fromCookie = runCatching {
                                android.webkit.CookieManager.getInstance()
                                    .getCookie("https://portal.dlut.edu.cn") ?: ""
                            }.getOrDefault("")
                                .split(";").map { it.trim() }
                                .firstOrNull { it.startsWith("accessToken=") }
                                ?.substringAfter("accessToken=")
                            if (!fromCookie.isNullOrBlank()) {
                                com.dlut.idut.data.IdutApi.saveToken(ctx, fromCookie)
                                android.util.Log.i("IDUT_AUTH", "启动时从 Cookie 补回 token")
                            }
                            return@LaunchedEffect
                        }
                        if (com.dlut.idut.data.AuthRenewer.needsRenew(token)) {
                            val fresh = com.dlut.idut.data.AuthRenewer.renew(ctx)
                            if (fresh == null) {
                                android.util.Log.w("IDUT_AUTH", "续期失败，保留原 token 继续尝试")
                            }
                        }
                    }

                    if (showLogin) {
                        if (useWebLogin) {
                            LoginScreen(
                                onSuccess = {
                                    loggedIn = true
                                    showLogin = false
                                },
                                onCancel = { showLogin = false; useWebLogin = false }
                            )
                        } else {
                            // 账号登录（可顶掉官方 i大工，功能完整）
                            AccountLoginScreen(
                                onSuccess = {
                                    loggedIn = true
                                    showLogin = false
                                },
                                onUseWebLogin = { useWebLogin = true },
                                onCancel = { showLogin = false }
                            )
                        }
                    } else {
                        MainScreen(
                            loggedIn = loggedIn,
                            onLogout = { loggedIn = false },
                            onRequestLogin = { showLogin = true }
                        )
                    }
                }
            }
        }
    }

    override fun onPause() {
        super.onPause()
        SessionManager.flush()
    }

    override fun onResume() {
        super.onResume()
        // 图书馆座位状态轮询（有 userid 时才会真正启动）
        runCatching { com.dlut.idut.data.LibrarySeatPoller.start(this) }

        // 首次进入时申请通知权限（流体云依赖它）
        ensureNotificationPermission()
    }

    /**
     * 申请通知权限
     *
     * Android 13+ 需要运行时授权，否则通知完全发不出去，
     * ColorOS 的流体云也就无从显示。
     */
    private fun ensureNotificationPermission() {
        if (android.os.Build.VERSION.SDK_INT < 33) return
        val granted = androidx.core.content.ContextCompat.checkSelfPermission(
            this, android.Manifest.permission.POST_NOTIFICATIONS
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (granted) return
        if (notifPermissionAsked) return
        notifPermissionAsked = true

        runCatching {
            androidx.core.app.ActivityCompat.requestPermissions(
                this,
                arrayOf(android.Manifest.permission.POST_NOTIFICATIONS),
                REQ_NOTIFICATION
            )
        }
    }

    private var notifPermissionAsked = false
    private val REQ_NOTIFICATION = 1001
}
