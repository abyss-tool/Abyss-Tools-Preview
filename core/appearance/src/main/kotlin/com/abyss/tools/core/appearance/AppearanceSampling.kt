package com.abyss.tools.core.appearance

/**
 * 解码采样选择（N-WP-005 画质修复 · 纯函数，零 Android 依赖可 JVM 单测）。
 *
 * 旧采样循环只按宽度单维收敛（宽 ≥ 屏宽即止）：宽高比错配（横图上
 * 竖屏 / 竖图上近方屏）时高度不足由 Crop 放大补齐，全屏下发虚 ——
 * 「画质太低」的采样侧根因。新语义：
 *
 *  - **像素预算**（调用方给 `screenW×screenH×2.5`，下限 2M 像素）是
 *    内存硬上界（ARGB_8888 ≈ 26MB 持有位图，§5.8 预算按壁纸语义上浮，
 *    OOM runCatching 兜底不变）；
 *  - 预算内取**最小 inSampleSize**（2 的幂）—— 画质最大化；预算外持续
 *    翻倍直到入预算；
 *  - 图小于预算（含小于屏幕）时 sample=1：放大不可避免，保留全部原始
 *    像素，不再二次折损。
 */
internal fun pickSampleSize(srcW: Int, srcH: Int, budgetPx: Long): Int {
    require(srcW > 0 && srcH > 0) { "采样源尺寸非法：$srcW×$srcH" }
    require(budgetPx > 0) { "像素预算非法：$budgetPx" }
    var sample = 1
    while ((srcW / sample).toLong() * (srcH / sample) > budgetPx) {
        val next = sample * 2
        // 防御：图已小于 1 像素粒度（极小图），不再折半
        if (srcW / next < 1 || srcH / next < 1) break
        sample = next
    }
    return sample
}
