package com.abyss.tools.core.wallpaperbridge

/**
 * N-WP-008 v2.1 §6.1 · 壁纸映射六态（纯 JVM 契约）。
 *
 * 与 `core:common` 的 `WallpaperSourceKind`（三源 + 透传的**渲染层归属**）
 * 分层：本枚举是 wallpaper-bridge 内部「系统壁纸层怎么映射」的语义态；
 * 渲染层归属由 `WallpaperSourceResolver` 单点裁决（N-BG-010 纪律不破）。
 */
enum class WallpaperSource {
    /** T0 · 系统壁纸层原生透传（FLAG_SHOW_WALLPAPER，视觉完全一致，含动态壁纸实时帧）。 */
    SYSTEM_TRANSPARENCY,

    /** T1 · 语义色（WallpaperColors 驱动 scrim / 主题色，并行常驻层 —— §4.3）。 */
    SEMANTIC_COLORS,

    /** T2 · 位图镜像（静态帧；M0-pre 探针 + ADR-019 批准前不可达，§5.0.2）。 */
    BITMAP_MIRROR,

    /** T3 · 帧抓取（诊断附录态：仅诊断中心隐藏入口可达，不进产品路线图，§5.4）。 */
    FRAME_CAPTURE,

    /** 应用内光斑 / 动态媒体 / 静态图（现有链，wallpaper-bridge 让位）。 */
    IN_APP_SCENE,

    /** 纯色兜底。 */
    SOLID_COLOR,
}

/**
 * N-WP-008 v2.1 §6.1 · 决策输入（探测快照 + 用户偏好 + 环境）。
 *
 * v2.1 修订落点：P-07 追加四探针字段（M0-pre V-1~V-4 结论进入决策函数）；
 * `WallpaperCaps` 只承载判定输入，不承载位图 / pfd（FR008-EXEMPT-02：
 * 公开签名零 `ParcelFileDescriptor` / `Bitmap`）。
 */
data class WallpaperCaps(
    val sdkInt: Int,
    /** 本机壁纸服务可用（WallpaperManager 取得到实例且系统壁纸存在）。 */
    val wallpaperSupported: Boolean,
    /** T0 结构自检通过（窗口 flag 可挂 + 系统壁纸在位，§5.1 探测与降级）。 */
    val transparencyProbeOk: Boolean,
    /** T1 颜色可用（getWallpaperColors 非 null；API 26 上恒 false，§7）。 */
    val colorsAvailable: Boolean,
    /** 动态壁纸在位（getWallpaperInfo != null）—— 不作为 T0 前置（P-02 注）。 */
    val isLiveWallpaper: Boolean,
    /** 失效键：每次设置新壁纸分配新 ID（§3.3，快照失效判定用）。 */
    val wallpaperId: Int,
    val shizukuReady: Boolean,
    /** T2 只读网关可用（M0 恒 false —— 无实现，M1 落地）。 */
    val readGatewayOk: Boolean,
    /** Mono 主题（ARC-012 D-8 零色相：透传与彩色映射全关）。 */
    val monoTheme: Boolean,
    /** 用户 opt-in（T2 位图镜像显式授权，默认关）。 */
    val userOptIn: Boolean,
    /** T3 诊断附录开关：仅诊断中心隐藏入口可置 true（§5.4）。 */
    val captureEnabled: Boolean = false,
    /** M0-pre V-1 · shell 权限探针（Binder getWallpaperFile 返回真实壁纸）。 */
    val probeShellPermPass: Boolean = false,
    /** M0-pre V-2 · AIDL 事务码反射探针（无硬编码全版本成功）。 */
    val probeTransactReflectPass: Boolean = false,
    /** M0-pre V-3 · 默认图识别探针（误判率 0）。 */
    val probeDefaultDetectPass: Boolean = false,
    /** M0-pre V-4 · OEM 白名单（默认 false，白名单外机型 T2 默认关）。 */
    val oemWhitelisted: Boolean = false,
    /** 用户显式选择应用内源（总控卡 IN_APP / DYNAMIC / STATIC —— 「保留用户主动选择」§4.3 首行）。 */
    val userSelectedInApp: Boolean = false,
    /** 应用内光斑壁纸开关在位（wallpaper-bridge 决策树第五行输入）。 */
    val inAppWallpaperEnabled: Boolean = false,
)

/**
 * N-WP-008 v2.1 §6.1 · 生效态快照（UI 状态行 + 渲染层共用唯一结论）。
 *
 * `invalidatedBy` 按 SHL-009 纪律非空（单测钉死）：每态至少登记一个
 * 失效事件源（壁纸变更 / 探针重跑 / 用户改选 / 环境翻转）。
 */
data class WallpaperSnapshot(
    val source: WallpaperSource,
    val wallpaperId: Int,
    val isLive: Boolean,
    val primaryColor: Int?,
    val secondaryColor: Int?,
    val tertiaryColor: Int?,
    val colorHints: Int,
    val honestLabel: String,
    val invalidatedBy: Set<String>,
    val capturedAtMs: Long,
)

/**
 * N-WP-008 v2.1 §4.3 · 决策树唯一入口（纯函数，单测覆盖全分支，ARC-008）。
 *
 * 优先级（§4.3 逐字）：
 *  1. 用户显式选择应用内源 → IN_APP_SCENE（保留用户主动选择；
 *     T0 让位于显式选择 —— 与 `userOptIn`（T2 opt-in）无关）；
 *  2. T0 结构自检通过 → SYSTEM_TRANSPARENCY（与 isLiveWallpaper 无关：
 *     透传对动态壁纸天然成立，isLive 不得作为 T0 前置）；
 *  3. T1 颜色可用 → SEMANTIC_COLORS（并行常驻层：即使 T0 生效，
 *     语义色仍驱动 scrim / 主题色 —— 调用方两态并行消费）；
 *  4. T2：opt-in && 四探针全过（P-07 收紧后的单行条件）→ BITMAP_MIRROR；
 *  5. T3：opt-in && captureEnabled → FRAME_CAPTURE（诊断附录）；
 *  6. 应用内光斑在位 → IN_APP_SCENE；否则 SOLID_COLOR。
 *
 * P-02 后处理（树外，`postResolve`）：动态壁纸不伪装静态帧 ——
 * 最终判定 BITMAP_MIRROR 且 caps.isLiveWallpaper 时强制回
 * SYSTEM_TRANSPARENCY（T1 + 用户导入为次选）。
 */
fun resolveWallpaperSource(c: WallpaperCaps): WallpaperSource {
    val raw = when {
        // ⓪ 用户显式选了应用内源（总控卡显式选择）—— bridge 让位。
        c.userSelectedInApp -> WallpaperSource.IN_APP_SCENE
        // ① T0：结构自检通过即透传（Mono 零色相纪律下不透，ARC-012 D-8；
        //    OEM 自检失败由 transparencyProbeOk=false 表达，落 ③/⑤⑥）。
        c.transparencyProbeOk && c.wallpaperSupported && !c.monoTheme ->
            WallpaperSource.SYSTEM_TRANSPARENCY
        // ② T1：颜色可用即语义态（API 26 / 无壁纸色时 colorsAvailable=false）。
        c.colorsAvailable && !c.monoTheme -> WallpaperSource.SEMANTIC_COLORS
        // ③ T2：四探针全过 + opt-in（M0 四字段恒 false，分支不可达 ——
        //    M1 ADR-019 批准后由探针报告解锁，逻辑先行落地 + 单测钉死）。
        c.userOptIn && c.probeShellPermPass && c.probeTransactReflectPass &&
            c.probeDefaultDetectPass && c.oemWhitelisted -> WallpaperSource.BITMAP_MIRROR
        // ④ T3：诊断附录（仅诊断中心隐藏入口可置 captureEnabled，§5.4）。
        c.userOptIn && c.captureEnabled -> WallpaperSource.FRAME_CAPTURE
        // ⑤ 应用内光斑兜底（N-WP-002~007 七轮成果降级为 T4）。
        c.inAppWallpaperEnabled -> WallpaperSource.IN_APP_SCENE
        // ⑥ 纯色。
        else -> WallpaperSource.SOLID_COLOR
    }
    return postResolve(raw, c)
}

/**
 * P-02 后处理（树外执行，不嵌入决策树代码，避免循环引用 §4.3）：
 * 动态壁纸不伪装静态帧 —— BITMAP_MIRROR + isLive → SYSTEM_TRANSPARENCY。
 */
fun postResolve(source: WallpaperSource, c: WallpaperCaps): WallpaperSource =
    if (source == WallpaperSource.BITMAP_MIRROR && c.isLiveWallpaper) {
        WallpaperSource.SYSTEM_TRANSPARENCY
    } else {
        source
    }
