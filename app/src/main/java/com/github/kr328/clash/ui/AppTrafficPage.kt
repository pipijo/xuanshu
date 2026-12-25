package com.github.kr328.clash.ui

import android.graphics.drawable.Drawable
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import com.github.kr328.clash.common.traffic.APP_TRAFFIC_KEEP_DAYS
import com.github.kr328.clash.common.traffic.AppTrafficEntry
import com.github.kr328.clash.common.traffic.dayStart
import com.github.kr328.clash.common.traffic.hourBucketStart
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** 包名 -> 应用显示名；空包名是未知应用，查不到的应用显示包名。 */
@Composable
fun rememberAppLabel(packageName: String): String {
    val context = LocalContext.current
    return remember(packageName) {
        when {
            packageName.isEmpty() -> "未知应用"
            packageName == context.packageName -> "玄枢（自身）"
            else -> runCatching {
                val pm = context.packageManager
                pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
            }.getOrDefault(packageName)
        }
    }
}

@Composable
fun AppIcon(packageName: String, sizeDp: Int = 36) {
    val context = LocalContext.current
    val icon: Drawable? = remember(packageName) {
        if (packageName.contains('.')) {
            runCatching { context.packageManager.getApplicationIcon(packageName) }.getOrNull()
        } else null
    }
    if (icon != null) {
        Image(
            bitmap = remember(icon) { icon.toBitmap(96, 96).asImageBitmap() },
            contentDescription = null,
            modifier = Modifier.size(sizeDp.dp).clip(RoundedCornerShape(8.dp)),
        )
    } else {
        Box(
            Modifier.size(sizeDp.dp).clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Default.Apps, null, Modifier.size((sizeDp * 0.55f).dp))
        }
    }
}

private fun dayLabel(dayStartMs: Long, todayStartMs: Long): String {
    val diffDays = ((todayStartMs - dayStartMs) / 86_400_000L).toInt()
    return when (diffDays) {
        0 -> "今天"
        1 -> "昨天"
        else -> SimpleDateFormat("M月d日", Locale.CHINA).format(Date(dayStartMs))
    }
}

/**
 * 日期选择格两行标签（v4.8）：7 格均分手机宽度，每格只有约 45dp，
 * 「12月23日」单行必截断。改两行短标签：上行 今天/昨天/周X，
 * 跨月时上行改月份（如 12月）；下行统一「d日」。每行最多 3 个字符，
 * 字体 130% 也不截断。选中态靠底色区分，不再放对勾挤占文字。
 */
internal fun daySelectorLabels(dayStartMs: Long, todayStartMs: Long): Pair<String, String> {
    val cal = Calendar.getInstance().apply { timeInMillis = dayStartMs }
    val todayCal = Calendar.getInstance().apply { timeInMillis = todayStartMs }
    val diffDays = ((todayStartMs - dayStartMs) / 86_400_000L).toInt()
    val crossMonth = cal.get(Calendar.YEAR) != todayCal.get(Calendar.YEAR) ||
        cal.get(Calendar.MONTH) != todayCal.get(Calendar.MONTH)
    val top = when {
        diffDays == 0 -> "今天"
        diffDays == 1 -> "昨天"
        crossMonth -> "${cal.get(Calendar.MONTH) + 1}月"
        else -> when (cal.get(Calendar.DAY_OF_WEEK)) {
            Calendar.MONDAY -> "周一"
            Calendar.TUESDAY -> "周二"
            Calendar.WEDNESDAY -> "周三"
            Calendar.THURSDAY -> "周四"
            Calendar.FRIDAY -> "周五"
            Calendar.SATURDAY -> "周六"
            else -> "周日"
        }
    }
    return top to "${cal.get(Calendar.DAY_OF_MONTH)}日"
}

private fun hourLabel(hourStartMs: Long): String {
    val cal = Calendar.getInstance()
    cal.timeInMillis = hourStartMs
    val h = cal.get(Calendar.HOUR_OF_DAY)
    return "%02d:00–%02d:00".format(h, (h + 1) % 24)
}

/**
 * 代理流量页（底栏「流量」页签，v4.4 起从首页组件移到这里）：
 * 近 7 天按天切换，每小时一行（时段+该小时总上下行），
 * 点开看该小时各应用上传/下载（按总用量排序）。只记走代理节点的流量，直连不计。
 * 返回键：展开某小时时先收起回流量页根层，根层返回由上层回首页。
 */
@Composable
fun AppTrafficPage(ctl: BoxController, active: Boolean = true) {
    LaunchedEffect(Unit) { ctl.refreshAppTraffic(force = true) }
    val today = remember { dayStart(System.currentTimeMillis()) }
    var selectedDay by remember { mutableLongStateOf(today) }
    var expandedHour by remember { mutableStateOf<Long?>(null) }

    val days = remember(today) {
        (0 until APP_TRAFFIC_KEEP_DAYS).map { offset ->
            val cal = Calendar.getInstance()
            cal.timeInMillis = today
            cal.add(Calendar.DAY_OF_YEAR, -offset)
            cal.timeInMillis
        }
    }
    // tick 变化（新采样落盘）时重读汇总
    val hourTotals = remember(selectedDay, ctl.appTrafficTick) {
        ctl.appTrafficStore.dayHourTotals(selectedDay)
    }
    val dayApps = remember(selectedDay, ctl.appTrafficTick) {
        ctl.appTrafficStore.dayAppTotals(selectedDay)
    }
    val dayUpload = dayApps.sumOf { it.upload }
    val dayDownload = dayApps.sumOf { it.download }
    val nowHour = hourBucketStart(System.currentTimeMillis())
    // 今天只列到当前小时，过去的日子列满 24 小时；空时段明示无记录
    val hours = remember(selectedDay, nowHour) {
        val all = (0 until 24).map { selectedDay + it * 3_600_000L }
        if (selectedDay == today) all.filter { it <= nowHour } else all
    }

    // 小时详情展开时返回先收起（回流量页根层），不直接回首页
    BackHandler(enabled = expandedHour != null && active) { expandedHour = null }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text("代理流量", fontSize = 20.sp, fontWeight = FontWeight.Medium)
                Text(
                    "每小时各应用走代理节点的上传/下载，直连不计，记录保留 7 天",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        // 7 天日期选择：两行短标签格（上行今天/昨天/周X/跨月月份，下行几日），
        // 选中靠底色+粗体，无对勾挤占，字体 130% 不截断（v4.8 修「12月」截断）
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            days.forEach { day ->
                val selected = selectedDay == day
                val (top, bottom) = daySelectorLabels(day, today)
                Column(
                    Modifier.weight(1f)
                        .clip(RoundedCornerShape(16.dp))
                        .background(
                            if (selected) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surfaceContainerLow
                        )
                        .clickable {
                            selectedDay = day
                            expandedHour = null
                        }
                        .padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        top, maxLines = 1, softWrap = false, fontSize = 11.sp,
                        color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        bottom, maxLines = 1, softWrap = false, fontSize = 13.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                        else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Card(
            shape = RoundedCornerShape(26.dp),
            border = glassBorder(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
            ),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column {
                    Text(
                        "${dayLabel(selectedDay, today)}总上传",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        if (dayApps.isEmpty()) "无记录" else "↑ ${formatBytes(dayUpload)}",
                        fontSize = 18.sp, fontWeight = FontWeight.Medium,
                    )
                }
                Column {
                    Text(
                        "${dayLabel(selectedDay, today)}总下载",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        if (dayApps.isEmpty()) "无记录" else "↓ ${formatBytes(dayDownload)}",
                        fontSize = 18.sp, fontWeight = FontWeight.Medium,
                    )
                }
                Column {
                    Text(
                        "应用数",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        if (dayApps.isEmpty()) "—" else "${dayApps.size}",
                        fontSize = 18.sp, fontWeight = FontWeight.Medium,
                    )
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        LazyColumn(
            Modifier.fillMaxSize().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(hours.reversed(), key = { it }) { hour ->
                val totals = hourTotals[hour]
                val expanded = expandedHour == hour
                Card(
                    shape = RoundedCornerShape(20.dp),
                    border = glassBorder(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column {
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 56.dp)
                                .clickable(enabled = totals != null) {
                                    expandedHour = if (expanded) null else hour
                                }
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                hourLabel(hour),
                                fontSize = 15.sp, fontWeight = FontWeight.Medium,
                                modifier = Modifier.weight(1f),
                            )
                            if (totals == null) {
                                Text(
                                    "无记录",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            } else {
                                Text(
                                    "↑ ${formatBytes(totals.first)}  ↓ ${formatBytes(totals.second)}",
                                    fontSize = 14.sp,
                                )
                                Spacer(Modifier.width(4.dp))
                                Icon(
                                    if (expanded) Icons.Default.ExpandLess
                                    else Icons.Default.ExpandMore,
                                    contentDescription = if (expanded) "收起" else "展开",
                                    Modifier.size(20.dp),
                                )
                            }
                        }
                        if (expanded && totals != null) {
                            val apps = ctl.appTrafficStore.hourEntries(hour)
                            HorizontalDivider(
                                Modifier.padding(horizontal = 16.dp),
                                color = MaterialTheme.colorScheme.outlineVariant,
                            )
                            apps.forEach { entry ->
                                AppTrafficRow(entry)
                            }
                            Spacer(Modifier.height(8.dp))
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun AppTrafficRow(entry: AppTrafficEntry) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIcon(entry.packageName)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                rememberAppLabel(entry.packageName),
                fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (entry.packageName.isNotEmpty()) {
                Text(
                    entry.packageName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            Text("↑ ${formatBytes(entry.upload)}", fontSize = 14.sp)
            Text("↓ ${formatBytes(entry.download)}", fontSize = 14.sp)
        }
    }
}
