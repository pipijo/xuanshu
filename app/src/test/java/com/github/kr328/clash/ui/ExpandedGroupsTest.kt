package com.github.kr328.clash.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class ExpandedGroupsTest {
    @Test
    fun `恢复上次展开的组`() {
        val saved = setOf("节点选择", "媒体解锁")
        val existing = listOf("节点选择", "自动选择", "媒体解锁", "AI网站")
        assertEquals(saved, restoreExpandedGroups(saved, existing))
    }

    @Test
    fun `切配置后不存在的组名自动忽略`() {
        val saved = setOf("节点选择", "旧配置的组")
        val existing = listOf("节点选择", "自动选择")
        assertEquals(setOf("节点选择"), restoreExpandedGroups(saved, existing))
    }

    @Test
    fun `全部失效或无保存时为空`() {
        assertEquals(
            emptySet<String>(),
            restoreExpandedGroups(setOf("不存在"), listOf("节点选择")),
        )
        assertEquals(
            emptySet<String>(),
            restoreExpandedGroups(emptySet(), listOf("节点选择")),
        )
    }
}
