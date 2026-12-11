package com.abyss.tools.core.common.background

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * N-BG-007 FR-007/FR-008 · 资产归一器单测（§10.1 归一映射族）。
 *
 * 7 项白名单 MIME → kind / ext 往返一致；posterRoute 按归一 mime 分派，
 * 旧清单 `MPKG_MEDIA` 资产按 mime 兼容（AC-013 核心断言）。
 */
class AssetNormalizerTest {

    @Test
    fun `kindOf 七项白名单归一一致`() {
        assertEquals("IMAGE", AssetNormalizer.kindOf("image/jpeg"))
        assertEquals("IMAGE", AssetNormalizer.kindOf("image/png"))
        assertEquals("IMAGE", AssetNormalizer.kindOf("image/webp"))
        assertEquals("IMAGE", AssetNormalizer.kindOf("image/heif"))
        assertEquals("ANIMATED_IMAGE", AssetNormalizer.kindOf("image/gif"))
        assertEquals("VIDEO", AssetNormalizer.kindOf("video/mp4"))
        assertEquals("VIDEO", AssetNormalizer.kindOf("video/webm"))
    }

    @Test
    fun `extOf 归一落盘扩展名（含 m4v_同型归一）`() {
        assertEquals("jpg", AssetNormalizer.extOf("image/jpeg"))
        assertEquals("png", AssetNormalizer.extOf("image/png"))
        assertEquals("webp", AssetNormalizer.extOf("image/webp"))
        assertEquals("heif", AssetNormalizer.extOf("image/heif"))
        assertEquals("gif", AssetNormalizer.extOf("image/gif"))
        assertEquals("mp4", AssetNormalizer.extOf("video/mp4"))
        assertEquals("webm", AssetNormalizer.extOf("video/webm"))
        assertEquals("bin", AssetNormalizer.extOf("application/octet-stream"))
    }

    @Test
    fun `posterRoute 按 mime 分派_静态与动态`() {
        assertEquals(
            AssetNormalizer.PosterRoute.STILL,
            AssetNormalizer.posterRoute("IMAGE", "image/png"),
        )
        assertEquals(
            AssetNormalizer.PosterRoute.ANIMATED_FIRST_FRAME,
            AssetNormalizer.posterRoute("ANIMATED_IMAGE", "image/gif"),
        )
        assertEquals(
            AssetNormalizer.PosterRoute.VIDEO_FRAME,
            AssetNormalizer.posterRoute("VIDEO", "video/mp4"),
        )
        assertEquals(
            AssetNormalizer.PosterRoute.VIDEO_FRAME,
            AssetNormalizer.posterRoute("VIDEO", "video/webm"),
        )
    }

    @Test
    fun `动态 WEBP 按 kind 兜底区分（mime 同型）`() {
        assertEquals(
            AssetNormalizer.PosterRoute.ANIMATED_FIRST_FRAME,
            AssetNormalizer.posterRoute("ANIMATED_IMAGE", "image/webp"),
        )
        assertEquals(
            AssetNormalizer.PosterRoute.STILL,
            AssetNormalizer.posterRoute("IMAGE", "image/webp"),
        )
    }

    @Test
    fun `旧清单 MPKG_MEDIA 按 mime 兼容分派（AC-013）`() {
        // R-06 修复核心：MPKG_MEDIA + video/mp4 旧资产走视频抽帧（不再落
        // BitmapFactory else 分支返回 null）。
        assertEquals(
            AssetNormalizer.PosterRoute.VIDEO_FRAME,
            AssetNormalizer.posterRoute("MPKG_MEDIA", "video/mp4"),
        )
        assertEquals(
            AssetNormalizer.PosterRoute.ANIMATED_FIRST_FRAME,
            AssetNormalizer.posterRoute("MPKG_MEDIA", "image/gif"),
        )
        assertEquals(
            AssetNormalizer.PosterRoute.STILL,
            AssetNormalizer.posterRoute("MPKG_MEDIA", "image/png"),
        )
    }

    @Test
    fun `未知 mime 兜底 STILL 不崩溃`() {
        assertEquals(
            AssetNormalizer.PosterRoute.STILL,
            AssetNormalizer.posterRoute("IMAGE", "application/octet-stream"),
        )
    }
}
