package com.dlut.idut.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dlut.idut.data.HomeRepo

// 统一排版常量（与首页保持一致）
private val PagePadH = 16.dp
private val CardRadius = 20.dp
private val CardPad = 16.dp

/**
 * 我的 —— Material Design 3
 *
 * 用户信息来自 /weChat/getMyInfo（真实数据）：
 *   USER_NAME 卢意方 / ID_NUMBER 20251062004 / UNIT_NAME 能源与动力学院
 */
@Composable
fun ProfileScreen(
    modifier: Modifier = Modifier,
    loggedIn: Boolean = false,
    onLogout: () -> Unit,
    onRequestLogin: () -> Unit = {}
) {
    val context = LocalContext.current

    val showConfirm = remember { mutableStateOf(false) }
    val showNetLog = remember { mutableStateOf(false) }
    val showApiLog = remember { mutableStateOf(false) }
    val showIconStyle = remember { mutableStateOf(false) }
    val iconStyleState = remember {
        mutableStateOf(com.dlut.idut.data.IconStyleStore.get(context))
    }
    var netCount by remember { mutableIntStateOf(com.dlut.idut.data.NetRecorder.count(context)) }
    var apiCount by remember {
        mutableIntStateOf(com.dlut.idut.data.ApiRecorder.load(context).size)
    }

    // ★ 复用首页缓存，切换页面不重复请求
    val cached by com.dlut.idut.data.HomeCache.data.collectAsState()
    var user by remember { mutableStateOf<HomeRepo.UserProfile?>(cached?.user) }
    var loading by remember { mutableStateOf(false) }

    LaunchedEffect(loggedIn, cached) {
        // 已有缓存直接显示
        cached?.user?.let {
            user = it
            return@LaunchedEffect
        }
        if (!loggedIn) return@LaunchedEffect
        if (com.dlut.idut.data.HomeCache.isFresh()) return@LaunchedEffect

        loading = true
        user = com.dlut.idut.data.HomeCache.load(context).user
        loading = false
    }

    if (showApiLog.value) {
        ApiLogScreen(onBack = { showApiLog.value = false })
        return
    }
    if (showNetLog.value) {
        NetLogScreen(onBack = { showNetLog.value = false })
        return
    }
    if (showConfirm.value) {
        AlertDialog(
            onDismissRequest = { showConfirm.value = false },
            title = { Text("退出登录") },
            text = {
                Text(
                    "退出后将清除本机保存的账号、密码、登录票据和网页 Cookie。\n\n" +
                            "换其他账号登录时，请务必使用此功能，避免旧账号数据残留。",
                    fontSize = 13.sp,
                    lineHeight = 20.sp
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showConfirm.value = false
                    // ★ 完整清除，避免换账号串号
                    com.dlut.idut.data.CredentialStore.clearAll(context)
                    onLogout()
                }) {
                    Text("退出", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showConfirm.value = false }) { Text("取消") }
            }
        )
    }

    val dark = androidx.compose.foundation.isSystemInDarkTheme()
    val bg = if (dark) androidx.compose.ui.graphics.Color(0xFF000000)
             else androidx.compose.ui.graphics.Color(0xFFF2F2F7)

    // 滚动状态：标题收缩要用（和内容滚动共用同一个 state）
    val scrollState = rememberScrollState()

    // ── 结构：Box 包裹，标题固定 + 渐变遮罩 + 可滚动内容 ──
    androidx.compose.foundation.layout.Box(
        modifier.fillMaxSize().background(bg)
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                // 给固定标题留空间（标题高度 + 渐变过渡，避免被盖住）
                .padding(top = 98.dp)
        ) {
            // 底部留白：底栏 + 底部渐变共占约 130dp，
            // 不留白「退出登录」会被压住点不到

        // ===== 用户卡片 =====
        // 图标风格选择
        //
        // iOS 的单选不是 RadioButton，而是「行 + 右侧蓝色对勾」。
        // 弹窗本体用 IOSAlertDialog（26dp 圆角 + 抓取条 + 胶囊按钮）。
        if (showIconStyle.value) {
            com.dlut.idut.ui.theme.IOSAlertDialog(
                title = "服务图标风格",
                confirmText = "完成",
                onDismiss = { showIconStyle.value = false }
            ) {
                Column(Modifier.fillMaxWidth()) {
                    com.dlut.idut.data.IconStyle.entries.forEach { style ->
                        val selected = iconStyleState.value == style
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable {
                                    com.dlut.idut.data.IconStyleStore.set(context, style)
                                    iconStyleState.value = style
                                }
                                .padding(vertical = 11.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    style.label,
                                    fontSize = 15.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold
                                    else FontWeight.Normal,
                                    color = com.dlut.idut.ui.theme.labelColor()
                                )
                                Text(
                                    style.desc,
                                    fontSize = 11.sp,
                                    lineHeight = 15.sp,
                                    color = com.dlut.idut.ui.theme.secondaryLabelColor()
                                )
                            }
                            // iOS 的选中标记：右侧蓝色对勾
                            if (selected) {
                                Icon(
                                    Icons.Filled.Check, null,
                                    Modifier.size(19.dp),
                                    tint = com.dlut.idut.ui.theme.IOSDesign.Blue
                                )
                            }
                        }
                    }
                }
            }
        }

        // ── 用户头像卡（iOS 风格：白卡 + 蓝渐变头像）──
        Box(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = PagePadH, vertical = 6.dp)
                .clip(RoundedCornerShape(26.dp))
                .background(
                    if (androidx.compose.foundation.isSystemInDarkTheme())
                        androidx.compose.ui.graphics.Color(0xFF1C1C1E)
                    else androidx.compose.ui.graphics.Color.White
                )
                .padding(18.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(54.dp)
                        .clip(CircleShape)
                        .background(
                            androidx.compose.ui.graphics.Brush.verticalGradient(
                                listOf(
                                    com.dlut.idut.ui.theme.IOSDesign.Blue,
                                    com.dlut.idut.ui.theme.IOSDesign.Blue.copy(alpha = 0.75f)
                                )
                            )
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    val initial = user?.name?.firstOrNull()?.toString()
                        ?: if (loggedIn) "i" else "?"
                    Text(
                        initial,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = androidx.compose.ui.graphics.Color.White
                    )
                }

                Spacer(Modifier.width(14.dp))

                Column(Modifier.weight(1f)) {
                    Text(
                        when {
                            loading -> "加载中…"
                            user?.name?.isNotBlank() == true -> user!!.name
                            loggedIn -> "已登录"
                            else -> "未登录"
                        },
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = com.dlut.idut.ui.theme.labelColor()
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        when {
                            user?.studentId?.isNotBlank() == true ->
                                "${user!!.studentId} · ${user!!.college}"
                            loggedIn -> "点下方按钮同步信息"
                            else -> "登录后可查看个人信息"
                        },
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = com.dlut.idut.ui.theme.secondaryLabelColor()
                    )
                }

                if (!loggedIn) {
                    com.dlut.idut.ui.theme.CapsuleButton(
                        text = "登录",
                        onClick = onRequestLogin,
                        prominent = true
                    )
                }
            }
        }

        // ===== 分组 =====
        SectionTitle("账号与数据")

        SettingsGroup(Modifier.padding(horizontal = PagePadH)) {
            SettingsRow(
                icon = Icons.Filled.AccountCircle,
                title = "账号信息",
                subtitle = user?.email?.takeIf { it.isNotBlank() },
                onClick = if (!loggedIn) onRequestLogin else null
            )
        }

        SectionTitle("外观")

        SettingsGroup(Modifier.padding(horizontal = PagePadH)) {
            SettingsRow(
                icon = Icons.Filled.Palette,
                title = "服务图标风格",
                subtitle = iconStyleState.value.label,
                onClick = { showIconStyle.value = true }
            )
        }

        SectionTitle("关于")

        SettingsGroup(Modifier.padding(horizontal = PagePadH)) {
            SettingsRow(
                icon = Icons.Filled.Info,
                title = "版本",
                subtitle = "v${com.dlut.idut.Version.NAME}",
                onClick = null
            )
        }

        if (loggedIn) {
            Spacer(Modifier.height(10.dp))
            SettingsGroup(Modifier.padding(horizontal = PagePadH)) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { showConfirm.value = true }
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.Logout, null,
                        Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.error
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "退出登录",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }

        Spacer(Modifier.height(132.dp))
        }

        // ── 渐变遮罩：内容上滑时"隐入"标题 ──
        androidx.compose.foundation.layout.Box(
            Modifier
                .fillMaxWidth()
                .height(150.dp)
                .background(
                    androidx.compose.ui.graphics.Brush.verticalGradient(
                        listOf(
                            bg,
                            bg.copy(alpha = 0.99f),
                            bg.copy(alpha = 0.92f),
                            bg.copy(alpha = 0.72f),
                            bg.copy(alpha = 0.38f),
                            bg.copy(alpha = 0.12f),
                            androidx.compose.ui.graphics.Color.Transparent
                        )
                    )
                )
                .zIndex(50f)
        )

        // ── 固定大标题 ──
        Row(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(start = 20.dp, end = 12.dp, top = 10.dp, bottom = 10.dp)
                .zIndex(100f),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 标题收缩：30sp → 23sp（滚动 180px 内完成），和「应用」页一致
            val shrink = (scrollState.value / 180f).coerceIn(0f, 1f)
            val titleSize = 30f - 7f * shrink

            Text(
                "我的",
                fontSize = titleSize.sp,
                lineHeight = (titleSize * 1.2f).sp,
                letterSpacing = (-0.5).sp,
                fontWeight = FontWeight.SemiBold,
                color = com.dlut.idut.ui.theme.labelColor(),
                modifier = Modifier.weight(1f)
            )
        }
    }
}

// ============ 组件 ============

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        modifier = Modifier.padding(start = PagePadH, top = 14.dp, bottom = 6.dp),
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun SettingsGroup(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(CardRadius),
        colors = CardDefaults.cardColors(
            containerColor = if (androidx.compose.foundation.isSystemInDarkTheme())
                androidx.compose.ui.graphics.Color(0xFF1C1C1E)
            else androidx.compose.ui.graphics.Color.White
        ),
        elevation = CardDefaults.cardElevation(0.dp)
    ) {
        Column { content() }
    }
}

@Composable
private fun SettingsRow(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    onClick: (() -> Unit)?
) {
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
            .padding(horizontal = CardPad, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            icon, null,
            Modifier.size(20.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.width(14.dp))
        Text(
            title,
            fontSize = 14.sp,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        if (subtitle != null) {
            Text(
                subtitle,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.width(6.dp))
        }
        if (onClick != null) {
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight, null,
                Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
            )
        }
    }
}

@Composable
private fun StatItem(value: String, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            value,
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.height(2.dp))
        Text(
            label,
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
