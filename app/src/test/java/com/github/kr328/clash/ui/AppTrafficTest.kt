package com.github.kr328.clash.ui

import com.github.kr328.clash.common.traffic.AppTrafficEntry
import com.github.kr328.clash.common.traffic.AppTrafficStore
import com.github.kr328.clash.common.traffic.ConnSample
import com.github.kr328.clash.common.traffic.ConnectionDiffer
import com.github.kr328.clash.common.traffic.dayStart
import com.github.kr328.clash.common.traffic.hourBucketStart
import com.github.kr328.clash.common.traffic.isProxiedChain
import com.github.kr328.clash.common.traffic.trafficKeepFrom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.Calendar
import java.util.TimeZone

class AppTrafficTest {
    private val zone: TimeZone = TimeZone.getTimeZone("Asia/Shanghai")

    private fun ms(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long {
        val cal = Calendar.getInstance(zone)
        cal.set(year, month - 1, day, hour, minute, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    @Test
    fun hourBucketTruncatesToLocalHour() {
        assertEquals(ms(2026, 12, 24, 20, 0), hourBucketStart(ms(2026, 12, 24, 20, 37), zone))
        assertEquals(ms(2026, 12, 24, 0, 0), hourBucketStart(ms(2026, 12, 24, 0, 1), zone))
        assertEquals(ms(2026, 12, 24, 0, 0), dayStart(ms(2026, 12, 24, 23, 59), zone))
    }

    @Test
    fun differCountsFirstSightAndDeltas() {
        val differ = ConnectionDiffer()
        val t1 = ms(2026, 12, 24, 20, 10)
        val first = differ.sample(
            listOf(ConnSample("a", "com.example.app", 100, 200)),
            t1, zone,
        )
        assertEquals(1, first.size)
        assertEquals(ms(2026, 12, 24, 20, 0), first[0].hourStartMs)
        assertEquals(100L, first[0].upload)
        assertEquals(200L, first[0].download)

        // 同小时内增量
        val second = differ.sample(
            listOf(ConnSample("a", "com.example.app", 150, 260)),
            ms(2026, 12, 24, 20, 40), zone,
        )
        assertEquals(50L, second[0].upload)
        assertEquals(60L, second[0].download)

        // 跨小时的增量归到采样时刻所在小时
        val third = differ.sample(
            listOf(ConnSample("a", "com.example.app", 200, 300)),
            ms(2026, 12, 24, 21, 1), zone,
        )
        assertEquals(ms(2026, 12, 24, 21, 0), third[0].hourStartMs)
        assertEquals(50L, third[0].upload)
        assertEquals(40L, third[0].download)

        // 无增量不产生条目
        val idle = differ.sample(
            listOf(ConnSample("a", "com.example.app", 200, 300)),
            ms(2026, 12, 24, 21, 2), zone,
        )
        assertTrue(idle.isEmpty())
    }

    @Test
    fun differHandlesUnknownAppAndCounterResetAndMerge() {
        val differ = ConnectionDiffer()
        val entries = differ.sample(
            listOf(
                ConnSample("a", "", 10, 20),
                ConnSample("b", "", 5, 5),
                ConnSample("c", "com.example.app", 100, 0),
            ),
            ms(2026, 12, 24, 20, 5), zone,
        )
        // 未知应用合并为一条空包名记录，不丢弃
        val unknown = entries.first { it.packageName.isEmpty() }
        assertEquals(15L, unknown.upload)
        assertEquals(25L, unknown.download)

        // 计数器回退（同 id 复用）按当前总量计，不产生负数
        val reset = differ.sample(
            listOf(ConnSample("c", "com.example.app", 30, 40)),
            ms(2026, 12, 24, 20, 6), zone,
        )
        assertEquals(30L, reset[0].upload)
        assertEquals(40L, reset[0].download)

        // 连接消失后基线清除，再出现按首次计
        differ.sample(emptyList(), ms(2026, 12, 24, 20, 7), zone)
        val again = differ.sample(
            listOf(ConnSample("c", "com.example.app", 30, 40)),
            ms(2026, 12, 24, 20, 8), zone,
        )
        assertEquals(30L, again[0].upload)
    }

    @Test
    fun onlyProxiedTrafficCounted() {
        // 链路判定：含 DIRECT 是直连、REJECT 是拒绝、空链路判定不了，都不算代理
        assertTrue(isProxiedChain(listOf("节点A", "代理组")))
        assertTrue(!isProxiedChain(listOf("DIRECT")))
        assertTrue(!isProxiedChain(listOf("DIRECT", "代理组")))
        assertTrue(!isProxiedChain(listOf("REJECT")))
        assertTrue(!isProxiedChain(listOf("REJECT-DROP")))
        assertTrue(!isProxiedChain(emptyList()))

        val differ = ConnectionDiffer()
        val entries = differ.sample(
            listOf(
                ConnSample("p", "com.example.app", 100, 200, proxied = true),
                ConnSample("d", "com.example.app", 1000, 2000, proxied = false),
                ConnSample("r", "com.other.app", 500, 500, proxied = false),
            ),
            ms(2026, 12, 24, 20, 10), zone,
        )
        // 只有代理连接入账，直连与拒绝不计
        assertEquals(1, entries.size)
        assertEquals("com.example.app", entries[0].packageName)
        assertEquals(100L, entries[0].upload)
        assertEquals(200L, entries[0].download)

        // 直连连接后续增量同样不计
        val later = differ.sample(
            listOf(
                ConnSample("p", "com.example.app", 150, 260, proxied = true),
                ConnSample("d", "com.example.app", 3000, 4000, proxied = false),
            ),
            ms(2026, 12, 24, 20, 20), zone,
        )
        assertEquals(1, later.size)
        assertEquals(50L, later[0].upload)
        assertEquals(60L, later[0].download)
    }

    @Test
    fun storeRoundTripAndExitSettlePersist() {
        val dir = Files.createTempDirectory("app-traffic-test").toFile()
        try {
            val file = File(dir, "app_traffic.tsv")
            val store = AppTrafficStore(file)
            store.load()
            // 模拟运行中采样 + 退出结算的最后一次增量一并落盘
            val differ = ConnectionDiffer()
            store.add(
                differ.sample(
                    listOf(ConnSample("a", "com.example.app", 100, 200)),
                    ms(2026, 12, 24, 20, 10), zone,
                )
            )
            store.add(
                differ.sample(
                    listOf(ConnSample("a", "com.example.app", 180, 500)),
                    ms(2026, 12, 24, 20, 59), zone,
                )
            )
            store.save()

            // 模拟退出后重开：重新读文件，退出前用量完整保留
            val reopened = AppTrafficStore(file)
            reopened.load()
            val hour = reopened.hourEntries(ms(2026, 12, 24, 20, 0))
            assertEquals(1, hour.size)
            assertEquals(180L, hour[0].upload)
            assertEquals(500L, hour[0].download)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun pruneKeepsSevenCalendarDays() {
        val dir = Files.createTempDirectory("app-traffic-test").toFile()
        try {
            val store = AppTrafficStore(File(dir, "app_traffic.tsv"))
            val now = ms(2026, 12, 24, 20, 0)
            // 保留窗口起点 = 12 月 18 日 00:00（含今天共 7 天）
            assertEquals(ms(2026, 12, 18, 0, 0), trafficKeepFrom(now, zone))
            store.add(
                listOf(
                    AppTrafficEntry(ms(2026, 12, 17, 23, 0), "com.old.app", 1, 1),
                    AppTrafficEntry(ms(2026, 12, 18, 0, 0), "com.example.app", 2, 2),
                    AppTrafficEntry(ms(2026, 12, 24, 20, 0), "com.example.app", 3, 3),
                )
            )
            val removed = store.prune(now, zone)
            assertEquals(1, removed)
            val remaining = store.entries()
            assertEquals(2, remaining.size)
            assertTrue(remaining.none { it.packageName == "com.old.app" })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun dayAggregatesSortByTotal() {
        val dir = Files.createTempDirectory("app-traffic-test").toFile()
        try {
            val store = AppTrafficStore(File(dir, "app_traffic.tsv"))
            val day = ms(2026, 12, 24, 0, 0)
            store.add(
                listOf(
                    AppTrafficEntry(ms(2026, 12, 24, 9, 0), "com.small.app", 10, 10),
                    AppTrafficEntry(ms(2026, 12, 24, 10, 0), "com.big.app", 100, 900),
                    AppTrafficEntry(ms(2026, 12, 24, 11, 0), "com.big.app", 50, 50),
                    AppTrafficEntry(ms(2026, 12, 23, 11, 0), "com.big.app", 9999, 9999),
                )
            )
            val apps = store.dayAppTotals(day)
            assertEquals(2, apps.size)
            assertEquals("com.big.app", apps[0].packageName)
            assertEquals(150L, apps[0].upload)
            assertEquals(950L, apps[0].download)

            val hours = store.dayHourTotals(day)
            assertEquals(3, hours.size)
            assertEquals(100L to 900L, hours[ms(2026, 12, 24, 10, 0)])
            // 空时段不在表里，界面据此显示「无记录」而非假 0
            assertTrue(ms(2026, 12, 24, 12, 0) !in hours)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun daySelectorLabelsShortTwoLines() {
        fun localMs(year: Int, month: Int, day: Int): Long {
            val cal = Calendar.getInstance()
            cal.set(year, month - 1, day, 0, 0, 0)
            cal.set(Calendar.MILLISECOND, 0)
            return cal.timeInMillis
        }
        // 2026-12-25 周五：今天/昨天/周X + 几日，每行 <=3 字符不截断
        val today = localMs(2026, 12, 25)
        assertEquals("今天" to "25日", daySelectorLabels(today, today))
        assertEquals("昨天" to "24日", daySelectorLabels(localMs(2026, 12, 24), today))
        assertEquals("周三" to "23日", daySelectorLabels(localMs(2026, 12, 23), today))
        assertEquals("周六" to "19日", daySelectorLabels(localMs(2026, 12, 19), today))
        // 跨月/跨年：上行改月份
        val jan1 = localMs(2027, 1, 1)
        // 12-31 相对 1-1 是昨天，昨天优先于跨月月份
        assertEquals("昨天" to "31日", daySelectorLabels(localMs(2026, 12, 31), jan1))
        assertEquals("12月" to "30日", daySelectorLabels(localMs(2026, 12, 30), jan1))
        val mar2 = localMs(2026, 3, 2)
        assertEquals("2月" to "28日", daySelectorLabels(localMs(2026, 2, 28), mar2))
    }
}
