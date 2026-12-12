package com.dlut.idut

/**
 * 全局配置
 *
 * LOGIN_URL 已验证可用（能正常登录，并跳转到 i大工 手机版页面）。
 * 其他网址不要猜 —— 用 App 里的「入口探测器」直接抓出来。
 */
object Config {

    /** 登录入口（统一身份认证页）—— 已验证可用，不用改 */
    const val LOGIN_URL = "https://sso.dlut.edu.cn/"

    /** 登录成功后进入的主页 —— 已验证，就是 i大工 自己的移动端页面 */
    const val HOME_URL = "https://i.dlut.edu.cn/"

    /**
     * UA 伪装模式
     *   0 = 纯 iDaGong
     *   1 = 安卓手机 + iDaGong  ★ 已验证有效（页面显示为 i大工 手机版）
     *   2 = 微信浏览器 + iDaGong
     *   3 = 普通 Chrome 手机版
     *   4 = 电脑 Chrome
     */
    const val UA_MODE = 1

    fun userAgent(): String = when (UA_MODE) {
        0 -> "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Mobile Safari/537.36 iDaGong/5.1.0"

        2 -> "Mozilla/5.0 (Linux; Android 14; PJU110 Build/UKQ1.231003.002; wv) " +
                "AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/120.0.6099.144 " +
                "Mobile Safari/537.36 MicroMessenger/8.0.49.2600(0x28003133) " +
                "WeChat/arm64 iDaGong/5.1.0"

        3 -> "Mozilla/5.0 (Linux; Android 14; PJU110) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/120.0.6099.144 Mobile Safari/537.36"

        4 -> "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

        // ★ 恢复为已验证可登录的 UA（去掉 wxwork，之前加它导致登录页打不开）
        else -> "Mozilla/5.0 (Linux; Android 14; PJU110 Build/UKQ1.231003.002) " +
                "AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 " +
                "Chrome/120.0.6099.144 Mobile Safari/537.36 iDaGong/5.1.0"
    }

    /**
     * i大工 H5 主页的四个子页面（已实测可访问，HTTP 200）
     *
     * 这些是 i大工 客户端真正加载的移动端页面，不是你之前看到的电脑版门户。
     * 结构：loginHome.html 是外壳，内嵌四个子页，底部四个 Tab 切换。
     */
    const val H5_BASE = "https://portal.dlut.edu.cn/tp/resource/defaults/html/h5"

    const val H5_HOME = "$H5_BASE/loginHome.html"      // 外壳（含底部导航）
    const val H5_SERVICE = "$H5_BASE/service.html"      // 事务（全部应用）
    const val H5_MY = "$H5_BASE/my.html"                // 我的

    /**
     * 应用入口列表
     *
     * 都是已验证的 i大工 内页地址，不需要再去抓包。
     */
    val APPS: List<WebApp> = listOf(
        WebApp("智慧大工", H5_HOME, "主页", true),
        WebApp("全部应用", H5_SERVICE, "应用", true),
        WebApp("个人中心", H5_MY, "我的", true)
    )

    /** 探测器的起始地址 —— 用登录页，登录后会自动跳进 i大工 内页 */
    const val EXPLORE_URL = LOGIN_URL
}

/**
 * @param verified 网址是否已验证。未验证的界面会标灰点。
 */
data class WebApp(
    val name: String,
    val url: String,
    val tag: String,
    val verified: Boolean = false
)
