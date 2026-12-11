package com.abyss.tools.core.appearance

/**
 * DC-019 · abyss-appearance-prefs-v2（第七轮方案 §4.5 / §6）· 效果分层
 * 四规格（P1，纯 JVM）。
 *
 * ## 分层裁决（ADR-017，方案 §4.5）
 *
 * 现状高斯模糊 / 磨砂 / 蒙层 / 玻璃采样四层效果全挤在 `blurEnabled`
 * 一个开关下，关掉即全隐藏（S4 症状）。v2 把四层拆为**正交独立开关 +
 * 独立强度**，任一开关状态变化不影响其他三层参数与可见性（FR-015）：
 *
 *  - L1 高斯模糊：`GaussianBlurProfile`（档位乘性缩放，沿用既有
 *    `BlurSpec.radius/quality/target` 几何参数，不另立第二套数值）；
 *  - L2 磨砂/霜面：[FrostSpec]（[FrostKernel] 消费）；
 *  - L3 蒙层：[ScrimSpec]（总开关独立，alpha 沿用 0..0.75 值域）；
 *  - L4 玻璃采样：[GlassSampleSpec]（采样面分辨率档，替代
 *    `GLASS_SNAPSHOT_SCALE = 3` 硬编码 —— P2 接线）。
 *
 * 全部 fail-closed：非法枚举 / 越界值读取侧回落默认，写入侧 coerce
 * （FR-018）；新增项默认全关 / 趋零 = 零打扰，不迁移不改变现状观感。
 */

/**
 * 高斯模糊档位（方案 §7.2：档位间只允许对已标定参数做**乘性缩放**，
 * 不引入第二套未标定数值；`REFERENCE` 待参考图标定（P5），未标定前
 * UI 必须置灰并回执「参考图未标定」，禁止假成功 —— FR-019）。
 */
enum class GaussianBlurProfile(
    /** 相对 baseline 的乘性系数（作用于 radius；downscale 不动）。 */
    val radiusScale: Float,
) {
    /** 基线：radius 12 / downscale 4 / 两趟 box blur（现状默认，待标定）。 */
    BASELINE(1.0f),

    /** 轻：baseline × 0.5。 */
    LIGHT(0.5f),

    /** 标准：baseline × 1.25。 */
    STANDARD(1.25f),

    /** 浓：baseline × 1.75。 */
    STRONG(1.75f),

    /** 参考图档：未标定（[BlurReference.isCalibrated] == false 时置灰）。 */
    REFERENCE(1.0f),
    ;

    companion object {
        /** fail-closed：未知枚举回落 BASELINE。 */
        fun fromStorage(raw: String?): GaussianBlurProfile =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: BASELINE
    }
}

/**
 * L2 磨砂/霜面规格（FR-016）：独立开关 + 强度 0..1。
 *
 * 强度语义：0 = 完全透明（直出下层）；1 = 最重霜面。
 * `FrostKernel.apply` 消费；即时预览 + 去抖重算在 UI 层（P4）。
 */
data class FrostSpec(
    val enabled: Boolean = false,
    val intensity: Float = DEFAULT_INTENSITY,
) {
    companion object {
        const val MAX_INTENSITY = 1f
        const val DEFAULT_INTENSITY = 0.35f

        /** fail-closed：越界拒绝（require 抛出）而非静默截断（ADR-007）。 */
        fun intensityOrThrow(raw: Float): Float {
            require(raw in 0f..MAX_INTENSITY) { "磨砂强度越界：$raw（合法区间 0..1）" }
            return raw
        }
    }
}

/**
 * L3 蒙层规格：总开关独立（S4：不再随高斯开关一起消失），
 * alpha 沿用 DC-013 / N-WP-005 的 0..0.75 值域与迁移纪律。
 */
data class ScrimSpec(
    val enabled: Boolean = true,
    val alpha: Float = 0.1f,
) {
    companion object {
        /** fail-closed：越界拒绝（require 抛出）而非静默截断。 */
        fun alphaOrThrow(raw: Float): Float {
            require(raw in 0f..0.75f) { "蒙层越界：$raw（合法区间 0..0.75）" }
            return raw
        }
    }
}

/**
 * L4 玻璃采样面规格（FR-005 / AC-005）：采样面分辨率档替代
 * `GLASS_SNAPSHOT_SCALE = 3` 硬编码 —— 1 高清（无 3× 放大糊）/
 * 2 默认 / 3 性能；重录硬上限 ≤4fps 不变（N-BG-002 口径，P2 接线）。
 */
data class GlassSampleSpec(
    val enabled: Boolean = true,
    val snapshotScale: Int = DEFAULT_SNAPSHOT_SCALE,
) {
    companion object {
        const val DEFAULT_SNAPSHOT_SCALE = 2

        /** fail-closed：未知档位（含越界）回落默认 2。 */
        fun snapshotScaleFromStorage(raw: Int): Int =
            if (raw in 1..3) raw else DEFAULT_SNAPSHOT_SCALE
    }
}

/**
 * 应用内壁纸浅色蒙层上限与默认（FR-006 / AC-004）：替代硬编码
 * `0.7f`（S1 根因：浅色主题光斑被洗白）。深色 0.12 为**常量保留、
 * 不参数化**（方案 AC-004 口径；FR-006 落库按此修正）。
 */
object InAppWallpaperScrimPolicy {
    /** 深色主题蒙层（常量，N-WP-004 实证观感口径）。 */
    const val DARK = 0.12f

    /** 浅色主题默认蒙层（从 0.7 根治到 0.25）。 */
    const val LIGHT_DEFAULT = 0.25f

    /** 浅色主题值域上限（与 DC-013 scrim 同口径）。 */
    const val LIGHT_MAX = 0.75f

    /** fail-closed：越界拒绝（require 抛出）而非静默截断。 */
    fun lightOrThrow(raw: Float): Float {
        require(raw in 0f..LIGHT_MAX) { "浅色蒙层越界：$raw（合法区间 0..$LIGHT_MAX）" }
        return raw
    }
}
