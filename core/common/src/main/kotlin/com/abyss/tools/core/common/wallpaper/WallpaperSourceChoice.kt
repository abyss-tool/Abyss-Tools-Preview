package com.abyss.tools.core.common.wallpaper

import com.abyss.tools.core.common.background.WallpaperSourceKind

/**
 * N-BG-010（第七轮方案 FR-010 · P4）· 壁纸源总控卡四选一 + AUTO；
 * N-WP-008 M0 增 [SYSTEM_BRIDGE]（T0 系统壁纸透传，第五档）。
 *
 * ## 语义
 *
 *  - [AUTO]（默认，存量用户零打扰）：不干预开关，requested 由
 *    `WallpaperSourceResolver.requestedOf` 按开关推导（与现状逐字一致；
 *    桥开关（bridge_enabled）开时透传候选取代光斑位 —— 次于动态媒体）；
 *  - 显式五选一：总控卡「切换即更换唯一源」—— 写入选择 + 联动翻源
 *    开关（开新源 / 关旧源；旧源的**参数**偏好（主题 / 图片 / 资产 /
 *    强度）保留不删，回滚 = 切回来，零成本）；
 *    渲染优先级裁决仍由 resolver 单点输出（开关推导 + 环境闸门），
 *    状态卡按 `requested vs renderedSource` 解释「想要的 vs 实际的」。
 *
 * ## 存储口径（DC-019 同批）
 *
 * key `wallpaper_source_choice`；非法值读取侧回落 [AUTO]（fail-closed，
 * FR-018）；值域小写稳定字符串。
 */
enum class WallpaperSourceChoice(val storage: String) {
    /** 推导模式（默认）：requested 按开关推导，不干预开关。 */
    AUTO("auto"),

    /** 未启用任何壁纸源（三源全关）。 */
    NONE("none"),

    /** 静态图片背景（core:appearance 链路）。 */
    STATIC_IMAGE("static"),

    /** 应用内动态光斑壁纸（feature:wallpaper 链路）。 */
    IN_APP_LIVE("in_app"),

    /** 动态媒体背景（feature:background 链路）。 */
    DYNAMIC_MEDIA("dynamic"),

    /**
     * N-WP-008 M0 · T0 系统壁纸透传（wallpaper-bridge 链路）：显式选
     * 桥时透传最高（连动态媒体也让位）；选择时联动开 bridge_enabled。
     */
    SYSTEM_BRIDGE("bridge"),
    ;

    /** 映射到裁决器源分类（AUTO 无对应 —— 调用方先行推导）。 */
    fun toKind(): WallpaperSourceKind = when (this) {
        NONE -> WallpaperSourceKind.NONE
        STATIC_IMAGE -> WallpaperSourceKind.STATIC_IMAGE
        IN_APP_LIVE -> WallpaperSourceKind.IN_APP_LIVE
        DYNAMIC_MEDIA -> WallpaperSourceKind.DYNAMIC_MEDIA
        SYSTEM_BRIDGE -> WallpaperSourceKind.SYSTEM_TRANSPARENCY
        AUTO -> WallpaperSourceKind.NONE // AUTO 不应走到这里；安全回落
    }

    companion object {
        /** fail-closed：未知值回落 AUTO（推导模式，零打扰）。 */
        fun fromStorage(raw: String?): WallpaperSourceChoice =
            entries.firstOrNull { it.storage == raw } ?: AUTO
    }
}
