package com.abyss.tools.core.common.background

/**
 * N-WP-007 / N-BG-010（第七轮方案 FR-013 / FR-014）· 壁纸运行时诊断快照
 * （P0 数据类，纯 JVM）。
 *
 * 状态诊断卡（P4 落地）与诊断中心（N-EXP-003）消费的**单点快照**：
 * 当前源 / 闸门五项 / 帧心跳 / 冻结原因 + 一键修复入口。帧心跳为内存
 * 计数（零网络、零落盘，FR-014），由渲染层（P2）按帧回调累计，本类
 * 只承载快照与纯函数口径，不做任何采集副作用。
 */
data class WallpaperRuntimeDiagnostics(
    /** 单点裁决结论（源 / 原因 / 修复动作 / 是否在动）。 */
    val resolution: WallpaperResolution,
    /** 闸门五项快照（FR-013：API / 解码 / 省电 / 可见 / 播放授权）。 */
    val gateApiOk: Boolean,
    val gateDecodeOk: Boolean,
    val gatePowerSaveOk: Boolean,
    val gateVisibleOk: Boolean,
    val gateOptInOk: Boolean,
    /**
     * 帧心跳（最近一秒渲染帧数，内存计数）：
     * - 动画源在播 → > 0；
     * - POSTER / 暂停 / 让位 / 静态源 → 0；
     * - null = 心跳尚未接线（P2 前的过渡态，如实标注不编数）。
     */
    val frameHeartbeatFps: Int?,
) {
    companion object {
        /**
         * 环境快照 → 闸门五项（与 [BackgroundPolicy.playbackGateDenial]
         * 同序镜像；`true` = 该闸放行）。
         */
        fun of(resolution: WallpaperResolution, env: BackgroundEnv, frameHeartbeatFps: Int?): WallpaperRuntimeDiagnostics =
            WallpaperRuntimeDiagnostics(
                resolution = resolution,
                gateApiOk = env.apiLevel >= BackgroundPolicy.LIVE_MIN_API,
                gateDecodeOk = env.decodeOk,
                gatePowerSaveOk = !env.powerSave,
                gateVisibleOk = env.visible,
                gateOptInOk = env.userOptInLive,
                frameHeartbeatFps = frameHeartbeatFps,
            )
    }
}
