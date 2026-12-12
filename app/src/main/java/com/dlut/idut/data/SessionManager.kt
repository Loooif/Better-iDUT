package com.dlut.idut.data

import android.content.Context
import android.webkit.CookieManager

/**
 * 登录态管理
 *
 * 核心原理：Android 的 CookieManager 是全局单例，所有 WebView 共享一份 Cookie。
 * 只要不去人为隔离域，登录过一次，所有 *.dlut.edu.cn 子域都能拿到登录态。
 *
 * 【最重要的一行】flush() —— 不调用它，App 被杀掉后登录态就丢了。
 */
object SessionManager {

    private const val PREFS = "session_prefs"
    private const val KEY_LOGGED = "logged_in"
    private const val KEY_COOKIE_SNAPSHOT = "cookie_snapshot"

    private const val COOKIE_URL = "https://dlut.edu.cn"

    fun isLoggedIn(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(KEY_LOGGED, false)) return false
        // 二次校验：Cookie 里还有没有登录票据
        val cookie = CookieManager.getInstance().getCookie(COOKIE_URL)
        return !cookie.isNullOrBlank()
    }

    fun markLoggedIn(context: Context, cookieSnapshot: String?) {
        CookieManager.getInstance().flush()
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_LOGGED, true)
            .putString(KEY_COOKIE_SNAPSHOT, cookieSnapshot ?: "")
            .apply()
    }

    fun logout(context: Context) {
        CookieManager.getInstance().removeAllCookies(null)
        CookieManager.getInstance().flush()
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().clear().apply()
    }

    /** 拿到某个域下的 Cookie 串，给 OkHttp 复用 */
    fun cookieFor(url: String): String =
        CookieManager.getInstance().getCookie(url) ?: ""

    /** 把 cookie 同步给 WebView（OkHttp 请求拿到新 cookie 后回写） */
    fun syncToWebView(url: String, cookie: String) {
        CookieManager.getInstance().setCookie(url, cookie)
        CookieManager.getInstance().flush()
    }

    fun flush() = CookieManager.getInstance().flush()
}
