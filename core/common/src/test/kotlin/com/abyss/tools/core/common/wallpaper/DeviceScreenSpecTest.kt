package com.abyss.tools.core.common.wallpaper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * N-WP-007（第七轮方案 §4.2）· DeviceScreenSpec 单一坐标系单测（P2b）。
 *
 * 覆盖：比例推导、fail-closed 构造、字段校验拒绝、FALLBACK 兜底语义。
 */
class DeviceScreenSpecTest {

    @Test
    fun `比例推导 - 常见机型档`() {
        // 20:9 级（412 x 916 ≈ 0.45）
        assertEquals(412f / 916f, DeviceScreenSpec(412, 916).aspect)
        // 折叠展开 4:3 档（约 0.75）
        assertTrue(DeviceScreenSpec(906, 1212).aspect > 0.74f && DeviceScreenSpec(906, 1212).aspect < 0.76f)
        // 横屏（W > H 时比例 > 1）
        assertTrue(DeviceScreenSpec(916, 412).aspect > 1f)
    }

    @Test
    fun `fromBounds 正常值透传`() {
        val spec = DeviceScreenSpec.fromBounds(
            logicalW = 1080 / 2,
            logicalH = 2400 / 2,
            statusBarDp = 28,
            navBarDp = 12,
            cornerDp = 20,
            hasCutout = true,
        )
        assertEquals(540, spec.logicalW)
        assertEquals(1200, spec.logicalH)
        assertEquals(28, spec.statusBarDp)
        assertEquals(12, spec.navBarDp)
        assertEquals(20, spec.cornerDp)
        assertTrue(spec.hasCutout)
    }

    @Test
    fun `fromBounds 非正值 fail-closed 回落 FALLBACK`() {
        assertEquals(DeviceScreenSpec.FALLBACK, DeviceScreenSpec.fromBounds(logicalW = 0, logicalH = 916))
        assertEquals(DeviceScreenSpec.FALLBACK, DeviceScreenSpec.fromBounds(logicalW = 412, logicalH = -1))
        assertEquals(DeviceScreenSpec.FALLBACK, DeviceScreenSpec.fromBounds(412, 916, statusBarDp = -5))
        assertEquals(DeviceScreenSpec.FALLBACK, DeviceScreenSpec.fromBounds(412, 916, navBarDp = -1))
        assertEquals(DeviceScreenSpec.FALLBACK, DeviceScreenSpec.fromBounds(412, 916, cornerDp = 0))
    }

    @Test
    fun `直接构造非法值 require 拒绝`() {
        // fromBounds 是兜底入口；直接构造给错值必须显式失败（fail-fast，
        // 不静默产出非法坐标系）—— 两个入口分工：UI 层永远走 fromBounds。
        listOf(
            { DeviceScreenSpec(logicalW = 0, logicalH = 916) },
            { DeviceScreenSpec(logicalW = 412, logicalH = 0) },
            { DeviceScreenSpec(412, 916, statusBarDp = -1) },
            { DeviceScreenSpec(412, 916, cornerDp = 0) },
        ).forEach { block ->
            try {
                block()
                throw AssertionError("非法构造必须抛 IllegalArgumentException")
            } catch (expected: IllegalArgumentException) {
                // 预期路径
            }
        }
    }

    @Test
    fun `FALLBACK 比例在二十比九级域内`() {
        val fallback = DeviceScreenSpec.FALLBACK
        assertNotNull(fallback)
        // W/H（竖屏 20:9 档）≈ 9/20 = 0.45：aspect×20 ≈ 9.0
        assertTrue("aspect=${fallback.aspect}", fallback.aspect > 0.44f && fallback.aspect < 0.46f)
        assertTrue("aspect*20=${fallback.aspect * 20f}", fallback.aspect * 20f in 8.9f..9.1f)
    }

    @Test
    fun `等值比较与拷贝语义`() {
        val a = DeviceScreenSpec.fromBounds(412, 916)
        val b = DeviceScreenSpec.fromBounds(412, 916)
        assertEquals(a, b)
        // hasCutout 不影响几何（仅示意），但参与实例等值（数据类全字段）
        assertTrue(a != a.copy(hasCutout = true))
    }
}
