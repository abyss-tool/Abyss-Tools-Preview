package com.abyss.tools.core.common.background

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * N-BG-005 §5 · 轻量互动数学单测（视差归一化 / 夹取 / 坏传感器值）。
 */
class InteractionMathTest {

    @Test
    fun `视差偏移等于输入乘系数`() {
        val o = InteractionMath.parallaxOffset(0.5f, -0.25f, 0.08f)
        assertEquals(0.04f.toDouble(), o.x.toDouble(), 1e-6)
        assertEquals(-0.02f.toDouble(), o.y.toDouble(), 1e-6)
    }

    @Test
    fun `默认系数与 WallpaperScene 同口径`() {
        assertEquals(0.08f.toDouble(), InteractionMath.DEFAULT_PARALLAX_FACTOR.toDouble(), 1e-6)
        val o = InteractionMath.parallaxOffset(1f, 1f, InteractionMath.DEFAULT_PARALLAX_FACTOR)
        assertEquals(0.08f.toDouble(), o.x.toDouble(), 1e-6)
    }

    @Test
    fun `输入归一化到负一到一`() {
        val o = InteractionMath.parallaxOffset(10f, -10f, 0.1f)
        assertEquals(0.1f.toDouble(), o.x.toDouble(), 1e-6)
        assertEquals(-0.1f.toDouble(), o.y.toDouble(), 1e-6)
    }

    @Test
    fun `NaN 系数回落默认不进入渲染层`() {
        val o = InteractionMath.parallaxOffset(1f, 1f, Float.NaN)
        assertEquals(InteractionMath.DEFAULT_PARALLAX_FACTOR.toDouble(), o.x.toDouble(), 1e-6)
    }

    @Test
    fun `负系数按默认处理（不放大）`() {
        val o = InteractionMath.parallaxOffset(1f, 0f, -0.5f)
        assertEquals(InteractionMath.DEFAULT_PARALLAX_FACTOR.toDouble(), o.x.toDouble(), 1e-6)
    }

    @Test
    fun `系数夹取上限 0_2`() {
        val o = InteractionMath.parallaxOffset(1f, 1f, 0.9f)
        assertEquals(0.2f.toDouble(), o.x.toDouble(), 1e-6)
        assertEquals(0.2f.toDouble(), o.y.toDouble(), 1e-6)
    }

    @Test
    fun `clampOffset 夹取防拉空`() {
        val clamped = InteractionMath.clampOffset(
            InteractionMath.Offset2D(5f, -5f),
            maxAbs = 0.15f,
        )
        assertEquals(0.15f.toDouble(), clamped.x.toDouble(), 1e-6)
        assertEquals(-0.15f.toDouble(), clamped.y.toDouble(), 1e-6)
    }

    @Test
    fun `弧度归一化线性映射`() {
        assertEquals(0f.toDouble(), InteractionMath.normalizeTilt(0f).toDouble(), 1e-6)
        assertEquals(1f.toDouble(), InteractionMath.normalizeTilt(Math.PI.toFloat() / 2f).toDouble(), 1e-6)
        assertEquals(-1f.toDouble(), InteractionMath.normalizeTilt(-Math.PI.toFloat() / 2f).toDouble(), 1e-6)
        assertEquals("越界夹取", 1.0, InteractionMath.normalizeTilt(10f).toDouble(), 1e-6)
    }

    @Test
    fun `NaN 与无穷归零（传感器坏值不进渲染层）`() {
        assertEquals(0f.toDouble(), InteractionMath.normalizeTilt(Float.NaN).toDouble(), 1e-6)
        assertEquals(0f.toDouble(), InteractionMath.normalizeTilt(Float.POSITIVE_INFINITY).toDouble(), 1e-6)
    }

    @Test
    fun `静默期判定`() {
        assertTrue(
            InteractionMath.isIdle(InteractionMath.Offset2D(0.0005f, -0.0004f)),
        )
        assertFalse(
            InteractionMath.isIdle(InteractionMath.Offset2D(0.01f, 0f)),
        )
    }
}
