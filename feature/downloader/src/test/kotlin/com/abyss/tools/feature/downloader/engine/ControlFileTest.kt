package com.abyss.tools.feature.downloader.engine

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** N-DL-001 FR-004 / §6 —— 控制文件原子持久化与 fail-closed 拒载。 */
class ControlFileTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun sample(outName: String = "示例文件.zip") = ControlFileStore.ControlFileV1(
        ver = ControlFileStore.FORMAT,
        seq = 7L,
        taskId = "task-1",
        createdAt = 1L,
        updatedAt = 2L,
        url = "https://example.com/file.zip",
        mirrors = listOf("https://mirror.example.com/file.zip"),
        outName = outName,
        total = 4096L,
        etag = "\"abc\"",
        lastModified = "Wed, 08 Dec 2026 00:00:00 GMT",
        ranges = true,
        chunkSize = 2048L,
        chunks = listOf(
            ControlFileStore.ChunkSpanJson(0, 2047, "done", 2048),
            ControlFileStore.ChunkSpanJson(2048, 4095, "pending", 2048),
        ),
        wholeFileSha256 = null,
        verifyState = "NONE",
    )

    @Test
    fun `写盘后往返一致且 tmp 已清理`() {
        val dir = tmp.newFolder()
        ControlFileStore.write(dir, sample())
        val dst = ControlFileStore.controlFile(dir, "示例文件.zip")
        assertTrue(dst.exists())
        val tmpFiles = dir.listFiles { f -> f.name.endsWith(ControlFileStore.TMP_SUFFIX) }
        assertEquals("原子替换后无 tmp 残留", 0, tmpFiles?.size)

        val loaded = ControlFileStore.load(dst)
        assertEquals("task-1", loaded.taskId)
        assertEquals(4096L, loaded.total)
        assertEquals(2, loaded.chunks.size)
        assertEquals("done", loaded.chunks[0].state)
        assertEquals(2048L, loaded.chunks[1].pos)
        assertEquals(listOf("https://mirror.example.com/file.zip"), loaded.mirrors)
    }

    @Test
    fun `覆写走原子替换不产生第二个控制文件`() {
        val dir = tmp.newFolder()
        ControlFileStore.write(dir, sample())
        ControlFileStore.write(dir, sample().copy(seq = 8L))
        val controls = dir.listFiles { f -> f.name.endsWith(ControlFileStore.CONTROL_SUFFIX) }
        assertEquals(1, controls?.size)
        assertEquals(8L, ControlFileStore.load(controls!!.first()).seq)
    }

    @Test
    fun `坏 JSON 拒载不猜进度`() {
        val dir = tmp.newFolder()
        val bad = ControlFileStore.controlFile(dir, "bad.zip")
        bad.writeText("{ this is not json")
        var failed = false
        try {
            ControlFileStore.load(bad)
        } catch (e: ControlFileException) {
            failed = true
        }
        assertTrue(failed)
    }

    @Test
    fun `版本不符拒载`() {
        val dir = tmp.newFolder()
        ControlFileStore.write(dir, sample())
        val dst = ControlFileStore.controlFile(dir, "示例文件.zip")
        val text = dst.readText().replace("abyssdl-v1", "abyssdl-v9")
        dst.writeText(text)
        var failed = false
        try {
            ControlFileStore.load(dst)
        } catch (e: ControlFileException) {
            failed = true
        }
        assertTrue(failed)
    }

    @Test
    fun `块表越界拒载`() {
        val dir = tmp.newFolder()
        ControlFileStore.write(dir, sample().copy(chunks = listOf(
            // 只覆盖 [0,2047)：块表未覆盖总长 → 拒
            ControlFileStore.ChunkSpanJson(0, 2047, "done", 2048),
        )))
        var failed = false
        try {
            ControlFileStore.load(ControlFileStore.controlFile(dir, "示例文件.zip"))
        } catch (e: ControlFileException) {
            failed = true
        }
        assertTrue(failed)
    }

    @Test
    fun `非法块状态拒载`() {
        val dir = tmp.newFolder()
        ControlFileStore.write(dir, sample().copy(chunks = listOf(
            ControlFileStore.ChunkSpanJson(0, 4095, "halfway", 0),
        )))
        var failed = false
        try {
            ControlFileStore.load(ControlFileStore.controlFile(dir, "示例文件.zip"))
        } catch (e: ControlFileException) {
            failed = true
        }
        assertTrue(failed)
    }

    @Test
    fun `扫描目录只认控制文件后缀`() {
        val dir = tmp.newFolder()
        ControlFileStore.write(dir, sample())
        File(dir, "unrelated.txt").writeText("x")
        File(dir, "a.zip.abyssdl.part").writeBytes(ByteArray(16))
        val list = ControlFileStore.listControlFiles(dir)
        assertEquals(1, list.size)
        assertTrue(list[0].name.endsWith(ControlFileStore.CONTROL_SUFFIX))
        assertFalse(list[0].name.endsWith(ControlFileStore.PART_SUFFIX))
    }

    @Test
    fun `块表与 JSON 互转保持状态字面量`() {
        val spans = listOf(
            ChunkSpan(0, 9, ChunkState.DONE, 10),
            ChunkSpan(10, 19, ChunkState.PENDING, 12),
        )
        val json = ControlFileStore.toSpanJson(spans)
        assertEquals(listOf("done", "pending"), json.map { it.state })
        val back = ControlFileStore.fromSpanJson(json)
        assertEquals(spans, back)
    }

    @Test
    fun `tmp 崩溃残留不干扰后续写盘`() {
        val dir = tmp.newFolder()
        // 模拟上次写盘中途崩溃留下的 tmp
        Files.writeString(
            File(dir, "示例文件.zip${ControlFileStore.TMP_SUFFIX}").toPath(),
            "half-written",
        )
        ControlFileStore.write(dir, sample())
        val loaded = ControlFileStore.load(ControlFileStore.controlFile(dir, "示例文件.zip"))
        assertEquals("task-1", loaded.taskId)
    }
}
