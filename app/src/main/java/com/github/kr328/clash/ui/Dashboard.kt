package com.github.kr328.clash.ui

import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DataUsage
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.WidthFull
import androidx.compose.material.icons.filled.WidthNormal
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.activity.compose.BackHandler
import kotlin.math.roundToInt
import kotlinx.coroutines.withTimeoutOrNull
import com.github.kr328.clash.core.model.TunnelState
import com.github.kr328.clash.service.model.Profile
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun BigCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Card(
        modifier = modifier.fillMaxWidth()
            .shadow(18.dp, RoundedCornerShape(28.dp),
                ambientColor = Color(0xFF2563EB).copy(alpha = 0.35f),
                spotColor = Color(0xFF9333EA).copy(alpha = 0.35f)),
        shape = RoundedCornerShape(28.dp),
        border = glassBorder(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
    ) {
        Column(Modifier.padding(16.dp)) { content() }
    }
}

@Composable
fun CardHeader(icon: @Composable () -> Unit, title: String, trailing: @Composable () -> Unit = {}) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        icon()
        Spacer(Modifier.width(8.dp))
        Text(
            title, style = MaterialTheme.typography.titleMedium,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.weight(1f))
        trailing()
    }
}

@Composable
fun DashboardPage(
    ctl: BoxController,
    active: Boolean = true,
    onAddProfile: () -> Unit,
    onEditProfile: (Profile) -> Unit,
    onOpenConnections: () -> Unit,
    onEditingChange: (Boolean) -> Unit = {},
) {
    var menuOpen by remember { mutableStateOf(false) }
    var itemsOpen by remember { mutableStateOf(false) }
    var selectOpen by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var layoutVersion by remember { mutableStateOf(0) }

    // 编辑模式返回键：先退出编辑，不退 App
    BackHandler(enabled = editing && active) { editing = false }
    // 编辑模式上报 App 层：编辑拖组件/拉边时禁用 pager 左右翻页
    androidx.compose.runtime.LaunchedEffect(editing) { onEditingChange(editing) }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { onEditingChange(false) }
    }

    val order = remember { mutableStateListOf<DashItem>() }
    val layouts = remember { mutableStateMapOf<DashItem, DashLayout>() }
    androidx.compose.runtime.LaunchedEffect(layoutVersion) {
        order.clear()
        order.addAll(ctl.prefs.dashOrder())
        layouts.clear()
        DashItem.entries.forEach { layouts[it] = ctl.prefs.dashLayout(it) }
    }
    val visible = order.filter { item ->
        ctl.prefs.dashEnabled(item) &&
            (ctl.running || editing || item == DashItem.Profile || item == DashItem.Remaining)
    }

    fun persistOrder() {
        // 可见项的新顺序写回完整顺序（隐藏项位置不动）
        val visibleSet = visible.toSet()
        val queue = ArrayDeque(order.filter { it in visibleSet })
        val full = ctl.prefs.dashOrder().map { if (it in visibleSet) queue.removeFirst() else it }
        ctl.prefs.setDashOrder(full)
    }

    fun moveVisible(from: Int, to: Int) {
        if (from == to || from !in visible.indices || to !in visible.indices) return
        val item = visible[from]
        order.remove(item)
        val targetItem = visible[to]
        val insertAt = order.indexOf(targetItem)
        order.add(insertAt, item)
        persistOrder()
    }

    fun updateLayout(item: DashItem, layout: DashLayout, persist: Boolean) {
        val span = clampDashSpan(layout.span)
        val normalized = DashLayout(
            span, clampDashHeight(layout.heightDp),
            clampDashWidthFraction(span, layout.widthFraction),
        )
        layouts[item] = normalized
        if (persist) ctl.prefs.setDashLayout(item, normalized)
    }

    val gridState = rememberLazyGridState()
    var draggingItem by remember { mutableStateOf<DashItem?>(null) }
    var dragOffset by remember { mutableStateOf(Offset.Zero) }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("首页", fontSize = 24.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.weight(1f))
            if (editing) {
                TextButton(shape = RoundedCornerShape(50), colors = glassTextButtonColors(), onClick = {
                    ctl.prefs.resetDash(); layoutVersion++
                }) {
                    Icon(Icons.Default.RestartAlt, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("重置")
                }
                TextButton(shape = RoundedCornerShape(50), colors = glassTextButtonColors(), onClick = { editing = false }) { Text("完成") }
            } else {
                Box {
                    GlassIconButton(onClick = { menuOpen = true }, contentDescription = "更多", icon = Icons.Default.MoreVert)
                    GlassMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        GlassMenuItem(
                            text = { Text("选择组件") },
                            leadingIcon = { Icon(Icons.Default.Widgets, null) },
                            onClick = { menuOpen = false; itemsOpen = true },
                        )
                        GlassMenuItem(
                            text = { Text("编辑布局") },
                            leadingIcon = { Icon(Icons.Default.Edit, null) },
                            onClick = { menuOpen = false; editing = true },
                        )
                        GlassMenuItem(
                            text = { Text("重置布局") },
                            leadingIcon = { Icon(Icons.Default.RestartAlt, null) },
                            onClick = {
                                menuOpen = false
                                ctl.prefs.resetDash(); layoutVersion++
                            },
                        )
                    }
                }
            }
        }
        if (editing) {
            Text(
                "长按拖动换位置；拖右边缘改宽、底部改高、右下角同时改；右上角可切半宽/全宽或隐藏，改动自动保存",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
            )
        }

        BoxWithConstraints(Modifier.fillMaxSize()) {
        val rowWidthDp = (maxWidth - 32.dp).value.coerceAtLeast(1f)
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            state = gridState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            userScrollEnabled = draggingItem == null,
        ) {
            items(
                visible,
                key = { it.key },
                span = { GridItemSpan(layouts[it]?.span ?: 1) },
            ) { item ->
                val layout = layouts[item] ?: migrateDashLayout(defaultDashSize(item))
                val isDragging = draggingItem == item
                val haptic = LocalHapticFeedback.current
                Box(
                    Modifier
                        .fillMaxWidth(layout.widthFraction)
                        .height(scaledDashHeight(layout.heightDp, ctl.fontScale).dp)
                        .then(
                            // 非编辑状态长按任意组件直接进编辑模式（震动反馈）；
                            // Initial 通道只观察，长按成立后吞掉抬起，不误触开关/按钮
                            if (!editing) Modifier.pointerInput(item) {
                                awaitPointerEventScope {
                                    while (true) {
                                        val down = awaitFirstDown(
                                            pass = PointerEventPass.Initial
                                        )
                                        val longPressed = withTimeoutOrNull(
                                            viewConfiguration.longPressTimeoutMillis
                                        ) {
                                            var finished = false
                                            while (!finished) {
                                                val event = awaitPointerEvent(
                                                    PointerEventPass.Initial
                                                )
                                                val change = event.changes
                                                    .firstOrNull { it.id == down.id }
                                                if (change == null ||
                                                    !change.pressed ||
                                                    (change.position - down.position)
                                                        .getDistance() >
                                                        viewConfiguration.touchSlop
                                                ) finished = true
                                            }
                                            false
                                        } ?: true
                                        if (longPressed) {
                                            haptic.performHapticFeedback(
                                                HapticFeedbackType.LongPress
                                            )
                                            editing = true
                                            var done = false
                                            while (!done) {
                                                val event = awaitPointerEvent(
                                                    PointerEventPass.Initial
                                                )
                                                event.changes.forEach { it.consume() }
                                                if (event.changes.any {
                                                        !it.pressed
                                                    }
                                                ) done = true
                                            }
                                        }
                                    }
                                }
                            } else Modifier
                        )
                        .then(if (isDragging) Modifier.zIndex(1f) else Modifier)
                        .then(
                            if (isDragging) Modifier.graphicsLayer {
                                translationX = dragOffset.x
                                translationY = dragOffset.y
                                scaleX = 1.03f
                                scaleY = 1.03f
                            } else Modifier
                        )
                        .then(
                            if (isDragging) Modifier.shadow(12.dp, RoundedCornerShape(24.dp))
                            else Modifier
                        )
                        .animateItem()
                ) {
                    // 字号随组件大小缩放（面积越大字越大，有上下限）
                    val baseDensity = LocalDensity.current
                    CompositionLocalProvider(
                        LocalDensity provides Density(
                            baseDensity.density,
                            baseDensity.fontScale * dashFontScale(layout),
                        )
                    ) {
                        DashCard(
                            item, layout, ctl, onAddProfile, onEditProfile,
                            onOpenConnections,
                            onSelectProfile = { selectOpen = true },
                        )
                    }
                    if (editing) {
                        // 编辑覆盖层：长按拖动换位（盖住卡片内容点击）
                        val density = LocalDensity.current
                        Box(
                            Modifier.fillMaxSize()
                                .clip(RoundedCornerShape(24.dp))
                                .background(
                                    MaterialTheme.colorScheme.secondaryContainer
                                        .copy(alpha = if (isDragging) 0.45f else 0.25f)
                                )
                                .pointerInput(item, visible) {
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = {
                                            draggingItem = item
                                            dragOffset = Offset.Zero
                                        },
                                        onDragEnd = {
                                            draggingItem = null
                                            dragOffset = Offset.Zero
                                            persistOrder()
                                        },
                                        onDragCancel = {
                                            draggingItem = null
                                            dragOffset = Offset.Zero
                                        },
                                    ) { change, amount ->
                                        change.consume()
                                        dragOffset += amount
                                        val infos = gridState.layoutInfo.visibleItemsInfo
                                        val self = infos.firstOrNull { it.key == item.key }
                                            ?: return@detectDragGesturesAfterLongPress
                                        val center = Offset(
                                            self.offset.x + self.size.width / 2f + dragOffset.x,
                                            self.offset.y + self.size.height / 2f + dragOffset.y,
                                        )
                                        val target = infos.firstOrNull { info ->
                                            info.key != item.key && visible.any { it.key == info.key } &&
                                                center.x >= info.offset.x &&
                                                center.x <= info.offset.x + info.size.width &&
                                                center.y >= info.offset.y &&
                                                center.y <= info.offset.y + info.size.height
                                        } ?: return@detectDragGesturesAfterLongPress
                                        val fromIdx = visible.indexOf(item)
                                        val toIdx = visible.indexOfFirst { it.key == target.key }
                                        if (fromIdx >= 0 && toIdx >= 0 && fromIdx != toIdx) {
                                            moveVisible(fromIdx, toIdx)
                                        }
                                    }
                                }
                        )
                        // 宽度/隐藏按钮（右上角）
                        Row(
                            Modifier.align(Alignment.TopEnd).padding(6.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            EditChip(
                                if (layout.wide) Icons.Default.WidthNormal
                                else Icons.Default.WidthFull,
                                if (layout.wide) "改半宽" else "改全宽",
                            ) {
                                updateLayout(
                                    item,
                                    layout.copy(span = if (layout.wide) 1 else 2, widthFraction = 1f),
                                    persist = true,
                                )
                            }
                            if (item != DashItem.Profile) {
                                EditChip(Icons.Default.VisibilityOff, "隐藏") {
                                    ctl.prefs.setDashEnabled(item, false)
                                    layoutVersion++
                                }
                            }
                        }
                        // 底部高度手柄：上下拖动连续调高
                        var heightDragAcc by remember(item) { mutableStateOf(0f) }
                        Box(
                            Modifier.align(Alignment.BottomStart)
                                .fillMaxWidth()
                                .padding(end = 44.dp)
                                .height(36.dp)
                                .pointerInput(item) {
                                    detectVerticalDragGestures(
                                        onDragStart = { heightDragAcc = 0f },
                                        onDragEnd = {
                                            layouts[item]?.let {
                                                ctl.prefs.setDashLayout(item, it)
                                            }
                                        },
                                        onDragCancel = {
                                            layouts[item]?.let {
                                                ctl.prefs.setDashLayout(item, it)
                                            }
                                        },
                                    ) { change, dragAmount ->
                                        change.consume()
                                        heightDragAcc += dragAmount
                                        val deltaDp = with(density) {
                                            heightDragAcc.toDp().value.roundToInt()
                                        }
                                        if (deltaDp != 0) {
                                            val current = layouts[item] ?: layout
                                            updateLayout(
                                                item,
                                                current.copy(
                                                    heightDp = clampDashHeight(
                                                        current.heightDp +
                                                            dashHeightBaseDelta(
                                                                deltaDp, ctl.fontScale
                                                            )
                                                    )
                                                ),
                                                persist = false,
                                            )
                                            heightDragAcc -= with(density) { deltaDp.dp.toPx() }
                                        }
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Row(
                                Modifier.clip(RoundedCornerShape(50))
                                    .background(
                                        MaterialTheme.colorScheme.surfaceContainerHighest
                                    )
                                    .padding(horizontal = 12.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    Icons.Default.UnfoldMore, contentDescription = "拖动调高度",
                                    Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    "${scaledDashHeight(layout.heightDp, ctl.fontScale)}dp",
                                    fontSize = 12.sp,
                                )
                            }
                        }
                        // 右边缘宽度手柄：左右拖连续改宽（半宽到全宽顺滑吸附换列）
                        var widthDragAcc by remember(item) { mutableStateOf(0f) }
                        Box(
                            Modifier.align(Alignment.CenterEnd)
                                .width(36.dp)
                                .fillMaxHeight(0.55f)
                                .pointerInput(item, rowWidthDp) {
                                    detectHorizontalDragGestures(
                                        onDragStart = { widthDragAcc = 0f },
                                        onDragEnd = {
                                            layouts[item]?.let {
                                                ctl.prefs.setDashLayout(item, it)
                                            }
                                        },
                                        onDragCancel = {
                                            layouts[item]?.let {
                                                ctl.prefs.setDashLayout(item, it)
                                            }
                                        },
                                    ) { change, dragAmount ->
                                        change.consume()
                                        widthDragAcc += dragAmount
                                        val deltaDp = with(density) {
                                            widthDragAcc.toDp().value
                                        }
                                        if (kotlin.math.abs(deltaDp) >= 1f) {
                                            val current = layouts[item] ?: layout
                                            val (span, fraction) = snapDashWidth(
                                                current.rowFraction + deltaDp / rowWidthDp
                                            )
                                            updateLayout(
                                                item,
                                                current.copy(
                                                    span = span, widthFraction = fraction
                                                ),
                                                persist = false,
                                            )
                                            widthDragAcc -= with(density) {
                                                deltaDp.dp.toPx()
                                            }
                                        }
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                Modifier.clip(RoundedCornerShape(50))
                                    .background(
                                        MaterialTheme.colorScheme.surfaceContainerHighest
                                    )
                                    .padding(horizontal = 4.dp, vertical = 10.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    Icons.Default.SwapHoriz,
                                    contentDescription = "拖动调宽度",
                                    Modifier.size(16.dp),
                                )
                            }
                        }
                        // 右下角手柄：斜拖同时改高矮宽窄
                        var cornerDragAcc by remember(item) { mutableStateOf(Offset.Zero) }
                        Box(
                            Modifier.align(Alignment.BottomEnd)
                                .size(48.dp)
                                .pointerInput(item, rowWidthDp) {
                                    detectDragGestures(
                                        onDragStart = { cornerDragAcc = Offset.Zero },
                                        onDragEnd = {
                                            layouts[item]?.let {
                                                ctl.prefs.setDashLayout(item, it)
                                            }
                                        },
                                        onDragCancel = {
                                            layouts[item]?.let {
                                                ctl.prefs.setDashLayout(item, it)
                                            }
                                        },
                                    ) { change, dragAmount ->
                                        change.consume()
                                        cornerDragAcc += dragAmount
                                        val dxDp = with(density) {
                                            cornerDragAcc.x.toDp().value
                                        }
                                        val dyDp = with(density) {
                                            cornerDragAcc.y.toDp().value.roundToInt()
                                        }
                                        if (kotlin.math.abs(dxDp) >= 1f || dyDp != 0) {
                                            val current = layouts[item] ?: layout
                                            val (span, fraction) = snapDashWidth(
                                                current.rowFraction + dxDp / rowWidthDp
                                            )
                                            updateLayout(
                                                item,
                                                current.copy(
                                                    span = span,
                                                    widthFraction = fraction,
                                                    heightDp = clampDashHeight(
                                                        current.heightDp +
                                                            dashHeightBaseDelta(
                                                                dyDp, ctl.fontScale
                                                            )
                                                    ),
                                                ),
                                                persist = false,
                                            )
                                            cornerDragAcc -= Offset(
                                                with(density) { dxDp.dp.toPx() },
                                                with(density) { dyDp.dp.toPx() },
                                            )
                                        }
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                Modifier.clip(CircleShape)
                                    .background(
                                        MaterialTheme.colorScheme.surfaceContainerHighest
                                    )
                                    .padding(6.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    Icons.Default.OpenInFull,
                                    contentDescription = "拖动同时调高宽",
                                    Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }
            }
            item(span = { GridItemSpan(2) }) { Spacer(Modifier.height(88.dp)) }
        }
        }
    }

    if (itemsOpen) {
        DashItemsSheet(
            ctl = ctl,
            onDismiss = { itemsOpen = false; layoutVersion++ },
        )
    }
    if (selectOpen) {
        ProfileSelectSheet(
            ctl = ctl,
            onDismiss = { selectOpen = false },
            onEdit = { selectOpen = false; onEditProfile(it) },
        )
    }
}

@Composable
private fun EditChip(icon: ImageVector, desc: String, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .clickable { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = desc, Modifier.size(20.dp))
    }
}

@Composable
private fun DashCard(
    item: DashItem,
    layout: DashLayout,
    ctl: BoxController,
    onAddProfile: () -> Unit,
    onEditProfile: (Profile) -> Unit,
    onOpenConnections: () -> Unit,
    onSelectProfile: () -> Unit,
) {
    when (item) {
        DashItem.Upload -> TrafficCard(true, layout, ctl)
        DashItem.Download -> TrafficCard(false, layout, ctl)
        DashItem.Remaining -> RemainingCard(layout, ctl)
        DashItem.Debug -> BigCard(Modifier.fillMaxSize()) {
            CardHeader(
                { Icon(Icons.Default.BugReport, null, Modifier.size(18.dp)) }, "调试"
            )
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) {
                    Text("内存", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("${ctl.memoryMb} MB", fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Column(Modifier.weight(1f)) {
                    Text("协程", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("${ctl.goroutines}", fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (!layout.compact) {
                Spacer(Modifier.height(10.dp))
                Text(
                    "核心 mihomo 进程占用与协程数",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        DashItem.Connections -> BigCard(
            Modifier.fillMaxSize().clickable { onOpenConnections() }
        ) {
            CardHeader(
                { Icon(Icons.Default.SwapVert, null, Modifier.size(18.dp)) }, "连接"
            )
            Spacer(Modifier.height(10.dp))
            val inbound = ctl.connections.size
            val outbound = ctl.connections.count { c ->
                c.chains.none { it.equals("DIRECT", true) }
            }
            Row(Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) {
                    Text("入站", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("$inbound", fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Column(Modifier.weight(1f)) {
                    Text("出站", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("$outbound", fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (!layout.compact) {
                Spacer(Modifier.height(10.dp))
                Text(
                    "点按查看连接列表",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        DashItem.ClashMode -> BigCard(Modifier.fillMaxSize()) {
            CardHeader(
                { Icon(Icons.Default.SwapVert, null, Modifier.size(18.dp)) }, "模式"
            )
            Spacer(Modifier.height(12.dp))
            val modes = if (layout.compact) {
                listOf(
                    TunnelState.Mode.Rule to "海外",
                    TunnelState.Mode.Global to "全局",
                    TunnelState.Mode.Direct to "关闭",
                )
            } else {
                listOf(
                    TunnelState.Mode.Rule to "海外代理",
                    TunnelState.Mode.Global to "全局代理",
                    TunnelState.Mode.Direct to "关闭代理",
                )
            }
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                modes.forEachIndexed { index, (mode, label) ->
                    SegmentedButton(colors = glassSegmentedColors(), 
                        selected = ctl.mode == mode,
                        onClick = { ctl.switchMode(mode) },
                        shape = SegmentedButtonDefaults.itemShape(index, modes.size),
                        icon = {
                            if (ctl.mode == mode && !layout.compact) {
                                Icon(Icons.Default.Check, null, Modifier.size(16.dp))
                            }
                        },
                    ) { Text(label, maxLines = 1) }
                }
            }
        }
        DashItem.Profile -> ProfileCard(layout, ctl, onAddProfile, onEditProfile, onSelectProfile)
    }
}

/** 带转圈进行中状态的刷新按钮：进行中禁用防重复点。 */
@Composable
private fun SpinningRefreshButton(
    spinning: Boolean,
    description: String,
    onClick: () -> Unit,
) {
    val rotation = if (spinning) {
        val transition = androidx.compose.animation.core.rememberInfiniteTransition(
            label = "refresh-spin"
        )
        val angle by transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = androidx.compose.animation.core.infiniteRepeatable(
                androidx.compose.animation.core.tween(
                    900,
                    easing = androidx.compose.animation.core.LinearEasing,
                )
            ),
            label = "refresh-spin-angle",
        )
        angle
    } else 0f
    GlassIconButton(
        onClick = onClick,
        contentDescription = description,
        icon = Icons.Default.Refresh,
        enabled = !spinning,
        iconModifier = Modifier.graphicsLayer { rotationZ = rotation },
    )
}

@Composable
private fun RemainingCard(layout: DashLayout, ctl: BoxController) {
    val active = ctl.activeProfile ?: ctl.profiles.firstOrNull()
    val info = remember(active?.uuid, ctl.trafficInfoTick) {
        active?.let { ctl.prefs.subscriptionInfo(it.uuid) }
    }
    BigCard(Modifier.fillMaxSize()) {
        CardHeader(
            { Icon(Icons.Default.DataUsage, null, Modifier.size(18.dp)) }, "剩余流量"
        ) {
            if (active != null) {
                // 手动刷新：图标转圈 + 防重复点，成功看「更新于」时间，
                // 失败/无流量信息/本地配置由控制器弹大白话提示
                SpinningRefreshButton(
                    spinning = ctl.refreshingTraffic,
                    description = "刷新流量信息",
                ) {
                    ctl.refreshTrafficInfo(active, force = true, manual = true)
                }
            }
        }
        when {
            active == null -> Text(
                "暂无配置文件",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 8.dp),
            )
            info == null -> {
                Spacer(Modifier.height(6.dp))
                Text("配置未提供流量信息", fontSize = 17.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!layout.compact) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "订阅服务器未返回流量信息（subscription-userinfo），更新配置后自动读取",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            else -> {
                Spacer(Modifier.height(4.dp))
                if (info.hasTotal) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            formatBytes(info.remaining),
                            fontSize = if (layout.compact) 20.sp else 26.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "剩余",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 4.dp),
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                            .copy(alpha = 0.45f),
                        progress = {
                            (info.used.toFloat() / info.total.toFloat()).coerceIn(0f, 1f)
                        },
                        modifier = Modifier.fillMaxWidth().height(8.dp)
                            .clip(RoundedCornerShape(4.dp)),
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "已用 ${formatBytes(info.used)} / 总量 ${formatBytes(info.total)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Text(
                        "已用 ${formatBytes(info.used)}",
                        fontSize = 20.sp, fontWeight = FontWeight.Medium,
                    )
                    Text(
                        "配置未提供总量",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (!layout.compact) {
                    Spacer(Modifier.height(6.dp))
                    val expireText = when {
                        info.unlimited -> "到期时间：无限期限"
                        info.expired() -> "已到期（" +
                            SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
                                .format(Date(info.expireSec * 1000)) + "）"
                        else -> "到期 " + SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
                            .format(Date(info.expireSec * 1000))
                    }
                    Text(
                        expireText,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (info.expired()) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (layout.wide) {
                        Text(
                            "上传 ${formatBytes(info.upload)} · 下载 ${formatBytes(info.download)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                // 刷新成功的明确反馈：更新时间随每次成功刷新变化
                Spacer(Modifier.height(4.dp))
                Text(
                    "更新于 " + SimpleDateFormat("HH:mm:ss", Locale.getDefault())
                        .format(Date(info.fetchedAt)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun TrafficCard(upload: Boolean, layout: DashLayout, ctl: BoxController) {
    val speed = if (upload) ctl.uploadSpeed else ctl.downloadSpeed
    val total = if (upload) ctl.uploadTotal else ctl.downloadTotal
    val history = if (upload) ctl.uploadHistory else ctl.downloadHistory
    BigCard(Modifier.fillMaxSize()) {
        CardHeader(
            {
                Icon(
                    if (upload) Icons.Default.ArrowUpward else Icons.Default.ArrowDownward,
                    null, Modifier.size(18.dp),
                )
            },
            if (upload) "代理上传" else "代理下载",
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "当前速度",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(formatSpeed(speed), fontSize = 22.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            "本次运行累计 " + formatBytes(total) + " · 只算走节点，直连不计",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        val chartHeight = (scaledDashHeight(layout.heightDp, ctl.fontScale) - 116)
            .coerceIn(24, 260).dp
        Sparkline(history, Modifier.fillMaxWidth().height(chartHeight))
    }
}

@Composable
fun Sparkline(values: List<Long>, modifier: Modifier = Modifier) {
    val color = MaterialTheme.colorScheme.primary
    Canvas(modifier) {
        if (values.size < 2) return@Canvas
        val max = (values.maxOrNull() ?: 1L).coerceAtLeast(1L).toFloat()
        val stepX = size.width / (values.size - 1).coerceAtLeast(1)
        val path = Path()
        values.forEachIndexed { idx, v ->
            val x = idx * stepX
            val y = size.height - (v / max) * (size.height - 4f) - 2f
            if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, color, style = Stroke(width = 2.5f))
        drawLine(
            color.copy(alpha = 0.35f),
            Offset(0f, size.height - 1f),
            Offset(size.width, size.height - 1f),
            strokeWidth = 1.5f,
        )
    }
}

@Composable
private fun ProfileCard(
    layout: DashLayout,
    ctl: BoxController,
    onAddProfile: () -> Unit,
    onEditProfile: (Profile) -> Unit,
    onSelectProfile: () -> Unit,
) {
    BigCard(Modifier.fillMaxSize()) {
        CardHeader(
            { Icon(Icons.Default.Description, null, Modifier.size(18.dp)) },
            "配置",
        ) {
            GlassIconButton(onClick = onAddProfile,
                contentDescription = "添加配置", icon = Icons.Default.Add)
        }
        val active = ctl.activeProfile ?: ctl.profiles.firstOrNull()
        if (active == null) {
            Spacer(Modifier.height(8.dp))
            Text(
                "暂无配置文件",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 8.dp),
            )
        } else {
            Spacer(Modifier.height(6.dp))
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onSelectProfile() }
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val icon = ctl.prefs.profileIcon(active.uuid)
                Icon(
                    profileIconVector(icon) ?: Icons.Default.Description,
                    null, Modifier.size(20.dp),
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    active.name, fontSize = 17.sp,
                    modifier = Modifier.weight(1f),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Icon(Icons.Default.ExpandMore, contentDescription = "选择配置")
            }
            if (!layout.compact) {
                val meta = ctl.prefs.remoteMeta(active.uuid)
                val typeLabel =
                    if (active.type == Profile.Type.Url || meta != null) "远程" else "本地"
                val updated = meta?.lastUpdatedAt ?: active.updatedAt
                Text(
                    "$typeLabel · ${formatRelative(updated)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(4.dp))
                Row {
                    GlassIconButton(onClick = { onEditProfile(active) },
                        contentDescription = "编辑", icon = Icons.Default.Edit)
                    // 更新配置：转圈 + 防重复点，成功/失败/本地配置都有提示
                    SpinningRefreshButton(
                        spinning = ctl.updatingProfile == active.uuid,
                        description = "更新配置",
                    ) {
                        ctl.refreshProfile(active)
                    }
                    GlassIconButton(onClick = { ctl.shareProfile(active) },
                        contentDescription = "分享", icon = Icons.Default.IosShare)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashItemsSheet(ctl: BoxController, onDismiss: () -> Unit) {
    var items by remember { mutableStateOf(ctl.prefs.dashOrder()) }
    var version by remember { mutableStateOf(0) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 32.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("选择组件", fontSize = 20.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.weight(1f))
                Row(
                    Modifier.heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable {
                            ctl.prefs.resetDash()
                            items = ctl.prefs.dashOrder()
                            version++
                        }.padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Default.RestartAlt, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("重置")
                }
            }
            Text(
                "勾选要在首页显示的组件，拖动手柄排序，右侧调宽高（编辑布局里可长按拖动换位、拖底部调高）",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            items.forEach { item ->
                Card(
                    shape = RoundedCornerShape(20.dp),
                    border = glassBorder(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    ),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                ) {
                    Row(
                        Modifier.heightIn(min = 56.dp)
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val density = LocalDensity.current
                        var dragAcc by remember(item) { mutableStateOf(0f) }
                        Icon(
                            Icons.Default.DragHandle, contentDescription = "拖动排序",
                            modifier = Modifier.size(48.dp)
                                .padding(12.dp)
                                .pointerInput(item, items) {
                                    val threshold = with(density) { 64.dp.toPx() }
                                    detectVerticalDragGestures(
                                        onDragEnd = { dragAcc = 0f },
                                        onDragCancel = { dragAcc = 0f },
                                    ) { change, dragAmount ->
                                        change.consume()
                                        dragAcc += dragAmount
                                        val current = items.indexOf(item)
                                        when {
                                            dragAcc > threshold && current < items.lastIndex -> {
                                                val new = items.toMutableList()
                                                val tmp = new[current + 1]
                                                new[current + 1] = new[current]
                                                new[current] = tmp
                                                items = new
                                                ctl.prefs.setDashOrder(new)
                                                dragAcc = 0f
                                            }
                                            dragAcc < -threshold && current > 0 -> {
                                                val new = items.toMutableList()
                                                val tmp = new[current - 1]
                                                new[current - 1] = new[current]
                                                new[current] = tmp
                                                items = new
                                                ctl.prefs.setDashOrder(new)
                                                dragAcc = 0f
                                            }
                                        }
                                    }
                                },
                        )
                        var checked by remember(version, item) {
                            mutableStateOf(ctl.prefs.dashEnabled(item))
                        }
                        Row(
                            Modifier.weight(1f).heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable(enabled = item != DashItem.Profile) {
                                    checked = !checked
                                    ctl.prefs.setDashEnabled(item, checked)
                                },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(colors = glassCheckboxColors(), 
                                checked = checked,
                                onCheckedChange = if (item == DashItem.Profile) null else {
                                    { v: Boolean ->
                                        checked = v
                                        ctl.prefs.setDashEnabled(item, v)
                                    }
                                },
                                enabled = item != DashItem.Profile,
                            )
                            Text(item.label)
                        }
                        var layout by remember(version, item) {
                            mutableStateOf(ctl.prefs.dashLayout(item))
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            SingleChoiceSegmentedButtonRow {
                                listOf(1 to "半宽", 2 to "全宽").forEachIndexed { index, (span, label) ->
                                    SegmentedButton(colors = glassSegmentedColors(), 
                                        selected = layout.span == span,
                                        onClick = {
                                            layout = layout.copy(span = span)
                                            ctl.prefs.setDashLayout(item, layout)
                                        },
                                        shape = SegmentedButtonDefaults.itemShape(index, 2),
                                        icon = {},
                                        modifier = Modifier.heightIn(min = 44.dp),
                                    ) { Text(label) }
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "高度",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                IconButton(
                                    onClick = {
                                        layout = layout.copy(
                                            heightDp = steppedDashHeight(layout.heightDp, -24)
                                        )
                                        ctl.prefs.setDashLayout(item, layout)
                                    },
                                    modifier = Modifier.size(44.dp),
                                ) { Text("−", fontSize = 20.sp) }
                                Text(
                                    "${scaledDashHeight(layout.heightDp, ctl.fontScale)}dp",
                                    fontSize = 13.sp,
                                )
                                IconButton(
                                    onClick = {
                                        layout = layout.copy(
                                            heightDp = steppedDashHeight(layout.heightDp, 24)
                                        )
                                        ctl.prefs.setDashLayout(item, layout)
                                    },
                                    modifier = Modifier.size(44.dp),
                                ) { Icon(Icons.Default.Add, contentDescription = "增高") }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileSelectSheet(
    ctl: BoxController,
    onDismiss: () -> Unit,
    onEdit: (Profile) -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 32.dp)) {
            Text("配置", fontSize = 20.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(12.dp))
            if (ctl.profiles.isEmpty()) {
                Text("暂无配置文件", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            ctl.profiles.forEach { profile ->
                var menuOpen by remember(profile.uuid) { mutableStateOf(false) }
                val meta = ctl.prefs.remoteMeta(profile.uuid)
                val typeLabel =
                    if (profile.type == Profile.Type.Url || meta != null) "远程" else "本地"
                Card(
                    shape = RoundedCornerShape(20.dp),
                    border = glassBorder(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    ),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                        .clickable {
                            ctl.setActive(profile)
                            onDismiss()
                        },
                ) {
                    Row(
                        Modifier.heightIn(min = 64.dp)
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val icon = ctl.prefs.profileIcon(profile.uuid)
                        Icon(
                            profileIconVector(icon) ?: Icons.Default.Description,
                            null, Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(profile.name, fontSize = 16.sp)
                            Text(
                                "$typeLabel · ${formatRelative(meta?.lastUpdatedAt ?: profile.updatedAt)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (profile.uuid == ctl.activeProfile?.uuid) {
                            Icon(Icons.Default.Check, contentDescription = "已选中")
                        }
                        Box {
                            GlassIconButton(onClick = { menuOpen = true }, contentDescription = "更多", icon = Icons.Default.MoreVert)
                            GlassMenu(
                                expanded = menuOpen,
                                onDismissRequest = { menuOpen = false },
                            ) {
                                GlassMenuItem(
                                    text = { Text("编辑") },
                                    onClick = { menuOpen = false; onEdit(profile) },
                                )
                                GlassMenuItem(
                                    text = { Text("更新") },
                                    onClick = {
                                        menuOpen = false
                                        ctl.refreshProfile(profile)
                                    },
                                )
                                GlassMenuItem(
                                    text = { Text("分享") },
                                    onClick = {
                                        menuOpen = false
                                        ctl.shareProfile(profile)
                                    },
                                )
                                GlassMenuItem(
                                    text = { Text("删除") },
                                    onClick = {
                                        menuOpen = false
                                        ctl.deleteProfile(profile)
                                    },
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            HorizontalDivider()
        }
    }
}
