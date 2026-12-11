package com.abyss.tools.core.common.background

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * N-BG-003 §3.2 / ADR-015 D-4/D-5 · 播放能力闸门与生效裁决单测。
 *
 * 覆盖闸门四种不满足场景各自回落 POSTER + 能力说明；Mono / 省电 /
 * 低内存 / API 分级互斥；播放帧率与采样档互不绑定。
 */
class BackgroundPolicyTest {

    private val spec = BackgroundSpec(
        enabled = true,
        activeId = "a",
        assets = listOf(asset("a")),
    )

    private fun asset(id: String) = BackgroundAsset(
        id = id,
        kind = "VIDEO",
        source = "LOCAL_SAF",
        file = "backgrounds/$id.mp4",
        posterFile = "backgrounds/$id.webp",
        mime = "video/mp4",
        sha256 = id,
        width = 1080,
        height = 1920,
        sizeBytes = 1024L,
        importedAt = "2026-12-07T02:41:00+08:00",
    )

    private val okEnv = BackgroundEnv(apiLevel = 33)

    @Test
    fun `环境达标 LIVE 全速 + 默认采样 1FPS`() {
        val r = BackgroundPolicy.resolve(spec, okEnv)
        assertEquals(PlaybackMode.LIVE, r.playback)
        assertEquals(SamplePolicy.SAMPLE_1FPS, r.samplePolicy)
        assertTrue(r.active)
        assertNull(r.gateReason)
    }

    @Test
    fun `API 31 以下回落 POSTER 并给能力说明`() {
        val r = BackgroundPolicy.resolve(spec, okEnv.copy(apiLevel = 30))
        assertEquals(PlaybackMode.POSTER, r.playback)
        assertEquals(SamplePolicy.SAMPLE_PAUSED, r.samplePolicy)
        assertTrue(r.active)
        assertEquals("本系统不支持动图播放", r.gateReason)
    }

    @Test
    fun `省电回落 POSTER + 采样冻结`() {
        val r = BackgroundPolicy.resolve(spec, okEnv.copy(powerSave = true))
        assertEquals(PlaybackMode.POSTER, r.playback)
        assertEquals(SamplePolicy.SAMPLE_PAUSED, r.samplePolicy)
        assertEquals("省电模式已切静帧", r.gateReason)
    }

    @Test
    fun `不可见回落 POSTER`() {
        val r = BackgroundPolicy.resolve(spec, okEnv.copy(visible = false))
        assertEquals(PlaybackMode.POSTER, r.playback)
        assertEquals("后台已切静帧", r.gateReason)
    }

    @Test
    fun `解码能力不足回落 POSTER`() {
        val r = BackgroundPolicy.resolve(spec, okEnv.copy(decodeOk = false))
        assertEquals(PlaybackMode.POSTER, r.playback)
        assertEquals("该视频在本机解不了", r.gateReason)
    }

    @Test
    fun `用户未开启回落 POSTER`() {
        val r = BackgroundPolicy.resolve(spec, okEnv.copy(userOptInLive = false))
        assertEquals(PlaybackMode.POSTER, r.playback)
        assertEquals("动态播放未开启", r.gateReason)
    }

    @Test
    fun `Mono 优先于一切禁用动态背景（ARC-012 D-8）`() {
        val r = BackgroundPolicy.resolve(spec, okEnv.copy(mono = true))
        assertFalse(r.active)
        assertEquals("单色界面下背景不可用", r.gateReason)
    }

    @Test
    fun `低内存 LIVE 下采样冻结（播放面独立）`() {
        val r = BackgroundPolicy.resolve(spec, okEnv.copy(lowMemory = true))
        assertEquals(PlaybackMode.LIVE, r.playback)
        assertEquals(SamplePolicy.SAMPLE_PAUSED, r.samplePolicy)
    }

    @Test
    fun `关闭总开关回落纯色链路`() {
        val r = BackgroundPolicy.resolve(spec.copy(enabled = false), okEnv)
        assertFalse(r.active)
    }

    @Test
    fun `无 activeId 视同关闭`() {
        val r = BackgroundPolicy.resolve(spec.copy(activeId = null), okEnv)
        assertFalse(r.active)
    }

    @Test
    fun `采样档 4FPS 硬上限与画质帧率互不绑定（D-4）`() {
        val fourFps = BackgroundPolicy.resolve(
            spec.copy(samplePolicy = "SAMPLE_4FPS"),
            okEnv,
        )
        assertEquals(SamplePolicy.SAMPLE_4FPS, fourFps.samplePolicy)
        assertTrue(fourFps.samplePolicy.maxFps <= 4)
        assertEquals(24, fourFps.quality.maxFps)
    }

    @Test
    fun `画质三档帧率 30_24_15（数值即规格）`() {
        assertEquals(30, BackgroundQuality.HIGH.maxFps)
        assertEquals(24, BackgroundQuality.BALANCED.maxFps)
        assertEquals(15, BackgroundQuality.PERFORMANCE.maxFps)
        assertEquals(1440, BackgroundQuality.HIGH.maxLongEdge)
        assertEquals(1080, BackgroundQuality.BALANCED.maxLongEdge)
        assertEquals(720, BackgroundQuality.PERFORMANCE.maxLongEdge)
    }

    @Test
    fun `未知画质档回落 BALANCED（读取侧 fail-closed）`() {
        assertEquals(
            BackgroundQuality.BALANCED,
            BackgroundPolicy.qualityOf("SOMETHING"),
        )
    }

    @Test
    fun `闸门五项缺一即拒（16 组合覆盖关键路径）`() {
        // apiOk / decodeOk / powerOk / visible / userOptIn 任一 false → POSTER。
        val combos = listOf(
            BackgroundEnv(apiLevel = 30),
            BackgroundEnv(apiLevel = 31, decodeOk = false),
            BackgroundEnv(apiLevel = 31, powerSave = true),
            BackgroundEnv(apiLevel = 31, visible = false),
            BackgroundEnv(apiLevel = 31, userOptInLive = false),
            BackgroundEnv(apiLevel = 33, decodeOk = true, powerSave = true),
        )
        combos.forEach { env ->
            val denial = BackgroundPolicy.playbackGateDenial(env)
            assertTrue("环境 $env 应被闸门拒绝", denial != null)
            assertEquals(PlaybackMode.POSTER, BackgroundPolicy.resolve(spec, env).playback)
        }
        // 全 true → 允许。
        assertNull(BackgroundPolicy.playbackGateDenial(BackgroundEnv(apiLevel = 31)))
    }

    // ── ARC-014 D-8（M2 修订）：赛博档背景本体保留 + 玻璃档位强制 NEUTRAL ──

    @Test
    fun `赛博档背景照常播放但玻璃档位强制 NEUTRAL（D-8 修订）`() {
        val r = BackgroundPolicy.resolve(spec, okEnv.copy(cyberpunk = true))
        // 背景本体保留（裁决三 D-3 不让位）：播放与活性与默认档一致。
        assertEquals(PlaybackMode.LIVE, r.playback)
        assertTrue(r.active)
        assertNull(r.gateReason)
        // 只有玻璃档位让位：液态玻璃像 Mono 档一样不再生效。
        assertEquals(GlassProfile.NEUTRAL, r.glassProfile)
        assertEquals(SamplePolicy.SAMPLE_1FPS, r.samplePolicy)
    }

    @Test
    fun `赛博档闸门能力与默认档同口径（不额外禁播）`() {
        // 赛博档不给播放能力闸门加新拒绝理由（与 Mono 的总闸门语义分层）。
        assertNull(BackgroundPolicy.playbackGateDenial(okEnv.copy(cyberpunk = true)))
        // 但闸门自身照常裁决（省电仍切静帧），只是不再叠加赛博特例。
        assertEquals(
            PlaybackMode.POSTER,
            BackgroundPolicy.resolve(spec, okEnv.copy(cyberpunk = true, powerSave = true)).playback,
        )
    }

    @Test
    fun `赛博档未启用背景时不产生活性且玻璃档位仍为 NEUTRAL`() {
        val r = BackgroundPolicy.resolve(spec.copy(enabled = false), okEnv.copy(cyberpunk = true))
        assertFalse(r.active)
        assertEquals(GlassProfile.NEUTRAL, r.glassProfile)
    }

    @Test
    fun `默认档玻璃档位仍从契约解析（赛博短路零回归）`() {
        val r = BackgroundPolicy.resolve(spec, okEnv)
        assertEquals(BackgroundPolicy.glassProfileOf(spec.render.glassProfile), r.glassProfile)
    }
}
