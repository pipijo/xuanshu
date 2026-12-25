package com.github.kr328.clash.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.NoteAdd
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.kr328.clash.service.model.Profile
import io.github.g00fy2.quickie.QRResult
import io.github.g00fy2.quickie.ScanQRCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddProfileSheet(
    ctl: BoxController,
    onDismiss: () -> Unit,
    onManualCreate: () -> Unit,
    onImported: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }

    val fileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            try {
                val text = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()?.readText()
                        ?: throw IllegalStateException("无法读取文件")
                }
                val name = uri.lastPathSegment?.substringAfterLast('/')
                    ?.substringBeforeLast('.')?.takeIf { it.isNotBlank() } ?: "导入的配置"
                val warnings = ctl.createLocal(name, text)
                ctl.message = if (warnings.isEmpty()) "已导入配置「$name」"
                else "已导入，不支持项 ${warnings.size} 项：\n" +
                    warnings.joinToString("\n") { "• $it" }
                onImported()
            } catch (e: Exception) {
                ctl.message = "导入失败：${e.message}"
            } finally {
                busy = false
            }
        }
    }

    val scanLauncher = rememberLauncherForActivityResult(ScanQRCode()) { result ->
        if (result is QRResult.QRSuccess) {
            val url = result.content.rawValue
                ?: result.content.rawBytes?.let { String(it) }.orEmpty()
            if (url.startsWith("http://") || url.startsWith("https://")) {
                busy = true
                scope.launch {
                    try {
                        val warnings = ctl.createRemote("扫码配置", url, true, 60)
                        ctl.message = if (warnings.isEmpty()) "已导入扫码配置"
                        else "已导入，不支持项 ${warnings.size} 项：\n" +
                            warnings.joinToString("\n") { "• $it" }
                        onImported()
                    } catch (e: Exception) {
                        ctl.message = "扫码导入失败：${e.message}"
                    } finally {
                        busy = false
                    }
                }
            } else {
                ctl.message = "二维码内容不是配置链接"
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 36.dp)) {
            Text("添加配置文件", fontSize = 20.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(16.dp))
            if (busy) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(20.dp), color = MaterialTheme.colorScheme.primary, trackColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.45f))
                    Spacer(Modifier.width(12.dp))
                    Text("正在导入…")
                }
                Spacer(Modifier.height(16.dp))
            }
            AddRow(
                Icons.Default.FileUpload, "从文件导入", "从本地文件导入配置"
            ) { fileLauncher.launch(arrayOf("*/*")) }
            AddRow(
                Icons.Default.QrCodeScanner, "扫描二维码", "扫描配置二维码"
            ) { scanLauncher.launch(null) }
            AddRow(
                Icons.Default.NoteAdd, "手动创建", "从头创建新配置文件"
            ) { onManualCreate() }
        }
    }
}

@Composable
private fun AddRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable { onClick() }.padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(24.dp))
        Spacer(Modifier.width(16.dp))
        Column {
            Text(title, fontSize = 16.sp)
            Text(
                subtitle, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SubPageHeader(title: String, onBack: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GlassIconButton(onClick = onBack, contentDescription = "返回",
            icon = Icons.AutoMirrored.Filled.ArrowBack)
        Text(title, fontSize = 20.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text, style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp, bottom = 6.dp),
    )
}

@Composable
fun NewProfilePage(ctl: BoxController, onBack: () -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var remote by remember { mutableStateOf(false) }
    var importSource by remember { mutableStateOf(false) }
    var url by remember { mutableStateOf("") }
    var autoUpdate by remember { mutableStateOf(true) }
    var interval by remember { mutableStateOf("60") }
    var importedText by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    val fileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            importedText = withContext(Dispatchers.IO) {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.readText()
            }
            if (importedText == null) ctl.message = "无法读取文件"
        }
    }

    Column(Modifier.fillMaxSize()) {
        SubPageHeader("新建配置", onBack)
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column {
                SectionLabel("基本信息")
                BigCard {
                    OutlinedTextField(shape = RoundedCornerShape(20.dp), colors = glassTextFieldColors(), 
                        value = name, onValueChange = { name = it },
                        label = { Text("名称") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            Column {
                SectionLabel("类型")
                BigCard {
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        SegmentedButton(colors = glassSegmentedColors(), 
                            selected = !remote, onClick = { remote = false },
                            shape = SegmentedButtonDefaults.itemShape(0, 2),
                        ) { Text("本地") }
                        SegmentedButton(colors = glassSegmentedColors(), 
                            selected = remote, onClick = { remote = true },
                            shape = SegmentedButtonDefaults.itemShape(1, 2),
                        ) { Text("远程") }
                    }
                }
            }
            if (!remote) {
                Column {
                    SectionLabel("源")
                    BigCard {
                        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                            SegmentedButton(colors = glassSegmentedColors(), 
                                selected = !importSource,
                                onClick = { importSource = false },
                                shape = SegmentedButtonDefaults.itemShape(0, 2),
                            ) { Text("创建") }
                            SegmentedButton(colors = glassSegmentedColors(), 
                                selected = importSource,
                                onClick = {
                                    importSource = true
                                    fileLauncher.launch(arrayOf("*/*"))
                                },
                                shape = SegmentedButtonDefaults.itemShape(1, 2),
                            ) { Text("导入") }
                        }
                        if (importSource) {
                            Spacer(Modifier.height(10.dp))
                            Text(
                                if (importedText != null) "已选择文件（${importedText!!.length} 字符）"
                                else "尚未选择文件",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else {
                Column {
                    SectionLabel("远程配置")
                    BigCard {
                        OutlinedTextField(shape = RoundedCornerShape(20.dp), colors = glassTextFieldColors(), 
                            value = url, onValueChange = { url = it },
                            label = { Text("URL") }, singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(12.dp))
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 56.dp)
                                .clickable { autoUpdate = !autoUpdate },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("自动更新", Modifier.weight(1f), fontSize = 16.sp)
                            Switch(colors = glassSwitchColors(), checked = autoUpdate, onCheckedChange = { autoUpdate = it })
                        }
                        if (autoUpdate) {
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(shape = RoundedCornerShape(20.dp), colors = glassTextFieldColors(), 
                                value = interval,
                                onValueChange = { interval = it.filter { c -> c.isDigit() } },
                                label = { Text("自动更新间隔（分钟）") },
                                singleLine = true,
                                supportingText = { Text("最低值为 15") },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        Button(shape = RoundedCornerShape(50), colors = glassButtonColors(), 
            onClick = {
                if (name.isBlank()) {
                    ctl.message = "名称不能为空"; return@Button
                }
                busy = true
                scope.launch {
                    try {
                        val warnings = if (remote) {
                            if (url.isBlank()) throw IllegalStateException("URL 不能为空")
                            ctl.createRemote(
                                name.trim(), url.trim(), autoUpdate,
                                interval.toIntOrNull() ?: 60,
                            )
                        } else if (importSource) {
                            val text = importedText
                                ?: throw IllegalStateException("请先选择要导入的文件")
                            ctl.createLocal(name.trim(), text)
                        } else {
                            ctl.createLocal(name.trim(), BoxController.TEMPLATE_YAML)
                        }
                        ctl.message = if (warnings.isEmpty()) "配置已创建"
                        else "配置已创建，不支持项 ${warnings.size} 项：\n" +
                            warnings.joinToString("\n") { "• $it" }
                        onDone()
                    } catch (e: Exception) {
                        ctl.message = "创建失败：${e.message}"
                    } finally {
                        busy = false
                    }
                }
            },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth().padding(16.dp).height(52.dp),
        ) {
            if (busy) {
                CircularProgressIndicator(Modifier.size(20.dp), color = MaterialTheme.colorScheme.primary, trackColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.45f))
            } else {
                Icon(Icons.Default.Save, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("创建")
            }
        }
    }
}

@Composable
fun EditProfilePage(
    ctl: BoxController,
    profile: Profile,
    onBack: () -> Unit,
    onDone: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val meta = remember(profile.uuid) { ctl.prefs.remoteMeta(profile.uuid) }
    val isRemote = profile.type == Profile.Type.Url || meta != null
    var name by remember { mutableStateOf(profile.name) }
    var url by remember { mutableStateOf(meta?.url ?: profile.source) }
    var autoUpdate by remember {
        mutableStateOf(meta?.autoUpdate ?: (profile.interval > 0))
    }
    var interval by remember {
        mutableStateOf(
            (meta?.intervalMinutes
                ?: (profile.interval / 60000).toInt().takeIf { it > 0 } ?: 60).toString()
        )
    }
    var icon by remember { mutableStateOf(ctl.prefs.profileIcon(profile.uuid)) }
    var iconDialog by remember { mutableStateOf(false) }
    var viewerOpen by remember { mutableStateOf(false) }
    // YAML 查看器层返回：回编辑配置页
    BackHandler(enabled = viewerOpen) { viewerOpen = false }
    var busy by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    if (viewerOpen) {
        ConfigViewerPage(ctl, profile, onBack = { viewerOpen = false })
        return
    }

    Column(Modifier.fillMaxSize()) {
        SubPageHeader("编辑配置", onBack)
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column {
                SectionLabel("基本信息")
                BigCard {
                    OutlinedTextField(shape = RoundedCornerShape(20.dp), colors = glassTextFieldColors(), 
                        value = name, onValueChange = { name = it },
                        label = { Text("名称") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            Column {
                SectionLabel("图标")
                BigCard {
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 56.dp)
                            .clickable { iconDialog = true }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            profileIconVector(icon) ?: Icons.Default.Description,
                            null, Modifier.size(22.dp),
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            if (icon == "默认") "默认" else icon,
                            Modifier.weight(1f), fontSize = 16.sp,
                        )
                        Text("›", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (isRemote) {
                Column {
                    SectionLabel("远程配置")
                    BigCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "最后更新：${formatRelative(meta?.lastUpdatedAt ?: profile.updatedAt)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            GlassIconButton(onClick = { ctl.refreshProfile(profile) },
                                contentDescription = "立即更新", icon = Icons.Default.Refresh)
                        }
                        OutlinedTextField(shape = RoundedCornerShape(20.dp), colors = glassTextFieldColors(), 
                            value = url, onValueChange = { url = it },
                            label = { Text("URL") }, singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(12.dp))
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 56.dp)
                                .clickable { autoUpdate = !autoUpdate },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("自动更新", Modifier.weight(1f), fontSize = 16.sp)
                            Switch(colors = glassSwitchColors(), checked = autoUpdate, onCheckedChange = { autoUpdate = it })
                        }
                        if (autoUpdate) {
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(shape = RoundedCornerShape(20.dp), colors = glassTextFieldColors(), 
                                value = interval,
                                onValueChange = { interval = it.filter { c -> c.isDigit() } },
                                label = { Text("自动更新间隔（分钟）") },
                                singleLine = true,
                                supportingText = { Text("最低值为 15") },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
            Column {
                SectionLabel("内容")
                BigCard {
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 56.dp)
                            .clickable { viewerOpen = true }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Default.Code, null, Modifier.size(22.dp))
                        Spacer(Modifier.width(12.dp))
                        Text("YAML 查看器", Modifier.weight(1f), fontSize = 16.sp)
                        Text("›", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            TextButton(shape = RoundedCornerShape(50), colors = glassTextButtonColors(), onClick = { confirmDelete = true }) {
                Text("删除配置", color = MaterialTheme.colorScheme.error)
            }
            Spacer(Modifier.height(8.dp))
        }
        Button(shape = RoundedCornerShape(50), colors = glassButtonColors(), 
            onClick = {
                if (name.isBlank()) {
                    ctl.message = "名称不能为空"; return@Button
                }
                busy = true
                scope.launch {
                    try {
                        ctl.saveProfileEdit(
                            profile, name.trim(),
                            if (isRemote) url.trim() else null,
                            autoUpdate, interval.toIntOrNull() ?: 60, null,
                        )
                        ctl.message = "已保存"
                        onDone()
                    } catch (e: Exception) {
                        ctl.message = "保存失败：${e.message}"
                    } finally {
                        busy = false
                    }
                }
            },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth().padding(16.dp).height(52.dp),
        ) {
            if (busy) CircularProgressIndicator(Modifier.size(20.dp), color = MaterialTheme.colorScheme.primary, trackColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.45f))
            else {
                Icon(Icons.Default.Save, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("保存")
            }
        }
    }

    if (iconDialog) {
        var search by remember { mutableStateOf("") }
        val filtered = ProfileIconCatalog.filter {
            search.isBlank() || it.first.contains(search, ignoreCase = true)
        }
        AlertDialog(containerColor = glassDialogColor(), shape = RoundedCornerShape(28.dp), 
            onDismissRequest = { iconDialog = false },
            title = { Text("选择配置文件图标") },
            text = {
                Column {
                    Text(
                        "当前：$icon",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(shape = RoundedCornerShape(20.dp), colors = glassTextFieldColors(), 
                        value = search, onValueChange = { search = it },
                        placeholder = { Text("搜索图标…") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    if (filtered.isEmpty()) {
                        Text("没有匹配“$search”的图标")
                    }
                    LazyColumn(Modifier.height(360.dp)) {
                        item {
                            Row(
                                Modifier.fillMaxWidth().clickable {
                                    icon = "默认"
                                    ctl.prefs.setProfileIcon(profile.uuid, "默认")
                                    iconDialog = false
                                }.heightIn(min = 56.dp).padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Default.Description, null, Modifier.size(24.dp))
                                Spacer(Modifier.width(14.dp))
                                Text("默认", fontSize = 16.sp)
                            }
                        }
                        val rows = filtered.chunked(5)
                        items(rows.size) { r ->
                            Row(
                                Modifier.fillMaxWidth().padding(vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                rows[r].forEach { (name, vector) ->
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        modifier = Modifier.heightIn(min = 56.dp)
                                            .clickable {
                                                icon = name
                                                ctl.prefs.setProfileIcon(profile.uuid, name)
                                                iconDialog = false
                                            }.padding(horizontal = 8.dp, vertical = 6.dp),
                                    ) {
                                        Icon(vector, contentDescription = name,
                                            Modifier.size(28.dp))
                                        Text(name, fontSize = 9.sp, maxLines = 1)
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(shape = RoundedCornerShape(50), colors = glassTextButtonColors(), onClick = { iconDialog = false }) { Text("取消") }
            },
        )
    }
    if (confirmDelete) {
        AlertDialog(containerColor = glassDialogColor(), shape = RoundedCornerShape(28.dp), 
            onDismissRequest = { confirmDelete = false },
            title = { Text("删除配置") },
            text = { Text("确定删除「${profile.name}」？") },
            confirmButton = {
                TextButton(shape = RoundedCornerShape(50), colors = glassTextButtonColors(), onClick = {
                    confirmDelete = false
                    ctl.deleteProfile(profile)
                    onDone()
                }) { Text("删除") }
            },
            dismissButton = {
                TextButton(shape = RoundedCornerShape(50), colors = glassTextButtonColors(), onClick = { confirmDelete = false }) { Text("取消") }
            },
        )
    }
}

@Composable
fun ConfigViewerPage(ctl: BoxController, profile: Profile, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    // 查看器编辑态返回：先退出编辑（不保存），再按返回才回上一层
    BackHandler(enabled = editing) { editing = false }

    androidx.compose.runtime.LaunchedEffect(profile.uuid) {
        text = withContext(Dispatchers.IO) { ctl.readProfileConfig(profile.uuid) }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GlassIconButton(onClick = onBack, contentDescription = "返回",
                icon = Icons.AutoMirrored.Filled.ArrowBack)
            Text("YAML 查看器", fontSize = 20.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.weight(1f))
            if (!editing) {
                TextButton(shape = RoundedCornerShape(50), colors = glassTextButtonColors(), onClick = { editing = true }) { Text("编辑") }
            }
        }
        val current = text
        if (current == null) {
            Row(Modifier.padding(20.dp)) { CircularProgressIndicator(color = MaterialTheme.colorScheme.primary, trackColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.45f)) }
        } else if (!editing) {
            LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
                item {
                    Text(
                        current.ifEmpty { "（空）" },
                        fontFamily = FontFamily.Monospace, fontSize = 12.sp,
                    )
                    Spacer(Modifier.height(32.dp))
                }
            }
        } else {
            var draft by remember(current) { mutableStateOf(current) }
            Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
                OutlinedTextField(shape = RoundedCornerShape(20.dp), colors = glassTextFieldColors(), 
                    value = draft, onValueChange = { draft = it },
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    textStyle = androidx.compose.ui.text.TextStyle(
                        fontFamily = FontFamily.Monospace, fontSize = 12.sp
                    ),
                )
                Button(shape = RoundedCornerShape(50), colors = glassButtonColors(), 
                    onClick = {
                        busy = true
                        scope.launch {
                            try {
                                val warnings = ctl.saveProfileEdit(
                                    profile, profile.name, null, false, 60, draft
                                )
                                ctl.message = if (warnings.isEmpty()) "已保存并校验通过"
                                else "已保存，不支持项 ${warnings.size} 项：\n" +
                                    warnings.joinToString("\n") { "• $it" }
                                text = draft
                                editing = false
                            } catch (e: Exception) {
                                ctl.message = "保存失败：${e.message}"
                            } finally {
                                busy = false
                            }
                        }
                    },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp).height(52.dp),
                ) {
                    if (busy) CircularProgressIndicator(Modifier.size(20.dp), color = MaterialTheme.colorScheme.primary, trackColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.45f))
                    else Text("保存")
                }
            }
        }
    }
}
