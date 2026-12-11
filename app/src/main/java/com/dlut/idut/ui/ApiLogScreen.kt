package com.dlut.idut.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dlut.idut.data.ApiRecorder

private val BrandBlue = Color(0xFF1F4E8C)

/**
 * apim 接口详情页
 *
 * 显示每个 apim.dlut.edu.cn 接口的：
 *   - 路径
 *   - 是否有鉴权头（只显示名字，不显示值）
 *   - Content-Type
 *   - 请求体（POST 参数）
 */
@Composable
fun ApiLogScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var list by remember { mutableStateOf(ApiRecorder.load(context)) }

    Column(Modifier.fillMaxSize().background(Color(0xFFF5F7FA))) {
        Surface(color = BrandBlue) {
            Row(
                Modifier.fillMaxWidth().statusBarsPadding().padding(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回", tint = Color.White)
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        "apim 接口 ${list.size} 个",
                        color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium
                    )
                    Text(
                        "含请求体和鉴权头信息",
                        color = Color.White.copy(alpha = 0.7f), fontSize = 9.sp
                    )
                }
                IconButton(onClick = { list = ApiRecorder.load(context) }) {
                    Text("刷新", color = Color.White, fontSize = 11.sp)
                }
                IconButton(onClick = {
                    ApiRecorder.clear(context)
                    list = emptyList()
                }) {
                    Icon(Icons.Filled.Delete, "清空", tint = Color.White)
                }
            }
        }

        Surface(color = Color.White) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = {
                        clipboard.setText(AnnotatedString(ApiRecorder.export(context)))
                        android.widget.Toast.makeText(
                            context, "已复制 apim 接口详情", android.widget.Toast.LENGTH_LONG
                        ).show()
                    },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Icon(Icons.Filled.ContentCopy, null, Modifier.size(15.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("复制全部", fontSize = 12.sp)
                }
                OutlinedButton(
                    onClick = {
                        val diag = com.dlut.idut.data.AuthDiagnostics.checkAll()
                        clipboard.setText(AnnotatedString(diag))
                        android.widget.Toast.makeText(
                            context, "诊断结果已复制，粘给我", android.widget.Toast.LENGTH_LONG
                        ).show()
                    },
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text("诊断Token", fontSize = 10.sp)
                }
            }
        }

        if (list.isEmpty()) {
            Box(
                Modifier.fillMaxSize().padding(30.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("还没有 apim 接口记录", fontSize = 14.sp, color = Color(0xFF6B7684))
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "1. 回首页点右上角刷新\n2. 等 i大工 页面加载完\n3. 再回到这里刷新",
                        fontSize = 11.sp,
                        color = Color(0xFF9AA3AE),
                        lineHeight = 18.sp
                    )
                }
            }
        } else {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp)
            ) {
                list.forEach { a ->
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(Color.White)
                            .padding(11.dp)
                    ) {
                        Text(
                            a.path,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = Color(0xFF1A1E24),
                            fontFamily = FontFamily.Monospace
                        )
                        if (a.authHeader.isNotBlank()) {
                            Spacer(Modifier.height(3.dp))
                            Text(
                                "鉴权头: ${a.authHeader}",
                                fontSize = 9.sp,
                                color = Color(0xFFE8684A)
                            )
                        }
                        if (a.contentType.isNotBlank()) {
                            Spacer(Modifier.height(2.dp))
                            Text(
                                "Content-Type: ${a.contentType}",
                                fontSize = 9.sp,
                                color = Color(0xFF6B7684)
                            )
                        }
                        if (a.body.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            SelectionContainer {
                                Text(
                                    "Body: ${a.body}",
                                    fontSize = 9.sp,
                                    color = Color(0xFF4A5260),
                                    fontFamily = FontFamily.Monospace,
                                    lineHeight = 13.sp
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(20.dp))
            }
        }
    }
}
