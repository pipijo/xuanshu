package com.github.kr328.clash.ui

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.github.kr328.clash.common.traffic.APP_TRAFFIC_FILE_NAME
import com.github.kr328.clash.common.traffic.AppTrafficStore
import com.github.kr328.clash.common.traffic.ConnSample
import com.github.kr328.clash.common.traffic.ProxyTrafficTracker
import com.github.kr328.clash.common.traffic.isProxiedChain
import com.github.kr328.clash.convert.SingBoxConverter
import com.github.kr328.clash.core.model.ProxyGroup
import com.github.kr328.clash.core.model.ProxySort
import com.github.kr328.clash.core.model.TunnelState
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.github.kr328.clash.MainActivity
import com.github.kr328.clash.R
import com.github.kr328.clash.core.Clash
import com.github.kr328.clash.core.model.ConfigurationOverride
import com.github.kr328.clash.core.model.LogMessage
import com.github.kr328.clash.design.model.LogFile
import com.github.kr328.clash.log.LogcatReader
import com.github.kr328.clash.service.remote.ILogObserver
import com.github.kr328.clash.util.logsDir
import com.github.kr328.clash.design.model.DarkMode
import com.github.kr328.clash.design.store.UiStore
import com.github.kr328.clash.design.store.UiStore.Companion.mainActivityAlias
import com.github.kr328.clash.service.model.PerAppProxyMode
import com.github.kr328.clash.service.model.PerAppProxyState
import com.github.kr328.clash.service.store.ServiceStore
import com.github.kr328.clash.remote.Remote
import com.github.kr328.clash.service.model.Profile
import com.github.kr328.clash.util.startClashService
import com.github.kr328.clash.util.stopClashService
import com.github.kr328.clash.util.withClash
import com.github.kr328.clash.util.withProfile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

class BoxController(private val context: Context, private val scope: CoroutineScope) {
    val prefs = UiPrefs(context)

    var running by mutableStateOf(Remote.broadcasts.clashRunning)
    var profiles by mutableStateOf<List<Profile>>(emptyList())
    var activeProfile by mutableStateOf<Profile?>(null)
    var mode by mutableStateOf(TunnelState.Mode.Rule)
    var uploadSpeed by mutableStateOf(0L)
    var downloadSpeed by mutableStateOf(0L)
    var uploadTotal by mutableStateOf(0L)
    var downloadTotal by mutableStateOf(0L)
    /** 首页代理上传/下载速度与累计（只算走节点，与流量记录同口径）。 */
    private val proxyTrafficTracker = ProxyTrafficTracker()
    val uploadHistory = mutableStateListOf<Long>()
    val downloadHistory = mutableStateListOf<Long>()
    var connections by mutableStateOf<List<ConnInfo>>(emptyList())
    var closedConnections by mutableStateOf<List<ConnInfo>>(emptyList())
    var groups by mutableStateOf<List<Pair<String, ProxyGroup>>>(emptyList())
    var memoryMb by mutableStateOf(0L)
    var goroutines by mutableStateOf(0)
    var busy by mutableStateOf(false)
    /** 正在测速的组名集合，组弹层据此显示进行中状态。 */
    var testingGroups by mutableStateOf<Set<String>>(emptySet())
    var message by mutableStateOf<String?>(null)

    /**
     * 应用级日志缓冲（v4.4）：代理运行期间持续收集，不在日志页也收，
     * 切换页签/离开返回不清空，只有手动「清除日志」才清；保留最近 1000 条。
     * 暂停/搜索/级别筛选状态同样放这里，离开日志页保留。
     */
    val logMessages = mutableStateListOf<LogMessage>()
    var logPaused by mutableStateOf(false)
    var logSearching by mutableStateOf(false)
    var logQuery by mutableStateOf("")
    var logLevelFilter by mutableStateOf<String?>(null)
    /** 日志滚动位置（应用级）：离开再回来保持原位，不重新滑到底。 */
    var logScrollIndex: Int = -1
    var logScrollOffset: Int = 0
    var logAtBottom: Boolean = true
    private var logHistoryLoaded = false
    private val logObserver = object : ILogObserver {
        override fun newItem(log: LogMessage) {
            scope.launch(Dispatchers.Main) {
                if (!logPaused) appendLogCapped(logMessages, log)
            }
        }
    }

    /** 注册应用级日志收集（运行中调用，重复调用无副作用）。 */
    fun startLogCollecting() {
        scope.launch { runCatching { withClash { setLogObserver(logObserver) } } }
        if (!logHistoryLoaded) {
            logHistoryLoaded = true
            scope.launch {
                val history = withContext(Dispatchers.IO) {
                    val files = context.logsDir.listFiles()?.toList().orEmpty()
                        .mapNotNull { LogFile.parseFromFileName(it.name) }
                        .sortedByDescending { it.date }
                    files.firstOrNull()?.let { file ->
                        runCatching { LogcatReader(context, file).use { it.readAll() } }
                            .getOrDefault(emptyList())
                    } ?: emptyList()
                }
                if (logMessages.isEmpty() && history.isNotEmpty()) {
                    logMessages.addAll(history.takeLast(LOG_BUFFER_CAP))
                }
            }
        }
    }

    fun stopLogCollecting() {
        scope.launch { runCatching { withClash { removeLogObserver(logObserver) } } }
    }

    /** 手动清除日志：清缓冲并删历史文件。 */
    fun clearLogs() {
        logMessages.clear()
        scope.launch(Dispatchers.IO) { context.logsDir.deleteRecursively() }
    }
    var startedAt by mutableStateOf(prefs.startedAt)
    /** 剩余流量信息变更计数，首页组件据此重读。 */
    var trafficInfoTick by mutableStateOf(0)
    /** 剩余流量手动刷新进行中，首页刷新图标据此转圈并防重复点。 */
    var refreshingTraffic by mutableStateOf(false)
        private set

    /** 应用流量记录（服务进程写入文件，这里只读）；tick 变化时界面重读。 */
    val appTrafficStore = AppTrafficStore(File(context.filesDir, APP_TRAFFIC_FILE_NAME))
    var appTrafficTick by mutableStateOf(0)
        private set
    private var appTrafficLoadedAt = 0L
    private var lastReminderPollAt = 0L

    /** 重读应用流量记录文件（5 秒内不重复读，force 时立即读）。 */
    fun refreshAppTraffic(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - appTrafficLoadedAt < 5_000) return
        appTrafficLoadedAt = now
        scope.launch {
            withContext(Dispatchers.IO) {
                appTrafficStore.load()
                appTrafficStore.prune(System.currentTimeMillis())
            }
            appTrafficTick++
        }
    }

    val uiStore = UiStore(context)

    var darkMode by mutableStateOf(uiStore.darkMode)
        private set

    fun updateDarkMode(mode: com.github.kr328.clash.design.model.DarkMode) {
        uiStore.darkMode = mode
        darkMode = mode
    }

    /** 全 App 字体缩放（设置-应用），即时生效并持久化。 */
    var fontScale by mutableStateOf(prefs.fontScale)
        private set

    fun updateFontScale(scale: Float) {
        val clamped = clampFontScale(scale)
        prefs.fontScale = clamped
        fontScale = clamped
    }

    fun onRunningChanged(nowRunning: Boolean) {
        if (nowRunning && !running) {
            startedAt = System.currentTimeMillis()
            prefs.startedAt = startedAt
            uploadHistory.clear()
            downloadHistory.clear()
            proxyTrafficTracker.reset()
            uploadSpeed = 0; downloadSpeed = 0; uploadTotal = 0; downloadTotal = 0
        }
        running = nowRunning
        if (nowRunning) startLogCollecting() else stopLogCollecting()
        scope.launch { refreshAll() }
    }

    suspend fun refreshAll() {
        if (running) startLogCollecting()
        refreshAppTraffic(force = true)
        refreshProfiles()
        runCatching {
            val state = withClash { queryTunnelState() }
            mode = state.mode
        }
        if (running) poll()
    }

    suspend fun refreshProfiles() {
        runCatching {
            val all = withProfile { queryAll() }
            val active = withProfile { queryActive() }
            profiles = all.sortedWith(
                compareByDescending<Profile> { it.uuid == active?.uuid }
                    .thenBy { it.name.lowercase() }
            )
            activeProfile = active
            active?.let { refreshTrafficInfo(it, force = false) }
            checkReminders()
        }
    }

    /**
     * 读取远程配置的 subscription-userinfo 响应头并按配置保存。
     * force=false 时 30 分钟内不重复请求；请求失败保留旧值。
     * manual=true 为用户点刷新按钮：必须有明确反馈——转圈防重复点，
     * 成功靠卡片「更新于」时间变化体现，失败/无流量信息/本地配置
     * 分别弹大白话提示，不再静默（此前这些路径全部无声返回，
     * 用户感觉点了没反应）。
     */
    fun refreshTrafficInfo(profile: Profile, force: Boolean, manual: Boolean = false) {
        if (manual && refreshingTraffic) return
        val url = prefs.remoteMeta(profile.uuid)?.url
            ?: profile.source.takeIf { profile.type == Profile.Type.Url && it.isNotBlank() }
        if (url == null) {
            if (manual) {
                message = "这个配置是本地的，没有订阅地址，" +
                    "拿不到剩余流量信息。远程订阅配置才能刷新剩余流量。"
            }
            return
        }
        val now = System.currentTimeMillis()
        if (!force && now - prefs.trafficCheckedAt(profile.uuid) < 30 * 60_000L) return
        prefs.setTrafficCheckedAt(profile.uuid, now)
        if (manual) refreshingTraffic = true
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                            connectTimeout = 15000
                            readTimeout = 15000
                            setRequestProperty("User-Agent", UA)
                        }
                        try {
                            val code = conn.responseCode
                            if (code !in 200..299) {
                                throw IllegalStateException("订阅服务器返回 $code")
                            }
                            conn.getHeaderField("subscription-userinfo")
                        } finally {
                            conn.disconnect()
                        }
                    }
                }
                result.onSuccess { header ->
                    val info = parseSubscriptionUserInfo(header, System.currentTimeMillis())
                    if (manual && info == null) {
                        // 手动刷新无流量头：保留旧值并说明，不静默清掉
                        message = "订阅服务器这次没返回流量信息" +
                            "（subscription-userinfo），剩余流量暂时刷不出来，" +
                            "显示的还是上次的数值。"
                    } else {
                        saveTrafficHeader(profile.uuid, header)
                    }
                }.onFailure { e ->
                    if (manual) {
                        message = "剩余流量刷新失败：${e.message ?: "网络不通"}。" +
                            "检查网络和订阅地址后再试，显示的还是上次的数值。"
                    }
                }
            } finally {
                if (manual) refreshingTraffic = false
            }
        }
    }

    /** 保存一次成功拉取到的流量头；无头则清掉旧值，界面明确显示未提供。 */
    private fun saveTrafficHeader(uuid: UUID, header: String?) {
        prefs.setSubscriptionInfo(
            uuid,
            parseSubscriptionUserInfo(header, System.currentTimeMillis()),
        )
        prefs.setTrafficCheckedAt(uuid, System.currentTimeMillis())
        trafficInfoTick++
        if (activeProfile?.uuid == uuid) checkReminders()
    }

    suspend fun poll() {
        if (!running) return
        runCatching {
            val fresh = parseConnections(withClash { queryConnections() })
            // 代理上传/下载：只算走节点的连接差分（直连/拒绝不计，
            // 与流量页记录同一口径），不再用核心全部流量计数
            val snapshot = proxyTrafficTracker.sample(
                fresh.map {
                    ConnSample(
                        id = it.id,
                        packageName = it.process,
                        uploadTotal = it.upload.coerceAtLeast(0),
                        downloadTotal = it.download.coerceAtLeast(0),
                        proxied = isProxiedChain(it.chains),
                        startMs = it.start,
                    )
                },
                System.currentTimeMillis(),
            )
            uploadSpeed = snapshot.uploadSpeed
            downloadSpeed = snapshot.downloadSpeed
            uploadTotal = snapshot.uploadTotal
            downloadTotal = snapshot.downloadTotal
            uploadHistory.add(uploadSpeed)
            downloadHistory.add(downloadSpeed)
            while (uploadHistory.size > 60) uploadHistory.removeAt(0)
            while (downloadHistory.size > 60) downloadHistory.removeAt(0)
            val freshIds = fresh.map { it.id }.toSet()
            val disappeared = connections.filter { it.id !in freshIds }
            if (disappeared.isNotEmpty()) {
                closedConnections = (disappeared + closedConnections).take(100)
            }
            connections = fresh
            refreshAppTraffic()
            // 运行中每小时刷新一次订阅信息并检查流量/到期提醒
            val nowMs = System.currentTimeMillis()
            if (nowMs - lastReminderPollAt >= 3_600_000L) {
                lastReminderPollAt = nowMs
                activeProfile?.let { refreshTrafficInfo(it, force = true) }
                checkReminders()
            }
            goroutines = runCatching { withClash { queryGoroutines() } }.getOrDefault(0)
            memoryMb = processMemoryMb()
            refreshGroups()
            val state = withClash { queryTunnelState() }
            mode = state.mode
        }
    }

    private fun processMemoryMb(): Long = runCatching {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE)
            as android.app.ActivityManager
        val pids = am.runningAppProcesses
            ?.filter { it.processName.startsWith(context.packageName) }
            ?.map { it.pid }?.toIntArray() ?: return 0
        if (pids.isEmpty()) return 0
        am.getProcessMemoryInfo(pids).sumOf { it.totalPss.toLong() } / 1024
    }.getOrDefault(0)

    suspend fun refreshGroups() {
        runCatching {
            val names = withClash { queryProxyGroupNames(false) }
            groups = names.map { name ->
                name to withClash { queryProxyGroup(name, ProxySort.Default) }
            }
        }
    }

    fun switchMode(newMode: TunnelState.Mode) {
        mode = newMode
        scope.launch {
            runCatching {
                withClash {
                    val o = queryOverride(com.github.kr328.clash.core.Clash.OverrideSlot.Session)
                    o.mode = newMode
                    patchOverride(com.github.kr328.clash.core.Clash.OverrideSlot.Session, o)
                }
            }.onFailure { message = "模式切换失败：${it.message}" }
        }
    }

    fun selectNode(group: String, node: String) {
        if (downloadTestRunning) {
            message = "正在下载测速，测完恢复原节点后再切换"
            return
        }
        scope.launch {
            runCatching { withClash { patchSelector(group, node) } }
                .onFailure { message = "切换节点失败：${it.message}" }
            refreshGroups()
        }
    }

    fun healthCheck(group: String?) {
        if (downloadTestRunning) {
            message = "正在下载测速，等它测完再测延迟"
            return
        }
        val targets = if (group == null) groups.map { it.first } else listOf(group)
        if (targets.any { it in testingGroups }) return
        testingGroups = testingGroups + targets
        scope.launch {
            try {
                val result = runCatching {
                    targets.forEach { name -> withClash { healthCheck(name) } }
                }
                refreshGroups()
                result.onFailure {
                    message = "测速失败：${it.message ?: "核心未响应"}"
                }.onSuccess {
                    // 全部节点都无延迟（超时/未测）时明确提示，不静默
                    val summary = summarizeHealthCheck(
                        groups.filter { it.first in targets }
                            .flatMap { it.second.proxies.map { p -> p.delay } }
                    )
                    if (summary.total > 0 && summary.ok == 0) {
                        message = "测速完成：${summary.total} 个节点全部超时，" +
                            "请检查节点可用性或网络"
                    }
                }
            } finally {
                testingGroups = testingGroups - targets.toSet()
            }
        }
    }

    fun closeConnection(id: String) {
        scope.launch {
            runCatching { withClash { closeConnection(id) } }
            poll()
        }
    }

    fun closeAllConnections() {
        scope.launch {
            runCatching { withClash { closeAllConnections() } }
            poll()
        }
    }

    fun stop() = context.stopClashService()

    /** 重启服务使 VPN/分应用/覆盖类设置生效（VPN 授权已授予时直接拉起）。 */
    fun restartService() {
        scope.launch {
            context.stopClashService()
            var waited = 0
            while (running && waited < 5000) {
                delay(200)
                waited += 200
            }
            delay(300)
            context.startClashService()
        }
    }

    /**
     * Returns VPN permission intent if needed.
     * auto=true 为冷启动自动开启：无配置时静默不报错（手动点播放仍提示）。
     */
    fun start(auto: Boolean = false): Intent? {
        val active = activeProfile
        if (active == null || !active.imported) {
            if (!auto) message = "暂无配置文件，请先添加配置"
            return null
        }
        return context.startClashService()
    }

    /** 冷启动自动开启判定（开关/配置/运行状态），尝试过与否由调用方记。 */
    fun shouldAutoStartNow(alreadyAttempted: Boolean): Boolean = shouldAutoStart(
        enabled = prefs.autoStartOnLaunch,
        hasActiveImportedProfile = activeProfile?.imported == true,
        running = running,
        alreadyAttempted = alreadyAttempted,
    )

    fun setActive(profile: Profile) {
        scope.launch {
            runCatching { withProfile { setActive(profile) } }
                .onFailure { message = "切换配置失败：${it.message}" }
            refreshProfiles()
        }
    }

    fun deleteProfile(profile: Profile) {
        scope.launch {
            runCatching {
                withProfile { delete(profile.uuid) }
                prefs.setRemoteMeta(profile.uuid, null)
                prefs.setSubscriptionInfo(profile.uuid, null)
            }.onFailure { message = "删除失败：${it.message}" }
            refreshProfiles()
        }
    }

    /** 正在更新的配置 uuid，配置卡刷新图标据此转圈并防重复点。 */
    var updatingProfile by mutableStateOf<UUID?>(null)
        private set

    fun refreshProfile(profile: Profile) {
        if (updatingProfile != null) return
        updatingProfile = profile.uuid
        scope.launch {
            busy = true
            try {
                val meta = prefs.remoteMeta(profile.uuid)
                var updated = false
                when {
                    meta != null -> {
                        updateRemoteJsonProfile(profile, meta)
                        updated = true
                    }
                    profile.type == Profile.Type.Url -> {
                        withProfile { update(profile.uuid) }
                        refreshTrafficInfo(profile, force = true)
                        updated = true
                    }
                    else -> message = "本地配置无需更新：它没有订阅地址，" +
                        "内容就是你导入/编辑的这份。"
                }
                refreshProfiles()
                // 成功明确提示（JSON 转换有不支持项时已弹明细，不覆盖）
                if (updated && message == null) {
                    message = "配置已更新"
                }
            } catch (e: Exception) {
                message = "配置更新失败：${e.message ?: "网络不通"}。" +
                    "检查网络和订阅地址后再试，旧配置还能继续用。"
            } finally {
                busy = false
                updatingProfile = null
            }
        }
    }

    /** 下载配置正文并同时带回 subscription-userinfo 响应头（可能为 null）。 */
    private suspend fun downloadText(url: String): Pair<String, String?> =
        withContext(Dispatchers.IO) {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15000
                readTimeout = 30000
                setRequestProperty("User-Agent", UA)
            }
            val header = conn.getHeaderField("subscription-userinfo")
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            text to header
        }

    private fun detectAndConvert(text: String): Pair<String, List<String>> =
        detectProfileContent(text)

    private fun writePendingConfig(uuid: UUID, yaml: String) {
        val dir = File(context.filesDir, "pending/$uuid")
        dir.mkdirs()
        File(dir, "config.yaml").writeText(yaml)
    }

    fun readProfileConfig(uuid: UUID): String {
        val pending = File(context.filesDir, "pending/$uuid/config.yaml")
        val imported = File(context.filesDir, "imported/$uuid/config.yaml")
        return when {
            pending.exists() && pending.length() > 0 -> pending.readText()
            imported.exists() -> imported.readText()
            pending.exists() -> pending.readText()
            else -> ""
        }
    }

    /**
     * Create remote profile. Downloads once to detect format:
     * sing-box JSON -> converted, stored as local file + remote meta for auto update;
     * YAML -> native Url profile (core fetches + schedules updates).
     * Returns warnings to show, or throws.
     */
    suspend fun createRemote(
        name: String, url: String, autoUpdate: Boolean, intervalMinutes: Int,
    ): List<String> {
        val (text, trafficHeader) = downloadText(url)
        val intervalMs = if (autoUpdate) intervalMinutes.coerceAtLeast(15) * 60_000L else 0L
        return if (text.trimStart().startsWith("{")) {
            val (yaml, warnings) = withContext(Dispatchers.Default) { detectAndConvert(text) }
            val uuid = withProfile { create(Profile.Type.File, name) }
            withContext(Dispatchers.IO) { writePendingConfig(uuid, yaml) }
            withProfile { commit(uuid) }
            prefs.setRemoteMeta(
                uuid,
                RemoteMeta(url, autoUpdate, intervalMinutes, System.currentTimeMillis())
            )
            scheduleRemoteUpdate(uuid)
            saveTrafficHeader(uuid, trafficHeader)
            refreshProfiles()
            warnings
        } else {
            val uuid = withProfile { create(Profile.Type.Url, name, url) }
            withProfile { patch(uuid, name, url, intervalMs, null) }
            withProfile { commit(uuid) }
            saveTrafficHeader(uuid, trafficHeader)
            refreshProfiles()
            emptyList()
        }
    }

    private suspend fun updateRemoteJsonProfile(profile: Profile, meta: RemoteMeta) {
        val (text, trafficHeader) = downloadText(meta.url)
        val (yaml, warnings) = withContext(Dispatchers.Default) { detectAndConvert(text) }
        withProfile { patch(profile.uuid, profile.name, profile.source, profile.interval, null) }
        withContext(Dispatchers.IO) { writePendingConfig(profile.uuid, yaml) }
        withProfile { commit(profile.uuid) }
        prefs.setRemoteMeta(profile.uuid, meta.copy(lastUpdatedAt = System.currentTimeMillis()))
        saveTrafficHeader(profile.uuid, trafficHeader)
        if (warnings.isNotEmpty()) {
            message = "已更新，不支持项 ${warnings.size} 项：\n" + warnings.joinToString("\n") { "• $it" }
        }
    }

    /** Auto-update due JSON remote profiles (checked on app start / poll). */
    fun checkRemoteAutoUpdates() {
        scope.launch {
            val now = System.currentTimeMillis()
            prefs.allRemoteMetas().forEach { (uuid, meta) ->
                if (!meta.autoUpdate) return@forEach
                val due = meta.lastUpdatedAt + meta.intervalMinutes.coerceAtLeast(15) * 60_000L
                if (now < due) return@forEach
                val profile = profiles.firstOrNull { it.uuid == uuid } ?: return@forEach
                runCatching { updateRemoteJsonProfile(profile, meta) }
            }
            refreshProfiles()
        }
    }

    private fun scheduleRemoteUpdate(uuid: UUID) {
        // Alarm-based check is handled by checkRemoteAutoUpdates on launch/poll;
        // keep meta so due profiles refresh when app is open.
    }

    suspend fun createLocal(name: String, yaml: String): List<String> {
        val (converted, warnings) = withContext(Dispatchers.Default) { detectAndConvert(yaml) }
        val uuid = withProfile { create(Profile.Type.File, name) }
        withContext(Dispatchers.IO) { writePendingConfig(uuid, converted) }
        withProfile { commit(uuid) }
        refreshProfiles()
        return warnings
    }

    suspend fun saveProfileEdit(
        profile: Profile, name: String, url: String?, autoUpdate: Boolean,
        intervalMinutes: Int, content: String?,
    ): List<String> {
        val meta = prefs.remoteMeta(profile.uuid)
        var warnings = emptyList<String>()
        if (content != null) {
            val (yaml, w) = withContext(Dispatchers.Default) { detectAndConvert(content) }
            warnings = w
            withProfile {
                patch(profile.uuid, name, profile.source, profile.interval, profile.ageSecretKey)
            }
            withContext(Dispatchers.IO) { writePendingConfig(profile.uuid, yaml) }
            withProfile { commit(profile.uuid) }
        } else if (meta != null && url != null) {
            prefs.setRemoteMeta(
                profile.uuid,
                meta.copy(url = url, autoUpdate = autoUpdate, intervalMinutes = intervalMinutes)
            )
            withProfile {
                patch(profile.uuid, name, profile.source, profile.interval, profile.ageSecretKey)
            }
            withProfile { commit(profile.uuid) }
        } else if (profile.type == Profile.Type.Url && url != null) {
            val intervalMs = if (autoUpdate) intervalMinutes.coerceAtLeast(15) * 60_000L else 0L
            withProfile { patch(profile.uuid, name, url, intervalMs, profile.ageSecretKey) }
            withProfile { commit(profile.uuid) }
        } else {
            withProfile {
                patch(profile.uuid, name, profile.source, profile.interval, profile.ageSecretKey)
            }
            withProfile { commit(profile.uuid) }
        }
        refreshProfiles()
        return warnings
    }

    fun shareProfile(profile: Profile) {
        val meta = prefs.remoteMeta(profile.uuid)
        val text = when {
            profile.type == Profile.Type.Url && profile.source.isNotEmpty() -> profile.source
            meta != null -> meta.url
            else -> readProfileConfig(profile.uuid)
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, profile.name)
            putExtra(Intent.EXTRA_TEXT, text)
        }
        context.startActivity(Intent.createChooser(intent, "分享配置"))
    }


    // ---------- 流量 / 到期提醒（v4.4） ----------

    /**
     * 检查当前配置的剩余流量/到期是否触发提醒，触发则弹系统通知。
     * 时机：打开 App（refreshProfiles）、刷新剩余流量/更新配置后（saveTrafficHeader）、
     * 运行中每小时（poll）。同配置同阈值每天最多一次；无信息/无限期限不误报。
     */
    fun checkReminders() {
        val profile = activeProfile ?: return
        val settings = prefs.reminderSettings
        val info = prefs.subscriptionInfo(profile.uuid)
        val kinds = evaluateReminders(info, settings)
        if (kinds.isEmpty() || info == null) return
        val sent = prefs.reminderSentKeys()
        kinds.forEach { kind ->
            val key = reminderDedupKey(profile.uuid.toString(), kind, settings)
            if (!shouldSendReminder(sent, key)) return@forEach
            if (postReminderNotification(profile, kind, info)) {
                prefs.markReminderSent(key)
            }
        }
    }

    private fun postReminderNotification(
        profile: Profile,
        kind: ReminderKind,
        info: SubscriptionInfo,
    ): Boolean {
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) return false
        manager.createNotificationChannel(
            NotificationChannelCompat.Builder(
                REMINDER_CHANNEL, NotificationManagerCompat.IMPORTANCE_DEFAULT
            ).setName("流量与到期提醒")
                .setDescription("订阅剩余流量不足或快到期时提醒")
                .build()
        )
        val (title, text) = when (kind) {
            ReminderKind.LowTraffic ->
                "剩余流量不多了" to
                    "配置「${profile.name}」剩余 ${formatBytes(info.remaining)}" +
                    "（总量 ${formatBytes(info.total)}），记得续费或省着用"
            ReminderKind.Expiring -> {
                val date = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.CHINA)
                    .format(java.util.Date(info.expireSec * 1000))
                if (info.expired()) {
                    "订阅已到期" to "配置「${profile.name}」已于 $date 到期，代理可能已经不能用了"
                } else {
                    "订阅快到期了" to "配置「${profile.name}」将于 $date 到期，记得提前续费"
                }
            }
        }
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pending = PendingIntent.getActivity(
            context, profile.uuid.hashCode(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, REMINDER_CHANNEL)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()
        return runCatching {
            manager.notify(
                REMINDER_NOTIFICATION_BASE + profile.uuid.hashCode() % 1000 +
                    kind.ordinal * 10000,
                notification,
            )
            true
        }.getOrDefault(false)
    }

    // ---------- 一键测速选最快（v4.4） ----------

    var oneClickRunning by mutableStateOf(false)
        private set
    /** 一键测速进度：已测组数 to 总组数。 */
    var oneClickProgress by mutableStateOf(0 to 0)
        private set
    private var oneClickJob: Job? = null

    /**
     * 一键测速：对全部组逐组测速（节点转圈/点阵同步），完成后
     * Selector 组自动切到延迟最低的可用节点，自动组只测不切，最后弹汇总。
     */
    fun oneClickFastest() {
        if (oneClickRunning || testingGroups.isNotEmpty() || downloadTestRunning) return
        if (!running) {
            message = "代理还没启动，先开启代理再一键延迟测速"
            return
        }
        if (groups.isEmpty()) {
            message = "没有可以测速的组"
            return
        }
        oneClickRunning = true
        val targets = groups.map { it.first }
        oneClickProgress = 0 to targets.size
        oneClickJob = scope.launch {
            val failures = mutableListOf<String>()
            try {
                targets.forEachIndexed { index, name ->
                    testingGroups = testingGroups + name
                    try {
                        withClash { healthCheck(name) }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        failures.add("$name：${e.message ?: "测速失败"}")
                    } finally {
                        testingGroups = testingGroups - name
                    }
                    oneClickProgress = (index + 1) to targets.size
                    refreshGroups()
                }
                refreshGroups()
                val lines = mutableListOf<String>()
                groups.forEach { (name, group) ->
                    val fastest = pickFastestNode(
                        group.proxies.map { NodeDelay(it.name, it.type, it.delay, it.isGroup) }
                    )
                    when {
                        fastest == null ->
                            lines.add("• $name：全部超时，未切换")
                        isSelectorGroup(group.type) -> {
                            val ok = runCatching {
                                withClash { patchSelector(name, fastest.name) }
                            }.getOrDefault(false)
                            lines.add(
                                if (ok) "• $name → ${fastest.name}（${fastest.delay} ms）"
                                else "• $name：切换到 ${fastest.name} 失败"
                            )
                        }
                        else ->
                            lines.add(
                                "• $name：自动组只测速，当前 ${group.now}" +
                                    "，最快 ${fastest.name}（${fastest.delay} ms）"
                            )
                    }
                }
                refreshGroups()
                message = buildString {
                    append("一键延迟测速完成：\n")
                    append(lines.joinToString("\n"))
                    if (failures.isNotEmpty()) {
                        append("\n测速失败：\n")
                        append(failures.joinToString("\n") { "• $it" })
                    }
                }
            } catch (e: CancellationException) {
                message = "一键延迟测速已取消，已测完的组延迟已更新，未做自动切换"
            } finally {
                testingGroups = emptySet()
                oneClickRunning = false
                oneClickJob = null
            }
        }
    }

    fun cancelOneClick() {
        oneClickJob?.cancel()
    }

// ---------- 节点真实下载测速（v4.5） ----------

    var downloadTestRunning by mutableStateOf(false)
        private set
    /** 下载测速进度：已测节点数 to 总节点数。 */
    var downloadTestProgress by mutableStateOf(0 to 0)
        private set
    /** 正在下载测速的节点（组名 to 节点名），节点卡据此转圈。 */
    var downloadTestingNode by mutableStateOf<Pair<String, String>?>(null)
        private set
    private var downloadTestJob: Job? = null

    /** 下载测速结果（配置+组+节点），界面重读靠此状态变化。 */
    var downloadSpeeds by mutableStateOf(prefs.downloadSpeeds())
        private set

    fun downloadSpeedResult(group: String, node: String): DownloadSpeedResult? {
        val uuid = activeProfile?.uuid?.toString() ?: return null
        return downloadSpeeds.firstOrNull {
            it.profileUuid == uuid && it.group == group && it.node == node
        }?.toResult()
    }

    fun downloadSpeedResultsOfGroup(group: String): Map<String, DownloadSpeedResult> {
        val uuid = activeProfile?.uuid?.toString() ?: return emptyMap()
        return downloadSpeeds
            .filter { it.profileUuid == uuid && it.group == group }
            .associate { it.node to it.toResult() }
    }

    /** 切到本组下载最快的节点（只认 1 天内的结果，旧数据不乱切）。 */
    fun switchToFastestDownload(group: String) {
        val groupInfo = groups.firstOrNull { it.first == group }?.second
        if (groupInfo == null || !isSelectorGroup(groupInfo.type)) {
            message = "「$group」是自动组，不能手动切节点；" +
                "下载测速结果只能作参考"
            return
        }
        val fastest = pickFastestDownload(
            downloadSpeedResultsOfGroup(group), System.currentTimeMillis()
        )
        if (fastest == null) {
            message = "「$group」还没有 1 天内的下载测速结果，" +
                "先点「下载测速」测一遍再切"
            return
        }
        selectNode(group, fastest.first)
        message = "已切到下载最快的 ${fastest.first}" +
            "（↓ ${"%.1f".format(fastest.second.mbps)} MB/s）"
    }

    /**
     * 节点真实下载测速（调用前界面已弹流量消耗确认）：
     * 临时把 Selector 组切到目标节点，经本地混合端口真实下载测速文件，
     * 限 25MB / 首字节后 5 秒；下载中轮询连接链核对真走目标节点，
     * 链路不对的结果丢弃明示；测完（成功/失败/取消）恢复原选择。
     * 自动组只能测当前节点，不切换。
     * v4.6 多源轮换：CacheFly/Hetzner/OVH/Cloudflare 逐个尝试，
     * 某源 429/403/失败自动换下一个源，坏源本轮记住优先跳过，
     * 全部源失败才报错并逐源说明（修 v4.5 Cloudflare 全 429）。
     */
    fun downloadSpeedTest(group: String, nodes: List<String>) {
        if (downloadTestRunning || oneClickRunning || testingGroups.isNotEmpty()) return
        if (!running) {
            message = "代理还没启动，先开启代理再下载测速"
            return
        }
        val groupInfo = groups.firstOrNull { it.first == group }?.second
        if (groupInfo == null) {
            message = "找不到组「$group」，刷新后再试"
            return
        }
        val selector = isSelectorGroup(groupInfo.type)
        val targets = nodes.filter { node ->
            val proxy = groupInfo.proxies.firstOrNull { it.name == node }
            proxy != null && isDownloadTestableNode(node, proxy.isGroup) &&
                (selector || node == groupInfo.now)
        }.distinct()
        if (targets.isEmpty()) {
            message = if (!selector) {
                "「$group」是自动组，只能测当前节点 ${groupInfo.now}，" +
                    "其他节点要等自动组切过去才能测"
            } else {
                "没有可以下载测速的节点（DIRECT/REJECT/子组不测）"
            }
            return
        }
        val profileUuid = activeProfile?.uuid?.toString()
        if (profileUuid == null) {
            message = "没有选中的配置，先选一个配置再测速"
            return
        }
        downloadTestRunning = true
        downloadTestProgress = 0 to targets.size
        val original = groupInfo.now
        downloadTestJob = scope.launch {
            val lines = mutableListOf<String>()
            var restoreMixedPort: Int? = null
            var mixedPortTouched = false
            val guard = SelectorRestoreGuard(original) { name ->
                runCatching { withClash { patchSelector(group, name) } }
            }
            try {
                // 确定本地混合端口：会话覆盖 > 持久覆盖 > 配置文件 > 临时开 17890
                val session = withClash { queryOverride(Clash.OverrideSlot.Session) }
                val persist = withClash { queryOverride(Clash.OverrideSlot.Persist) }
                var port = session.mixedPort?.takeIf { it > 0 }
                    ?: persist.mixedPort?.takeIf { it > 0 }
                    ?: parseMixedPortFromYaml(
                        withContext(Dispatchers.IO) {
                            activeProfile?.let { readProfileConfig(it.uuid) } ?: ""
                        }
                    )
                if (port == null) {
                    restoreMixedPort = session.mixedPort
                    val patched = session.copy().apply { mixedPort = TEMP_MIXED_PORT }
                    withClash { patchOverride(Clash.OverrideSlot.Session, patched) }
                    mixedPortTouched = true
                    port = TEMP_MIXED_PORT
                    if (!waitPortOpen(port, 8_000)) {
                        throw IllegalStateException(
                            "本地代理端口没打开，下载测速无法进行；" +
                                "可在设置-配置覆盖里填一个混合端口再试"
                        )
                    }
                }
                val auth = (session.authentication?.firstOrNull()
                    ?: persist.authentication?.firstOrNull())
                    ?.takeIf { it.contains(':') }
                var current = original
                // 本轮共用一个源轮换器：坏源记住，后续节点优先换源
                val rotator = DownloadSourceRotator()
                targets.forEachIndexed { index, node ->
                    // 节点间间隔，降对测速源的请求密度、少触发限流
                    if (index > 0) delay(DOWNLOAD_TEST_NODE_GAP_MS)
                    downloadTestingNode = group to node
                    try {
                        if (selector && node != current) {
                            val ok = withClash { patchSelector(group, node) }
                            if (!ok) throw IllegalStateException("切换到该节点失败")
                            guard.markSwitched()
                            current = node
                            delay(300)
                        }
                        val rotation = runWithSourceRotation(rotator) { source ->
                            val outcome = downloadOnce(port, auth, source)
                            val chains = outcome.chains
                            when {
                                outcome.fatal -> SourceAttempt(
                                    null, outcome.error, sourceFault = false,
                                    fatal = true,
                                )
                                outcome.mbps != null && chains != null &&
                                    node !in chains -> SourceAttempt(
                                    null,
                                    "测速流量没走这个节点（实际走 " +
                                        chains.joinToString(" | ") +
                                        "），结果已丢弃；" +
                                        "这个组可能不在当前规则路径上",
                                    sourceFault = false,
                                )
                                outcome.mbps == null -> SourceAttempt(
                                    null, outcome.error,
                                    sourceFault = outcome.sourceFault,
                                )
                                else -> SourceAttempt(
                                    outcome, null, sourceFault = false,
                                )
                            }
                        }
                        val outcome = rotation.value
                        if (outcome != null && outcome.mbps != null) {
                            val sourceName = rotation.source?.name ?: ""
                            val entry = StoredDownloadSpeed(
                                profileUuid, group, node, outcome.mbps,
                                System.currentTimeMillis(), outcome.bytes,
                                sourceName,
                            )
                            prefs.saveDownloadSpeed(entry)
                            downloadSpeeds = prefs.downloadSpeeds()
                            lines.add(
                                "• $node：↓ ${"%.1f".format(outcome.mbps)} MB/s" +
                                    "（源 $sourceName，下载 " +
                                    "${formatBytes(outcome.bytes)}）" +
                                    if (outcome.chains == null) {
                                        "（未能核对链路）"
                                    } else ""
                            )
                        } else if (rotation.failures.size > 1) {
                            lines.add(
                                "• $node：全部测速源都失败（" +
                                    rotation.failures.joinToString("；") + "）"
                            )
                        } else {
                            lines.add(
                                "• $node：" +
                                    (rotation.failures.firstOrNull()
                                        ?.substringAfter("：") ?: "没测出速度")
                            )
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        lines.add("• $node：测速失败（${friendlyErrorMessage(e)}）")
                    }
                    downloadTestProgress = (index + 1) to targets.size
                }
                message = "下载测速完成（已恢复原节点 $original）：\n" +
                    lines.joinToString("\n")
            } catch (e: CancellationException) {
                message = "下载测速已取消，已恢复原节点 $original；" +
                    "已测完的结果已保存"
            } catch (e: Exception) {
                message = "下载测速失败：${friendlyErrorMessage(e)}。" +
                    "已恢复原节点 $original"
            } finally {
                withContext(NonCancellable) {
                    guard.ensureRestored()
                    if (mixedPortTouched) {
                        runCatching {
                            val s = withClash {
                                queryOverride(Clash.OverrideSlot.Session)
                            }
                            val restored = s.copy().apply {
                                mixedPort = restoreMixedPort
                            }
                            withClash {
                                patchOverride(Clash.OverrideSlot.Session, restored)
                            }
                        }
                    }
                    refreshGroups()
                }
                downloadTestingNode = null
                downloadTestRunning = false
                downloadTestJob = null
            }
        }
    }

    fun cancelDownloadTest() {
        downloadTestJob?.cancel()
    }

    private data class DownloadOutcome(
        val mbps: Double?,
        val bytes: Long,
        val chains: List<String>?,
        val error: String?,
        /** true=源的问题（429/403/5xx/连不上），应换源重试。 */
        val sourceFault: Boolean = false,
        /** true=致命问题（本地端口需认证），不换源直接停。 */
        val fatal: Boolean = false,
    )

    /**
     * 经本地混合端口从指定源真实下载一次；并行轮询连接链核对出口节点。
     * 限量 25MB（Range 头或 URL 参数，服务器忽略 Range 时读满截断）、
     * 首字节后限时 5 秒；429/403/5xx/连不上标源故障，调用方换源重试。
     */
    private suspend fun downloadOnce(
        port: Int,
        auth: String?,
        source: DownloadTestSource,
    ): DownloadOutcome =
        coroutineScope {
            val chainsRef = java.util.concurrent.atomic.AtomicReference<List<String>?>(null)
            val watcher = launch {
                while (isActive) {
                    runCatching {
                        val conns = parseConnections(withClash { queryConnections() })
                        conns.firstOrNull {
                            it.host.contains(source.host)
                        }?.let { chainsRef.set(it.chains) }
                    }
                    delay(120)
                }
            }
            try {
                val outcome = withContext(Dispatchers.IO) {
                    val proxy = java.net.Proxy(
                        java.net.Proxy.Type.HTTP,
                        java.net.InetSocketAddress("127.0.0.1", port),
                    )
                    val authHeader = auth?.let {
                        val token = android.util.Base64.encodeToString(
                            it.toByteArray(), android.util.Base64.NO_WRAP
                        )
                        "Basic $token"
                    }
                    val ctx = currentCoroutineContext()
                    // 抓取/分类逻辑在 Features.fetchDownloadTest（mock 服务器单测覆盖）；
                    // v4.7：只下到极少字节判源故障自动换源，不再整测失败
                    val fetched = fetchDownloadTest(
                        source, proxy, authHeader, DOWNLOAD_TEST_UA,
                    ) { ctx.isActive }
                    DownloadOutcome(
                        fetched.mbps, fetched.bytes, null, fetched.error,
                        sourceFault = fetched.sourceFault,
                        fatal = fetched.fatal,
                    )
                }
                // 给链路轮询一点时间抓到这条连接
                var waited = 0
                while (chainsRef.get() == null && waited < 600) {
                    delay(100)
                    waited += 100
                }
                outcome.copy(chains = chainsRef.get())
            } finally {
                watcher.cancel()
            }
        }

    private suspend fun waitPortOpen(port: Int, timeoutMs: Long): Boolean =
        withContext(Dispatchers.IO) {
            val deadline = System.currentTimeMillis() + timeoutMs
            while (System.currentTimeMillis() < deadline) {
                val ok = runCatching {
                    java.net.Socket().use {
                        it.connect(java.net.InetSocketAddress("127.0.0.1", port), 500)
                    }
                    true
                }.getOrDefault(false)
                if (ok) return@withContext true
                delay(300)
            }
            false
        }

    private fun parseMixedPortFromYaml(yaml: String): Int? =
        Regex("""(?m)^mixed-port:\s*(\d+)\s*$""").find(yaml)
            ?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it > 0 }

    // ---------- 设置备份 / 恢复（v4.4） ----------

    /** 组装备份数据（含订阅地址与配置内容，导出前界面必须警告别外发）。 */
    suspend fun buildBackup(includeTraffic: Boolean): BackupData {
        refreshProfiles()
        val serviceStore = ServiceStore(context)
        val override = runCatching {
            withClash { queryOverride(Clash.OverrideSlot.Persist) }
        }.getOrDefault(ConfigurationOverride())
        val backupProfiles = profiles.map { profile ->
            val meta = prefs.remoteMeta(profile.uuid)
            val info = prefs.subscriptionInfo(profile.uuid)
            BackupProfile(
                name = profile.name,
                type = profile.type.name,
                source = if (profile.type == Profile.Type.Url) profile.source else "",
                interval = profile.interval,
                content = withContext(Dispatchers.IO) { readProfileConfig(profile.uuid) },
                ageSecretKey = profile.ageSecretKey,
                icon = prefs.profileIcon(profile.uuid),
                remoteUrl = meta?.url,
                remoteAutoUpdate = meta?.autoUpdate ?: true,
                remoteIntervalMinutes = meta?.intervalMinutes ?: 60,
                subUpload = info?.upload ?: 0,
                subDownload = info?.download ?: 0,
                subTotal = info?.total ?: 0,
                subExpire = info?.expireSec ?: 0,
                hasSubInfo = info != null,
            )
        }
        val traffic = if (includeTraffic) {
            withContext(Dispatchers.IO) { appTrafficStore.load() }
            appTrafficStore.entries().map {
                BackupTrafficEntry(it.hourStartMs, it.packageName, it.upload, it.download)
            }
        } else null
        val perApp = serviceStore.perAppProxyState
        return BackupData(
            app = BACKUP_APP_MARKER,
            version = BACKUP_VERSION,
            exportedAt = System.currentTimeMillis(),
            profiles = backupProfiles,
            activeProfileIndex = profiles.indexOfFirst { it.uuid == activeProfile?.uuid },
            settings = BackupSettings(
                dashOrder = prefs.dashOrder().map { it.key },
                dashItems = DashItem.entries.map { item ->
                    val layout = prefs.dashLayout(item)
                    BackupDashItem(
                        key = item.key,
                        enabled = prefs.dashEnabled(item),
                        span = layout.span,
                        heightDp = layout.heightDp,
                        widthFraction = layout.widthFraction,
                    )
                },
                expandedGroups = prefs.expandedGroups().toList(),
                fontScale = prefs.fontScale,
                darkMode = uiStore.darkMode.name,
                hideAppIcon = uiStore.hideAppIcon,
                hideFromRecents = uiStore.hideFromRecents,
                dynamicNotification = serviceStore.dynamicNotification,
                enableVpn = uiStore.enableVpn,
                autoStartOnLaunch = prefs.autoStartOnLaunch,
                autoRestartOnBoot = context.packageManager.getComponentEnabledSetting(
                    ComponentName(context.packageName, "com.github.kr328.clash.RestartReceiver")
                ) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                bypassPrivateNetwork = serviceStore.bypassPrivateNetwork,
                dnsHijacking = serviceStore.dnsHijacking,
                systemProxy = serviceStore.systemProxy,
                allowBypass = serviceStore.allowBypass,
                allowIpv6 = serviceStore.allowIpv6,
                tunStackMode = serviceStore.tunStackMode,
                perAppEnabled = perApp.enabled,
                perAppMode = perApp.mode.name,
                perAppManaged = perApp.managed,
                perAppPackages = perApp.packages.toList(),
                reminderEnabled = prefs.reminderSettings.enabled,
                reminderLowGb = prefs.reminderSettings.lowTrafficGb,
                reminderLowPercent = prefs.reminderSettings.lowTrafficPercent,
                reminderExpireDays = prefs.reminderSettings.expireDays,
                override = override,
            ),
            traffic = traffic,
        )
    }

    /**
     * 覆盖恢复：先把新配置全部建好，成功后才删旧配置并应用设置，
     * 中途失败删掉新建的、旧配置原样保留，不半截写入。
     * 远程配置统一恢复为本地文件 + 远程信息（更新走 App 内下载转换，
     * YAML/JSON 都行），这样没网也能先恢复内容。
     */
    suspend fun restoreBackup(data: BackupData) {
        val oldProfiles = profiles
        val created = mutableListOf<UUID>()
        try {
            data.profiles.forEach { bp ->
                val uuid = withProfile { create(Profile.Type.File, bp.name) }
                created.add(uuid)
                val url = bp.remoteUrl?.takeIf { it.isNotBlank() }
                    ?: bp.source.takeIf { it.isNotBlank() }
                var content = bp.content
                if (content.isBlank() && url != null) {
                    val (text, _) = downloadText(url)
                    content = detectAndConvert(text).first
                }
                if (content.isBlank()) {
                    throw IllegalStateException("配置「${bp.name}」没有可恢复的内容")
                }
                withProfile { patch(uuid, bp.name, "", bp.interval, bp.ageSecretKey) }
                withContext(Dispatchers.IO) { writePendingConfig(uuid, content) }
                withProfile { commit(uuid) }
                if (url != null) {
                    prefs.setRemoteMeta(
                        uuid,
                        RemoteMeta(
                            url, bp.remoteAutoUpdate, bp.remoteIntervalMinutes,
                            System.currentTimeMillis(),
                        )
                    )
                }
                prefs.setProfileIcon(uuid, bp.icon)
                if (bp.hasSubInfo) {
                    prefs.setSubscriptionInfo(
                        uuid,
                        SubscriptionInfo(
                            bp.subUpload, bp.subDownload, bp.subTotal, bp.subExpire,
                            System.currentTimeMillis(),
                        )
                    )
                }
            }
        } catch (e: Exception) {
            created.forEach { uuid ->
                runCatching { withProfile { delete(uuid) } }
                prefs.setRemoteMeta(uuid, null)
                prefs.setSubscriptionInfo(uuid, null)
            }
            throw IllegalStateException(
                "恢复失败：${e.message ?: "配置创建失败"}。旧配置没有动，还能继续用"
            )
        }
        // 新配置全部建好后才删旧的（覆盖导入）
        oldProfiles.forEach { old ->
            if (old.uuid !in created) {
                runCatching { withProfile { delete(old.uuid) } }
                prefs.setRemoteMeta(old.uuid, null)
                prefs.setSubscriptionInfo(old.uuid, null)
            }
        }
        applyBackupSettings(data.settings)
        if (data.traffic != null) {
            withContext(Dispatchers.IO) {
                val file = File(context.filesDir, APP_TRAFFIC_FILE_NAME)
                val tmp = File(context.filesDir, "$APP_TRAFFIC_FILE_NAME.tmp")
                tmp.bufferedWriter().use { writer ->
                    data.traffic.forEach { t ->
                        if (t.upload == 0L && t.download == 0L) return@forEach
                        writer.write(
                            "${t.hourStartMs}\t${t.packageName}\t${t.upload}\t${t.download}\n"
                        )
                    }
                }
                if (!tmp.renameTo(file)) {
                    tmp.copyTo(file, overwrite = true)
                    tmp.delete()
                }
            }
            refreshAppTraffic(force = true)
        }
        refreshProfiles()
        val activeUuid = created.getOrNull(data.activeProfileIndex) ?: created.firstOrNull()
        if (activeUuid != null) {
            profiles.firstOrNull { it.uuid == activeUuid }?.let { target ->
                runCatching { withProfile { setActive(target) } }
            }
            refreshProfiles()
        }
        trafficInfoTick++
        checkReminders()
    }

    private suspend fun applyBackupSettings(s: BackupSettings) {
        val order = resolveDashOrder(s.dashOrder)
        prefs.setDashOrder(order)
        s.dashItems.forEach { item ->
            DashItem.entries.firstOrNull { it.key == item.key }?.let { dashItem ->
                prefs.setDashEnabled(dashItem, item.enabled)
                prefs.setDashLayout(
                    dashItem,
                    DashLayout(item.span, item.heightDp, item.widthFraction),
                )
            }
        }
        prefs.setExpandedGroups(s.expandedGroups.toSet())
        updateFontScale(s.fontScale)
        prefs.autoStartOnLaunch = s.autoStartOnLaunch
        prefs.reminderSettings = ReminderSettings(
            s.reminderEnabled, s.reminderLowGb, s.reminderLowPercent, s.reminderExpireDays,
        )
        uiStore.enableVpn = s.enableVpn
        updateDarkMode(
            DarkMode.entries.firstOrNull { it.name == s.darkMode } ?: DarkMode.Auto
        )
        uiStore.hideAppIcon = s.hideAppIcon
        runCatching {
            context.packageManager.setComponentEnabledSetting(
                context.mainActivityAlias,
                if (s.hideAppIcon) PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                else PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP,
            )
        }
        uiStore.hideFromRecents = s.hideFromRecents
        runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE)
                as android.app.ActivityManager
            am.appTasks.forEach { it.setExcludeFromRecents(s.hideFromRecents) }
        }
        val serviceStore = ServiceStore(context)
        serviceStore.dynamicNotification = s.dynamicNotification
        serviceStore.bypassPrivateNetwork = s.bypassPrivateNetwork
        serviceStore.dnsHijacking = s.dnsHijacking
        serviceStore.systemProxy = s.systemProxy
        serviceStore.allowBypass = s.allowBypass
        serviceStore.allowIpv6 = s.allowIpv6
        serviceStore.tunStackMode = s.tunStackMode
        serviceStore.perAppProxyState = PerAppProxyState(
            enabled = s.perAppEnabled,
            mode = PerAppProxyMode.entries.firstOrNull { it.name == s.perAppMode }
                ?: PerAppProxyMode.Blacklist,
            managed = s.perAppManaged,
            packages = s.perAppPackages.toSet(),
        )
        runCatching {
            context.packageManager.setComponentEnabledSetting(
                ComponentName(context.packageName, "com.github.kr328.clash.RestartReceiver"),
                if (s.autoRestartOnBoot) PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP,
            )
        }
        runCatching {
            withClash { patchOverride(Clash.OverrideSlot.Persist, s.override) }
        }
    }


    companion object {
        const val REMINDER_CHANNEL = "xuanshu_reminders"
        const val REMINDER_NOTIFICATION_BASE = 44000
        const val UA = "XuanShu/4.0 (clash.meta)"
        /** 下载测速用正常浏览器 UA，降被测速源限流概率。 */
        const val DOWNLOAD_TEST_UA =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
        /** 配置没开混合端口时下载测速临时开的本地端口（测完恢复）。 */
        const val TEMP_MIXED_PORT = 17890
        const val TEMPLATE_YAML = """# 玄枢示例配置（本地创建，可编辑）
mixed-port: 7890
allow-lan: false
mode: rule
log-level: info
ipv6: true
dns:
  enable: true
  enhanced-mode: fake-ip
  fake-ip-range: 198.18.0.1/16
  nameserver:
    - 223.5.5.5
    - 8.8.8.8
proxies: []
proxy-groups:
  - name: 代理
    type: select
    proxies:
      - DIRECT
rules:
  - MATCH,代理
"""
    }
}

/** 远程/导入内容自动识别：sing-box JSON 走转换器，YAML 直接使用。 */
internal fun detectProfileContent(text: String): Pair<String, List<String>> {
    val trimmed = text.trimStart()
    return if (trimmed.startsWith("{")) {
        val r = SingBoxConverter.convert(text)
        r.yaml to r.warnings
    } else {
        text to emptyList()
    }
}

/** 测速结果汇总：delay>0 为测通，delay<=0 为超时/未测。 */
data class HealthCheckSummary(val total: Int, val ok: Int, val timeout: Int)

fun summarizeHealthCheck(delays: List<Int>): HealthCheckSummary =
    HealthCheckSummary(
        total = delays.size,
        ok = delays.count { it > 0 },
        timeout = delays.count { it <= 0 },
    )
