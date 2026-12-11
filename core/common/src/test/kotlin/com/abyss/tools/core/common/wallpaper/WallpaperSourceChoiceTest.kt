package com.abyss.tools.core.common.wallpaper

import com.abyss.tools.core.common.background.WallpaperSourceKind
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * N-BG-010（FR-010 · P4）· 总控卡四选一 + AUTO 单测。
 */
class WallpaperSourceChoiceTest {

    @Test
    fun `fromStorage 合法值往返`() {
        for (choice in WallpaperSourceChoice.entries) {
            assertEquals(choice, WallpaperSourceChoice.fromStorage(choice.storage))
        }
    }

    @Test
    fun `fromStorage 非法值 fail-closed 回落 AUTO`() {
        assertEquals(WallpaperSourceChoice.AUTO, WallpaperSourceChoice.fromStorage(null))
        assertEquals(WallpaperSourceChoice.AUTO, WallpaperSourceChoice.fromStorage(""))
        assertEquals(WallpaperSourceChoice.AUTO, WallpaperSourceChoice.fromStorage("视频壁纸"))
        assertEquals(WallpaperSourceChoice.AUTO, WallpaperSourceChoice.fromStorage("IN_APP"))
    }

    @Test
    fun `toKind 四选一映射正确 - AUTO 安全回落 NONE`() {
        assertEquals(WallpaperSourceKind.NONE, WallpaperSourceChoice.NONE.toKind())
        assertEquals(WallpaperSourceKind.STATIC_IMAGE, WallpaperSourceChoice.STATIC_IMAGE.toKind())
        assertEquals(WallpaperSourceKind.IN_APP_LIVE, WallpaperSourceChoice.IN_APP_LIVE.toKind())
        assertEquals(WallpaperSourceKind.DYNAMIC_MEDIA, WallpaperSourceChoice.DYNAMIC_MEDIA.toKind())
        assertEquals(WallpaperSourceKind.NONE, WallpaperSourceChoice.AUTO.toKind())
    }

    @Test
    fun `默认 AUTO - 存量用户零打扰`() {
        // 默认值 = AUTO（推导模式）：不干预三源开关，
        // requested 推导行为与现状逐字一致（P0 requestedOf）。
        assertEquals(WallpaperSourceChoice.AUTO, WallpaperSourceChoice.fromStorage(null))
    }
}
