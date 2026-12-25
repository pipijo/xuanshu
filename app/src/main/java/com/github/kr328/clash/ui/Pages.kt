package com.github.kr328.clash.ui

import androidx.activity.compose.BackHandler
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.kr328.clash.core.model.LogMessage
import com.github.kr328.clash.design.model.LogFile
import com.github.kr328.clash.log.LogcatReader
import com.github.kr328.clash.service.remote.ILogObserver
import com.github.kr328.clash.util.logsDir
import com.github.kr328.clash.util.withClash
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Locale

@Composable
fun PageTitle(title: String, trailing: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.weight(1f))
        trailing()
    }
}

@Composable
fun LogsPage(ctl: BoxController, active: Boolean = true) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // 日志缓冲与暂停/搜索/筛选都在 Controller（应用级），
    // 离开日志页再回来不清空、不丢状态
    val messages = ctl.logMessages
    var paused by remember { mutableStateOf(ctl.logPaused) }
    var searching by remember { mutableStateOf(ctl.logSearching) }
    var query by remember { mutableStateOf(ctl.logQuery) }
    var menuOpen by remember { mutableStateOf(false) }
    var levelFilter by remember { mutableStateOf(ctl.logLevelFilter) }

    fun syncState() {
        ctl.logPaused = paused
        ctl.logSearching = searching
        ctl.logQuery = query
        ctl.logLevelFilter = levelFilter
    }

    // 日志搜索态返回：先退出搜索，不退页
    BackHandler(enabled = searching && active) {
        searching = false
        query = ""
        syncState()
    }

    val filtered = messages.filter { msg ->
        (query.isBlank() || msg.message.contains(query, ignoreCase = true)) &&
            (levelFilter == null || msg.level.name.equals(levelFilter, true) ||
                (levelFilter == "WARNING" && msg.level == LogMessage.Level.Warning))
    }

    // 进页直接定位：上次在底部（或首次）就停在底部，不动画下滑；
    // 上次上翻看旧日志则恢复原位置。位置存 Controller，离开再回来不丢。
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = when {
            filtered.isEmpty() -> 0
            ctl.logAtBottom || ctl.logScrollIndex < 0 -> filtered.lastIndex
            else -> ctl.logScrollIndex.coerceIn(0, filtered.lastIndex)
        },
        initialFirstVisibleItemScrollOffset =
            if (ctl.logAtBottom) Int.MAX_VALUE else ctl.logScrollOffset,
    )
    val atBottom by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            lastVisible >= info.totalItemsCount - 2
        }
    }
    LaunchedEffect(listState) {
        snapshotFlow {
            Triple(
                listState.firstVisibleItemIndex,
                listState.firstVisibleItemScrollOffset,
                atBottom,
            )
        }.collect { (index, offset, bottom) ->
            ctl.logScrollIndex = index
            ctl.logScrollOffset = offset
            ctl.logAtBottom = bottom
        }
    }
    // 新日志到达：仅当用户在底部附近才无动画跟随，上翻看旧日志不打扰
    LaunchedEffect(filtered.size, paused) {
        if (!paused && filtered.isNotEmpty() && ctl.logAtBottom) {
            listState.scrollToItem(filtered.lastIndex, Int.MAX_VALUE)
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column {
            PageTitle("日志") {
                // v4.12 暂停/搜索与三点统一玻璃圆形按钮，不再裸图标突兀
                GlassIconButton(
                    onClick = { paused = !paused; ctl.logPaused = paused },
                    contentDescription = if (paused) "继续" else "暂停",
                    icon = if (paused) Icons.Default.PlayArrow else Icons.Default.Pause,
                )
                Spacer(Modifier.size(8.dp))
                GlassIconButton(
                    onClick = { searching = !searching; if (!searching) query = ""; syncState() },
                    contentDescription = "搜索",
                    icon = Icons.Default.Search,
                )
                Spacer(Modifier.size(8.dp))
                Box {
                    GlassIconButton(onClick = { menuOpen = true }, contentDescription = "更多", icon = Icons.Default.MoreVert)
                    GlassMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        listOf<String?>(null, "DEBUG", "INFO", "WARNING", "ERROR").forEach { lv ->
                            GlassMenuItem(
                                text = {
                                    Text(
                                        "日志级别：" + (lv ?: "全部") +
                                            if (levelFilter == lv) " ✓" else ""
                                    )
                                },
                                onClick = { levelFilter = lv; menuOpen = false; ctl.logLevelFilter = lv },
                            )
                        }
                        GlassMenuItem(
                            text = { Text("复制到剪贴板") },
                            onClick = {
                                menuOpen = false
                                val text = filtered.joinToString("\n") {
                                    "${it.level} ${it.message}"
                                }
                                val cm = context.getSystemService(
                                    android.content.Context.CLIPBOARD_SERVICE
                                ) as android.content.ClipboardManager
                                cm.setPrimaryClip(
                                    android.content.ClipData.newPlainText("logs", text)
                                )
                                ctl.message = if (text.isEmpty()) "没有日志可复制"
                                else "日志已复制到剪贴板"
                            },
                        )
                        GlassMenuItem(
                            text = { Text("分享日志") },
                            onClick = {
                                menuOpen = false
                                val text = filtered.joinToString("\n") {
                                    "${it.level} ${it.message}"
                                }
                                if (text.isEmpty()) {
                                    ctl.message = "没有日志可分享"
                                } else {
                                    val intent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_TEXT, text)
                                    }
                                    context.startActivity(
                                        Intent.createChooser(intent, "分享日志")
                                    )
                                }
                            },
                        )
                        GlassMenuItem(
                            text = { Text("清除日志") },
                            leadingIcon = { Icon(Icons.Default.Delete, null) },
                            onClick = {
                                menuOpen = false
                                ctl.clearLogs()
                            },
                        )
                    }
                }
            }
            if (searching) {
                OutlinedTextField(shape = RoundedCornerShape(20.dp), colors = glassTextFieldColors(), 
                    value = query,
                    onValueChange = { query = it; ctl.logQuery = it },
                    placeholder = { Text("搜索日志") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                )
                Spacer(Modifier.height(8.dp))
            }
            if (filtered.isEmpty()) {
                Text(
                    if (ctl.running) "暂无日志" else "服务未启动，启动后显示实时日志",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(20.dp),
                )
            }
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(filtered) { msg ->
                    // 仿 sing-box 日志：每条一张圆角卡片，等宽字体，级别词着色
                    Card(
                        shape = RoundedCornerShape(20.dp),
                        border = glassBorder(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        val parsed = parseLogLine(msg)
                        val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
                        val text = androidx.compose.ui.text.buildAnnotatedString {
                            withStyle(
                                androidx.compose.ui.text.SpanStyle(
                                    color = logLevelColor(parsed.first, dark),
                                    fontWeight = FontWeight.Bold,
                                )
                            ) { append(parsed.first) }
                            withStyle(
                                androidx.compose.ui.text.SpanStyle(
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            ) {
                                append(
                                    "[" + SimpleDateFormat("HH:mm:ss", Locale.getDefault())
                                        .format(msg.time) + "] "
                                )
                            }
                            append(parsed.second)
                        }
                        Text(
                            text,
                            fontSize = 12.5.sp,
                            lineHeight = 18.sp,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        )
                    }
                }
                item { Spacer(Modifier.height(88.dp)) }
            }
        }
        // 右下按钮：跳到最新日志（带文字，免得看不懂图标）。
        // v4.12 玻璃胶囊替代默认 ExtendedFAB 实心样式，与液态玻璃统一。
        Row(
            Modifier.align(Alignment.BottomEnd)
                .padding(end = 16.dp, bottom = 96.dp)
                .shadow(
                    16.dp, RoundedCornerShape(50),
                    ambientColor = Color(0xFF2563EB).copy(alpha = 0.45f),
                    spotColor = Color(0xFF7C3AED).copy(alpha = 0.45f),
                )
                .clip(RoundedCornerShape(50))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.45f))
                .background(glassBrush())
                .border(glassBorder(), RoundedCornerShape(50))
                .clickable {
                    scope.launch {
                        if (filtered.isNotEmpty()) {
                            listState.animateScrollToItem(filtered.lastIndex)
                        }
                    }
                }
                .padding(horizontal = 18.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Default.KeyboardArrowDown,
                contentDescription = "跳到最新日志",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.size(4.dp))
            Text("最新", fontWeight = FontWeight.Medium)
        }
    }
}


/**
 * 解析一条日志的级别与正文：正文自带级别前缀（INFO/WARN/...）时用它并剥掉前缀，
 * 否则用消息自带级别。解析不了的原样保留正文，不丢内容。
 */
internal fun parseLogLine(msg: LogMessage): Pair<String, String> {
    val fallback = when (msg.level) {
        LogMessage.Level.Debug -> "DEBUG"
        LogMessage.Level.Info -> "INFO"
        LogMessage.Level.Warning -> "WARN"
        LogMessage.Level.Error -> "ERROR"
        else -> msg.level.name.uppercase()
    }
    val raw = msg.message.trim()
    val m = Regex(
        "^(TRACE|DEBUG|INFO|WARN|WARNING|ERROR)\\b[\\s:\\[\\]]*(.*)$",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    ).find(raw)
    return if (m != null && m.groupValues[2].isNotBlank()) {
        val level = m.groupValues[1].uppercase().let { if (it == "WARNING") "WARN" else it }
        level to m.groupValues[2].trim()
    } else {
        fallback to raw
    }
}
