package com.dlut.idut.data

import android.webkit.CookieManager

/**
 * 登录态诊断
 *
 * i大工 的鉴权流程（从 common.js 反推）：
 *   1. 服务端在登录成功后写入 Cookie: accessToken=JWT
 *   2. 前端每次请求都带 Authorization: Bearer <accessToken>
 *   3. JWT 的 payload 段（split('.')[1]）base64 解出来是用户信息
 *
 * 这个诊断工具用来确认：登录后 accessToken 到底有没有、在哪个域。
 */
object AuthDiagnostics {

    /**
     * 检查所有相关域的 Cookie，返回可读报告
     */
    fun checkAll(): String {
        val cm = CookieManager.getInstance()
        val sb = StringBuilder()

        val domains = listOf(
            "https://sso.dlut.edu.cn",
            "https://portal.dlut.edu.cn",
            "https://apim.dlut.edu.cn",
            "https://jxgl.dlut.edu.cn",
            "http://jxgl.dlut.edu.cn",
            "https://i.dlut.edu.cn",
            "https://lightapp.m.dlut.edu.cn",
            "https://ehall.dlut.edu.cn"
        )

        var hasTokenAnywhere = false

        domains.forEach { d ->
            val raw = cm.getCookie(d) ?: ""
            sb.append("【").append(d).append("】\n")
            if (raw.isBlank()) {
                sb.append("  （无 Cookie）\n\n")
                return@forEach
            }

            val pairs = raw.split(";").map { it.trim() }.filter { it.contains("=") }
            sb.append("  共 ").append(pairs.size).append(" 个\n")

            pairs.forEach { p ->
                val name = p.substringBefore("=")
                val value = p.substringAfter("=", "")

                val lower = name.lowercase()
                val isKey = lower.contains("token") || lower.contains("auth") ||
                        lower.contains("ticket") || lower.contains("session") ||
                        lower.contains("castgc") || lower.contains("jsessionid")

                if (isKey) {
                    if (lower.contains("token")) hasTokenAnywhere = true
                    sb.append("  ★ ").append(name).append(" = ")
                        .append(maskToken(value)).append("\n")
                    // 如果是 JWT，尝试解出 payload
                    if (value.count { it == '.' } == 2) {
                        sb.append("     [JWT] ").append(decodeJwtPayload(value)).append("\n")
                    }
                } else if (pairs.size <= 12) {
                    sb.append("    ").append(name).append(" = ")
                        .append(value.take(20)).append("\n")
                }
            }
            sb.append("\n")
        }

        sb.append("=".repeat(40)).append("\n")
        sb.append(
            if (hasTokenAnywhere) "✓ 找到了 token 类 Cookie"
            else "✗ 没有任何 token 类 Cookie —— 说明登录态没写入"
        )

        return sb.toString()
    }

    /** 部分脱敏：保留前 12 位和后 6 位 */
    private fun maskToken(v: String): String {
        if (v.length <= 24) return v
        return v.take(12) + "..." + v.takeLast(6) + " (len=${v.length})"
    }

    /** 解 JWT 的 payload 段 */
    fun decodeJwtPayload(token: String): String {
        return runCatching {
            val parts = token.split(".")
            if (parts.size != 3) return "（不是标准 JWT）"
            var payload = parts[1].replace('-', '+').replace('_', '/')
            while (payload.length % 4 != 0) payload += "="
            val decoded = android.util.Base64.decode(payload, android.util.Base64.NO_WRAP)
            val text = String(decoded, Charsets.UTF_8)
            // 只取关键字段，避免信息过载
            val json = org.json.JSONObject(text)
            val keys = json.keys().asSequence().toList()
            val important = listOf(
                "userId", "userName", "account", "name", "realName",
                "exp", "iat", "schoolId", "role", "sub"
            )
            val sb = StringBuilder("{")
            important.forEach { k ->
                if (json.has(k)) {
                    sb.append(k).append("=").append(json.opt(k)).append(", ")
                }
            }
            if (sb.length <= 1) {
                sb.append("keys=").append(keys.take(10).joinToString(","))
            } else {
                sb.setLength(sb.length - 2)
            }
            sb.append("}")
            sb.toString()
        }.getOrElse { "解析失败: ${it.message}" }
    }
}
