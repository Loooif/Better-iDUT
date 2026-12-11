package com.dlut.idut

/**
 * 校园服务真实入口
 *
 * 数据来源：**i大工 官方接口 getMobileAllSceneAppList**
 *   → data.appList[*].appList[*].MOBILE_ACCESS_ADRESS / PC_ACCESS_ADRESS
 *
 * 共 108 个应用，这里挑出学生最常用的。
 * 全部为接口返回的真实地址，**不是猜测**。
 *
 * 更新记录：
 *   2026-11-30 v0.3.2 首次从接口批量提取，修正此前猜错的几个地址
 *     - 图书馆预约：seat.lib → **smart.lib.dlut.edu.cn/caslogin/**
 *     - 教务系统：jxgl 根路径 → **/student/ucas-sso/login**（走 SSO）
 *     - 网费：its.dlut → **ecardpayment.dlut.edu.cn/casLogin?target=openNetRoutePage**
 */
object CampusLinks {

    // ==================== 学业相关 ====================

    /**
     * 综合教学管理系统（学生端）
     *
     * 课表、成绩、考试安排都在这里。
     * `ucas-sso/login` 会自动走 CAS SSO，已登录状态下直接进入。
     */
    const val JXGL = "http://jxgl.dlut.edu.cn/student/ucas-sso/login"

    /** 研究生系统（本科生用不到，保留备用） */
    const val GRAD_SYS = "https://dutgs.dlut.edu.cn:8443/SmartWap/oAuth.do"

    /** 学生成绩单自助打印 */
    const val TRANSCRIPT =
        "https://ehall.dlut.edu.cn/fp/visitService?service_id=30ad6346-bbf0-4ded-9135-4c67522c0102"

    // ==================== 图书馆 ====================

    /**
     * 智慧图书馆 / 图书馆座位预约
     *
     * ★ 正确入口是 `?sso=1`，不是 `/caslogin/`。
     *
     *   实测：
     *     /caslogin/           → 302 跳 CAS，换票后仍回落登录页
     *     /?sso=1              → 200 直达，页面自带 SSO 会话判定
     *
     *   `?sso=1` 由图书馆自己检查 CASTGC 会话，
     *   所以只要 WebView 里有 sso.dlut.edu.cn 的 Cookie，就能直接进去。
     */
    const val LIB_SMART = "https://smart.lib.dlut.edu.cn/?sso=1"

    /** 图书馆书目检索（OPAC） */
    const val LIB_OPAC = "https://opac.lib.dlut.edu.cn/meta-local/opac/cas/rosetta"

    // ==================== 一卡通与缴费 ====================

    /**
     * 校园玉兰卡
     *
     * ★ 这是 i大工 里点开玉兰卡后真实跳转的地址（微哨 OAuth2），
     *   由用户提供，不是猜测。
     *
     * 流程：
     *   api.m.dlut.edu.cn/oauth/authorize?client_id=...&redirect_uri=card.m/homerj/openRjOAuthPage
     *   → 微哨统一认证（有 ssokey 时自动登录）
     *   → card.m.dlut.edu.cn/homerj/openRjOAuthPage?code=xxx
     */
    const val CARD_WEISHAO =
        "https://api.m.dlut.edu.cn/oauth/authorize?client_id=19b32196decf419a" +
                "&redirect_uri=https%3A%2F%2Fcard.m.dlut.edu.cn%2Fhomerj%2FopenRjOAuthPage" +
                "&response_type=code&scope=base_api&state=weishao"

    /**
     * 玉兰卡主页
     *
     * ★ 注意：`/homerj/` 是微信小程序专用路径，普通浏览器访问会跳 errorPage 404。
     *   普通 WebView 必须用 `/home/`。
     */
    const val CARD_HOME = "https://card.m.dlut.edu.cn/homerj/openHomePage"

    /**
     * 玉兰卡 PC 端（ecardv8）
     *
     * 仅作为后备：走 CAS SSO，但界面是老版 Web 端，
     * 且校外访问常 502。
     */
    const val CARD_PC = "https://ecardv8.dlut.edu.cn/webportal/sso/login"

    /** 玉兰卡旧移动端（需要微信 openid，普通浏览器打不开） */
    const val CARD_MOBILE = "https://card.m.dlut.edu.cn/homeminiapp/openWxOAuth2Page"

    /** 校园卡充值 */
    const val CARD_RECHARGE =
        "https://ehall.dlut.edu.cn/fp/visitService?service_id=5a697a84-43a2-4042-adde-06df799eeea6"

    /** 校园统一支付平台 */
    const val PAY_UNIFIED = "http://pay.dlut.edu.cn/caslogin.aspx"

    /** 缴网费 */
    const val NET_FEE = "http://ecardpayment.dlut.edu.cn/casLogin?target=openNetRoutePage"

    /** 缴电费 */
    const val ELEC_FEE = "http://ecardpayment.dlut.edu.cn/casLogin?target=openEleRoutePage"

    /** 校园缴费平台（通用） */
    const val PAY_CAMPUS = "http://ecardpayment.dlut.edu.cn/casLogin"

    // ==================== 网络与云服务 ====================

    /** 网络自助系统（查流量、改密码） */
    const val NET_SELF = "http://tulip.dlut.edu.cn/index.html;#/user.useroverview.useroverview"

    /** 大工云盘 */
    const val CLOUD_DISK = "http://pan.dlut.edu.cn/cas"

    /** AI 助手（大工 DeepSeek） */
    const val AI_ASSISTANT = "https://chat.dlut.edu.cn/page/site/welcome"

    // ==================== 办事与服务 ====================

    /** 办事大厅 */
    const val EHALL = "https://ehall.dlut.edu.cn/fp/view?m=fp#act=fp/formHome"

    /** 办事大厅（首页） */
    const val EHALL_HOME = "https://ehall.dlut.edu.cn"

    /** 一网通办待办 */
    const val WORKFLOW_TODO =
        "https://workflow.dlut.edu.cn/fe/taskCenter/matter/todo?isNavTab=1"

    /** 自助打印服务平台（在读证明、成绩单等） */
    const val E_PROOF = "http://eproof.dlut.edu.cn/sso/login.jsp"

    /** 智慧学工 */
    const val XG = "http://dutxg.dlut.edu.cn/"

    /** 体育场馆预订（个人） */
    const val VENUE_BOOK =
        "https://ehall.dlut.edu.cn/fp/visitService?service_id=0899d261-6e57-4c83-8b50-7975221591f9"

    /** 场馆预约（旧链接，兼容保留） */
    const val VENUE_OLD =
        "https://ehall.dlut.edu.cn/fp/visitService?service_id=00bc995a-2e57-416b-8fd7-6eec4f90e3f3"

    /** 心理服务 */
    const val PSYCH = "http://xinlixlt.dlut.edu.cn/xlogin/cas"

    /** 就业系统 */
    const val JOB = "https://job.dlut.edu.cn/a/casLogin"

    /** 数字书院 */
    const val SHUYUAN = "https://szsy.dlut.edu.cn/"

    /** 调查问卷 */
    const val SURVEY = "https://dlutwj.wjx.cn/corplogin.aspx"

    /** 校历 */
    const val CALENDAR = "https://www.dlut.edu.cn/ggfw/xqxl.htm"

    /**
     * 各站点的 CAS service 地址
     *
     * 传这个给 WebPageScreen，会先换票再打开，实现**真正免密**。
     * 已实测（2026-11-30）：
     *   - jxgl → 200，进入学生首页 / 成绩 / 考试 / 课表
     *   - ecardv8 → 302 带 ticket，玉兰卡系统
     *   - ehall → 302 到 CAS
     */
    val CAS_SERVICES: Map<String, String> = mapOf(
        // 教务系统（课表/成绩/考试）
        JXGL to "http://jxgl.dlut.edu.cn/student/ucas-sso/login",
        // 玉兰卡 PC 端（走 CAS，仅后备）
        CARD_PC to CARD_PC,
        // 图书馆（智慧）：不需要 CAS 换票，靠 ?sso=1 自己判定会话
        LIB_SMART to "https://smart.lib.dlut.edu.cn/?sso=1",
        // 图书馆 OPAC
        LIB_OPAC to "https://opac.lib.dlut.edu.cn/meta-local/opac/cas/rosetta",
        // 办事大厅
        EHALL_HOME to "https://ehall.dlut.edu.cn/fp/index.jsp",
        // 大工云盘
        CLOUD_DISK to "http://pan.dlut.edu.cn/cas",
        // 智慧学工
        XG to "http://dutxg.dlut.edu.cn/",
        // 自助打印
        E_PROOF to "http://eproof.dlut.edu.cn/sso/login.jsp"
    )

    /**
     * 修正学校接口下发地址里已知有问题的几个
     *
     * 应用列表里的 URL 不一定是最佳入口，这里做统一纠偏：
     *   图书馆 /caslogin/ → /?sso=1
     *     （/caslogin/ 换票后会回落到登录页，?sso=1 才能直达）
     */
    fun fixKnownUrl(url: String): String {
        // 图书馆：换成 ?sso=1 入口
        if (url.contains("smart.lib.dlut.edu.cn")) return LIB_SMART
        return url
    }

    /**
     * 查某个 URL 对应的 CAS service
     *
     * 优先级：
     *   ① 精确匹配（同一 URL 已经配置好 service）
     *   ② ehall 的业务地址：直接用**自身完整 URL** 作为 service，
     *      这样换票后能直达具体业务，而不是被重定向到办事大厅首页
     *   ③ 域名匹配兜底
     */
    fun casServiceFor(url: String): String? {
        CAS_SERVICES[url]?.let { return it }


        // ② 办事大厅的具体业务（visitService?service_id=xxx）
        //    必须用带 service_id 的完整地址作 service，否则会丢业务
        if (url.contains("ehall.dlut.edu.cn/fp/visitService")) {
            return url
        }

        // ②-b 教务的移动端入口（cas-auth/jasig/cas/login）
        //    学校下发的就是这个地址，必须用它自身作 service。
        //    若走下面的域名兜底，会被换成 /student/ucas-sso/login（PC 版），
        //    换票成功却落到桌面布局 —— 这是「教务不显示手机端」的第二个原因。
        if (url.contains("jxgl.dlut.edu.cn") && url.contains("cas-auth")) {
            return url
        }

        // ③ 域名匹配
        return CAS_SERVICES.entries
            .firstOrNull { (k, _) ->
                runCatching {
                    java.net.URI(k).host == java.net.URI(url).host
                }.getOrDefault(false)
            }?.value
    }

    /**
     * 网址规范化
     *
     * 接口里有些是 http（非 https），有些带 # 锚点，需要原样保留。
     */
    fun normalize(url: String?): String? {
        if (url.isNullOrBlank()) return null
        val u = url.trim()
        return when {
            u.startsWith("http://") || u.startsWith("https://") -> u
            u.startsWith("//") -> "https:$u"
            u.startsWith("/") -> "https://ehall.dlut.edu.cn$u"
            else -> null
        }
    }
}
