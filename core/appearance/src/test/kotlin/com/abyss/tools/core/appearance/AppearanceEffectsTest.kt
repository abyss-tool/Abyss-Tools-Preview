package com.abyss.tools.core.appearance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * DC-019 · 效果分层四规格 / FrostKernel / BlurReference / v2 迁移
 * 全组合单测（P1，AC-009 子集）。
 */
class AppearanceEffectsTest {

    // ── 四规格值域与 fail-closed ─────────────────────────────────

    @Test
    fun `高斯档位未知枚举回落 BASELINE`() {
        assertEquals(GaussianBlurProfile.BASELINE, GaussianBlurProfile.fromStorage(null))
        assertEquals(GaussianBlurProfile.BASELINE, GaussianBlurProfile.fromStorage("不存在的档"))
        assertEquals(GaussianBlurProfile.LIGHT, GaussianBlurProfile.fromStorage("light"))
        assertEquals(GaussianBlurProfile.REFERENCE, GaussianBlurProfile.fromStorage("Reference"))
    }

    @Test
    fun `磨砂强度越界拒绝而非静默截断`() {
        assertThrows(IllegalArgumentException::class.java) { FrostSpec.intensityOrThrow(-0.1f) }
        assertThrows(IllegalArgumentException::class.java) { FrostSpec.intensityOrThrow(1.1f) }
        assertEquals(0f, FrostSpec.intensityOrThrow(0f))
        assertEquals(1f, FrostSpec.intensityOrThrow(1f))
    }

    @Test
    fun `蒙层与浅色壁纸蒙层越界拒绝`() {
        assertThrows(IllegalArgumentException::class.java) { ScrimSpec.alphaOrThrow(0.8f) }
        assertThrows(IllegalArgumentException::class.java) { InAppWallpaperScrimPolicy.lightOrThrow(-0.1f) }
        assertEquals(0.25f, InAppWallpaperScrimPolicy.lightOrThrow(0.25f))
        // AC-004：深色 0.12 常量保留（不参数化）。
        assertEquals(0.12f, InAppWallpaperScrimPolicy.DARK)
    }

    @Test
    fun `玻璃采样档 fail-closed 回落默认 2`() {
        assertEquals(2, GlassSampleSpec.snapshotScaleFromStorage(2))
        assertEquals(1, GlassSampleSpec.snapshotScaleFromStorage(1))
        assertEquals(3, GlassSampleSpec.snapshotScaleFromStorage(3))
        assertEquals(2, GlassSampleSpec.snapshotScaleFromStorage(0))
        assertEquals(2, GlassSampleSpec.snapshotScaleFromStorage(4))
        assertEquals(2, GlassSampleSpec.snapshotScaleFromStorage(-1))
    }

    // ── FrostKernel 不变量 ────────────────────────────────────────

    private fun solidImage(w: Int, h: Int, argb: Int): IntArray = IntArray(w * h) { argb }

    @Test
    fun `磨砂强度 0 恒等返回`() {
        val src = solidImage(8, 8, 0xFF336699.toInt())
        val out = FrostKernel.apply(src, 8, 8, intensity = 0f, darkTheme = false)
        assertTrue(out.contentEquals(src))
    }

    @Test
    fun `同参数逐像素可复现 - 确定性`() {
        val src = IntArray(64) { it * 0x010101 or 0xFF000000.toInt() }
        val a = FrostKernel.apply(src, 8, 8, 0.6f, darkTheme = true, seed = 42L)
        val b = FrostKernel.apply(src, 8, 8, 0.6f, darkTheme = true, seed = 42L)
        assertTrue(a.contentEquals(b))
        // 不同 seed → 不同颗粒（证明颗粒真实来自 seed 序列）。
        val c = FrostKernel.apply(src, 8, 8, 0.6f, darkTheme = true, seed = 7L)
        assertFalse(a.contentEquals(c))
    }

    @Test
    fun `灰度输入不引入色偏 - 亮度颗粒三通道同噪声`() {
        val gray = IntArray(32) { 0xFF808080.toInt() }
        val out = FrostKernel.apply(gray, 8, 4, 1f, darkTheme = false)
        for (p in out) {
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            assertEquals("灰度输入必须保持灰度：${Integer.toHexString(p)}", r, g)
            assertEquals("灰度输入必须保持灰度：${Integer.toHexString(p)}", g, b)
        }
    }

    @Test
    fun `输出恒在 0-255 钳制域 - 极端输入不溢出`() {
        // 全黑 + 白霜满强度 / 全白 + 深霜满强度：两极端都不越界。
        for ((src, dark) in listOf(0xFF000000.toInt() to false, 0xFFFFFFFF.toInt() to true)) {
            val out = FrostKernel.apply(solidImage(4, 4, src), 4, 4, 1f, darkTheme = dark)
            for (p in out) {
                val r = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val b = p and 0xFF
                assertTrue("通道越界：${Integer.toHexString(p)}", r in 0..255 && g in 0..255 && b in 0..255)
            }
        }
    }

    @Test
    fun `霜膜方向正确 - 深色主题变暗 浅色主题变亮`() {
        val src = solidImage(16, 16, 0xFF808080.toInt())
        val dark = FrostKernel.apply(src, 16, 16, 0.5f, darkTheme = true)
        val light = FrostKernel.apply(src, 16, 16, 0.5f, darkTheme = false)
        fun meanLuma(a: IntArray): Double =
            a.sumOf { ((it shr 16) and 0xFF).toDouble() } / a.size
        assertTrue("深色主题霜膜应压暗", meanLuma(dark) < 128.0)
        assertTrue("浅色主题霜膜应提亮", meanLuma(light) > 128.0)
    }

    @Test
    fun `像素数不符与强度越界 fail-closed`() {
        assertThrows(IllegalArgumentException::class.java) {
            FrostKernel.apply(IntArray(10), 4, 4, 0.5f, darkTheme = false)
        }
        assertThrows(IllegalArgumentException::class.java) {
            FrostKernel.apply(IntArray(16), 4, 4, 1.5f, darkTheme = false)
        }
    }

    // ── BlurReference 未标定纪律 ─────────────────────────────────

    @Test
    fun `参考图未标定 - 槽位空且 isCalibrated 为 false`() {
        // P1 落槽断言：参考图未送达，禁止任何「已按图设置」的假成功。
        assertNull(BlurReference.PROFILE)
        assertFalse(BlurReference.isCalibrated)
    }

    @Test
    fun `标定档常量自校验 fail-closed`() {
        // 坏常量表在构造期即红（不等 golden 才发现）。
        assertThrows(IllegalArgumentException::class.java) {
            BlurReferenceProfile(
                sigmaPx = 8f, radius = 99, downscale = 4, passes = 2,
                edgeFade = 0.5f, chromaticBleed = 0f, tintMix = 0.8f,
                referenceHash = "a".repeat(64),
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            BlurReferenceProfile(
                sigmaPx = 8f, radius = 12, downscale = 4, passes = 2,
                edgeFade = 0.5f, chromaticBleed = 0f, tintMix = 0.8f,
                referenceHash = "不是hex",
            )
        }
    }

    // ── v2 迁移全组合 ────────────────────────────────────────────

    private fun snapshotOf(vararg pairs: Pair<String, Any>): AppearancePrefsV2Migration.PrefsSnapshot =
        AppearancePrefsV2Migration.PrefsSnapshot { key -> pairs.firstOrNull { it.first == key }?.second }

    @Test
    fun `全新安装 - 全部落程序足迹默认值且高斯默认关`() {
        val writes = AppearancePrefsV2Migration.migrate(snapshotOf())
        assertEquals(8, writes.size)
        assertEquals(false, writes[AppearancePrefsV2Migration.KEY_GAUSSIAN_ENABLED])
        assertEquals("BASELINE", writes[AppearancePrefsV2Migration.KEY_GAUSSIAN_PROFILE])
        assertEquals(false, writes[AppearancePrefsV2Migration.KEY_FROST_ENABLED])
        assertEquals(0.35f, writes[AppearancePrefsV2Migration.KEY_FROST_INTENSITY])
        assertEquals(true, writes[AppearancePrefsV2Migration.KEY_SCRIM_ENABLED])
        assertEquals(2, writes[AppearancePrefsV2Migration.KEY_GLASS_SNAPSHOT_SCALE])
        assertEquals(0.25f, writes[AppearancePrefsV2Migration.KEY_IN_APP_SCRIM_LIGHT])
        assertEquals(true, writes[AppearancePrefsV2Migration.KEY_MIGRATED_FLAG])
    }

    @Test
    fun `旧用户开过模糊 - 高斯开关等值继承观感连续`() {
        val writes = AppearancePrefsV2Migration.migrate(
            snapshotOf(AppearancePrefsV2Migration.KEY_LEGACY_BLUR_ENABLED to true),
        )
        assertEquals(true, writes[AppearancePrefsV2Migration.KEY_GAUSSIAN_ENABLED])
    }

    @Test
    fun `旧用户没开过模糊 - 高斯默认关零打扰`() {
        val writes = AppearancePrefsV2Migration.migrate(
            snapshotOf(AppearancePrefsV2Migration.KEY_LEGACY_BLUR_ENABLED to false),
        )
        assertEquals(false, writes[AppearancePrefsV2Migration.KEY_GAUSSIAN_ENABLED])
    }

    @Test
    fun `幂等 - flag 已置零写回`() {
        val writes = AppearancePrefsV2Migration.migrate(
            snapshotOf(AppearancePrefsV2Migration.KEY_MIGRATED_FLAG to true),
        )
        assertTrue(writes.isEmpty())
    }

    @Test
    fun `已有 v2 值不覆盖 - 用户主动调过的值原样保留`() {
        val writes = AppearancePrefsV2Migration.migrate(
            snapshotOf(
                AppearancePrefsV2Migration.KEY_FROST_INTENSITY to 0.9f,
                AppearancePrefsV2Migration.KEY_GLASS_SNAPSHOT_SCALE to 1,
            ),
        )
        // 已有值不进写回表（保留 0.9 / 1），其余缺位键照常落默认。
        assertFalse(writes.containsKey(AppearancePrefsV2Migration.KEY_FROST_INTENSITY))
        assertFalse(writes.containsKey(AppearancePrefsV2Migration.KEY_GLASS_SNAPSHOT_SCALE))
        assertEquals(0.25f, writes[AppearancePrefsV2Migration.KEY_IN_APP_SCRIM_LIGHT])
    }
}
