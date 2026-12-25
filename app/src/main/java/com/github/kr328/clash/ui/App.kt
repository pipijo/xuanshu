package com.github.kr328.clash.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Article
import androidx.compose.material.icons.filled.DataUsage
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.kr328.clash.service.model.Profile
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource

import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

private enum class Tab(val label: String, val icon: ImageVector) {
    Dashboard("首页", Icons.Default.Home),
    Logs("日志", Icons.Default.Article),
    Traffic("流量", Icons.Default.DataUsage),
    Settings("设置", Icons.Default.Settings),
}

private sealed interface Route {
    data object Main : Route
    data object NewProfile : Route
    data class EditProfile(val profile: Profile) : Route
    data class SettingsSubPage(val sub: SettingsSub) : Route
    data object PerAppManage : Route
}

@Composable
fun MihomoApp(ctl: BoxController, onStartRequest: () -> Unit) {
    // v4.10 四页签左右滑动切换：HorizontalPager 跟手滑动、松手吸附，
    // 底栏点击走 animateScrollToPage 同样滑过去，选中药丸跟随滑动进度。
    val pagerState = rememberPagerState(initialPage = 0) { Tab.entries.size }
    val scope = rememberCoroutineScope()
    var dashEditing by remember { mutableStateOf(false) }
    var route by remember { mutableStateOf<Route>(Route.Main) }
    var addOpen by remember { mutableStateOf(false) }
    var groupsOpen by remember { mutableStateOf(false) }
    var connectionsOpen by remember { mutableStateOf(false) }
    var elapsedTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        ctl.refreshAll()
        ctl.checkRemoteAutoUpdates()
    }
    LaunchedEffect(ctl.running) {
        if (ctl.running) {
            while (true) {
                ctl.poll()
                elapsedTick++
                delay(1000)
            }
        }
    }

    // 全 App 字体大小（设置-应用）：在系统字体缩放上再乘用户倍率，
    // 首页组件自身的字随大小缩放叠加在其上，弹层/对话框同样生效。
    val baseDensity = LocalDensity.current
    CompositionLocalProvider(
        LocalDensity provides Density(
            baseDensity.density,
            baseDensity.fontScale * ctl.fontScale,
        )
    ) {
    MihomoTheme(ctl.darkMode) {
        // 返回键逐层处理（先注册的后触发，页面内层 BackHandler 优先于这里）：
        // 子页 -> 上一层；日志/流量/设置根页 -> 首页；首页根页不拦截，返回退出 App。
        // 弹层/对话框/下拉菜单由各自窗口先处理返回，不到这里。
        BackHandler(enabled = route != Route.Main) {
            route = when (route) {
                Route.PerAppManage -> Route.SettingsSubPage(SettingsSub.Override)
                else -> Route.Main
            }
        }
        BackHandler(enabled = route == Route.Main && pagerState.currentPage != 0) {
            scope.launch { pagerState.animateScrollToPage(0) }
        }
        // v4.9 真液态玻璃：背景光晕+页面内容是 Haze source，
        // 悬浮底栏/状态条用 hazeEffect 实时模糊身后滚动内容（iOS 同款效果），
        // 内容延伸到悬浮层下方，底部留白防末尾内容被遮。
        val hazeState = remember { HazeState() }
        val glassTint = glassTintColor()
        Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().hazeSource(hazeState)) {
        GlassBackdrop()
        Scaffold(
            containerColor = Color.Transparent,
            // v4.11 内容太靠下修复：Scaffold 默认把状态栏 insets 算进
            // padding，再叠 statusBarsPadding 会双倍下推；insets 只留一处。
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
        ) { padding ->
            Box(
                Modifier.fillMaxSize()
                    .statusBarsPadding()
                    .padding(bottom = if (route == Route.Main) 124.dp else 0.dp)
            ) {
              Crossfade(
                targetState = route, label = "pageSwitch",
              ) { targetRoute ->
                when (val r = targetRoute) {
                    Route.Main -> HorizontalPager(
                        state = pagerState,
                        // 手势冲突：首页编辑拖组件/拉边、弹层打开时禁翻页；
                        // 设置滑杆在子页（非 Main）天然不翻页；横向可滚元素
                        // 由 Compose 嵌套滚动优先消费，pager 只接剩余滑动。
                        userScrollEnabled = !dashEditing && !addOpen &&
                            !groupsOpen && !connectionsOpen,
                        beyondViewportPageCount = 1,
                        modifier = Modifier.fillMaxSize(),
                    ) { page ->
                        val active = pagerState.currentPage == page
                        // v4.11：Pager 对未撑满的页内容默认垂直居中（设置页
                        // 内容少曾从屏幕中间开始），每页强制撑满并顶部对齐。
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopStart) {
                        when (Tab.entries[page]) {
                            Tab.Dashboard -> DashboardPage(
                                ctl = ctl,
                                active = active,
                                onAddProfile = { addOpen = true },
                                onEditProfile = { route = Route.EditProfile(it) },
                                onOpenConnections = { connectionsOpen = true },
                                onEditingChange = { dashEditing = it },
                            )
                            Tab.Logs -> LogsPage(ctl, active = active)
                            Tab.Traffic -> AppTrafficPage(ctl, active = active)
                            Tab.Settings -> SettingsRootPage(ctl) {
                                route = Route.SettingsSubPage(it)
                            }
                        }
                        }
                    }
                    Route.NewProfile -> NewProfilePage(
                        ctl = ctl,
                        onBack = { route = Route.Main },
                        onDone = { route = Route.Main },
                    )
                    is Route.EditProfile -> EditProfilePage(
                        ctl = ctl,
                        profile = r.profile,
                        onBack = { route = Route.Main },
                        onDone = { route = Route.Main },
                    )
                    is Route.SettingsSubPage -> SettingsSubPage(
                        ctl = ctl,
                        sub = r.sub,
                        onBack = { route = Route.Main },
                        onOpenManage = { route = Route.PerAppManage },
                    )
                    Route.PerAppManage -> PerAppManagePage(
                        ctl = ctl,
                        onBack = { route = Route.SettingsSubPage(SettingsSub.Override) },
                    )
                }
              }
            }
        }
        }
        if (route == Route.Main) {
            Column(Modifier.align(Alignment.BottomCenter)) {
                if (ctl.running) {
                    StatusBar(
                        ctl = ctl,
                        elapsedTick = elapsedTick,
                        hazeState = hazeState,
                        glassTint = glassTint,
                        onOpenConnections = { connectionsOpen = true },
                        onOpenGroups = { groupsOpen = true },
                        onStop = { ctl.stop() },
                    )
                }
                FloatingNavBar(
                    pageFloat = pagerState.currentPage +
                        pagerState.currentPageOffsetFraction,
                    hazeState = hazeState,
                    glassTint = glassTint,
                ) { t ->
                    scope.launch { pagerState.animateScrollToPage(t.ordinal) }
                }
            }
            if (!ctl.running) {
                // v4.12 开始按钮 bug 修复：旧版 FAB 内层 Box 用 fillMaxSize，
                // FAB 内容区无尺寸约束，渐变背景撑满几乎整个屏幕盖住首页。
                // 改固定 64dp 玻璃圆形按钮，右下悬浮不遮内容；
                // 点击后转圈防重复点，启动成功状态条接管、失败/超时恢复。
                var starting by remember { mutableStateOf(false) }
                LaunchedEffect(starting) {
                    if (starting) {
                        delay(8000)
                        starting = false
                    }
                }
                val interaction = remember { MutableInteractionSource() }
                val pressed by interaction.collectIsPressedAsState()
                val pressScale by animateFloatAsState(
                    if (pressed) 0.92f else 1f, label = "startPress",
                )
                Box(
                    Modifier.align(Alignment.BottomEnd)
                        .padding(end = 20.dp, bottom = 116.dp)
                        .size(64.dp)
                        .scale(pressScale)
                        .shadow(
                            18.dp, RoundedCornerShape(50),
                            ambientColor = Color(0xFF14B8A6).copy(alpha = 0.55f),
                            spotColor = Color(0xFF7C3AED).copy(alpha = 0.55f),
                        )
                        .clip(RoundedCornerShape(50))
                        .background(AccentGradient)
                        .background(glassBrush())
                        .border(glassBorder(), RoundedCornerShape(50))
                        .clickable(
                            interactionSource = interaction,
                            indication = null,
                            enabled = !starting,
                        ) {
                            starting = true
                            onStartRequest()
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    if (starting) {
                        androidx.compose.material3.CircularProgressIndicator(
                            modifier = Modifier.size(26.dp),
                            color = Color.White,
                            trackColor = Color.White.copy(alpha = 0.35f),
                            strokeWidth = 3.dp,
                        )
                    } else {
                        Icon(
                            Icons.Default.PlayArrow,
                            contentDescription = "启动",
                            tint = Color.White,
                            modifier = Modifier.size(32.dp),
                        )
                    }
                }
            }
        }
        }
        if (addOpen) {
            AddProfileSheet(
                ctl = ctl,
                onDismiss = { addOpen = false },
                onManualCreate = {
                    addOpen = false
                    route = Route.NewProfile
                },
                onImported = { addOpen = false },
            )
        }
        if (groupsOpen) {
            GroupsSheet(ctl) { groupsOpen = false }
        }
        if (connectionsOpen) {
            ConnectionsSheet(ctl) { connectionsOpen = false }
        }
        ctl.message?.let { msg ->
            AlertDialog(containerColor = glassDialogColor(), shape = RoundedCornerShape(28.dp), 
                onDismissRequest = { ctl.message = null },
                text = { Text(msg) },
                confirmButton = {
                    TextButton(shape = RoundedCornerShape(50), colors = glassTextButtonColors(), onClick = { ctl.message = null }) { Text("好") }
                },
            )
        }
    }
    }
}

@Composable
private fun StatusBar(
    ctl: BoxController,
    elapsedTick: Int,
    hazeState: HazeState,
    glassTint: Color,
    onOpenConnections: () -> Unit,
    onOpenGroups: () -> Unit,
    onStop: () -> Unit,
) {
    val elapsed = remember(elapsedTick, ctl.startedAt) {
        if (ctl.startedAt > 0) System.currentTimeMillis() - ctl.startedAt else 0L
    }
    Row(
        Modifier.fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .shadow(16.dp, RoundedCornerShape(50),
                ambientColor = Color(0xFF2563EB).copy(alpha = 0.45f),
                spotColor = Color(0xFF7C3AED).copy(alpha = 0.45f))
            .clip(RoundedCornerShape(50))
            .hazeEffect(hazeState) {
                blurRadius = 28.dp
                noiseFactor = 0.06f
                backgroundColor = Color.Transparent
                tints = listOf(HazeTint(glassTint))
            }
            .border(glassBorder(), RoundedCornerShape(50))
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("已启动", fontWeight = FontWeight.Medium, fontSize = 15.sp)
        Spacer(Modifier.weight(1f))
        StatusPill(onClick = onOpenConnections) {
            Icon(Icons.Default.SwapVert, null, Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("${ctl.connections.size}", fontSize = 13.sp)
        }
        Spacer(Modifier.width(8.dp))
        StatusPill(onClick = onOpenGroups) {
            Icon(Icons.Default.Folder, null, Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("${ctl.groups.size}", fontSize = 13.sp)
        }
        Spacer(Modifier.width(8.dp))
        StatusPill(onClick = onStop, highlighted = true) {
            Text(formatElapsed(elapsed), fontSize = 13.sp)
            Spacer(Modifier.width(4.dp))
            Icon(Icons.Default.Stop, contentDescription = "停止", Modifier.size(16.dp))
        }
    }
}

@Composable
private fun StatusPill(
    onClick: () -> Unit,
    highlighted: Boolean = false,
    content: @Composable () -> Unit,
) {
    // v4.12 状态条胶囊玻璃化：停止钮渐变玻璃、其余半透明+高光描边，
    // 不再是默认 Material 实心色块（用户反馈突兀）。
    Row(
        Modifier.clip(RoundedCornerShape(50))
            .then(
                if (highlighted) Modifier.background(AccentGradient)
                else Modifier
                    .background(
                        MaterialTheme.colorScheme.surfaceContainerHighest
                            .copy(alpha = 0.35f)
                    )
                    .background(glassBrush())
            )
            .border(glassBorder(), RoundedCornerShape(50))
            .clickable { onClick() }
            .heightIn(min = 48.dp)
            .padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CompositionLocalProvider(
            androidx.compose.material3.LocalContentColor provides
                if (highlighted) Color.White
                else MaterialTheme.colorScheme.onSurface
        ) { content() }
    }
}

/**
 * 悬浮胶囊底栏（v4.7 玻璃药丸 + v4.10 跟随滑动）：选中药丸是独立背景层，
 * 按 pager 滑动进度（pageFloat）连续移动，图标颜色/缩放按选中度渐变；
 * 点击走 animateScrollToPage，药丸随页面一起滑过去。
 */
@Composable
private fun FloatingNavBar(
    pageFloat: Float,
    hazeState: HazeState,
    glassTint: Color,
    onSelect: (Tab) -> Unit,
) {
    BoxWithConstraints(
        Modifier.fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 10.dp)
            .shadow(20.dp, RoundedCornerShape(50),
                ambientColor = Color(0xFF14B8A6).copy(alpha = 0.50f),
                spotColor = Color(0xFF7C3AED).copy(alpha = 0.50f))
            .clip(RoundedCornerShape(50))
            .hazeEffect(hazeState) {
                blurRadius = 32.dp
                noiseFactor = 0.06f
                backgroundColor = Color.Transparent
                tints = listOf(HazeTint(glassTint))
            }
            .border(glassBorder(), RoundedCornerShape(50))
            .padding(6.dp),
    ) {
        val itemWidth = maxWidth / Tab.entries.size
        // 选中药丸：跟随滑动进度连续移动（跨多页点击也一路滑过去）
        Box(
            Modifier.offset(x = itemWidth * pageFloat.coerceIn(0f, 3f))
                .width(itemWidth)
                .heightIn(min = 52.dp)
                .clip(RoundedCornerShape(50))
                .background(AccentGradient)
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Tab.entries.forEachIndexed { index, t ->
                val selectedness = (1f - abs(pageFloat - index)).coerceIn(0f, 1f)
                val interaction = remember { MutableInteractionSource() }
                val pressed by interaction.collectIsPressedAsState()
                val pressScale by animateFloatAsState(
                    if (pressed) 1.12f else 1f, label = "navPress",
                )
                val tint = lerp(
                    MaterialTheme.colorScheme.onSurfaceVariant,
                    Color.White,
                    selectedness,
                )
                Column(
                    Modifier.weight(1f)
                        .scale((0.94f + 0.06f * selectedness) * pressScale)
                        .clip(RoundedCornerShape(50))
                        .clickable(interactionSource = interaction, indication = null) {
                            onSelect(t)
                        }
                        .heightIn(min = 52.dp)
                        .padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(t.icon, contentDescription = t.label, tint = tint, modifier = Modifier.size(22.dp))
                    Text(
                        t.label, color = tint, fontSize = 12.sp,
                        fontWeight = if (selectedness > 0.5f) FontWeight.Bold else FontWeight.Medium,
                    )
                }
            }
        }
    }
}


/** Haze 玻璃染色：深色深蓝半透、浅色白半透，模糊后的彩色内容仍透得出来。 */
@Composable
private fun glassTintColor(): Color =
    if (LocalDarkTheme.current) Color(0xFF16265C).copy(alpha = 0.32f)
    else Color.White.copy(alpha = 0.28f)
