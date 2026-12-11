package com.abyss.tools.core.common.background

/**
 * N-BG-007 §4.2 ③ / D-3 · 资产归一器 + 写入时刻闸门快照（纯 JVM）。
 *
 *  - [AssetNormalizer]：真实媒体类型 → DC-014 合法 (kind, ext)；抽帧分派
 *    按归一 **mime** 兜底 —— 旧清单 `MPKG_MEDIA` 资产按 mime 正确分派
 *    （AC-013 向后兼容），新登记不再产出 `MPKG_MEDIA`（来源由
 *    `source = LOCAL_MPKG` + `pkg` 表达）；
 *  - [PlaybackGateSnapshot]：导入 / 启用时按真实环境一次性计算闸门
 *    （R-14：不再 `gate = true` 硬编码沿用清单旧值）；运行期由
 *    [BackgroundPolicy.resolve] 现算，不回写（回写即伪造闸门）。
 */
object AssetNormalizer {

    /** poster / LIVE 抽帧分派（FR-008）。 */
    enum class PosterRoute { VIDEO_FRAME, ANIMATED_FIRST_FRAME, STILL }

    /** MIME → DC-014 kind（白名单 7 项归一）。 */
    fun kindOf(mime: String): String = when {
        mime.startsWith("video/") -> "VIDEO"
        mime == "image/gif" -> "ANIMATED_IMAGE"
        else -> "IMAGE"
    }

    /** MIME → 归一落盘扩展名（EXT_WHITELIST 口径；非白名单回落 bin）。 */
    fun extOf(mime: String): String = when (mime) {
        "image/jpeg" -> "jpg"
        "image/png" -> "png"
        "image/webp" -> "webp"
        "image/heif" -> "heif"
        "image/gif" -> "gif"
        "image/bmp" -> "bmp"
        "video/mp4" -> "mp4"
        "video/webm" -> "webm"
        else -> "bin"
    }

    /**
     * 抽帧分派：归一 mime 优先；kind 只做动图判定的兜底信号
     * （`image/webp` 静动同型，按 kind 区分）。旧清单 `MPKG_MEDIA`
     * 资产的 mime 由解包时按扩展名登记 —— 按 mime 分派即天然兼容：
     * `MPKG_MEDIA + video/mp4` → 视频抽帧（R-06 修复的核心断言）。
     */
    fun posterRoute(kind: String, mime: String): PosterRoute = when {
        mime.startsWith("video/") -> PosterRoute.VIDEO_FRAME
        mime == "image/gif" -> PosterRoute.ANIMATED_FIRST_FRAME
        mime == "image/webp" && kind == "ANIMATED_IMAGE" -> PosterRoute.ANIMATED_FIRST_FRAME
        else -> PosterRoute.STILL
    }
}

/**
 * §5.5 · 写入时刻闸门快照（统一）：`gate.all` 与 `mode` 保持 DC-014
 * FR-010 一致性（LIVE 必须闸门全 true，缺一即写 POSTER + 对应 false 位）。
 */
object PlaybackGateSnapshot {

    /** 真实环境 → 闸门 DTO（apiOk 按 [BackgroundPolicy.LIVE_MIN_API] 判定）。 */
    fun gateOf(env: BackgroundEnv, decodeOk: Boolean): PlaybackGateDto = PlaybackGateDto(
        apiOk = env.apiLevel >= BackgroundPolicy.LIVE_MIN_API,
        decodeOk = decodeOk,
        powerOk = !env.powerSave && !env.lowMemory,
        visible = env.visible,
        userOptIn = env.userOptInLive,
    )

    /** 清单一致播放模式（LIVE ⇔ 闸门全 true）。 */
    fun modeOf(gate: PlaybackGateDto): String = if (gate.all) "LIVE" else "POSTER"
}
