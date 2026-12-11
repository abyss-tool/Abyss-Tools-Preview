package com.abyss.tools.core.appearance

/**
 * DC-019（第七轮方案 §7.3）· 磨砂/霜面内核（P1，纯 Kotlin）。
 *
 * 与 [StackBlurKernel] 同纪律：输入 ARGB 像素数组、输出同尺寸数组，
 * 与 Bitmap 解耦，可 JVM 单测（零 Android 依赖，ADR-013-B 静态预计算，
 * 运行期零 GPU pass）。
 *
 * 效果构成（方案 §7.3「确定性噪点 + 霜膜 tint + 颗粒」）：
 *  - **霜膜 tint**：按主题黑/白半透明覆盖（深色主题深霜 / 浅色主题
 *    白霜），混合系数 = intensity × 0.45 —— 保证最重档仍透出底层内容；
 *  - **颗粒**：确定性伪随机**亮度**噪点（同像素 R/G/B 三通道加同一
 *    噪声 → 灰度输入不引入色偏），幅度 = intensity × 24 / 255；
 *  - **确定性**：xorshift32 以 seed 驱动，同参数逐像素可复现
 *    （FR-016 纯 JVM 可单测且确定性；golden 基线可锁）。
 *
 * 不变量（单测钉死）：`intensity == 0` → 恒等返回；同 seed 同输出；
 * 灰度输入 → 灰度输出；输出恒在 0..255 钳制域。
 */
object FrostKernel {

    /** 霜膜 tint 最大混合系数（intensity = 1 时；保底透出下层）。 */
    private const val TINT_MAX_ALPHA = 0.45f

    /** 颗粒最大幅度（intensity = 1 时，255 制）。 */
    private const val GRAIN_MAX_AMPLITUDE = 24f

    /**
     * 磨砂霜面：[src]（ARGB，长宽 [w] × [h]）按 [intensity]（0..1）施加
     * 霜膜 + 颗粒；[darkTheme] 决定霜膜黑/白；[seed] 固定逐像素可复现。
     */
    fun apply(
        src: IntArray,
        w: Int,
        h: Int,
        intensity: Float,
        darkTheme: Boolean,
        seed: Long = 42L,
    ): IntArray {
        require(src.size == w * h) { "像素数不符：${src.size} ≠ $w×$h" }
        FrostSpec.intensityOrThrow(intensity)
        if (intensity == 0f) return src.copyOf()

        val tintAlpha = intensity * TINT_MAX_ALPHA
        val grainAmplitude = intensity * GRAIN_MAX_AMPLITUDE
        // 霜膜基色（亮度域）：深色主题深霜 / 浅色主题白霜。
        val tintLuma = if (darkTheme) 0 else 255
        val keep = 1f - tintAlpha
        val out = IntArray(src.size)
        var state = seedToState(seed)
        for (i in src.indices) {
            val p = src[i]
            val a = (p shr 24) and 0xFF
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            state = xorshift(state)
            val grain = stateToUnit(state) * grainAmplitude
            val nr = (r * keep + tintLuma * tintAlpha + grain).toInt().coerceIn(0, 255)
            val ng = (g * keep + tintLuma * tintAlpha + grain).toInt().coerceIn(0, 255)
            val nb = (b * keep + tintLuma * tintAlpha + grain).toInt().coerceIn(0, 255)
            out[i] = (a shl 24) or (nr shl 16) or (ng shl 8) or nb
        }
        return out
    }

    /** xorshift32 状态（非零种子；Long 种子混淆落 32 位非零域）。 */
    private fun seedToState(seed: Long): Int {
        val folded = ((seed xor (seed ushr 33)) and 0x7FFFFFFF).toInt()
        return if (folded == 0) 0x9E3779B9.toInt() else folded
    }

    /** xorshift32 单步（输入非零 → 输出非零）。 */
    private fun xorshift(x: Int): Int {
        var v = x
        v = v xor (v shl 13)
        v = v xor (v ushr 17)
        v = v xor (v shl 5)
        return v
    }

    /** 状态 → Float ∈ [-1, 1]（确定性，无 kotlin.random 依赖）。 */
    private fun stateToUnit(state: Int): Float =
        ((state ushr 8).toFloat() / 8388607f) - 1f
}
