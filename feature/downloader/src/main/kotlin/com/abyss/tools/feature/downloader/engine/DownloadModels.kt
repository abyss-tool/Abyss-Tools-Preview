package com.abyss.tools.feature.downloader.engine

/**
 * N-DL-001 §4.A / §5 —— 任务模型与事件契约（纯 JVM，零 Android 依赖）。
 *
 * 状态机（上游 FR-GEN-01 同构）：
 * `QUEUED → PROBING → DOWNLOADING → VERIFYING → (COMPLETED | FAILED | PAUSED | CANCELED)`
 * `VERIFYING` 独立可见，不得合并进 DOWNLOADING；完成判定发生在 VERIFYING 之后。
 */
enum class DownloadPhase {
    QUEUED,
    PROBING,
    DOWNLOADING,
    VERIFYING,
    COMPLETED,
    FAILED,
    PAUSED,
    CANCELED,
    ;

    /** 终态：完成后不再推进（PAUSED / CANCELED 可被 resume 重新激活）。 */
    val isTerminal: Boolean
        get() = this == COMPLETED || this == FAILED

    /** 活跃：引擎有协程在跑（前台服务据此判定存活）。 */
    val isActive: Boolean
        get() = this == QUEUED || this == PROBING || this == DOWNLOADING || this == VERIFYING
}

/**
 * 块状态单向迁移：`PENDING → INFLIGHT → DONE → VERIFIED`
 * （DONE 在完成断言（FR-010）通过前不得标 VERIFIED —— 上游 FR-DL-02）。
 */
enum class ChunkState {
    PENDING,
    INFLIGHT,
    DONE,
    VERIFIED,
}

/**
 * 完整性三级降级（上游 FR-DL-06 / 本规格 FR-009）：
 *  - NONE：尚未到校验阶段；
 *  - SELF_CONSISTENT：自洽校验通过（覆盖断言 + 总量断言 + 整文件 SHA-256 回填）；
 *  - STRONG：逐块 SHA-256 强校验通过；
 *  - UNVERIFIED：显式标注「未校验」—— 恒不冒充校验通过。
 */
enum class VerifyState {
    NONE,
    SELF_CONSISTENT,
    STRONG,
    UNVERIFIED,
}

/**
 * 排序不相交区间集合中的一块（闭区间，上游 §3 术语同构）。
 * [pos] = 下一待写字节偏移：初始 = start；块内续传（FR-008）从 pos 续接；
 * 块完成时 pos == endInclusive + 1。
 */
data class ChunkSpan(
    val start: Long,
    val endInclusive: Long,
    val state: ChunkState,
    val pos: Long,
) {
    val length: Long get() = endInclusive - start + 1

    fun isValid(): Boolean = start in 0..endInclusive && pos in start..(endInclusive + 1)
}

/** 源健康度快照（上游 §5 事件字段：url / health / ewma_bps）。 */
data class SourceHealthSnapshot(
    val url: String,
    val health: Double,
    val ewmaBps: Long,
    val dead: Boolean,
    /** 源被剔除的人话原因（长度不一致 / 416 / 403 等；null = 活跃）。 */
    val rejectReason: String?,
)

/**
 * 引擎 → UI 的唯一契约（本规格 §5）：快照经 StateFlow 扇出，
 * `receivedBytes` 单调不回退，`speedBps` 非下载态为 0。
 */
data class TaskSnapshot(
    val taskId: String,
    val seq: Long,
    val state: DownloadPhase,
    val fileName: String,
    val totalBytes: Long,
    val receivedBytes: Long,
    val speedBps: Long,
    val chunksDone: Int,
    val chunksTotal: Int,
    val sources: List<SourceHealthSnapshot>,
    val verifyState: VerifyState,
    /** false = 服务端不支持 Range，已显式降级单连接（FR-002）。 */
    val rangesSupported: Boolean,
    /** true = 控制文件损坏 / 数据文件缺失后按全量重下收口（FR-004 诚实告警）。 */
    val degraded: Boolean,
    /** Failed 态人话回执（上游 FR-DL-05 分类语义的 UI 出口）。 */
    val error: String?,
)

/** 错误分类（上游 FR-DL-05 决策表的输入面；重试策略见 [RetryPolicy]）。 */
enum class DownloadErrorKind {
    /** 连接级：超时 / 重置 / TLS / 一般 IO —— 同源退避重试，上限 8 次。 */
    CONNECT,
    /** `416` / 206 总长不一致 —— 该源立即失效不可重试。 */
    LENGTH_MISMATCH,
    /** `403` —— 单次退避重试后仍失败则该源失效。 */
    FORBIDDEN,
    /** `401` / `404` / `410` —— 任务失败，提示重新获取链接。 */
    FATAL_STATUS,
    /** 用户暂停 / 取消 —— 立即返回，不计失败、不重试。 */
    CANCELED,
}

/** 传输层抛出的分类异常（status = HTTP 状态码；CONNECT 类用 cause 承载 IO 细节）。 */
class DownloadTransportException(
    val kind: DownloadErrorKind,
    val statusCode: Int,
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)
