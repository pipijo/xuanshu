package com.github.kr328.clash.ui

import com.github.kr328.clash.core.model.ConfigurationOverride
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.SocketTimeoutException
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// v4.4 新增：字体大小、流量/到期提醒、一键测速选最快、设置备份恢复的纯逻辑。

// ---------- 字体大小 ----------

const val FONT_SCALE_MIN = 0.85f
const val FONT_SCALE_MAX = 1.30f

/** 字体缩放钳制 0.85–1.30，并吸附到 0.05 一档（85%/90%/…/130%）。 */
fun clampFontScale(scale: Float): Float {
    val snapped = kotlin.math.round(scale / 0.05f) * 0.05f
    return snapped.coerceIn(FONT_SCALE_MIN, FONT_SCALE_MAX)
}

fun fontScalePercent(scale: Float): Int = kotlin.math.round(clampFontScale(scale) * 100).toInt()

// ---------- 流量 / 到期提醒 ----------

/** 提醒阈值：任一为 0 表示该项不提醒。 */
data class ReminderSettings(
    val enabled: Boolean = true,
    val lowTrafficGb: Int = 10,
    val lowTrafficPercent: Int = 10,
    val expireDays: Int = 3,
)

enum class ReminderKind { LowTraffic, Expiring }

/**
 * 判定当前订阅信息是否触发提醒：
 * - 无流量信息（info=null）不误报；
 * - 剩余流量低于 GB 阈值或低于总量百分比（任一命中，需有总量）；
 * - 到期前 N 天内（含已到期）；无限期限（expire<=0）不报到期。
 */
fun evaluateReminders(
    info: SubscriptionInfo?,
    settings: ReminderSettings,
    nowMs: Long = System.currentTimeMillis(),
): List<ReminderKind> {
    if (!settings.enabled || info == null) return emptyList()
    val result = mutableListOf<ReminderKind>()
    if (info.hasTotal) {
        val belowGb = settings.lowTrafficGb > 0 &&
            info.remaining <= settings.lowTrafficGb.toLong() * 1024 * 1024 * 1024
        val belowPercent = settings.lowTrafficPercent > 0 &&
            info.remaining * 100 <= info.total * settings.lowTrafficPercent
        if (belowGb || belowPercent) result.add(ReminderKind.LowTraffic)
    }
    if (settings.expireDays > 0 && !info.unlimited) {
        val expireMs = info.expireSec * 1000
        if (expireMs - nowMs <= settings.expireDays.toLong() * 86_400_000L) {
            result.add(ReminderKind.Expiring)
        }
    }
    return result
}

/**
 * 防骚扰键：同配置、同类提醒、同阈值、同一天只提醒一次。
 * 阈值改了键就变，可以按新阈值再提醒一次。
 */
fun reminderDedupKey(
    profileUuid: String,
    kind: ReminderKind,
    settings: ReminderSettings,
    nowMs: Long = System.currentTimeMillis(),
): String {
    val day = SimpleDateFormat("yyyyMMdd", Locale.CHINA).format(Date(nowMs))
    val threshold = when (kind) {
        ReminderKind.LowTraffic -> "${settings.lowTrafficGb}gb_${settings.lowTrafficPercent}pct"
        ReminderKind.Expiring -> "${settings.expireDays}d"
    }
    return "$profileUuid|${kind.name}|$threshold|$day"
}

/** 是否应该发送：今天还没为这个键提醒过才发。 */
fun shouldSendReminder(sentKeys: Set<String>, key: String): Boolean = key !in sentKeys

// ---------- 一键测速选最快 ----------

data class NodeDelay(val name: String, val type: String, val delay: Int, val isGroup: Boolean)

/** 是否手动选择组（Selector）：只有它能手动切节点，自动组只测不切。 */
fun isSelectorGroup(groupType: String): Boolean =
    groupType.lowercase() in setOf("select", "selector")

/**
 * 选延迟最低的可用节点：delay>0 才算测通；
 * DIRECT/REJECT 和子组不选（切过去不等于选了最快节点）。
 */
fun pickFastestNode(nodes: List<NodeDelay>): NodeDelay? =
    nodes.filter {
        it.delay > 0 && !it.isGroup &&
            !it.name.equals("DIRECT", true) &&
            !it.name.equals("REJECT", true) &&
            !it.name.equals("REJECT-DROP", true)
    }.minByOrNull { it.delay }

// ---------- 设置备份 / 恢复 ----------

const val BACKUP_VERSION = 1
const val BACKUP_APP_MARKER = "xuanshu"

@Serializable
data class BackupProfile(
    val name: String,
    /** 原类型 File/Url/External；恢复时统一建成地文件 + 远程信息（见 Controller）。 */
    val type: String,
    /** 订阅地址（Url 配置的 source）；本地配置为空。 */
    val source: String = "",
    val interval: Long = 0,
    /** 配置内容（YAML 正文）。 */
    val content: String = "",
    val ageSecretKey: String? = null,
    val icon: String = "默认",
    val remoteUrl: String? = null,
    val remoteAutoUpdate: Boolean = true,
    val remoteIntervalMinutes: Int = 60,
    val subUpload: Long = 0,
    val subDownload: Long = 0,
    val subTotal: Long = 0,
    val subExpire: Long = 0,
    val hasSubInfo: Boolean = false,
)

@Serializable
data class BackupDashItem(
    val key: String,
    val enabled: Boolean = true,
    val span: Int = 1,
    val heightDp: Int = 152,
    val widthFraction: Float = 1f,
)

@Serializable
data class BackupSettings(
    // 首页布局
    val dashOrder: List<String> = emptyList(),
    val dashItems: List<BackupDashItem> = emptyList(),
    val expandedGroups: List<String> = emptyList(),
    // 应用
    val fontScale: Float = 1f,
    val darkMode: String = "Auto",
    val hideAppIcon: Boolean = false,
    val hideFromRecents: Boolean = false,
    val dynamicNotification: Boolean = true,
    // 服务
    val enableVpn: Boolean = true,
    val autoStartOnLaunch: Boolean = true,
    val autoRestartOnBoot: Boolean = false,
    val bypassPrivateNetwork: Boolean = true,
    val dnsHijacking: Boolean = true,
    val systemProxy: Boolean = true,
    val allowBypass: Boolean = true,
    val allowIpv6: Boolean = false,
    val tunStackMode: String = "mips",
    // 分应用代理
    val perAppEnabled: Boolean = false,
    val perAppMode: String = "Blacklist",
    val perAppManaged: Boolean = false,
    val perAppPackages: List<String> = emptyList(),
    // 提醒
    val reminderEnabled: Boolean = true,
    val reminderLowGb: Int = 10,
    val reminderLowPercent: Int = 10,
    val reminderExpireDays: Int = 3,
    // 配置覆盖（通用/DNS/Meta 特性等，整体序列化）
    val override: ConfigurationOverride = ConfigurationOverride(),
)

@Serializable
data class BackupTrafficEntry(
    val hourStartMs: Long,
    val packageName: String,
    val upload: Long,
    val download: Long,
)

@Serializable
data class BackupData(
    // app/version 不给默认值：缺字段的 JSON（如 {}）必须被判为不是备份
    val app: String,
    val version: Int,
    val exportedAt: Long = 0,
    val profiles: List<BackupProfile> = emptyList(),
    /** 当前选中的配置在 profiles 里的下标，-1 表示无。 */
    val activeProfileIndex: Int = -1,
    val settings: BackupSettings = BackupSettings(),
    /** 代理流量记录（近 7 天）；null 表示导出时没包含。 */
    val traffic: List<BackupTrafficEntry>? = null,
)

private val backupJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    prettyPrint = true
}

// 显式传 serializer：reified 反射查找在 release/R8 裁剪下会丢
// （v4.5 真机报 Serializer for class ... is not found），显式引用防裁剪。
fun serializeBackup(data: BackupData): String =
    backupJson.encodeToString(BackupData.serializer(), data)

/**
 * 解析并校验备份文件：不是玄枢备份、版本不符、内容损坏都抛
 * IllegalArgumentException 并给出大白话原因，调用方不得半截写入。
 */
fun parseBackup(text: String): BackupData {
    val data = try {
        backupJson.decodeFromString(BackupData.serializer(), text)
    } catch (e: Exception) {
        throw IllegalArgumentException("备份文件损坏或不是玄枢的备份文件，无法恢复")
    }
    if (data.app != BACKUP_APP_MARKER) {
        throw IllegalArgumentException("这不是玄枢的备份文件，无法恢复")
    }
    if (data.version != BACKUP_VERSION) {
        throw IllegalArgumentException(
            "备份版本是 v${data.version}，当前玄枢只支持 v$BACKUP_VERSION，无法恢复"
        )
    }
    data.profiles.forEach { p ->
        if (p.name.isBlank()) throw IllegalArgumentException("备份里有配置没有名字，文件可能损坏")
        if (p.content.isBlank() && p.source.isBlank() && p.remoteUrl.isNullOrBlank()) {
            throw IllegalArgumentException("备份里配置「${p.name}」既没内容也没订阅地址，文件可能损坏")
        }
    }
    if (data.activeProfileIndex !in -1 until data.profiles.size &&
        !(data.profiles.isEmpty() && data.activeProfileIndex == -1)
    ) {
        throw IllegalArgumentException("备份里当前配置标记对不上，文件可能损坏")
    }
    data.traffic?.forEach { t ->
        if (t.upload < 0 || t.download < 0) {
            throw IllegalArgumentException("备份里流量记录有负数，文件可能损坏")
        }
    }
    return data
}

/** 恢复前预览概要（大白话）。 */
fun backupSummary(data: BackupData): String {
    val whenText = if (data.exportedAt > 0) {
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(Date(data.exportedAt))
    } else "未知时间"
    val active = data.profiles.getOrNull(data.activeProfileIndex)?.name ?: "无"
    val trafficText = data.traffic?.let { "含代理流量记录 ${it.size} 条" } ?: "不含流量记录"
    return "备份时间：$whenText\n" +
        "配置 ${data.profiles.size} 个（当前选中：$active）\n" +
        "含首页布局、字体大小、深色模式、分应用代理、配置覆盖、提醒阈值等设置\n" +
        trafficText
}

/** 日志缓冲上限：只保留最近 1000 条。 */
const val LOG_BUFFER_CAP = 1000

/** 往日志缓冲追加一条并裁掉超限的旧条目（纯逻辑，单测覆盖）。 */
fun <T> appendLogCapped(buffer: MutableList<T>, item: T, cap: Int = LOG_BUFFER_CAP) {
    buffer.add(item)
    while (buffer.size > cap) buffer.removeAt(0)
}

// ---------- 节点真实下载测速（v4.5） ----------

/** 单节点下载测速上限：最多下 25MB、首字节后最多测 5 秒，先到为准。 */
const val DOWNLOAD_TEST_MAX_BYTES = 25L * 1024 * 1024
const val DOWNLOAD_TEST_WINDOW_MS = 5_000L
/** 低于这个量算没测出速度（太慢/断流），不显示假 0。 */
const val DOWNLOAD_TEST_MIN_BYTES = 256L * 1024
/** 下载速度结果过期时间：超过 1 天标灰注明。 */
const val DOWNLOAD_RESULT_STALE_MS = 24L * 60 * 60 * 1000

data class DownloadSpeedResult(
    /** 平均下载速度 MB/s（1MB=1024KB，与界面其它流量口径一致）。 */
    val mbps: Double,
    val testedAtMs: Long,
    /** 本次实际下载字节数（流量消耗参考）。 */
    val bytes: Long,
    /** 实际测速源名称（v4.6 多源轮换；旧结果为空）。 */
    val source: String = "",
)

@Serializable
data class StoredDownloadSpeed(
    val profileUuid: String,
    val group: String,
    val node: String,
    val mbps: Double,
    val testedAtMs: Long,
    val bytes: Long,
    /** 实际测速源名称（v4.6；旧数据无此字段，默认空兼容解析）。 */
    val source: String = "",
)

fun StoredDownloadSpeed.toResult(): DownloadSpeedResult =
    DownloadSpeedResult(mbps, testedAtMs, bytes, source)

/** 一次采样点：距首字节的毫秒数、累计已下载字节数。 */
data class SpeedSample(val elapsedMs: Long, val bytes: Long)

/**
 * 由采样点算平均下载速度 MB/s：
 * - 数据太少（<256KB）或时间太短（<300ms）返回 null，调用方明示失败不显示假 0；
 * - 扣除起步慢启动：若 500ms 后还有至少 1 秒的有效区间，
 *   只用 500ms 之后的字节/时间算，避免连接刚建立时速度爬坡拉低结果；
 * - 限量截断（下满 25MB 提前停）时样本自然截止，算法不变。
 */
fun computeDownloadMbps(samples: List<SpeedSample>): Double? {
    if (samples.size < 2) return null
    val sorted = samples.sortedBy { it.elapsedMs }
    val last = sorted.last()
    // 字节够多时哪怕很快下满也是真速度，不判失败；下满上限时本地回环
    // 可能 <10ms 就读完（mock 测试实测抖动），只要求有可测时长
    if (last.bytes < DOWNLOAD_TEST_MIN_BYTES) return null
    if (last.elapsedMs < 10 && last.bytes < DOWNLOAD_TEST_MAX_BYTES) return null
    val warmup = sorted.firstOrNull { it.elapsedMs >= 500 }
    val (startMs, startBytes) = if (
        warmup != null && last.elapsedMs - warmup.elapsedMs >= 1000 &&
        last.bytes > warmup.bytes
    ) {
        warmup.elapsedMs to warmup.bytes
    } else {
        0L to 0L
    }
    val durationMs = (last.elapsedMs - startMs).coerceAtLeast(1)
    val bytes = last.bytes - startBytes
    if (bytes <= 0) return null
    val bytesPerSec = bytes * 1000.0 / durationMs
    return bytesPerSec / (1024.0 * 1024.0)
}

fun isDownloadResultStale(result: DownloadSpeedResult, nowMs: Long): Boolean =
    nowMs - result.testedAtMs > DOWNLOAD_RESULT_STALE_MS

/** DIRECT/REJECT/子组不做下载测速（切过去不等于测某个节点）。 */
fun isDownloadTestableNode(name: String, isGroup: Boolean): Boolean =
    !isGroup &&
        !name.equals("DIRECT", true) &&
        !name.equals("REJECT", true) &&
        !name.equals("REJECT-DROP", true) &&
        !name.equals("PASS", true)

/** 整组下载测速预计流量上限 MB（每节点最多 25MB，慢节点 5 秒到点停、实际更少）。 */
fun estimateDownloadTestTrafficMb(nodeCount: Int): Int =
    nodeCount.coerceAtLeast(0) * (DOWNLOAD_TEST_MAX_BYTES / (1024 * 1024)).toInt()

/**
 * 选下载最快的节点：只看未过期（1 天内）的结果，
 * 全部过期/没有结果返回 null，调用方明示先测速，不拿旧数据乱切。
 */
fun pickFastestDownload(
    results: Map<String, DownloadSpeedResult>,
    nowMs: Long,
): Pair<String, DownloadSpeedResult>? =
    results.entries
        .filter { it.value.mbps > 0 && !isDownloadResultStale(it.value, nowMs) }
        .maxByOrNull { it.value.mbps }
        ?.let { it.key to it.value }

private val downloadSpeedJson = Json { ignoreUnknownKeys = true }

fun serializeDownloadSpeeds(list: List<StoredDownloadSpeed>): String =
    downloadSpeedJson.encodeToString(
        ListSerializer(StoredDownloadSpeed.serializer()), list
    )

/** 解析持久化的下载测速结果；损坏返回空表（不崩、不显示假数据）。 */
fun parseDownloadSpeeds(text: String?): List<StoredDownloadSpeed> {
    if (text.isNullOrBlank()) return emptyList()
    return runCatching {
        downloadSpeedJson.decodeFromString(
            ListSerializer(StoredDownloadSpeed.serializer()), text
        )
    }.getOrDefault(emptyList())
        .filter { it.mbps > 0 && it.testedAtMs > 0 }
}

/**
 * 合并一条新结果：同配置+组+节点覆盖旧的；
 * 顺手清掉 30 天前的旧结果防无限增长。
 */
fun mergeDownloadSpeed(
    existing: List<StoredDownloadSpeed>,
    entry: StoredDownloadSpeed,
    nowMs: Long,
): List<StoredDownloadSpeed> {
    val cutoff = nowMs - 30L * 24 * 60 * 60 * 1000
    return existing.filter {
        it.testedAtMs >= cutoff &&
            !(it.profileUuid == entry.profileUuid && it.group == entry.group &&
                it.node == entry.node)
    } + entry
}

/**
 * 测速期间临时切节点的恢复守卫：无论成功/失败/取消，
 * ensureRestored 只真正恢复一次（mock 单测覆盖）。
 */
class SelectorRestoreGuard(
    private val original: String,
    private val restore: suspend (String) -> Unit,
) {
    private var restored = false
    var switched = false
        private set

    fun markSwitched() {
        switched = true
    }

    suspend fun ensureRestored() {
        if (restored || !switched) return
        restored = true
        restore(original)
    }
}

// ---------- 下载测速多源轮换（v4.6，修 Cloudflare 429） ----------

/**
 * 一个下载测速源。限量方式：静态大文件源发 Range 请求只要前 25MB，
 * 服务器不支持 Range 时读满 25MB 主动截断；Cloudflare 用 bytes 参数限量。
 */
data class DownloadTestSource(
    val name: String,
    val host: String,
    val url: String,
    /** true=用 Range 头限量（静态文件）；false=URL 自带限量参数。 */
    val useRange: Boolean,
)

/**
 * 测速源清单（按优先顺序）：
 * 1. CacheFly：CDN anycast、公开测速文件、支持 Range，全球就近；
 * 2. Hetzner：官方公开测速文件，带宽大；
 * 3. OVH：官方公开测速文件（proof.ovh.net）；
 * 4. Cloudflare：官方测速端点，但对节点出口 IP 限流 429（v4.5 真机
 *    全军覆没），只作最后兜底。
 * 前三个是不同运营商的静态大文件，单个限流/故障不影响其他源。
 */
val DOWNLOAD_TEST_SOURCES: List<DownloadTestSource> = listOf(
    DownloadTestSource(
        "CacheFly", "cachefly.cachefly.net",
        "https://cachefly.cachefly.net/100mb.test", useRange = true,
    ),
    DownloadTestSource(
        "Hetzner", "fsn1-speed.hetzner.com",
        "https://fsn1-speed.hetzner.com/100MB.bin", useRange = true,
    ),
    DownloadTestSource(
        "OVH", "proof.ovh.net",
        "https://proof.ovh.net/files/100Mb.dat", useRange = true,
    ),
    DownloadTestSource(
        "Cloudflare", "speed.cloudflare.com",
        "https://speed.cloudflare.com/__down?bytes=" + DOWNLOAD_TEST_MAX_BYTES,
        useRange = false,
    ),
)

/** 整组测速时相邻节点之间的间隔（毫秒），降对测速源的请求密度。 */
const val DOWNLOAD_TEST_NODE_GAP_MS = 800L
/** 同一节点换源重试前的间隔（毫秒）。 */
const val DOWNLOAD_TEST_SOURCE_GAP_MS = 400L

/**
 * 测速源轮换器（一轮整组/单节点测速共用一个）：
 * 某源失败（429/403/5xx/连不上）后记住坏源，本轮后续节点优先用
 * 没坏过的源，避免每个节点都先撞一遍 429；同一轮尽量同源，
 * 结果才可比（换源的结果界面标注源名）。
 */
class DownloadSourceRotator(
    private val sources: List<DownloadTestSource> = DOWNLOAD_TEST_SOURCES,
) {
    private val bad = mutableSetOf<String>()

    /** 当前尝试顺序：没坏过的源在前（保持清单顺序），坏源排最后兜底。 */
    fun ordered(): List<DownloadTestSource> =
        sources.filter { it.name !in bad } + sources.filter { it.name in bad }

    fun markBad(source: DownloadTestSource) {
        bad.add(source.name)
    }

    fun isBad(source: DownloadTestSource): Boolean = source.name in bad
}

/** 一次对某个源的尝试结果。 */
data class SourceAttempt<T>(
    /** 成功测出的值；null 表示这次没测出。 */
    val value: T?,
    /** 失败原因（大白话，含源名由调用方拼）。 */
    val failure: String?,
    /** true=源的问题（429/403/5xx/连不上），应换源并记坏源；
     *  false=节点本身的问题（太慢/链路不对），换源也没用，不轮换。 */
    val sourceFault: Boolean,
    /** true=致命问题（如本地端口需认证），直接停，不换源不测后续。 */
    val fatal: Boolean = false,
)

/** 一轮轮换的最终结果：成功值 + 实际用的源，或全部失败的逐源原因。 */
data class SourceRotationResult<T>(
    val value: T?,
    val source: DownloadTestSource?,
    /** 逐源失败原因（「源名：原因」），全部失败时给用户看。 */
    val failures: List<String>,
    val fatal: Boolean = false,
)

/**
 * 按轮换顺序逐源尝试：源故障自动换下一个源再测，不直接判节点失败；
 * 节点本身的问题（太慢等）不换源；全部源失败才返回失败并逐源说明。
 * attempt 抛 CancellationException 时直接上抛（取消不吞）。
 */
suspend fun <T> runWithSourceRotation(
    rotator: DownloadSourceRotator,
    gapMs: Long = DOWNLOAD_TEST_SOURCE_GAP_MS,
    delayFn: suspend (Long) -> Unit = { kotlinx.coroutines.delay(it) },
    attempt: suspend (DownloadTestSource) -> SourceAttempt<T>,
): SourceRotationResult<T> {
    val failures = mutableListOf<String>()
    val order = rotator.ordered()
    for ((index, source) in order.withIndex()) {
        if (index > 0 && gapMs > 0) delayFn(gapMs)
        val result = attempt(source)
        if (result.value != null) {
            return SourceRotationResult(result.value, source, failures)
        }
        failures.add("${source.name}：${result.failure ?: "没测出速度"}")
        if (result.fatal) {
            return SourceRotationResult(null, null, failures, fatal = true)
        }
        if (!result.sourceFault) {
            // 节点本身的问题：换源结果也一样，不浪费流量重试
            return SourceRotationResult(null, source, failures)
        }
        rotator.markBad(source)
    }
    return SourceRotationResult(null, null, failures)
}

/** 一次真实下载测速抓取的结果（纯 java.net，可用本地 mock 服务器单测）。 */
data class DownloadFetchOutcome(
    val mbps: Double?,
    val bytes: Long,
    val error: String?,
    /** true=源的问题（429/403/重定向/只返回极少字节/连不上），应换源重试。 */
    val sourceFault: Boolean = false,
    /** true=致命问题（本地端口需认证），不换源直接停。 */
    val fatal: Boolean = false,
    val httpCode: Int = 0,
    val contentLength: Long = -1,
)

/**
 * 从指定源真实下载一次测速文件：限量 25MB（Range 头或 URL 参数，
 * 服务器忽略 Range 时读满截断）、首字节后限时 5 秒、扣慢启动算 MB/s。
 *
 * v4.7 修真机「全部只下 25 B」：v4.6 把「下到了但太少」判成节点太慢、
 * 不换源，首个源只要返回极小响应体（或中途断流）整测就失败，
 * 每个节点都只显示那几十字节。改为：实际下载 <256KB 一律判源故障
 * 自动换下一个源；禁止静默跟随重定向（落到小页面会被误判太慢），
 * 3xx 直接判源故障并报状态码；失败信息带状态码与声明长度便于诊断。
 */
fun fetchDownloadTest(
    source: DownloadTestSource,
    proxy: Proxy?,
    proxyAuthHeader: String?,
    userAgent: String,
    isActive: () -> Boolean = { true },
): DownloadFetchOutcome {
    val conn = (URL(source.url)
        .openConnection(proxy ?: Proxy.NO_PROXY) as HttpURLConnection).apply {
        connectTimeout = 6_000
        readTimeout = 3_000
        instanceFollowRedirects = false
        setRequestProperty("User-Agent", userAgent)
        setRequestProperty("Accept", "*/*")
        setRequestProperty("Accept-Encoding", "identity")
        setRequestProperty("Cache-Control", "no-cache")
        if (source.useRange) {
            setRequestProperty(
                "Range",
                "bytes=0-" + (DOWNLOAD_TEST_MAX_BYTES - 1),
            )
        }
        if (proxyAuthHeader != null) {
            setRequestProperty("Proxy-Authorization", proxyAuthHeader)
        }
    }
    try {
        val code = conn.responseCode
        val contentLength = conn.contentLengthLong
        if (code == 407) {
            return DownloadFetchOutcome(
                null, 0, "本地代理端口需要认证，测速无法进行",
                fatal = true, httpCode = code, contentLength = contentLength,
            )
        }
        if (code !in 200..299) {
            return DownloadFetchOutcome(
                null, 0,
                when (code) {
                    429 -> "测速服务器返回 429（限流）"
                    403 -> "测速服务器返回 403（拒绝）"
                    in 300..399 -> "测速服务器返回 $code（重定向）"
                    else -> "测速服务器返回 $code"
                },
                sourceFault = true, httpCode = code,
                contentLength = contentLength,
            )
        }
        val samples = mutableListOf<SpeedSample>()
        var total = 0L
        var firstByteAt = 0L
        val deadline = System.currentTimeMillis() + 15_000
        conn.inputStream.use { input ->
            val buffer = ByteArray(64 * 1024)
            while (total < DOWNLOAD_TEST_MAX_BYTES) {
                if (!isActive()) {
                    throw kotlinx.coroutines.CancellationException()
                }
                val read = try {
                    input.read(buffer)
                } catch (e: SocketTimeoutException) {
                    if (firstByteAt == 0L) throw e
                    break
                }
                if (read < 0) break
                val now = System.currentTimeMillis()
                if (firstByteAt == 0L) firstByteAt = now
                total += read
                samples.add(SpeedSample(now - firstByteAt, total))
                if (now - firstByteAt >= DOWNLOAD_TEST_WINDOW_MS) break
                if (now > deadline) break
            }
        }
        val mbps = computeDownloadMbps(samples)
        return DownloadFetchOutcome(
            mbps, total,
            if (mbps == null) {
                when {
                    total == 0L -> "连不上测速服务器或节点不通"
                    total < DOWNLOAD_TEST_MIN_BYTES ->
                        "测速源只返回了 $total B（状态码 $code" +
                            (if (contentLength >= 0) {
                                "，声明长度 $contentLength B"
                            } else "") +
                            "），换源重试"
                    else -> "下载太慢，只下了 $total B，测不出可靠速度"
                }
            } else null,
            // 下到极少字节多半是源返回小页面/断流，换源试；
            // 下够量但算不出速度才是节点本身的问题，不换源
            sourceFault = mbps == null && total < DOWNLOAD_TEST_MIN_BYTES,
            httpCode = code, contentLength = contentLength,
        )
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        return DownloadFetchOutcome(
            null, 0,
            "连接测速服务器失败（${friendlyErrorMessage(e)}）",
            sourceFault = true,
        )
    } finally {
        conn.disconnect()
    }
}

/**
 * 把内部异常翻成大白话再给用户看，不把英文堆栈原样弹出去
 * （v4.5 真机弹了 Serializer for class ... is not found 英文长句）。
 */
fun friendlyErrorMessage(e: Throwable?): String {
    val raw = e?.message ?: return "网络不通"
    return when {
        raw.contains("Serializer for class") ||
            raw.contains("is not found") && raw.contains("serial", true) ->
            "内部保存出错，测速结果没记下（已在新版修复）"
        raw.contains("Unable to resolve host") -> "连不上服务器（域名解析失败）"
        raw.contains("timed out", true) || raw.contains("timeout", true) ->
            "连接超时"
        raw.contains("Connection refused") -> "连接被拒绝"
        // 含中文的本来就是大白话，原样用；纯英文技术句不直出
        raw.any { it.code in 0x4E00..0x9FFF } -> raw
        else -> "网络不通"
    }
}
