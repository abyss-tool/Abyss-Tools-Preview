package com.abyss.tools.core.common.background

/**
 * N-BG-001 §3 / N-BG-003 §3 · 生效裁决纯函数（播放 / 采样 / 画质 / 玻璃档）。
 *
 * 契约 + 环境 → 生效配置，无副作用、可 JVM 单测（ARC-008）：
 *  - Mono 优先于一切（ARC-012 D-8 零色相纪律）→ 动态背景禁用；
 *  - 播放能力闸门（ADR-015 D-5）：API ≥31 + 解码能力 + 非省电 / 可见 +
 *    用户授权，任一不满足 → 回落 POSTER 并给人话能力说明，不静默假装已播放；
 *  - 玻璃采样节流（D-4）：SAMPLE_1FPS 默认 / SAMPLE_4FPS 硬上限 ≤4 次/秒 /
 *    省电 / 低内存 / 不可见 / FROSTED → SAMPLE_PAUSED；
 *  - 画质三档帧率（30 / 24 / 15fps）与采样档互不绑定（D-4）。
 */
object BackgroundPolicy {

    /** API ≥31 才允许 LIVE 播放（RenderEffect 档；ADR-015 D-5）。 */
    const val LIVE_MIN_API = 31

    /**
     * 播放能力闸门（N-BG-003 §3.2）：四项全 true 才允许 LIVE。
     * 返回 null = 允许；非 null = 拒绝原因（人话能力说明，非错误态）。
     */
    fun playbackGateDenial(env: BackgroundEnv): String? {
        if (env.mono) return null // Mono 走总闸门（resolve 上层禁用），不重复计
        if (env.apiLevel < LIVE_MIN_API) return "本系统不支持动图播放"
        if (!env.decodeOk) return "该视频在本机解不了"
        if (env.powerSave) return "省电模式已切静帧"
        if (!env.visible) return "后台已切静帧"
        if (!env.userOptInLive) return "动态播放未开启"
        return null
    }

    /** 纯函数裁决：契约 + 环境 → 生效配置。 */
    fun resolve(spec: BackgroundSpec, env: BackgroundEnv): ResolvedBackground {
        val quality = qualityOf(spec.render.quality)
        val glassProfile = glassProfileOf(spec.render.glassProfile)
        // ARC-014 D-8（M2 修订）：赛博档背景本体保留（裁决三 D-3 不让位），
        // 但背景玻璃档位一律降 NEUTRAL —— 液态玻璃像 Mono 档一样不再
        // 生效，背景平面只以中性实底参与分层（与底栏实底、AbyssGlassSurface
        // 归口闸门构成三重防线）。
        val effectiveGlassProfile =
            if (env.cyberpunk) GlassProfile.NEUTRAL else glassProfile

        // Mono 互斥（ARC-012 D-8）：动态背景禁用并回显原因。
        if (env.mono) {
            return ResolvedBackground(
                playback = PlaybackMode.POSTER,
                samplePolicy = SamplePolicy.SAMPLE_PAUSED,
                quality = quality,
                glassProfile = GlassProfile.NEUTRAL,
                active = false,
                gateReason = "单色界面下背景不可用",
            )
        }
        if (!spec.enabled || spec.activeId == null) {
            return ResolvedBackground(
                playback = PlaybackMode.POSTER,
                samplePolicy = SamplePolicy.SAMPLE_PAUSED,
                quality = quality,
                glassProfile = effectiveGlassProfile,
                active = false,
            )
        }

        // 播放能力闸门（D-5）：任一不满足 → POSTER + 能力说明（非错误态）。
        val denial = playbackGateDenial(env)
        if (denial != null) {
            return ResolvedBackground(
                playback = PlaybackMode.POSTER,
                samplePolicy = SamplePolicy.SAMPLE_PAUSED,
                quality = quality,
                glassProfile = effectiveGlassProfile,
                active = true,
                gateReason = denial,
            )
        }

        // 省电 / 低内存 / 不可见 → 采样冻结（D-4），播放按闸门结果（LIVE）。
        val sample = when {
            env.powerSave || env.lowMemory || !env.visible ->
                SamplePolicy.SAMPLE_PAUSED
            else -> samplePolicyOf(spec.samplePolicy)
        }
        return ResolvedBackground(
            playback = PlaybackMode.LIVE,
            samplePolicy = sample,
            quality = quality,
            glassProfile = effectiveGlassProfile,
            active = true,
        )
    }

    /** 画质档 fail-closed 回落 BALANCED（读取侧；契约层未知值直接拒绝）。 */
    fun qualityOf(raw: String): BackgroundQuality =
        BackgroundQuality.entries.firstOrNull { it.name.equals(raw, ignoreCase = true) }
            ?: BackgroundQuality.BALANCED

    fun samplePolicyOf(raw: String): SamplePolicy =
        SamplePolicy.entries.firstOrNull { it.name.equals(raw, ignoreCase = true) }
            ?: SamplePolicy.SAMPLE_1FPS

    fun glassProfileOf(raw: String): GlassProfile =
        GlassProfile.entries.firstOrNull { it.name.equals(raw, ignoreCase = true) }
            ?: GlassProfile.AUTO
}
