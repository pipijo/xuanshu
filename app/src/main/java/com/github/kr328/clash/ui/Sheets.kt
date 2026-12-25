package com.github.kr328.clash.ui

import android.graphics.drawable.Drawable
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.UnfoldLess
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun GroupsSheet(ctl: BoxController, onDismiss: () -> Unit) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    // 记住上次展开的组：打开弹层恢复（失效组名在组加载后自动忽略并回写清理）
    var expanded by remember { mutableStateOf(ctl.prefs.expandedGroups()) }
    // 下载测速确认（流量消耗提示）：组名 to 节点列表
    var pendingDownloadTest by remember {
        mutableStateOf<Pair<String, List<String>>?>(null)
    }
    // 按下载速度排序的组集合
    var sortByDownload by remember { mutableStateOf<Set<String>>(emptySet()) }
    fun setExpanded(groups: Set<String>) {
        expanded = groups
        ctl.prefs.setExpandedGroups(groups)
    }
    LaunchedEffect(Unit) {
        ctl.refreshGroups()
        if (ctl.groups.isNotEmpty()) {
            val restored = restoreExpandedGroups(expanded, ctl.groups.map { it.first })
            if (restored != expanded) setExpanded(restored)
        }
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(Modifier.fillMaxHeight(0.92f).padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("组", fontSize = 20.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.width(12.dp))
                if (ctl.oneClickRunning) {
                    Text(
                        "延迟测速中 ${ctl.oneClickProgress.first}/${ctl.oneClickProgress.second} 组",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 13.sp,
                    )
                    TextButton(shape = RoundedCornerShape(50), colors = glassTextButtonColors(), onClick = { ctl.cancelOneClick() }) { Text("取消") }
                } else if (ctl.downloadTestRunning) {
                    Text(
                        "下载测速中 ${ctl.downloadTestProgress.first}/${ctl.downloadTestProgress.second} 个节点",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 13.sp,
                    )
                    TextButton(shape = RoundedCornerShape(50), colors = glassTextButtonColors(), onClick = { ctl.cancelDownloadTest() }) { Text("取消") }
                } else {
                    TextButton(shape = RoundedCornerShape(50), colors = glassTextButtonColors(), 
                        onClick = { ctl.oneClickFastest() },
                        enabled = ctl.running && ctl.testingGroups.isEmpty(),
                    ) {
                        Icon(Icons.Default.Speed, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("一键延迟测速")
                    }
                }
                Spacer(Modifier.weight(1f))
                GlassIconButton(onClick = {
                    setExpanded(ctl.groups.map { it.first }.toSet())
                }, contentDescription = "展开全部", icon = Icons.Default.UnfoldMore)
                Spacer(Modifier.size(8.dp))
                GlassIconButton(onClick = { setExpanded(emptySet()) },
                    contentDescription = "收起全部", icon = Icons.Default.UnfoldLess)
            }
            if (ctl.groups.isEmpty()) {
                Text(
                    "没有可以显示的组",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 24.dp),
                )
            }
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(bottom = 24.dp),
            ) {
                items(ctl.groups) { (name, group) ->
                    val isExpanded = name in expanded
                val testing = name in ctl.testingGroups
                // 测速中点阵呼吸闪烁，与节点卡转圈同步
                val dotPulse = if (testing) {
                    val transition =
                        androidx.compose.animation.core
                            .rememberInfiniteTransition(label = "dot-pulse")
                    val alpha by transition.animateFloat(
                        initialValue = 0.25f,
                        targetValue = 1f,
                        animationSpec =
                            androidx.compose.animation.core.infiniteRepeatable(
                                androidx.compose.animation.core.tween(500),
                                androidx.compose.animation.core.RepeatMode.Reverse,
                            ),
                        label = "dot-pulse-alpha",
                    )
                    alpha
                } else 1f
                    Card(
                        shape = RoundedCornerShape(26.dp),
                        border = glassBorder(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable {
                                        setExpanded(
                                            if (isExpanded) expanded - name else expanded + name
                                        )
                                    }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                // 组名优先完整显示：占满剩余宽度、允许换行不省略；
                                // 类型缩小放组名下方让位
                                Column(Modifier.weight(1f).padding(end = 8.dp)) {
                                    Text(
                                        name, fontSize = 17.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 2,
                                    )
                                    Text(
                                        groupTypeLabel(group.type),
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Box(
                                    Modifier.clip(RoundedCornerShape(50))
                                        .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                                        .padding(horizontal = 10.dp, vertical = 3.dp)
                                ) {
                                    Text(
                                        "${group.proxies.size}", fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                    )
                                }
                                IconButton(
                                    onClick = { ctl.healthCheck(name) },
                                    enabled = !testing && !ctl.downloadTestRunning,
                                    modifier = Modifier.size(48.dp),
                                ) {
                                    if (testing) {
                                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary, trackColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.45f),
                                            modifier = Modifier.size(22.dp),
                                            strokeWidth = 2.5.dp,
                                        )
                                    } else {
                                        Icon(
                                            Icons.Default.Speed, contentDescription = "延迟测速",
                                            modifier = Modifier.size(24.dp),
                                        )
                                    }
                                }
                                Box(
                                    Modifier.size(36.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        if (isExpanded) Icons.Default.ExpandLess
                                        else Icons.Default.ExpandMore,
                                        contentDescription = if (isExpanded) "收起" else "展开",
                                    )
                                }
                            }
                            if (!isExpanded) {
                                FlowRow(
                                    modifier = Modifier.fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable { setExpanded(expanded + name) }
                                        .padding(vertical = 10.dp),
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    verticalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    group.proxies.forEach { proxy ->
                                        val selected = proxy.name == group.now
                                        // 圆角方块按真实延迟分档着色（仿 sing-box）：
                                        // <300ms 绿，300-799 黄绿，800-1499 棕黄，
                                        // >=1500 红棕，未测/超时灰
                                        val color = when {
                                            proxy.delay in 1..299 -> Color(0xFF43A047)
                                            proxy.delay in 300..799 -> Color(0xFF9E9D24)
                                            proxy.delay in 800..1499 -> Color(0xFFB07D2B)
                                            proxy.delay >= 1500 -> Color(0xFFA63D2A)
                                            else -> MaterialTheme.colorScheme.outlineVariant
                                        }
                                        Box(
                                            Modifier.size(11.dp)
                                                .clip(RoundedCornerShape(3.dp))
                                                .background(
                                                    if (testing) color.copy(alpha = dotPulse)
                                                    else color
                                                )
                                                .then(
                                                    if (selected) Modifier.border(
                                                        1.5.dp,
                                                        MaterialTheme.colorScheme.onSurface,
                                                        RoundedCornerShape(3.dp),
                                                    ) else Modifier
                                                )
                                        )
                                    }
                                }
                            } else {
                                Spacer(Modifier.height(4.dp))
                                // 下载测速操作行：整组测 / 按下载速度排序 / 切最快
                                val selectorGroup = isSelectorGroup(group.type)
                                val testableNodes = group.proxies.filter {
                                    isDownloadTestableNode(it.name, it.isGroup) &&
                                        (selectorGroup || it.name == group.now)
                                }.map { it.name }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    TextButton(shape = RoundedCornerShape(50), colors = glassTextButtonColors(), 
                                        onClick = {
                                            pendingDownloadTest = name to testableNodes
                                        },
                                        enabled = ctl.running &&
                                            !ctl.downloadTestRunning &&
                                            !ctl.oneClickRunning &&
                                            testableNodes.isNotEmpty(),
                                    ) { Text("下载测速") }
                                    TextButton(shape = RoundedCornerShape(50), colors = glassTextButtonColors(), 
                                        onClick = {
                                            sortByDownload = if (name in sortByDownload)
                                                sortByDownload - name
                                            else sortByDownload + name
                                        },
                                    ) {
                                        Text(
                                            if (name in sortByDownload) "默认排序"
                                            else "按下载速度排序"
                                        )
                                    }
                                    if (selectorGroup) {
                                        TextButton(shape = RoundedCornerShape(50), colors = glassTextButtonColors(), 
                                            onClick = {
                                                ctl.switchToFastestDownload(name)
                                            },
                                            enabled = !ctl.downloadTestRunning,
                                        ) { Text("切到下载最快") }
                                    }
                                }
                                Text(
                                    "下载测速多源自动轮换（CacheFly/Hetzner/OVH/" +
                                        "Cloudflare），节点卡标注实际测速源；" +
                                        "同一轮整组尽量同源，不同源结果只作参考对比",
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme
                                        .onSurfaceVariant,
                                )
                                if (!selectorGroup) {
                                    Text(
                                        "自动组只能测当前节点 ${group.now}",
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme
                                            .onSurfaceVariant,
                                    )
                                }
                                Spacer(Modifier.height(4.dp))
                                val displayProxies = if (name in sortByDownload) {
                                    group.proxies.sortedByDescending {
                                        ctl.downloadSpeedResult(name, it.name)
                                            ?.mbps ?: -1.0
                                    }
                                } else group.proxies
                                val rows = displayProxies.chunked(2)
                                rows.forEach { row ->
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.padding(vertical = 4.dp),
                                    ) {
                                        row.forEach { proxy ->
                                            val selected = proxy.name == group.now
                                            Card(
                                                shape = RoundedCornerShape(18.dp),
                                                border = glassBorder(),
                                                colors = CardDefaults.cardColors(
                                                    containerColor = if (selected)
                                                        MaterialTheme.colorScheme.primaryContainer
                                                    else MaterialTheme.colorScheme.surfaceContainer
                                                ),
                                                modifier = Modifier.weight(1f)
                                                    .clickable(
                                                        enabled = !ctl.downloadTestRunning
                                                    ) {
                                                        ctl.selectNode(name, proxy.name)
                                                    },
                                            ) {
                                                Column(
                                                    Modifier.padding(12.dp)
                                                        .heightIn(min = 48.dp)
                                                ) {
                                                    Text(
                                                        proxy.name, fontSize = 14.sp,
                                                        maxLines = 2,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                    Spacer(Modifier.height(4.dp))
                                                    Row {
                                                        Text(
                                                            nodeTypeLabel(proxy.type, proxy.name),
                                                            style = MaterialTheme.typography.bodySmall,
                                                            color = MaterialTheme.colorScheme
                                                                .onSurfaceVariant,
                                                            modifier = Modifier.weight(1f),
                                                        )
                                                        if (testing) {
                                                            // 测速中：延迟处转圈，测出后换数字/超时
                                                            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary, trackColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.45f),
                                                                modifier = Modifier.size(14.dp),
                                                                strokeWidth = 2.dp,
                                                            )
                                                        } else Text(
                                                            when {
                                                                proxy.delay > 0 -> "${proxy.delay} ms"
                                                                proxy.delay == 0 -> "超时"
                                                                else -> "—"
                                                            },
                                                            style = MaterialTheme.typography.bodySmall,
                                                            color = when {
                                                                proxy.delay in 1..799 ->
                                                                    Color(0xFF2E9E5B)
                                                                proxy.delay in 800..1499 ->
                                                                    Color(0xFFEF6C00)
                                                                proxy.delay >= 1500 ->
                                                                    Color(0xFFC62828)
                                                                else -> MaterialTheme.colorScheme
                                                                    .onSurfaceVariant
                                                            },
                                                        )
                                                    }
                                                    // 下载测速结果与入口
                                                    val dlResult = ctl.downloadSpeedResult(
                                                        name, proxy.name
                                                    )
                                                    val dlTesting = ctl.downloadTestingNode ==
                                                        (name to proxy.name)
                                                    Spacer(Modifier.height(4.dp))
                                                    Row(
                                                        verticalAlignment =
                                                            Alignment.CenterVertically,
                                                    ) {
                                                        if (dlTesting) {
                                                            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary, trackColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.45f),
                                                                modifier = Modifier.size(14.dp),
                                                                strokeWidth = 2.dp,
                                                            )
                                                            Spacer(Modifier.width(6.dp))
                                                            Text(
                                                                "测下载中…",
                                                                style = MaterialTheme
                                                                    .typography.bodySmall,
                                                                color = MaterialTheme
                                                                    .colorScheme.primary,
                                                                modifier = Modifier.weight(1f),
                                                            )
                                                        } else if (dlResult != null) {
                                                            val stale = isDownloadResultStale(
                                                                dlResult,
                                                                System.currentTimeMillis(),
                                                            )
                                                            Text(
                                                                "↓ ${"%.1f".format(dlResult.mbps)} MB/s · " +
                                                                    java.text.SimpleDateFormat(
                                                                        "HH:mm",
                                                                        java.util.Locale.getDefault(),
                                                                    ).format(
                                                                        java.util.Date(
                                                                            dlResult.testedAtMs
                                                                        )
                                                                    ) +
                                                                    (if (dlResult.source.isNotEmpty())
                                                                        " · " + dlResult.source
                                                                    else "") +
                                                                    if (stale) " · 已过期" else "",
                                                                style = MaterialTheme
                                                                    .typography.bodySmall,
                                                                color = if (stale) MaterialTheme
                                                                    .colorScheme.onSurfaceVariant
                                                                else Color(0xFF2E9E5B),
                                                                modifier = Modifier.weight(1f),
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis,
                                                            )
                                                        } else {
                                                            Spacer(Modifier.weight(1f))
                                                        }
                                                        if (isDownloadTestableNode(
                                                                proxy.name, proxy.isGroup
                                                            ) && (isSelectorGroup(group.type) ||
                                                                proxy.name == group.now)
                                                        ) {
                                                            TextButton(shape = RoundedCornerShape(50), colors = glassTextButtonColors(), 
                                                                onClick = {
                                                                    pendingDownloadTest =
                                                                        name to listOf(proxy.name)
                                                                },
                                                                enabled = ctl.running &&
                                                                    !ctl.downloadTestRunning &&
                                                                    !ctl.oneClickRunning,
                                                                modifier = Modifier.heightIn(
                                                                    min = 36.dp
                                                                ),
                                                            ) {
                                                                Text(
                                                                    "测下载",
                                                                    fontSize = 12.sp,
                                                                )
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                        if (row.size == 1) Spacer(Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    pendingDownloadTest?.let { (groupName, nodes) ->
        val groupInfo = ctl.groups.firstOrNull { it.first == groupName }?.second
        val selectorGroup = groupInfo != null && isSelectorGroup(groupInfo.type)
        AlertDialog(containerColor = glassDialogColor(), shape = RoundedCornerShape(28.dp), 
            onDismissRequest = { pendingDownloadTest = null },
            title = { Text("下载测速会消耗流量") },
            text = {
                Text(
                    "将真实下载测速文件测 ${nodes.size} 个节点的下载速度，" +
                        "每个节点最多下 25MB（慢的节点 5 秒到点就停，实际更少），" +
                        "预计最多消耗约 ${estimateDownloadTestTrafficMb(nodes.size)}MB 代理流量。" +
                        "测速源被限流时自动换备用源重试。\n\n" +
                        if (selectorGroup) {
                            "测速时临时切到被测节点，其他应用的流量也会跟着走，" +
                                "可能短暂变慢或断一下；测完自动恢复原来的节点。"
                        } else {
                            "这是自动组，只测当前节点，不切换。"
                        }
                )
            },
            confirmButton = {
                TextButton(shape = RoundedCornerShape(50), colors = glassTextButtonColors(), onClick = {
                    pendingDownloadTest = null
                    ctl.downloadSpeedTest(groupName, nodes)
                }) { Text("开始测速") }
            },
            dismissButton = {
                TextButton(shape = RoundedCornerShape(50), colors = glassTextButtonColors(), onClick = { pendingDownloadTest = null }) { Text("取消") }
            },
        )
    }
}

enum class ConnSort(val label: String) {
    Date("日期"), Traffic("流量"), TotalTraffic("总流量")
}

enum class ConnFilter(val label: String) {
    All("全部"), Active("活动"), Closed("已关闭")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConnectionsSheet(ctl: BoxController, onDismiss: () -> Unit) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var sort by remember { mutableStateOf(ConnSort.Date) }
    var filter by remember { mutableStateOf(ConnFilter.Active) }
    var query by remember { mutableStateOf("") }
    var sortMenu by remember { mutableStateOf(false) }
    var moreMenu by remember { mutableStateOf(false) }
    var confirmCloseAll by remember { mutableStateOf(false) }
    var detail by remember { mutableStateOf<Pair<ConnInfo, Boolean>?>(null) }
    var speeds by remember { mutableStateOf<Map<String, Pair<Long, Long>>>(emptyMap()) }

    LaunchedEffect(Unit) {
        while (true) {
            val before = ctl.connections.associate { it.id to (it.upload to it.download) }
            delay(1000)
            ctl.poll()
            speeds = ctl.connections.associate { c ->
                val p = before[c.id]
                c.id to if (p == null) (0L to 0L)
                else ((c.upload - p.first).coerceAtLeast(0) to
                    (c.download - p.second).coerceAtLeast(0))
            }
        }
    }

    val pool: List<Pair<ConnInfo, Boolean>> = when (filter) {
        ConnFilter.All -> ctl.connections.map { it to true } +
            ctl.closedConnections.map { it to false }
        ConnFilter.Active -> ctl.connections.map { it to true }
        ConnFilter.Closed -> ctl.closedConnections.map { it to false }
    }
    val filtered = if (query.isBlank()) pool else pool.filter { (c, _) ->
        c.target.contains(query, true) || c.process.contains(query, true) ||
            c.chains.any { it.contains(query, true) }
    }
    val sorted = when (sort) {
        ConnSort.Date -> filtered.sortedByDescending { it.first.start }
        ConnSort.Traffic -> filtered.sortedByDescending {
            val s = speeds[it.first.id]; (s?.first ?: 0) + (s?.second ?: 0)
        }
        ConnSort.TotalTraffic -> filtered.sortedByDescending {
            it.first.upload + it.first.download
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(Modifier.fillMaxHeight(0.92f).padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("连接", fontSize = 20.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.weight(1f))
                Box {
                    GlassIconButton(onClick = { sortMenu = true },
                        contentDescription = "排序", icon = Icons.Default.Sort)
                    GlassMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                        ConnSort.entries.forEach { s ->
                            GlassMenuItem(
                                text = { Text(s.label) },
                                onClick = { sort = s; sortMenu = false },
                            )
                        }
                    }
                }
                Box {
                    GlassIconButton(onClick = { moreMenu = true }, contentDescription = "更多", icon = Icons.Default.MoreVert)
                    GlassMenu(expanded = moreMenu, onDismissRequest = { moreMenu = false }) {
                        GlassMenuItem(
                            text = { Text("全部关闭") },
                            onClick = { moreMenu = false; confirmCloseAll = true },
                        )
                    }
                }
            }
            OutlinedTextField(shape = RoundedCornerShape(20.dp), colors = glassTextFieldColors(), 
                value = query, onValueChange = { query = it },
                placeholder = { Text("搜索连接…") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            )
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                ConnFilter.entries.forEachIndexed { index, f ->
                    SegmentedButton(colors = glassSegmentedColors(), 
                        selected = filter == f,
                        onClick = { filter = f },
                        shape = SegmentedButtonDefaults.itemShape(index, ConnFilter.entries.size),
                    ) { Text(f.label) }
                }
            }
            Spacer(Modifier.height(10.dp))
            if (sorted.isEmpty()) {
                Text(
                    when {
                        query.isNotBlank() -> "没有匹配的连接"
                        filter == ConnFilter.Active -> "暂无活动连接"
                        filter == ConnFilter.Closed -> "暂无已关闭连接"
                        else -> "暂无连接"
                    },
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 24.dp),
                )
            }
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(bottom = 24.dp),
            ) {
                items(sorted, key = { it.first.id + it.second }) { (conn, active) ->
                    ConnectionCard(
                        conn, speeds[conn.id], active,
                        onClick = { detail = conn to active },
                        onClose = { ctl.closeConnection(conn.id) },
                    )
                }
            }
        }
    }

    if (confirmCloseAll) {
        AlertDialog(containerColor = glassDialogColor(), shape = RoundedCornerShape(28.dp), 
            onDismissRequest = { confirmCloseAll = false },
            title = { Text("关闭所有连接？") },
            confirmButton = {
                TextButton(shape = RoundedCornerShape(50), colors = glassTextButtonColors(), onClick = {
                    confirmCloseAll = false
                    ctl.closeAllConnections()
                }) { Text("全部关闭") }
            },
            dismissButton = {
                TextButton(shape = RoundedCornerShape(50), colors = glassTextButtonColors(), onClick = { confirmCloseAll = false }) { Text("取消") }
            },
        )
    }

    detail?.let { (conn, active) ->
        ConnectionDetailDialog(
            conn, active,
            onDismiss = { detail = null },
            onClose = {
                ctl.closeConnection(conn.id)
                detail = null
            },
        )
    }
}

@Composable
private fun ConnectionDetailDialog(
    conn: ConnInfo,
    active: Boolean,
    onDismiss: () -> Unit,
    onClose: () -> Unit,
) {
    val fmt = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.getDefault())
    fun row(label: String, value: String) = label to value
    val basic = listOf(
        row("状态", if (active) "活动" else "已关闭"),
        row("创建时间", if (conn.start > 0) fmt.format(java.util.Date(conn.start)) else "—"),
        row("时长", if (conn.start > 0)
            formatElapsed(System.currentTimeMillis() - conn.start) else "—"),
        row("域名", conn.host.ifEmpty { "—" }),
        row("目标", conn.target),
        row("网络", conn.network.uppercase()),
    )
    val metadata = listOf(
        row("入站", conn.inbound),
        row("出站", conn.chains.firstOrNull() ?: "DIRECT"),
        row("链", conn.chains.reversed().joinToString(" | ").ifEmpty { "DIRECT" }),
        row("匹配规则", conn.rule.ifEmpty { "—" }),
        row("上行流量", formatBytes(conn.upload)),
        row("下行流量", formatBytes(conn.download)),
    )
    val process = listOf(
        row("包名", conn.process.ifEmpty { "—" }),
    )
    AlertDialog(containerColor = glassDialogColor(), shape = RoundedCornerShape(28.dp), 
        onDismissRequest = onDismiss,
        title = { Text("连接详情") },
        text = {
            LazyColumn(Modifier.fillMaxHeight(0.7f)) {
                listOf("基本信息" to basic, "元数据" to metadata, "进程信息" to process)
                    .forEach { (title, rows) ->
                        item {
                            Text(
                                title, fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(vertical = 8.dp),
                            )
                        }
                        items(rows) { (label, value) ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                                Text(
                                    label,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.width(90.dp),
                                    fontSize = 13.sp,
                                )
                                Text(value, fontSize = 13.sp, modifier = Modifier.weight(1f))
                            }
                        }
                    }
            }
        },
        confirmButton = {
            if (active) {
                TextButton(shape = RoundedCornerShape(50), colors = glassTextButtonColors(), onClick = onClose) { Text("关闭") }
            }
        },
        dismissButton = {
            TextButton(shape = RoundedCornerShape(50), colors = glassTextButtonColors(), onClick = onDismiss) { Text("好") }
        },
    )
}

@Composable
private fun ConnectionCard(
    conn: ConnInfo,
    speed: Pair<Long, Long>?,
    active: Boolean,
    onClick: () -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val icon: Drawable? = remember(conn.process) {
        if (conn.process.contains('.')) {
            runCatching { context.packageManager.getApplicationIcon(conn.process) }.getOrNull()
        } else null
    }
    Card(
        shape = RoundedCornerShape(26.dp),
        border = glassBorder(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        modifier = Modifier.fillMaxWidth().clickable { onClick() },
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.Top) {
            // 左侧应用图标 + 图标下小字应用名（归属不到显示未知应用）
            Column(
                Modifier.width(52.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (icon != null) {
                    Image(
                        bitmap = remember(icon) { icon.toBitmap(96, 96).asImageBitmap() },
                        contentDescription = null,
                        modifier = Modifier.size(36.dp).clip(RoundedCornerShape(8.dp)),
                    )
                } else {
                    Box(
                        Modifier.size(36.dp).clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Default.Apps, null, Modifier.size(20.dp))
                    }
                }
                Spacer(Modifier.height(3.dp))
                Text(
                    rememberAppLabel(conn.process),
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${conn.network.uppercase()} ${conn.target}",
                        fontSize = 15.sp, fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f),
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        if (active) "活动" else "已关闭", fontSize = 12.sp,
                        color = if (active) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(4.dp))
                // 按截图版式：上传速度|累计 + 入站标识；下载速度|累计 + 节点链路（保留）
                Row {
                    Text(
                        "↑ ${formatSpeed(speed?.first ?: 0)} | ${formatBytes(conn.upload)}",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        conn.inbound,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(2.dp))
                Row {
                    Text(
                        "↓ ${formatSpeed(speed?.second ?: 0)} | ${formatBytes(conn.download)}",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        conn.chains.reversed().joinToString(" | ").ifEmpty { "DIRECT" },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (active) {
                GlassIconButton(onClick = onClose,
                    contentDescription = "关闭连接", icon = Icons.Default.Close)
            }
        }
    }
}
