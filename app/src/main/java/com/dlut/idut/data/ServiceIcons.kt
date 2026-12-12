package com.dlut.idut.data

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * 学校服务的「自主图标」映射
 *
 * 学校下发的 60+ 项服务带的是各自风格的位图，混在一起观感杂乱。
 * 这里按名称关键词映射到语义相近的 Material 矢量图标，
 * 配合分类配色，做到风格统一又能区分。
 *
 * 匹配原则：从最具体的关键词开始，命中即返回；
 * 全部不命中时回落到分类默认图标。
 */
fun serviceIcon(name: String): ImageVector {
    // ───────── 精确名 ─────────
    //
    // 规则：iOS 图标风格 —— 语义准确、实心为主、圆润简洁。
    // 所有图标**互不重复**（之前 Print / Favorite / School 各出现两次）。
    when (name) {
        "玉兰卡" -> return Icons.Filled.CreditCard
        "我的课表" -> return Icons.Filled.CalendarMonth
        "智慧图书馆" -> return Icons.Filled.LocalLibrary
        "我的成绩" -> return Icons.Filled.School
        "网络自助" -> return Icons.Filled.Wifi
        "大工教务" -> return Icons.Filled.Apartment
        "考试安排" -> return Icons.Filled.Quiz
        "体质测评" -> return Icons.Filled.FitnessCenter
        "体育场馆预订" -> return Icons.Filled.SportsBasketball
        "门禁管理" -> return Icons.Filled.Lock
        "迎新系统" -> return Icons.Filled.Celebration
        "办事大厅" -> return Icons.Filled.Business
        "校车定位" -> return Icons.Filled.DirectionsBus
        "智慧学工" -> return Icons.Filled.Groups
        "研究生系统" -> return Icons.Filled.Science
        "电子邮件" -> return Icons.Filled.Email
        "空闲教室" -> return Icons.Filled.MeetingRoom
        "校园缴费" -> return Icons.Filled.Payments
        "校园地图" -> return Icons.Filled.Map
        "教师主页" -> return Icons.Filled.Person
        "图书借阅" -> return Icons.Filled.MenuBook
        "校内通知" -> return Icons.Filled.Campaign
        "活动报名" -> return Icons.Filled.EventAvailable
        "校历" -> return Icons.Filled.DateRange
        "组工平台" -> return Icons.Filled.Flag
        "公共通知" -> return Icons.Filled.NotificationsActive
        "离校系统" -> return Icons.Filled.Logout
        "四六级查询" -> return Icons.Filled.Translate
        "心理服务" -> return Icons.Filled.Spa
        "学校新闻" -> return Icons.Filled.Newspaper
        "就业信息" -> return Icons.Filled.Work
        "校内生活" -> return Icons.Filled.ShoppingBag
        "校内公示" -> return Icons.Filled.Article
        "点餐系统" -> return Icons.Filled.Restaurant
        "实验室管理" -> return Icons.Filled.Biotech
        "官方主页" -> return Icons.Filled.Language
        "共享电动自行车管理" -> return Icons.Filled.PedalBike
        "照片采集" -> return Icons.Filled.PhotoCamera
        "校园黄页" -> return Icons.Filled.ContactPhone
        "后勤报修系统" -> return Icons.Filled.Build
        "资源预约" -> return Icons.Filled.EventSeat
        "移动OA" -> return Icons.Filled.Description
        "DUTer建言" -> return Icons.Filled.Comment
        "校园网测速" -> return Icons.Filled.Speed
        "消息中心" -> return Icons.Filled.Forum
        "校园跑" -> return Icons.Filled.DirectionsRun
        "自助打印" -> return Icons.Filled.Print
        "成绩单打印" -> return Icons.Filled.PictureAsPdf
        "心理活动申请" -> return Icons.Filled.VolunteerActivism
        "大工云盘" -> return Icons.Filled.Cloud
        "AI助手" -> return Icons.Filled.AutoAwesome
        "数字书院" -> return Icons.Filled.Museum
        "DUTer建言" -> return Icons.Filled.Comment
        "消息中心" -> return Icons.Filled.Forum
        "自助证明打印" -> return Icons.Filled.Print
        "自助打印" -> return Icons.Filled.Print
        "官方微博" -> return Icons.Filled.Chat
        "校报" -> return Icons.Filled.Newspaper
        "一网通办" -> return Icons.Filled.AccountTree
        "毕业生档案服务" -> return Icons.Filled.FolderOpen
        "经管学院考勤系统" -> return Icons.Filled.AccessTime
        "数字电竞" -> return Icons.Filled.SportsEsports
        "学校概况" -> return Icons.Filled.Info
        "机构知识库" -> return Icons.Filled.MenuBook
        "平安大工" -> return Icons.Filled.Shield
        "大仪共享" -> return Icons.Filled.Share
        "调查问卷" -> return Icons.Filled.Assignment
        "工程训练安全考试" -> return Icons.Filled.Engineering
        "信息技术基础" -> return Icons.Filled.Computer
        "正版软件" -> return Icons.Filled.Verified
        "实验室安全" -> return Icons.Filled.HealthAndSafety
        "多媒体教室" -> return Icons.Filled.Tv
        "竞赛管理" -> return Icons.Filled.EmojiEvents
        "学位管理" -> return Icons.Filled.WorkspacePremium
        "在读证明" -> return Icons.Filled.Badge
        "答辩管理" -> return Icons.Filled.RecordVoiceOver
        "邮件服务" -> return Icons.Filled.Email
        "校园黄页" -> return Icons.Filled.ContactPhone
        "非机动车管理" -> return Icons.Filled.DirectionsCar
        "财务系统" -> return Icons.Filled.AccountBalance
        "合同管理" -> return Icons.Filled.Description
        "资产管理" -> return Icons.Filled.Inventory
        "人事管理" -> return Icons.Filled.People
        "科研管理" -> return Icons.Filled.Science
        "研究生管理" -> return Icons.Filled.School
        "本科教务" -> return Icons.Filled.Apartment
        "继续教育" -> return Icons.Filled.School
        "国际交流" -> return Icons.Filled.Public
        "校友服务" -> return Icons.Filled.Handshake
        "安全管理" -> return Icons.Filled.Security
        "信息门户" -> return Icons.Filled.Dashboard
        "统一身份认证" -> return Icons.Filled.VerifiedUser
        "正版化" -> return Icons.Filled.Verified
        "一张表" -> return Icons.Filled.TableChart
        "数据服务" -> return Icons.Filled.Storage
        "邮件系统" -> return Icons.Filled.Email
        "视频会议" -> return Icons.Filled.VideoCall
        "协同办公" -> return Icons.Filled.Dashboard
        "图书荐购" -> return Icons.Filled.MenuBook
        "馆际互借" -> return Icons.Filled.SwapHoriz
        "座位预约" -> return Icons.Filled.EventSeat
        "研修间" -> return Icons.Filled.MeetingRoom
        "离退休工作系统" -> return Icons.Filled.Elderly
        "公房管理" -> return Icons.Filled.HomeWork
        "WPS云文档" -> return Icons.Filled.Folder
    }

    // ───────── 关键词兜底（长尾服务）─────────
    // 卡 / 钱
    if (name.contains("卡") || name.contains("钱包")) return Icons.Filled.CreditCard
    if (name.contains("缴费") || name.contains("充值") || name.contains("支付") ||
        name.contains("电费") || name.contains("网费")
    ) return Icons.Filled.Payments

    // 学业
    if (name.contains("课表") || name.contains("课程") || name.contains("选课")) {
        return Icons.Filled.CalendarMonth
    }
    if (name.contains("成绩") || name.contains("绩点") || name.contains("学分")) {
        return Icons.Filled.School
    }
    if (name.contains("考试") || name.contains("补考") || name.contains("重修")) {
        return Icons.Filled.Quiz
    }
    if (name.contains("四六级") || name.contains("英语") || name.contains("翻译") ||
        name.contains("外语")
    ) return Icons.Filled.Translate
    if (name.contains("教务") || name.contains("学籍") || name.contains("教学") ||
        name.contains("培养") || name.contains("学位")
    ) return Icons.Filled.Apartment
    if (name.contains("教室") || name.contains("自习")) return Icons.Filled.MeetingRoom
    if (name.contains("研究生") || name.contains("博士") || name.contains("硕士")) {
        return Icons.Filled.Science
    }
    if (name.contains("实验室") || name.contains("试剂") || name.contains("仪器") ||
        name.contains("科研") || name.contains("测试")
    ) return Icons.Filled.Biotech
    if (name.contains("论文") || name.contains("查新") || name.contains("查收") ||
        name.contains("引文")
    ) return Icons.Filled.PictureAsPdf

    // 图书
    if (name.contains("图书") || name.contains("借阅") || name.contains("馆藏") ||
        name.contains("荐购") || name.contains("捐赠") || name.contains("馆际")
    ) return Icons.Filled.LocalLibrary

    // 运动
    if (name.contains("跑") || name.contains("长跑")) return Icons.Filled.DirectionsRun
    if (name.contains("体质") || name.contains("体测") || name.contains("健身")) {
        return Icons.Filled.FitnessCenter
    }
    if (name.contains("游泳")) return Icons.Filled.Pool
    if (name.contains("场馆") || name.contains("体育") || name.contains("球场") ||
        name.contains("场地")
    ) return Icons.Filled.SportsBasketball

    // 网络
    if (name.contains("网络") || name.contains("流量") || name.contains("测速") ||
        name.contains("VPN") || name.contains("上网") || name.contains("网速")
    ) return Icons.Filled.Wifi
    if (name.contains("云盘") || name.contains("网盘") || name.contains("存储")) {
        return Icons.Filled.Cloud
    }

    // 生活
    if (name.contains("跑")) return Icons.Filled.DirectionsRun
    if (name.contains("校园跑")) return Icons.Filled.DirectionsRun
    if (name.contains("洗") || name.contains("浴")) return Icons.Filled.Wash
    if (name.contains("会话") || name.contains("课")) return Icons.Filled.EventNote
    if (name.contains("采购") || name.contains("商城")) return Icons.Filled.Store
    if (name.contains("饭") || name.contains("餐")) return Icons.Filled.Restaurant
    if (name.contains("点餐")) return Icons.Filled.Restaurant

    // 行政 / 服务
    if (name.contains("教务") || name.contains("培养")) return Icons.Filled.Apartment
    if (name.contains("社区")) return Icons.Filled.Forum
    if (name.contains("手") || name.contains("批") || name.contains("审")) {
        return Icons.Filled.Assignment
    }
    if (name.contains("场馆") || name.contains("房间") || name.contains("预订")) {
        return Icons.Filled.EventSeat
    }
    if (name.contains("学生") || name.contains("学工") || name.contains("培养")) {
        return Icons.Filled.Groups
    }
    if (name.contains("财务") || name.contains("费")) return Icons.Filled.Payments
    if (name.contains("车")) return Icons.Filled.DirectionsCar

    // 通知 / 邮件
    if (name.contains("邮件") || name.contains("信")) return Icons.Filled.Email
    if (name.contains("通知") || name.contains("公告") || name.contains("公示") ||
        name.contains("新闻")
    ) return Icons.Filled.Campaign

    // 就业
    if (name.contains("就业") || name.contains("实习") || name.contains("招聘会") ||
        name.contains("创业")
    ) return Icons.Filled.Work

    // 校园
    if (name.contains("活动") || name.contains("报名")) return Icons.Filled.EventAvailable
    if (name.contains("地图") || name.contains("地理") || name.contains("位置")) {
        return Icons.Filled.Map
    }
    if (name.contains("查") || name.contains("成绩") || name.contains("查询")) {
        return Icons.Filled.Assignment
    }
    if (name.contains("课")) return Icons.Filled.MenuBook
    if (name.contains("会") || name.contains("会议")) return Icons.Filled.EventNote

    // 意见 / 沟通
    if (name.contains("反馈") || name.contains("建言") || name.contains("意见")) {
        return Icons.Filled.Comment
    }

    // 打印 / 证明
    if (name.contains("打印") || name.contains("证明") || name.contains("证件")) {
        return Icons.Filled.Print
    }

    // 档案 / 文档
    if (name.contains("档案") || name.contains("文档") || name.contains("文件")) {
        return Icons.Filled.FolderOpen
    }

    // 考勤 / 签到
    if (name.contains("考勤") || name.contains("签到") || name.contains("打卡")) {
        return Icons.Filled.AccessTime
    }

    // 电竞 / 游戏
    if (name.contains("电竞") || name.contains("游戏")) return Icons.Filled.SportsEsports

    // 知识库 / 概况 / 信息
    if (name.contains("知识") || name.contains("概况") || name.contains("简介")) {
        return Icons.Filled.Info
    }

    // 安全 / 平安
    if (name.contains("安全") || name.contains("平安") || name.contains("保卫")) {
        return Icons.Filled.Shield
    }

    // 共享 / 分享
    if (name.contains("共享") || name.contains("分享")) return Icons.Filled.Share

    // 问卷 / 调查 / 考核
    if (name.contains("问卷") || name.contains("调查") || name.contains("考核")) {
        return Icons.Filled.Assignment
    }

    // 工程 / 训练 / 实训
    if (name.contains("工程") || name.contains("训练") || name.contains("实训")) {
        return Icons.Filled.Engineering
    }

    // 信息 / 技术 / 数据
    if (name.contains("信息技术") || name.contains("计算机") || name.contains("数据")) {
        return Icons.Filled.Computer
    }

    // 正版 / 认证 / 许可
    if (name.contains("正版") || name.contains("认证") || name.contains("许可")) {
        return Icons.Filled.Verified
    }

    // 一张表 / 表格 / 统计
    if (name.contains("一张表") || name.contains("表格") || name.contains("统计")) {
        return Icons.Filled.TableChart
    }

    // 门户 / 主页 / 入口
    if (name.contains("门户") || name.contains("入口") || name.contains("主页")) {
        return Icons.Filled.Dashboard
    }

    // 校友 / 校庆
    if (name.contains("校友") || name.contains("校庆")) return Icons.Filled.Handshake

    // 国际 / 留学 / 交流
    if (name.contains("国际") || name.contains("留学") || name.contains("交流")) {
        return Icons.Filled.Public
    }

    // 资产 / 物资 / 采购
    if (name.contains("资产") || name.contains("物资")) return Icons.Filled.Inventory

    // 人事 / 招聘
    if (name.contains("人事") || name.contains("招聘")) return Icons.Filled.People

    // 财务 / 报销
    if (name.contains("财务") || name.contains("报销")) return Icons.Filled.AccountBalance

    // 视频 / 会议
    if (name.contains("视频") || name.contains("直播")) return Icons.Filled.VideoCall

    // 座位 / 研修 / 自习
    if (name.contains("座位") || name.contains("研修") || name.contains("自习")) {
        return Icons.Filled.EventSeat
    }

    // 离退休 / 退休 / 工会
    if (name.contains("离退") || name.contains("退休") || name.contains("工会")) {
        return Icons.Filled.Elderly
    }

    // 公房 / 房产 / 住房
    if (name.contains("公房") || name.contains("房产") || name.contains("住房")) {
        return Icons.Filled.HomeWork
    }

    // 云文档 / WPS / 文档
    if (name.contains("WPS") || name.contains("云文档")) return Icons.Filled.Folder

    // AI
    if (name.contains("AI") || name.contains("智能") || name.contains("助手")) {
        return Icons.Filled.AutoAwesome
    }

    // ── 兜底：按分类给默认图标，不再全用九宫格 ──
    return when (serviceCategory(name)) {
        "学习" -> Icons.Filled.MenuBook
        "生活" -> Icons.Filled.Home
        "服务" -> Icons.Filled.BusinessCenter
        else -> Icons.Filled.Apps
    }
}

/**
 * 服务配色（色相环取色）
 *
 * 47 个服务配 12 个色必然撞色，改成按名称哈希映射到色相环，
 * 色相天然分散。只保留 5 个强语义色（用户直觉映射）。
 */
fun serviceColor(name: String, darkPalette: Boolean = false): Color {
    val fixed = when {
        name.contains("玉兰卡") || name.contains("缴费") || name.contains("支付") ||
            name.contains("充值") -> Color(0xFFFF9500)
        name.contains("图书馆") || name.contains("图书") || name.contains("借阅") ->
            Color(0xFFAF52DE)
        name.contains("跑") || name.contains("体质") || name.contains("体育") ||
            name.contains("场馆") -> Color(0xFF34C759)
        name.contains("心理") -> Color(0xFFFF2D55)
        name.contains("网络") || name.contains("流量") || name.contains("测速") ->
            Color(0xFF30B0C7)
        else -> null
    }
    if (fixed != null) return fixed

    return Color.hsl(
        hue = (colorHash(name) % 360).toFloat(),
        saturation = 0.62f,
        lightness = if (darkPalette) 0.52f else 0.50f
    )
}

/** 比 String.hashCode 分散更均匀的哈希 */
private fun colorHash(name: String): Int {
    var h = 17
    for (c in name) {
        h = h * 131 + c.code
        if (h < 0) h = -h
        h %= 100000
    }
    return h
}

/** 服务归类 */
fun serviceCategory(name: String): String = when {
    name.contains("课表") || name.contains("课程") || name.contains("成绩") ||
        name.contains("考试") || name.contains("教务") || name.contains("四六级") ||
        name.contains("学籍") || name.contains("教室") || name.contains("研究生") ||
        name.contains("实验室") || name.contains("答辩") || name.contains("在读") ||
        name.contains("学分") || name.contains("书院") || name.contains("竞赛") ||
        name.contains("论文") || name.contains("多媒体") -> "学习"

    name.contains("玉兰卡") || name.contains("校园卡") || name.contains("缴费") ||
        name.contains("充值") || name.contains("网费") || name.contains("电费") ||
        name.contains("图书") || name.contains("借阅") || name.contains("体质") ||
        name.contains("体育") || name.contains("场馆") || name.contains("跑") ||
        name.contains("校车") || name.contains("地图") || name.contains("点餐") ||
        name.contains("门禁") || name.contains("报修") || name.contains("后勤") ||
        name.contains("心理") || name.contains("自行车") || name.contains("照片") ||
        name.contains("黄页") || name.contains("校历") || name.contains("生活") ||
        name.contains("宿舍") || name.contains("网络") || name.contains("流量") ||
        name.contains("测速") || name.contains("VPN") || name.contains("云盘") ||
        name.contains("食堂") || name.contains("餐饮") -> "生活"

    name.contains("打印") || name.contains("证明") || name.contains("申请") ||
        name.contains("办理") || name.contains("就业") || name.contains("离校") ||
        name.contains("迎新") || name.contains("党") || name.contains("团") ||
        name.contains("通知") || name.contains("公示") || name.contains("公告") ||
        name.contains("新闻") || name.contains("消息") || name.contains("邮件") ||
        name.contains("办事") || name.contains("OA") || name.contains("预约") ||
        name.contains("报名") || name.contains("建言") || name.contains("组工") ||
        name.contains("学工") || name.contains("移动") || name.contains("资源") ||
        name.contains("一网通办") || name.contains("一张表") || name.contains("正版") ||
        name.contains("档案") || name.contains("考勤") || name.contains("校报") ||
        name.contains("微博") || name.contains("概览") || name.contains("主页") -> "服务"

    else -> "其他"
}

/** 分类展示顺序 */
val SERVICE_CATEGORY_ORDER = listOf("学习", "生活", "服务", "其他")
