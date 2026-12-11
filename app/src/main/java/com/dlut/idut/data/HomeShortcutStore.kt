package com.dlut.idut.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * 首页「常用服务」的顺序与显隐配置
 *
 * 【只存 id 列表】
 *   不冗余保存名称/图标/url —— 那些都在 ServiceCatalog 与
 *   OfficialServiceStore 里。这样内置模块改名换图标后，
 *   首页自动跟着更新，不会出现「本地存的还是旧名称」的错位。
 *
 * 【默认值】
 *   从未保存过时返回 ServiceCatalog.defaultShortcutIds。
 *   保存过（哪怕保存成空列表）就完全以本地为准，尊重用户清空的选择。
 */
object HomeShortcutStore {

    /**
     * 变更通知
     *
     * 应用页点 ⊕ 加了服务，首页要立刻看到，不能等重启。
     * 两个页面不在同一 composition 里，靠这个计数器做跨页同步。
     */
    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision

    private const val PREFS = "home_shortcuts_v2"
    private const val KEY_IDS = "ids"
    private const val KEY_SAVED = "saved_once"

    /** 从未保存过 → 默认；保存过 → 严格按本地 */
    fun load(context: Context): List<String> {
        val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!sp.getBoolean(KEY_SAVED, false)) {
            return ServiceCatalog.defaultShortcutIds
        }
        val raw = sp.getString(KEY_IDS, "") ?: ""
        return raw.split(",")
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
    }

    fun save(context: Context, ids: List<String>) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_IDS, ids.distinct().joinToString(","))
            .putBoolean(KEY_SAVED, true)
            .apply()
        _revision.value = _revision.value + 1
    }

    /** 恢复默认顺序 */
    fun reset(context: Context): List<String> {
        val def = ServiceCatalog.defaultShortcutIds
        save(context, def)
        return def
    }

    fun isPinned(context: Context, id: String): Boolean = id in load(context)

    /**
     * 常用服务上限
     *
     * 首页不滚动，4 列 × 2 行刚好一屏装下。
     * 超过 8 个就排到第 3 行，被底栏压住点不到 —— 所以硬性截断。
     *
     * 「常用服务」本来就不该太多，8 个足够覆盖高频入口。
     */
    const val MAX_COUNT = 8

    /** 还能再加几个 */
    fun remaining(context: Context): Int =
        (MAX_COUNT - load(context).size).coerceAtLeast(0)

    fun isFull(context: Context): Boolean = load(context).size >= MAX_COUNT

    /**
     * 添加（已存在则忽略，追加到末尾）
     *
     * 已达上限时**不添加**，原样返回 —— 调用方据此提示用户。
     */
    fun add(context: Context, id: String): List<String> {
        val cur = load(context).toMutableList()
        if (id in cur) return cur
        if (cur.size >= MAX_COUNT) return cur
        cur.add(id)
        save(context, cur)
        return cur
    }

    fun remove(context: Context, id: String): List<String> {
        val cur = load(context).toMutableList()
        cur.remove(id)
        save(context, cur)
        return cur
    }

    fun toggle(context: Context, id: String): List<String> =
        if (isPinned(context, id)) remove(context, id) else add(context, id)

    /** 移动位置（编辑页上下箭头） */
    fun move(context: Context, from: Int, to: Int): List<String> {
        val cur = load(context).toMutableList()
        if (from !in cur.indices || to !in cur.indices) return cur
        val item = cur.removeAt(from)
        cur.add(to, item)
        save(context, cur)
        return cur
    }
}
