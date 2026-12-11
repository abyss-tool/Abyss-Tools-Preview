package com.abyss.tools.core.common

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * AdaptiveIconCrop 纯 JVM 单测（N-ICON-002 AC-002）：
 * 横 / 竖 / 方三态居中裁方 + 采样上限落点区间。
 */
class AdaptiveIconCropTest {

    // ── 居中裁方 ──────────────────────────────────────────────

    @Test
    fun `横图居中裁方（短边为边长，水平居中）`() {
        assertArrayEquals(intArrayOf(250, 0, 750, 500), AdaptiveIconCrop.cropRect(1000, 500))
    }

    @Test
    fun `竖图居中裁方（短边为边长，垂直居中）`() {
        assertArrayEquals(intArrayOf(0, 250, 500, 750), AdaptiveIconCrop.cropRect(500, 1000))
    }

    @Test
    fun `方图零偏移（原样直读）`() {
        assertArrayEquals(intArrayOf(0, 0, 400, 400), AdaptiveIconCrop.cropRect(400, 400))
    }

    @Test
    fun `奇数尺寸偏移取整（向下取整不越界）`() {
        // 1001×500 → side=500，left=(1001-500)/2=250，right=750 < 1001 ✓
        assertArrayEquals(intArrayOf(250, 0, 750, 500), AdaptiveIconCrop.cropRect(1001, 500))
    }

    @Test
    fun `非正入参 fail-closed 全零矩形（不抛）`() {
        assertArrayEquals(intArrayOf(0, 0, 0, 0), AdaptiveIconCrop.cropRect(0, 100))
        assertArrayEquals(intArrayOf(0, 0, 0, 0), AdaptiveIconCrop.cropRect(-1, -1))
    }

    // ── 采样上限 ──────────────────────────────────────────────

    @Test
    fun `小图不采样（原尺寸直读）`() {
        assertEquals(1, AdaptiveIconCrop.sampleSize(512, 512))
        assertEquals(1, AdaptiveIconCrop.sampleSize(600, 400))
        assertEquals(1, AdaptiveIconCrop.sampleSize(100, 100))
    }

    @Test
    fun `大图采样落点区间不小于上限且不足两倍上限`() {
        // 4000×3000 → sample 4 → 1000×750
        assertEquals(4, AdaptiveIconCrop.sampleSize(4000, 3000))
        // 2000×2000 → sample 2 → 1000×1000
        assertEquals(2, AdaptiveIconCrop.sampleSize(2000, 2000))
        // 1024×512 → sample 2 → 512×256
        assertEquals(2, AdaptiveIconCrop.sampleSize(1024, 512))
        // 513×513 → sample 1 → 513×513（513/2=256 < 512 不够翻倍）
        assertEquals(1, AdaptiveIconCrop.sampleSize(513, 513))
    }

    @Test
    fun `非正入参 fail-closed 采样为 1（不抛，交解码通道报人话）`() {
        assertEquals(1, AdaptiveIconCrop.sampleSize(0, 100))
        assertEquals(1, AdaptiveIconCrop.sampleSize(-5, 100))
    }
}
