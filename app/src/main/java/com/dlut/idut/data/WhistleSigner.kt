package com.dlut.idut.data

import android.os.SystemClock
import org.json.JSONObject
import java.net.HttpURLConnection
import java.util.UUID
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.random.Random

/**
 * 微哨接口请求签名
 *
 * 【为什么需要】
 *   学校网关要求所有 whistlenew 请求带官方签名。没有签名时，
 *   即使参数完全正确、密码也正确，网关也会返回 94003（账号密码错误）
 *   或 401「a is empty」。
 *
 * 【签名规则】（逆向自官方 APK 的 HttpRequest）
 *   每个请求加 6 个 Header：
 *     nonce            32 位随机 hex
 *     timestamp        秒级时间戳（优先用服务端下发的，做偏移校准）
 *     local_timestamp  "$serverTs-$elapsed-$sysClockTs-$nowTs-$timestamp"
 *     version          "0.1.0"
 *     a                7~12 位随机串，至少含 1 个特殊字符
 *     sign             HMAC-SHA256(参数原文 + "×tamp=" + ts + "&nonce=" + nonce, key)
 *
 *   其中 key 不是固定的：把 a 的奇数位替换成 SIGN_KEY_B64 的字符，作为 HMAC 的 key。
 *   参数原文里的 + * . 需要先做百分号编码。
 */
object WhistleSigner {

    private const val SIGN_KEY_B64 =
        "MFwwDQYJKoZIhvcNAQEBBQADSwAwSAJBAK6MFlsZVUZkfIqXK34Yp9feL+RQBwc5SpFDV7UlTyTk" +
                "+H/1dp6rQ+R8jtv4JIODGZO4B0C/dVjSKdbiQKMGskcCAwEAAQ=="

    private const val ALNUM =
        "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ"
    private const val SPECIAL = "~;<@#:>%^"

    /** 服务端时间校准 */
    @Volatile
    private var serverTimestamp: Long = 0L

    @Volatile
    private var systemClockTimestamp: Long = 0L

    /**
     * 给连接加上签名 Header
     *
     * @param rawParams 未编码的原始参数串（用于计算签名）
     */
    fun apply(connection: HttpURLConnection, rawParams: String) {
        val nonce = UUID.randomUUID().toString().replace("-", "")
        val now = System.currentTimeMillis() / 1000
        val elapsed = SystemClock.elapsedRealtime() / 1000

        val timestamp = if (serverTimestamp <= 0L || elapsed < systemClockTimestamp) {
            now
        } else {
            serverTimestamp + (elapsed - systemClockTimestamp)
        }

        val localTimestamp =
            "$serverTimestamp-$elapsed-$systemClockTimestamp-${System.currentTimeMillis() / 1000}-$timestamp"

        val a = randomA()
        val signKey = mutateA(a)
        // 注意：这里必须是 & 不是 ×（HTML 里的 &times; 会被渲染成 ×）
        val signInput = t(rawParams) + "&timestamp=" + timestamp + "&nonce=" + nonce
        val sign = hmacSha256(signInput, signKey)

        connection.setRequestProperty("nonce", nonce)
        connection.setRequestProperty("timestamp", timestamp.toString())
        connection.setRequestProperty("local_timestamp", localTimestamp)
        connection.setRequestProperty("version", "0.1.0")
        connection.setRequestProperty("a", a)
        connection.setRequestProperty("sign", sign)
    }

    /** 用响应里的 timestamp 校准本地时钟 */
    fun updateServerTime(json: JSONObject?) {
        val millis = json?.optLong("timestamp", 0L) ?: 0L
        if (millis > 0L) {
            serverTimestamp = millis / 1000L
            systemClockTimestamp = SystemClock.elapsedRealtime() / 1000L
        }
    }

    /** 生成 7~12 位、至少含一个特殊字符的随机串 */
    private fun randomA(): String {
        while (true) {
            val total = Random.nextInt(7, 13)
            val specials = Random.nextInt(1, total + 1)
            val chars = ArrayList<Char>(total)
            repeat(total - specials) { chars.add(ALNUM[Random.nextInt(ALNUM.length)]) }
            repeat(specials) { chars.add(SPECIAL[Random.nextInt(SPECIAL.length)]) }
            chars.shuffle()
            val a = chars.joinToString("")
            if (a.any { it in SPECIAL }) return a
        }
    }

    /** 把奇数位替换成 SIGN_KEY_B64 的字符，作为 HMAC key */
    private fun mutateA(a: String): String {
        val chars = a.toCharArray()
        var i = 1
        while (i < chars.size) {
            chars[i] = SIGN_KEY_B64[chars[i].code % 128]
            i += 2
        }
        return String(chars)
    }

    /** 参数原文的百分号编码（只处理 + * .） */
    private fun t(value: String): String =
        value.replace("+", "%20").replace("*", "%2A").replace(".", "%2E")

    private fun hmacSha256(value: String, key: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        return mac.doFinal(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }
}
