package com.abyss.tools.feature.downloader.engine

/**
 * N-DL-001 FR-007 —— 块规划（上游 FR-DL-04 分块下限同构）。
 *
 * 块大小 `clamp(total / (threads × 8), 256 KiB, 8 MiB)`：
 *  - 下限 256 KiB：1 MiB 小文件 × 4 线程 → 1MiB/32 = 32 KiB < 下限 →
 *    钳到 256 KiB → 只切 4 块（不被切成上百个碎片请求）；
 *  - 上限 8 MiB：大文件请求粒度上限（坏块重取的代价上界）；
 *  - 尾块 = 余数（允许比 chunkSize 小）。
 */
object ChunkPlanner {

    const val MIN_SPLIT: Long = 256L * 1024
    const val MAX_CHUNK: Long = 8L * 1024 * 1024

    fun chunkSize(totalBytes: Long, threads: Int): Long {
        require(totalBytes > 0) { "totalBytes 必须 > 0" }
        require(threads > 0) { "threads 必须 > 0" }
        val raw = totalBytes / (threads.toLong() * 8L)
        return raw.coerceIn(MIN_SPLIT, MAX_CHUNK).coerceAtMost(totalBytes)
    }

    /** 全 PENDING 块表（每块 pos = start）。 */
    fun spans(totalBytes: Long, chunkSize: Long): List<ChunkSpan> {
        require(totalBytes > 0) { "totalBytes 必须 > 0" }
        require(chunkSize > 0) { "chunkSize 必须 > 0" }
        val spans = ArrayList<ChunkSpan>()
        var start = 0L
        while (start < totalBytes) {
            val end = minOf(start + chunkSize - 1, totalBytes - 1)
            spans.add(ChunkSpan(start, end, ChunkState.PENDING, start))
            start = end + 1
        }
        return spans
    }

    /** 单连接降级（FR-002 ranges=false）：整文件一块。 */
    fun singleSpan(totalBytes: Long): List<ChunkSpan> {
        require(totalBytes > 0) { "totalBytes 必须 > 0" }
        return listOf(ChunkSpan(0L, totalBytes - 1, ChunkState.PENDING, 0L))
    }
}
