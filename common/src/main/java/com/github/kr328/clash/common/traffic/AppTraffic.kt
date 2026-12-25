package com.github.kr328.clash.common.traffic

import java.io.File
import java.util.Calendar
import java.util.TimeZone

/**
 * 应用流量记录（v4.3）：按本地时间整点分桶、按应用累计上下行字节，保留 7 天。
 *
 * 数据来源是核心连接列表的累计字节做差分，只统计真正走代理节点出去的
 * 流量（扣订阅的那部分）；直连放行与被拒绝的连接不记录。
 * 存储为 filesDir 下的 TSV 文件，服务进程写入、界面进程读取，
 * 覆盖安装不丢。未知应用用空包名表示，界面显示「未知应用」。
 */

const val APP_TRAFFIC_FILE_NAME = "app_traffic.tsv"
const val APP_TRAFFIC_KEEP_DAYS = 7

/** 本地时间整点桶的起始毫秒（如 20:37 -> 20:00）。 */
fun hourBucketStart(timeMs: Long, zone: TimeZone = TimeZone.getDefault()): Long {
    val cal = Calendar.getInstance(zone)
    cal.timeInMillis = timeMs
    cal.set(Calendar.MINUTE, 0)
    cal.set(Calendar.SECOND, 0)
    cal.set(Calendar.MILLISECOND, 0)
    return cal.timeInMillis
}

/** 本地时间某天 00:00 的毫秒。 */
fun dayStart(timeMs: Long, zone: TimeZone = TimeZone.getDefault()): Long {
    val cal = Calendar.getInstance(zone)
    cal.timeInMillis = timeMs
    cal.set(Calendar.HOUR_OF_DAY, 0)
    cal.set(Calendar.MINUTE, 0)
    cal.set(Calendar.SECOND, 0)
    cal.set(Calendar.MILLISECOND, 0)
    return cal.timeInMillis
}

/**
 * 保留窗口起点：今天往前数第 7 天的 00:00（含今天共 7 个自然日）。
 * 早于此的小时桶清理掉。
 */
fun trafficKeepFrom(nowMs: Long, zone: TimeZone = TimeZone.getDefault()): Long {
    val cal = Calendar.getInstance(zone)
    cal.timeInMillis = dayStart(nowMs, zone)
    cal.add(Calendar.DAY_OF_YEAR, -(APP_TRAFFIC_KEEP_DAYS - 1))
    return cal.timeInMillis
}

data class AppTrafficEntry(
    val hourStartMs: Long,
    /** 包名；空字符串 = 未知应用。 */
    val packageName: String,
    val upload: Long,
    val download: Long,
) {
    val total: Long get() = upload + download
}

/** 一次采样里的一条连接（累计字节）。 */
data class ConnSample(
    val id: String,
    /** 包名；空字符串 = 未知应用。 */
    val packageName: String,
    val uploadTotal: Long,
    val downloadTotal: Long,
    /** 是否真正走代理节点出去；直连/拒绝为 false，不计入记录。 */
    val proxied: Boolean = true,
    /** 连接创建时间毫秒（核心 start 字段）；0=未知，速度计算防尖峰用。 */
    val startMs: Long = 0,
)

/**
 * 按出口链路判定是否走代理：链路里出现 DIRECT 是直连放行，
 * REJECT/REJECT-DROP 是被拒绝，都不算代理流量；
 * 链路为空（判定不了）也不计，避免把直连误记成代理流量。
 */
fun isProxiedChain(chains: List<String>): Boolean {
    if (chains.isEmpty()) return false
    return chains.none {
        it.equals("DIRECT", true) ||
            it.equals("REJECT", true) ||
            it.equals("REJECT-DROP", true)
    }
}

/**
 * 连接累计字节差分器：每次采样与上次比对，增量归到采样时刻所在小时。
 * 首次见到的连接按其累计总量计入（短连接多在两次采样间生灭，
 * 只计增量会整条漏掉；采样随服务启动，存量连接很少）。
 * 计数器回退（同 id 复用/重置）时按当前总量计，不产生负数。
 * 连接关闭后在下一次采样前产生的尾部字节无法观测，是已知误差。
 */
class ConnectionDiffer {
    private data class Seen(val upload: Long, val download: Long)

    private val seen = HashMap<String, Seen>()

    /** 返回本次采样产生的增量条目（已按小时+应用合并，零增量不产生条目）。 */
    fun sample(
        connections: List<ConnSample>,
        nowMs: Long,
        zone: TimeZone = TimeZone.getDefault(),
    ): List<AppTrafficEntry> {
        val hour = hourBucketStart(nowMs, zone)
        val merged = LinkedHashMap<String, LongArray>()
        val currentIds = HashSet<String>(connections.size)
        for (conn in connections) {
            if (conn.id.isEmpty()) continue
            currentIds.add(conn.id)
            val prev = seen[conn.id]
            val upDelta = when {
                prev == null -> conn.uploadTotal
                conn.uploadTotal >= prev.upload -> conn.uploadTotal - prev.upload
                else -> conn.uploadTotal
            }.coerceAtLeast(0)
            val downDelta = when {
                prev == null -> conn.downloadTotal
                conn.downloadTotal >= prev.download -> conn.downloadTotal - prev.download
                else -> conn.downloadTotal
            }.coerceAtLeast(0)
            seen[conn.id] = Seen(conn.uploadTotal, conn.downloadTotal)
            // 只记走代理节点的流量：直连/拒绝的增量不入账（基线照常更新）
            if (!conn.proxied) continue
            if (upDelta == 0L && downDelta == 0L) continue
            val acc = merged.getOrPut(conn.packageName) { longArrayOf(0, 0) }
            acc[0] += upDelta
            acc[1] += downDelta
        }
        // 已消失的连接移出基线，避免无限增长；其尾部增量不可观测。
        seen.keys.retainAll(currentIds)
        return merged.map { (pkg, acc) -> AppTrafficEntry(hour, pkg, acc[0], acc[1]) }
    }

    fun reset() = seen.clear()
}

/**
 * 小时桶存储：内存里是 (小时 -> 包名 -> [上传, 下载])，
 * 落盘为 TSV（小时毫秒 \t 包名 \t 上传 \t 下载），原子写（临时文件+改名）。
 */
class AppTrafficStore(private val file: File) {
    private val data = sortedMapOf<Long, MutableMap<String, LongArray>>()

    @Synchronized
    fun load() {
        data.clear()
        if (!file.exists()) return
        runCatching {
            file.forEachLine { line ->
                val parts = line.split('\t')
                if (parts.size != 4) return@forEachLine
                val hour = parts[0].toLongOrNull() ?: return@forEachLine
                val up = parts[2].toLongOrNull() ?: return@forEachLine
                val down = parts[3].toLongOrNull() ?: return@forEachLine
                if (up < 0 || down < 0 || (up == 0L && down == 0L)) return@forEachLine
                val acc = data.getOrPut(hour) { mutableMapOf() }
                    .getOrPut(parts[1]) { longArrayOf(0, 0) }
                acc[0] += up
                acc[1] += down
            }
        }
    }

    @Synchronized
    fun add(entries: List<AppTrafficEntry>) {
        for (e in entries) {
            if (e.upload == 0L && e.download == 0L) continue
            val acc = data.getOrPut(e.hourStartMs) { mutableMapOf() }
                .getOrPut(e.packageName) { longArrayOf(0, 0) }
            acc[0] += e.upload.coerceAtLeast(0)
            acc[1] += e.download.coerceAtLeast(0)
        }
    }

    /** 清理保留窗口外的小时桶，返回删掉的桶数。 */
    @Synchronized
    fun prune(nowMs: Long, zone: TimeZone = TimeZone.getDefault()): Int {
        val from = trafficKeepFrom(nowMs, zone)
        val expired = data.keys.filter { it < from }
        expired.forEach { data.remove(it) }
        return expired.size
    }

    /** 原子落盘：写临时文件后改名，进程被杀不会留下半截文件。 */
    @Synchronized
    fun save() {
        val dir = file.parentFile ?: return
        dir.mkdirs()
        val tmp = File(dir, file.name + ".tmp")
        tmp.bufferedWriter().use { writer ->
            for ((hour, apps) in data) {
                for ((pkg, acc) in apps) {
                    if (acc[0] == 0L && acc[1] == 0L) continue
                    writer.write("$hour\t$pkg\t${acc[0]}\t${acc[1]}\n")
                }
            }
        }
        if (!tmp.renameTo(file)) {
            // 个别文件系统改名不覆盖已有文件时退回直接写
            tmp.copyTo(file, overwrite = true)
            tmp.delete()
        }
    }

    @Synchronized
    fun entries(): List<AppTrafficEntry> =
        data.flatMap { (hour, apps) ->
            apps.map { (pkg, acc) -> AppTrafficEntry(hour, pkg, acc[0], acc[1]) }
        }

    /** 某小时各应用记录，按总用量降序。 */
    fun hourEntries(hourStartMs: Long): List<AppTrafficEntry> =
        entries().filter { it.hourStartMs == hourStartMs }
            .sortedByDescending { it.total }

    /** 某天（00:00 起 24 小时）各应用汇总，按总用量降序。 */
    fun dayAppTotals(dayStartMs: Long): List<AppTrafficEntry> {
        val merged = LinkedHashMap<String, LongArray>()
        for (e in entries()) {
            if (e.hourStartMs < dayStartMs || e.hourStartMs >= dayStartMs + DAY_MS) continue
            val acc = merged.getOrPut(e.packageName) { longArrayOf(0, 0) }
            acc[0] += e.upload
            acc[1] += e.download
        }
        return merged.map { (pkg, acc) -> AppTrafficEntry(dayStartMs, pkg, acc[0], acc[1]) }
            .sortedByDescending { it.total }
    }

    /** 某天每小时总上下行：小时起始 -> (上传, 下载)，无记录的小时不在表里。 */
    fun dayHourTotals(dayStartMs: Long): Map<Long, Pair<Long, Long>> {
        val result = sortedMapOf<Long, LongArray>()
        for (e in entries()) {
            if (e.hourStartMs < dayStartMs || e.hourStartMs >= dayStartMs + DAY_MS) continue
            val acc = result.getOrPut(e.hourStartMs) { longArrayOf(0, 0) }
            acc[0] += e.upload
            acc[1] += e.download
        }
        return result.mapValues { it.value[0] to it.value[1] }
    }

    companion object {
        const val DAY_MS = 24L * 60 * 60 * 1000
    }
}

/**
 * 代理流量实时速度/累计（v4.4 首页上传/下载组件与通知栏）：
 * 与流量记录同一口径——只算走代理节点的连接（isProxiedChain），
 * 直连/拒绝不计。复用 ConnectionDiffer 做连接累计字节差分：
 * 首次采样把现有代理连接的累计量作为本次运行累计起点、速度记 0
 * （避免把存量当成一秒速度）；之后每次采样增量除以间隔得速度。
 * 已知误差与流量记录一致：连接在两次采样之间关闭时尾部字节不可
 * 观测（界面 1 秒、通知 1 秒采样，误差很小）；App 中途打开时，
 * 打开前已关闭的连接不在累计内。
 */
class ProxyTrafficTracker {
    data class Snapshot(
        val uploadSpeed: Long,
        val downloadSpeed: Long,
        val uploadTotal: Long,
        val downloadTotal: Long,
    )

    private data class Seen(val upload: Long, val download: Long)

    private val seen = HashMap<String, Seen>()
    private var lastSampleAt = 0L
    private var uploadTotal = 0L
    private var downloadTotal = 0L
    private var uploadSpeed = 0L
    private var downloadSpeed = 0L

    fun sample(connections: List<ConnSample>, nowMs: Long): Snapshot {
        val first = lastSampleAt == 0L
        var upDelta = 0L
        var downDelta = 0L
        val currentIds = HashSet<String>(connections.size)
        for (conn in connections) {
            if (conn.id.isEmpty()) continue
            currentIds.add(conn.id)
            val prev = seen[conn.id]
            seen[conn.id] = Seen(conn.uploadTotal, conn.downloadTotal)
            if (!conn.proxied) continue
            if (prev != null) {
                // 已见连接：增量同时计入累计与速度（计数回退按当前值）
                val up = if (conn.uploadTotal >= prev.upload) {
                    conn.uploadTotal - prev.upload
                } else conn.uploadTotal
                val down = if (conn.downloadTotal >= prev.download) {
                    conn.downloadTotal - prev.download
                } else conn.downloadTotal
                uploadTotal += up
                downloadTotal += down
                upDelta += up
                downDelta += down
            } else {
                // 新连接：累计量计入本次累计；速度只计上次采样后
                // 新建连接的字节（其流量确实发生在本间隔内），
                // 更早就存在却首次见到的只作基线，避免速度尖峰
                uploadTotal += conn.uploadTotal
                downloadTotal += conn.downloadTotal
                if (!first && conn.startMs > lastSampleAt) {
                    upDelta += conn.uploadTotal
                    downDelta += conn.downloadTotal
                }
            }
        }
        seen.keys.retainAll(currentIds)
        val elapsedMs = nowMs - lastSampleAt
        lastSampleAt = nowMs
        if (first || elapsedMs <= 0) {
            uploadSpeed = 0
            downloadSpeed = 0
        } else {
            // 差分除以实际间隔归一化到每秒（轮询抖动不影响），
            // 再做一阶平滑压尖峰；单位 B/s
            val rawUp = upDelta * 1000 / elapsedMs
            val rawDown = downDelta * 1000 / elapsedMs
            uploadSpeed = if (uploadSpeed == 0L) rawUp else (uploadSpeed + rawUp) / 2
            downloadSpeed = if (downloadSpeed == 0L) rawDown else (downloadSpeed + rawDown) / 2
        }
        return Snapshot(uploadSpeed, downloadSpeed, uploadTotal, downloadTotal)
    }

    fun reset() {
        seen.clear()
        lastSampleAt = 0L
        uploadTotal = 0L
        downloadTotal = 0L
        uploadSpeed = 0L
        downloadSpeed = 0L
    }
}

/** 字节数大白话格式（通知栏用）：B/KB/MB/GB。 */
fun formatTrafficBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val units = listOf("KB", "MB", "GB", "TB")
    var v = bytes.toDouble()
    var i = -1
    while (v >= 1024 && i < units.lastIndex) {
        v /= 1024
        i++
    }
    return String.format(java.util.Locale.CHINA, "%.1f %s", v, units[i])
}
