package com.dlut.idut.data

import android.content.Context
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Language
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * 用户从「全部服务」里主动添加的服务
 *
 * 与 ServiceCatalog（内置模块）分开存放：
 *   内置模块是 App 自己实现的，有稳定 id；
 *   这里是从学校接口拉到的原版入口，id 由 appId/url/name 派生，
 *   名称、url、图标地址都保存快照 —— 因为服务端可能改也可能删，
 *   保存快照能保证用户添加过的入口不会突然消失。
 */
object OfficialServiceStore {

    private const val PREFS = "official_service_entries"
    private const val KEY = "entries"

    fun load(context: Context): List<CampusModule> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val id = o.optString("id").trim()
                val name = o.optString("name").trim()
                val url = o.optString("url").trim()
                if (id.isBlank() || name.isBlank() || !url.startsWith("http")) return@mapNotNull null
                CampusModule(
                    id = id,
                    name = name,
                    description = o.optString("description").ifBlank { "学校服务" },
                    url = url,
                    category = ModuleCategory.CAMPUS,
                    // 存下来的条目也要带语义图标，
                    // 否则加到首页后只剩地球（首页是从这里解析的）
                    icon = serviceIcon(name),
                    iconUrl = o.optString("iconUrl").takeIf { it.isNotBlank() },
                    isOfficial = true
                )
            }
        }.getOrDefault(emptyList())
    }

    fun addedIds(context: Context): Set<String> = load(context).map { it.id }.toSet()

    /** 添加一条原版服务；已存在返回 false */
    fun add(context: Context, entry: OfficialAppEntry): Boolean {
        val url = entry.url.trim()
        if (!url.startsWith("http")) return false
        val cur = load(context)
        val id = idFor(entry)
        if (cur.any { it.id == id }) return false

        val next = cur + CampusModule(
            id = id,
            name = entry.name,
            description = entry.description.ifBlank { "学校服务" },
            url = url,
            category = ModuleCategory.CAMPUS,
            icon = serviceIcon(entry.name),
            iconUrl = entry.icon,
            isOfficial = true
        )
        save(context, next)
        return true
    }

    fun remove(context: Context, id: String): Boolean {
        val cur = load(context)
        if (cur.none { it.id == id }) return false
        save(context, cur.filterNot { it.id == id })
        return true
    }

    fun idFor(entry: OfficialAppEntry): String {
        val seed = entry.appId.ifBlank { entry.url }.ifBlank { entry.name }
        return "official_" + UUID.nameUUIDFromBytes(seed.toByteArray(Charsets.UTF_8))
    }

    private fun save(context: Context, list: List<CampusModule>) {
        val arr = JSONArray()
        list.forEach { m ->
            arr.put(
                JSONObject()
                    .put("id", m.id)
                    .put("name", m.name)
                    .put("description", m.description)
                    .put("url", m.url)
                    .put("iconUrl", m.iconUrl)
            )
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY, arr.toString()).apply()
    }
}
