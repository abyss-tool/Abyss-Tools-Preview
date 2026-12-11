package com.abyss.tools.feature.downloader.engine

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** N-DL-001 FR-008 —— 错误分类决策表全排列（上游 FR-DL-05 五类出口）。 */
class RetryPolicyTest {

    @Test
    fun `连接级前八次同源退避重试`() {
        for (attempt in 0 until RetryPolicy.MAX_CONNECT_RETRIES) {
            val plan = RetryPolicy.decide(DownloadErrorKind.CONNECT, attempt)
            assertEquals("attempt=$attempt", RetryPolicy.Decision.RETRY_SAME_SOURCE, plan.decision)
            assertTrue("backoff≥基值", plan.backoffMs >= 500L)
            assertFalse(plan.sourceDead)
        }
    }

    @Test
    fun `连接级第八次后源失效换源`() {
        val plan = RetryPolicy.decide(DownloadErrorKind.CONNECT, RetryPolicy.MAX_CONNECT_RETRIES)
        assertEquals(RetryPolicy.Decision.RETRY_OTHER_SOURCE, plan.decision)
        assertTrue(plan.sourceDead)
        assertTrue(plan.reason!!.contains("8"))
    }

    @Test
    fun `416 立即源失效不可重试`() {
        val plan = RetryPolicy.decide(DownloadErrorKind.LENGTH_MISMATCH, 0)
        assertEquals(RetryPolicy.Decision.RETRY_OTHER_SOURCE, plan.decision)
        assertTrue(plan.sourceDead)
        assertEquals(0L, plan.backoffMs)
    }

    @Test
    fun `403 首次退避重试后续源失效`() {
        val first = RetryPolicy.decide(DownloadErrorKind.FORBIDDEN, 0)
        assertEquals(RetryPolicy.Decision.RETRY_SAME_SOURCE, first.decision)
        assertTrue(first.backoffMs > 0)

        val second = RetryPolicy.decide(DownloadErrorKind.FORBIDDEN, 1)
        assertEquals(RetryPolicy.Decision.RETRY_OTHER_SOURCE, second.decision)
        assertTrue(second.sourceDead)
    }

    @Test
    fun `401 与 404 任务失败不重试`() {
        val plan = RetryPolicy.decide(DownloadErrorKind.FATAL_STATUS, 0)
        assertEquals(RetryPolicy.Decision.FAIL_TASK, plan.decision)
        assertEquals(0L, plan.backoffMs)
        assertTrue("人话回执提示重新获取链接", plan.reason!!.contains("重新获取"))
    }

    @Test
    fun `取消立即返回不计失败`() {
        val plan = RetryPolicy.decide(DownloadErrorKind.CANCELED, 3)
        assertEquals(RetryPolicy.Decision.PROPAGATE_CANCEL, plan.decision)
        assertEquals(0L, plan.backoffMs)
        assertFalse(plan.sourceDead)
    }

    @Test
    fun `退避序列指数增长且带可注入 jitter`() {
        val random = Random(42)
        val first = RetryPolicy.decide(DownloadErrorKind.CONNECT, 0, random)
        val second = RetryPolicy.decide(DownloadErrorKind.CONNECT, 1, random)
        assertTrue(second.backoffMs > first.backoffMs)

        // 同种子复现：决策序列完全一致（上游 FR-DL-05 可复现要求）
        val a = Random(7)
        val b = Random(7)
        repeat(5) {
            assertEquals(
                RetryPolicy.decide(DownloadErrorKind.CONNECT, 2, a).backoffMs,
                RetryPolicy.decide(DownloadErrorKind.CONNECT, 2, b).backoffMs,
            )
        }
    }

    @Test
    fun `退避基值可注入加速失败路径`() {
        val plan = RetryPolicy.decide(DownloadErrorKind.CONNECT, 3, Random(1), backoffBaseMs = 1L)
        // 基值 1ms × 2^3 = 8ms + jitter(0..250) —— 毫秒级而非秒级
        assertTrue("注入基值后退避为毫秒级", plan.backoffMs in 1L until 300L)
    }
}
