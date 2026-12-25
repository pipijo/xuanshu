package com.github.kr328.clash.ui

import com.github.kr328.clash.service.model.AccessControlMode
import com.github.kr328.clash.service.model.PerAppProxyMode
import com.github.kr328.clash.service.model.PerAppProxyState
import com.github.kr328.clash.service.model.effectivePerAppPackages
import com.github.kr328.clash.service.model.isChineseAppPackage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PerAppProxyTest {
    @Test
    fun legacyAcceptAllMigratesToDisabledBlacklistKeepingPackages() {
        val state = PerAppProxyState.fromStored(
            AccessControlMode.AcceptAll, setOf("com.example.a"), null, null, null
        )
        assertFalse(state.enabled)
        assertEquals(PerAppProxyMode.Blacklist, state.mode)
        assertEquals(setOf("com.example.a"), state.packages)
        assertEquals(AccessControlMode.AcceptAll, state.toAccessControlMode())
    }

    @Test
    fun legacyDenySelectedMigratesToEnabledBlacklist() {
        val state = PerAppProxyState.fromStored(
            AccessControlMode.DenySelected, setOf("com.tencent.mm"), null, null, null
        )
        assertTrue(state.enabled)
        assertEquals(PerAppProxyMode.Blacklist, state.mode)
        assertEquals(AccessControlMode.DenySelected, state.toAccessControlMode())
    }

    @Test
    fun legacyAcceptSelectedMigratesToEnabledWhitelist() {
        val state = PerAppProxyState.fromStored(
            AccessControlMode.AcceptSelected, setOf("org.telegram.messenger"), null, null, null
        )
        assertTrue(state.enabled)
        assertEquals(PerAppProxyMode.Whitelist, state.mode)
        assertEquals(AccessControlMode.AcceptSelected, state.toAccessControlMode())
    }

    @Test
    fun storedNewKeysWinOverLegacySoDisableKeepsModeAndPackages() {
        // 用户在新界面关掉启用：旧键变 AcceptAll，但新键记住白名单与已选应用。
        val state = PerAppProxyState.fromStored(
            AccessControlMode.AcceptAll, setOf("org.telegram.messenger"),
            storedEnabled = false, storedMode = "Whitelist", storedManaged = true,
        )
        assertFalse(state.enabled)
        assertEquals(PerAppProxyMode.Whitelist, state.mode)
        assertTrue(state.managed)
        assertEquals(setOf("org.telegram.messenger"), state.packages)
    }

    @Test
    fun managedBlacklistAddsChineseAppsWhitelistRemovesThem() {
        val installed = listOf("com.tencent.mm", "org.telegram.messenger", "com.example.a")
        val blacklist = PerAppProxyState(
            true, PerAppProxyMode.Blacklist, managed = true,
            packages = setOf("com.example.a"),
        )
        assertEquals(
            setOf("com.example.a", "com.tencent.mm"),
            effectivePerAppPackages(blacklist, installed),
        )
        val whitelist = PerAppProxyState(
            true, PerAppProxyMode.Whitelist, managed = true,
            packages = setOf("com.tencent.mm", "org.telegram.messenger"),
        )
        assertEquals(
            setOf("org.telegram.messenger"),
            effectivePerAppPackages(whitelist, installed),
        )
        assertTrue(isChineseAppPackage("com.tencent.mm"))
        assertFalse(isChineseAppPackage("org.telegram.messenger"))
    }
}
