package com.abyss.tools.feature.background

import com.abyss.tools.core.common.background.PkgmContract
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * N-WP-003 §5 · 包内壁纸图选取规则单测（纯 JVM，AC-002 / AC-003）。
 *
 * 规格锚点：IMAGE 条目按 dataSize 取最大者；零字节忽略；无图片 → null。
 */
class PkgmWallpaperPickTest {

    private fun image(path: String, size: Long) =
        PkgmContract.PkgmEntry(path, 0L, size, PkgmContract.EntryKind.IMAGE)

    @Test
    fun `最大图片条目胜出`() {
        val picked = pickWallpaperEntry(
            listOf(
                image("materials/bg.png", 2_400_000),
                image("preview.gif", 96_000),
                image("materials/icon.png", 12_000),
            ),
        )
        assertEquals("materials/bg.png", picked?.path)
    }

    @Test
    fun `previewgif 让位于更大的背景图`() {
        val picked = pickWallpaperEntry(
            listOf(image("preview.gif", 96_000), image("bg.jpg", 1_800_000)),
        )
        assertEquals("bg.jpg", picked?.path)
    }

    @Test
    fun `非图片条目不参与选取`() {
        val json = PkgmContract.PkgmEntry("project.json", 0L, 9_000_000, PkgmContract.EntryKind.JSON)
        val picked = pickWallpaperEntry(listOf(json, image("scene.png", 500_000)))
        assertEquals("scene.png", picked?.path)
    }

    @Test
    fun `零字节图片条目忽略`() {
        val picked = pickWallpaperEntry(listOf(image("empty.png", 0L)))
        assertNull(picked)
    }

    @Test
    fun `无图片条目返回空`() {
        val json = PkgmContract.PkgmEntry("project.json", 0L, 9_000_000, PkgmContract.EntryKind.JSON)
        assertNull(pickWallpaperEntry(listOf(json)))
        assertNull(pickWallpaperEntry(emptyList()))
    }

    @Test
    fun `扩展名归一`() {
        assertEquals("jpg", wallpaperExtension("a/b.jpeg"))
        assertEquals("jpg", wallpaperExtension("b.JPG"))
        assertEquals("gif", wallpaperExtension("preview.gif"))
        assertEquals("webp", wallpaperExtension("x.webp"))
        assertEquals("png", wallpaperExtension("y.png"))
        assertEquals("png", wallpaperExtension("noext"))
    }
}
