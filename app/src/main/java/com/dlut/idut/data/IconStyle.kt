package com.dlut.idut.data

import android.content.Context

/**
 * 图标风格偏好
 *
 * 学校下发的服务带真实图标（iconUrl），但每个都是不同画风的
 * 位图，放在一起观感不统一；我们自己绘制的 Material 矢量图标
 * 风格一致，但只能覆盖有原生实现的少数几个。
 *
 * 所以给用户一个开关：
 *   OFFICIAL  → 一律用学校图标（默认，信息最准）
 *   LOCAL     → 一律用我们绘制的矢量图标（风格统一）
 *
 * 缺图标时永远回退到另一种，不会出现空白格子。
 */
enum class IconStyle(val label: String, val desc: String) {
    OFFICIAL("学校图标", "使用学校服务端下发的原图标"),
    LOCAL("自主图标", "使用 App 内置的统一矢量图标");

    companion object {
        fun fromName(name: String?): IconStyle =
            entries.firstOrNull { it.name == name } ?: OFFICIAL
    }
}

object IconStyleStore {

    private const val PREFS = "icon_style"
    private const val KEY = "style"

    fun get(context: Context): IconStyle =
        IconStyle.fromName(
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY, null)
        )

    fun set(context: Context, style: IconStyle) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY, style.name).apply()
    }

    /** 是否优先用学校图标 */
    fun preferOfficial(context: Context): Boolean = get(context) == IconStyle.OFFICIAL
}
