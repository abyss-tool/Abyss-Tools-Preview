package com.abyss.tools.core.common

/**
 * 自适应图标裁剪数学（N-ICON-002 FR-004）：纯 JVM、零 Android 依赖，
 * 输入输出全为 Int —— Android 侧（`CustomIconPinner`）只做接线。
 *
 * 两段决策：
 *  1. [sampleSize]：BitmapFactory inSampleSize（2 的幂）—— 每翻倍后最长边
 *     仍 ≥ [maxEdge] 才继续（宁大勿糊，落点区间 [maxEdge, 2·maxEdge)）；
 *  2. [cropRect]：居中裁方（边长 = min(srcW, srcH)，左上角居中对齐）——
 *     adaptive 图标经 `Icon.createWithAdaptiveBitmap` 满铺后由桌面蒙版裁边，
 *     方裁是业界通行口径，不做逐像素预览承诺。
 */
object AdaptiveIconCrop {

    /** 采样上限（解码后最长边目标 ≤ 512px；桌面 adaptive 图标 108dp 档绰绰有余）。 */
    const val MAX_EDGE = 512

    /**
     * 2 的幂采样：[srcW]/[srcH] 非正数 → 1（fail-closed 不抛，交由调用方
     * 的解码错误通道给人话）；结果保证采样后最长边 ≥ [maxEdge]（除非原
     * 图本身小于 maxEdge → 1 = 原尺寸直读）。
     */
    fun sampleSize(srcW: Int, srcH: Int, maxEdge: Int = MAX_EDGE): Int {
        if (srcW <= 0 || srcH <= 0 || maxEdge <= 0) return 1
        var sample = 1
        while (maxOf(srcW, srcH) / (sample * 2) >= maxEdge) sample *= 2
        return sample
    }

    /**
     * 居中裁方矩形（left, top, right, bottom）：边长 = 短边，中心对齐；
     * 非正入参 → 全零矩形（fail-closed，调用方跳过裁剪）。
     */
    fun cropRect(srcW: Int, srcH: Int): IntArray {
        if (srcW <= 0 || srcH <= 0) return IntArray(4)
        val side = minOf(srcW, srcH)
        val left = (srcW - side) / 2
        val top = (srcH - side) / 2
        return intArrayOf(left, top, left + side, top + side)
    }
}
