package com.abyss.tools.core.appearance

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

/**
 * StackBlurKernel / grayscale 语义测试（纯 JVM，零 Android 依赖，ADR-013-B）：
 * 越界拒绝（fail-closed）、同色不变量、灰度保持（R=G=B）、边界 clamp 采样。
 */
class StackBlurKernelTest {

    private fun argb(a: Int, r: Int, g: Int, b: Int): Int =
        (a shl 24) or (r shl 16) or (g shl 8) or b

    // ── 越界拒绝（fail-closed：拒绝而非静默截断）────────────────────

    @Test
    fun `半径越界拒绝 —— 33 与负值均抛`() {
        assertThrows(IllegalArgumentException::class.java) {
            StackBlurKernel.blur(IntArray(16), 4, 4, BlurSpec.MAX_RADIUS + 1)
        }
        assertThrows(IllegalArgumentException::class.java) {
            StackBlurKernel.blur(IntArray(16), 4, 4, -1)
        }
    }

    @Test
    fun `尺寸不匹配拒绝`() {
        assertThrows(IllegalArgumentException::class.java) {
            StackBlurKernel.blur(IntArray(10), 4, 4, 4)
        }
    }

    @Test
    fun `非正尺寸拒绝`() {
        assertThrows(IllegalArgumentException::class.java) {
            StackBlurKernel.blur(IntArray(0), 0, 0, 4)
        }
    }

    // ── 不变量 ──────────────────────────────────────────────────────

    @Test
    fun `半径 0 原样返回拷贝`() {
        val src = intArrayOf(argb(255, 1, 2, 3), argb(255, 200, 100, 50), argb(255, 9, 9, 9))
        val out = StackBlurKernel.blur(src, 3, 1, 0)
        assertArrayEquals(src, out)
        // 拷贝语义：输出不是同一引用（后续修改互不影响）
        assertTrue(out !== src)
    }

    @Test
    fun `全同色输入模糊后逐像素不变`() {
        val c = argb(255, 128, 128, 128)
        val src = IntArray(8 * 8) { c }
        val out = StackBlurKernel.blur(src, 8, 8, 4)
        assertArrayEquals(src, out)
    }

    @Test
    fun `灰度输入模糊后仍 R=G=B（零色相保持）`() {
        // 输入先灰度化（零色相前提来自 grayscale，非原始彩色像素）
        val raw = IntArray(8 * 8) {
            if (it % 2 == 0) argb(255, 16, 32, 48) else argb(255, 64, 80, 96)
        }
        val src = grayscale(raw)
        val out = StackBlurKernel.blur(src, 8, 8, 2)
        out.forEach { p ->
            val r = (p ushr 16) and 0xFF
            val g = (p ushr 8) and 0xFF
            val b = p and 0xFF
            assertEquals("R=G（|R-G|≤2）", r, g)
            assertEquals("G=B（|G-B|≤2）", g, b)
        }
    }

    @Test
    fun `窗口大于图像（边界 clamp）不越界不崩溃`() {
        val src = IntArray(3 * 3) { argb(255, it * 20, it * 20, it * 20) }
        val out = StackBlurKernel.blur(src, 3, 3, BlurSpec.MAX_RADIUS)
        assertEquals(src.size, out.size)
    }

    @Test
    fun `均值收敛 —— 极端亮度混色后落在两极之间`() {
        // 左半黑右半白：水平模糊后中间列必然落在 (0, 255) 开区间
        val w = 8
        val src = IntArray(w * 2) { if (it % w < 4) argb(255, 0, 0, 0) else argb(255, 255, 255, 255) }
        val out = StackBlurKernel.blur(src, w, 2, 3)
        val mid = (out[3] ushr 16) and 0xFF
        assertTrue("中间列亮度应介于 0 与 255 之间：$mid", mid in 1..254)
    }

    // ── grayscale（ADR-013-C：Mono 档强制零色相）────────────────────

    @Test
    fun `灰度化去饱和并保持 alpha`() {
        val out = grayscale(intArrayOf(argb(128, 255, 0, 0)))
        assertEquals(128, (out[0] ushr 24) and 0xFF)
        val r = (out[0] ushr 16) and 0xFF
        val g = (out[0] ushr 8) and 0xFF
        val b = out[0] and 0xFF
        assertEquals(r, g)
        assertEquals(g, b)
        // BT.601：255*299/1000 = 76
        assertEquals(76, r)
    }

    @Test
    fun `灰度化后模糊仍零色相（灰度 → 模糊链路不变量）`() {
        val pixels = IntArray(6 * 6) { argb(255, (it * 31) % 256, (it * 17) % 256, (it * 11) % 256) }
        val gray = grayscale(pixels)
        val blurred = StackBlurKernel.blur(gray, 6, 6, 2)
        blurred.forEach { p ->
            val r = (p ushr 16) and 0xFF
            val g = (p ushr 8) and 0xFF
            val b = p and 0xFF
            assertEquals(r, g)
            assertEquals(g, b)
        }
    }
}
