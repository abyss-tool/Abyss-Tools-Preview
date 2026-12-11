package com.abyss.tools.core.designsystem.glass

import androidx.compose.ui.graphics.Color
import com.abyss.tools.core.common.AbyssEdgeTint
import com.kyant.backdrop.highlight.HighlightStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * N-UI-007 液态玻璃光向统一 —— Canvas 轮廓光带的 225° 受光模型参数契约单测
 * （纯 JVM，无 GPU 管线；与 [GlassOpticsTest] 分工：那边钉 AGSL 高光与液滴
 * 光学档，这边钉 Canvas 光带与 AGSL 高光的光向同源性）。
 *
 * 诚实边界：光带**渲染观感**需真机（QA-003 通道）；本测试钉死的是：
 *  1. 光向角 → sweep 位置映射的数学（[lightAngleToSweepT]）；
 *  2. Canvas 光带峰位 = AGSL 高光受光角映射（光向统一契约 —— 两层光
 *     永不再各自为政）；
 *  3. 225° 模型的几何结构（主光 / 次级 / 环境补光 / 暗带位置与权重）；
 *  4. 顶部 1px rim 峰位偏左（顶边受光投影在左上主光一侧）。
 */
class EdgeLightModelTest {

    // ── 1. 光向角 → sweep 位置映射 ─────────────────────────────────

    @Test
    fun `light angle maps to sweep position`() {
        assertEquals(0.625f, lightAngleToSweepT(GLASS_LIGHT_ANGLE_DEG), 1e-4f)
        assertEquals(0f, lightAngleToSweepT(0f), 1e-4f)
        // 环回 / 负角 / 越界角都归一化到 [0,1)
        assertEquals(0f, lightAngleToSweepT(360f), 1e-4f)
        assertEquals(0.25f, lightAngleToSweepT(90f), 1e-4f)
        assertEquals(0.75f, lightAngleToSweepT(270f), 1e-4f)
        assertEquals(0.625f, lightAngleToSweepT(-135f), 1e-4f)
        assertEquals(0.125f, lightAngleToSweepT(765f), 1e-4f)
    }

    // ── 2. 光向统一契约：Canvas 光带峰位 = AGSL 高光受光角 ──────────

    @Test
    fun `canvas sweep peak sits at highlight light angle`() {
        val highlight = resolveHighlightStyle(
            resolveEdgeColor(AbyssGlassPalette.Dark, AbyssEdgeTint.COLD),
            AbyssGlassPalette.Dark,
        ) as HighlightStyle.Default
        assertEquals("受光角必须是共享常量（N-UI-007 光向单一事实源）", GLASS_LIGHT_ANGLE_DEG, highlight.angle)
        val peak = resolveEdgeSweepStops().maxBy { it.alphaScale }
        assertEquals(
            "Canvas 光带峰位必须由 AGSL 高光受光角推导 —— 两层光同向",
            lightAngleToSweepT(highlight.angle),
            peak.t,
            1e-4f,
        )
    }

    // ── 3. 225° 模型几何结构（位置 × 权重）────────────────────────

    @Test
    fun `sweep stops follow 225 degree geometry`() {
        val stops = resolveEdgeSweepStops()
        fun at(t: Float): Float = stops.first { abs(it.t - t) < 1e-4f }.alphaScale
        // 主光：左上角（225°）峰值
        assertEquals(RIM_SWEEP_PEAK_ALPHA, at(0.625f), 1e-4f)
        // 环境补光：对角右下角（abs(dot) 对角亮线同源）
        assertEquals(RIM_SWEEP_AMBIENT_ALPHA, at(0.125f), 1e-4f)
        // 次级亮带：相邻的左边 / 顶边中点
        assertEquals(RIM_SWEEP_SECONDARY_ALPHA, at(0.5f), 1e-4f)
        assertEquals(RIM_SWEEP_SECONDARY_ALPHA, at(0.75f), 1e-4f)
        // 恒暗带：右上 / 底边 / 环回端点
        assertEquals(0f, at(0f), 1e-4f)
        assertEquals(0f, at(0.25f), 1e-4f)
        assertEquals(0f, at(0.875f), 1e-4f)
        assertEquals(0f, at(1f), 1e-4f)
    }

    @Test
    fun `sweep stops are sorted and bounded`() {
        val stops = resolveEdgeSweepStops()
        assertEquals("sweep 起点必须是 3 点钟（t=0）", 0f, stops.first().t, 1e-4f)
        assertEquals("sweep 终点必须回收到 t=1（环回连续）", 1f, stops.last().t, 1e-4f)
        stops.zipWithNext().forEach { (a, b) ->
            assertTrue("停靠点必须严格递增：$a -> $b", a.t < b.t)
        }
        stops.forEach {
            assertTrue("alpha 系数必须在 [0,1]：$it", it.alphaScale in 0f..1f)
        }
    }

    @Test
    fun `peak outranks secondary outranks ambient`() {
        assertTrue("主光必须亮于次级亮带", RIM_SWEEP_PEAK_ALPHA > RIM_SWEEP_SECONDARY_ALPHA)
        assertTrue("次级亮带必须亮于环境补光", RIM_SWEEP_SECONDARY_ALPHA > RIM_SWEEP_AMBIENT_ALPHA)
        assertTrue("环境补光必须可见（>0）", RIM_SWEEP_AMBIENT_ALPHA > 0f)
    }

    // ── 4. 顶部 1px rim：峰位偏左（顶边受光在左上主光投影侧）────────

    @Test
    fun `top rim peak biases left of center`() {
        assertTrue("顶 rim 峰位必须偏左（N-UI-007 左上主光投影）", TOP_RIM_PEAK_T < 0.5f)
        assertTrue("峰位必须在跨度内", TOP_RIM_SPAN_START_T < TOP_RIM_PEAK_T)
        assertTrue(TOP_RIM_PEAK_T < TOP_RIM_SPAN_END_T)
    }

    // ── 5. 刷子构建冒烟（compose-ui 纯 JVM 类，无 GPU）──────────────

    @Test
    fun `rim sweep brush builds from edge color`() {
        assertNotNull(resolveRimSweepBrush(Color.White.copy(alpha = 0.55f)))
        // 明暗两档色板都要可构建（alpha 沿用 palette，不额外放大）
        assertNotNull(resolveRimSweepBrush(AbyssGlassPalette.Dark.rimColor))
        assertNotNull(resolveRimSweepBrush(AbyssGlassPalette.Light.rimColor))
    }
}
