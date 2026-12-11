package com.abyss.tools.core.appearance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 外观偏好契约语义测试（DC-013 · abyss-appearance-prefs-v1，纯 JVM）：
 * 默认值（全关闭，新增项零打扰）、未知枚举回落（fail-closed 读取侧）、
 * 越界拒绝（fail-closed 校验侧）、Mono 档强制灰度（ADR-013-C）。
 */
class AppearanceSettingsTest {

    // ── 默认值（N-WP-005 壁纸展示语义：彩色 · 轻蒙 0.1 · 磨砂关 ·
    // 裁切填满 · 居中零平移）────────────────────────────────

    @Test
    fun `默认值为彩色轻蒙层裁切填满且半径合法`() {
        val s = AppearanceSettings()
        assertFalse(s.enabled)
        assertEquals(null, s.imageUri)
        assertFalse(s.blur.enabled)
        assertEquals(BlurSpec.DEFAULT_RADIUS, s.blur.radius)
        assertEquals(BlurTarget.GLOBAL, s.blur.target)
        assertEquals(BlurQuality.BALANCED, s.blur.quality)
        assertEquals(0.1f, s.scrim, 0f)
        assertFalse(s.grayscale)
        assertEquals(1f, s.scale, 0f)
        assertEquals(WallpaperFit.CROP, s.fit)
        assertEquals(0f, s.offsetX, 0f)
        assertEquals(0f, s.offsetY, 0f)
    }

    // ── 未知枚举回落（读取侧 fail-closed，不静默当作成功）────────────

    @Test
    fun `未知 target 枚举回落 GLOBAL`() {
        assertEquals(BlurTarget.GLOBAL, BlurTarget.fromStorage("bogus"))
        assertEquals(BlurTarget.GLOBAL, BlurTarget.fromStorage(null))
        assertEquals(BlurTarget.BOTTOM_BAR, BlurTarget.fromStorage("BOTTOM_BAR"))
        assertEquals(BlurTarget.HEADER, BlurTarget.fromStorage("header"))
    }

    @Test
    fun `未知 quality 枚举回落 BALANCED`() {
        assertEquals(BlurQuality.BALANCED, BlurQuality.fromStorage("bogus"))
        assertEquals(BlurQuality.BALANCED, BlurQuality.fromStorage(null))
        assertEquals(BlurQuality.HIGH, BlurQuality.fromStorage("high"))
        assertEquals(BlurQuality.LOW, BlurQuality.fromStorage("LOW"))
    }

    @Test
    fun `未知 fit 枚举回落 CROP（N-WP-005）`() {
        assertEquals(WallpaperFit.CROP, WallpaperFit.fromStorage("bogus"))
        assertEquals(WallpaperFit.CROP, WallpaperFit.fromStorage(null))
        assertEquals(WallpaperFit.FIT, WallpaperFit.fromStorage("fit"))
        assertEquals(WallpaperFit.STRETCH, WallpaperFit.fromStorage("STRETCH"))
    }

    // ── 越界拒绝（校验侧 fail-closed：拒绝而非静默截断）──────────────

    @Test
    fun `radius 越界拒绝 —— 33 与负值均抛`() {
        assertThrows(IllegalArgumentException::class.java) { BlurSpec.radiusOrThrow(33) }
        assertThrows(IllegalArgumentException::class.java) { BlurSpec.radiusOrThrow(-1) }
        assertEquals(0, BlurSpec.radiusOrThrow(0))
        assertEquals(32, BlurSpec.radiusOrThrow(32))
    }

    @Test
    fun `scrim 越界拒绝`() {
        assertThrows(IllegalArgumentException::class.java) { AppearanceSettings.scrimOrThrow(-0.01f) }
        assertThrows(IllegalArgumentException::class.java) { AppearanceSettings.scrimOrThrow(0.76f) }
        assertEquals(0.75f, AppearanceSettings.scrimOrThrow(0.75f), 0f)
    }

    @Test
    fun `scale 越界拒绝（N-WP-004 扩域后）`() {
        assertThrows(IllegalArgumentException::class.java) { AppearanceSettings.scaleOrThrow(0.7f) }
        assertThrows(IllegalArgumentException::class.java) { AppearanceSettings.scaleOrThrow(3.1f) }
        assertEquals(3f, AppearanceSettings.scaleOrThrow(3f), 0f)
        assertEquals(1.4f, AppearanceSettings.scaleOrThrow(1.4f), 0f)
    }

    @Test
    fun `offset 越界拒绝（N-WP-005 平移域边界）`() {
        assertThrows(IllegalArgumentException::class.java) { AppearanceSettings.offsetOrThrow(-1.01f) }
        assertThrows(IllegalArgumentException::class.java) { AppearanceSettings.offsetOrThrow(1.01f) }
        assertEquals(-1f, AppearanceSettings.offsetOrThrow(-1f), 0f)
        assertEquals(0f, AppearanceSettings.offsetOrThrow(0f), 0f)
        assertEquals(1f, AppearanceSettings.offsetOrThrow(1f), 0f)
    }

    // ── Mono 档强制灰度（ADR-013-C：背景位图零色相）────────────────

    @Test
    fun `monoEnforced 开启时强制灰度，关闭时保持用户值`() {
        val s = AppearanceSettings(grayscale = false)
        assertTrue(s.monoEnforced(mono = true).grayscale)
        assertFalse(s.monoEnforced(mono = false).grayscale)
        // 已灰度的设置保持不变
        val g = AppearanceSettings(grayscale = true)
        assertTrue(g.monoEnforced(mono = true).grayscale)
    }

    // ── N-WP-006 · 存量蒙层迁移判定（等值迁移：程序足迹归零，用户偏好保留）──

    @Test
    fun `三个历史程序足迹值均触发迁移`() {
        assertTrue(legacyScrimMigrates(0.45f)) // ARC-013 初代默认（#155）
        assertTrue(legacyScrimMigrates(0.25f)) // N-WP-004 读取默认（2c9ad89）
        assertTrue(legacyScrimMigrates(0.2f)) // N-WP-004 入口落值（2c9ad89）
    }

    @Test
    fun `用户主动调整值与新默认不迁移 —— 偏好不被程序覆盖`() {
        // 新默认 / 新入口落值（N-WP-005 已落，不是迁移对象）
        assertFalse(legacyScrimMigrates(0.1f))
        assertFalse(legacyScrimMigrates(0f))
        // 用户拖动滑杆可落的任意档（非历史程序足迹）
        assertFalse(legacyScrimMigrates(0.15f))
        assertFalse(legacyScrimMigrates(0.3f))
        assertFalse(legacyScrimMigrates(0.5f))
        assertFalse(legacyScrimMigrates(0.75f))
        // 键缺失哨兵（仓储迁移用 NaN 表示「无存量值」）
        assertFalse(legacyScrimMigrates(Float.NaN))
    }
}
