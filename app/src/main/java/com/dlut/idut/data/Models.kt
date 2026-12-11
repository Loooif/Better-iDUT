package com.dlut.idut.data

import androidx.compose.ui.graphics.Color

// ============ 课表数据模型 ============

data class Course(
    val name: String,
    val teacher: String,
    val location: String,
    /** 周几：1=周一 … 7=周日 */
    val dayOfWeek: Int,
    /** 第几节开始（1-12） */
    val startSection: Int,
    /** 连上几节 */
    val sectionCount: Int,
    /** 从第几周开始 */
    val startWeek: Int,
    /** 到第几周结束 */
    val endWeek: Int,
    /** 单双周：0=每周 1=单周 2=双周 */
    val weekType: Int = 0,
    val colorIndex: Int = 0,
    /** 周次原始文本，如 "1~15(单)" */
    val rawWeeks: String = ""
) {
    fun isActiveIn(week: Int): Boolean {
        if (week < startWeek || week > endWeek) return false
        return when (weekType) {
            1 -> week % 2 == 1
            2 -> week % 2 == 0
            else -> true
        }
    }
}

/**
 * 课程配色系统
 *
 * 【设计】
 *   把颜色按「课程类型」分成四组，组内按课程名哈希取色：
 *
 *     文科 / 思政 / 外语 → 暖色（红、橙、褐、玫红）
 *     理科 / 数学 / 物理 → 冷色（蓝、青、紫）
 *     工科 / 工程 / 技术 → 冷色偏沉稳（深蓝、青蓝）
 *     体育 / 运动       → 绿色系
 *
 *   这样同类课颜色相近、不同类一眼能区分，
 *   比纯随机哈希更符合直觉。
 *
 * 【识别方式】
 *   靠课程名关键词匹配。覆盖常见课程命名习惯，
 *   匹配不上时回退到全色板哈希，保证任何课都有稳定颜色。
 */
enum class CourseKind { LIBERAL, SCIENCE, ENGINEERING, SPORTS, OTHER }

/** 课程名关键词 → 类型 */
private val KIND_KEYWORDS: List<Pair<CourseKind, List<String>>> = listOf(
    // 体育优先判断（避免「体育英语」被归到文科）
    CourseKind.SPORTS to listOf(
        "体育", "运动", "足球", "篮球", "排球", "羽毛球", "乒乓",
        "网球", "游泳", "田径", "健美操", "瑜伽", "武术", "体能"
    ),
    // 思政 / 文科 / 外语
    CourseKind.LIBERAL to listOf(
        "马克思", "毛泽东", "毛泽东思想", "邓小平", "习近平",
        "思想道德", "法治", "近代史", "党史", "形势与政策",
        "政治", "哲学", "历史", "文学", "语文", "写作",
        "英语", "日语", "俄语", "德语", "法语", "翻译",
        "经济", "管理", "法律", "法学", "社会学", "心理学",
        "艺术", "音乐", "美术", "设计", "传播", "新闻",
        "人文", "通识", "导论", "概论", "文化"
    ),
    // 工科
    CourseKind.ENGINEERING to listOf(
        "工程", "训练", "设计制图", "制图", "机械", "材料",
        "电子", "电工", "电路", "电气", "自动化", "控制",
        "计算机", "编程", "程序", "软件", "数据", "网络",
        "通信", "土木", "建筑", "化工", "冶金", "汽车",
        "船舶", "航空", "航天", "能源", "动力", "环境工程"
    ),
    // 理科
    CourseKind.SCIENCE to listOf(
        "数学", "概率", "统计", "线性代数", "微积分", "几何",
        "物理", "化学", "生物", "力学", "热学", "光学",
        "电磁", "量子", "理论力学", "材料力学", "流体",
        "地球", "天文", "地理", "实验"
    )
)

/** 判断课程类型 */
fun courseKindOf(courseName: String): CourseKind {
    if (courseName.isBlank()) return CourseKind.OTHER
    for ((kind, keywords) in KIND_KEYWORDS) {
        if (keywords.any { courseName.contains(it) }) return kind
    }
    return CourseKind.OTHER
}

/**
 * 分组色板
 *
 * 饱和度比之前的纯色低一些（透明度在绘制时再乘 80%），
 * 保证长时间看不刺眼，同时彼此仍能区分。
 */
/**
 * 文科：暖色系（红 → 橙 → 琥珀）
 * 色相集中在 0°~40°，饱和度压低，长时间看不刺眼
 */
val LiberalColors = listOf(
    Color(0xFFC25B52),   // 陶红
    Color(0xFFC96F4E),   // 砖橙
    Color(0xFFCC8442),   // 赭黄
    Color(0xFFBE5F66),   // 玫红
    Color(0xFFB97645),   // 褐橙
    Color(0xFFC9904F)    // 琥珀
)

/**
 * 理科：冷色系（蓝 → 青 → 紫）
 * 色相集中在 200°~260°，明显区别于暖色
 */
val ScienceColors = listOf(
    Color(0xFF4A75B0),   // 雾蓝
    Color(0xFF3D7CA8),   // 青蓝
    Color(0xFF4E71AC),   // 钢蓝
    Color(0xFF6660B0),   // 蓝紫
    Color(0xFF3A72B4),   // 靛青
    Color(0xFF5B85B8)    // 天蓝
)

/**
 * 工科：冷色偏沉（深蓝 → 墨青）
 * 比理科更深一档，体现工科的「厚重」感
 */
val EngineeringColors = listOf(
    Color(0xFF3A6690),   // 钢蓝
    Color(0xFF356E82),   // 墨青
    Color(0xFF41618F),   // 藏蓝
    Color(0xFF44708C),   // 灰青
    Color(0xFF2F6190),   // 暗钢蓝
    Color(0xFF4C7A98)    // 石青
)

/**
 * 体育：绿色系
 * 只有体育用绿，一眼可辨认
 */
val SportsColors = listOf(
    Color(0xFF4A9660),   // 松绿
    Color(0xFF54A266),   // 草绿
    Color(0xFF429273),   // 翠绿
    Color(0xFF5FA85A)    // 橄榄绿
)

/** 全部颜色（用于 OTHER 类型） */
val CourseColors: List<Color> =
    LiberalColors + ScienceColors + EngineeringColors + SportsColors

/**
 * 按课程名取色
 *
 * 同一门课颜色恒定：先按类型选组，组内用名称哈希定位。
 * 不同课在同一组里碰撞时，用「名称长度」做二次错位，
 * 减少两门课颜色完全相同的情况。
 */
fun colorForCourse(courseName: String): Color {
    if (courseName.isBlank()) return CourseColors.first()

    val kind = courseKindOf(courseName)
    val palette = when (kind) {
        CourseKind.LIBERAL -> LiberalColors
        CourseKind.SCIENCE -> ScienceColors
        CourseKind.ENGINEERING -> EngineeringColors
        CourseKind.SPORTS -> SportsColors
        CourseKind.OTHER -> CourseColors
    }

    var h = 0
    for (ch in courseName) h = h * 31 + ch.code
    // 名称长度参与错位，降低同组碰撞概率
    val idx = ((h + courseName.length * 7) % palette.size + palette.size) % palette.size
    return palette[idx]
}

/** 兼容旧调用：返回色板下标 */
fun colorIndexOf(courseName: String): Int {
    val c = colorForCourse(courseName)
    val i = CourseColors.indexOfFirst { it == c }
    return if (i >= 0) i else 0
}

/**
 * 首页概览数据
 *
 * Repo.loadDashboard() 的返回结构。
 * 余额类字段为 null 表示尚未接入，界面显示「未接入」。
 */
data class DashboardData(
    val cardBalance: String? = null,
    val cardNumber: String? = null,
    val netBalance: String? = null,
    val netUsed: String? = null,
    val electricity: String? = null,
    val weekNo: Int = 0,
    val todayCourses: List<Course> = emptyList(),
    val todos: List<String>? = null,
    val loading: Boolean = false,
    val error: String? = null
)
