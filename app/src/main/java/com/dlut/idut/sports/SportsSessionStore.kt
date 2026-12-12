package com.dlut.idut.sports

import android.content.Context

/**
 * 体育平台登录态。
 *
 * token 和 userId 由平台页面上的 localStorage 给出；apiBase 记录登录时实际
 * 生效的入口地址（校内直连或 WebVPN 隧道），原生接口只认这个地址。
 */
data class SportsSession(
    val token: String,
    val userId: String,
    val apiBase: String
)

object SportsSessionStore {

    private const val PREF_NAME = "sports_session"

    private const val FIELD_TOKEN = "auth_token"
    private const val FIELD_USER = "auth_user_id"
    private const val FIELD_ORIGIN = "auth_api_origin"
    private const val FIELD_MONITOR = "run_monitor_on"

    private fun store(context: Context) =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    private fun normalizeOrigin(raw: String): String = raw.trimEnd('/') + "/"

    /** 读取登录态；任一项缺失即视为未登录 */
    fun get(context: Context): SportsSession? {
        val p = store(context)
        val token = p.getString(FIELD_TOKEN, "").orEmpty()
        val origin = p.getString(FIELD_ORIGIN, "").orEmpty()
        if (token.isEmpty() || origin.isEmpty()) return null
        return SportsSession(
            token = token,
            userId = p.getString(FIELD_USER, "").orEmpty(),
            apiBase = normalizeOrigin(origin)
        )
    }

    /**
     * 写入登录态。
     *
     * userId 允许为空 —— 部分页面不暴露它，拿到用户信息后可以再补写一次。
     */
    fun save(context: Context, token: String, userId: String, apiBase: String) {
        if (token.isEmpty() || apiBase.isEmpty()) return
        store(context).edit()
            .putString(FIELD_TOKEN, token)
            .putString(FIELD_USER, userId)
            .putString(FIELD_ORIGIN, normalizeOrigin(apiBase))
            .apply()
    }

    fun clear(context: Context) {
        store(context).edit()
            .remove(FIELD_TOKEN)
            .remove(FIELD_USER)
            .remove(FIELD_ORIGIN)
            .apply()
    }

    /** 校园跑后台监测开关 */
    fun isMonitoring(context: Context): Boolean =
        store(context).getBoolean(FIELD_MONITOR, false)

    fun setMonitoring(context: Context, enabled: Boolean) {
        store(context).edit().putBoolean(FIELD_MONITOR, enabled).apply()
    }
}
