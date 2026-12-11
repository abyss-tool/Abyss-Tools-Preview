package com.abyss.tools.core.common.background

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * N-BG-001 FR-004 / N-BG-004 FR-005 · 居中裁剪数学单测。
 *
 * 覆盖竖长屏 / 横屏图 / 方图 / 极宽图 / 退化输入：裁剪矩形合法、
 * 宽高比贴合屏幕（无拉伸形变）、降采样分母为 2 的幂。
 */
class CropMathTest {

    @Test
    fun `1080x2400 屏幕裁竖图满铺不形变`() {
        // 图 1440x3200（0.45）比屏 1080x2400（0.45）等比 → 全图。
        val r = CropMath.centerCropHint(1440, 3200, 1080, 2400)
        assertEquals(0.0, r.left.toDouble(), 1e-6)
        assertEquals(0.0, r.top.toDouble(), 1e-6)
        assertEquals(1.0, r.right.toDouble(), 1e-6)
        assertEquals(1.0, r.bottom.toDouble(), 1e-6)
    }

    @Test
    fun `横屏图裁左右（水平满铺垂直居中）`() {
        // 图 4000x1000（4.0）比屏 1080x2400（0.45）宽 → 水平裁两侧。
        val r = CropMath.centerCropHint(4000, 1000, 1080, 2400)
        val visibleRatio = (r.width * 4000f) / (r.height * 1000f)
        assertEquals(1080f / 2400.0, visibleRatio.toDouble(), 1e-6)
        assertEquals("左右对称", r.left.toDouble(), 1f - r.right.toDouble(), 1e-6)
        assertEquals(0.0, r.top.toDouble(), 1e-6)
        assertEquals(1.0, r.bottom.toDouble(), 1e-6)
    }

    @Test
    fun `竖长图裁上下（垂直满铺水平居中）`() {
        // 图 1000x4000（0.25）比屏 1080x2400（0.45）更瘦 → 垂直裁上下。
        val r = CropMath.centerCropHint(1000, 4000, 1080, 2400)
        val visibleRatio = (r.width * 1000f) / (r.height * 4000f)
        assertEquals(1080f / 2400.0, visibleRatio.toDouble(), 1e-6)
        assertEquals("上下对称", r.top.toDouble(), 1f - r.bottom.toDouble(), 1e-6)
        assertEquals(0.0, r.left.toDouble(), 1e-6)
        assertEquals(1.0, r.right.toDouble(), 1e-6)
    }

    @Test
    fun `方图在竖屏上水平裁两侧（水平满铺）`() {
        val r = CropMath.centerCropHint(1000, 1000, 1080, 2400)
        assertEquals(0.0, r.top.toDouble(), 1e-6)
        assertEquals(1.0, r.bottom.toDouble(), 1e-6)
        assertTrue("方图必须水平裁两侧", r.left > 0f && r.right < 1f)
        assertEquals("左右对称", r.left.toDouble(), (1f - r.right).toDouble(), 1e-6)
    }

    @Test
    fun `退化输入回落全图（不猜比例）`() {
        val r = CropMath.centerCropHint(0, 100, 1080, 2400)
        assertEquals(1.0, r.width.toDouble(), 1e-6)
        assertEquals(1.0, r.height.toDouble(), 1e-6)
        assertEquals(1f, CropMath.centerCropHint(100, 0, 0, 0).width, 1e-6f)
    }

    @Test
    fun `反转矩形被拒绝（构造即校验）`() {
        val thrown = org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            CropMath.CropRect(0.6f, 0f, 0.4f, 1f)
        }
        assertTrue(thrown.message!!.isNotEmpty())
    }

    @Test
    fun `inSampleSize 为 2 的幂且不放大`() {
        assertEquals(1, CropMath.inSampleSize(1080, 1440))
        assertEquals(1, CropMath.inSampleSize(1440, 1440))
        assertEquals(2, CropMath.inSampleSize(2880, 1440))
        assertEquals(4, CropMath.inSampleSize(8192, 1440))
        assertEquals(1, CropMath.inSampleSize(0, 1440))
        assertEquals(1, CropMath.inSampleSize(100, 0))
    }
}
