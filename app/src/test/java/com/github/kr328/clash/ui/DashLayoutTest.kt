package com.github.kr328.clash.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DashLayoutTest {
    @Test
    fun migrateOldSizes() {
        assertEquals(DashLayout(1, 152), migrateDashLayout(DashSize.Small))
        assertEquals(DashLayout(1, 216), migrateDashLayout(DashSize.Medium))
        assertEquals(DashLayout(2, 216), migrateDashLayout(DashSize.Large))
    }

    @Test
    fun clampHeightBounds() {
        assertEquals(DASH_MIN_HEIGHT_DP, clampDashHeight(0))
        assertEquals(DASH_MIN_HEIGHT_DP, clampDashHeight(71))
        assertEquals(72, clampDashHeight(72))
        assertEquals(200, clampDashHeight(200))
        assertEquals(320, clampDashHeight(320))
        assertEquals(DASH_MAX_HEIGHT_DP, clampDashHeight(999))
    }

    @Test
    fun clampSpan() {
        assertEquals(1, clampDashSpan(0))
        assertEquals(1, clampDashSpan(1))
        assertEquals(2, clampDashSpan(2))
        assertEquals(2, clampDashSpan(5))
    }

    @Test
    fun steppedHeightClamps() {
        assertEquals(176, steppedDashHeight(152, 24))
        assertEquals(128, steppedDashHeight(152, -24))
        assertEquals(DASH_MAX_HEIGHT_DP, steppedDashHeight(320, 24))
        assertEquals(DASH_MIN_HEIGHT_DP, steppedDashHeight(72, -24))
    }

    @Test
    fun nearestOldSizeForDowngrade() {
        assertEquals(DashSize.Large, nearestDashSize(DashLayout(2, 100)))
        assertEquals(DashSize.Medium, nearestDashSize(DashLayout(1, 216)))
        assertEquals(DashSize.Medium, nearestDashSize(DashLayout(1, 190)))
        assertEquals(DashSize.Small, nearestDashSize(DashLayout(1, 152)))
        assertEquals(DashSize.Small, nearestDashSize(DashLayout(1, 72)))
    }

    @Test
    fun healthCheckSummary() {
        assertEquals(HealthCheckSummary(0, 0, 0), summarizeHealthCheck(emptyList()))
        assertEquals(
            HealthCheckSummary(4, 2, 2),
            summarizeHealthCheck(listOf(120, 0, 800, -1)),
        )
        assertEquals(
            HealthCheckSummary(3, 0, 3),
            summarizeHealthCheck(listOf(0, 0, 0)),
        )
    }

    @Test
    fun clampWidthFraction() {
        assertEquals(0.65f, clampDashWidthFraction(1, 0.1f), 0.001f)
        assertEquals(0.8f, clampDashWidthFraction(1, 0.8f), 0.001f)
        assertEquals(1f, clampDashWidthFraction(1, 1.5f), 0.001f)
        assertEquals(0.52f, clampDashWidthFraction(2, 0.1f), 0.001f)
        assertEquals(0.75f, clampDashWidthFraction(2, 0.75f), 0.001f)
        assertEquals(1f, clampDashWidthFraction(2, 2f), 0.001f)
    }

    @Test
    fun snapWidthHalfToFull() {
        // 半行以内占半宽列，列内比例连续
        assertEquals(1 to 1f, snapDashWidth(0.5f))
        assertEquals(1, snapDashWidth(0.4f).first)
        assertEquals(0.8f, snapDashWidth(0.4f).second, 0.001f)
        // 超过半行吸附全宽列
        assertEquals(2, snapDashWidth(0.6f).first)
        assertEquals(0.6f, snapDashWidth(0.6f).second, 0.001f)
        assertEquals(2 to 1f, snapDashWidth(1f))
        // 极端值钳制
        assertEquals(1, snapDashWidth(0f).first)
        assertEquals(0.65f, snapDashWidth(0f).second, 0.001f)
        assertEquals(2 to 1f, snapDashWidth(5f))
    }

    @Test
    fun oldLayoutMigrationKeepsFullCellWidth() {
        // 旧半宽/全宽布局迁移后占满所占列宽
        assertEquals(1f, migrateDashLayout(DashSize.Small).widthFraction, 0.001f)
        assertEquals(0.5f, migrateDashLayout(DashSize.Small).rowFraction, 0.001f)
        assertEquals(1f, migrateDashLayout(DashSize.Large).rowFraction, 0.001f)
    }

    @Test
    fun fontScaleBoundsAndGrowth() {
        // 小组件字小、大组件字大，且有上下限
        val small = dashFontScale(DashLayout(1, 72, 0.65f))
        val normal = dashFontScale(DashLayout(1, 180, 1f))
        val large = dashFontScale(DashLayout(2, 320, 1f))
        assertEquals(0.78f, small, 0.001f)
        assertEquals(1f, normal, 0.001f)
        assertEquals(1.30f, large, 0.001f)
        assertTrue(small < normal && normal < large)
    }

    @Test
    fun layoutFlags() {
        assertTrue(DashLayout(2, 216).wide)
        assertFalse(DashLayout(1, 216).wide)
        assertTrue(DashLayout(1, 100).compact)
        assertFalse(DashLayout(1, 216).compact)
    }

    @Test
    fun removedAppTrafficComponentDroppedFromOldOrder() {
        // v4.4 代理流量组件已移除（移到底栏「流量」页签）：
        // 旧布局里的 app_traffic/system_proxy 自动消失，其余组件顺序保留、缺失项补齐
        val old = listOf(
            "profile", "remaining", "app_traffic", "upload", "download",
            "clash_mode", "connections", "debug", "system_proxy",
        )
        assertEquals(
            listOf(
                DashItem.Profile, DashItem.Remaining, DashItem.Upload, DashItem.Download,
                DashItem.ClashMode, DashItem.Connections, DashItem.Debug,
            ),
            resolveDashOrder(old),
        )
        // 用户自定义顺序同样保留，只去掉 app_traffic
        assertEquals(
            DashItem.Debug,
            resolveDashOrder(listOf("debug", "app_traffic", "profile")).first(),
        )
        assertFalse(resolveDashOrder(old).any { it.key == "app_traffic" || it.key == "system_proxy" })
        // 空保存 = 默认顺序，同样不含已移除组件
        assertEquals(DashItem.entries, resolveDashOrder(emptyList()))
    }
}
