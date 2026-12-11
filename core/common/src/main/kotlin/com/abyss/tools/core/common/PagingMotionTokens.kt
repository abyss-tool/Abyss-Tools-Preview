package com.abyss.tools.core.common

enum class PagingLabelVisibility { LABELED }

/**
 * abyss-paging-motion-v1 —— 分页过渡壳动效唯一数值来源（DC-020）。
 *
 * 纯 JVM：零 Android / 零 Compose / 零 View 依赖（ARC-008）。
 * 字段语义变更须升 v2 并同步 N-UI-004 / DC-020 / QA-008。
 *
 * v1 冻结字段（DC-020 §6，语义变更须升 abyss-paging-motion-v2）：
 * FLAT_PARALLAX / FLAT_ALPHA / FLAT_SCALE / FLAT_TRANSLATION_Z /
 * FLING_MOMENTUM_ENABLED / BNV_LABEL_VISIBILITY / HEADER_ELASTIC_ENABLED /
 * EDGE_EFFECT_STRETCH_MIN_SDK。
 *
 * 失败语义（fail-closed，§5）：[validate] 非空 → 调用方必须拒绝启用过渡壳
 * （关闭 PAGING_BRIDGE_V1、走旧壳、给人话提示），不得静默改用默认值；
 * core:common 保持纯 JVM，只返回违规列表，诊断日志由 :app 侧落。
 */
object PagingMotionTokens {
    const val CONTRACT_VERSION: String = "abyss-paging-motion-v1"

    // A · Flat Paging
    const val FLAT_SCROLL_DURATION_MS: Int = 220
    const val FLAT_PARALLAX: Float = 0f
    const val FLAT_ALPHA: Float = 1f
    const val FLAT_SCALE: Float = 1f
    const val FLAT_TRANSLATION_Z: Float = 0f
    const val OFFSCREEN_PAGE_LIMIT: Int = 1
    const val FLAT_SNAP_DISTANCE_RATIO: Float = 0.5f
    const val FLING_MOMENTUM_ENABLED: Boolean = false
    const val TOUCH_SLOP_RATIO: Float = 1.2f

    // B · Elastic Overscroll
    const val ELASTIC_MAX_OFFSET_DP: Float = 96f
    const val ELASTIC_RESISTANCE: Float = 2.0f
    const val ELASTIC_TOPBAR_STRETCH_MAX_DP: Float = 24f
    const val ELASTIC_SPRING_STIFFNESS: Float = 220f
    const val ELASTIC_SPRING_DAMPING_RATIO: Float = 0.82f
    const val ELASTIC_REST_THRESHOLD_DP: Float = 0.5f
    const val ELASTIC_REFRESH_HANDOFF_DP: Float = 48f
    const val ELASTIC_HORIZONTAL_MAX_DP: Float = 12f
    // N-ANIM-002 FR-006⑥：默认 1.5f → 0f（合法区间 [0,4] 内调整，不升
    // v2）—— 换页期边界倾斜是「晃」的组成源；机制保留（消费方
    // AbyssEdgeEffect 照常读取），后续真机验收后如需恢复为显式改值。
    const val ELASTIC_EDGE_TILT_DEG: Float = 0f
    const val ELASTIC_ENABLED: Boolean = true

    // C · 形状与兼容
    const val BNV_ACTIVE_INDICATOR_CORNER_DP: Float = 16f
    val BNV_LABEL_VISIBILITY: PagingLabelVisibility = PagingLabelVisibility.LABELED
    const val EDGE_EFFECT_STRETCH_MIN_SDK: Int = 31
    const val HEADER_ELASTIC_ENABLED: Boolean = false

    /** 启动期校验：返回全部违规项；空列表 = 契约有效。调用方不得静默使用默认值。 */
    fun validate(): List<String> = validateValues(
        flatScrollDurationMs = FLAT_SCROLL_DURATION_MS,
        offscreenPageLimit = OFFSCREEN_PAGE_LIMIT,
        touchSlopRatio = TOUCH_SLOP_RATIO,
        elasticMaxOffsetDp = ELASTIC_MAX_OFFSET_DP,
        elasticResistance = ELASTIC_RESISTANCE,
        elasticSpringStiffness = ELASTIC_SPRING_STIFFNESS,
        elasticSpringDampingRatio = ELASTIC_SPRING_DAMPING_RATIO,
        elasticRestThresholdDp = ELASTIC_REST_THRESHOLD_DP,
        elasticRefreshHandoffDp = ELASTIC_REFRESH_HANDOFF_DP,
        elasticHorizontalMaxDp = ELASTIC_HORIZONTAL_MAX_DP,
        elasticEdgeTiltDeg = ELASTIC_EDGE_TILT_DEG,
        bnvActiveIndicatorCornerDp = BNV_ACTIVE_INDICATOR_CORNER_DP,
        flatParallax = FLAT_PARALLAX,
        flatAlpha = FLAT_ALPHA,
        flatScale = FLAT_SCALE,
        flatTranslationZ = FLAT_TRANSLATION_Z,
        flingMomentumEnabled = FLING_MOMENTUM_ENABLED,
        headerElasticEnabled = HEADER_ELASTIC_ENABLED,
    )

    /**
     * 校验内核（参数化形态）：默认参数即字段当前值，[validate] 在此收口。
     *
     * 为什么需要它（DC-020 §7 range_guard）：本契约字段全部是 const —— 编译期
     * 内联进调用方，JVM 反射改写静态 final 字段不可行也不可靠；单测通过本
     * 内核构造「越界副本」，逐字段断言违规名单，语义与 §3 的 buildList 完全
     * 同构（含 frozen-flat 联合校验）。internal 可见性保证不外泄公共 API。
     */
    internal fun validateValues(
        flatScrollDurationMs: Int = FLAT_SCROLL_DURATION_MS,
        offscreenPageLimit: Int = OFFSCREEN_PAGE_LIMIT,
        touchSlopRatio: Float = TOUCH_SLOP_RATIO,
        elasticMaxOffsetDp: Float = ELASTIC_MAX_OFFSET_DP,
        elasticResistance: Float = ELASTIC_RESISTANCE,
        elasticSpringStiffness: Float = ELASTIC_SPRING_STIFFNESS,
        elasticSpringDampingRatio: Float = ELASTIC_SPRING_DAMPING_RATIO,
        elasticRestThresholdDp: Float = ELASTIC_REST_THRESHOLD_DP,
        elasticRefreshHandoffDp: Float = ELASTIC_REFRESH_HANDOFF_DP,
        elasticHorizontalMaxDp: Float = ELASTIC_HORIZONTAL_MAX_DP,
        elasticEdgeTiltDeg: Float = ELASTIC_EDGE_TILT_DEG,
        bnvActiveIndicatorCornerDp: Float = BNV_ACTIVE_INDICATOR_CORNER_DP,
        flatParallax: Float = FLAT_PARALLAX,
        flatAlpha: Float = FLAT_ALPHA,
        flatScale: Float = FLAT_SCALE,
        flatTranslationZ: Float = FLAT_TRANSLATION_Z,
        flingMomentumEnabled: Boolean = FLING_MOMENTUM_ENABLED,
        headerElasticEnabled: Boolean = HEADER_ELASTIC_ENABLED,
    ): List<String> = buildList {
        fun check(name: String, ok: Boolean) { if (!ok) add(name) }
        check("FLAT_SCROLL_DURATION_MS", flatScrollDurationMs in 120..400)
        check("OFFSCREEN_PAGE_LIMIT", offscreenPageLimit in 1..2)
        check("TOUCH_SLOP_RATIO", touchSlopRatio in 1.0f..2.0f)
        check("ELASTIC_MAX_OFFSET_DP", elasticMaxOffsetDp in 0f..160f)
        check("ELASTIC_RESISTANCE", elasticResistance in 1.0f..5.0f)
        check("ELASTIC_SPRING_STIFFNESS", elasticSpringStiffness in 50f..600f)
        check("ELASTIC_SPRING_DAMPING_RATIO", elasticSpringDampingRatio in 0.5f..1.0f)
        check("ELASTIC_REST_THRESHOLD_DP", elasticRestThresholdDp > 0f && elasticRestThresholdDp <= 2f)
        check("ELASTIC_REFRESH_HANDOFF_DP", elasticRefreshHandoffDp > 0f && elasticRefreshHandoffDp <= elasticMaxOffsetDp)
        check("ELASTIC_HORIZONTAL_MAX_DP", elasticHorizontalMaxDp in 0f..32f)
        check("ELASTIC_EDGE_TILT_DEG", elasticEdgeTiltDeg in 0f..4f)
        check("BNV_ACTIVE_INDICATOR_CORNER_DP", bnvActiveIndicatorCornerDp in 0f..16f)
        check("frozen-flat", flatParallax == 0f && flatAlpha == 1f && flatScale == 1f &&
            flatTranslationZ == 0f && !flingMomentumEnabled && !headerElasticEnabled)
    }
}
