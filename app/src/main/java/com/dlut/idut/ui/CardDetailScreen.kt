package com.dlut.idut.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dlut.idut.data.HomeRepo

/**
 * 玉兰卡详情页（原生界面）
 *
 * 为什么做这个：
 *   玉兰卡的网页版（card.m.dlut.edu.cn）只允许微信/i大工客户端访问，
 *   普通 WebView 会被拦截。而 i大工 提供的接口只有一个 getPassCard，
 *   能拿到余额和有效期，拿不到消费流水。
 *
 *   所以这里做原生展示：余额 + 有效期，再提供网页入口作为流水查询的补充。
 */
@Composable
fun CardDetailScreen(
    card: HomeRepo.CardInfo?,
    userName: String,
    studentId: String,
    onBack: () -> Unit,
    onOpenWeb: (String, String) -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val activity = context as? android.app.Activity
    val scope = rememberCoroutineScope()

    // 本地余额（优先用接口，接口不通时用 H5 同步的结果）
    var balance by remember { mutableStateOf(card?.balance) }
    var syncing by remember { mutableStateOf(false) }
    var syncNote by remember { mutableStateOf("") }
    var reader by remember { mutableStateOf<com.dlut.idut.data.CardBalanceWebReader?>(null) }

    /**
     * 同步余额
     *   ① 有 verify → 直接调 lightapp 接口（快）
     *   ② 接口失败 → 启动隐藏 WebView 从 H5 读（慢但可靠）
     */
    fun syncBalance() {
        if (syncing || activity == null) return
        syncing = true
        syncNote = ""

        scope.launch {
            val verify = com.dlut.idut.data.WhistleSession.verify(context)
            val result = com.dlut.idut.data.CardRepository.load(context, verify)

            when (result) {
                is com.dlut.idut.data.CardRepository.Result.Ok -> {
                    balance = result.info.balance
                    syncing = false
                }
                else -> {
                    // 兜底：隐藏 WebView 读 H5
                    syncNote = "正在从网页同步…"
                    val r = com.dlut.idut.data.CardBalanceWebReader(
                        activity = activity,
                        onBalance = { b ->
                            balance = b
                            syncing = false
                            syncNote = ""
                            reader = null
                        },
                        onFailure = { msg ->
                            syncing = false
                            syncNote = "同步失败：$msg"
                            reader = null
                        }
                    )
                    reader = r
                    r.start()
                }
            }
        }
    }

    // 进入页面时若没有余额，自动同步一次
    LaunchedEffect(Unit) {
        if (balance.isNullOrBlank()) syncBalance()
    }

    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { reader?.cancel() }
    }
    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // 顶栏
        Row(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    "返回",
                    tint = MaterialTheme.colorScheme.onBackground
                )
            }
            Text(
                "校园玉兰卡",
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onBackground
            )
        }

        // 卡面
        Box(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .height(190.dp)
                .background(
                    brush = Brush.linearGradient(
                        listOf(Color(0xFF2E5BFF), Color(0xFF1B3CB8))
                    ),
                    shape = RoundedCornerShape(18.dp)
                )
                .padding(20.dp)
        ) {
            Column(Modifier.fillMaxSize()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("大连理工大学", fontSize = 12.sp, color = Color.White.copy(alpha = 0.75f))
                    Spacer(Modifier.weight(1f))
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = Color.White.copy(alpha = 0.18f)
                    ) {
                        Text(
                            "个人中心",
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            fontSize = 11.sp,
                            color = Color.White
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    if (userName.isNotBlank()) "$userName $studentId" else studentId,
                    fontSize = 13.sp,
                    color = Color.White.copy(alpha = 0.9f)
                )

                Spacer(Modifier.weight(1f))

                Row(verticalAlignment = Alignment.Bottom) {
                    Text("余额: ", fontSize = 14.sp, color = Color.White.copy(alpha = 0.85f))
                    Text(
                        "¥ " + (balance?.let {
                            val v = it.toDoubleOrNull()
                            if (v != null) String.format("%.2f", v) else it
                        } ?: "--"),
                        fontSize = 32.sp,
                        fontWeight = FontWeight.Light,
                        color = Color.White
                    )
                    if (syncing) {
                        Spacer(Modifier.width(10.dp))
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = Color.White.copy(alpha = 0.8f)
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
                Row {
                    Text(
                        "账户状态: 正常",
                        fontSize = 11.sp,
                        color = Color.White.copy(alpha = 0.75f)
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        "有效期: ${card?.expireDate ?: "--"}",
                        fontSize = 11.sp,
                        color = Color.White.copy(alpha = 0.75f)
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        // 常用功能
        Column(Modifier.padding(horizontal = 20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "常用功能",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.weight(1f))
                Text(
                    if (syncing) "同步中…" else "刷新余额",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clickable { syncBalance() }
                )
            }
            if (syncNote.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    syncNote,
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(8.dp))

            val items = listOf(
                Triple("查询流水", "消费明细",
                    com.dlut.idut.CampusLinks.CARD_WEISHAO),
                Triple("校园卡充值", "在线充值",
                    com.dlut.idut.CampusLinks.CARD_RECHARGE),
                Triple("缴网费", "网络费用",
                    com.dlut.idut.CampusLinks.NET_FEE),
                Triple("缴电费", "宿舍用电",
                    com.dlut.idut.CampusLinks.ELEC_FEE)
            )

            items.forEach { (name, desc, url) ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = com.dlut.idut.ui.theme.fillGray(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp)
                        .clickable { onOpenWeb(url, name) }
                ) {
                    Row(
                        Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                name,
                                fontSize = 14.sp,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                desc,
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Icon(
                            Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            null,
                            Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        Text(
            "余额数据来自 i大工 接口，实时同步。\n" +
                    "消费明细请点「查询流水」进入玉兰卡官方页面。",
            modifier = Modifier.padding(horizontal = 22.dp),
            fontSize = 10.sp,
            lineHeight = 15.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
        )
    }
}
