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

    private const val A_MIN_LEN = 7
    private const val A_MAX_LEN = 12
    private const val KEY_INDEX_MOD = 128
    private const val HMAC_ALGORITHM = "HmacSHA256"
    private const val HEADER_VERSION = "0.1.0"
    private const val HEX_DIGITS = "0123456789abcdef"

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
        val nonce = newNonce()
        val ts = currentTimestamp()
        val a = randomA()

        // 签名输入：编码后的参数 + timestamp + nonce，用变形后的 a 当 key
        val signingPayload = encodeForSigning(rawParams) + "&timestamp=" + ts + "&nonce=" + nonce
        val signature = hmacSha256(signingPayload, mutateA(a))

        val headers = linkedMapOf(
            "nonce" to nonce,
            "timestamp" to ts.toString(),
            "local_timestamp" to localTimestamp(ts),
            "version" to HEADER_VERSION,
            "a" to a,
            "sign" to signature
        )
        headers.forEach { (name, value) -> connection.setRequestProperty(name, value) }
    }

    /** 32 位无连字符的随机串 */
    private fun newNonce(): String = UUID.randomUUID().toString().replace("-", "")

    /**
     * 当前应该用的秒级时间戳。
     *
     * 拿到过服务端时间就以「服务端时间 + 已过秒数」为准 ——
     * 手机本地时钟偏几分钟是常事，直接用本地时间签名会被网关拒绝。
     * elapsed < systemClockTimestamp 说明设备重启过，校准失效，退回本地时间。
     */
    private fun currentTimestamp(): Long {
        val localNow = System.currentTimeMillis() / 1000
        val elapsed = SystemClock.elapsedRealtime() / 1000

        if (serverTimestamp <= 0L || elapsed < systemClockTimestamp) return localNow
        return serverTimestamp + (elapsed - systemClockTimestamp)
    }

    /** local_timestamp 头：`服务端ts-已过秒-记录时秒-本地ts-最终ts` 五段式 */
    private fun localTimestamp(ts: Long): String {
        val elapsed = SystemClock.elapsedRealtime() / 1000
        val local = System.currentTimeMillis() / 1000
        return listOf(serverTimestamp, elapsed, systemClockTimestamp, local, ts)
            .joinToString("-")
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
        val length = Random.nextInt(A_MIN_LEN, A_MAX_LEN + 1)
        // 至少 1 个特殊字符，其余从字母数字里取
        val specialCount = Random.nextInt(1, length + 1)

        val buf = StringBuilder(length)
        repeat(length - specialCount) {
            buf.append(ALNUM[Random.nextInt(ALNUM.length)])
        }
        repeat(specialCount) {
            buf.append(SPECIAL[Random.nextInt(SPECIAL.length)])
        }
        // 打乱后再确认真的含特殊字符
        val shuffled = buf.toList().shuffled().joinToString("")
        return if (shuffled.any { it in SPECIAL }) shuffled else shuffled + SPECIAL[0]
    }

    /** 把奇数位替换成 SIGN_KEY_B64 的字符，作为 HMAC key */
    /**
     * 把 a 的奇数位（1、3、5…）替换成 SIGN_KEY_B64 对应位置的字符，
     * 拼出来的就是这次请求的 HMAC key。
     */
    private fun mutateA(a: String): String {
        val out = a.toCharArray()
        for (idx in out.indices) {
            if (idx % 2 == 1) {
                out[idx] = SIGN_KEY_B64[out[idx].code % KEY_INDEX_MOD]
            }
        }
        return String(out)
    }

    /** 签名输入前要做的百分号编码，只涉及三个字符 */
    private fun encodeForSigning(value: String): String = value
        .replace("+", "%20")
        .replace("*", "%2A")
        .replace(".", "%2E")

    private fun hmacSha256(value: String, key: String): String {
        val mac = Mac.getInstance(HMAC_ALGORITHM)
        mac.init(SecretKeySpec(key.toByteArray(Charsets.UTF_8), HMAC_ALGORITHM))
        return mac.doFinal(value.toByteArray(Charsets.UTF_8)).toHexLower()
    }

    private fun ByteArray.toHexLower(): String =
        buildString(size * 2) {
            for (b in this@toHexLower) {
                val v = b.toInt() and 0xFF
                append(HEX_DIGITS[v ushr 4])
                append(HEX_DIGITS[v and 0x0F])
            }
        }
}
