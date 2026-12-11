package com.dlut.idut.data

import android.content.Context
import android.os.Build
import android.provider.Settings
import android.util.Base64
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.KeyFactory
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher

/**
 * 账号登录（复刻官方 i大工 的 userLoginCas 流程）
 *
 * 【这是"能顶掉 i大工"的登录方式】
 *   官方 App 有两种登录：
 *     ① 账号登录（本类）—— 功能完整，但不能与官方 i大工 同时登录
 *     ② 网页登录（CAS） —— 可与官方共存，但部分功能不可用
 *
 *   要让原版 i大工 下线，必须用 ①。
 *
 * 【接口】
 *   GET https://service.m.dlut.edu.cn/whistlenew/index.php
 *       ?m=user&a=userLoginCas
 *       &school=dlut
 *       &student_number=学号
 *       &password=RSA加密后的密码
 *       &client_id=ANDROID_ID
 *       &device_type=android&app_version=3.3.12
 *       &uid=0&platform=android&city_id=10
 *       &equipment_type=phone&os_version=&phone_type=
 *       &stu_identity=&verfiy_image_code=&identity=
 *   Header 需带 WhistleSigner 签名，否则网关会误判密码错误。
 *
 * 【返回】
 *   data.my_info.skey  → 写入 whistlekey Cookie
 *   data.verify        → lightapp 接口令牌（玉兰卡余额靠它）
 *   data.tgtinfo       → 各业务域 CAS Cookie
 *   data.pword         → checkCasService 换票令牌
 */
object WhistleAuth {

    private const val TAG = "IDUT_WHISTLE"
    private const val BASE = "https://service.m.dlut.edu.cn/whistlenew/index.php"

    /** 官方硬编码的 RSA 公钥（用于加密密码） */
    private const val RSA_PUBLIC_KEY =
        "MIGfMA0GCSqGSIb3DQEBAQUAA4GNADCBiQKBgQC56WdUBaNlw4hSWqmccMHk/1u1L4KGch60ewyB0TdLD80hNfuoP8ddXv" +
                "+Ql5de5fmMrlHoX9+fSlCsO7J0/fcDl2GjpgpgBT1wdEPBis4sGmAGzAJ+prIJxjXVmpJFl3ldzqzqA2LGGS/nASPZP" +
                "/z9zhKDv1Z2BFj62RjNSgXIkQIDAQAB"

    /** 服务端靠 PHPSESSID 绑定验证码会话，需手动维持 */
    @Volatile
    private var sessionCookie: String = ""

    private fun applyCookie(c: HttpURLConnection) {
        if (sessionCookie.isNotBlank()) c.setRequestProperty("Cookie", sessionCookie)
    }

    private fun rememberCookie(c: HttpURLConnection) {
        val setCookies = c.headerFields.entries
            .firstOrNull { it.key.equals("Set-Cookie", ignoreCase = true) }
            ?.value.orEmpty()
        val pairs = setCookies.mapNotNull { raw ->
            raw.substringBefore(';').trim().takeIf { it.contains('=') }
        }
        if (pairs.isNotEmpty()) sessionCookie = pairs.joinToString("; ")
    }

    /** 登录结果 */
    data class LoginResult(
        val skey: String,
        val name: String?,
        val studentNumber: String?,
        val tgtJson: String?,
        val verify: String?,
        val identity: String?,
        val userId: String?,
        val pword: String?,
        /**
         * 响应里的 expires_skey，单位**小时**。
         *
         * 有了它才能做「用过一半就续期」—— 不知道有效期就只能瞎猜。
         * 官方默认 7 小时，字段缺失时为 null，由 WhistleSession 兜底。
         */
        val skeyExpiresHours: Int? = null
    )

    class LoginException(message: String) : Exception(message)

    /** 需要图形验证码 */
    class CaptchaRequiredException(val imageBase64: String) : Exception("需要图片验证码")

    /** RSA 加密密码 */
    fun encryptPassword(password: String): String {
        val keyBytes = Base64.decode(RSA_PUBLIC_KEY, Base64.DEFAULT)
        val publicKey = KeyFactory.getInstance("RSA")
            .generatePublic(X509EncodedKeySpec(keyBytes))
        val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
        cipher.init(Cipher.ENCRYPT_MODE, publicKey)
        return Base64.encodeToString(
            cipher.doFinal(password.toByteArray(Charsets.UTF_8)),
            Base64.NO_WRAP
        )
    }

    /**
     * 免密换票（checkCasService）
     *
     * 官方不保活，而是在打开网页前检查票据年龄，
     * 超过第一张票 expire/2 就换一张新票。
     * 换票只带 tgtinfo、pword、学号，**不需要密码**。
     *
     * GET m=user&a=checkCasService&tgtinfo=&pword=&student_number=
     *
     * @return 新的 tgtinfo JSON（失败返回 null）
     */
    suspend fun checkCasService(
        context: Context,
        studentNumber: String,
        tgtinfo: String,
        pword: String
    ): String? = withContext(Dispatchers.IO) {
        val params = linkedMapOf(
            "m" to "user",
            "a" to "checkCasService",
            "school" to "dlut",
            "student_number" to studentNumber,
            "tgtinfo" to tgtinfo,
            "pword" to pword,
            "device_type" to "android",
            "app_version" to "3.3.12",
            "uid" to "0",
            "platform" to "android",
            "city_id" to "10"
        )

        val query = params.entries.joinToString("&") {
            "${it.key}=${URLEncoder.encode(it.value, "UTF-8").replace("+", "%20")}"
        }

        val conn = (URL("$BASE?$query").openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 20_000
            requestMethod = "GET"
            setRequestProperty("User-Agent", "Android/${Build.VERSION.RELEASE}")
            setRequestProperty("Accept", "application/json")
            applyCookie(this)
            WhistleSigner.apply(this, query)
        }

        val body = runCatching {
            conn.inputStream.bufferedReader().use { it.readText() }
        }.getOrElse {
            conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
        }
        conn.disconnect()

        val json = runCatching { JSONObject(body) }.getOrNull()
            ?: return@withContext null
        WhistleSigner.updateServerTime(json)

        val code = json.optInt("errcode", -1)
        val data = json.optJSONObject("data")

        if (code == 401 || data?.optInt("code") == 401) {
            Log.w(TAG, "checkCasService: pword 已过期，需重新登录")
            return@withContext null
        }
        if (code != 0) {
            Log.w(TAG, "checkCasService 失败: ${json.optString("errmsg")} ($code)")
            return@withContext null
        }

        val newTgt = data?.optJSONArray("tgtinfo")?.toString()
            ?: data?.optString("tgtinfo")?.takeIf { it.startsWith("[") }
        if (newTgt != null) Log.i(TAG, "✓ 免密换票成功")
        newTgt
    }

    /** 获取一张新的验证码图片（Base64） */
    suspend fun fetchCaptcha(context: Context, studentNumber: String): String =
        withContext(Dispatchers.IO) {
            val body = listOf(
                "verfiy_image_code" to "",
                "type" to "1",
                "student_number" to studentNumber,
                "school" to "dlut",
                "device_type" to "android",
                "platform" to "android",
                "uid" to "0",
                "city_id" to "10"
            ).joinToString("&") {
                "${it.first}=${URLEncoder.encode(it.second, "UTF-8")}"
            }

            val conn = (URL("$BASE?m=user&a=checkVerifyImageCode").openConnection()
                    as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 15_000
                requestMethod = "POST"
                doOutput = true
                setRequestProperty(
                    "Content-Type",
                    "application/x-www-form-urlencoded; charset=UTF-8"
                )
                setRequestProperty("User-Agent", "okhttp/4.12.0")
                setRequestProperty("Accept", "application/json")
                applyCookie(this)
                WhistleSigner.apply(this, body)
            }

            val text = try {
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                rememberCookie(conn)
                conn.inputStream.bufferedReader().use { it.readText() }
            } catch (e: Exception) {
                rememberCookie(conn)
                conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
            } finally {
                conn.disconnect()
            }

            runCatching {
                JSONObject(text).optJSONObject("data")?.optString("image").orEmpty()
            }.getOrDefault("")
        }

    /**
     * 登录
     *
     * @param captchaCode 图形验证码（首次为空）
     */
    suspend fun login(
        context: Context,
        studentNumber: String,
        password: String,
        captchaCode: String = ""
    ): LoginResult = withContext(Dispatchers.IO) {
        val clientId = Settings.Secure.getString(
            context.contentResolver, Settings.Secure.ANDROID_ID
        ) ?: ""

        val params = linkedMapOf(
            "m" to "user",
            "a" to "userLoginCas",
            "school" to "dlut",
            "student_number" to studentNumber,
            "password" to encryptPassword(password),
            "client_id" to clientId,
            "device_type" to "android",
            "app_version" to "3.3.12",
            "uid" to "0",
            "platform" to "android",
            "city_id" to "10",
            "equipment_type" to "phone",
            "os_version" to Build.VERSION.RELEASE.orEmpty(),
            "phone_type" to Build.MODEL.orEmpty(),
            "stu_identity" to "",
            "verfiy_image_code" to captchaCode,
            "identity" to ""
        )

        val query = params.entries.joinToString("&") {
            "${it.key}=${URLEncoder.encode(it.value, "UTF-8").replace("+", "%20")}"
        }

        val conn = (URL("$BASE?$query").openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 25_000
            requestMethod = "GET"
            setRequestProperty("User-Agent", "Android/${Build.VERSION.RELEASE}")
            setRequestProperty("Accept", "application/json")
            applyCookie(this)
            // 关键：没有签名，网关会把正确密码也判成 94003
            WhistleSigner.apply(this, query)
        }

        // 注意：HTTP 4xx/5xx 时 inputStream 会抛 FileNotFoundException，
        // 必须改用 errorStream 读响应体，否则会把"服务器返回了错误"
        // 误判成"连不上服务器"。
        val body = try {
            rememberCookie(conn)
            val code = conn.responseCode
            Log.i(TAG, "登录响应码: $code")

            val raw = if (code in 200..299) {
                runCatching { conn.inputStream }.getOrNull()
            } else {
                conn.errorStream
            }
            val text = raw?.bufferedReader()?.use { it.readText() }.orEmpty()

            if (text.isBlank() && code !in 200..299) {
                Log.w(TAG, "响应体为空，HTTP $code")
            }
            text
        } catch (e: Exception) {
            rememberCookie(conn)
            Log.e(TAG, "读取响应异常: ${e.javaClass.simpleName} ${e.message}", e)
            throw LoginException(
                "连接失败：${e.javaClass.simpleName} ${e.message.orEmpty().take(60)}"
            )
        } finally {
            conn.disconnect()
        }
        Log.i(TAG, "登录响应体: ${body.take(300)}")

        if (body.isBlank()) {
            throw LoginException("服务器返回为空，请稍后重试")
        }

        val json = runCatching { JSONObject(body) }
            .getOrElse { throw LoginException("服务器返回异常：${body.take(120)}") }

        WhistleSigner.updateServerTime(json)

        val code = json.optInt("errcode", json.optInt("status", -1))
        if (code != 0) {
            val image = json.optJSONObject("data")?.optString("image").orEmpty()
            if (code == 60061) throw CaptchaRequiredException(image)

            val message = json.optString("errmsg").takeIf { it.isNotBlank() } ?: when (code) {
                94003 -> "用户名或密码有误，请重新输入"
                60080 -> "学校代码识别失败，请稍后重试"
                401 -> "账号或密码不正确"
                404 -> "学校服务器暂时不可用，请稍后再试"
                else -> "登录失败（错误码 $code）"
            }
            throw LoginException(message)
        }

        val data = json.optJSONObject("data") ?: throw LoginException("登录失败：返回数据为空")
        val info = data.optJSONObject("my_info") ?: data
        val skey = info.optString("skey")
        if (skey.isBlank()) throw LoginException("登录失败：没有拿到 skey")

        val verify = data.optString("verify").takeIf { it.isNotBlank() }
            ?: info.optString("verify").takeIf { it.isNotBlank() }

        val result = LoginResult(
            skey = skey,
            name = info.optString("name").takeIf { it.isNotBlank() },
            studentNumber = info.optString("student_number").takeIf { it.isNotBlank() }
                ?: studentNumber,
            tgtJson = data.optJSONArray("tgtinfo")?.toString(),
            verify = verify,
            identity = info.optString("identity").takeIf { it.isNotBlank() },
            userId = info.optString("user_id").takeIf { it.isNotBlank() },
            pword = data.optString("pword").takeIf { it.isNotBlank() }
                ?: info.optString("pword").takeIf { it.isNotBlank() },
            // expires_skey 在不同版本里可能是数字也可能是字符串，两种都认
            skeyExpiresHours = run {
                val a = data.optInt("expires_skey", -1).takeIf { it > 0 }
                val b = info.optInt("expires_skey", -1).takeIf { it > 0 }
                val c = data.optString("expires_skey").trim().toIntOrNull()?.takeIf { it > 0 }
                a ?: b ?: c
            }
        )

        Log.i(TAG, "✓ 账号登录成功 skey=${skey.take(20)}… verify=${verify?.take(16)}…")
        result
    }
}
