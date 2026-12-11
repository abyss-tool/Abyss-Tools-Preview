package com.abyss.tools.feature.downloader.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** N-DL-001 FR-007 —— 分块规划钳制矩阵（AC-005 小文件不被切碎）。 */
class ChunkPlannerTest {

    @Test
    fun `常规体量落在钳制带内`() {
        // 64 MiB / (4×8) = 2 MiB ∈ [256 KiB, 8 MiB]
        assertEquals(2L * 1024 * 1024, ChunkPlanner.chunkSize(64L * 1024 * 1024, 4))
    }

    @Test
    fun `小文件被下限托住不切碎`() {
        // 1 MiB / 32 = 32 KiB → 钳到 256 KiB → 恰好 4 块
        val size = ChunkPlanner.chunkSize(1024 * 1024L, 4)
        assertEquals(ChunkPlanner.MIN_SPLIT, size)
        val spans = ChunkPlanner.spans(1024 * 1024L, size)
        assertEquals(4, spans.size)
    }

    @Test
    fun `超大文件被上限封顶`() {
        // 10 GiB / 8 = 1.25 GiB → 钳到 8 MiB
        assertEquals(ChunkPlanner.MAX_CHUNK, ChunkPlanner.chunkSize(10L * 1024 * 1024 * 1024, 1))
    }

    @Test
    fun `块大小不超过总长`() {
        // 100 KiB 小文件：钳制结果不超过 total 本身
        val size = ChunkPlanner.chunkSize(100L * 1024, 4)
        assertTrue(size in 1..100L * 1024)
    }

    @Test
    fun `精确整除无尾块`() {
        val spans = ChunkPlanner.spans(512L * 1024, 256L * 1024)
        assertEquals(2, spans.size)
        assertEquals(0L, spans[0].start)
        assertEquals(256L * 1024 - 1, spans[0].endInclusive)
        assertEquals(256L * 1024, spans[1].start)
        assertEquals(512L * 1024 - 1, spans[1].endInclusive)
    }

    @Test
    fun `非整除尾块为余数`() {
        val spans = ChunkPlanner.spans(300L * 1024, 256L * 1024)
        assertEquals(2, spans.size)
        assertEquals(44L * 1024, spans[1].length)
        assertTrue(spans.all { it.state == ChunkState.PENDING && it.pos == it.start })
    }

    @Test
    fun `单连接降级整文件一块`() {
        val spans = ChunkPlanner.singleSpan(123L)
        assertEquals(1, spans.size)
        assertEquals(0L, spans[0].start)
        assertEquals(122L, spans[0].endInclusive)
    }
}
