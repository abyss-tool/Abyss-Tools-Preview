package com.abyss.tools.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * DC-020 §7 · PagingMotionTokens 契约单测（纯 JVM）。
 *
 * - validate_default：默认值全部合法（fail-closed 校验基线）；
 * - frozen_fields：v1 冻结字段逐字等于 §3 默认值（防静默漂移）；
 * - range_guard：越界副本（validateValues 测试替身）逐一返回违规字段名；
 *   跨字段耦合（HANDOFF ≤ MAX）触发时按校验序联合返回全部违规项。
 */
class PagingMotionTokensTest {

    @Test // DC-020 §7 · validate_default
    fun `validate 默认契约零违规`() {
        val violations = PagingMotionTokens.validate()
        assertTrue("默认值必须通过校验，实际违规：$violations", violations.isEmpty())
    }

    @Test // DC-020 §7 · frozen_fields
    fun `v1 冻结字段逐字等于规格默认值`() {
        // §6 冻结清单 8 项（§7 表述「7 个」为编制笔误，按 §6 全集断言更严）
        assertEquals(0f, PagingMotionTokens.FLAT_PARALLAX, 0f)
        assertEquals(1f, PagingMotionTokens.FLAT_ALPHA, 0f)
        assertEquals(1f, PagingMotionTokens.FLAT_SCALE, 0f)
        assertEquals(0f, PagingMotionTokens.FLAT_TRANSLATION_Z, 0f)
        assertEquals(false, PagingMotionTokens.FLING_MOMENTUM_ENABLED)
        assertEquals(PagingLabelVisibility.LABELED, PagingMotionTokens.BNV_LABEL_VISIBILITY)
        // N-ANIM-002 FR-006⑥：边界倾斜默认调 0（合法区间内默认值调整，
        // 不属 v1 冻结清单 —— 换页零晃动根治，机制保留默认零倾斜）。
        assertEquals(0f, PagingMotionTokens.ELASTIC_EDGE_TILT_DEG, 0f)
        assertEquals(false, PagingMotionTokens.HEADER_ELASTIC_ENABLED)
        assertEquals(31, PagingMotionTokens.EDGE_EFFECT_STRETCH_MIN_SDK)
        // 契约版本串同步钉死
        assertEquals("abyss-paging-motion-v1", PagingMotionTokens.CONTRACT_VERSION)
    }

    @Test // DC-020 §7 · range_guard
    fun `越界副本逐一返回违规字段名`() {
        // 断言「恰好只返回这一个字段名」：其余字段保持默认 → 无连带误报；
        // 例外：HANDOFF ≤ MAX 为跨字段耦合校验（DC-020 §5「HANDOFF > MAX 视为契约
        // 违规，validate 覆盖」）—— 负 MAX 必然连带 HANDOFF 越界，按校验序联合返回
        fun assertViolates(expected: String, actual: List<String>) {
            assertEquals(listOf(expected), actual)
        }

        // A 组
        assertViolates("FLAT_SCROLL_DURATION_MS", PagingMotionTokens.validateValues(flatScrollDurationMs = 119))
        assertViolates("FLAT_SCROLL_DURATION_MS", PagingMotionTokens.validateValues(flatScrollDurationMs = 401))
        assertViolates("OFFSCREEN_PAGE_LIMIT", PagingMotionTokens.validateValues(offscreenPageLimit = 0))
        assertViolates("OFFSCREEN_PAGE_LIMIT", PagingMotionTokens.validateValues(offscreenPageLimit = 3))
        assertViolates("TOUCH_SLOP_RATIO", PagingMotionTokens.validateValues(touchSlopRatio = 0.9f))
        assertViolates("TOUCH_SLOP_RATIO", PagingMotionTokens.validateValues(touchSlopRatio = 2.1f))

        // B 组
        // MAX 为负：HANDOFF(48) 必然 > MAX → 两项按校验序联合违规（fail-closed 不吞并不静默）
        assertEquals(
            listOf("ELASTIC_MAX_OFFSET_DP", "ELASTIC_REFRESH_HANDOFF_DP"),
            PagingMotionTokens.validateValues(elasticMaxOffsetDp = -0.1f),
        )
        assertViolates("ELASTIC_MAX_OFFSET_DP", PagingMotionTokens.validateValues(elasticMaxOffsetDp = 160.5f))
        assertViolates("ELASTIC_RESISTANCE", PagingMotionTokens.validateValues(elasticResistance = 0.9f))
        assertViolates("ELASTIC_RESISTANCE", PagingMotionTokens.validateValues(elasticResistance = 5.1f))
        assertViolates("ELASTIC_SPRING_STIFFNESS", PagingMotionTokens.validateValues(elasticSpringStiffness = 49f))
        assertViolates("ELASTIC_SPRING_STIFFNESS", PagingMotionTokens.validateValues(elasticSpringStiffness = 601f))
        assertViolates("ELASTIC_SPRING_DAMPING_RATIO", PagingMotionTokens.validateValues(elasticSpringDampingRatio = 0.49f))
        assertViolates("ELASTIC_SPRING_DAMPING_RATIO", PagingMotionTokens.validateValues(elasticSpringDampingRatio = 1.1f))
        assertViolates("ELASTIC_REST_THRESHOLD_DP", PagingMotionTokens.validateValues(elasticRestThresholdDp = 0f))
        assertViolates("ELASTIC_REST_THRESHOLD_DP", PagingMotionTokens.validateValues(elasticRestThresholdDp = 2.1f))
        // 刷新交回阈值：非正 & 超过 MAX 均违规（§5：HANDOFF > MAX 视为契约违规）
        assertViolates("ELASTIC_REFRESH_HANDOFF_DP", PagingMotionTokens.validateValues(elasticRefreshHandoffDp = 0f))
        assertViolates("ELASTIC_REFRESH_HANDOFF_DP", PagingMotionTokens.validateValues(elasticRefreshHandoffDp = 96.5f))
        assertViolates("ELASTIC_HORIZONTAL_MAX_DP", PagingMotionTokens.validateValues(elasticHorizontalMaxDp = -1f))
        assertViolates("ELASTIC_HORIZONTAL_MAX_DP", PagingMotionTokens.validateValues(elasticHorizontalMaxDp = 32.5f))
        assertViolates("ELASTIC_EDGE_TILT_DEG", PagingMotionTokens.validateValues(elasticEdgeTiltDeg = -0.1f))
        assertViolates("ELASTIC_EDGE_TILT_DEG", PagingMotionTokens.validateValues(elasticEdgeTiltDeg = 4.5f))

        // C 组
        assertViolates("BNV_ACTIVE_INDICATOR_CORNER_DP", PagingMotionTokens.validateValues(bnvActiveIndicatorCornerDp = 16.5f))

        // frozen-flat：任一冻结字段被改动 → 联合违规名单命中
        assertViolates("frozen-flat", PagingMotionTokens.validateValues(flatParallax = 0.3f))
        assertViolates("frozen-flat", PagingMotionTokens.validateValues(flatAlpha = 0.5f))
        assertViolates("frozen-flat", PagingMotionTokens.validateValues(flatScale = 0.9f))
        assertViolates("frozen-flat", PagingMotionTokens.validateValues(flatTranslationZ = 4f))
        assertViolates("frozen-flat", PagingMotionTokens.validateValues(flingMomentumEnabled = true))
        assertViolates("frozen-flat", PagingMotionTokens.validateValues(headerElasticEnabled = true))

        // 多字段同时越界：违规名单按校验顺序完整返回（不吞并不静默）
        assertEquals(
            listOf("FLAT_SCROLL_DURATION_MS", "ELASTIC_RESISTANCE", "frozen-flat"),
            PagingMotionTokens.validateValues(
                flatScrollDurationMs = 401,
                elasticResistance = 5.5f,
                flatParallax = 0.1f,
            ),
        )
    }
}
