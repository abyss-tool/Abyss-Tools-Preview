package com.abyss.tools.core.preview

import com.abyss.tools.core.preview.contract.UnsafeArchiveException
import com.abyss.tools.core.preview.parser.ArchiveLimits
import com.abyss.tools.core.preview.parser.TarInspector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream

/** N-FPV-006 · tar / tar.gz 流式巡检测试。 */
object TarBuilder {

    fun header(name: String, size: Long, typeFlag: Byte = '0'.code.toByte()): ByteArray {
        val block = ByteArray(512)
        fun put(offset: Int, text: String, length: Int) {
            val bytes = text.toByteArray(Charsets.UTF_8)
            System.arraycopy(bytes, 0, block, offset, minOf(length, bytes.size))
        }
        put(0, name, 100)
        put(100, "0000644", 8)
        put(108, "0000000", 8)
        put(116, "0000000", 8)
        put(124, size.toString(8), 12)
        put(136, "00000000000", 12)
        block[148] = ' '.code.toByte()
        block[156] = typeFlag
        put(257, "ustar", 6)
        block[263] = '0'.code.toByte()
        block[264] = '0'.code.toByte()
        return block
    }

    fun pad(data: ByteArray): ByteArray {
        val padding = (512 - data.size % 512) % 512
        return data + ByteArray(padding)
    }

    fun build(vararg entries: Pair<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        for ((name, content) in entries) {
            val data = content.toByteArray()
            out.write(header(name, data.size.toLong()))
            out.write(pad(data))
        }
        out.write(ByteArray(1024)) // 结尾双零块
        return out.toByteArray()
    }
}

class TarInspectorTest {

    private fun inspect(bytes: ByteArray, limits: ArchiveLimits = ArchiveLimits()) =
        TarInspector(limits).inspect(ByteArrayInputStream(bytes))

    @Test
    fun `entries are listed with sizes`() {
        val tar = TarBuilder.build("a.txt" to "hello", "dir/b.txt" to "world!")
        val result = inspect(tar)
        assertEquals(2, result.entries.size)
        assertEquals("a.txt", result.entries[0].name)
        assertEquals(5L, result.entries[0].size)
        assertEquals("dir/b.txt", result.entries[1].name)
        assertEquals(6L, result.entries[1].size)
    }

    @Test
    fun `directory entries are flagged`() {
        val tar = TarBuilder.build("plaindir" to "")
        // 把 typeflag 改成 '5'（目录）—— 目录语义应来自 typeflag 而非名字
        tar[156] = '5'.code.toByte()
        val result = inspect(tar)
        assertTrue(result.entries.first().directory)
    }

    @Test
    fun `gzip tar is inspected`() {
        val tar = TarBuilder.build("a.txt" to "hello")
        val gz = ByteArrayOutputStream().also { out ->
            GZIPOutputStream(out).use { it.write(tar) }
        }.toByteArray()
        val result = TarInspector().inspect(java.util.zip.GZIPInputStream(ByteArrayInputStream(gz)))
        assertEquals(1, result.entries.size)
    }

    @Test
    fun `path traversal is rejected`() {
        val tar = TarBuilder.build("../evil.txt" to "x")
        try {
            inspect(tar)
            fail("expected UnsafeArchive")
        } catch (e: UnsafeArchiveException) {
            assertTrue(e.message!!.contains("穿越"))
        }
    }

    @Test
    fun `symlink entries are rejected`() {
        val out = ByteArrayOutputStream()
        out.write(TarBuilder.header("link", 0, typeFlag = '2'.code.toByte()))
        out.write(ByteArray(1024))
        try {
            inspect(out.toByteArray())
            fail("expected UnsafeArchive")
        } catch (e: UnsafeArchiveException) {
            assertTrue(e.message!!.contains("符号链接"))
        }
    }

    @Test
    fun `entry limit trips`() {
        val tar = TarBuilder.build(*Array(20) { "f$it.txt" to "x" })
        try {
            inspect(tar, ArchiveLimits(maxEntries = 10))
            fail("expected UnsafeArchive")
        } catch (e: UnsafeArchiveException) {
            assertTrue(e.message!!.contains("条目数"))
        }
    }

    @Test
    fun `tar header detection`() {
        val head = ByteArray(512)
        "ustar".toByteArray().copyInto(head, 257)
        assertTrue(TarInspector.isTarHeader(head))
        assertEquals(false, TarInspector.isTarHeader(ByteArray(512)))
    }
}

class TarEdgeCaseTest {

    private fun inspect(bytes: ByteArray, limits: ArchiveLimits = ArchiveLimits()) =
        TarInspector(limits).inspect(java.io.ByteArrayInputStream(bytes))

    @Test
    fun `pax extended headers are skipped`() {
        val out = java.io.ByteArrayOutputStream()
        // pax 'x' 扩展头：size 覆盖其内容，typeflag 'x'
        val paxContent = "30 mtime=1700000000.000000000\n".toByteArray()
        out.write(TarBuilder.header("PaxHeaders/a.txt", paxContent.size.toLong(), typeFlag = 'x'.code.toByte()))
        out.write(TarBuilder.pad(paxContent))
        out.write(TarBuilder.header("a.txt", 5L))
        out.write(TarBuilder.pad("hello".toByteArray()))
        out.write(ByteArray(1024))
        val result = inspect(out.toByteArray())
        assertEquals(1, result.entries.size)
        assertEquals("a.txt", result.entries[0].name)
    }

    @Test
    fun `gnu long names are resolved`() {
        val out = java.io.ByteArrayOutputStream()
        val longName = "x".repeat(200)
        out.write(TarBuilder.header("././@LongLink", longName.length.toLong(), typeFlag = 'L'.code.toByte()))
        out.write(TarBuilder.pad(longName.toByteArray()))
        out.write(TarBuilder.header("placeholder", 5L))
        out.write(TarBuilder.pad("hello".toByteArray()))
        out.write(ByteArray(1024))
        val result = inspect(out.toByteArray())
        assertEquals(1, result.entries.size)
        assertEquals(longName, result.entries[0].name)
    }

    @Test
    fun `total bytes accumulate across entries`() {
        val tar = TarBuilder.build("a" to "12345", "b" to "1234567890")
        val result = inspect(tar)
        assertEquals(15L, result.totalBytes)
    }
}
