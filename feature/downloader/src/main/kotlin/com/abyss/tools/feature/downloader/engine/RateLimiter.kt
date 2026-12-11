package com.abyss.tools.feature.downloader.engine

import kotlin.math.min
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * N-DL-001 FR-007 —— 双粒度限速（上游 FR-DL-04 两个独立旋钮同构）：
 * 全局限速与单任务限速各持一个桶（`0 = 不限速`）。
 *
 * 令牌桶：容量 = 1 秒配额（burst 上界），按字节取令牌；不足则按缺口
 * 分片等待 —— 下载 worker 在缓冲区粒度（16 KiB）上调用 [acquire]。
 * 等待发生在锁外（Mutex 只护余额结算，不跨 delay 持有）。
 */
class RateLimiter(bytesPerSecond: Long) {

    private val bps: Long = bytesPerSecond.coerceAtLeast(0L)
    private val capacity: Long = if (bps > 0L) bps else Long.MAX_VALUE

    private var tokens: Double = capacity.toDouble()
    private var lastRefillNanos: Long = System.nanoTime()
    private val mutex = Mutex()

    /** 限速桶是否为透传（0 = 不限速，调用零开销）。 */
    val unlimited: Boolean get() = bps == 0L

    /** 挂起获取 bytes 个令牌（不足时分片 delay 补齐；bps>0 保证有穷等待）。 */
    suspend fun acquire(bytes: Int) {
        if (unlimited || bytes <= 0) return
        var remaining = bytes.toLong()
        while (remaining > 0) {
            val waitMs = mutex.withLock {
                refill()
                if (tokens >= 1.0) {
                    val take = min(remaining.toDouble(), tokens).toLong()
                    tokens -= take
                    remaining -= take
                    0L
                } else {
                    // 等到至少能取 1 字节
                    val needNanos = ((1.0 - tokens) / bps * 1_000_000_000L)
                        .toLong()
                        .coerceAtLeast(1_000_000L)
                    (needNanos / 1_000_000L).coerceAtLeast(1L)
                }
            }
            if (waitMs > 0L) delay(waitMs)
        }
    }

    private fun refill() {
        val now = System.nanoTime()
        val elapsed = now - lastRefillNanos
        if (elapsed > 0) {
            tokens = min(capacity.toDouble(), tokens + elapsed / 1_000_000_000.0 * bps)
            lastRefillNanos = now
        }
    }
}
