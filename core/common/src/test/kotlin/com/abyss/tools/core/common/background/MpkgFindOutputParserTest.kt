package com.abyss.tools.core.common.background

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * N-BG-009 FR-013（通道 C）· find 输出纯解析单测。
 *
 * 纪律：输出只是数据 —— 含空格 / 中文 / 注入样字符串均按整行处理，
 * 解析器不产生任何命令拼接（SEC-003）。
 */
class MpkgFindOutputParserTest {

    @Test
    fun `常规输出逐行解析`() {
        val out = """
            /sdcard/Download/3422426571.mpkg
            /sdcard/baidu/x.mas.mpkg
        """.trimIndent()
        assertEquals(
            listOf("/sdcard/Download/3422426571.mpkg", "/sdcard/baidu/x.mas.mpkg"),
            MpkgFindOutputParser.parsePaths(out),
        )
    }

    @Test
    fun `含空格与中文路径保留`() {
        val out = "/sdcard/我的 壁纸/深 渊 包.mpkg\n"
        assertEquals(1, MpkgFindOutputParser.parsePaths(out).size)
    }

    @Test
    fun `空行与 CRLF 兼容`() {
        val out = "/a/a.mpkg\r\n\r\n/b/b.mpkg\r\n"
        assertEquals(listOf("/a/a.mpkg", "/b/b.mpkg"), MpkgFindOutputParser.parsePaths(out))
    }

    @Test
    fun `非 mpkg 后缀过滤`() {
        val out = "/a/a.zip\n/b/b.mpkg\n/c/c.apk\nrm -rf /\n"
        assertEquals(listOf("/b/b.mpkg"), MpkgFindOutputParser.parsePaths(out))
    }

    @Test
    fun `含控制字符行丢弃`() {
        val out = "/a/a.mpkg\u0000evil\n/b/b.mpkg\n"
        assertEquals(listOf("/b/b.mpkg"), MpkgFindOutputParser.parsePaths(out))
    }

    @Test
    fun `注入样字符串仅作数据不执行`() {
        val out = "\$(rm -rf /).mpkg\n`reboot`.mpkg\n"
        val paths = MpkgFindOutputParser.parsePaths(out)
        assertEquals(2, paths.size)
        // 解析结果是路径字符串本身，无任何拼接 / 执行面。
        assertTrue(paths[0] == "\$(rm -rf /).mpkg")
    }

    @Test
    fun `超长行丢弃（PATH_MAX 口径）`() {
        val long = "/" + "a".repeat(MpkgFindOutputParser.MAX_PATH_CHARS) + ".mpkg"
        assertEquals(0, MpkgFindOutputParser.parsePaths(long).size)
    }

    @Test
    fun `重复路径去重`() {
        val out = "/a/a.mpkg\n/a/a.mpkg\n/a/A.MPKG\n"
        assertEquals(listOf("/a/a.mpkg", "/a/A.MPKG"), MpkgFindOutputParser.parsePaths(out))
    }

    @Test
    fun `大写后缀同口径入列`() {
        assertEquals(listOf("/a/A.MPKG"), MpkgFindOutputParser.parsePaths("/a/A.MPKG\n"))
    }

    @Test
    fun `上限截断`() {
        val out = (1..10).joinToString("\n") { "/p/$it.mpkg" }
        assertEquals(3, MpkgFindOutputParser.parsePaths(out, maxPaths = 3).size)
    }

    @Test
    fun `空输出与纯空白输出为空表`() {
        assertTrue(MpkgFindOutputParser.parsePaths("").isEmpty())
        assertTrue(MpkgFindOutputParser.parsePaths("\n \n").isEmpty())
        assertFalse(MpkgFindOutputParser.parsePaths("/a/a.mpkg").isEmpty())
    }
}
