package com.abyss.tools.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * DC-020 §7 · ElasticMath 弹性数学单测（纯 JVM）。
 *
 * - offset_monotonic：阻尼位移单调递增、不超上限、渐近 MAX、小位移斜率 1/R；
 * - offset_invalid：0f / 负值 / NaN / Infinity 一律 0f（fail-closed，不抛不猜）；
 * - spring_converges：欠阻尼弹簧有限时间落入静止判据，全程不发散；
 * - spring_t0：t = 0（及负时间）返回 x0，不跳变。
 */
class ElasticMathTest {

    @Test // DC-020 §7 · offset_monotonic
    fun `offsetOf 单调递增且渐近上限`() {
        val max = PagingMotionTokens.ELASTIC_MAX_OFFSET_DP
        var prev = ElasticMath.offsetOf(0f)
        var raw = 0.5f
        while (raw <= 800f) {
            val v = ElasticMath.offsetOf(raw)
            assertTrue("offsetOf($raw)=$v 不得小于前值 $prev（阻尼必须单调）", v >= prev)
            assertTrue("offsetOf($raw)=$v 超过渐近上限 $max", v <= max)
            prev = v
            raw += 0.5f
        }
        // rawDp → ∞ 渐近 MAX（容差 0.01dp：指数收敛后已贴住）
        assertTrue(
            "raw=100000 时应贴近 MAX（实际 ${ElasticMath.offsetOf(100_000f)}）",
            abs(max - ElasticMath.offsetOf(100_000f)) < 0.01f,
        )
        // 小位移斜率 ≈ 1/R：raw ≪ max·r 时 offsetOf(raw) ≈ raw / R
        val r = PagingMotionTokens.ELASTIC_RESISTANCE
        val tiny = 0.001f
        assertTrue(
            "小位移斜率应为 1/R=$r（实际 ${ElasticMath.offsetOf(tiny)}）",
            abs(ElasticMath.offsetOf(tiny) - tiny / r) < 1e-4f,
        )
    }

    @Test // DC-020 §7 · offset_invalid
    fun `offsetOf 非法输入一律归零`() {
        assertEquals(0f, ElasticMath.offsetOf(0f), 0f)
        assertEquals(0f, ElasticMath.offsetOf(-1f), 0f)
        assertEquals(0f, ElasticMath.offsetOf(Float.NaN), 0f)
        assertEquals(0f, ElasticMath.offsetOf(Float.POSITIVE_INFINITY), 0f)
        assertEquals(0f, ElasticMath.offsetOf(Float.NEGATIVE_INFINITY), 0f)
    }

    @Test // DC-020 §7 · spring_converges
    fun `springDisplacement 有限时间收敛不发散`() {
        // 最坏起点：弹性上限 96dp，v0 = 0（View 层回弹的典型初值）
        val x0 = PagingMotionTokens.ELASTIC_MAX_OFFSET_DP
        var settledAt = -1f
        var t = 0f
        val step = 1f / 240f // 240Hz 帧步进（高于最常见 120Hz 屏幕）
        while (t <= 3f) {
            val x = ElasticMath.springDisplacement(t, x0)
            // 不发散：欠阻尼 v0=0 的能量单调衰减，包络不得超过起点（5% 容差盖住
            // 浮点噪声；x0 本身即 t=0 的峰值）
            assertTrue("t=$t 位移 $x 发散（超过起点 1.05 倍）", abs(x) <= abs(x0) * 1.05f)
            if (settledAt < 0f && ElasticMath.atRest(x)) settledAt = t
            t += step
        }
        assertTrue("3 秒内未落入静止判据（settledAt=$settledAt）", settledAt >= 0f)
        // 收敛后保持静止：包络继续指数衰减，不得残留抖动
        assertTrue(
            "落入判据后 0.5s 仍在抖动",
            ElasticMath.atRest(ElasticMath.springDisplacement(settledAt + 0.5f, x0)),
        )
    }

    @Test // DC-020 §7 · spring_t0
    fun `springDisplacement 零点不跳变`() {
        assertEquals(42f, ElasticMath.springDisplacement(0f, 42f), 0f)
        // t <= 0 语义一致：负时间同样返回 x0（回放/重放不得跳变）
        assertEquals(42f, ElasticMath.springDisplacement(-0.5f, 42f), 0f)
        // 非零初速形态：t=0 仍须精确回到 x0
        assertEquals(7.5f, ElasticMath.springDisplacement(0f, 7.5f, 96f), 0f)
    }

    @Test
    fun `settleDurationSec 有限为正且随初值增大`() {
        val small = ElasticMath.springSettleDurationSec(8f)
        val large = ElasticMath.springSettleDurationSec(96f)
        org.junit.Assert.assertTrue(small > 0f && large > 0f)
        org.junit.Assert.assertTrue("初值越大回弹越久", large > small)
        org.junit.Assert.assertTrue("收敛时长必须有限（防无限动画）", large < 10f)
    }

    @Test
    fun `settleDurationSec 初值低于阈值时为零`() {
        org.junit.Assert.assertEquals(0f, ElasticMath.springSettleDurationSec(0.1f), 0f)
        org.junit.Assert.assertEquals(0f, ElasticMath.springSettleDurationSec(0f), 0f)
    }

    @Test
    fun `settleDurationSec 采样区间收敛（TIME_ORIGIN 起点）`() {
        val settle = ElasticMath.springSettleDurationSec(96f)
        val beyond = ElasticMath.springDisplacement(settle * 1.5f, 96f)
        org.junit.Assert.assertTrue(
            "静止时长 1.5 倍后位移应已低于阈值（实得 $beyond）",
            kotlin.math.abs(beyond) < PagingMotionTokens.ELASTIC_REST_THRESHOLD_DP * 2f,
        )
        org.junit.Assert.assertEquals(0f, ElasticMath.TIME_ORIGIN_SEC, 0f)
    }
}
