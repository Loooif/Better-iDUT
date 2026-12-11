package com.dlut.idut.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dlut.idut.data.NetRecorder

private val BrandBlue = Color(0xFF1F4E8C)

/**
 * 接口记录查看页
 *
 * 用途：让用户把 App 运行期间抓到的接口一键导出，发给开发者。
 */
@Composable
fun NetLogScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var records by remember { mutableStateOf(NetRecorder.load(context)) }
    var showExport by remember { mutableStateOf(false) }

    if (showExport) {
        AlertDialog(
            onDismissRequest = { showExport = false },
            title = { Text("导出的接口列表") },
            text = {
                Box(Modifier.heightIn(max = 380.dp)) {
                    SelectionContainer {
                        Text(
                            NetRecorder.export(context),
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            lineHeight = 14.sp
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    clipboard.setText(AnnotatedString(NetRecorder.export(context)))
                    showExport = false
                    android.widget.Toast.makeText(
                        context, "已复制，粘给我即可", android.widget.Toast.LENGTH_LONG
                    ).show()
                }) { Text("复制全部") }
            },
            dismissButton = {
                TextButton(onClick = { showExport = false }) { Text("关闭") }
            }
        )
    }

    Column(Modifier.fillMaxSize().background(Color(0xFFF5F7FA))) {
        // 顶栏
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
                        "已捕获 ${records.size} 条",
                        color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium
                    )
                    Text(
                        "在 App 里点几下余额、课表，再回来导出",
                        color = Color.White.copy(alpha = 0.7f), fontSize = 9.sp
                    )
                }
                IconButton(onClick = {
                    records = NetRecorder.load(context)
                }) {
                    Text("刷新", color = Color.White, fontSize = 11.sp)
                }
                IconButton(onClick = {
                    NetRecorder.clear(context)
                    records = emptyList()
                }) {
                    Icon(Icons.Filled.Delete, "清空", tint = Color.White)
                }
            }
        }

        // 导出按钮
        Surface(color = Color.White) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = { showExport = true },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Icon(Icons.Filled.ContentCopy, null, Modifier.size(15.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("导出并复制", fontSize = 12.sp)
                }
            }
        }

        if (records.isEmpty()) {
            Box(
                Modifier.fillMaxSize().padding(30.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("还没有捕获到请求", fontSize = 14.sp, color = Color(0xFF6B7684))
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "1. 返回「应用」页\n2. 点「智慧大工」\n3. 在里面点进玉兰卡、课表\n4. 再回到这里刷新",
                        fontSize = 11.sp,
                        color = Color(0xFF9AA3AE),
                        lineHeight = 18.sp
                    )
                }
            }
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                items(records) { r ->
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(Color.White)
                            .clickable {
                                clipboard.setText(AnnotatedString(r.url))
                                android.widget.Toast.makeText(
                                    context, "已复制此条 URL", android.widget.Toast.LENGTH_SHORT
                                ).show()
                            }
                            .padding(horizontal = 11.dp, vertical = 9.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Surface(
                                shape = RoundedCornerShape(4.dp),
                                color = typeColor(r.resourceType).copy(alpha = 0.13f)
                            ) {
                                Text(
                                    r.method,
                                    fontSize = 8.sp,
                                    color = typeColor(r.resourceType),
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                )
                            }
                            Spacer(Modifier.width(5.dp))
                            Text(
                                r.host,
                                fontSize = 10.sp,
                                color = Color(0xFF6B7684),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            r.path,
                            fontSize = 11.sp,
                            color = Color(0xFF1A1E24),
                            fontFamily = FontFamily.Monospace,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                item { Spacer(Modifier.height(20.dp)) }
            }
        }
    }
}

private fun typeColor(t: String): Color = when (t) {
    "json" -> Color(0xFF5AD8A6)
    "api?" -> Color(0xFF5B8FF9)
    "html" -> Color(0xFFF6BD16)
    "js" -> Color(0xFF9270CA)
    else -> Color(0xFF9AA3AE)
}
