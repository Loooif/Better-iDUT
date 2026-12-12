package com.dlut.idut.ui

import android.util.Base64
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dlut.idut.data.WhistleAuth
import kotlinx.coroutines.launch

/**
 * 账号登录页（复刻官方 i大工 的账号登录）
 *
 * 【与网页登录的区别】
 *   账号登录：学号 + 密码 → 换 skey + verify + TGT
 *             功能完整（玉兰卡、校园跑、体测都能用）
 *             但会让官方 i大工 下线
 *
 *   网页登录：走 CAS 统一认证
 *             可与官方 i大工 共存，但部分原生功能不可用
 *
 * 【验证码】
 *   学校检测到异常登录时会要求图形验证码（错误码 60061），
 *   此时服务端会下发一张图片，用户输入后重新提交。
 */
@Composable
fun AccountLoginScreen(
    onSuccess: () -> Unit,
    onUseWebLogin: () -> Unit,
    onCancel: (() -> Unit)? = null
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()

    var studentId by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var captchaCode by remember { mutableStateOf("") }
    var captchaImage by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }

    fun doLogin() {
        if (studentId.isBlank() || password.isBlank()) {
            error = "请填写学号和密码"
            return
        }
        error = ""
        loading = true
        scope.launch {
            try {
                val r = WhistleAuth.login(
                    context = context,
                    studentNumber = studentId.trim(),
                    password = password,
                    captchaCode = captchaCode.trim()
                )

                // 保存登录态
                com.dlut.idut.data.WhistleSession.save(context, r)
                com.dlut.idut.data.HomeCache.invalidate()
                loading = false
                onSuccess()
            } catch (e: WhistleAuth.CaptchaRequiredException) {
                loading = false
                captchaImage = e.imageBase64
                captchaCode = ""
                error = "请填写图片验证码"
            } catch (e: WhistleAuth.LoginException) {
                loading = false
                error = e.message ?: "登录失败"
            } catch (e: Exception) {
                loading = false
                error = "登录异常：${e.message}"
            }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 28.dp)
    ) {
        Spacer(Modifier.height(56.dp))

        Text(
            "账号登录",
            fontSize = 26.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onBackground
        )
        Spacer(Modifier.height(6.dp))
        Text(
            "用统一身份认证账号登录，解锁玉兰卡、校园跑、体测等全部功能",
            fontSize = 13.sp,
            lineHeight = 19.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(Modifier.height(28.dp))

        OutlinedTextField(
            value = studentId,
            onValueChange = { studentId = it; error = "" },
            label = { Text("学号", fontSize = 13.sp) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Number,
                imeAction = ImeAction.Next
            ),
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp)
        )

        Spacer(Modifier.height(12.dp))

        OutlinedTextField(
            value = password,
            onValueChange = { password = it; error = "" },
            label = { Text("密码", fontSize = 13.sp) },
            singleLine = true,
            visualTransformation = if (showPassword) VisualTransformation.None
            else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Password,
                imeAction = ImeAction.Done
            ),
            trailingIcon = {
                IconButton(onClick = { showPassword = !showPassword }) {
                    Icon(
                        if (showPassword) Icons.Filled.VisibilityOff
                        else Icons.Filled.Visibility,
                        "切换密码可见",
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp)
        )

        // 验证码（仅在服务端要求时出现）
        captchaImage?.let { b64 ->
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = captchaCode,
                    onValueChange = { captchaCode = it; error = "" },
                    label = { Text("验证码", fontSize = 13.sp) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp)
                )
                Spacer(Modifier.width(10.dp))
                Box(
                    Modifier
                        .size(width = 108.dp, height = 52.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(com.dlut.idut.ui.theme.fillGray())
                        .clickable {
                            scope.launch {
                                val img = WhistleAuth.fetchCaptcha(context, studentId.trim())
                                captchaImage = img.takeIf { it.isNotBlank() }
                                captchaCode = ""
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    val bmp = remember(b64) {
                        runCatching {
                            val clean = b64.substringAfter("base64,")
                            val bytes = Base64.decode(clean, Base64.DEFAULT)
                            android.graphics.BitmapFactory
                                .decodeByteArray(bytes, 0, bytes.size)
                        }.getOrNull()
                    }
                    if (bmp != null) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "验证码",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(
                            Icons.Filled.Refresh, "换一张",
                            Modifier.size(20.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "看不清？点图片换一张",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "换一张",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clickable {
                        scope.launch {
                            val img = WhistleAuth.fetchCaptcha(context, studentId.trim())
                            captchaImage = img.takeIf { it.isNotBlank() }
                            captchaCode = ""
                        }
                    }
                )
            }
        }

        if (error.isNotBlank()) {
            Spacer(Modifier.height(10.dp))
            Text(error, fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
        }

        Spacer(Modifier.height(22.dp))

        Button(
            onClick = { doLogin() },
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
            shape = RoundedCornerShape(12.dp),
            enabled = !loading
        ) {
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary
                )
                Spacer(Modifier.width(10.dp))
                Text("正在登录…", fontSize = 15.sp)
            } else {
                Text("登录", fontSize = 15.sp, fontWeight = FontWeight.Medium)
            }
        }

        Spacer(Modifier.height(14.dp))

        Text(
            "选择网页登录",
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .clickable { onUseWebLogin() }
        )

        Spacer(Modifier.height(22.dp))

        // 两种方式对比
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = com.dlut.idut.ui.theme.fillGray()
        ) {
            Column(Modifier.padding(14.dp)) {
                Text(
                    "两种登录方式",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "· 账号登录：解锁全部功能（玉兰卡、校园跑、体质测评），" +
                            "但会让官方 i大工 退出登录。",
                    fontSize = 11.sp,
                    lineHeight = 17.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(5.dp))
                Text(
                    "· 网页登录：可与官方 i大工 同时在线，" +
                            "但部分功能（校园跑、体测等）可能无法使用。",
                    fontSize = 11.sp,
                    lineHeight = 17.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        onCancel?.let {
            Spacer(Modifier.height(16.dp))
            Text(
                "取消",
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .clickable { it() }
            )
        }

        Spacer(Modifier.height(40.dp))
    }
}
