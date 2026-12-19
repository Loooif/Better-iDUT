package com.dlut.idut.sports

import java.net.URI
import java.net.URLEncoder
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 体育与健康校园智慧体育平台（iSCP）的地址与签名工具。
 *
 * 平台前端把 DLUT 的部署地址写死成内网 202.118.65.138:8081；
 * 校内可直接访问，校外则通过学校 WebVPN（网瑞达 wengine）访问。
 */
object SportsPlatform {

    const val DIRECT_ORIGIN = "http://202.118.65.138:8081"
    const val WEBVPN_ORIGIN = "https://webvpn.dlut.edu.cn"
    const val WEBVPN_LOGIN = "$WEBVPN_ORIGIN/login?cas_login=true"

    // 平台实际部署在 mobilenew 下（日志中成功的地址都是 /mobilenew/#/index）
    const val PATH_PHYSIQUE = "/mobilenew/#/physica"
    const val PATH_RUN = "/mobilenew/#/extExercise"

    private const val SIGN_KEY = "8d6c5b73a50d4707bd71c93882ddbc8b"
    private const val VPN_KEY = "Wxzxvpn2023key@\$"

    fun directUrl(path: String): String = DIRECT_ORIGIN + path

    fun webVpnUrl(path: String): String = wrap(DIRECT_ORIGIN + path)

    /**
     * 官方 iDUT 的模块点击链路：
     * - websso：在 URL 后追加 ip=service.m.dlut.edu.cn&verify=<verify>；
     * - proxy：在 URL 后追加 token=<verify>；
     * - lightapp/native：原样打开。
     * 这些参数是官方 WhistleUtils.o / b.a.a.b.f.d 里的真实行为。
     */
    fun officialUrl(raw: String, type: String?, verify: String?): String {
        if (verify.isNullOrBlank()) return raw
        return when (type?.lowercase()) {
            "websso" -> buildWithQuery(
                raw,
                listOf(
                    "ip" to "service.m.dlut.edu.cn",
                    "verify" to verify
                )
            )

            "proxy" -> buildWithQuery(raw, listOf("token" to verify))
            else -> raw
        }
    }

    fun isWebVpn(url: String): Boolean = url.startsWith(WEBVPN_ORIGIN)

    /**
     * 在 URL 上追加查询参数。
     *
     * 必须先把 fragment 摘出来再加参数，否则参数会落到 `#` 后面，
     * 服务端收不到（平台用 hash 路由，地址里永远带 `#`）。
     */
    private fun buildWithQuery(raw: String, params: List<Pair<String, String>>): String {
        if (params.isEmpty()) return raw

        val hashAt = raw.indexOf('#')
        val head = if (hashAt < 0) raw else raw.take(hashAt)
        val tail = if (hashAt < 0) "" else raw.substring(hashAt)

        val sb = StringBuilder(head)
        val hasQuery = head.contains('?')
        val needMark = if (!hasQuery) {
            sb.append('?'); true
        } else {
            // 已经以 ? 或 & 结尾时不必再加分隔符
            !(head.endsWith('?') || head.endsWith('&'))
        }

        params.forEachIndexed { idx, (k, v) ->
            if (idx > 0 || needMark) sb.append('&')
            sb.append(URLEncoder.encode(k, "UTF-8"))
                .append('=')
                .append(URLEncoder.encode(v, "UTF-8"))
        }
        return sb.append(tail).toString()
    }

    /**
     * 把内网地址转成 WebVPN 地址。格式与 wengine 前端一致：
     * /http-8081/<hex(iv) + hex(cipher).take(host.length * 2)><path>
     */
    fun wrap(target: String): String {
        return try {
            val uri = URI(target)
            val scheme = uri.scheme?.lowercase() ?: "http"
            val host = uri.host ?: return target
            val port = uri.port
            val path = buildString {
                append(uri.rawPath?.ifBlank { "/" } ?: "/")
                uri.rawQuery?.let { append("?").append(it) }
                uri.rawFragment?.let { append("#").append(it) }
            }
            // AES 分组长度 16，host 不足整块时补 '0'
            val padCount = (16 - host.length % 16) % 16
            val paddedHost = host.padEnd(host.length + padCount, '0')
            val keyBytes = VPN_KEY.toByteArray(Charsets.UTF_8)
            val cipher = Cipher.getInstance("AES/CFB/NoPadding")
            cipher.init(
                Cipher.ENCRYPT_MODE,
                SecretKeySpec(keyBytes, "AES"),
                IvParameterSpec(keyBytes)
            )
            val cipherHex = cipher.doFinal(paddedHost.toByteArray(Charsets.UTF_8)).toHex()
            val encryptedHost = keyBytes.toHex() + cipherHex.take(host.length * 2)
            val portPart = if (port > 0 && port != defaultPort(scheme)) "-$port" else ""
            "$WEBVPN_ORIGIN/$scheme$portPart/$encryptedHost$path"
        } catch (_: Exception) {
            target
        }
    }

    /**
     * 平台前端的签名规则：参数 key 排序后拼成 key=value&...，末尾追加 &key=...，
     * 取 MD5 并转大写。空值、sign 自身不参与签名。
     */
    fun sign(params: Map<String, String?>): String {
        // 规则：排除 sign 自身与空值 → key 升序 → 拼成 k=v&... → 末尾拼 key=密钥 → SHA-1 大写
        //
        // ⚠️ 早先以为是 MD5（32 位），但实测网页发的是 40 位 SHA-1。
        //    extExercise 类接口对签名不敏感所以 MD5 也能过，
        //    mobile/crmTesult/* 会严格校验，必须和网页一致。
        val pairs = params.entries
            .asSequence()
            .filter { it.key != "sign" }
            .filter { !it.value.isNullOrBlank() }
            .sortedBy { it.key }
            .map { "${it.key}=${it.value}" }
            .toList()

        val payload = (pairs + "key=$SIGN_KEY").joinToString("&")
        return sha1(payload).uppercase()
    }

    private fun defaultPort(scheme: String): Int = if (scheme == "https") 443 else 80

    private fun sha1(value: String): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(value.toByteArray(Charsets.UTF_8))
        return digest.toHex()
    }

    private fun ByteArray.toHex(): String {
        val out = StringBuilder(size * 2)
        for (byte in this) out.append(String.format("%02x", byte))
        return out.toString()
    }
}
