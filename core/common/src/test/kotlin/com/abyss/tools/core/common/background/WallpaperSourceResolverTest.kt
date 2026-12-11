package com.abyss.tools.core.common.background

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * N-WP-007 / N-BG-010 · 壁纸源统一裁决内核全组合单测（P0，AC-009 子集）。
 *
 * 覆盖矩阵：
 *  - Mono 总闸 × 三源任意组合 → 全部 NONE + GATE_MONO；
 *  - 动态媒体三态（在位直播 / 闸门静帧不降源 / 无资产落下家 + NO_ASSET）；
 *  - 闸门五项逐项独立触发（API / 解码 / 省电 / 后台 / 播放授权）；
 *  - 光斑壁纸（程序化源）无 API/解码闸门 + 让位 / 用户暂停；
 *  - 静态图 STATIC_BY_DESIGN 设计语义 + 让位；
 *  - requested=NONE → IDLE；
 *  - requestedOf 过渡推导与既有优先级逐字一致；
 *  - gateCodeOf 与 BackgroundPolicy.playbackGateDenial 镜像一致性
 *    （环境全组合 2^5 笛卡尔积钉死，闸门顺序漂移即红）；
 *  - 人话 ≤ 18 字（FR-023 / UI-001 预算口径）。
 */
class WallpaperSourceResolverTest {

    private fun env(
        mono: Boolean = false,
        api: Int = 34,
        decode: Boolean = true,
        powerSave: Boolean = false,
        visible: Boolean = true,
        optIn: Boolean = true,
    ) = BackgroundEnv(
        apiLevel = api,
        powerSave = powerSave,
        lowMemory = false,
        visible = visible,
        mono = mono,
        userOptInLive = optIn,
        decodeOk = decode,
    )

    private fun inputs(
        requested: WallpaperSourceKind,
        staticEnabled: Boolean = false,
        inAppEnabled: Boolean = false,
        dynamicEnabled: Boolean = false,
        dynamicHasActiveAsset: Boolean = false,
        inAppPausedByUser: Boolean = false,
        env: BackgroundEnv = env(),
    ) = WallpaperSourceInputs(
        requested = requested,
        staticEnabled = staticEnabled,
        inAppEnabled = inAppEnabled,
        dynamicEnabled = dynamicEnabled,
        dynamicHasActiveAsset = dynamicHasActiveAsset,
        inAppPausedByUser = inAppPausedByUser,
        env = env,
    )

    // ── ① Mono 总闸：三源任意组合全灭 ─────────────────────────────

    @Test
    fun `mono 总闸下已启用源全灭并回单色停用`() {
        // requested=NONE 不在矩阵内：未启用任何源时与 Mono 无关，
        // 如实回 IDLE（见下一用例）。
        for (requested in WallpaperSourceKind.entries.filter { it != WallpaperSourceKind.NONE }) {
            val r = WallpaperSourceResolver.resolve(
                inputs(
                    requested = requested,
                    staticEnabled = true,
                    inAppEnabled = true,
                    dynamicEnabled = true,
                    dynamicHasActiveAsset = true,
                    env = env(mono = true),
                ),
            )
            assertEquals("requested=$requested", WallpaperSourceKind.NONE, r.activeSource)
            assertEquals("requested=$requested", WallpaperSourceKind.NONE, r.renderedSource)
            assertEquals("requested=$requested", WallpaperReasonCode.GATE_MONO, r.reasonCode)
            assertFalse("requested=$requested", r.animating)
            assertEquals(PlaybackMode.POSTER, r.playback)
        }
    }

    @Test
    fun `mono 下未启用任何源仍回 IDLE - 没有源在跑就无所谓停用`() {
        val r = WallpaperSourceResolver.resolve(
            inputs(requested = WallpaperSourceKind.NONE, env = env(mono = true)),
        )
        assertEquals(WallpaperReasonCode.IDLE, r.reasonCode)
        assertEquals(WallpaperSourceKind.NONE, r.renderedSource)
        assertFalse(r.animating)
    }

    // ── ② 动态媒体三态 ────────────────────────────────────────────

    @Test
    fun `动态媒体在位且闸门全通 - LIVE 播放中`() {
        val r = WallpaperSourceResolver.resolve(
            inputs(
                requested = WallpaperSourceKind.DYNAMIC_MEDIA,
                dynamicEnabled = true,
                dynamicHasActiveAsset = true,
            ),
        )
        assertEquals(WallpaperSourceKind.DYNAMIC_MEDIA, r.renderedSource)
        assertEquals(WallpaperReasonCode.OK, r.reasonCode)
        assertTrue(r.animating)
        assertEquals(PlaybackMode.LIVE, r.playback)
        assertEquals(WallpaperFixAction.NONE, r.fixAction)
    }

    @Test
    fun `闸门不全 - 源仍为动态媒体但 POSTER 静帧不降源`() {
        // 省电闸门拒播：开关开、资产在位、静态图也在 —— 仍画动态静帧。
        val r = WallpaperSourceResolver.resolve(
            inputs(
                requested = WallpaperSourceKind.DYNAMIC_MEDIA,
                staticEnabled = true,
                dynamicEnabled = true,
                dynamicHasActiveAsset = true,
                env = env(powerSave = true),
            ),
        )
        assertEquals(WallpaperSourceKind.DYNAMIC_MEDIA, r.activeSource)
        assertEquals(WallpaperSourceKind.DYNAMIC_MEDIA, r.renderedSource)
        assertEquals(WallpaperReasonCode.GATE_POWER_SAVE, r.reasonCode)
        assertFalse(r.animating)
        assertEquals(PlaybackMode.POSTER, r.playback)
    }

    @Test
    fun `开关开但无资产 - NO_ASSET 且渲染层落到下家静态图`() {
        val r = WallpaperSourceResolver.resolve(
            inputs(
                requested = WallpaperSourceKind.DYNAMIC_MEDIA,
                staticEnabled = true,
                dynamicEnabled = true,
                dynamicHasActiveAsset = false,
            ),
        )
        assertEquals(WallpaperSourceKind.STATIC_IMAGE, r.renderedSource)
        assertEquals(WallpaperReasonCode.NO_ASSET, r.reasonCode)
        assertEquals(WallpaperFixAction.IMPORT_ASSET, r.fixAction)
        assertFalse(r.animating)
    }

    @Test
    fun `开关开但无资产且无下家 - 渲染 NONE 仍回 NO_ASSET 不假装`() {
        val r = WallpaperSourceResolver.resolve(
            inputs(
                requested = WallpaperSourceKind.DYNAMIC_MEDIA,
                dynamicEnabled = true,
                dynamicHasActiveAsset = false,
            ),
        )
        assertEquals(WallpaperSourceKind.NONE, r.renderedSource)
        assertEquals(WallpaperReasonCode.NO_ASSET, r.reasonCode)
        assertEquals(WallpaperFixAction.IMPORT_ASSET, r.fixAction)
    }

    @Test
    fun `requested 动态但开关未开 - 如实回 IDLE 不冒充闸门拒绝`() {
        val r = WallpaperSourceResolver.resolve(
            inputs(
                requested = WallpaperSourceKind.DYNAMIC_MEDIA,
                staticEnabled = true,
            ),
        )
        assertEquals(WallpaperSourceKind.STATIC_IMAGE, r.renderedSource)
        assertEquals(WallpaperReasonCode.IDLE, r.reasonCode)
    }

    // ── ③ 闸门五项逐项独立触发 ────────────────────────────────────

    @Test
    fun `闸门五项逐项触发映射到对应原因码`() {
        val cases = listOf(
            env(api = 29) to WallpaperReasonCode.GATE_API,
            env(decode = false) to WallpaperReasonCode.GATE_DECODE,
            env(powerSave = true) to WallpaperReasonCode.GATE_POWER_SAVE,
            env(visible = false) to WallpaperReasonCode.GATE_BACKGROUND,
            env(optIn = false) to WallpaperReasonCode.FROZEN_BY_USER,
        )
        for ((badEnv, expected) in cases) {
            val r = WallpaperSourceResolver.resolve(
                inputs(
                    requested = WallpaperSourceKind.DYNAMIC_MEDIA,
                    dynamicEnabled = true,
                    dynamicHasActiveAsset = true,
                    env = badEnv,
                ),
            )
            assertEquals("env=$badEnv", expected, r.reasonCode)
            assertFalse(r.animating)
            assertEquals(PlaybackMode.POSTER, r.playback)
        }
    }

    // ── ④ 光斑壁纸（程序化源，无 API/解码闸门）────────────────────

    @Test
    fun `光斑壁纸在低版本系统与解码缺失下照常播放 - 程序化源无媒体闸门`() {
        val r = WallpaperSourceResolver.resolve(
            inputs(
                requested = WallpaperSourceKind.IN_APP_LIVE,
                inAppEnabled = true,
                env = env(api = 26, decode = false),
            ),
        )
        assertEquals(WallpaperSourceKind.IN_APP_LIVE, r.renderedSource)
        assertEquals(WallpaperReasonCode.OK, r.reasonCode)
        assertTrue(r.animating)
    }

    @Test
    fun `动态媒体在位 - 光斑让位并回让位原因与一键关让位源`() {
        val r = WallpaperSourceResolver.resolve(
            inputs(
                requested = WallpaperSourceKind.IN_APP_LIVE,
                inAppEnabled = true,
                dynamicEnabled = true,
                dynamicHasActiveAsset = true,
            ),
        )
        assertEquals(WallpaperSourceKind.DYNAMIC_MEDIA, r.renderedSource)
        assertEquals(WallpaperReasonCode.YIELDED_TO_DYNAMIC, r.reasonCode)
        assertEquals(WallpaperFixAction.TURN_OFF_RIVAL, r.fixAction)
        assertTrue(r.animating)
    }

    @Test
    fun `光斑用户暂停 - FROZEN_BY_USER 不假装播放`() {
        val r = WallpaperSourceResolver.resolve(
            inputs(
                requested = WallpaperSourceKind.IN_APP_LIVE,
                inAppEnabled = true,
                inAppPausedByUser = true,
            ),
        )
        assertEquals(WallpaperSourceKind.IN_APP_LIVE, r.renderedSource)
        assertEquals(WallpaperReasonCode.FROZEN_BY_USER, r.reasonCode)
        assertEquals(WallpaperFixAction.RESUME_PLAYBACK, r.fixAction)
        assertFalse(r.animating)
    }

    // ── ⑤ 静态图设计语义 ──────────────────────────────────────────

    @Test
    fun `静态图单独在位 - STATIC_BY_DESIGN 非缺陷`() {
        val r = WallpaperSourceResolver.resolve(
            inputs(
                requested = WallpaperSourceKind.STATIC_IMAGE,
                staticEnabled = true,
            ),
        )
        assertEquals(WallpaperSourceKind.STATIC_IMAGE, r.renderedSource)
        assertEquals(WallpaperReasonCode.STATIC_BY_DESIGN, r.reasonCode)
        assertFalse(r.animating)
        assertEquals(WallpaperFixAction.NONE, r.fixAction)
    }

    @Test
    fun `静态图让位光斑 - 回让位原因`() {
        val r = WallpaperSourceResolver.resolve(
            inputs(
                requested = WallpaperSourceKind.STATIC_IMAGE,
                staticEnabled = true,
                inAppEnabled = true,
            ),
        )
        assertEquals(WallpaperSourceKind.IN_APP_LIVE, r.renderedSource)
        assertEquals(WallpaperReasonCode.YIELDED_TO_DYNAMIC, r.reasonCode)
        assertEquals(WallpaperFixAction.TURN_OFF_RIVAL, r.fixAction)
    }

    // ── ⑥ IDLE 与过渡推导 ─────────────────────────────────────────

    @Test
    fun `requested NONE - IDLE 态`() {
        val r = WallpaperSourceResolver.resolve(inputs(requested = WallpaperSourceKind.NONE))
        assertEquals(WallpaperSourceKind.NONE, r.renderedSource)
        assertEquals(WallpaperReasonCode.IDLE, r.reasonCode)
        assertFalse(r.animating)
    }

    @Test
    fun `requestedOf 过渡推导与既有优先级逐字一致`() {
        assertEquals(
            WallpaperSourceKind.NONE,
            WallpaperSourceResolver.requestedOf(false, false, false),
        )
        assertEquals(
            WallpaperSourceKind.STATIC_IMAGE,
            WallpaperSourceResolver.requestedOf(true, false, false),
        )
        assertEquals(
            WallpaperSourceKind.IN_APP_LIVE,
            WallpaperSourceResolver.requestedOf(true, true, false),
        )
        assertEquals(
            WallpaperSourceKind.DYNAMIC_MEDIA,
            WallpaperSourceResolver.requestedOf(true, true, true),
        )
    }

    // ── ⑦ 闸门镜像一致性（BackgroundPolicy 漂移即红）──────────────

    @Test
    fun `gateCodeOf 与 playbackGateDenial 镜像一致 - 环境全组合钉死`() {
        // 旧文案（BackgroundPolicy 能力说明）→ 新统一原因码的确定映射：
        // 两套口径并存（旧 = 动态背景卡能力说明；新 = 壁纸源状态卡 ≤18 字
        // 人话，方案 §4.3），镜像纪律钉死「拒/放结论一致 + 同一拒绝只映射
        // 到唯一码」，BackgroundPolicy 调整闸门顺序或文案时本表即红。
        val codeByLegacyText = mapOf(
            "本系统不支持动图播放" to WallpaperReasonCode.GATE_API,
            "该视频在本机解不了" to WallpaperReasonCode.GATE_DECODE,
            "省电模式已切静帧" to WallpaperReasonCode.GATE_POWER_SAVE,
            "后台已切静帧" to WallpaperReasonCode.GATE_BACKGROUND,
            "动态播放未开启" to WallpaperReasonCode.FROZEN_BY_USER,
        )
        // 非 mono 维度（mono 在 resolver 更早短路）：api(2) × decode(2) ×
        // powerSave(2) × visible(2) × optIn(2) = 32 组合。
        for (api in listOf(26, 34)) {
            for (decode in listOf(true, false)) {
                for (powerSave in listOf(true, false)) {
                    for (visible in listOf(true, false)) {
                        for (optIn in listOf(true, false)) {
                            val e = env(api = api, decode = decode, powerSave = powerSave, visible = visible, optIn = optIn)
                            val denial = BackgroundPolicy.playbackGateDenial(e)
                            val code = WallpaperSourceResolver.gateCodeOf(e)
                            if (denial == null) {
                                assertNull("env=$e 应放行", code)
                            } else {
                                assertEquals(
                                    "env=$e 拒绝码与旧文案映射漂移",
                                    codeByLegacyText[denial],
                                    code,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // ── ⑧ 文案预算（FR-023：人话 ≤ 18 字）────────────────────────

    @Test
    fun `全部人话原因不超过 18 字 - UI-001 预算口径`() {
        for (code in WallpaperReasonCode.entries) {
            assertTrue(
                "「${code.humanReason}」超 18 字（${code.humanReason.length}）",
                code.humanReason.length <= 18,
            )
        }
    }

    // ── ⑨ 诊断快照数据类 ──────────────────────────────────────────

    @Test
    fun `诊断快照五闸映射与心跳透传 - 过渡态心跳如实为 null`() {
        val resolution = WallpaperSourceResolver.resolve(
            inputs(
                requested = WallpaperSourceKind.DYNAMIC_MEDIA,
                dynamicEnabled = true,
                dynamicHasActiveAsset = true,
                env = env(api = 29, powerSave = true),
            ),
        )
        val d = WallpaperRuntimeDiagnostics.of(resolution, env(api = 29, powerSave = true), frameHeartbeatFps = null)
        assertEquals(WallpaperReasonCode.GATE_API, d.resolution.reasonCode)
        assertFalse(d.gateApiOk)
        assertTrue(d.gateDecodeOk)
        assertFalse(d.gatePowerSaveOk)
        assertTrue(d.gateVisibleOk)
        assertTrue(d.gateOptInOk)
        assertNull(d.frameHeartbeatFps)
    }

    // ── ⑩ N-WP-008 M0 · SYSTEM_TRANSPARENCY（T0）接入裁决 ────────

    @Test
    fun `T0 默认关 - systemBridgeActive 缺省时三源裁决逐字不变`() {
        // 不传 systemBridgeActive（默认 false）—— 光斑 / 静态 / 动态三态
        // 与 M0 前行为完全一致（存量零回归，AC-6）。
        val inApp = WallpaperSourceResolver.resolve(
            inputs(requested = WallpaperSourceKind.IN_APP_LIVE, inAppEnabled = true),
        )
        assertEquals(WallpaperSourceKind.IN_APP_LIVE, inApp.renderedSource)
        val dynamic = WallpaperSourceResolver.resolve(
            inputs(
                requested = WallpaperSourceKind.DYNAMIC_MEDIA,
                dynamicEnabled = true,
                dynamicHasActiveAsset = true,
            ),
        )
        assertEquals(WallpaperSourceKind.DYNAMIC_MEDIA, dynamic.renderedSource)
    }

    @Test
    fun `AUTO 推导 - 透传候选次位让位动态媒体 - 最小惊讶`() {
        // AUTO 下动态媒体在位 + 透传候选在位 → 动态媒体赢（存量行为不变）。
        val r = WallpaperSourceResolver.resolve(
            WallpaperSourceInputs(
                requested = WallpaperSourceResolver.requestedOf(
                    staticEnabled = false,
                    inAppEnabled = true,
                    dynamicEnabled = true,
                    systemBridgeActive = true,
                ),
                staticEnabled = false,
                inAppEnabled = true,
                dynamicEnabled = true,
                dynamicHasActiveAsset = true,
                systemBridgeActive = true,
            ),
        )
        assertEquals(WallpaperSourceKind.DYNAMIC_MEDIA, r.renderedSource)
    }

    @Test
    fun `AUTO 推导 - 透传候选取代光斑位`() {
        // 无动态媒体时：透传 > 光斑 > 静态（G1 主路径 —— 桌面壁纸透进来）。
        val r = WallpaperSourceResolver.resolve(
            WallpaperSourceInputs(
                requested = WallpaperSourceResolver.requestedOf(
                    staticEnabled = true,
                    inAppEnabled = true,
                    dynamicEnabled = false,
                    systemBridgeActive = true,
                ),
                staticEnabled = true,
                inAppEnabled = true,
                dynamicEnabled = false,
                systemBridgeActive = true,
            ),
        )
        assertEquals(WallpaperSourceKind.SYSTEM_TRANSPARENCY, r.renderedSource)
        // requested 同推导为透传 → TRANSPARENCY_LIVE（§5.5 文案表首行）。
        assertEquals(WallpaperReasonCode.TRANSPARENCY_LIVE, r.reasonCode)
    }

    @Test
    fun `显式系统桥 - 透传最高连动态媒体也让位`() {
        // 总控卡显式选「系统桥」：用户明说要桌面壁纸（§4.3 首行同构）。
        val r = WallpaperSourceResolver.resolve(
            WallpaperSourceInputs(
                requested = WallpaperSourceKind.SYSTEM_TRANSPARENCY,
                staticEnabled = false,
                inAppEnabled = true,
                dynamicEnabled = true,
                dynamicHasActiveAsset = true,
                systemBridgeActive = true,
            ),
        )
        assertEquals(WallpaperSourceKind.SYSTEM_TRANSPARENCY, r.renderedSource)
        assertEquals(WallpaperReasonCode.TRANSPARENCY_LIVE, r.reasonCode)
        // T0 由 WMS 合成、App 零帧 —— animating 恒 false 不冒充。
        assertFalse(r.animating)
        assertEquals(PlaybackMode.POSTER, r.playback)
    }

    @Test
    fun `显式系统桥但候选缺席 - TRANSPARENCY_UNAVAILABLE 落下家如实回显`() {
        // OEM 自检失败 / 桥被关：落下家（光斑），不弹错不重试（§5.5）。
        val r = WallpaperSourceResolver.resolve(
            WallpaperSourceInputs(
                requested = WallpaperSourceKind.SYSTEM_TRANSPARENCY,
                staticEnabled = false,
                inAppEnabled = true,
                dynamicEnabled = false,
                systemBridgeActive = false,
            ),
        )
        assertEquals(WallpaperSourceKind.IN_APP_LIVE, r.renderedSource)
        assertEquals(WallpaperReasonCode.TRANSPARENCY_UNAVAILABLE, r.reasonCode)
        assertEquals(WallpaperSourceKind.SYSTEM_TRANSPARENCY, r.requested)
    }

    @Test
    fun `动态媒体无资产落空 - 透传候选取代 NO_ASSET 下家`() {
        // AUTO + 动态开关开但无资产 + 透传候选在位 → 透传接住（不落 NO_ASSET）。
        val r = WallpaperSourceResolver.resolve(
            WallpaperSourceInputs(
                requested = WallpaperSourceKind.DYNAMIC_MEDIA,
                staticEnabled = false,
                inAppEnabled = false,
                dynamicEnabled = true,
                dynamicHasActiveAsset = false,
                systemBridgeActive = true,
            ),
        )
        assertEquals(WallpaperSourceKind.SYSTEM_TRANSPARENCY, r.renderedSource)
        // requested=动态但无资产：如实回 NO_ASSET（不冒充闸门拒绝）。
        assertEquals(WallpaperReasonCode.NO_ASSET, r.reasonCode)
    }

    @Test
    fun `requestedOf 桥开关插入位 - 动态之后光斑之前`() {
        assertEquals(
            WallpaperSourceKind.SYSTEM_TRANSPARENCY,
            WallpaperSourceResolver.requestedOf(true, true, false, systemBridgeActive = true),
        )
        // 动态仍最高（桥不抢存量动态用户的位）。
        assertEquals(
            WallpaperSourceKind.DYNAMIC_MEDIA,
            WallpaperSourceResolver.requestedOf(false, false, true, systemBridgeActive = true),
        )
    }

    @Test
    fun `T0 人话与修复动作 - 18 字预算口径内`() {
        assertTrue(WallpaperReasonCode.TRANSPARENCY_LIVE.humanReason.length <= 18)
        assertTrue(WallpaperReasonCode.TRANSPARENCY_UNAVAILABLE.humanReason.length <= 18)
        assertEquals(WallpaperFixAction.NONE, WallpaperReasonCode.TRANSPARENCY_LIVE.fixAction)
        assertEquals(WallpaperFixAction.OPEN_APPEARANCE, WallpaperReasonCode.TRANSPARENCY_UNAVAILABLE.fixAction)
    }
}
