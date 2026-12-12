package com.dlut.idut.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import com.kyant.backdrop.backdrops.layerBackdrop
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dlut.idut.data.CampusModule
import com.dlut.idut.data.HomeShortcutStore
import com.dlut.idut.data.ModuleCategory
import com.dlut.idut.data.OfficialAppEntry
import com.dlut.idut.data.OfficialServiceRepository
import com.dlut.idut.data.OfficialServiceResult
import com.dlut.idut.data.OfficialServiceStore
import com.dlut.idut.data.SERVICE_CATEGORY_ORDER
import com.dlut.idut.data.ServiceCatalog
import com.dlut.idut.data.serviceCategory
import com.dlut.idut.data.serviceColor
import com.dlut.idut.data.serviceIcon

/**
 * 全部服务
 *
 * 两个来源：
 *   ① 内置模块（ServiceCatalog）—— 已本地实现/整理过，稳定可用
 *   ② 学校原版服务（OfficialServiceRepository）—— 从接口实时拉取，带真实图标
 *
 * 交互：
 *   点图标 → 打开
 *   右上角 ⊕ → 加入首页常用服务（与首页「编辑」共用同一份存储）
 */
@Composable
fun AppsScreen(
    modifier: Modifier = Modifier,
    onOpenModule: (CampusModule) -> Unit = {},
    onOpenUrl: (String, String) -> Unit = { _, _ -> },
    loggedIn: Boolean = true,
    onNeedLogin: () -> Unit = {},
    /** 编辑态：由首页「编辑」进入，此页显示 ⊕/✓ 供增删 */
    editing: Boolean = false,
    /** 点「完成」退出编辑态 */
    onEditChange: (Boolean) -> Unit = {}
) {
    val context = LocalContext.current

    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current

    var query by remember { mutableStateOf("") }
    var selectedCat by remember { mutableStateOf<String?>(null) }
    var pinnedIds by remember { mutableStateOf(HomeShortcutStore.load(context)) }

    // 常用服务已达上限时，点「固定」会弹这个
    var showLimitDialog by remember { mutableStateOf(false) }

    // 图标风格：决定用学校位图还是自主矢量图
    // 不缓存：从设置页回来要立刻反映新的风格选择
    val preferOfficial = com.dlut.idut.data.IconStyleStore.preferOfficial(context)


    // 原版服务状态
    var officialState by remember { mutableStateOf<OfficialServiceResult?>(null) }
    var loading by remember { mutableStateOf(false) }
    var reloadKey by remember { mutableIntStateOf(0) }

    LaunchedEffect(reloadKey, loggedIn) {
        if (!loggedIn) return@LaunchedEffect
        loading = true
        officialState = OfficialServiceRepository.load(context, force = reloadKey > 0)
        loading = false
    }

    // 把所有可展示项统一成 CampusModule 方便渲染
    // id → 原始 entry：点 ⊕ 时要把它存进 OfficialServiceStore，
    // 否则首页只拿到 id、查不到对应服务，加了也不显示。
    val entryById = remember(officialState) {
        val ok = officialState as? OfficialServiceResult.Ok ?: return@remember emptyMap()
        ok.entries.associateBy { OfficialServiceStore.idFor(it) }
    }

    val officialModulesRaw = remember(officialState) {
        val ok = officialState as? OfficialServiceResult.Ok ?: return@remember emptyList()
        // 只挡掉我们自己做得更好的那一项（智慧图书馆），其余全部保留
        ok.entries
            .filter { it.name !in ServiceCatalog.conflictNames }
            .map { e ->
            CampusModule(
                id = OfficialServiceStore.idFor(e),
                name = e.name,
                description = e.description.ifBlank { e.category ?: "学校服务" },
                url = e.url,
                category = ModuleCategory.CAMPUS,
                icon = serviceIcon(e.name),
                iconUrl = e.icon,
                isOfficial = true
            )
        }
    }

    val builtInRaw = remember { ServiceCatalog.modules }

    // 未登录：不展示任何服务。
    //   内置模块里有需要登录态的（课表、成绩、玉兰卡），
    //   没登录时点开也只会看到错误页，不如整页只留一个登录提示。
    val builtIn = if (loggedIn) builtInRaw else emptyList()
    val officialModules = if (loggedIn) officialModulesRaw else emptyList()

    val allGroups: List<Pair<String, List<CampusModule>>> = remember(
        query, selectedCat, builtIn, officialModules
    ) {
        val match = { m: CampusModule ->
            query.isBlank() || m.name.contains(query, true) ||
                m.description.contains(query, true)
        }

        // 内置模块与学校服务放在一起，统一按分类分组
        val byCategory = (builtIn + officialModules)
            .filter { match(it) }
            .groupBy { serviceCategory(it.name) }

        buildList {
            SERVICE_CATEGORY_ORDER.forEach { cat ->
                if (selectedCat != null && selectedCat != cat) return@forEach
                val list = byCategory[cat] ?: return@forEach
                if (list.isNotEmpty()) add(cat to list)
            }
        }
    }

    val listState = androidx.compose.foundation.lazy.rememberLazyListState()

    // 玻璃按钮的折射采样源
    //
    // ⚠️ 结构要求：layerBackdrop 标记在 LazyColumn（兄弟节点），
    //   GlassPill 用 drawBackdrop 采样它 —— 不在同一子树，不会形成引用环。
    val buttonBackdrop = com.kyant.backdrop.backdrops.rememberLayerBackdrop()
    val scrollOffset = listState.firstVisibleItemScrollOffset +
        listState.firstVisibleItemIndex * 220

    com.dlut.idut.ui.theme.LargeTitleScaffold(
        title = "应用",
        modifier = modifier,
        scrollOffset = scrollOffset,
        // 分类条固定在标题下方，玻璃态，不随内容滚动
        belowTitle = {
            val cats = listOf(
                null to "全部",
                "学习" to "学习",
                "生活" to "生活",
                "服务" to "服务",
                "其他" to "其他"
            )
            LazyRow(
                contentPadding = PaddingValues(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(cats) { (key, label) ->
                    val selected = selectedCat == key
                    // 半圆玻璃胶囊（和底栏同效果，真折射）
                    // ★ 分类按钮是「基准」——不许为了迁就别的按钮而改它
                    com.dlut.idut.ui.theme.GlassPill(
                        selected = selected,
                        backdrop = buttonBackdrop,
                        onClick = {
                            haptic.performHapticFeedback(
                                androidx.compose.ui.hapticfeedback
                                    .HapticFeedbackType.TextHandleMove
                            )
                            selectedCat = if (selected) null else key
                        }
                    ) {
                        Text(
                            label,
                            fontSize = 13.sp,
                            fontWeight = if (selected) FontWeight.SemiBold
                            else FontWeight.Medium,
                            color = if (selected) Color.White
                            else com.dlut.idut.ui.theme.labelColor()
                        )
                    }
                }
            }
        },
        actions = {
            // 编辑态才显示「完成」——平时这页是纯浏览
            if (editing) {
                com.dlut.idut.ui.theme.CapsuleButton(
                    text = "完成",
                    prominent = true,
                    onClick = {
                        haptic.performHapticFeedback(
                            androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress
                        )
                        onEditChange(false)
                    }
                )
            }
        }
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                // 玻璃按钮的采样源：按钮折射的是这里的内容
                .layerBackdrop(buttonBackdrop)
                .background(MaterialTheme.colorScheme.background),
            state = listState,
            contentPadding = PaddingValues(top = 130.dp, bottom = 132.dp)
        ) {
        // ── 原版服务加载状态 ──
        if (!loggedIn) {
            item {
                // 和主页统一的提示条（红色底 + 图标 + 文案 + 按钮）
                val dark = androidx.compose.foundation.isSystemInDarkTheme()
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp)  // 往下一点，别贴着分类
                        .clip(RoundedCornerShape(20.dp))
                        .background(
                            if (dark) Color(0x33FF453A) else Color(0x14FF3B30)  // 红色底（和主页一致）
                        )
                        .padding(start = 14.dp, end = 10.dp, top = 10.dp, bottom = 10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Filled.Info, null,
                            Modifier.size(15.dp),
                            tint = if (dark) Color(0xFFFF453A) else Color(0xFFFF3B30)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "登录后可查看全部服务",
                            fontSize = 13.sp,
                            lineHeight = 17.sp,
                            color = if (dark) Color(0xFFFFB4AB) else Color(0xFFB3261E),
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(8.dp))
                        com.dlut.idut.ui.theme.CapsuleButton(
                            text = "登录",
                            onClick = onNeedLogin,
                            prominent = true
                        )
                    }
                }
            }
        } else if (loading) {
            item {
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 14.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("正在获取学校服务列表…", fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        } else {
            val fail = officialState as? OfficialServiceResult.Failure
            if (fail != null && officialModules.isEmpty()) {
                item {
                    TipCard(fail.message, "重试") { reloadKey++ }
                }
            }
        }

        // ── 网格分组 ──
        allGroups.forEach { (label, list) ->
            item(key = "h_$label") {
                // iOS 分组标题：小字、次级灰、留白足够，不放装饰条
                Row(
                    Modifier.fillMaxWidth()
                        .padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        label,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = com.dlut.idut.ui.theme.secondaryLabelColor()
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "${list.size}",
                        fontSize = 13.sp,
                        color = com.dlut.idut.ui.theme.tertiaryLabelColor()
                    )
                }
            }
            item(key = "g_$label") {
                Column(Modifier.padding(horizontal = 10.dp)) {
                    list.chunked(4).forEach { rowItems ->
                        Row(Modifier.fillMaxWidth()) {
                            rowItems.forEach { m ->
                                ServiceCell(
                                    module = m,
                                    pinned = m.id in pinnedIds,
                                    editing = editing,
                                    preferOfficial = preferOfficial,
                                    modifier = Modifier.weight(1f),
                                    onClick = { onOpenModule(m) },
                                    onTogglePin = {
                                        haptic.performHapticFeedback(
                                            androidx.compose.ui.hapticfeedback
                                                .HapticFeedbackType.LongPress
                                        )
                                        val wasPinned = m.id in pinnedIds
                                        if (wasPinned) {
                                            // 取消固定：直接删，不需要检查上限
                                            pinnedIds = HomeShortcutStore.toggle(context, m.id)
                                        } else if (HomeShortcutStore.isFull(context)) {
                                            // 已达上限：不添加，弹提示
                                            showLimitDialog = true
                                        } else {
                                            // 先落库，首页才解析得到
                                            entryById[m.id]?.let {
                                                OfficialServiceStore.add(context, it)
                                            }
                                            pinnedIds = HomeShortcutStore.toggle(context, m.id)
                                        }
                                    }
                                )
                            }
                            repeat(4 - rowItems.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }

        // ── 空结果 ──
        if (allGroups.isEmpty() && !loading) {
            item {
                Box(
                    Modifier.fillMaxWidth().padding(vertical = 60.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        if (query.isNotBlank()) "没有找到「$query」" else "暂无服务",
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
    }

    // 常用服务已达上限
    if (showLimitDialog) {
        com.dlut.idut.ui.theme.IOSAlertDialog(
            title = "常用服务已满",
            confirmText = "知道了",
            onDismiss = { showLimitDialog = false }
        ) {
            Text(
                "首屏最多放 ${HomeShortcutStore.MAX_COUNT} 个常用服务，" +
                    "已经满了。\n\n先取消一个不常用的，再添加新的。",
                fontSize = 14.sp,
                lineHeight = 20.sp,
                color = com.dlut.idut.ui.theme.secondaryLabelColor()
            )
        }
    }
}

@Composable
private fun TipCard(text: String, action: String, onAction: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = com.dlut.idut.ui.theme.fillGray(),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text, fontSize = 12.sp, modifier = Modifier.weight(1f),
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = onAction) { Text(action, fontSize = 12.sp) }
        }
    }
}

/** 服务格子：真实图标 + 名称 + 加入首页标记 */
@Composable
private fun ServiceCell(
    module: CampusModule,
    pinned: Boolean,
    editing: Boolean,
    preferOfficial: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onTogglePin: () -> Unit
) {
    // 自主图标模式用 App 分类色；学校图标模式也用服务色做底座，
    // 保证一排图标不会全是同一种蓝
    val iconTint = if (preferOfficial) com.dlut.idut.ui.theme.iosAccentFor(module.name)
    else serviceColor(module.name)
    Column(
        modifier
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box {
            com.dlut.idut.ui.theme.AppIconTile(
                icon = module.icon,
                tint = iconTint,
                size = 46.dp,
                glyph = 26.dp,
                radius = 14.dp,
                iconUrl = module.iconUrl,
                preferOfficial = preferOfficial,
                contentDescription = module.name
            )

            // 右上角：加入/已加入 —— 只在编辑态出现
            if (editing) Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 8.dp, y = (-8).dp)
                    .size(40.dp)
                    .clickable(onClick = onTogglePin),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    Modifier
                        .size(19.dp)
                        .clip(CircleShape)
                        .background(
                            if (pinned) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.surface
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        if (pinned) Icons.Filled.Check else Icons.Filled.Add,
                        if (pinned) "已加入首页" else "加入首页",
                        Modifier.size(13.dp),
                        tint = if (pinned) MaterialTheme.colorScheme.onPrimary
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        Spacer(Modifier.height(6.dp))
        Text(
            module.name,
            fontSize = 11.sp,
            lineHeight = 14.sp,
            maxLines = 2,
            minLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            color = if (pinned) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private fun groupColor(label: String): Color = when (label) {
    "精选" -> Color(0xFF2B6DE0)
    "学习" -> Color(0xFF4A90D9)
    "生活" -> Color(0xFF17A673)
    "服务" -> Color(0xFF7C5CD6)
    else -> Color(0xFF6B7A8F)
}
