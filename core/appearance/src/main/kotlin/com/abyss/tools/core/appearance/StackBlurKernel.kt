package com.abyss.tools.core.appearance

/**
 * 纯 Kotlin 近似高斯模糊（ADR-013-B / ARC-013 §5.6）：水平 + 垂直两趟
 * 滑动窗口均值（box blur ×2 ≈ 三角核，视觉接近高斯），O(w·h)；零第三方
 * 依赖、零 RenderEffect —— API 26 起可用（vendored backdrop 的真实采样
 * 闸门在 SDK_INT >= S，本内核不依赖它），运行期零 GPU pass。
 *
 * 纪律锚点：
 *  - 越界拒绝（require 抛出）而非静默截断（ADR-007 fail-closed）；
 *  - 边界 clamp 采样（不引入黑边：窗口越出图像时按最近像素重复）；
 *  - 全同色输入 → 输出逐像素不变（空域均值不变量）；
 *  - 灰度输入（R=G=B）→ 输出仍 R=G=B（线性运算保持零色相）。
 */
object StackBlurKernel : BlurKernel {

    override fun blur(src: IntArray, w: Int, h: Int, radius: Int): IntArray {
        require(w > 0 && h > 0) { "图像尺寸必须为正：${w}x${h}" }
        require(src.size == w * h) { "像素数组尺寸不匹配：${src.size} != ${w * h}" }
        require(radius in 0..BlurSpec.MAX_RADIUS) {
            "模糊半径越界：$radius（合法区间 0..${BlurSpec.MAX_RADIUS}）"
        }
        // 滑动窗口对任意 w/h ≥ 1 数学上均成立（边界 clamp 采样）；半径 0 无需计算
        if (radius == 0) return src.copyOf()
        val tmp = IntArray(src.size)
        val out = IntArray(src.size)
        blurPass(src, tmp, w, h, radius, horizontal = true)
        blurPass(tmp, out, w, h, radius, horizontal = false)
        return out
    }

    /**
     * 单趟滑动窗口：窗口 [i-radius, i+radius] 内 A/R/G/B 四通道均值
     * （边界 clamp 采样）。horizontal = true 沿行（stride 1），否则沿列
     * （stride w）。
     */
    private fun blurPass(src: IntArray, dst: IntArray, w: Int, h: Int, radius: Int, horizontal: Boolean) {
        val outer = if (horizontal) h else w
        val inner = if (horizontal) w else h
        val stride = if (horizontal) 1 else w
        val lineStride = if (horizontal) w else 1
        val win = 2 * radius + 1
        for (o in 0 until outer) {
            val base = o * lineStride
            var sa = 0L
            var sr = 0L
            var sg = 0L
            var sb = 0L
            // 初始化窗口 [-radius, radius]（边界 clamp）
            for (k in -radius..radius) {
                val p = src[base + clampIndex(k, inner) * stride]
                sa += (p ushr 24) and 0xFF
                sr += (p ushr 16) and 0xFF
                sg += (p ushr 8) and 0xFF
                sb += p and 0xFF
            }
            for (i in 0 until inner) {
                dst[base + i * stride] = pack(sa / win, sr / win, sg / win, sb / win)
                // 滑窗：移出 (i - radius)，移入 (i + radius + 1)，均 clamp
                val outP = src[base + clampIndex(i - radius, inner) * stride]
                sa -= (outP ushr 24) and 0xFF
                sr -= (outP ushr 16) and 0xFF
                sg -= (outP ushr 8) and 0xFF
                sb -= outP and 0xFF
                val inP = src[base + clampIndex(i + radius + 1, inner) * stride]
                sa += (inP ushr 24) and 0xFF
                sr += (inP ushr 16) and 0xFF
                sg += (inP ushr 8) and 0xFF
                sb += inP and 0xFF
            }
        }
    }

    private fun clampIndex(v: Int, max: Int): Int = when {
        v < 0 -> 0
        v >= max -> max - 1
        else -> v
    }

    private fun pack(a: Long, r: Long, g: Long, b: Long): Int =
        (((a and 0xFF).toInt()) shl 24) or (((r and 0xFF).toInt()) shl 16) or
            (((g and 0xFF).toInt()) shl 8) or ((b and 0xFF).toInt())
}

/**
 * 纯 Kotlin 灰度化（ADR-013-C）：ITU-R BT.601 亮度加权，保持 alpha 通道。
 * Mono 档背景位图强制过此函数（R=G=B，|R-G|≤2 且 |G-B|≤2 的零色相目标
 * 由线性均值运算天然保持）。
 */
fun grayscale(pixels: IntArray): IntArray {
    val out = IntArray(pixels.size)
    for (i in pixels.indices) {
        val p = pixels[i]
        val a = (p ushr 24) and 0xFF
        val r = (p ushr 16) and 0xFF
        val g = (p ushr 8) and 0xFF
        val b = p and 0xFF
        val l = (r * 299 + g * 587 + b * 114) / 1000
        out[i] = (a shl 24) or (l shl 16) or (l shl 8) or l
    }
    return out
}
