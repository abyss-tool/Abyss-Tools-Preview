package com.abyss.tools.core.common.background

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** N-BG-011 · candidate ordering / fallback behaviour (pure JVM). */
class PkgmMediaPlannerTest {

    private fun entry(path: String, size: Long = 1024L): PkgmContract.PkgmEntry =
        PkgmContract.PkgmEntry(
            path = path,
            dataOffset = 0,
            dataSize = size,
            kind = PkgmContract.classify(path),
        )

    private fun header(
        width: Int,
        height: Int,
        video: Boolean = false,
        texFormat: Int = 0,
        imageFormat: Int = -1,
        decodedSize: Long = 0,
    ) = WallpaperTexDecoder.TexHeader(
        containerVersion = "TEXB0001",
        texFormat = texFormat,
        flags = if (video) 32 else 0,
        imageWidth = width,
        imageHeight = height,
        mipWidth = width,
        mipHeight = height,
        imageFormat = imageFormat,
        isVideo = video,
        isLz4 = false,
        payloadOffset = 100,
        payloadSize = 100,
        decompressedSize = decodedSize,
    )

    @Test
    fun `direct video is preferred over images`() {
        val video = entry("wallpaper.mp4", 2_000_000)
        val imageTex = entry("materials/hero.tex", 1_000_000)
        val plan = PkgmMediaPlanner.plan(
            listOf(imageTex, video),
            mapOf(imageTex.path to header(3840, 2160)),
        )
        assertEquals("wallpaper.mp4", plan.first().path)
        assertTrue(plan.first() is PkgmMediaPlanner.DirectVideo)
    }

    @Test
    fun `video tex is preferred over any static image`() {
        val image = entry("materials/hero.tex", 1_000_000)
        val video = entry("materials/video.tex", 500_000)
        val plan = PkgmMediaPlanner.plan(
            listOf(image, video),
            mapOf(
                image.path to header(7680, 4320),
                video.path to header(1920, 1080, video = true, decodedSize = 8_000_000),
            ),
        )
        assertTrue(plan.first() is PkgmMediaPlanner.TexVideo)
        assertEquals(video.path, plan.first().path)
    }

    @Test
    fun `main art texture beats preview and ui overlay`() {
        val main = entry("materials/background.tex", 1000)
        val preview = entry("preview.png", 1_000_000)
        val overlay = entry("ui/button.tex", 2_000_000)
        val tinyMask = entry("effects/mask.tex", 3_000_000)
        val plan = PkgmMediaPlanner.plan(
            listOf(overlay, preview, tinyMask, main),
            mapOf(
                main.path to header(1920, 1080),
                overlay.path to header(4096, 4096),
                tinyMask.path to header(4096, 4096, texFormat = 9),
            ),
        )
        assertEquals(main.path, plan.first().path)
        assertTrue(plan.first() is PkgmMediaPlanner.TexImage)
    }

    @Test
    fun `plain images remain a final fallback after tex images`() {
        val tex = entry("materials/a.tex", 1000)
        val png = entry("preview.png", 10_000_000)
        val plan = PkgmMediaPlanner.plan(
            listOf(png, tex),
            mapOf(tex.path to header(1920, 1080)),
        )
        assertEquals(tex.path, plan.first().path)
        assertEquals(png.path, plan.last().path)
    }

    @Test
    fun `unknown tex header is skipped without blocking other media`() {
        val brokenTex = entry("materials/broken.tex", 1000)
        val preview = entry("preview.jpg", 1000)
        val plan = PkgmMediaPlanner.plan(listOf(brokenTex, preview), emptyMap())
        assertEquals(1, plan.size)
        assertEquals(preview.path, plan.single().path)
    }
}
