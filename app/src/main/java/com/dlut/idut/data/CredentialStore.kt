package com.dlut.idut.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * 账号密码安全存储
 *
 * 【为什么需要存密码】
 *   i大工 官方客户端（MyDUT）能"永不掉线 + 顶掉其他客户端"，
 *   核心就是它保存了 `pword`（账号+密码的加密凭据）。
 *   票据过期时用它重新走一遍 CAS 登录，从而重建会话。
 *
 *   我们复刻同样的思路：保存账号密码，用于随时重新登录。
 *
 * 【安全措施】
 *   1. 用 Android Keystore 生成 AES-256 密钥（硬件级保护，密钥不出安全芯片）
 *   2. 用 AES/GCM 加密（带完整性校验，防篡改）
 *   3. IV 与密文一起存，每次加密随机生成
 *   4. 密钥绑定设备 + 应用，无法导出到其他设备
 *   5. 用户退出登录时彻底清除
 *
 * 【风险提示】
 *   密码在设备上以加密形式存在。若设备被 root 且攻击者拿到 Keystore，
 *   或用户设备被物理控制，仍存在风险。这是"免密登录"能力的固有代价。
 *   用户可在「我的 → 安全」中随时清除。
 */
object CredentialStore {

    private const val TAG = "IDUT_CRED"
    private const val PREFS = "cred_secure"
    private const val KEY_ALIAS = "idut_cred_key"
    private const val KEY_USER = "u_enc"
    private const val KEY_PASS = "p_enc"
    private const val KEY_IV_USER = "u_iv"
    private const val KEY_IV_PASS = "p_iv"
    private const val KEY_ENABLED = "enabled"
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_BITS = 128

    /** 获取或创建 Keystore 中的 AES 密钥 */
    private fun getKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (ks.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let {
            return it.secretKey
        }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        gen.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    private fun encrypt(plain: String): Pair<String, String>? = runCatching {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getKey())
        val iv = cipher.iv
        val enc = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        Base64.encodeToString(enc, Base64.NO_WRAP) to
                Base64.encodeToString(iv, Base64.NO_WRAP)
    }.onFailure { Log.e(TAG, "加密失败", it) }.getOrNull()

    private fun decrypt(encB64: String, ivB64: String): String? = runCatching {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(
            Cipher.DECRYPT_MODE,
            getKey(),
            GCMParameterSpec(GCM_TAG_BITS, Base64.decode(ivB64, Base64.NO_WRAP))
        )
        val dec = cipher.doFinal(Base64.decode(encB64, Base64.NO_WRAP))
        String(dec, Charsets.UTF_8)
    }.onFailure { Log.e(TAG, "解密失败", it) }.getOrNull()

    /** 保存账号密码（用户勾选"记住密码"时才调用） */
    fun save(context: Context, username: String, password: String): Boolean {
        val u = encrypt(username) ?: return false
        val p = encrypt(password) ?: return false
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_USER, u.first)
            .putString(KEY_IV_USER, u.second)
            .putString(KEY_PASS, p.first)
            .putString(KEY_IV_PASS, p.second)
            .putBoolean(KEY_ENABLED, true)
            .apply()
        Log.i(TAG, "凭证已加密保存")
        return true
    }

    /** 读取账号密码 */
    fun load(context: Context): Pair<String, String>? {
        val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!sp.getBoolean(KEY_ENABLED, false)) return null
        val uEnc = sp.getString(KEY_USER, null) ?: return null
        val uIv = sp.getString(KEY_IV_USER, null) ?: return null
        val pEnc = sp.getString(KEY_PASS, null) ?: return null
        val pIv = sp.getString(KEY_IV_PASS, null) ?: return null

        val u = decrypt(uEnc, uIv) ?: return null
        val p = decrypt(pEnc, pIv) ?: return null
        return u to p
    }

    /** 是否已保存 */
    fun has(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_ENABLED, false)

    /**
     * 完整清除账号相关的所有数据（切换账号时调用）
     *
     * 清理范围：
     *   - 本存储中的加密凭证
     *   - 所有 WebView Cookie（含 CASTGC / accessToken / 微哨 openid）
     *   - token、缓存、周次等偏好设置
     *
     * 目的：避免换账号后旧账号的 openid / 会话残留导致串号。
     */
    fun clearAll(context: Context) {
        // 1. 凭证
        clear(context)

        // 2. WebView Cookie 全清
        runCatching {
            val cm = android.webkit.CookieManager.getInstance()
            cm.removeAllCookies(null)
            cm.flush()
        }

        // 3. 应用偏好
        runCatching {
            context.getSharedPreferences("auth", Context.MODE_PRIVATE)
                .edit().clear().apply()
            context.getSharedPreferences("session_prefs", Context.MODE_PRIVATE)
                .edit().clear().apply()
            context.getSharedPreferences("cookie_backup", Context.MODE_PRIVATE)
                .edit().clear().apply()
        }

        // 4. 首页缓存
        runCatching { HomeCache.invalidate() }

        Log.i(TAG, "已完整清除账号数据")
    }

    /** 彻底清除（包括 Keystore 中的密钥） */
    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
        runCatching {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            if (ks.containsAlias(KEY_ALIAS)) ks.deleteEntry(KEY_ALIAS)
        }.onFailure { Log.w(TAG, "删除密钥失败", it) }
        Log.i(TAG, "凭证已清除")
    }
}
