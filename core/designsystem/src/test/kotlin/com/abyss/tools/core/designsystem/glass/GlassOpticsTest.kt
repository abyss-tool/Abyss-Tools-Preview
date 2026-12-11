package com.abyss.tools.core.designsystem.glass

import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.unit.dp
import com.abyss.tools.core.common.AbyssEdgeTint
import com.abyss.tools.core.common.AbyssIndicatorStyle
import com.kyant.backdrop.highlight.HighlightStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * N-UI-006 液态玻璃光学升级 —— 参数面单测锚点（纯 JVM，无 GPU 管线）。
 *
 * 诚实边界：AGSL 折射 / 色散 / 方向高光的**渲染结果**需真机 GPU
 * （归 QA-003 真机回归）；本测试钉死的是**参数契约**：
 *  1. 光学开关（lensDepth / chromaticAberration）在液滴两档的启停；
 *  2. FEAT-033 冻结幅度参数（blur / lensHeight / lensAmount / solidTint /
 *     edgeAlpha）在 N-UI-006 解冻色散后**其余仍逐字冻结 = v0.9.10 现状**；
 *  3. [AbyssGlassStyle.lensDepth] 默认 false —— 既有调用点（整栏 / 页内
 *     玻璃件）零回归；
 *  4. 高光样式为方向性 [HighlightStyle.Default]（225° 左上受光），且
 *     BlendMode 沿用 palette 明暗分档。
 */
class GlassOpticsTest {

    // ── 1. 默认值锚点：既有调用点零回归 ─────────────────────────────

    @Test
    fun `default style keeps lensDepth off`() {
        val style = AbyssGlassStyle()
        assertFalse("新字段默认必须 false —— 页内玻璃件 / 整栏等既有调用点零回归", style.lensDepth)
    }

    @Test
    fun `frozen defaults unchanged since v0_9_10`() {
        val style = AbyssGlassStyle()
        assertEquals(14.dp, style.blurRadius)
        assertEquals(2.dp, style.lensHeight)
        assertEquals(10.dp, style.lensAmount)
        assertTrue(style.chromaticAberration)
        assertEquals(0.9f, style.edgeAlpha)
        assertEquals(null, style.solidTint)
    }

    // ── 2. 整栏：光学凸起不启用（大平面畸变防线） ────────────────────

    @Test
    fun `bar style never enables lens depth`() {
        val bar = resolveBarGlassStyle()
        assertFalse("整栏大平面不启用径向凸起 —— 背后整层内容会畸变", bar.lensDepth)
        assertTrue(bar.chromaticAberration)
        assertTrue(bar.blurEnabled)
        assertEquals(14.dp, bar.blurRadius)
        assertEquals(2.5.dp, bar.lensHeight)
        assertEquals(12.dp, bar.lensAmount)
        assertEquals(null, bar.solidTint)
    }

    // ── 3. 液滴 FROSTED：色散 + 凸起解冻，幅度参数仍冻结 ─────────────

    @Test
    fun `frosted droplet enables optics and keeps magnitudes frozen`() {
        val palette = AbyssGlassPalette.Dark
        val droplet = resolveDropletGlassStyle(AbyssIndicatorStyle.FROSTED, palette)
        // N-UI-006 解冻的两个光学开关
        assertTrue("FROSTED 液滴色散解冻（玻璃珠边缘彩虹）", droplet.chromaticAberration)
        assertTrue("FROSTED 液滴透镜凸起（水滴中心微放大）", droplet.lensDepth)
        // FEAT-033 冻结面（逐字 = v0.9.10 现状，N-UI-006 §3 修订记录）
        assertEquals(4.dp, droplet.blurRadius)
        assertTrue(droplet.blurEnabled)
        assertEquals(1.5.dp, droplet.lensHeight)
        assertEquals(7.dp, droplet.lensAmount)
        assertEquals(palette.dropletTint, droplet.solidTint)
        assertEquals(1f, droplet.edgeAlpha)
    }

    @Test
    fun `clear droplet enables lens depth and keeps clear contract`() {
        val palette = AbyssGlassPalette.Light
        val droplet = resolveDropletGlassStyle(AbyssIndicatorStyle.CLEAR, palette)
        assertTrue(droplet.lensDepth)
        assertTrue(droplet.chromaticAberration)
        // CLEAR 档契约（FEAT-033 §4.2）逐字保留
        assertFalse(droplet.blurEnabled)
        assertEquals(0.dp, droplet.blurRadius)
        assertEquals(2.dp, droplet.lensHeight)
        assertEquals(10.dp, droplet.lensAmount)
        assertEquals(palette.clearDropletTint, droplet.solidTint)
        assertEquals(1f, droplet.edgeAlpha)
    }

    @Test
    fun `droplet styles follow palette across light and dark`() {
        val light = resolveDropletGlassStyle(AbyssIndicatorStyle.FROSTED, AbyssGlassPalette.Light)
        val dark = resolveDropletGlassStyle(AbyssIndicatorStyle.FROSTED, AbyssGlassPalette.Dark)
        assertEquals(AbyssGlassPalette.Light.dropletTint, light.solidTint)
        assertEquals(AbyssGlassPalette.Dark.dropletTint, dark.solidTint)
    }

    // ── 4. 方向性高光：Default(225°) 替代 Plain，BlendMode 沿 palette ──

    @Test
    fun `highlight style is directional default with 225 degrees`() {
        val palette = AbyssGlassPalette.Dark
        val edgeColor = resolveEdgeColor(palette, AbyssEdgeTint.COLD)
        val style = resolveHighlightStyle(edgeColor, palette)
        assertTrue("N-UI-006 高光必须是方向性 Default（AGSL），不再是均匀 Plain", style is HighlightStyle.Default)
        style as HighlightStyle.Default
        assertEquals(225f, style.angle)
        assertEquals(1.5f, style.falloff)
        assertEquals(edgeColor, style.color)
        assertEquals(palette.highlightBlendMode, style.blendMode)
    }

    @Test
    fun `highlight blend mode follows palette light and dark`() {
        val darkEdge = resolveEdgeColor(AbyssGlassPalette.Dark, AbyssEdgeTint.AURORA)
        val dark = resolveHighlightStyle(darkEdge, AbyssGlassPalette.Dark)
        assertEquals(BlendMode.Plus, dark.blendMode)

        val lightEdge = resolveEdgeColor(AbyssGlassPalette.Light, AbyssEdgeTint.WARM)
        val light = resolveHighlightStyle(lightEdge, AbyssGlassPalette.Light)
        assertEquals(BlendMode.SrcOver, light.blendMode)
    }

    @Test
    fun `mono palette keeps highlight resolvable`() {
        val monoEdge = resolveEdgeColor(AbyssGlassPalette.Mono, AbyssEdgeTint.COLD)
        val mono = resolveHighlightStyle(monoEdge, AbyssGlassPalette.Mono)
        assertTrue(mono is HighlightStyle.Default)
        assertEquals(BlendMode.SrcOver, mono.blendMode)
    }

    // ── 5. 色温档位：边缘光色相覆写不受光学升级影响 ──────────────────

    @Test
    fun `edge tint hues unchanged`() {
        val palette = AbyssGlassPalette.Dark
        assertEquals(palette.rimColor, resolveEdgeColor(palette, AbyssEdgeTint.COLD))
        assertEquals(palette.rimColor.alpha, resolveEdgeColor(palette, AbyssEdgeTint.WARM).alpha, 0.001f)
        assertEquals(palette.rimColor.alpha, resolveEdgeColor(palette, AbyssEdgeTint.AURORA).alpha, 0.001f)
    }
}
