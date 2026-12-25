package com.github.kr328.clash.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoStartTest {
    @Test
    fun `开关开有配置未运行未尝试则自动开启`() {
        assertTrue(
            shouldAutoStart(
                enabled = true,
                hasActiveImportedProfile = true,
                running = false,
                alreadyAttempted = false,
            )
        )
    }

    @Test
    fun `无配置不自动开启`() {
        assertFalse(
            shouldAutoStart(
                enabled = true,
                hasActiveImportedProfile = false,
                running = false,
                alreadyAttempted = false,
            )
        )
    }

    @Test
    fun `已在运行不重复启动`() {
        assertFalse(
            shouldAutoStart(
                enabled = true,
                hasActiveImportedProfile = true,
                running = true,
                alreadyAttempted = false,
            )
        )
    }

    @Test
    fun `开关关不自动开启`() {
        assertFalse(
            shouldAutoStart(
                enabled = false,
                hasActiveImportedProfile = true,
                running = false,
                alreadyAttempted = false,
            )
        )
    }

    @Test
    fun `本次冷启动已尝试过不循环重试`() {
        assertFalse(
            shouldAutoStart(
                enabled = true,
                hasActiveImportedProfile = true,
                running = false,
                alreadyAttempted = true,
            )
        )
    }
}
