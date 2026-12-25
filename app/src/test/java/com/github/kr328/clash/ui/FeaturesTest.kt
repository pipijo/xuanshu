package com.github.kr328.clash.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import com.github.kr328.clash.common.traffic.ConnSample
import com.github.kr328.clash.common.traffic.ProxyTrafficTracker
import com.github.kr328.clash.common.traffic.isProxiedChain

/** v4.4：字体缩放、提醒判定/防重复、选最快、备份序列化往返与损坏校验。 */
class FeaturesTest {

    // ---------- 字体大小 ----------

    @Test
    fun fontScaleClampedAndSnapped() {
        assertEquals(1.0f, clampFontScale(1.0f), 0.001f)
        assertEquals(0.85f, clampFontScale(0.5f), 0.001f)
        assertEquals(1.30f, clampFontScale(2.0f), 0.001f)
        assertEquals(1.15f, clampFontScale(1.13f), 0.001f)
        assertEquals(100, fontScalePercent(1.0f))
        assertEquals(85, fontScalePercent(0.2f))
        assertEquals(130, fontScalePercent(1.5f))
    }

    // ---------- 提醒判定 ----------

    private fun info(
        remainingGb: Long,
        totalGb: Long,
        expireSec: Long = 0,
    ): SubscriptionInfo {
        val gb = 1024L * 1024 * 1024
        return SubscriptionInfo(
            upload = 0,
            download = (totalGb - remainingGb) * gb,
            total = totalGb * gb,
            expireSec = expireSec,
            fetchedAt = 0,
        )
    }

    @Test
    fun reminderLowTrafficByGbAndPercent() {
        val settings = ReminderSettings(true, lowTrafficGb = 10, lowTrafficPercent = 10, expireDays = 3)
        // 剩 5GB（低于 10GB）触发
        assertTrue(
            ReminderKind.LowTraffic in evaluateReminders(info(5, 100), settings)
        )
        // 剩 15GB 但占总量 5%（低于 10%）触发
        assertTrue(
            ReminderKind.LowTraffic in evaluateReminders(info(15, 300), settings)
        )
        // 剩 50GB / 50% 不触发
        assertTrue(evaluateReminders(info(50, 100), settings).isEmpty())
        // 阈值都关掉不触发
        val off = settings.copy(lowTrafficGb = 0, lowTrafficPercent = 0)
        assertTrue(evaluateReminders(info(1, 100), off).isEmpty())
    }

    @Test
    fun reminderExpiringAndNoFalseAlarm() {
        val now = 1_700_000_000_000L
        val settings = ReminderSettings(true, 0, 0, expireDays = 3)
        // 2 天后到期触发
        val soon = info(50, 100, expireSec = now / 1000 + 2 * 86_400)
        assertTrue(ReminderKind.Expiring in evaluateReminders(soon, settings, now))
        // 已到期也触发
        val expired = info(50, 100, expireSec = now / 1000 - 86_400)
        assertTrue(ReminderKind.Expiring in evaluateReminders(expired, settings, now))
        // 30 天后到期不触发
        val far = info(50, 100, expireSec = now / 1000 + 30 * 86_400)
        assertTrue(evaluateReminders(far, settings, now).isEmpty())
        // 无限期限不误报
        assertTrue(evaluateReminders(info(50, 100, expireSec = 0), settings, now).isEmpty())
        // 无流量信息不误报；提醒关掉不报
        assertTrue(evaluateReminders(null, settings, now).isEmpty())
        assertTrue(evaluateReminders(soon, settings.copy(enabled = false), now).isEmpty())
    }

    @Test
    fun reminderDedupSameDaySameThreshold() {
        val settings = ReminderSettings(true, 10, 10, 3)
        val day1 = 1_700_000_000_000L
        val key = reminderDedupKey("uuid-1", ReminderKind.LowTraffic, settings, day1)
        assertTrue(shouldSendReminder(emptySet(), key))
        assertFalse(shouldSendReminder(setOf(key), key))
        // 第二天键不同，可以再提醒
        val keyNextDay = reminderDedupKey(
            "uuid-1", ReminderKind.LowTraffic, settings, day1 + 86_400_000L
        )
        assertTrue(shouldSendReminder(setOf(key), keyNextDay))
        // 阈值改了键不同，可以按新阈值再提醒
        val keyNewThreshold = reminderDedupKey(
            "uuid-1", ReminderKind.LowTraffic, settings.copy(lowTrafficGb = 5), day1
        )
        assertTrue(shouldSendReminder(setOf(key), keyNewThreshold))
        // 不同配置互不影响
        val keyOther = reminderDedupKey("uuid-2", ReminderKind.LowTraffic, settings, day1)
        assertTrue(shouldSendReminder(setOf(key), keyOther))
    }

    // ---------- 选最快 ----------

    @Test
    fun pickFastestSkipsTimeoutDirectAndGroups() {
        val nodes = listOf(
            NodeDelay("慢节点", "ss", 300, false),
            NodeDelay("快节点", "ss", 80, false),
            NodeDelay("超时节点", "ss", 0, false),
            NodeDelay("DIRECT", "direct", 1, false),
            NodeDelay("子组", "select", 10, true),
            NodeDelay("REJECT", "reject", 1, false),
        )
        assertEquals("快节点", pickFastestNode(nodes)?.name)
        assertNull(pickFastestNode(listOf(NodeDelay("超时", "ss", 0, false))))
        assertNull(pickFastestNode(emptyList()))
    }

    @Test
    fun selectorGroupDetection() {
        assertTrue(isSelectorGroup("select"))
        assertTrue(isSelectorGroup("Selector"))
        assertFalse(isSelectorGroup("url-test"))
        assertFalse(isSelectorGroup("fallback"))
        assertFalse(isSelectorGroup("load-balance"))
    }

    // ---------- 备份往返与校验 ----------

    private fun sampleBackup(): BackupData = BackupData(
        app = BACKUP_APP_MARKER,
        version = BACKUP_VERSION,
        exportedAt = 1_700_000_000_000L,
        profiles = listOf(
            BackupProfile(
                name = "订阅A",
                type = "Url",
                source = "https://example.com/sub?token=abc",
                content = "mixed-port: 7890\nproxies: []\n",
                icon = "默认",
                remoteUrl = "https://example.com/sub?token=abc",
                subDownload = 1024,
                subTotal = 10240,
                hasSubInfo = true,
            ),
            BackupProfile(
                name = "本地B",
                type = "File",
                content = "mixed-port: 7891\n",
            ),
        ),
        activeProfileIndex = 0,
        settings = BackupSettings(
            dashOrder = listOf("profile", "remaining", "upload"),
            dashItems = listOf(BackupDashItem("profile", true, 2, 216, 1f)),
            fontScale = 1.15f,
            darkMode = "ForceDark",
            perAppEnabled = true,
            perAppMode = "Whitelist",
            perAppPackages = listOf("com.example.app"),
            reminderLowGb = 5,
        ),
        traffic = listOf(
            BackupTrafficEntry(1_700_000_000_000L, "com.example.app", 100, 200),
        ),
    )

    @Test
    fun backupRoundTrip() {
        val original = sampleBackup()
        val parsed = parseBackup(serializeBackup(original))
        assertEquals(original, parsed)
        assertEquals("订阅A", parsed.profiles[parsed.activeProfileIndex].name)
        assertTrue(backupSummary(parsed).contains("配置 2 个"))
    }

    @Test
    fun backupCorruptionRejected() {
        listOf(
            "not json at all",
            "{}",
            """{"app":"other","version":1}""",
            serializeBackup(sampleBackup().copy(version = 99)),
            serializeBackup(
                sampleBackup().copy(
                    profiles = listOf(BackupProfile(name = "空", type = "File", content = ""))
                )
            ),
            serializeBackup(sampleBackup().copy(activeProfileIndex = 5)),
            serializeBackup(
                sampleBackup().copy(
                    traffic = listOf(BackupTrafficEntry(0, "com.x", -1, 0))
                )
            ),
        ).forEach { text ->
            try {
                parseBackup(text)
                fail("损坏备份应被拒绝：$text")
            } catch (e: IllegalArgumentException) {
                assertTrue(e.message!!.isNotBlank())
            }
        }
    }

    // ---------- 首页框高度随字体（v4.4 定版） ----------

    @Test
    fun dashHeightScalesWithFont() {
        assertEquals(152, scaledDashHeight(152, 1.0f))
        assertEquals(129, scaledDashHeight(152, 0.85f))
        assertEquals(198, scaledDashHeight(152, 1.30f))
        // 下限防内容挤没
        assertEquals(61, scaledDashHeight(72, 0.85f))
        assertTrue(scaledDashHeight(60, 0.85f) >= 56)
        // 拖高增量换算回基准：字体 130% 时手指拖 13dp = 基准 +10dp
        assertEquals(10, dashHeightBaseDelta(13, 1.30f))
        assertEquals(10, dashHeightBaseDelta(10, 1.0f))
    }

    // ---------- 代理流量速度/累计（只算走节点） ----------

    @Test
    fun proxyTrafficTrackerCountsOnlyProxied() {
        val tracker = ProxyTrafficTracker()
        fun conn(id: String, up: Long, down: Long, chains: List<String>) =
            ConnSample(id, "com.x", up, down, isProxiedChain(chains))
        // 首次采样：现有代理连接累计作起点，速度 0；直连/拒绝不计
        val first = tracker.sample(
            listOf(
                conn("a", 1000, 2000, listOf("节点1", "组")),
                conn("b", 5000, 9000, listOf("DIRECT")),
                conn("c", 700, 700, listOf("REJECT")),
            ),
            nowMs = 10_000,
        )
        assertEquals(0L, first.uploadSpeed)
        assertEquals(1000L, first.uploadTotal)
        assertEquals(2000L, first.downloadTotal)
        // 1 秒后：代理连接涨 500/1500，直连涨很多也不计
        val second = tracker.sample(
            listOf(
                conn("a", 1500, 3500, listOf("节点1", "组")),
                conn("b", 99999, 99999, listOf("DIRECT")),
            ),
            nowMs = 11_000,
        )
        assertEquals(500L, second.uploadSpeed)
        assertEquals(1500L, second.downloadSpeed)
        assertEquals(1500L, second.uploadTotal)
        assertEquals(3500L, second.downloadTotal)
        // 2 秒间隔速度按时间摊：涨 1000/0 -> 500/s
        val third = tracker.sample(
            listOf(conn("a", 2500, 3500, listOf("节点1"))),
            nowMs = 13_000,
        )
        assertEquals(500L, third.uploadSpeed)
        assertEquals(750L, third.downloadSpeed) // 平滑：(1500+0)/2
        assertEquals(2500L, third.uploadTotal)
        // 新连接防尖峰：早就存在却首次见到的连接只进累计、不进速度
        val fourth = tracker.sample(
            listOf(
                conn("a", 2500, 3500, listOf("节点1")),
                ConnSample("old", "com.x", 1_000_000, 1_000_000, true, startMs = 1_000),
            ),
            nowMs = 14_000,
        )
        assertEquals(250L, fourth.uploadSpeed) // 平滑：(500+0)/2
        assertEquals(1_002_500L, fourth.uploadTotal)
        // 本间隔内新建的连接字节计入速度
        val fifth = tracker.sample(
            listOf(
                conn("a", 2500, 3500, listOf("节点1")),
                ConnSample("old", "com.x", 1_000_000, 1_000_000, true, startMs = 1_000),
                ConnSample("new", "com.x", 750, 0, true, startMs = 14_500),
            ),
            nowMs = 15_000,
        )
        assertEquals(500L, fifth.uploadSpeed) // 原始 750，平滑 (250+750)/2
    }

    @Test
    fun trafficBytesUnpackDividesBy100() {
        // 原生 down_scale_traffic：5 MiB/s -> data=500, type=2（先乘100）
        val fiveMiB = 5L * 1024 * 1024
        val half = (2L shl 30) or 500L
        val packed = (half shl 32) or half
        assertEquals(fiveMiB, trafficBytes(packed, upload = true))
        assertEquals(fiveMiB, trafficBytes(packed, upload = false))
        // 500 B/s 不缩放
        assertEquals(500L, trafficBytes(500L, upload = false))
        // 回归：通知栏累计 167.31 MiB 量级（data=16731,type=2）
        // 不得解出首页旧版的 16.4 GB
        val regression = trafficBytes((2L shl 30) or 16731L, upload = false)
        assertTrue(regression in 160L * 1024 * 1024..180L * 1024 * 1024)
        // 1.5 MiB -> data=150 type=2
        assertEquals(
            3L * 1024 * 512,
            trafficBytes((2L shl 30) or 150L, upload = false),
        )
    }

    @Test
    fun proxySpeedKnownValue5MiBPerSec() {
        // 已知数值：下载连接 1 秒涨 5 MiB，速度必须就是 5 MiB/s，不放大
        val tracker = ProxyTrafficTracker()
        val mib = 1024L * 1024
        tracker.sample(
            listOf(ConnSample("d", "com.x", 0, 0, true, startMs = 500)),
            nowMs = 1_000,
        )
        val s1 = tracker.sample(
            listOf(ConnSample("d", "com.x", 0, 5 * mib, true, startMs = 500)),
            nowMs = 2_000,
        )
        assertEquals(5 * mib, s1.downloadSpeed)
        val s2 = tracker.sample(
            listOf(ConnSample("d", "com.x", 0, 10 * mib, true, startMs = 500)),
            nowMs = 3_000,
        )
        assertEquals(5 * mib, s2.downloadSpeed)
        assertEquals(10 * mib, s2.downloadTotal)
    }

    @Test
    fun logBufferKeepsLatest1000() {
        val buffer = mutableListOf<Int>()
        repeat(1200) { appendLogCapped(buffer, it) }
        assertEquals(1000, buffer.size)
        assertEquals(200, buffer.first())
        assertEquals(1199, buffer.last())
        // 清空后重新收集正常（手动清除语义）
        buffer.clear()
        appendLogCapped(buffer, 1)
        assertEquals(listOf(1), buffer)
    }
}

// ---------- 节点真实下载测速（v4.5） ----------

class DownloadSpeedTest {

    @Test
    fun computeSpeedExcludesWarmup() {
        // 前 500ms 只下 0.5MB（爬坡），之后 4.5 秒下 45MB => 约 10MB/s
        val mb = 1024L * 1024
        val samples = listOf(
            SpeedSample(100, mb / 10),
            SpeedSample(500, mb / 2),
            SpeedSample(3000, mb / 2 + 25 * mb),
            SpeedSample(5000, mb / 2 + 45 * mb),
        )
        val mbps = computeDownloadMbps(samples)!!
        assertEquals(10.0, mbps, 0.01)
    }

    @Test
    fun computeSpeedCappedAtMaxBytes() {
        // 限量截断：2 秒下满 25MB 提前停，速度按实际字节/时间算
        val mb = 1024L * 1024
        val samples = listOf(
            SpeedSample(500, 5 * mb),
            SpeedSample(2000, 25 * mb),
        )
        val mbps = computeDownloadMbps(samples)!!
        assertEquals(20.0 / 1.5, mbps, 0.01)
    }

    @Test
    fun computeSpeedTooLittleDataReturnsNull() {
        // 只下 100KB：测不出可靠速度，不显示假 0
        assertNull(
            computeDownloadMbps(
                listOf(SpeedSample(1000, 50 * 1024), SpeedSample(5000, 100 * 1024))
            )
        )
        assertNull(computeDownloadMbps(emptyList()))
        assertNull(computeDownloadMbps(listOf(SpeedSample(5000, 10 * 1024 * 1024))))
    }

    @Test
    fun staleAfterOneDay() {
        val now = 10L * 24 * 60 * 60 * 1000
        val fresh = DownloadSpeedResult(5.0, now - 60_000, 1000)
        val stale = DownloadSpeedResult(5.0, now - DOWNLOAD_RESULT_STALE_MS - 1, 1000)
        assertFalse(isDownloadResultStale(fresh, now))
        assertTrue(isDownloadResultStale(stale, now))
    }

    @Test
    fun pickFastestDownloadIgnoresStale() {
        val now = 10L * 24 * 60 * 60 * 1000
        val results = mapOf(
            "慢但新" to DownloadSpeedResult(3.0, now - 1000, 1000),
            "快但旧" to DownloadSpeedResult(30.0, now - DOWNLOAD_RESULT_STALE_MS - 1, 1000),
            "快且新" to DownloadSpeedResult(8.0, now - 1000, 1000),
        )
        assertEquals("快且新", pickFastestDownload(results, now)?.first)
        assertNull(pickFastestDownload(emptyMap(), now))
        assertNull(
            pickFastestDownload(
                mapOf("旧" to DownloadSpeedResult(9.0, 0, 1000)), now
            )
        )
    }

    @Test
    fun testableNodeAndTrafficEstimate() {
        assertTrue(isDownloadTestableNode("香港01", false))
        assertFalse(isDownloadTestableNode("DIRECT", false))
        assertFalse(isDownloadTestableNode("REJECT", false))
        assertFalse(isDownloadTestableNode("子组", true))
        assertEquals(25, estimateDownloadTestTrafficMb(1))
        assertEquals(250, estimateDownloadTestTrafficMb(10))
        assertEquals(0, estimateDownloadTestTrafficMb(0))
    }

    @Test
    fun persistenceRoundTripAndMerge() {
        val now = System.currentTimeMillis()
        val a = StoredDownloadSpeed("uuid1", "组A", "节点1", 5.5, now, 1000)
        val b = StoredDownloadSpeed("uuid1", "组A", "节点2", 8.0, now, 2000)
        val parsed = parseDownloadSpeeds(serializeDownloadSpeeds(listOf(a, b)))
        assertEquals(listOf(a, b), parsed)
        // 损坏数据返回空表不崩
        assertTrue(parseDownloadSpeeds("{broken").isEmpty())
        assertTrue(parseDownloadSpeeds(null).isEmpty())
        // 同配置+组+节点覆盖旧结果，30 天前旧结果被清
        val old = StoredDownloadSpeed(
            "uuid1", "组A", "节点1", 1.0, now - 40L * 24 * 60 * 60 * 1000, 100
        )
        val merged = mergeDownloadSpeed(listOf(old, b), a, now)
        assertEquals(setOf(a, b), merged.toSet())
    }

    @Test
    fun restoreGuardRestoresOnceOnlyAfterSwitch() {
        val restored = mutableListOf<String>()
        val guard = SelectorRestoreGuard("原节点") { restored.add(it) }
        kotlinx.coroutines.runBlocking {
            // 没切换过不恢复
            guard.ensureRestored()
            assertTrue(restored.isEmpty())
            // 切换后恢复一次，重复调用不重复恢复（失败/取消路径都走这里）
            guard.markSwitched()
            guard.ensureRestored()
            guard.ensureRestored()
            assertEquals(listOf("原节点"), restored)
        }
    }
}

// ---------- 下载测速多源轮换 + 序列化修复（v4.6） ----------

class DownloadSourceRotationTest {

    private fun src(name: String) =
        DownloadTestSource(name, "$name.example", "https://$name.example/f", true)

    @Test
    fun rotationOrderAndBadSourceMemory() {
        val rotator = DownloadSourceRotator(listOf(src("A"), src("B"), src("C")))
        assertEquals(listOf("A", "B", "C"), rotator.ordered().map { it.name })
        rotator.markBad(src("A"))
        // 坏源排最后兜底，后续节点优先用没坏过的源
        assertEquals(listOf("B", "C", "A"), rotator.ordered().map { it.name })
        assertTrue(rotator.isBad(src("A")))
        assertFalse(rotator.isBad(src("B")))
    }

    @Test
    fun source429RotatesToNextSource() {
        val rotator = DownloadSourceRotator(listOf(src("A"), src("B"), src("C")))
        val tried = mutableListOf<String>()
        val result = kotlinx.coroutines.runBlocking {
            runWithSourceRotation(rotator, gapMs = 0) { source ->
                tried.add(source.name)
                if (source.name == "A") {
                    SourceAttempt(null, "测速服务器返回 429（限流）", sourceFault = true)
                } else {
                    SourceAttempt(9.5, null, sourceFault = false)
                }
            }
        }
        assertEquals(listOf("A", "B"), tried)
        assertEquals(9.5, result.value!!, 0.001)
        assertEquals("B", result.source?.name)
        assertEquals(listOf("A：测速服务器返回 429（限流）"), result.failures)
        // A 已记坏源，下一轮（下一个节点）直接从 B 开始，不再先撞 429
        assertEquals(listOf("B", "C", "A"), rotator.ordered().map { it.name })
    }

    @Test
    fun nodeFaultDoesNotRotate() {
        val rotator = DownloadSourceRotator(listOf(src("A"), src("B")))
        var attempts = 0
        val result = kotlinx.coroutines.runBlocking {
            runWithSourceRotation(rotator, gapMs = 0) {
                attempts++
                // 太慢是节点问题，换源没用、不浪费流量
                SourceAttempt(null, "下载太慢", sourceFault = false)
            }
        }
        assertEquals(1, attempts)
        assertNull(result.value)
        assertFalse(rotator.isBad(src("A")))
    }

    @Test
    fun allSourcesFailReportsEach() {
        val rotator = DownloadSourceRotator(listOf(src("A"), src("B"), src("C")))
        val result = kotlinx.coroutines.runBlocking {
            runWithSourceRotation(rotator, gapMs = 0) { source ->
                SourceAttempt(
                    null, "测速服务器返回 429（限流）", sourceFault = true
                )
            }
        }
        assertNull(result.value)
        assertNull(result.source)
        assertEquals(3, result.failures.size)
        assertTrue(result.failures[0].startsWith("A："))
        assertTrue(result.failures[2].startsWith("C："))
    }

    @Test
    fun fatalStopsRotation() {
        val rotator = DownloadSourceRotator(listOf(src("A"), src("B")))
        var attempts = 0
        val result = kotlinx.coroutines.runBlocking {
            runWithSourceRotation(rotator, gapMs = 0) {
                attempts++
                SourceAttempt(
                    null, "本地代理端口需要认证", sourceFault = false, fatal = true
                )
            }
        }
        assertEquals(1, attempts)
        assertTrue(result.fatal)
    }

    @Test
    fun defaultSourcesCoverFourProviders() {
        assertEquals(
            listOf("CacheFly", "Hetzner", "OVH", "Cloudflare"),
            DOWNLOAD_TEST_SOURCES.map { it.name },
        )
        // 静态大文件源用 Range 限量，Cloudflare 用 URL 参数限量
        assertTrue(DOWNLOAD_TEST_SOURCES.dropLast(1).all { it.useRange })
        assertFalse(DOWNLOAD_TEST_SOURCES.last().useRange)
    }

    @Test
    fun explicitSerializerRoundTripWithSourceAndOldJson() {
        val now = System.currentTimeMillis()
        val entry = StoredDownloadSpeed("uuid1", "组A", "节点1", 5.5, now, 1000, "Hetzner")
        val parsed = parseDownloadSpeeds(serializeDownloadSpeeds(listOf(entry)))
        assertEquals(listOf(entry), parsed)
        assertEquals("Hetzner", parsed[0].toResult().source)
        // v4.5 旧 JSON 没有 source 字段，仍能解析（默认空）
        val oldJson = """[{"profileUuid":"u","group":"g","node":"n",""" +
            """"mbps":3.0,"testedAtMs":$now,"bytes":500}]"""
        val old = parseDownloadSpeeds(oldJson)
        assertEquals(1, old.size)
        assertEquals("", old[0].source)
        // 备份显式 serializer 往返（同类 R8 问题审计）
        val backup = BackupData(app = BACKUP_APP_MARKER, version = BACKUP_VERSION)
        assertEquals(backup.app, parseBackup(serializeBackup(backup)).app)
    }

    @Test
    fun friendlyErrorMessageHidesEnglishStack() {
        val e = RuntimeException(
            "Serializer for class 'StoredDownloadSpeed' is not found. " +
                "Mark the class as @Serializable or provide the serializer explicitly."
        )
        val msg = friendlyErrorMessage(e)
        assertFalse(msg.contains("Serializer"))
        assertTrue(msg.any { it.code in 0x4E00..0x9FFF })
        // 本来就是大白话的原样保留
        assertEquals("切换到该节点失败", friendlyErrorMessage(RuntimeException("切换到该节点失败")))
        assertEquals("连接超时", friendlyErrorMessage(RuntimeException("connect timed out")))
    }
}

// ---------- 下载测速抓取：本地 mock 服务器复现（v4.7 修「全部只下 25 B」） ----------

class DownloadFetchMockServerTest {

    /** 极简 mock HTTP 服务器：按路径模拟四源的限量方式与异常响应。 */
    private class MockServer : AutoCloseable {
        private val server = java.net.ServerSocket(0, 50, java.net.InetAddress.getByName("::1"))
        val port: Int get() = server.localPort
        @Volatile private var running = true
        private val thread = Thread {
            while (running) {
                val socket = try { server.accept() } catch (e: Exception) { break }
                Thread { handle(socket) }.apply { isDaemon = true }.start()
            }
        }.apply { isDaemon = true; start() }

        private fun handle(socket: java.net.Socket) {
            socket.use { s ->
                val reader = s.getInputStream().bufferedReader()
                val requestLine = reader.readLine() ?: return
                var range: String? = null
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isEmpty()) break
                    if (line.startsWith("Range:", true)) range = line.substringAfter(':').trim()
                }
                val path = requestLine.split(' ').getOrNull(1) ?: "/"
                val out = s.getOutputStream()
                fun head(status: String, length: Long, extra: String = "") {
                    out.write(
                        ("HTTP/1.1 $status\r\nContent-Length: $length\r\n" +
                            "Content-Type: application/octet-stream\r\n$extra" +
                            "Connection: close\r\n\r\n").toByteArray()
                    )
                }
                fun body(bytes: Long) {
                    val chunk = ByteArray(64 * 1024) { 1 }
                    var left = bytes
                    while (left > 0) {
                        val n = minOf(left, chunk.size.toLong()).toInt()
                        out.write(chunk, 0, n)
                        left -= n
                    }
                    out.flush()
                }
                val totalFile = 100L * 1024 * 1024
                when {
                    path.startsWith("/big-range") -> {
                        // 静态大文件源（CacheFly/Hetzner/OVH）：支持 Range 返回 206
                        val end = range?.removePrefix("bytes=0-")?.toLongOrNull()
                        if (end != null) {
                            head(
                                "206 Partial Content", end + 1,
                                "Content-Range: bytes 0-$end/$totalFile\r\n",
                            )
                            body(end + 1)
                        } else {
                            head("200 OK", totalFile)
                            body(totalFile)
                        }
                    }
                    path.startsWith("/big") -> {
                        // URL 参数限量源（Cloudflare __down?bytes=）/ 忽略 Range 的源
                        val bytes = Regex("bytes=(\\d+)").find(path)
                            ?.groupValues?.get(1)?.toLongOrNull() ?: totalFile
                        head("200 OK", bytes)
                        body(bytes)
                    }
                    path.startsWith("/tiny") -> {
                        // v4.6 真机复现：源只返回 25 B 小响应体
                        val payload = "x".repeat(25).toByteArray()
                        head("200 OK", payload.size.toLong())
                        out.write(payload)
                        out.flush()
                    }
                    path.startsWith("/redirect") -> {
                        head("302 Found", 0, "Location: /tiny\r\n")
                        out.flush()
                    }
                    path.startsWith("/limited") -> {
                        head("429 Too Many Requests", 0)
                        out.flush()
                    }
                    else -> {
                        head("404 Not Found", 0)
                        out.flush()
                    }
                }
            }
        }

        override fun close() {
            running = false
            runCatching { server.close() }
        }
    }

    private fun source(server: MockServer, path: String, useRange: Boolean) =
        DownloadTestSource("Mock", "::1", "http://[::1]:${server.port}$path", useRange)

    @Test
    fun rangeSourceDownloadsFullCapAndComputesSpeed() {
        MockServer().use { server ->
            val outcome = fetchDownloadTest(
                source(server, "/big-range", useRange = true), null, null, "UA",
            )
            // Range 只要前 25MB，实际读满 25MB 截断，速度算得出
            assertEquals(DOWNLOAD_TEST_MAX_BYTES, outcome.bytes)
            assertEquals(206, outcome.httpCode)
            assertTrue(outcome.mbps != null && outcome.mbps!! > 0)
            assertFalse(outcome.sourceFault)
        }
    }

    @Test
    fun urlParamSourceDownloadsFullCapAndComputesSpeed() {
        MockServer().use { server ->
            val outcome = fetchDownloadTest(
                source(
                    server, "/big?bytes=" + DOWNLOAD_TEST_MAX_BYTES,
                    useRange = false,
                ),
                null, null, "UA",
            )
            assertEquals(DOWNLOAD_TEST_MAX_BYTES, outcome.bytes)
            assertTrue(outcome.mbps != null && outcome.mbps!! > 0)
        }
    }

    @Test
    fun rangeIgnoredSourceStillCappedByReader() {
        MockServer().use { server ->
            // 服务器忽略 Range 返回整个 100MB：读满 25MB 主动截断
            val outcome = fetchDownloadTest(
                source(server, "/big", useRange = true), null, null, "UA",
            )
            assertTrue("bytes=${outcome.bytes} err=${outcome.error}", outcome.bytes >= DOWNLOAD_TEST_MAX_BYTES)
            assertTrue(outcome.bytes < DOWNLOAD_TEST_MAX_BYTES + 64 * 1024)
            assertTrue(outcome.mbps != null && outcome.mbps!! > 0)
        }
    }

    @Test
    fun tinyBodyIsSourceFaultNotNodeTooSlow() {
        MockServer().use { server ->
            // v4.6 真机 bug 复现：只下 25 B。v4.7 必须判源故障以便换源，
            // 不能判「节点太慢」直接整测失败
            val outcome = fetchDownloadTest(
                source(server, "/tiny", useRange = true), null, null, "UA",
            )
            assertEquals(outcome.error, 25L, outcome.bytes)
            assertNull(outcome.mbps)
            assertTrue(outcome.sourceFault)
            assertTrue(outcome.error!!.contains("25"))
        }
    }

    @Test
    fun redirectAnd429AreSourceFaults() {
        MockServer().use { server ->
            val redirect = fetchDownloadTest(
                source(server, "/redirect", useRange = true), null, null, "UA",
            )
            assertEquals(302, redirect.httpCode)
            assertTrue(redirect.sourceFault)
            val limited = fetchDownloadTest(
                source(server, "/limited", useRange = true), null, null, "UA",
            )
            assertEquals(429, limited.httpCode)
            assertTrue(limited.sourceFault)
        }
    }

    @Test
    fun tinyFirstSourceRotatesToWorkingSource() {
        MockServer().use { server ->
            val tiny = source(server, "/tiny", useRange = true)
                .copy(name = "Tiny")
            val big = source(server, "/big-range", useRange = true)
                .copy(name = "Big")
            val rotator = DownloadSourceRotator(listOf(tiny, big))
            val result = kotlinx.coroutines.runBlocking {
                runWithSourceRotation(rotator, gapMs = 0) { src ->
                    val fetched = fetchDownloadTest(src, null, null, "UA")
                    SourceAttempt(
                        fetched.mbps, fetched.error,
                        sourceFault = fetched.sourceFault,
                        fatal = fetched.fatal,
                    )
                }
            }
            // 首源只返回 25 B 后自动换源，第二个源测出真实速度
            assertTrue("failures=${result.failures}", result.value != null && result.value!! > 0)
            assertEquals("Big", result.source?.name)
            assertTrue(rotator.isBad(tiny))
        }
    }
}
