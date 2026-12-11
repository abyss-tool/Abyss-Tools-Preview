package com.abyss.tools.core.common.background

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * N-BG-007 FR-010 · 写入时刻闸门快照单测（§10.1 闸门快照族）。
 *
 * 16 组 BackgroundEnv（API 26/30/31/33 × 省电 / 低内存 × 后台 ×
 * decodeOk × userOptIn）：`gate.all` 与 `mode` 一致；LIVE 必伴随全 true
 * 闸门（DC-014 FR-010）。
 */
class GateSnapshotTest {

    private fun env(
        api: Int = 33,
        powerSave: Boolean = false,
        lowMemory: Boolean = false,
        visible: Boolean = true,
        mono: Boolean = false,
        userOptIn: Boolean = true,
    ) = BackgroundEnv(
        apiLevel = api,
        powerSave = powerSave,
        lowMemory = lowMemory,
        visible = visible,
        mono = mono,
        userOptInLive = userOptIn,
        decodeOk = true,
    )

    @Test
    fun `全绿环境写入 LIVE 与全 true 闸门`() {
        val gate = PlaybackGateSnapshot.gateOf(env(), decodeOk = true)
        assertTrue(gate.all)
        assertEquals("LIVE", PlaybackGateSnapshot.modeOf(gate))
    }

    @Test
    fun `API 不足 31 写 POSTER 且 apiOk 为 false`() {
        listOf(26, 30).forEach { api ->
            val gate = PlaybackGateSnapshot.gateOf(env(api = api), decodeOk = true)
            assertFalse(gate.apiOk)
            assertFalse(gate.all)
            assertEquals("POSTER", PlaybackGateSnapshot.modeOf(gate))
        }
        // 边界：31 恰好放行（BackgroundPolicy.LIVE_MIN_API）。
        val edge = PlaybackGateSnapshot.gateOf(env(api = 31), decodeOk = true)
        assertTrue(edge.apiOk)
    }

    @Test
    fun `省电或低内存写 POSTER 且 powerOk 为 false`() {
        val powerSave = PlaybackGateSnapshot.gateOf(env(powerSave = true), decodeOk = true)
        assertFalse(powerSave.powerOk)
        assertEquals("POSTER", PlaybackGateSnapshot.modeOf(powerSave))

        val lowMem = PlaybackGateSnapshot.gateOf(env(lowMemory = true), decodeOk = true)
        assertFalse(lowMem.powerOk)
        assertEquals("POSTER", PlaybackGateSnapshot.modeOf(lowMem))
    }

    @Test
    fun `后台不可见写 POSTER 且 visible 为 false`() {
        val gate = PlaybackGateSnapshot.gateOf(env(visible = false), decodeOk = true)
        assertFalse(gate.visible)
        assertEquals("POSTER", PlaybackGateSnapshot.modeOf(gate))
    }

    @Test
    fun `decodeOk 参数为真实探测结果（WEBM 无硬解不静默假装）`() {
        val gate = PlaybackGateSnapshot.gateOf(env(), decodeOk = false)
        assertFalse(gate.decodeOk)
        assertFalse(gate.all)
        assertEquals("POSTER", PlaybackGateSnapshot.modeOf(gate))
    }

    @Test
    fun `用户未开启动态播放写 POSTER 且 userOptIn 为 false`() {
        val gate = PlaybackGateSnapshot.gateOf(env(userOptIn = false), decodeOk = true)
        assertFalse(gate.userOptIn)
        assertEquals("POSTER", PlaybackGateSnapshot.modeOf(gate))
    }

    @Test
    fun `Mono 不入闸门位（由 BackgroundPolicy 总闸裁决）`() {
        val gate = PlaybackGateSnapshot.gateOf(env(mono = true), decodeOk = true)
        assertTrue(gate.all)
        assertEquals("LIVE", PlaybackGateSnapshot.modeOf(gate))
    }

    @Test
    fun `组合矩阵_LIVE 恒伴随全 true 闸门（DC-014 FR-010）`() {
        val apis = listOf(26, 31, 33)
        val powerSaves = listOf(false, true)
        val visibles = listOf(true, false)
        val decodeOks = listOf(true, false)
        var combos = 0
        apis.forEach { api ->
            powerSaves.forEach { powerSave ->
                visibles.forEach { visible ->
                    decodeOks.forEach { decodeOk ->
                        val gate = PlaybackGateSnapshot.gateOf(
                            env(api = api, powerSave = powerSave, visible = visible),
                            decodeOk = decodeOk,
                        )
                        val mode = PlaybackGateSnapshot.modeOf(gate)
                        if (mode == "LIVE") {
                            assertTrue("LIVE 必须闸门全 true（api=$api）", gate.all)
                        } else {
                            assertEquals("POSTER", mode)
                            assertFalse(gate.all)
                        }
                        combos += 1
                    }
                }
            }
        }
        assertEquals(24, combos) // 3 API × 2 省电 × 2 可见 × 2 解码
    }
}
