package com.abyss.tools.core.common.background

/**
 * N-BG-001 / DC-014 · abyss-background-v1 领域模型（纯 JVM，零 Android 依赖）。
 *
 * 承载自定义背景的枚举域、环境快照与生效裁决结果：
 *  - 枚举一律带 fail-closed 的 [fromStorage]（未知值回落默认，不静默当作成功，
 *    契约层则在 parse 侧对未知枚举直接拒绝 —— 两级口径见 DC-014 §5）；
 *  - [BackgroundEnv] 是运行环境快照（SDK / 省电 / 可见 / Mono / 玻璃档），
 *    由 Android 侧填充，纯函数 [BackgroundPolicy] 消费；
 *  - [ResolvedBackground] 是裁决后的生效配置（播放 / 采样 / 画质 / 玻璃档）。
 *
 * 既有能力边界（v0.11.39 基线）：静态图背景已由 `core:appearance`
 * （ARC-013 / FEAT-044 / DC-013 · abyss-appearance-prefs-v1）承载；本规格族
 * 只承载**动态媒体**（GIF / 视频 / `.mpkg` 解包媒体）与播放 / 采样解耦双平面，
 * 两套偏好单一事实源仍是 SettingsRepository（DC-014 D-5 同构裁决）。
 */

/** 资产形态（DC-014 §4.2 assets[].kind）。 */
enum class BackgroundKind {
    /** 静态图（沿用 core:appearance 链路，本契约仅登记引用）。 */
    IMAGE,

    /** 动图（GIF / 动态 WEBP）。 */
    ANIMATED_IMAGE,

    /** 视频（MP4 / WEBM）。 */
    VIDEO,

    /** `.mpkg` 解包后的媒体（N-BG-005）。 */
    MPKG_MEDIA,
    ;

    companion object {
        /** fail-closed：未知值回落 IMAGE（契约层未知值直接拒绝，见 DC-014 FR-004）。 */
        fun fromStorage(raw: String?): BackgroundKind =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: IMAGE
    }
}

/** 可见播放面模式（ADR-015 D-5）。 */
enum class PlaybackMode {
    /** v1 默认：按画质档帧率全速播放（30 / 24 / 15fps）。 */
    LIVE,

    /** 能力闸门不满足时的回落档：常驻 poster 静帧。 */
    POSTER,
    ;
}

/** 玻璃采样面节流档（ADR-015 D-4；重录硬上限 ≤4 次/秒）。 */
enum class SamplePolicy(val maxFps: Int) {
    /** 默认：≤1 次/秒提交快照。 */
    SAMPLE_1FPS(1),

    /** 高配：≤4 次/秒（硬上限，需播放闸门全 true）。 */
    SAMPLE_4FPS(4),

    /** 降级：零重录（省电 / 低内存 / 不可见 / FROSTED）。 */
    SAMPLE_PAUSED(0),
    ;
}

/** 画质三档（与 Wallpaper Engine Android 伴侣同范式；数值即规格）。 */
enum class BackgroundQuality(
    /** 静态长边上限（px）。 */
    val maxLongEdge: Int,
    /** 播放帧率上限（fps）。 */
    val maxFps: Int,
) {
    HIGH(1440, 30),
    BALANCED(1080, 24),
    PERFORMANCE(720, 15),
    ;
}

/** 裁剪 / 适配三档（预览与生效共用同一 CropMath）。 */
enum class BackgroundFit {
    CENTER_CROP,
    FIT,
    PARALLAX,
    ;
}

/** 背景派生的玻璃档（只作乘性系数，不改 GlassPalette 三档本体）。 */
enum class GlassProfile {
    AUTO,
    LIGHT_NEUTRAL,
    DARK_NEUTRAL,
    NEUTRAL,
    ;
}

/** 轻量互动四类事件（N-BG-005；AUDIO 明确不做，不入枚举）。 */
enum class InteractionKind {
    TOUCH,
    GYRO,
    TIME_OF_DAY,
    POWER_STATE,
    ;
}

/** 播放能力闸门五项（DC-014 FR-010：LIVE 必须五项全 true）。 */
data class PlaybackGate(
    val apiOk: Boolean = false,
    val decodeOk: Boolean = false,
    val powerOk: Boolean = false,
    val visible: Boolean = false,
    val userOptIn: Boolean = false,
) {
    val all: Boolean get() = apiOk && decodeOk && powerOk && visible && userOptIn
}

/** 播放列表模式（M1；N-BG-003 FR-008）。 */
enum class PlaylistMode {
    /** 按间隔循环（intervalMin ≥ 1）。 */
    INTERVAL,

    /** 按一天中的时间切换（hour → id）。 */
    BY_TIME_OF_DAY,
    ;
}

/** 运行环境快照（纯数据，Android 侧填充；BackgroundPolicy 的唯一输入之二）。 */
data class BackgroundEnv(
    val apiLevel: Int = 0,
    val powerSave: Boolean = false,
    val lowMemory: Boolean = false,
    val visible: Boolean = true,
    val mono: Boolean = false,
    /**
     * 赛博档（ARC-014 D-8 M2 修订）：背景本体保留（裁决三 D-3 不让位 ——
     * 动态视频 / 静态图 / 透传照常），仅背景玻璃档位强制 NEUTRAL ——
     * 液态玻璃像 Mono 档一样不再生效。与 [mono]（背景整档禁用）语义分层。
     */
    val cyberpunk: Boolean = false,
    val userOptInLive: Boolean = true,
    /** 解码能力探测（视频 / GIF 软硬解可用）。 */
    val decodeOk: Boolean = true,
)

/** 生效裁决结果（BackgroundPolicy.resolve 输出）。 */
data class ResolvedBackground(
    /** 可见播放面模式（LIVE / POSTER）。 */
    val playback: PlaybackMode,
    /** 玻璃采样面节流档。 */
    val samplePolicy: SamplePolicy,
    /** 生效画质档。 */
    val quality: BackgroundQuality,
    /** 背景派生玻璃档。 */
    val glassProfile: GlassProfile,
    /** 动态背景整体是否生效（false = 回落纯色 / 静态链路）。 */
    val active: Boolean,
    /** 闸门拒绝时的能力说明（人话，不计入错误态）。 */
    val gateReason: String? = null,
)

/**
 * DC-014 §5 错误码族（15 个；全部 fail-closed，绝不静默降级成「成功」）。
 * 人话回执文案 ≤18 字符（UI-001 文案预算口径）。
 */
enum class BackgroundErrorCode(val userMessage: String) {
    E_BG_BAD_SCHEMA("背景配置版本不认识"),
    E_BG_UNKNOWN_ENUM("背景设置有未知项"),
    E_BG_BAD_DIGEST("壁纸校验未通过"),
    E_BG_PATH_TRAVERSAL("壁纸路径不合法"),
    E_BG_RANGE("壁纸超出限制"),
    E_BG_UNSUPPORTED_MIME("这个格式不支持"),
    E_BG_MPKG_INVALID("壁纸包打不开"),
    E_BG_MPKG_BOMB("壁纸包结构异常"),
    E_BG_SCENE_BAD_SCHEMA("场景描述不认识"),
    E_BG_INTERACTION_DENIED("这类互动没开启"),
    E_BG_URI_REVOKED("原文件不可用"),
    E_BG_DECODE_FAILED("壁纸读不出来"),
    E_BG_PLAYBACK_GATE_DENIED("当前状态不支持播放"),
    E_BG_WALLPAPER_NOT_ALLOWED("系统不允许换壁纸"),
    E_BG_LOW_MEMORY("内存紧张已转静帧"),
}
