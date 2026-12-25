package com.github.kr328.clash.ui

import android.app.Activity
import android.app.ActivityManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.OpenableColumns
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeveloperBoard
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.core.graphics.drawable.toBitmap
import com.github.kr328.clash.core.Clash
import com.github.kr328.clash.core.model.ConfigurationOverride
import com.github.kr328.clash.core.model.LogMessage
import com.github.kr328.clash.core.model.TunnelState
import com.github.kr328.clash.design.model.DarkMode
import com.github.kr328.clash.design.store.UiStore.Companion.mainActivityAlias
import com.github.kr328.clash.service.model.PerAppProxyMode
import com.github.kr328.clash.service.model.isChineseAppPackage
import com.github.kr328.clash.service.store.ServiceStore
import com.github.kr328.clash.util.clashDir
import com.github.kr328.clash.util.withClash
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

// Mihomo Box v3.1: 设置按 sing-box (SFA) 版式重做，数据落 CMFA 已有存储。

enum class SettingsSub(val title: String, val icon: ImageVector, val description: String) {
    App("应用", Icons.Default.Settings, "通知、深色模式、隐藏图标这些应用本身的设置"),
    Core("核心", Icons.Default.DeveloperBoard, "代理内核（mihomo）的版本、数据和高级特性，一般不用改"),
    Service("服务", Icons.Default.SwapHoriz, "代理服务怎么跑：接管流量、自动开启、开机启动"),
    Override("配置覆盖", Icons.Default.FilterList, "盖在订阅配置上面的改动：分应用代理、模式、DNS 等"),
}

@Composable
fun SettingsRootPage(ctl: BoxController, onOpen: (SettingsSub) -> Unit) {
    Column(Modifier.fillMaxSize()) {
        PageTitle("设置")
        Column(Modifier.padding(horizontal = 16.dp)) {
            BigCard {
                SettingsSub.entries.forEachIndexed { index, sub ->
                    NavRow(sub.icon, sub.title, sub.description) { onOpen(sub) }
                    if (index < SettingsSub.entries.lastIndex) RowDivider()
                }
            }
            Spacer(Modifier.height(16.dp))
            Text(
                "玄枢 XuanShu 4.12.0 · 内核 mihomo（Clash Meta）",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp),
            )
        }
    }
}

@Composable
private fun SubHeader(title: String, onBack: () -> Unit, trailing: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GlassIconButton(onClick = onBack, contentDescription = "返回",
            icon = Icons.AutoMirrored.Filled.ArrowBack)
        Text(title, fontSize = 20.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.weight(1f))
        trailing()
    }
}

@Composable
private fun Group(title: String, content: @Composable () -> Unit) {
    Column {
        Text(
            title,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp, bottom = 6.dp),
        )
        BigCard { content() }
    }
}

@Composable
private fun RowDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(start = 36.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
    )
}

@Composable
private fun NavRow(icon: ImageVector?, title: String, subtitle: String? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable { onClick() }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, Modifier.size(22.dp))
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 16.sp)
            if (subtitle != null) {
                Text(
                    subtitle, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Icon(
            Icons.Default.ChevronRight, null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SwitchRow(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled) { onChange(!checked) }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                title, fontSize = 16.sp,
                color = if (enabled) Color.Unspecified
                else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (subtitle != null) {
                Text(
                    subtitle, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Switch(colors = glassSwitchColors(), checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

@Composable
private fun <T> SelectRow(
    title: String,
    subtitle: String? = null,
    value: T,
    options: List<Pair<T, String>>,
    enabled: Boolean = true,
    onSelect: (T) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val label = options.firstOrNull { it.first == value }?.second ?: value.toString()
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled) { open = true }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 16.sp)
            Text(
                subtitle ?: label, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (subtitle != null) {
            Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
            Spacer(Modifier.width(4.dp))
        }
        Icon(
            Icons.Default.ChevronRight, null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (open) {
        AlertDialog(containerColor = glassDialogColor(), shape = RoundedCornerShape(28.dp), 
            onDismissRequest = { open = false },
            title = { Text(title) },
            text = {
                Column {
                    options.forEach { (v, text) ->
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 52.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { open = false; onSelect(v) }
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(text, Modifier.weight(1f), fontSize = 16.sp)
                            if (v == value) Text("✓", color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(shape = RoundedCornerShape(50), colors = glassTextButtonColors(), onClick = { open = false }) { Text("取消") }
            },
        )
    }
}

/** 工作目录行：标题+说明+等宽路径分层，点按或点复制按钮复制完整路径。 */
@Composable
private fun WorkDirRow(path: String, onCopy: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable { onCopy() }
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text("工作目录", fontSize = 16.sp)
            Text(
                "核心放数据文件的地方（Geo 数据库等），一般不用管",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                path,
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        GlassIconButton(onClick = onCopy, contentDescription = "复制完整路径",
            icon = Icons.Default.ContentCopy)
    }
}

private fun geoImportDescription(target: String): String = when (target) {
    "geoip" -> "GeoIP（IP 归属地数据库）：判断 IP 属于哪个国家；手动导入自己的数据库文件，一般不用"
    "geosite" -> "GeoSite（域名分类数据库）：判断域名属于哪类网站；手动导入，一般不用"
    "country" -> "Country（国家数据库）：旧版 IP 国家库；手动导入，一般不用"
    else -> "ASN（运营商编号数据库）：判断 IP 属于哪家运营商；手动导入，一般不用"
}

@Composable
private fun ValueRow(
    title: String,
    value: String,
    subtitle: String? = null,
    onClick: (() -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .clip(RoundedCornerShape(12.dp))
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, fontSize = 16.sp)
            if (subtitle != null) {
                Text(
                    subtitle, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Text(
            value, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ActionRow(
    title: String,
    subtitle: String? = null,
    danger: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled) { onClick() }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                title, fontSize = 16.sp,
                color = when {
                    !enabled -> MaterialTheme.colorScheme.onSurfaceVariant
                    danger -> MaterialTheme.colorScheme.error
                    else -> Color.Unspecified
                },
            )
            if (subtitle != null) {
                Text(
                    subtitle, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun TextInputRow(
    title: String,
    value: String,
    subtitle: String? = null,
    placeholder: String = "不修改",
    numeric: Boolean = false,
    onSave: (String) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    var draft by remember(value) { mutableStateOf(value) }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable { draft = value; open = true }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, fontSize = 16.sp)
            if (subtitle != null) {
                Text(
                    subtitle, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Text(
            value.ifEmpty { placeholder },
            color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.width(4.dp))
        Icon(
            Icons.Default.ChevronRight, null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (open) {
        AlertDialog(containerColor = glassDialogColor(), shape = RoundedCornerShape(28.dp), 
            onDismissRequest = { open = false },
            title = { Text(title) },
            text = {
                OutlinedTextField(shape = RoundedCornerShape(20.dp), colors = glassTextFieldColors(), 
                    value = draft,
                    onValueChange = { draft = if (numeric) it.filter { c -> c.isDigit() } else it },
                    placeholder = { Text(placeholder) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(shape = RoundedCornerShape(50), colors = glassTextButtonColors(), onClick = { open = false; onSave(draft.trim()) }) { Text("保存") }
            },
            dismissButton = {
                TextButton(shape = RoundedCornerShape(50), colors = glassTextButtonColors(), onClick = { open = false }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun RestartHint(ctl: BoxController, dirty: Boolean) {
    if (ctl.running && dirty) {
        BigCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "需要重启服务以应用更改",
                    Modifier.weight(1f), fontSize = 15.sp,
                )
                TextButton(shape = RoundedCornerShape(50), colors = glassTextButtonColors(), onClick = { ctl.restartService() }) { Text("重启服务") }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

private fun copyText(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
}

private fun dirSize(file: File): Long =
    if (!file.exists()) 0 else if (file.isFile) file.length()
    else file.walkTopDown().filter { it.isFile }.sumOf { it.length() }

@Composable
fun SettingsSubPage(
    ctl: BoxController,
    sub: SettingsSub,
    onBack: () -> Unit,
    onOpenManage: () -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        SubHeader(sub.title, onBack)
        when (sub) {
            SettingsSub.App -> AppSettingsPage(ctl)
            SettingsSub.Core -> CoreSettingsPage(ctl)
            SettingsSub.Service -> ServiceSettingsPage(ctl)
            SettingsSub.Override -> OverrideSettingsPage(ctl, onOpenManage)
        }
    }
}

@Composable
private fun SettingsList(content: @Composable () -> Unit) {
    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item { content() }
        item { Spacer(Modifier.height(32.dp)) }
    }
}

@Composable
private fun AppSettingsPage(ctl: BoxController) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val serviceStore = remember { ServiceStore(context) }
    var dynamicNotification by remember { mutableStateOf(serviceStore.dynamicNotification) }
    var hideIcon by remember { mutableStateOf(ctl.uiStore.hideAppIcon) }
    var hideRecents by remember { mutableStateOf(ctl.uiStore.hideFromRecents) }
    var dirty by remember { mutableStateOf(false) }
    var cacheSize by remember { mutableStateOf<Long?>(null) }
    var confirmClearCache by remember { mutableStateOf(false) }
    var reminder by remember { mutableStateOf(ctl.prefs.reminderSettings) }
    var exportWarning by remember { mutableStateOf(false) }
    var includeTrafficInBackup by remember { mutableStateOf(true) }
    var backupBusy by remember { mutableStateOf(false) }
    var pendingRestore by remember { mutableStateOf<BackupData?>(null) }
    var restoreDone by remember { mutableStateOf(false) }
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        backupBusy = true
        scope.launch {
            runCatching {
                val text = serializeBackup(ctl.buildBackup(includeTrafficInBackup))
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use {
                        it.write(text.toByteArray(Charsets.UTF_8))
                    } ?: error("无法写入所选文件")
                }
            }.onSuccess {
                ctl.message = "备份已导出。里面有订阅地址，别发给别人，自己存好。"
            }.onFailure {
                ctl.message = "导出失败：${it.message ?: "写入失败"}"
            }
            backupBusy = false
        }
    }
    val restoreLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        backupBusy = true
        scope.launch {
            runCatching {
                val text = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use {
                        it.readBytes().toString(Charsets.UTF_8)
                    } ?: error("无法读取所选文件")
                }
                parseBackup(text)
            }.onSuccess { data ->
                pendingRestore = data
            }.onFailure {
                ctl.message = it.message ?: "备份文件无法恢复"
            }
            backupBusy = false
        }
    }
    fun saveReminder(settings: ReminderSettings) {
        reminder = settings
        ctl.prefs.reminderSettings = settings
        ctl.checkReminders()
    }
    val notificationsEnabled = remember {
        NotificationManagerCompat.from(context).areNotificationsEnabled()
    }
    val versionName = remember {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: "4.0.0"
    }
    LaunchedEffect(Unit) {
        cacheSize = withContext(Dispatchers.IO) {
            dirSize(context.cacheDir) + dirSize(context.externalCacheDir ?: File(""))
        }
    }
    SettingsList {
        RestartHint(ctl, dirty)
        Group("通知") {
            NavRow(null, "启用通知", "代理运行时在通知栏显示状态；没开的话点这里去系统设置打开" +
                if (notificationsEnabled) "（已开启）" else "（未开启）") {
                runCatching {
                    context.startActivity(
                        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    )
                }.onFailure {
                    context.startActivity(
                        Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:${context.packageName}"),
                        )
                    )
                }
            }
            RowDivider()
            SwitchRow(
                "在通知中显示实时网速",
                "通知栏里实时显示上传下载速度；关掉通知更干净，重启服务后生效",
                dynamicNotification,
            ) {
                dynamicNotification = it
                serviceStore.dynamicNotification = it
                dirty = true
            }
        }
        Spacer(Modifier.height(16.dp))
        Group("界面") {
            SelectRow(
                "深色模式", "界面用浅色还是深色，改完马上生效", ctl.darkMode,
                listOf(
                    DarkMode.Auto to "跟随系统",
                    DarkMode.ForceLight to "始终浅色",
                    DarkMode.ForceDark to "始终深色",
                ),
            ) { ctl.updateDarkMode(it) }
            RowDivider()
            Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("字体大小", fontSize = 16.sp)
                        Text(
                            "全 App 字体一起变大变小，首页组件框高度跟着变矮变高（宽度不变），拖动马上生效；100% 是原来的大小",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        "${fontScalePercent(ctl.fontScale)}%",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 14.sp,
                    )
                }
                Slider(colors = glassSliderColors(), 
                    value = ctl.fontScale,
                    onValueChange = { ctl.updateFontScale(it) },
                    valueRange = FONT_SCALE_MIN..FONT_SCALE_MAX,
                    steps = 8,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            RowDivider()
            SwitchRow("隐藏应用图标", "桌面上不显示玄枢图标；想打开时从快捷设置磁贴进", hideIcon) {
                hideIcon = it
                ctl.uiStore.hideAppIcon = it
                context.packageManager.setComponentEnabledSetting(
                    context.mainActivityAlias,
                    if (it) PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                    else PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                    PackageManager.DONT_KILL_APP,
                )
            }
            RowDivider()
            SwitchRow("从最近任务隐藏", "最近任务列表里不显示玄枢，代理照常在后台跑", hideRecents) {
                hideRecents = it
                ctl.uiStore.hideFromRecents = it
                val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
                am.appTasks.forEach { task -> task.setExcludeFromRecents(it) }
            }
        }
        Spacer(Modifier.height(16.dp))
        Group("流量与到期提醒") {
            SwitchRow(
                "提醒我",
                "剩余流量快用完或订阅快到期时弹通知；打开 App、刷新流量和运行中每小时都会检查，同一天最多提醒一次",
                reminder.enabled,
            ) { saveReminder(reminder.copy(enabled = it)) }
            RowDivider()
            SelectRow(
                "剩余流量低于（GB）",
                "剩余流量少于这个数就提醒；选「不按 GB 提醒」则只看下面的百分比",
                reminder.lowTrafficGb,
                listOf(0 to "不按 GB 提醒", 1 to "1 GB", 5 to "5 GB", 10 to "10 GB", 20 to "20 GB", 50 to "50 GB"),
                enabled = reminder.enabled,
            ) { saveReminder(reminder.copy(lowTrafficGb = it)) }
            RowDivider()
            SelectRow(
                "剩余流量低于总量百分比",
                "剩余流量占总量的比例低于这个数就提醒",
                reminder.lowTrafficPercent,
                listOf(0 to "不按百分比提醒", 5 to "5%", 10 to "10%", 20 to "20%", 30 to "30%"),
                enabled = reminder.enabled,
            ) { saveReminder(reminder.copy(lowTrafficPercent = it)) }
            RowDivider()
            SelectRow(
                "到期前提醒",
                "订阅到期前多少天开始提醒；无限期限的订阅不会误报",
                reminder.expireDays,
                listOf(0 to "不提醒到期", 1 to "前 1 天", 3 to "前 3 天", 7 to "前 7 天"),
                enabled = reminder.enabled,
            ) { saveReminder(reminder.copy(expireDays = it)) }
        }
        Spacer(Modifier.height(16.dp))
        Group("备份与恢复") {
            ActionRow(
                "导出备份",
                "把配置（含订阅地址）、首页布局、字体、深色、分应用代理、覆盖设置和提醒阈值存成一个文件，换手机或重装时恢复",
                enabled = !backupBusy,
            ) { exportWarning = true }
            RowDivider()
            ActionRow(
                "恢复备份",
                "选之前导出的备份文件，先看概要再确认；确认后覆盖现在的配置和设置",
                enabled = !backupBusy,
            ) { restoreLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) }
            if (backupBusy) {
                RowDivider()
                ValueRow("处理中", "请稍候…", "备份/恢复进行中，别重复点")
            }
        }
        Spacer(Modifier.height(16.dp))
        Group("操作") {
            ValueRow("应用版本", versionName, "玄枢自己的版本号，点按复制") {
                copyText(context, "version", versionName)
                ctl.message = "已复制到剪贴板"
            }
            RowDivider()
            ValueRow("缓存大小", cacheSize?.let { formatBytes(it) } ?: "计算中…", "临时文件占的地方，太大了可以清掉")
            RowDivider()
            ActionRow("清除缓存", "删临时文件和日志缓存，不影响配置和节点") { confirmClearCache = true }
        }
    }
    if (exportWarning) {
        AlertDialog(containerColor = glassDialogColor(), shape = RoundedCornerShape(28.dp), 
            onDismissRequest = { exportWarning = false },
            title = { Text("导出备份") },
            text = {
                Column {
                    Text(
                        "注意：备份文件里有你的订阅地址和配置内容，谁拿到谁就能用你的流量，" +
                            "别发给别人，自己存好。"
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { includeTrafficInBackup = !includeTrafficInBackup },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(colors = glassCheckboxColors(), 
                            checked = includeTrafficInBackup,
                            onCheckedChange = { includeTrafficInBackup = it },
                        )
                        Text("包含近 7 天代理流量记录", fontSize = 15.sp)
                    }
                }
            },
            confirmButton = {
                TextButton(shape = RoundedCornerShape(50), colors = glassTextButtonColors(), onClick = {
                    exportWarning = false
                    val stamp = java.text.SimpleDateFormat(
                        "yyyyMMdd-HHmm", java.util.Locale.CHINA
                    ).format(java.util.Date())
                    exportLauncher.launch("xuanshu-backup-$stamp.json")
                }) { Text("选择保存位置") }
            },
            dismissButton = {
                TextButton(shape = RoundedCornerShape(50), colors = glassTextButtonColors(), onClick = { exportWarning = false }) { Text("取消") }
            },
        )
    }
    pendingRestore?.let { data ->
        AlertDialog(containerColor = glassDialogColor(), shape = RoundedCornerShape(28.dp), 
            onDismissRequest = { pendingRestore = null },
            title = { Text("恢复备份") },
            text = {
                Text(
                    backupSummary(data) +
                        "\n\n确认后会覆盖现在的配置和设置（旧配置会被替换），" +
                        "恢复完需要重启服务才完全生效。"
                )
            },
            confirmButton = {
                TextButton(shape = RoundedCornerShape(50), colors = glassTextButtonColors(), onClick = {
                    pendingRestore = null
                    backupBusy = true
                    scope.launch {
                        runCatching { ctl.restoreBackup(data) }
                            .onSuccess { restoreDone = true }
                            .onFailure {
                                ctl.message = it.message ?: "恢复失败，旧配置没有动"
                            }
                        backupBusy = false
                    }
                }) { Text("确认恢复") }
            },
            dismissButton = {
                TextButton(shape = RoundedCornerShape(50), colors = glassTextButtonColors(), onClick = { pendingRestore = null }) { Text("取消") }
            },
        )
    }
    if (restoreDone) {
        AlertDialog(containerColor = glassDialogColor(), shape = RoundedCornerShape(28.dp), 
            onDismissRequest = { restoreDone = false },
            title = { Text("恢复完成") },
            text = {
                Text(
                    if (ctl.running) {
                        "配置和设置已恢复。重启服务后完全生效（全机接管、分应用、覆盖等）。"
                    } else {
                        "配置和设置已恢复，下次开启代理时生效。"
                    }
                )
            },
            confirmButton = {
                if (ctl.running) {
                    TextButton(shape = RoundedCornerShape(50), colors = glassTextButtonColors(), onClick = {
                        restoreDone = false
                        ctl.restartService()
                    }) { Text("立即重启服务") }
                } else {
                    TextButton(shape = RoundedCornerShape(50), colors = glassTextButtonColors(), onClick = { restoreDone = false }) { Text("好") }
                }
            },
            dismissButton = {
                if (ctl.running) {
                    TextButton(shape = RoundedCornerShape(50), colors = glassTextButtonColors(), onClick = { restoreDone = false }) { Text("稍后自己重启") }
                }
            },
        )
    }
    if (confirmClearCache) {
        AlertDialog(containerColor = glassDialogColor(), shape = RoundedCornerShape(28.dp), 
            onDismissRequest = { confirmClearCache = false },
            title = { Text("清除缓存") },
            text = { Text("确定清除应用缓存？日志缓存会一并清除，配置不受影响。") },
            confirmButton = {
                TextButton(shape = RoundedCornerShape(50), colors = glassTextButtonColors(), onClick = {
                    confirmClearCache = false
                    scope.launch(Dispatchers.IO) {
                        context.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
                        context.externalCacheDir?.listFiles()?.forEach { it.deleteRecursively() }
                        cacheSize = dirSize(context.cacheDir)
                    }
                }) { Text("清除") }
            },
            dismissButton = {
                TextButton(shape = RoundedCornerShape(50), colors = glassTextButtonColors(), onClick = { confirmClearCache = false }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun CoreSettingsPage(ctl: BoxController) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var cfg by remember { mutableStateOf<ConfigurationOverride?>(null) }
    var cfgVersion by remember { mutableStateOf(0) }
    var dirty by remember { mutableStateOf(false) }
    var dataSize by remember { mutableStateOf<Long?>(null) }
    var confirmDestroy by remember { mutableStateOf(false) }
    var geoTarget by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(cfgVersion) {
        cfg = runCatching { withClash { queryOverride(Clash.OverrideSlot.Persist) } }
            .getOrDefault(ConfigurationOverride())
        dataSize = withContext(Dispatchers.IO) { dirSize(context.clashDir) }
    }
    fun save() {
        val current = cfg ?: return
        dirty = true
        scope.launch {
            runCatching { withClash { patchOverride(Clash.OverrideSlot.Persist, current) } }
                .onFailure { ctl.message = "保存失败：${it.message}" }
        }
    }
    val geoLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        val target = geoTarget
        geoTarget = null
        if (uri == null || target == null) return@rememberLauncherForActivityResult
        scope.launch(Dispatchers.IO) {
            val name = runCatching {
                context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        c.getString(c.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME))
                    } else null
                }
            }.getOrNull().orEmpty()
            val ext = "." + name.substringAfterLast(".", "")
            val valid = listOf(".metadb", ".db", ".dat", ".mmdb")
            if (ext !in valid) {
                ctl.message = "未知数据库格式，仅支持 ${valid.joinToString("/")}"
                return@launch
            }
            runCatching {
                context.clashDir.mkdirs()
                context.contentResolver.openInputStream(uri)?.use { input ->
                    File(context.clashDir, target + ext).outputStream().use { input.copyTo(it) }
                } ?: error("无法读取文件")
            }.onSuccess {
                ctl.message = "已导入 $name，重启服务后生效"
                dataSize = dirSize(context.clashDir)
            }.onFailure { ctl.message = "导入失败：${it.message}" }
        }
    }

    SettingsList {
        RestartHint(ctl, dirty)
        Group("核心") {
            ValueRow("核心版本", "mihomo af0c8cd6", "代理内核的版本，点按复制；一般不用管") {
                copyText(context, "core", "mihomo af0c8cd6")
                ctl.message = "已复制到剪贴板"
            }
            RowDivider()
            ValueRow("数据大小", dataSize?.let { formatBytes(it) } ?: "计算中…", "核心工作目录占的地方，主要是 Geo 数据库")
            RowDivider()
            WorkDirRow(context.clashDir.absolutePath) {
                copyText(context, "path", context.clashDir.absolutePath)
                ctl.message = "已复制完整路径"
            }
            RowDivider()
            ActionRow(
                "销毁",
                if (ctl.running) "服务运行中不可销毁" else "删掉核心工作目录里的数据（Geo 数据库等），下次启动自动重新生成；配置不受影响，一般不用动",
                danger = true,
                enabled = !ctl.running,
            ) { confirmDestroy = true }
        }
        Spacer(Modifier.height(16.dp))
        val current = cfg
        if (current == null) {
            Text("加载中…", color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            Group("Meta 特性") {
                TriStateRow("统一延迟", current.unifiedDelay, "测速时统一用一种测法，延迟数字更可比；不修改=按订阅配置，一般不用改") {
                    current.unifiedDelay = it; save()
                }
                RowDivider()
                TriStateRow("GeoData 模式", current.geodataMode, "GeoData（地理数据库）模式：用数据库判断 IP 属于哪个国家地区；不修改=按订阅配置，一般不用改") {
                    current.geodataMode = it; save()
                }
                RowDivider()
                TriStateRow("TCP 并发", current.tcpConcurrent, "TCP（一种网络连接方式）同时试多条线路选最快的，连接可能更快也更耗电；一般不用改") {
                    current.tcpConcurrent = it; save()
                }
                RowDivider()
                SelectRow(
                    "查找进程模式", "查每条连接是哪个应用发的（连接列表和代理流量记录靠它）；运行中玄枢会自动切到「始终」以便按应用记流量，此处设置在下次启动前会被覆盖，一般不用改", current.findProcessMode,
                    listOf(
                        null to "不修改",
                        ConfigurationOverride.FindProcessMode.Off to "关闭",
                        ConfigurationOverride.FindProcessMode.Strict to "严格",
                        ConfigurationOverride.FindProcessMode.Always to "始终",
                    ),
                ) { current.findProcessMode = it; save() }
                RowDivider()
                TriStateRow("嗅探器", current.sniffer.enable, "从流量里嗅探出真实域名，帮助规则判断走不走代理；一般不用改") {
                    current.sniffer.enable = it; save()
                }
            }
            Spacer(Modifier.height(16.dp))
            Group("Geo 数据") {
                listOf(
                    "geoip" to "导入 GeoIP 数据库",
                    "geosite" to "导入 GeoSite 数据库",
                    "country" to "导入 Country 数据库",
                    "ASN" to "导入 ASN 数据库",
                ).forEachIndexed { index, (target, title) ->
                    NavRow(null, title, geoImportDescription(target)) {
                        geoTarget = target
                        geoLauncher.launch("*/*")
                    }
                    if (index < 3) RowDivider()
                }
            }
        }
    }
    if (confirmDestroy) {
        AlertDialog(containerColor = glassDialogColor(), shape = RoundedCornerShape(28.dp), 
            onDismissRequest = { confirmDestroy = false },
            title = { Text("销毁工作目录") },
            text = { Text("确定删除核心工作目录数据？Geo 数据库等会被删除，下次启动时重新生成；配置不受影响。") },
            confirmButton = {
                TextButton(shape = RoundedCornerShape(50), colors = glassTextButtonColors(), onClick = {
                    confirmDestroy = false
                    scope.launch(Dispatchers.IO) {
                        context.clashDir.deleteRecursively()
                        dataSize = dirSize(context.clashDir)
                    }
                }) { Text("销毁", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(shape = RoundedCornerShape(50), colors = glassTextButtonColors(), onClick = { confirmDestroy = false }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun TriStateRow(
    title: String,
    value: Boolean?,
    subtitle: String? = null,
    onChange: (Boolean?) -> Unit,
) {
    SelectRow(
        title, subtitle, value,
        listOf(null to "不修改", true to "启用", false to "禁用"),
        onSelect = onChange,
    )
}

@Composable
private fun ServiceSettingsPage(ctl: BoxController) {
    val context = LocalContext.current
    val serviceStore = remember { ServiceStore(context) }
    var enableVpn by remember { mutableStateOf(ctl.uiStore.enableVpn) }
    var bypassPrivate by remember { mutableStateOf(serviceStore.bypassPrivateNetwork) }
    var dnsHijacking by remember { mutableStateOf(serviceStore.dnsHijacking) }
    var allowBypass by remember { mutableStateOf(serviceStore.allowBypass) }
    var allowIpv6 by remember { mutableStateOf(serviceStore.allowIpv6) }
    var systemProxy by remember { mutableStateOf(serviceStore.systemProxy) }
    var tunStack by remember { mutableStateOf(serviceStore.tunStackMode) }
    var dirty by remember { mutableStateOf(false) }
    val powerManager = remember {
        context.getSystemService(Context.POWER_SERVICE) as PowerManager
    }
    var ignoringBattery by remember {
        mutableStateOf(powerManager.isIgnoringBatteryOptimizations(context.packageName))
    }
    val autoRestartComponent = remember {
        ComponentName(context.packageName, "com.github.kr328.clash.RestartReceiver")
    }
    var autoRestart by remember {
        mutableStateOf(
            context.packageManager.getComponentEnabledSetting(autoRestartComponent) ==
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        )
    }

    SettingsList {
        RestartHint(ctl, dirty)
        if (!ignoringBattery) {
            Group("后台权限") {
                NavRow(null, "忽略电池优化", "不让系统为了省电把代理杀掉，后台更稳；建议开") {
                    runCatching {
                        context.startActivity(
                            Intent(
                                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                Uri.parse("package:${context.packageName}"),
                            )
                        )
                    }.onFailure {
                        runCatching {
                            context.startActivity(
                                Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                            )
                        }
                    }
                    ignoringBattery =
                        powerManager.isIgnoringBatteryOptimizations(context.packageName)
                }
            }
            Spacer(Modifier.height(16.dp))
        }
        Group("VPN") {
            SwitchRow(
                "全机接管",
                "开=所有应用流量经玄枢按规则分流（国内直连、国外走节点），一般一直开着；" +
                    "关=不接管、应用全部直连，国外网站打不开。改动重启服务后生效",
                enableVpn,
            ) {
                enableVpn = it
                ctl.uiStore.enableVpn = it
                dirty = true
            }
            RowDivider()
            SwitchRow(
                "允许绕过 VPN",
                "开=个别应用可以不走玄枢、直接用手机网络；一般不用开",
                allowBypass,
                enabled = enableVpn,
            ) {
                allowBypass = it
                serviceStore.allowBypass = it
                dirty = true
            }
            RowDivider()
            SwitchRow("绕过私有网络", "局域网地址（路由器、家里设备）不进玄枢、直接连；建议开", bypassPrivate, enabled = enableVpn) {
                bypassPrivate = it
                serviceStore.bypassPrivateNetwork = it
                dirty = true
            }
            RowDivider()
            SwitchRow("DNS 劫持", "DNS（域名查询）统一交给玄枢处理，防污染也更准；建议开", dnsHijacking, enabled = enableVpn) {
                dnsHijacking = it
                serviceStore.dnsHijacking = it
                dirty = true
            }
            RowDivider()
            SwitchRow("允许 IPv6", "IPv6（新版网络地址）流量也进玄枢；关掉可能有应用绕过代理，建议开", allowIpv6, enabled = enableVpn) {
                allowIpv6 = it
                serviceStore.allowIpv6 = it
                dirty = true
            }
            if (Build.VERSION.SDK_INT >= 29) {
                RowDivider()
                SwitchRow(
                    "系统 HTTP 代理",
                    "给 VPN 附加系统 HTTP 代理，只影响支持系统代理的应用；与上面的「全机接管」不是一回事，一般不用改",
                    systemProxy,
                    enabled = enableVpn,
                ) {
                    systemProxy = it
                    serviceStore.systemProxy = it
                    dirty = true
                }
            }
            RowDivider()
            SelectRow(
                "TUN 栈模式", "TUN（假网卡接管流量）的内部处理方式；System 兼容性好，gVisor 更稳，一般不用改", tunStack,
                listOf(
                    "system" to "System",
                    "gvisor" to "gVisor",
                    "mixed" to "Mixed",
                    "mips" to "Mips",
                ),
                enabled = enableVpn,
            ) {
                tunStack = it
                serviceStore.tunStackMode = it
                dirty = true
            }
        }
        Spacer(Modifier.height(16.dp))
        Group("服务") {
            var autoStartOnLaunch by remember { mutableStateOf(ctl.prefs.autoStartOnLaunch) }
            SwitchRow(
                "打开应用自动开启代理",
                "退出后再次打开玄枢，直接开启代理，不用再点播放按钮；关掉则每次手动点播放",
                autoStartOnLaunch,
            ) {
                autoStartOnLaunch = it
                ctl.prefs.autoStartOnLaunch = it
            }
            RowDivider()
            SwitchRow("开机自动重启", "手机开机或玄枢更新后，不用打开应用就自动启动代理；和上面的「打开应用自动开启」是两回事", autoRestart) {
                autoRestart = it
                context.packageManager.setComponentEnabledSetting(
                    autoRestartComponent,
                    if (it) PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                    else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP,
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(
            "分应用代理在「配置覆盖」里设置，与 sing-box 一致。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp),
        )
    }
}

@Composable
private fun OverrideSettingsPage(ctl: BoxController, onOpenManage: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val serviceStore = remember { ServiceStore(context) }
    var perApp by remember { mutableStateOf(serviceStore.perAppProxyState) }
    var cfg by remember { mutableStateOf<ConfigurationOverride?>(null) }
    var cfgVersion by remember { mutableStateOf(0) }
    var dirty by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }

    LaunchedEffect(cfgVersion) {
        perApp = serviceStore.perAppProxyState
        cfg = runCatching { withClash { queryOverride(Clash.OverrideSlot.Persist) } }
            .getOrDefault(ConfigurationOverride())
    }
    fun savePerApp(state: com.github.kr328.clash.service.model.PerAppProxyState) {
        perApp = state
        serviceStore.perAppProxyState = state
        dirty = true
    }
    fun saveCfg() {
        val current = cfg ?: return
        dirty = true
        scope.launch {
            runCatching { withClash { patchOverride(Clash.OverrideSlot.Persist, current) } }
                .onFailure { ctl.message = "保存失败：${it.message}" }
        }
    }

    SettingsList {
        RestartHint(ctl, dirty)
        Group("分应用代理") {
            SwitchRow("启用", "开=按下面规则决定哪些应用走代理；关=所有应用都进玄枢", perApp.enabled) {
                savePerApp(perApp.copy(enabled = it))
            }
            RowDivider()
            SelectRow(
                "代理模式",
                if (perApp.mode == PerAppProxyMode.Blacklist) {
                    "黑名单：选中的应用不走代理，其余都走"
                } else {
                    "白名单：只有选中的应用走代理，其余直连"
                },
                perApp.mode,
                listOf(
                    PerAppProxyMode.Blacklist to "黑名单",
                    PerAppProxyMode.Whitelist to "白名单",
                ),
                enabled = perApp.enabled,
            ) { savePerApp(perApp.copy(mode = it)) }
            RowDivider()
            SwitchRow(
                "托管模式",
                "自动把中国应用排除在代理外（黑名单自动加、白名单自动移出），省得一个个勾",
                perApp.managed,
                enabled = perApp.enabled,
            ) { savePerApp(perApp.copy(managed = it)) }
            RowDivider()
            NavRow(null, "管理", "勾选要按黑/白名单处理的应用，已选择 ${perApp.packages.size} 个") { onOpenManage() }
        }
        Spacer(Modifier.height(16.dp))
        val current = cfg
        if (current == null) {
            Text("加载中…", color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            Group("通用覆盖") {
                SelectRow(
                    "运行模式", "盖掉订阅里的模式：规则=国内直连国外代理，全局=全走代理，直连=全不走；不修改=按订阅", current.mode,
                    listOf(
                        null to "不修改",
                        TunnelState.Mode.Rule to "规则",
                        TunnelState.Mode.Global to "全局",
                        TunnelState.Mode.Direct to "直连",
                    ),
                ) { current.mode = it; saveCfg() }
                RowDivider()
                SelectRow(
                    "日志级别", "日志记多细：调试最细最占地方，信息够用，静默不记；不修改=按订阅", current.logLevel,
                    listOf(
                        null to "不修改",
                        LogMessage.Level.Debug to "调试",
                        LogMessage.Level.Info to "信息",
                        LogMessage.Level.Warning to "警告",
                        LogMessage.Level.Error to "错误",
                        LogMessage.Level.Silent to "静默",
                    ),
                ) { current.logLevel = it; saveCfg() }
                RowDivider()
                TriStateRow("允许局域网", current.allowLan, "开=家里其他设备能连玄枢的代理端口借道上网；用不上就别开") {
                    current.allowLan = it; saveCfg()
                }
                RowDivider()
                TriStateRow("IPv6", current.ipv6, "IPv6（新版网络地址）开关，盖掉订阅里的设置；不修改=按订阅，一般不用改") {
                    current.ipv6 = it; saveCfg()
                }
                RowDivider()
                TextInputRow(
                    "混合端口",
                    current.mixedPort?.toString() ?: "",
                    subtitle = "本地代理端口，别的软件手动填代理时用这个端口；留空=不修改，一般不用改",
                    numeric = true,
                ) {
                    current.mixedPort = it.toIntOrNull()
                    saveCfg()
                }
                RowDivider()
                TextInputRow("外部控制器", current.externalController ?: "", subtitle = "给外部面板/工具连进来控制玄枢的地址；留空=不修改，一般不用改") {
                    current.externalController = it.ifEmpty { null }
                    saveCfg()
                }
                RowDivider()
                TextInputRow("密钥", current.secret ?: "", subtitle = "外部控制器连接时要填的密码；留空=不修改") {
                    current.secret = it.ifEmpty { null }
                    saveCfg()
                }
            }
            Spacer(Modifier.height(16.dp))
            Group("DNS 覆盖") {
                SelectRow(
                    "DNS 策略", "DNS（域名查询）用不用玄枢自己的：强制启用=用下面覆盖的，使用内置=用系统默认；不修改=按订阅", current.dns.enable,
                    listOf(null to "不修改", true to "强制启用", false to "使用内置"),
                ) { current.dns.enable = it; saveCfg() }
                RowDivider()
                SelectRow(
                    "增强模式", "fake-ip（假 IP 模式）让域名先拿到假地址再由玄枢还原，分流更准；redir-host 是旧方式；一般不用改", current.dns.enhancedMode,
                    listOf(
                        null to "不修改",
                        ConfigurationOverride.DnsEnhancedMode.None to "正常",
                        ConfigurationOverride.DnsEnhancedMode.Mapping to "redir-host",
                        ConfigurationOverride.DnsEnhancedMode.FakeIp to "fake-ip",
                    ),
                ) { current.dns.enhancedMode = it; saveCfg() }
                RowDivider()
                TextInputRow(
                    "域名服务器",
                    current.dns.nameServer?.joinToString(", ") ?: "",
                    subtitle = "查域名用的 DNS 服务器地址，盖掉订阅里的；留空=不修改，一般不用改",
                    placeholder = "不修改，多个用逗号分隔",
                ) {
                    current.dns.nameServer = it.split(",").map { s -> s.trim() }
                        .filter { s -> s.isNotEmpty() }.ifEmpty { null }
                    saveCfg()
                }
                RowDivider()
                TextInputRow(
                    "默认域名服务器",
                    current.dns.defaultServer?.joinToString(", ") ?: "",
                    subtitle = "解析 DNS 服务器自身域名时用的兜底地址；留空=不修改，一般不用改",
                    placeholder = "不修改，多个用逗号分隔",
                ) {
                    current.dns.defaultServer = it.split(",").map { s -> s.trim() }
                        .filter { s -> s.isNotEmpty() }.ifEmpty { null }
                    saveCfg()
                }
                RowDivider()
                TextInputRow(
                    "FakeIP 过滤",
                    current.dns.fakeIpFilter?.joinToString(", ") ?: "",
                    subtitle = "这些域名不发假 IP、直接查真实地址（如局域网设备）；留空=不修改，一般不用改",
                    placeholder = "不修改，多个用逗号分隔",
                ) {
                    current.dns.fakeIpFilter = it.split(",").map { s -> s.trim() }
                        .filter { s -> s.isNotEmpty() }.ifEmpty { null }
                    saveCfg()
                }
            }
            Spacer(Modifier.height(16.dp))
            Group("重置") {
                ActionRow("重置覆盖设置", "清掉上面通用与 DNS 的覆盖，恢复按订阅配置；分应用代理不受影响", danger = true) {
                    confirmReset = true
                }
            }
        }
    }
    if (confirmReset) {
        AlertDialog(containerColor = glassDialogColor(), shape = RoundedCornerShape(28.dp), 
            onDismissRequest = { confirmReset = false },
            title = { Text("重置覆盖设置") },
            text = { Text("确定清除全部覆盖设置？分应用代理的选择不受影响。") },
            confirmButton = {
                TextButton(shape = RoundedCornerShape(50), colors = glassTextButtonColors(), onClick = {
                    confirmReset = false
                    scope.launch {
                        runCatching {
                            withClash { clearOverride(Clash.OverrideSlot.Persist) }
                        }
                        dirty = true
                        cfgVersion++
                    }
                }) { Text("重置", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(shape = RoundedCornerShape(50), colors = glassTextButtonColors(), onClick = { confirmReset = false }) { Text("取消") }
            },
        )
    }
}

private data class ManageApp(
    val packageName: String,
    val label: String,
    val uid: Int,
    val system: Boolean,
    val enabled: Boolean,
    val hasInternet: Boolean,
    val installTime: Long,
    val updateTime: Long,
)

private enum class ManageSort(val label: String) {
    Name("名称"), Package("包名"), Uid("UID"), Install("安装时间"), Update("更新时间")
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun PerAppManagePage(ctl: BoxController, onBack: () -> Unit) {
    val context = LocalContext.current
    val serviceStore = remember { ServiceStore(context) }
    var perApp by remember { mutableStateOf(serviceStore.perAppProxyState) }
    var apps by remember { mutableStateOf<List<ManageApp>?>(null) }
    var query by remember { mutableStateOf("") }
    var hideSystem by remember { mutableStateOf(!ctl.uiStore.accessControlSystemApp) }
    var hideOffline by remember { mutableStateOf(false) }
    var hideDisabled by remember { mutableStateOf(false) }
    var sort by remember { mutableStateOf(ManageSort.Name) }
    var reverse by remember { mutableStateOf(ctl.uiStore.accessControlReverse) }
    var menuOpen by remember { mutableStateOf(false) }
    var dirty by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        apps = withContext(Dispatchers.IO) {
            val pm = context.packageManager
            pm.getInstalledPackages(PackageManager.GET_PERMISSIONS)
                .filter { it.packageName != context.packageName && it.applicationInfo != null }
                .map { info ->
                    val appInfo = info.applicationInfo!!
                    ManageApp(
                        packageName = info.packageName,
                        label = pm.getApplicationLabel(appInfo).toString(),
                        uid = appInfo.uid,
                        system = appInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0,
                        enabled = appInfo.enabled,
                        hasInternet = info.requestedPermissions
                            ?.contains(android.Manifest.permission.INTERNET) == true,
                        installTime = info.firstInstallTime,
                        updateTime = info.lastUpdateTime,
                    )
                }
        }
    }

    fun saveSelected(selected: Set<String>) {
        perApp = perApp.copy(packages = selected)
        serviceStore.perAppProxyState = perApp
        dirty = true
    }

    val visible = remember(apps, query, hideSystem, hideOffline, hideDisabled, sort, reverse, perApp) {
        val base = apps.orEmpty().filter { app ->
            (!hideSystem || !app.system || app.packageName in perApp.packages) &&
                (!hideOffline || app.hasInternet) &&
                (!hideDisabled || app.enabled) &&
                (query.isBlank() || app.label.contains(query, true) ||
                    app.packageName.contains(query, true))
        }
        val comparator = when (sort) {
            ManageSort.Name -> compareBy<ManageApp> { it.label.lowercase() }
            ManageSort.Package -> compareBy { it.packageName }
            ManageSort.Uid -> compareBy { it.uid }
            ManageSort.Install -> compareBy { it.installTime }
            ManageSort.Update -> compareBy { it.updateTime }
        }
        val sorted = base.sortedWith(
            compareByDescending<ManageApp> { it.packageName in perApp.packages }
                .then(if (reverse) comparator.reversed() else comparator)
        )
        sorted
    }

    Column(Modifier.fillMaxSize()) {
        SubHeader("管理", onBack) {
            Box {
                GlassIconButton(onClick = { menuOpen = true }, contentDescription = "更多", icon = Icons.Default.MoreVert)
                GlassMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    GlassMenuItem(
                        text = { Text("全选") },
                        onClick = {
                            menuOpen = false
                            saveSelected(perApp.packages + visible.map { it.packageName })
                        },
                    )
                    GlassMenuItem(
                        text = { Text("取消全选") },
                        onClick = {
                            menuOpen = false
                            saveSelected(perApp.packages - visible.map { it.packageName }.toSet())
                        },
                    )
                    GlassMenuItem(
                        text = { Text("扫描中国应用") },
                        onClick = {
                            menuOpen = false
                            val chinese = apps.orEmpty()
                                .filter { isChineseAppPackage(it.packageName) }
                                .map { it.packageName }.toSet()
                            saveSelected(perApp.packages + chinese)
                            ctl.message = "已扫描并选中 ${chinese.size} 个中国应用"
                        },
                    )
                    GlassMenuItem(
                        text = { Text("备份到剪贴板") },
                        onClick = {
                            menuOpen = false
                            copyText(context, "packages", perApp.packages.joinToString("\n"))
                            ctl.message = "已复制 ${perApp.packages.size} 个包名到剪贴板"
                        },
                    )
                    GlassMenuItem(
                        text = { Text("从剪贴板导入") },
                        onClick = {
                            menuOpen = false
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE)
                                as ClipboardManager
                            val text = cm.primaryClip?.takeIf { it.itemCount > 0 }
                                ?.getItemAt(0)?.text?.toString().orEmpty()
                            val known = apps.orEmpty().map { it.packageName }.toSet()
                            val imported = text.split("\n").map { it.trim() }
                                .filter { it in known }.toSet()
                            saveSelected(imported)
                            ctl.message = "已导入 ${imported.size} 个应用"
                        },
                    )
                }
            }
        }
        Column(Modifier.padding(horizontal = 16.dp)) {
            RestartHint(ctl, dirty)
            OutlinedTextField(shape = RoundedCornerShape(20.dp), colors = glassTextFieldColors(), 
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("搜索应用…") },
                leadingIcon = { Icon(Icons.Default.Search, null) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "已选择 ${perApp.packages.size} 个",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                FilterChipRow("系统", !hideSystem) {
                    hideSystem = !it
                    ctl.uiStore.accessControlSystemApp = it
                }
                FilterChipRow("离线", !hideOffline) { hideOffline = !it }
                FilterChipRow("禁用", !hideDisabled) { hideDisabled = !it }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "排序：${sort.label}${if (reverse) "（反转）" else ""}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                var sortMenu by remember { mutableStateOf(false) }
                Box {
                    TextButton(shape = RoundedCornerShape(50), colors = glassTextButtonColors(), onClick = { sortMenu = true }) { Text("排序") }
                    GlassMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                        ManageSort.entries.forEach { s ->
                            GlassMenuItem(
                                text = { Text(s.label + if (sort == s) " ✓" else "") },
                                onClick = { sort = s; sortMenu = false },
                            )
                        }
                        GlassMenuItem(
                            text = { Text("反转" + if (reverse) " ✓" else "") },
                            onClick = {
                                reverse = !reverse
                                ctl.uiStore.accessControlReverse = reverse
                                sortMenu = false
                            },
                        )
                    }
                }
            }
        }
        if (apps == null) {
            Text(
                "加载中…",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(20.dp),
            )
        } else if (visible.isEmpty()) {
            Text(
                "没有匹配的应用",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(20.dp),
            )
        }
        LazyColumn(
            Modifier.fillMaxSize().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(visible, key = { it.packageName }) { app ->
                val selected = app.packageName in perApp.packages
                var rowMenu by remember(app.packageName) { mutableStateOf(false) }
                Box {
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 64.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .combinedClickable(
                                onClick = {
                                    saveSelected(
                                        if (selected) perApp.packages - app.packageName
                                        else perApp.packages + app.packageName
                                    )
                                },
                                onLongClick = { rowMenu = true },
                            )
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val icon = remember(app.packageName) {
                            runCatching {
                                context.packageManager.getApplicationIcon(app.packageName)
                            }.getOrNull()
                        }
                        if (icon != null) {
                            Image(
                                bitmap = remember(icon) {
                                    icon.toBitmap(96, 96).asImageBitmap()
                                },
                                contentDescription = null,
                                modifier = Modifier.size(40.dp)
                                    .clip(RoundedCornerShape(10.dp)),
                            )
                        } else {
                            Box(
                                Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)),
                                contentAlignment = Alignment.Center,
                            ) { Icon(Icons.Default.Apps, null) }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                app.label, fontSize = 16.sp, maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                app.packageName,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Checkbox(colors = glassCheckboxColors(), 
                            checked = selected,
                            onCheckedChange = {
                                saveSelected(
                                    if (it) perApp.packages + app.packageName
                                    else perApp.packages - app.packageName
                                )
                            },
                            modifier = Modifier.size(48.dp),
                        )
                    }
                    GlassMenu(expanded = rowMenu, onDismissRequest = { rowMenu = false }) {
                        GlassMenuItem(
                            text = { Text("复制包名") },
                            onClick = {
                                rowMenu = false
                                copyText(context, "package", app.packageName)
                                ctl.message = "已复制到剪贴板"
                            },
                        )
                        GlassMenuItem(
                            text = { Text("复制 UID") },
                            onClick = {
                                rowMenu = false
                                copyText(context, "uid", app.uid.toString())
                                ctl.message = "已复制到剪贴板"
                            },
                        )
                    }
                }
            }
            item { Spacer(Modifier.height(32.dp)) }
        }
    }
}

@Composable
private fun FilterChipRow(label: String, shown: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.heightIn(min = 48.dp)
            .clip(RoundedCornerShape(50))
            .clickable { onChange(!shown) }
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(colors = glassCheckboxColors(), 
            checked = shown,
            onCheckedChange = onChange,
            modifier = Modifier.size(40.dp),
        )
        Text(label, fontSize = 13.sp)
    }
}
