package com.dlut.idut.data

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Assignment
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.DirectionsRun
import androidx.compose.material.icons.filled.EventNote
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.LocalLibrary
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.ui.graphics.vector.ImageVector
import com.dlut.idut.CampusLinks

/** 模块分类 */
enum class ModuleCategory(val label: String) {
    STUDY("学习"),
    LIFE("生活"),
    CAMPUS("校园")
}

/**
 * 一个功能入口
 *
 * 【为什么不直接存 url】
 *   内置模块要能被「首页常用服务」引用、能被路由拦截到原生页面，
 *   所以必须有一个稳定的 id。url 是兜底打开方式。
 *
 * 【iconUrl 的作用】
 *   从服务端拉到的原版服务带真实图标地址，优先显示；
 *   本地模块没有 iconUrl，用 icon 字段的矢量图标。
 */
data class CampusModule(
    val id: String,
    val name: String,
    val description: String,
    val url: String,
    val category: ModuleCategory,
    val icon: ImageVector,
    /** App 内路由标识：非空时由 MainActivity 拦截到原生页，不走 WebView */
    val route: String? = null,
    /** 服务端下发的真实图标地址 */
    val iconUrl: String? = null,
    /** 是否来自「全部服务」添加的原版入口 */
    val isOfficial: Boolean = false
)

/**
 * 内置模块目录
 *
 * 这些是 App 自己实现或明确整理过的入口，有稳定 id。
 * url 全部取自 CampusLinks（已实测过换票与直达）。
 *
 * 「全部服务」页拉到的原版服务走 OfficialServiceStore，
 * 两者合并后才构成首页可选的完整集合。
 */
object ServiceCatalog {

    val modules: List<CampusModule> = listOf(
        // ───────── 只保留「我们做得比原版好」的两个 ─────────
        //
        // 其余服务（玉兰卡、网络自助、成绩、缴费、证明…）直接用学校原版：
        // 那些本来也是网页，我们自己再包一层没有增益，反而多一处维护。
        //
        // 留下的两个都有原版做不到的能力：
        //   智慧图书馆 → 横屏沉浸 + 座位签到流体云提醒
        //   校园跑     → 原生取数 + 跑步进度流体云（学校接口里没有这一项）
        CampusModule(
            id = "smart_library",
            name = "智慧图书馆",
            description = "横屏选座 + 签到倒计时提醒",
            url = CampusLinks.LIB_SMART,
            category = ModuleCategory.LIFE,
            icon = Icons.Filled.LocalLibrary,
            route = "library"
        ),
        CampusModule(
            id = "campus_run",
            name = "校园跑",
            description = "跑步状态、距离与打卡倒计时",
            url = "",
            category = ModuleCategory.LIFE,
            icon = Icons.Filled.DirectionsRun,
            route = "campus_run"
        )
    )

    /**
     * 需要挡掉的学校同名服务
     *
     * 只挡「智慧图书馆」—— 我们的横屏版明显更好，
     * 再摆一个原版网页入口只会让人点错。
     *
     * 玉兰卡、网络自助等不再挡，直接让学校的原版出现。
     */
    val conflictNames: Set<String> = setOf("智慧图书馆")

    /** 首次安装时的默认常用服务（顺序即展示顺序） */
    val defaultShortcutIds: List<String> = listOf(
        "smart_library", "campus_run"
    )

    fun byId(id: String): CampusModule? = modules.firstOrNull { it.id == id }

    fun byCategory(category: ModuleCategory): List<CampusModule> =
        modules.filter { it.category == category }
}
