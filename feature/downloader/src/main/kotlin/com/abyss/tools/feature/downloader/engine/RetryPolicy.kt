package com.abyss.tools.feature.downloader.engine

import kotlin.random.Random

/**
 * N-DL-001 FR-008 —— 错误分类重试决策表（上游 FR-DL-05 同构）。
 *
 * 统一计数重试被禁止：五类错误各走各的出口。jitter 走可注入随机源
 * （引擎构造参数 —— 测试固定种子复现，上游 FR-DL-05 原文）。
 */
object RetryPolicy {

    /** 连接级同源重试上限（上游 FR-DL-05：指数退避 + jitter，上限 8 次）。 */
    const val MAX_CONNECT_RETRIES = 8

    /** 退避基值 500ms × 2^attempt（500 / 1000 / 2000 …），jitter 0..250ms。 */
    const val BACKOFF_BASE_MS = 500L
    const val BACKOFF_JITTER_MS = 250L

    enum class Decision {
        /** 同源退避重试（连接级 / 403 首次）。 */
        RETRY_SAME_SOURCE,
        /** 该源立即失效，换源续跑（还有活源时）。 */
        RETRY_OTHER_SOURCE,
        /** 任务失败（人话回执）。 */
        FAIL_TASK,
        /** 用户取消 / 暂停：立即返回，不计失败。 */
        PROPAGATE_CANCEL,
    }

    data class RetryPlan(
        val decision: Decision,
        val backoffMs: Long = 0L,
        /** true = 同时把当前源标记失效（计入源健康度）。 */
        val sourceDead: Boolean = false,
        /** 失效 / 失败人话（进快照 error 或源 rejectReason）。 */
        val reason: String? = null,
    )

    fun decide(
        kind: DownloadErrorKind,
        attempt: Int,
        random: Random = Random.Default,
        backoffBaseMs: Long = BACKOFF_BASE_MS,
    ): RetryPlan =
        when (kind) {
            DownloadErrorKind.CANCELED -> RetryPlan(Decision.PROPAGATE_CANCEL)

            // 连接级：同源退避重试，attempt 从 0 计，上限 8 次；超出 → 换源
            DownloadErrorKind.CONNECT ->
                if (attempt < MAX_CONNECT_RETRIES) {
                    val exp = backoffBaseMs shl attempt.coerceAtMost(10)
                    RetryPlan(
                        decision = Decision.RETRY_SAME_SOURCE,
                        backoffMs = exp + random.nextLong(BACKOFF_JITTER_MS),
                    )
                } else {
                    RetryPlan(
                        decision = Decision.RETRY_OTHER_SOURCE,
                        sourceDead = true,
                        reason = "连接重试${MAX_CONNECT_RETRIES}次仍失败",
                    )
                }

            // 416 / 总长不一致：该源立即失效且不可重试（上游决策表原文）
            DownloadErrorKind.LENGTH_MISMATCH -> RetryPlan(
                decision = Decision.RETRY_OTHER_SOURCE,
                sourceDead = true,
                reason = "416或总长不一致",
            )

            // 403：单次退避重试（上游「重签一次」位 —— 客户端无重签凭据，
            // 退化为一次退避重试），仍失败 → 该源失效
            DownloadErrorKind.FORBIDDEN ->
                if (attempt < 1) {
                    RetryPlan(
                        decision = Decision.RETRY_SAME_SOURCE,
                        backoffMs = backoffBaseMs + random.nextLong(BACKOFF_JITTER_MS),
                    )
                } else {
                    RetryPlan(
                        decision = Decision.RETRY_OTHER_SOURCE,
                        sourceDead = true,
                        reason = "403持续被拒",
                    )
                }

            // 401 / 404 / 410：任务失败，提示重新获取链接
            DownloadErrorKind.FATAL_STATUS -> RetryPlan(
                decision = Decision.FAIL_TASK,
                reason = "链接失效，请重新获取",
            )
        }
}
