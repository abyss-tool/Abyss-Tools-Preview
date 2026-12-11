package com.abyss.tools.core.common.wallpaper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * N-WP-007 · 壁纸变换纯函数单测（P2，AC-009 子集 / T-02 两自由度正交）。
 */
class WallpaperTransformTest {

    // ── 值域 fail-closed ─────────────────────────────────────────

    @Test
    fun `缩放与平移越界拒绝而非静默截断`() {
        assertThrows(IllegalArgumentException::class.java) { WallpaperTransform.scaleOrThrow(0.5f) }
        assertThrows(IllegalArgumentException::class.java) { WallpaperTransform.scaleOrThrow(3.1f) }
        assertThrows(IllegalArgumentException::class.java) { WallpaperTransform.offsetOrThrow(1.1f) }
        assertEquals(0.8f, WallpaperTransform.scaleOrThrow(0.8f))
        assertEquals(3f, WallpaperTransform.scaleOrThrow(3f))
    }

    // ── 拖动 ─────────────────────────────────────────────────────

    @Test
    fun `拖动按溢出量归一化并钳制贴边`() {
        val t0 = WallpaperTransform()
        // 溢出 200px，拖 100px → offset 0.5。
        val t1 = t0.applyDrag(100f, 0f, contentOverflows = true, overflowX = 200f, overflowY = 0f)
        assertEquals(0.5f, t1.offsetX)
        assertEquals(0f, t1.offsetY)
        // 反向拖 1000px → 钳制贴边 -1。
        val t2 = t1.applyDrag(-1000f, 0f, contentOverflows = true, overflowX = 200f, overflowY = 0f)
        assertEquals(-1f, t2.offsetX)
    }

    @Test
    fun `FIT 留白态拖动为无害空操作`() {
        val t = WallpaperTransform(offsetX = 0.3f, offsetY = -0.2f)
        val out = t.applyDrag(500f, 500f, contentOverflows = false)
        assertEquals(t, out)
    }

    @Test
    fun `溢出为零的轴不动`() {
        val t = WallpaperTransform()
        val out = t.applyDrag(100f, 100f, contentOverflows = true, overflowX = 0f, overflowY = 400f)
        assertEquals(0f, out.offsetX)
        assertEquals(0.25f, out.offsetY)
    }

    // ── 捏合 ─────────────────────────────────────────────────────

    @Test
    fun `捏合乘性缩放并钳制域`() {
        val t0 = WallpaperTransform(scale = 1f)
        assertEquals(2f, t0.applyPinch(2f).scale)
        // 越界钳制：1×10 → 3.0；3×0.01 → 0.8。
        assertEquals(3f, t0.applyPinch(10f).scale)
        assertEquals(0.8f, WallpaperTransform(scale = 3f).applyPinch(0.01f).scale)
        // 单位因子 = 空操作。
        assertEquals(t0, t0.applyPinch(1f))
    }

    @Test
    fun `捏合与拖动两自由度正交 - 捏合不改 offset`() {
        val t = WallpaperTransform(scale = 1.5f, offsetX = 0.4f, offsetY = -0.6f)
        val pinched = t.applyPinch(1.5f)
        assertEquals(0.4f, pinched.offsetX)
        assertEquals(-0.6f, pinched.offsetY)
        assertEquals(2.25f, pinched.scale)
    }

    // ── 重置 ─────────────────────────────────────────────────────

    @Test
    fun `双击重置回默认构图`() {
        val t = WallpaperTransform(scale = 2.8f, offsetX = 0.9f, offsetY = -0.9f)
        assertEquals(WallpaperTransform.RESET, t.reset())
        assertEquals(1f, t.reset().scale)
    }

    @Test
    fun `默认值与 N-WP-004 口径一致`() {
        val d = WallpaperTransform()
        assertEquals(1f, d.scale)
        assertEquals(0f, d.offsetX)
        assertEquals(0f, d.offsetY)
        assertTrue(d.scale in WallpaperTransform.MIN_SCALE..WallpaperTransform.MAX_SCALE)
    }
}
