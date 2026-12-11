package com.abyss.tools.feature.downloader.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** N-DL-001 FR-005 —— 块表区间集合语义（领块 / 续传 / 恢复收口 / 覆盖断言）。 */
class ChunkTableTest {

    private fun table(vararg spans: ChunkSpan, total: Long = 4): ChunkTable =
        ChunkTable.fromPersisted(spans.toList(), total)

    @Test
    fun `抢占式领块不重不漏`() {
        val t = table(
            ChunkSpan(0, 1, ChunkState.PENDING, 0),
            ChunkSpan(2, 3, ChunkState.PENDING, 2),
        )
        assertEquals(0, t.claim())
        assertEquals(1, t.claim())
        assertNull("全部块已领完", t.claim())
    }

    @Test
    fun `块内推进与完成断言前置`() {
        val t = table(ChunkSpan(0, 3, ChunkState.PENDING, 0))
        t.claim()
        t.advance(0, 2)
        var failed = false
        try {
            t.markDone(0)
        } catch (e: IllegalStateException) {
            failed = true
        }
        assertTrue("未写满不得标 done", failed)
        t.advance(0, 2)
        t.markDone(0)
        assertTrue(t.doneCount() == 1)
    }

    @Test
    fun `inflight 归还保留 pos 供块内续传`() {
        val t = table(ChunkSpan(0, 9, ChunkState.PENDING, 0), total = 10)
        t.claim()
        t.advance(0, 4)
        t.releaseInflight(0)
        assertEquals(ChunkState.PENDING, t.spanAt(0).state)
        assertEquals("续传起点 = 已写偏移", 4L, t.spanAt(0).pos)
    }

    @Test
    fun `任务级收口归还全部 inflight`() {
        val t = table(
            ChunkSpan(0, 1, ChunkState.PENDING, 0),
            ChunkSpan(2, 3, ChunkState.PENDING, 2),
        )
        t.claim()
        t.claim()
        t.releaseAllInflight()
        assertTrue(t.hasPending())
        assertTrue(t.toSpans().all { it.state == ChunkState.PENDING })
    }

    @Test
    fun `receivedBytes 单调口径混合计算`() {
        // done 块记整块；pending 块记已写前缀
        val t = table(
            ChunkSpan(0, 3, ChunkState.DONE, 4),
            ChunkSpan(4, 9, ChunkState.PENDING, 6),
            total = 10,
        )
        assertEquals(4L + 2L, t.receivedBytes())
    }

    @Test
    fun `覆盖断言要求无洞无叠且全部完成`() {
        val ok = table(
            ChunkSpan(0, 1, ChunkState.DONE, 2),
            ChunkSpan(2, 3, ChunkState.VERIFIED, 4),
        )
        assertTrue(ok.coverageOk())

        val hole = table(
            ChunkSpan(0, 0, ChunkState.DONE, 1),
            ChunkSpan(2, 3, ChunkState.DONE, 4),
        )
        assertFalse("中间有洞", hole.coverageOk())

        val pending = table(
            ChunkSpan(0, 1, ChunkState.DONE, 2),
            ChunkSpan(2, 3, ChunkState.PENDING, 2),
        )
        assertFalse("尚有未完成块", pending.coverageOk())
    }

    @Test
    fun `全量重下块表清零`() {
        val t = table(
            ChunkSpan(0, 3, ChunkState.DONE, 4),
            ChunkSpan(4, 7, ChunkState.INFLIGHT, 6),
            total = 8,
        )
        t.resetAll()
        assertTrue(t.toSpans().all { it.state == ChunkState.PENDING && it.pos == it.start })
        assertEquals(0L, t.receivedBytes())
    }

    @Test
    fun `done 不得直接跳 verified，须走批量断言后收口`() {
        val t = table(ChunkSpan(0, 1, ChunkState.DONE, 2))
        t.markAllVerified()
        assertEquals(ChunkState.VERIFIED, t.spanAt(0).state)
    }

    // ── 持久化重建 fail-closed ─────────────────────────────────────────

    @Test
    fun `重建拒绝乱序块表`() {
        var failed = false
        try {
            table(ChunkSpan(2, 3, ChunkState.PENDING, 2), ChunkSpan(0, 1, ChunkState.PENDING, 0))
        } catch (e: IllegalArgumentException) {
            failed = true
        }
        assertTrue(failed)
    }

    @Test
    fun `重建拒绝越界块`() {
        var failed = false
        try {
            table(ChunkSpan(0, 9, ChunkState.PENDING, 0), total = 4)
        } catch (e: IllegalArgumentException) {
            failed = true
        }
        assertTrue(failed)
    }

    @Test
    fun `重建拒绝空块表与非法 pos`() {
        var failed = false
        try {
            ChunkTable.fromPersisted(emptyList(), 10)
        } catch (e: IllegalArgumentException) {
            failed = true
        }
        assertTrue(failed)

        var posFailed = false
        try {
            table(ChunkSpan(0, 3, ChunkState.PENDING, 9))
        } catch (e: IllegalArgumentException) {
            posFailed = true
        }
        assertTrue(posFailed)
    }
}
