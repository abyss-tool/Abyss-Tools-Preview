package com.abyss.tools.core.common.background

import kotlin.math.abs

/**
 * N-BG-005 §3.1 · 轻量互动数学（纯 JVM）。
 *
 * 四类互动事件（TOUCH / GYRO / TIME_OF_DAY / POWER_STATE）的归一化计算：
 *  - [parallaxOffset]：传感器 / 触点输入 → 视差偏移（系数与
 *    `WallpaperScene.PARALLAX_FACTOR = 0.08f` 同口径）；
 *  - [clampOffset]：偏移夹取到安全范围（防越界拉空）。
 */
object InteractionMath {

    /** 与 feature:wallpaper 的 WallpaperScene.PARALLAX_FACTOR 同数值口径。 */
    const val DEFAULT_PARALLAX_FACTOR = 0.08f

    /** 二维偏移（归一化前：像素或无量纲输入）。 */
    data class Offset2D(
        val x: Float,
        val y: Float,
    )

    /**
     * 视差偏移：输入（[-1, 1] 归一化倾斜 / 触点增量）× 系数 → 偏移。
     * 越界系数夹取到 0..0.2（读取侧兜底，契约层写入口径见 DC-014 FR-005）。
     */
    fun parallaxOffset(tiltX: Float, tiltY: Float, factor: Float): Offset2D {
        val f = if (factor.isNaN() || factor < 0f) DEFAULT_PARALLAX_FACTOR else factor.coerceAtMost(0.2f)
        return Offset2D(
            x = (tiltX.coerceIn(-1f, 1f)) * f,
            y = (tiltY.coerceIn(-1f, 1f)) * f,
        )
    }

    /** 偏移夹取（|x|、|y| ≤ [maxAbs]；防视差把背景拉出屏幕）。 */
    fun clampOffset(offset: Offset2D, maxAbs: Float = 0.2f): Offset2D =
        Offset2D(
            x = offset.x.coerceIn(-maxAbs, maxAbs),
            y = offset.y.coerceIn(-maxAbs, maxAbs),
        )

    /**
     * 陀螺仪倾斜归一化：弧度输入（[-π, π]）→ [-1, 1] 线性映射。
     * NaN / 无穷 → 0（fail-closed，绝不让传感器坏值进入渲染层）。
     */
    fun normalizeTilt(radians: Float): Float {
        if (radians.isNaN() || radians.isInfinite()) return 0f
        return (radians / Math.PI.toFloat() * 2f).coerceIn(-1f, 1f)
    }

    /** 偏移趋零判定（互动静默期释放传感器高频读数；POWER_STATE 降频用）。 */
    fun isIdle(offset: Offset2D, epsilon: Float = 0.001f): Boolean =
        abs(offset.x) < epsilon && abs(offset.y) < epsilon
}
