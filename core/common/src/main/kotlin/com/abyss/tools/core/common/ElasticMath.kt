package com.abyss.tools.core.common

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 弹性数学（DC-020 · abyss-paging-motion-v1）：纯 JVM、无状态、可单测。
 *
 * View 层只负责把 dp 换算成 px 并驱动 ValueAnimator —— 不得在本层之外
 * 另写阻尼/弹簧插值（§4 红线，ui_token_lint T3c/T3d 拦截字面量路径）；
 * ValueAnimator 只按帧回调 [springDisplacement] 并把 dp 转 px，这样避免
 * 引入 androidx.dynamicanimation（N-UI-004 D6），且数学可在纯 JVM 单测钉死。
 */
object ElasticMath {
    /** 阻尼位移：渐近 MAX，小位移斜率 1/R。rawDp <= 0 返回 0f。 */
    fun offsetOf(rawDp: Float): Float {
        if (rawDp <= 0f || rawDp.isNaN() || rawDp.isInfinite()) return 0f
        val max = PagingMotionTokens.ELASTIC_MAX_OFFSET_DP
        val r = PagingMotionTokens.ELASTIC_RESISTANCE
        return (max * (1f - exp(-rawDp / (max * r)))).coerceIn(0f, max)
    }

    /**
     * 欠阻尼弹簧闭式解（m = 1）：
     *   ωn = sqrt(k), ζ = dampingRatio, ωd = ωn * sqrt(1 - ζ²)
     *   x(t) = e^(-ζωn t) * [ x0 cos(ωd t) + (v0 + ζωn x0)/ωd * sin(ωd t) ]
     * 用于 ValueAnimator 逐帧取位移；t 单位秒，x0/v0 单位 dp。
     */
    fun springDisplacement(tSec: Float, x0: Float, v0: Float = 0f): Float {
        if (tSec <= 0f) return x0
        val k = PagingMotionTokens.ELASTIC_SPRING_STIFFNESS
        val z = PagingMotionTokens.ELASTIC_SPRING_DAMPING_RATIO.coerceIn(0.5f, 0.999f)
        val wn = sqrt(k)
        val wd = wn * sqrt(1f - z * z)
        val decay = exp(-z * wn * tSec)
        return decay * (x0 * cos(wd * tSec) + ((v0 + z * wn * x0) / wd) * sin(wd * tSec))
    }

    /** 是否已达静止判据（调用方把 px 结果换算回 dp 后比较）。 */
    fun atRest(offsetDp: Float): Boolean =
        abs(offsetDp) < PagingMotionTokens.ELASTIC_REST_THRESHOLD_DP

    /**
     * 回弹收敛时长上界（秒，v1 增量函数）：包络 e^(-ζωn·t)·A 衰减到静止阈值
     * 的时间 —— View 层 ValueAnimator 以 [springDisplacement] 闭式解采样时的
     * duration 来源（非硬编码动效数值，DC-020 §4 红线：ui_token_lint T3d）。
     * A ≤ 阈值时返回 0f（无动画）。
     */
    fun springSettleDurationSec(x0: Float, v0: Float = 0f): Float {
        val amplitude = abs(x0)
        val threshold = PagingMotionTokens.ELASTIC_REST_THRESHOLD_DP
        if (amplitude <= threshold) return 0f
        val z = PagingMotionTokens.ELASTIC_SPRING_DAMPING_RATIO.coerceIn(0.5f, 0.999f)
        val wn = sqrt(PagingMotionTokens.ELASTIC_SPRING_STIFFNESS)
        return (ln(amplitude / threshold) / (z * wn)).coerceAtLeast(0f)
    }

    /** 闭式解采样的时间原点（秒）：`ValueAnimator.ofFloat(TIME_ORIGIN_SEC, settleSec)` 区间起点（T3c 红线：View 层不得写字面量）。 */
    const val TIME_ORIGIN_SEC: Float = 0f
}
