package com.abyss.tools.core.appearance

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * N-WP-003 变更记录 0.2 · [AppearanceImageCache.promoteTmp] 时序回归。
 *
 * 缺陷锚点（v0.11.66 必现「缓存写入失败，请重试」）：旧时序在 rename
 * 前 [AppearanceImageCache.clear] 清空整个目录 —— 刚写好的 `bg.tmp`
 * 被一并删除，`renameTo` 恒 false。本组用例钉死正确时序：
 * tmp 落位前只清**其余**旧背景，tmp 本身绝不被误删。
 */
class AppearanceImageCachePromoteTest {

    @get:Rule
    val tmpFolder = TemporaryFolder()

    private fun writeTmp(dir: File, payload: ByteArray): File =
        File(dir, "bg.tmp").apply { writeBytes(payload) }

    @Test
    fun `tmp 落位为新背景且回收 tmp`() {
        val dir = tmpFolder.newFolder("appearance")
        val payload = byteArrayOf(1, 2, 3, 4)
        writeTmp(dir, payload)

        val dst = AppearanceImageCache.promoteTmp(dir, "png")

        assertEquals("bg.png", dst.name)
        assertArrayEquals(payload, dst.readBytes())
        assertFalse("tmp 落位后必须被回收", File(dir, "bg.tmp").exists())
    }

    @Test
    fun `旧背景被清除且 tmp 不被误删（缺陷回归主用例）`() {
        val dir = tmpFolder.newFolder("appearance")
        val stale = File(dir, "bg.jpg").apply { writeBytes(byteArrayOf(9, 9)) }
        val payload = byteArrayOf(7, 7, 7)
        writeTmp(dir, payload)

        val dst = AppearanceImageCache.promoteTmp(dir, "png")

        // 旧背景（换扩展名）必须清掉 —— cachedFile() 单文件语义
        assertFalse("旧背景文件必须被清除", stale.exists())
        // tmp 内容完整落位 —— 证明清目录阶段没有误删 tmp（旧缺陷形态）
        assertArrayEquals(payload, dst.readBytes())
        assertEquals(listOf("bg.png"), dir.listFiles()!!.map { it.name })
    }

    @Test
    fun `同扩展名覆盖式替换`() {
        val dir = tmpFolder.newFolder("appearance")
        File(dir, "bg.png").apply { writeBytes(byteArrayOf(0, 0)) }
        writeTmp(dir, byteArrayOf(5, 5))

        val dst = AppearanceImageCache.promoteTmp(dir, "png")

        assertArrayEquals(byteArrayOf(5, 5), dst.readBytes())
        assertEquals(1, dir.listFiles()!!.size)
    }

    @Test
    fun `tmp 缺失时人话失败（fail-closed 不落半成品）`() {
        val dir = tmpFolder.newFolder("appearance")
        File(dir, "bg.jpg").apply { writeBytes(byteArrayOf(1)) }

        val failure = runCatching { AppearanceImageCache.promoteTmp(dir, "png") }
            .exceptionOrNull()

        assertTrue("tmp 缺失必须失败", failure is IllegalStateException)
        assertEquals("缓存写入失败，请重试", failure?.message)
        assertFalse("失败时不得留下半成品", File(dir, "bg.png").exists())
    }
}
