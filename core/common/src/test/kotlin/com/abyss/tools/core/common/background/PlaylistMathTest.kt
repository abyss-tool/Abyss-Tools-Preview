package com.abyss.tools.core.common.background

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * N-BG-003 FR-008 · 播放列表数学单测（M1，ADR-015 D-7）。
 *
 * 覆盖 INTERVAL 边界（0 / 1 / 大间隔 / 空列表）与 BY_TIME_OF_DAY
 * 跨日回绕；切换「先生成后原子替换」由渲染层承担，本测只锁选择语义。
 */
class PlaylistMathTest {

    private val ids = listOf("a", "b", "c")

    @Test
    fun `空列表返回 null`() {
        assertNull(PlaylistMath.selectByInterval(emptyList(), 60, 0))
        assertNull(PlaylistMath.selectByInterval(emptyList(), 0, 100))
    }

    @Test
    fun `间隔 0 视作 1（fail-closed 兜底）`() {
        assertEquals("a", PlaylistMath.selectByInterval(ids, 0, 0))
        assertEquals("a", PlaylistMath.selectByInterval(ids, 0, 999))
    }

    @Test
    fun `间隔 1 逐分钟轮换`() {
        assertEquals("a", PlaylistMath.selectByInterval(ids, 1, 0))
        assertEquals("b", PlaylistMath.selectByInterval(ids, 1, 1))
        assertEquals("c", PlaylistMath.selectByInterval(ids, 1, 2))
        assertEquals("跨日回绕", "a", PlaylistMath.selectByInterval(ids, 1, 3))
    }

    @Test
    fun `大间隔稳定不切换`() {
        assertEquals("a", PlaylistMath.selectByInterval(ids, 60, 0))
        assertEquals("a", PlaylistMath.selectByInterval(ids, 60, 59))
        assertEquals("b", PlaylistMath.selectByInterval(ids, 60, 60))
    }

    @Test
    fun `起点下标参与轮换（冷启续播）`() {
        assertEquals("c", PlaylistMath.selectByInterval(ids, 60, 0, startIndex = 2))
        assertEquals("a", PlaylistMath.selectByInterval(ids, 60, 60, startIndex = 2))
    }

    @Test
    fun `按时间命中当前小时规则`() {
        val rules = listOf(
            TimeRule(hour = 8, id = "a"),
            TimeRule(hour = 20, id = "b"),
        )
        assertEquals("a", PlaylistMath.selectByTimeOfDay(rules, 8 * 60 + 30))
        assertEquals("b", PlaylistMath.selectByTimeOfDay(rules, 20 * 60))
    }

    @Test
    fun `按时间无命中回落 fallback 再最近`() {
        val rules = listOf(TimeRule(hour = 8, id = "a"))
        // 8 点命中。
        assertEquals("a", PlaylistMath.selectByTimeOfDay(rules, 8 * 60))
        // 无命中 → fallback。
        assertEquals("z", PlaylistMath.selectByTimeOfDay(rules, 12 * 60, fallbackId = "z"))
        // 无 fallback → 最近的下一条规则（8 点最近）。
        assertEquals("a", PlaylistMath.selectByTimeOfDay(rules, 12 * 60))
        assertEquals("跨日回绕取最近", "a", PlaylistMath.selectByTimeOfDay(rules, 3 * 60))
    }

    @Test
    fun `空规则集返回 fallback`() {
        assertNull(PlaylistMath.selectByTimeOfDay(emptyList(), 100))
        assertEquals("x", PlaylistMath.selectByTimeOfDay(emptyList(), 100, "x"))
    }

    @Test
    fun `播放列表关闭返回 null（沿用 activeId）`() {
        val spec = BackgroundSpec(enabled = false, playlist = PlaylistConfig(enabled = false))
        assertNull(PlaylistMath.select(spec, nowMinutes = 600))
    }

    @Test
    fun `统一入口 INTERVAL 模式`() {
        val spec = BackgroundSpec(
            enabled = true,
            activeId = "a",
            playlist = PlaylistConfig(enabled = true, mode = "INTERVAL", ids = ids, intervalMin = 30),
        )
        assertEquals("a", PlaylistMath.select(spec, nowMinutes = 0, startMinutes = 0))
        assertEquals("b", PlaylistMath.select(spec, nowMinutes = 0, startMinutes = 30))
    }

    @Test
    fun `统一入口 BY_TIME_OF_DAY 模式`() {
        val spec = BackgroundSpec(
            enabled = true,
            activeId = "c",
            playlist = PlaylistConfig(
                enabled = true,
                mode = "BY_TIME_OF_DAY",
                ids = ids,
                byTimeOfDay = listOf(TimeRule(hour = 9, id = "b")),
            ),
        )
        assertEquals("b", PlaylistMath.select(spec, nowMinutes = 9 * 60 + 5, startMinutes = 0))
        assertEquals(
            "无命中取最近时段规则",
            "b",
            PlaylistMath.select(spec, nowMinutes = 23 * 60, startMinutes = 0),
        )
    }
}
