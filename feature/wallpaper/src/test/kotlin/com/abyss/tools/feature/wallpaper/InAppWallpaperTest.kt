package com.abyss.tools.feature.wallpaper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * N-WP-002 / N-WP-009 v3 · 自定义壁纸裁决逻辑纯 JVM 单测：渲染三重闸门 /
 * 蒙层双档 / MIME → 素材类型 / 存储契约 / 常量口径 —— 零 android 依赖
 * （ARC-008 边界纪律），渲染本体（Compose / BitmapFactory /
 * MediaMetadataRetriever）由真机肉眼验收，不进单测。
 */
class InAppWallpaperTest {

    // ── inAppWallpaperRendered（三重闸门决策表）──────────────────────────

    @Test
    fun `开关关闭永不渲染`() {
        assertFalse(inAppWallpaperRendered(enabled = false, mono = false, dynamicBackgroundActive = false))
        assertFalse(inAppWallpaperRendered(enabled = false, mono = true, dynamicBackgroundActive = true))
    }

    @Test
    fun `Mono 主题自动停用 零色相纪律`() {
        assertFalse(inAppWallpaperRendered(enabled = true, mono = true, dynamicBackgroundActive = false))
    }

    @Test
    fun `动态背景在位时让位 优先级裁决`() {
        assertFalse(inAppWallpaperRendered(enabled = true, mono = false, dynamicBackgroundActive = true))
    }

    @Test
    fun `三闸门全开才渲染`() {
        assertTrue(inAppWallpaperRendered(enabled = true, mono = false, dynamicBackgroundActive = false))
    }

    // ── inAppWallpaperScrim（蒙层双档）────────────────────────────────────

    @Test
    fun `深色主题轻蒙层 浅色主题默认 0_25 可调`() {
        assertEquals(0.12f, inAppWallpaperScrim(darkTheme = true), 1e-6f)
        // DC-019（FR-006 / AC-004）：浅色默认 0.25（旧 0.7 硬编码洗白
        // 根治 —— S1 根因），AbyssRoot 从设置读入传参可调 0..0.75。
        assertEquals(0.25f, inAppWallpaperScrim(darkTheme = false), 1e-6f)
        assertEquals(0.5f, inAppWallpaperScrim(darkTheme = false, lightScrim = 0.5f), 1e-6f)
        // 越界钳制（fail-closed 值域，与 DC-013 scrim 硬顶同口径）。
        assertEquals(0.75f, inAppWallpaperScrim(darkTheme = false, lightScrim = 0.9f), 1e-6f)
        // 浅色默认仍重于深色（正文对比度方向性，不能倒挂）。
        assertTrue(inAppWallpaperScrim(darkTheme = false) > inAppWallpaperScrim(darkTheme = true))
    }

    // ── wallpaperKindOfMime（N-WP-009 v3：相册素材类型裁决）──────────────

    @Test
    fun `图片 MIME 解析为图片素材`() {
        assertEquals(WallpaperKind.IMAGE, wallpaperKindOfMime("image/png"))
        assertEquals(WallpaperKind.IMAGE, wallpaperKindOfMime("image/jpeg"))
        assertEquals(WallpaperKind.IMAGE, wallpaperKindOfMime("IMAGE/WEBP"))
    }

    @Test
    fun `视频 MIME 解析为视频素材`() {
        assertEquals(WallpaperKind.VIDEO, wallpaperKindOfMime("video/mp4"))
        assertEquals(WallpaperKind.VIDEO, wallpaperKindOfMime("VIDEO/WEBM"))
    }

    @Test
    fun `非媒体与空值 fail_closed 拒绝`() {
        assertNull(wallpaperKindOfMime(null))
        assertNull(wallpaperKindOfMime("application/pdf"))
        assertNull(wallpaperKindOfMime("text/plain"))
        assertNull(wallpaperKindOfMime(""))
    }

    // ── WallpaperKind 存储契约（fail-closed 不猜测）──────────────────────

    @Test
    fun `素材类型存取往返 未知值回落 null`() {
        assertEquals(WallpaperKind.IMAGE, WallpaperKind.fromStorage("image"))
        assertEquals(WallpaperKind.VIDEO, WallpaperKind.fromStorage("video"))
        assertNull(WallpaperKind.fromStorage(null))
        assertNull(WallpaperKind.fromStorage("theme")) // 旧光斑主题键残留：不冒充素材
        assertNull(WallpaperKind.fromStorage(""))
    }

    // ── 常量口径（生效链不变量）──────────────────────────────────────────

    @Test
    fun `视频帧间隔 30fps 与玻璃采样 4fps 口径对齐`() {
        assertEquals(33L, WALLPAPER_FRAME_INTERVAL_MS)
        assertEquals(250L, GLASS_SAMPLE_INTERVAL_MS)
        // DC-019（FR-005）：采样档默认 2（1 高清 / 2 默认 / 3 性能）。
        assertEquals(2, DEFAULT_GLASS_SNAPSHOT_SCALE)
    }
}
