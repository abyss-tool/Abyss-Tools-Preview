package com.abyss.tools.core.appearance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * N-WP-006 · 渲染缓存键契约（纯 JVM）。
 *
 * 键 = 需要重新解码 / 模糊的参数指纹（AppearanceBackdrop 旧 LaunchedEffect
 * 八键的等价收敛）。三组钉死语义：
 *  - 重渲参数全量入键：任一变化必须换键（换图 / 灰度 / 磨砂三元 / 屏参）；
 *  - 绘制期参数零入键：scrim / scale / fit / offset / blur.target 即调即显，
 *    入键反而每次调整都丢弃缓存全量重渲（旧实现 target 入 LaunchedEffect
 *    键的过度重渲在本轮收敛）；
 *  - null imageUri 与键稳定性：同参数同键（缓存命中前提）。
 */
class AppearanceRenderKeyTest {

    private val base = AppearanceSettings(
        enabled = true,
        imageUri = "content://media/external/42",
    )

    private fun key(s: AppearanceSettings, w: Int = 1080, h: Int = 2400) =
        renderCacheKey(s, w, h)

    // ── 重渲参数全量入键（变化 = 换键 = 缓存 miss = 重渲）──────────

    @Test
    fun `换图即换键 —— 存量迁移与新图都不得命中旧缓存`() {
        val a = key(base)
        val b = key(base.copy(imageUri = "content://media/external/99"))
        assertNotEquals(a, b)
    }

    @Test
    fun `灰度档换键（Mono 强制灰度切换触发重渲）`() {
        assertNotEquals(key(base), key(base.copy(grayscale = true)))
    }

    @Test
    fun `磨砂开关与半径与画质均换键`() {
        assertNotEquals(key(base), key(base.copy(blur = base.blur.copy(enabled = true))))
        assertNotEquals(
            key(base.copy(blur = base.blur.copy(enabled = true, radius = 8))),
            key(base.copy(blur = base.blur.copy(enabled = true, radius = 16))),
        )
        assertNotEquals(
            key(base.copy(blur = base.blur.copy(enabled = true, quality = BlurQuality.HIGH))),
            key(base.copy(blur = base.blur.copy(enabled = true, quality = BlurQuality.LOW))),
        )
    }

    @Test
    fun `屏参换键（折叠与旋转后按新屏预算重渲）`() {
        assertNotEquals(key(base, 1080, 2400), key(base, 2400, 1080))
        assertNotEquals(key(base, 1080, 2400), key(base, 720, 1600))
    }

    // ── 绘制期参数零入键（即时重组，不触发重解码）──────────────────

    @Test
    fun `蒙层缩放填充平移与磨档区域不变键`() {
        // 注意：只动绘制期参数 —— blur.target 变化不改键；但 blur.enabled
        // 是重渲参数（上一版误把 enabled=true 混入本用例，与「磨砂开关
        // 换键」用例语义冲突，CI ComparisonFailure 的直接根因）。
        val b = key(
            base.copy(
                scrim = 0.75f,
                scale = 2.5f,
                fit = WallpaperFit.FIT,
                offsetX = -0.8f,
                offsetY = 0.6f,
                blur = base.blur.copy(target = BlurTarget.HEADER),
            )
        )
        assertEquals(key(base), b)
    }

    // ── 键稳定性（缓存命中的前提）────────────────────────────

    @Test
    fun `同参数同键 null 图有独立稳定键`() {
        assertEquals(key(base), key(base.copy()))
        assertEquals(key(AppearanceSettings()), key(AppearanceSettings()))
        // null 与空串 / 有值互不相同
        assertNotEquals(key(AppearanceSettings()), key(base))
    }

    // ── N-WP-007 / DC-019（FR-020 · P2b）：磨霜层缓存键独立段 ──────────

    @Test
    fun `磨霜开关与强度与主题均换键`() {
        val off = key(base)
        val on = renderCacheKey(base, 1080, 2400, FrostSpec(enabled = true, intensity = 0.35f))
        assertNotEquals(off, on)
        // 强度变化换键（霜面是像素级处理，必须重渲染）
        assertNotEquals(
            renderCacheKey(base, 1080, 2400, FrostSpec(enabled = true, intensity = 0.35f)),
            renderCacheKey(base, 1080, 2400, FrostSpec(enabled = true, intensity = 0.7f)),
        )
        // 主题明度换键（霜膜黑/白随主题 —— FrostKernel darkTheme 入参）
        assertNotEquals(
            renderCacheKey(base, 1080, 2400, FrostSpec(enabled = true), darkTheme = false),
            renderCacheKey(base, 1080, 2400, FrostSpec(enabled = true), darkTheme = true),
        )
    }

    @Test
    fun `磨霜默认参不改变存量键语义`() {
        // frost = null（调用方未升级）与旧签名同键 —— 存量调用点零破坏。
        assertEquals(key(base), renderCacheKey(base, 1080, 2400))
        assertEquals(key(base), renderCacheKey(base, 1080, 2400, frost = null))
    }

    @Test
    fun `绘制期参数与磨霜正交 - 只调霜面不动模糊缓存段`() {
        // 高斯三元不变、霜面变化：模糊段字符相同（前缀相同），仅霜面段不同
        //（FR-015 正交：任一层变化不影响其他层缓存）。
        val a = renderCacheKey(base, 1080, 2400, FrostSpec(enabled = false))
        val b = renderCacheKey(base, 1080, 2400, FrostSpec(enabled = true, intensity = 0.5f))
        val segA = a.substringBefore("|f:")
        val segB = b.substringBefore("|f:")
        assertEquals(segA, segB)
        assertNotEquals(a, b)
    }
}
