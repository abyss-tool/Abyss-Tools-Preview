package com.abyss.tools.feature.downloader.engine

/**
 * N-DL-001 FR-005 —— 块表（排序不相交区间集合，上游 FR-DL-02 同构）。
 *
 * 取代单一 pos 游标：每块自带 state / pos，恢复时只重取 `pending|inflight`
 * 区间；done 在完成断言前不得标 verified。全部操作 @Synchronized ——
 * 多 worker 并发领块 / 回写（抢占式发号的共享状态面）。
 */
class ChunkTable private constructor(
    private val spans: MutableList<ChunkSpan>,
    private val totalBytes: Long,
) {

    companion object {
        /** 从持久化块表重建（校验覆盖合法性，坏输入 fail-closed 拒绝）。 */
        fun fromPersisted(spans: List<ChunkSpan>, totalBytes: Long): ChunkTable {
            require(totalBytes > 0) { "totalBytes 必须 > 0" }
            require(spans.isNotEmpty()) { "块表不能为空" }
            spans.forEach { require(it.isValid()) { "非法块区间 $it" } }
            // 必须严格排序、不相交、且首块从 0 起（覆盖断言在 verify 时收口，
            // 但重建时先做结构校验：排序 + 不相交，防持久层被篡改后越写越坏）。
            for (i in spans.indices) {
                val cur = spans[i]
                if (cur.endInclusive >= totalBytes) {
                    throw IllegalArgumentException("块越界 $cur / total=$totalBytes")
                }
                if (i > 0) {
                    val prev = spans[i - 1]
                    require(prev.endInclusive < cur.start) { "块重叠 / 乱序 $prev vs $cur" }
                }
            }
            return ChunkTable(spans.toMutableList(), totalBytes)
        }
    }

    /** 抢占式领块：首个 PENDING → INFLIGHT（谁处理谁领，不用固定分段）。 */
    @Synchronized
    fun claim(): Int? {
        for (i in spans.indices) {
            if (spans[i].state == ChunkState.PENDING) {
                spans[i] = spans[i].copy(state = ChunkState.INFLIGHT)
                return i
            }
        }
        return null
    }

    /** 块内推进（pos 单调前进；INFLIGHT 态限定）。 */
    @Synchronized
    fun advance(index: Int, bytes: Long) {
        val cur = spans[index]
        check(cur.state == ChunkState.INFLIGHT) { "advance 只作用于 INFLIGHT 块" }
        val next = cur.pos + bytes
        check(next <= cur.endInclusive + 1) { "块内写越界" }
        spans[index] = cur.copy(pos = next)
    }

    /** 当前块视图（worker 每轮重读 pos —— 块内续传起点）。 */
    @Synchronized
    fun spanAt(index: Int): ChunkSpan = spans[index]

    /** 块内 pos 归零（非 Range 单连接模式：服务端只从头给，续传位不可信）。 */
    @Synchronized
    fun resetPos(index: Int) {
        val cur = spans[index]
        spans[index] = cur.copy(pos = cur.start)
    }

    /** 块完成（pos 必须已到 end+1，FR-010 断言的前置）。 */
    @Synchronized
    fun markDone(index: Int) {
        val cur = spans[index]
        check(cur.state == ChunkState.INFLIGHT) { "markDone 只作用于 INFLIGHT 块" }
        check(cur.pos == cur.endInclusive + 1) { "块未写满不得标 done" }
        spans[index] = cur.copy(state = ChunkState.DONE)
    }

    /** INFLIGHT → PENDING（pos 保留 = 块内续传起点，FR-008）。 */
    @Synchronized
    fun releaseInflight(index: Int) {
        val cur = spans[index]
        if (cur.state == ChunkState.INFLIGHT) {
            spans[index] = cur.copy(state = ChunkState.PENDING)
        }
    }

    /** 任务级收口：暂停 / 取消 / worker 退出时，把全部 INFLIGHT 归还 PENDING。 */
    @Synchronized
    fun releaseAllInflight() {
        for (i in spans.indices) {
            if (spans[i].state == ChunkState.INFLIGHT) {
                spans[i] = spans[i].copy(state = ChunkState.PENDING)
            }
        }
    }

    /** 完成断言通过后：DONE → VERIFIED（单向，FR-005）。 */
    @Synchronized
    fun markAllVerified() {
        for (i in spans.indices) {
            if (spans[i].state == ChunkState.DONE) {
                spans[i] = spans[i].copy(state = ChunkState.VERIFIED)
            }
        }
    }

    /** 全量重下（FR-006：200 / 总长不一致 → 块表清零，绝不拼接新旧字节）。 */
    @Synchronized
    fun resetAll() {
        for (i in spans.indices) {
            val cur = spans[i]
            spans[i] = cur.copy(state = ChunkState.PENDING, pos = cur.start)
        }
    }

    /** 是否还有可领块（PENDING 存在）。 */
    @Synchronized
    fun hasPending(): Boolean = spans.any { it.state == ChunkState.PENDING }

    @Synchronized
    fun doneCount(): Int = spans.count { it.state == ChunkState.DONE || it.state == ChunkState.VERIFIED }

    @Synchronized
    fun totalCount(): Int = spans.size

    /**
     * 已接收字节（单调不回退口径，§5 契约）：
     * DONE/VERIFIED 记整块；INFLIGHT/PENDING 记已写前缀（pos - start）。
     */
    @Synchronized
    fun receivedBytes(): Long =
        spans.sumOf { span ->
            when (span.state) {
                ChunkState.DONE, ChunkState.VERIFIED -> span.length
                ChunkState.INFLIGHT, ChunkState.PENDING -> span.pos - span.start
            }
        }

    /** 持久化视图（深拷贝，写控制文件用）。 */
    @Synchronized
    fun toSpans(): List<ChunkSpan> = spans.toList()

    /**
     * 覆盖断言（FR-010 ①）：块表必须恰好覆盖 [0, total) —— 无洞、无叠、
     * 无越界，且所有块 DONE/VERIFIED。
     */
    @Synchronized
    fun coverageOk(): Boolean {
        var cursor = 0L
        for (span in spans) {
            if (span.state != ChunkState.DONE && span.state != ChunkState.VERIFIED) return false
            if (span.start != cursor) return false
            cursor = span.endInclusive + 1
        }
        return cursor == totalBytes
    }
}
