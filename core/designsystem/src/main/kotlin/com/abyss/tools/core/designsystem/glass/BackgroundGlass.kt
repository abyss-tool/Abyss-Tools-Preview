package com.abyss.tools.core.designsystem.glass

import androidx.compose.runtime.compositionLocalOf
import com.abyss.tools.core.common.AbyssEdgeTint
import com.abyss.tools.core.common.background.PlaybackMode
import com.abyss.tools.core.common.background.SamplePolicy

/**
 * N-BG-002 §3.2 · 背景派生的玻璃注入通道（glass 包唯一归口，AGENTS.md 模块纪律 1）。
 *
 * 三个新 CompositionLocal 与既有十个 `LocalGlass*` 同在 AbyssRoot 单点
 * provide（FEAT-042 单点接线纪律）；玻璃效果链记忆块需补读
 * [LocalBackgroundGlassProfile]，否则自适应变化不重绘（FEAT-042 FR-003
 * 已登记的同款教训）。
 *
 * 优先级（N-BG-002 §3.4，不覆盖用户精调）：
 *   用户 FEAT-042 值（glassIntensity / glassBlurScale / glassLensScale /
 *   glassTintOpacity / glassEdgeGlow / glassEdgeTint）
 *     > [AdaptiveGlass] 乘性系数（tintScale / scrimAlpha）
 *     > GlassPalette 三档默认值
 */

/** 背景派生的玻璃档：只作乘性系数，不改 GlassPalette 三档本体。 */
val LocalBackgroundGlassProfile = compositionLocalOf {
    GlassBackgroundProfile.AUTO
}

/**
 * 已解析的自适应调整结果（AdaptiveGlass.derive 的输出，由 AbyssRoot 按
 * 背景统计量单点 provide；glass 效果链只读消费）。
 * 默认 [AdaptiveGlass.NEUTRAL] = 零干预。
 */
val LocalBackgroundGlassAdjustment = compositionLocalOf { AdaptiveGlass.NEUTRAL }

/** 当前玻璃采样策略（诊断页可读，不驱动效果链）。 */
val LocalBackdropSourcePolicy = compositionLocalOf { SamplePolicy.SAMPLE_1FPS }

/** 可见播放模式（播放层与诊断页可读）。 */
val LocalPlaybackMode = compositionLocalOf { PlaybackMode.LIVE }

/** 背景派生玻璃档（与 core:common 的 GlassProfile 同域，glass 包内归口别名）。 */
enum class GlassBackgroundProfile {
    /** 按背景亮度 / 方差自动派生乘性系数。 */
    AUTO,

    /** 亮色背景：加深 scrim、压低 tint alpha。 */
    LIGHT_NEUTRAL,

    /** 暗色背景：保留 tint、轻 scrim。 */
    DARK_NEUTRAL,

    /** 中性：不干预（等效关闭自适应）。 */
    NEUTRAL,
    ;
}

/**
 * N-BG-002 §3.2 / FR-005~FR-008 · 玻璃自适应纯函数。
 *
 * 输入背景统计量（平均亮度 luma / 方差 variance，0..1 归一化）与主题明度，
 * 输出乘性系数与建议 —— 任何异常调用侧一律 `runCatching` 回落 [NEUTRAL]
 * 中性值（自适应不得成为新的崩溃源，与 GlassProbe / RenderSafeMode 的
 * fail-open 自保纪律一致）。
 */
object AdaptiveGlass {

    /** 正文对比度下限（FR-006：≥4.5:1 由 scrim 兜底）。 */
    const val MAX_SCRIM_ALPHA = 0.55f

    /** 自适应结果（全部为乘性 / 建议值，不覆盖用户 FEAT-042 精调）。 */
    data class GlassAdjustment(
        /** 背景层之上 scrim alpha（0–0.55；由亮背景自动加深）。 */
        val scrimAlpha: Float,
        /** barTintStart / End 乘性系数（0.6–1.2）。 */
        val tintScale: Float,
        /** 色温建议（仅提示，不改写用户选择）。 */
        val suggestedEdgeTint: AbyssEdgeTint,
        /** true → 低纹理背景：UI 提示「玻璃效果不明显」（不替换用户资产）。 */
        val lowTexture: Boolean,
        /** false → 对比度不足：自动加深 scrim 至上限内并给人话提示。 */
        val contrastOk: Boolean,
    )

    /** 中性回落值（NEUTRAL 档 / 任何异常的 fail-open 出口）。 */
    val NEUTRAL = GlassAdjustment(
        scrimAlpha = 0f,
        tintScale = 1f,
        suggestedEdgeTint = AbyssEdgeTint.DEFAULT,
        lowTexture = false,
        contrastOk = true,
    )

    /**
     * 纯函数派生：亮度 / 方差 / 主题明度 → scrim 与 tint 乘性系数。
     *
     *  - 亮背景（luma 高）→ scrim 走高、tint 放大（保正文可读）；
     *  - 暗背景 → scrim 收低、tint 保留（不糊成白块）；
     *  - 低方差（low texture）→ lowTexture = true（玻璃缺高频纹理可折射，
     *    提示换纹理丰富的壁纸，但不自动替换）；
     *  - 建议色温：暖色（高 luma 偏暖）→ WARM，否则 COLD（仅建议）。
     */
    fun derive(
        luma: Float,
        variance: Float,
        darkTheme: Boolean,
        profile: GlassBackgroundProfile = GlassBackgroundProfile.AUTO,
    ): GlassAdjustment {
        // 固定档直接取固定系数（AUTO 才走统计量派生）。
        when (profile) {
            GlassBackgroundProfile.NEUTRAL -> return NEUTRAL
            GlassBackgroundProfile.LIGHT_NEUTRAL -> return GlassAdjustment(
                scrimAlpha = 0.3f,
                tintScale = 0.85f,
                suggestedEdgeTint = AbyssEdgeTint.COLD,
                lowTexture = false,
                contrastOk = true,
            )
            GlassBackgroundProfile.DARK_NEUTRAL -> return GlassAdjustment(
                scrimAlpha = 0f,
                tintScale = 1.1f,
                suggestedEdgeTint = AbyssEdgeTint.COLD,
                lowTexture = false,
                contrastOk = true,
            )
            GlassBackgroundProfile.AUTO -> Unit
        }
        val l = luma.coerceIn(0f, 1f)
        val v = variance.coerceIn(0f, 1f)

        val lowTexture = v < 0.02f
        val scrimBase = when {
            l > 0.6f -> (l - 0.6f) / 0.4f * 0.45f
            l < 0.25f -> 0f
            else -> 0.08f
        }
        val scrim = scrimBase.coerceIn(0f, MAX_SCRIM_ALPHA)
        // 暗主题下玻璃 tint 保留（不叠加白膜），亮主题微降防糊。
        val tintScale = if (darkTheme) 1f else (1.15f - l * 0.35f).coerceIn(0.6f, 1.2f)
        val suggested = if (l > 0.55f && v > 0.05f) AbyssEdgeTint.WARM else AbyssEdgeTint.COLD
        // 对比度粗判：中亮 + 高方差背景上正文风险最大 → scrim 需再加深。
        val contrastOk = !(l in 0.35f..0.7f && scrim < 0.18f && v > 0.08f)
        val finalScrim = if (contrastOk) scrim else (scrim + 0.15f).coerceAtMost(MAX_SCRIM_ALPHA)
        return GlassAdjustment(
            scrimAlpha = finalScrim,
            tintScale = tintScale,
            suggestedEdgeTint = suggested,
            lowTexture = lowTexture,
            contrastOk = contrastOk || finalScrim >= 0.3f,
        )
    }
}
