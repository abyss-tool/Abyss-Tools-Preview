package com.abyss.tools.core.appearance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/**
 * 像素预算采样契约测试（N-WP-005 画质修复 · 纯 JVM）：
 * 预算内取最小采样（画质最大化）、超预算持续翻倍（内存硬上界）、
 * 小图零折损（sample=1 保留全部原始像素）、非法输入 fail-closed。
 */
class AppearanceSamplingTest {

    // 1080×2400 屏的预算（×2.5）—— 用作基准用例口径
    private val screenBudget = 1_080L * 2_400 * 5 / 2 // = 6_480_000

    @Test
    fun `预算内不降采样 —— 画质最大化`() {
        // 4.6M px ≤ 6.48M 预算：全分辨率（旧宽度单维循环会因宽度 1440 ≥
        // 1080 保持 sample=1，两法一致；此处钉住契约不再回退）
        assertEquals(1, pickSampleSize(1440, 3200, screenBudget))
        // 远低于预算的普通竖图
        assertEquals(1, pickSampleSize(1080, 1920, screenBudget))
    }

    @Test
    fun `超预算持续翻倍直到入预算`() {
        // 48M px：1→12M（超）→4→3M（入） ⇒ sample=4
        assertEquals(4, pickSampleSize(8000, 6000, screenBudget))
        // 12M px：sample=1 超 6.48M → 2（3M 入）⇒ sample=2
        assertEquals(2, pickSampleSize(4000, 3000, screenBudget))
        // 极端全景 20M px → sample=2（5M 入预算）
        assertEquals(2, pickSampleSize(20000, 1000, screenBudget))
    }

    @Test
    fun `小图零折损 —— 放大不可避免时保留全部像素`() {
        // 512×512（壁纸包预览档典型尺寸）与 1×1 极端防御：sample=1
        assertEquals(1, pickSampleSize(512, 512, screenBudget))
        assertEquals(1, pickSampleSize(1, 1, screenBudget))
    }

    @Test
    fun `预算下限收紧时也不死循环`() {
        // 预算收缩到极小：翻倍应终止于图能承受的最粗档（1×1 停）
        assertEquals(1, pickSampleSize(1, 1, 1L))
        // 2×1 图在预算 1：高度无法再折半 → 防御停（保持 1，宁超预算不折损到 0）
        assertEquals(1, pickSampleSize(2, 1, 1L))
        // 4×4 图在预算 1：可安全折半到 1×1 ⇒ sample=4
        assertEquals(4, pickSampleSize(4, 4, 1L))
    }

    @Test
    fun `非法输入 fail-closed（require 拒绝）`() {
        assertThrows(IllegalArgumentException::class.java) { pickSampleSize(0, 100, screenBudget) }
        assertThrows(IllegalArgumentException::class.java) { pickSampleSize(100, -1, screenBudget) }
        assertThrows(IllegalArgumentException::class.java) { pickSampleSize(100, 100, 0L) }
    }
}
