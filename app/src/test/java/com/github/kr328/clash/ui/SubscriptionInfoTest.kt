package com.github.kr328.clash.ui

import com.github.kr328.clash.core.model.LogMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SubscriptionInfoTest {
    @Test
    fun parseNormal() {
        val info = parseSubscriptionUserInfo(
            "upload=1073741824; download=2147483648; total=10737418240; expire=1893456000",
            fetchedAt = 1000,
        )!!
        assertEquals(1073741824L, info.upload)
        assertEquals(2147483648L, info.download)
        assertEquals(10737418240L, info.total)
        assertEquals(1893456000L, info.expireSec)
        assertEquals(3221225472L, info.used)
        assertEquals(7516192768L, info.remaining)
        assertTrue(info.hasTotal)
        assertFalse(info.expired(nowMs = 1700000000000))
    }

    @Test
    fun parseMissingFields() {
        val info = parseSubscriptionUserInfo("download=500; total=1000", fetchedAt = 0)!!
        assertEquals(0L, info.upload)
        assertEquals(500L, info.remaining)
        assertEquals(0L, info.expireSec)
        assertTrue(info.unlimited)
        val noTotal = parseSubscriptionUserInfo("upload=10; download=20", fetchedAt = 0)!!
        assertFalse(noTotal.hasTotal)
        assertEquals(30L, noTotal.used)
    }

    @Test
    fun expireZeroIsUnlimited() {
        val info = parseSubscriptionUserInfo(
            "upload=1; download=2; total=100; expire=0", fetchedAt = 0,
        )!!
        assertTrue(info.unlimited)
        assertFalse(info.expired())
    }

    @Test
    fun parseNoHeader() {
        assertNull(parseSubscriptionUserInfo(null, 0))
        assertNull(parseSubscriptionUserInfo("", 0))
        assertNull(parseSubscriptionUserInfo("   ", 0))
        assertNull(parseSubscriptionUserInfo("expire=1893456000", 0))
        assertNull(parseSubscriptionUserInfo("garbage", 0))
    }

    @Test
    fun expiredAndOverUsed() {
        val info = parseSubscriptionUserInfo(
            "upload=900; download=200; total=1000; expire=1000000000", fetchedAt = 0,
        )!!
        assertEquals(0L, info.remaining)
        assertTrue(info.expired(nowMs = 1700000000000))
    }

    @Test
    fun logLineParsing() {
        val plain = LogMessage(LogMessage.Level.Info, "hello world", java.util.Date(0))
        assertEquals("INFO" to "hello world", parseLogLine(plain))
        val prefixed = LogMessage(LogMessage.Level.Info, "WARN something happened", java.util.Date(0))
        assertEquals("WARN" to "something happened", parseLogLine(prefixed))
        val warning = LogMessage(LogMessage.Level.Warning, "careful", java.util.Date(0))
        assertEquals("WARN" to "careful", parseLogLine(warning))
        val unparsable = LogMessage(LogMessage.Level.Debug, "???", java.util.Date(0))
        assertEquals("DEBUG" to "???", parseLogLine(unparsable))
    }
}
