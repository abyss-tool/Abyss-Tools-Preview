package com.abyss.tools.feature.background

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * N-BG-007 FR-013/FR-014 · 渲染相位机单测（§10.1 相位机族）。
 *
 *  - 相位迁移 IDLE → POSTER_READY → LIVE_READY / FAILED；
 *  - `beginSwitch` 清 LIVE 装配与旧回执并回 IDLE（N-BG-003 FR-009
 *    「先生成后替换」的状态侧断言：不清旧 poster，新 poster 就绪才覆盖）；
 *  - `fail` 旧画面不下线（R-12：失败可见 + 画面保留）；
 *  - `release` 全清。
 *
 * 注：poster 内容（ImageBitmap / AnimatedImageDrawable）为 Android 侧
 * 类型，本测只锁相位与字段清理语义（位图级语义由真机矩阵 AC-005 覆盖）。
 */
class RenderPhaseTest {

    @Test
    fun `初始态为 IDLE 且全字段空`() {
        val state = BackgroundPlaybackState()
        assertEquals(RenderPhase.IDLE, state.phase)
        assertNull(state.poster)
        assertNull(state.latestFrame)
        assertNull(state.gifDrawable)
        assertNull(state.durationMs)
        assertNull(state.playbackNote)
    }

    @Test
    fun `commitLive 置 LIVE_READY`() {
        val state = BackgroundPlaybackState()
        state.commitLive()
        assertEquals(RenderPhase.LIVE_READY, state.phase)
    }

    @Test
    fun `fail 置 FAILED 并携带人话回执`() {
        val state = BackgroundPlaybackState()
        state.fail("壁纸读不出来")
        assertEquals(RenderPhase.FAILED, state.phase)
        assertEquals("壁纸读不出来", state.playbackNote)
    }

    @Test
    fun `beginSwitch 清 LIVE 装配与旧回执并回 IDLE`() {
        val state = BackgroundPlaybackState()
        state.fail("壁纸读不出来")
        state.attachVideoDuration(8000L)
        state.beginSwitch()
        assertEquals(RenderPhase.IDLE, state.phase)
        assertNull(state.playbackNote)
        assertNull(state.durationMs)
        assertNull(state.gifDrawable)
        assertNull(state.latestFrame)
    }

    @Test
    fun `fail 后 beginSwitch 再 fail 的人话不残留`() {
        val state = BackgroundPlaybackState()
        state.fail("第一次失败")
        state.beginSwitch()
        assertNull(state.playbackNote)
        state.fail("第二次失败")
        assertEquals("第二次失败", state.playbackNote)
        assertEquals(RenderPhase.FAILED, state.phase)
    }

    @Test
    fun `release 全清回 IDLE`() {
        val state = BackgroundPlaybackState()
        state.fail("壁纸读不出来")
        state.attachVideoDuration(8000L)
        state.release()
        assertEquals(RenderPhase.IDLE, state.phase)
        assertNull(state.poster)
        assertNull(state.latestFrame)
        assertNull(state.gifDrawable)
        assertNull(state.durationMs)
        assertNull(state.playbackNote)
    }

    @Test
    fun `attachGif 后字段可读（装配语义）`() {
        val state = BackgroundPlaybackState()
        state.attachGif(null, durationMs = 5000L)
        assertNull(state.gifDrawable)
        assertEquals(5000L, state.durationMs)
        state.attachVideoDuration(6000L)
        assertEquals(6000L, state.durationMs)
    }
}
