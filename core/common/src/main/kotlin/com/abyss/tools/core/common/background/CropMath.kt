package com.abyss.tools.core.common.background

/**
 * N-BG-001 §4 / N-BG-004 §3.2 · 居中裁剪数学（纯 JVM）。
 *
 * 预览与生效共用同一函数（FEAT-012「预览与真实共用同一绘制实现」纪律）：
 *  - [centerCropHint]：按屏幕比例计算居中裁剪矩形（像素坐标），供
 *    `WallpaperManager.setStream(visibleCropHint, …)` 与可见层 ContentScale
 *    共用口径，禁止 fitXY 式拉伸形变；
 *  - [inSampleSize]：按目标长边算 2 的幂降采样分母，禁止全尺寸
 *    ARGB_8888 解码 OOM。
 */
object CropMath {

    /** 归一化裁剪矩形（0–1；供预览卡与生效层共用）。 */
    data class CropRect(
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float,
    ) {
        init {
            require(left in 0f..1f && right in 0f..1f && top in 0f..1f && bottom in 0f..1f) {
                "裁剪矩形必须归一化"
            }
            require(left < right && top < bottom) { "裁剪矩形不可反转" }
        }

        val width: Float get() = right - left
        val height: Float get() = bottom - top
    }

    /**
     * 居中裁剪矩形（归一化）：图片在屏幕比例下「满铺不形变」的可视窗口。
     * 竖长屏（屏幕更「瘦」）→ 上下留出屏幕外区域（水平满铺）；
     * 横宽图（图片更「瘦」）→ 左右裁掉（垂直满铺）。
     * 退化输入（非正数）→ 全图（1:1 归一化矩形，不猜比例）。
     */
    fun centerCropHint(imageW: Int, imageH: Int, screenW: Int, screenH: Int): CropRect {
        if (imageW <= 0 || imageH <= 0 || screenW <= 0 || screenH <= 0) {
            return CropRect(0f, 0f, 1f, 1f)
        }
        val imageRatio = imageW.toFloat() / imageH.toFloat()
        val screenRatio = screenW.toFloat() / screenH.toFloat()
        return if (imageRatio > screenRatio) {
            // 图比屏更宽：水平裁两侧，垂直满用。
            val visibleW = (screenRatio / imageRatio).coerceIn(0f, 1f)
            val margin = (1f - visibleW) / 2f
            CropRect(margin, 0f, 1f - margin, 1f)
        } else {
            // 图比屏更高（含等比）：垂直裁上下，水平满用。
            val visibleH = (imageRatio / screenRatio).coerceIn(0f, 1f)
            val margin = (1f - visibleH) / 2f
            CropRect(0f, margin, 1f, 1f - margin)
        }
    }

    /**
     * 2 的幂降采样分母（inSampleSize 语义）：解码长边 ≤ [targetLongEdge]
     * 的最大 2^n 分母；图片本就小于目标时返回 1（不放大）。
     */
    fun inSampleSize(longEdge: Int, targetLongEdge: Int): Int {
        if (longEdge <= 0 || targetLongEdge <= 0) return 1
        var sample = 1
        var current = longEdge
        while (current / 2 >= targetLongEdge) {
            current /= 2
            sample *= 2
        }
        return sample
    }
}
