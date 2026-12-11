package com.abyss.tools.core.common.background

/**
 * N-WP-007 / N-BG-010（第七轮方案 §4.3）· 壁纸源统一裁决内核（P0，纯 JVM）。
 *
 * ## 为什么需要它
 *
 * 现状三套背景（静态图 `core:appearance` / 应用内光斑 `feature:wallpaper` /
 * 动态媒体 `feature:background`）各持偏好、各建渲染层，互斥逻辑散落在
 * `AbyssRoot` 的优先级表达式与 `inAppWallpaperRendered` 里 —— 用户「打开
 * 的是 A、实际渲染的是 B」时无人能给出人话解释（第七轮 S3/S5 症状）。
 *
 * 本对象把「哪个源在生效、为什么不动、怎么修」收敛为**单点纯函数**：
 * UI 状态卡与渲染层（AbyssRoot）消费同一结论，任何「不动 / 让位 / 静帧」
 * 都携带 `reasonCode` 人话与 `fixAction` 修复入口，不再假装播放。
 *
 * ## 裁决语义（与现状优先级一致，但单点化、可观测）
 *
 *  - 优先级：`DYNAMIC_MEDIA > IN_APP_LIVE > STATIC_IMAGE > NONE`
 *    （`.mpkg` 动态媒体在位时最高，应用内光斑次之，静态图兜底）；
 *    N-WP-008 M0：`SYSTEM_TRANSPARENCY`（T0 系统壁纸透传）加入优先级链
 *    —— AUTO 推导下次于动态媒体（存量用户开着动态背景 + 打开桥时行为
 *    不变，最小惊讶）；显式总控卡选「系统桥」时最高（§4.3 首行「保留
 *    用户主动选择」同构）；`systemBridgeActive` 默认 false —— 不传即
 *    现状逐字不变（AC-6 回滚零成本）；
 *  - `mono = true` → 一切让位（ARC-012 D-8 零色相纪律），回 `GATE_MONO`；
 *  - 动态媒体「开关开但无资产」→ 回 `NO_ASSET`，渲染层落到下一优先级
 *    （与现状 `resolvedBackground.active = false` 时静态接管同构）；
 *  - 动态媒体闸门不全（API / 解码 / 省电 / 后台 / 未开播放）→
 *    **源仍为 DYNAMIC_MEDIA 但 playback = POSTER**（静帧仍画该源），
 *    `animating = false` 并回具体闸门码 —— 静帧是能力说明，不是错误态；
 *  - 所有「让位」只影响渲染层，调用方偏好值不动（回滚零成本）。
 *
 * ## 闸门镜像纪律
 *
 * [gateCodeOf] 与 [BackgroundPolicy.playbackGateDenial] 同序镜像
 * （API → 解码 → 省电 → 后台 → 用户播放授权）。两者必须给出一致的
 * 「拒 / 放」结论 —— 由 `WallpaperSourceResolverTest` 的镜像一致性
 * 用例钉死；`BackgroundPolicy` 调整闸门顺序时测试即红，禁止静默漂移。
 */
object WallpaperSourceResolver {

    /**
     * 动态媒体播放闸门（环境 → 拒绝码；null = 放行）。
     *
     * 与 [BackgroundPolicy.playbackGateDenial] 同序镜像：返回非 null 时
     * 两者的「拒绝」结论必须一致（单测钉死）；人话以本枚举为准
     * （`humanReason` ≤ 18 字，UI-001 文案预算口径）。
     */
    fun gateCodeOf(env: BackgroundEnv): WallpaperReasonCode? = when {
        env.apiLevel < BackgroundPolicy.LIVE_MIN_API -> WallpaperReasonCode.GATE_API
        !env.decodeOk -> WallpaperReasonCode.GATE_DECODE
        env.powerSave -> WallpaperReasonCode.GATE_POWER_SAVE
        !env.visible -> WallpaperReasonCode.GATE_BACKGROUND
        !env.userOptInLive -> WallpaperReasonCode.FROZEN_BY_USER
        else -> null
    }

    /**
     * 壁纸源统一裁决（第七轮方案 §4.3 核心）。
     *
     * @param inputs 三源开关 / 资产在位性 / 环境快照 / 用户显式选择。
     *   `requested` 为总控卡（P4 落地）的四选一值；总控卡落地前由
     *   [requestedOf] 按既有优先级推导，行为与现状逐字一致。
     */
    fun resolve(inputs: WallpaperSourceInputs): WallpaperResolution {
        val env = inputs.env

        // ⓪ 未启用任何源 → IDLE（与 Mono 无关：没有源在跑就无所谓
        // 「停用」，如实回未启用；总控卡四选一语义，过渡期 requestedOf
        // 全关时同样推导到 NONE）。
        if (inputs.requested == WallpaperSourceKind.NONE) {
            return WallpaperResolution(
                requested = WallpaperSourceKind.NONE,
                activeSource = WallpaperSourceKind.NONE,
                renderedSource = WallpaperSourceKind.NONE,
                reasonCode = WallpaperReasonCode.IDLE,
                humanReason = WallpaperReasonCode.IDLE.humanReason,
                fixAction = WallpaperFixAction.NONE,
                animating = false,
                playback = PlaybackMode.POSTER,
            )
        }

        // ① Mono 总闸（ARC-012 D-8）：零色相纪律优先于一切已启用源。
        if (env.mono) {
            return WallpaperResolution(
                requested = inputs.requested,
                activeSource = WallpaperSourceKind.NONE,
                renderedSource = WallpaperSourceKind.NONE,
                reasonCode = WallpaperReasonCode.GATE_MONO,
                humanReason = WallpaperReasonCode.GATE_MONO.humanReason,
                fixAction = WallpaperFixAction.OPEN_APPEARANCE,
                animating = false,
                playback = PlaybackMode.POSTER,
            )
        }

        // ② 动态媒体候选：开关开且有生效资产才算「在位」。
        val dynamicReady = inputs.dynamicEnabled && inputs.dynamicHasActiveAsset
        val dynamicYielded = inputs.dynamicEnabled && !inputs.dynamicHasActiveAsset
        val inAppCandidate = inputs.inAppEnabled
        val staticCandidate = inputs.staticEnabled

        // ③ 渲染源裁决（N-WP-008 M0 优先级：显式透传 + 候选在位 > 动态 >
        //    AUTO 透传 > 光斑 > 静态 > 无；透传候选只认 bridge 决策树产出的
        //    systemBridgeActive —— 开关开 + 自检过 + 非 Mono + 未显式选
        //    应用内源。显式选「系统桥」但候选缺席（OEM 自检失败 / 桥被关）
        //    → 落下家 + TRANSPARENCY_UNAVAILABLE（不冒充、不弹错）。
        val explicitTransparency = inputs.requested == WallpaperSourceKind.SYSTEM_TRANSPARENCY
        val systemCandidate = inputs.systemBridgeActive
        val renderedSource = when {
            explicitTransparency && systemCandidate -> WallpaperSourceKind.SYSTEM_TRANSPARENCY
            dynamicReady -> WallpaperSourceKind.DYNAMIC_MEDIA
            systemCandidate -> WallpaperSourceKind.SYSTEM_TRANSPARENCY
            inAppCandidate -> WallpaperSourceKind.IN_APP_LIVE
            staticCandidate -> WallpaperSourceKind.STATIC_IMAGE
            else -> WallpaperSourceKind.NONE
        }

        // ④ requested → 人话原因 + 修复动作（状态卡消费；见各分支注释）。
        return when (inputs.requested) {
            WallpaperSourceKind.DYNAMIC_MEDIA -> resolveDynamicRequested(
                inputs = inputs,
                renderedSource = renderedSource,
                dynamicReady = dynamicReady,
                dynamicYielded = dynamicYielded,
            )

            WallpaperSourceKind.IN_APP_LIVE -> resolveInAppRequested(
                inputs = inputs,
                renderedSource = renderedSource,
                dynamicReady = dynamicReady,
            )

            WallpaperSourceKind.STATIC_IMAGE -> resolveStaticRequested(renderedSource)

            WallpaperSourceKind.SYSTEM_TRANSPARENCY -> resolveTransparencyRequested(renderedSource)

            WallpaperSourceKind.NONE -> WallpaperResolution(
                requested = WallpaperSourceKind.NONE,
                activeSource = WallpaperSourceKind.NONE,
                renderedSource = WallpaperSourceKind.NONE,
                reasonCode = WallpaperReasonCode.IDLE,
                humanReason = WallpaperReasonCode.IDLE.humanReason,
                fixAction = WallpaperFixAction.NONE,
                animating = false,
                playback = PlaybackMode.POSTER,
            )
        }
    }

    /** requested = DYNAMIC_MEDIA：三态（在位播放 / 闸门静帧 / 无资产落空）。 */
    private fun resolveDynamicRequested(
        inputs: WallpaperSourceInputs,
        renderedSource: WallpaperSourceKind,
        dynamicReady: Boolean,
        dynamicYielded: Boolean,
    ): WallpaperResolution {
        if (dynamicReady) {
            val gate = gateCodeOf(inputs.env)
            // 闸门不全：源仍为 DYNAMIC_MEDIA（POSTER 静帧照画），不降源、
            // 不静默 —— 回具体闸门码 + 人话 + 直达修复（FR-012）。
            if (gate != null) {
                return WallpaperResolution(
                    requested = WallpaperSourceKind.DYNAMIC_MEDIA,
                    activeSource = WallpaperSourceKind.DYNAMIC_MEDIA,
                    renderedSource = WallpaperSourceKind.DYNAMIC_MEDIA,
                    reasonCode = gate,
                    humanReason = gate.humanReason,
                    fixAction = gate.fixAction,
                    animating = false,
                    playback = PlaybackMode.POSTER,
                )
            }
            return WallpaperResolution(
                requested = WallpaperSourceKind.DYNAMIC_MEDIA,
                activeSource = WallpaperSourceKind.DYNAMIC_MEDIA,
                renderedSource = WallpaperSourceKind.DYNAMIC_MEDIA,
                reasonCode = WallpaperReasonCode.OK,
                humanReason = WallpaperReasonCode.OK.humanReason,
                fixAction = WallpaperFixAction.NONE,
                animating = true,
                playback = PlaybackMode.LIVE,
            )
        }
        // 开关开但无资产（dynamicYielded 必为 true）：不假装渲染 ——
        // renderedSource 已由优先级落到下家（或 NONE），回 NO_ASSET +
        // 导入入口（S3：开关不回弹成谜，给原因给动作）。
        val reason = if (dynamicYielded) {
            WallpaperReasonCode.NO_ASSET
        } else {
            // requested=DYNAMIC 但开关本身未开（总控卡与旧偏好并存的过渡态）：
            // 如实回「未启用」，不冒充闸门拒绝。
            WallpaperReasonCode.IDLE
        }
        return WallpaperResolution(
            requested = WallpaperSourceKind.DYNAMIC_MEDIA,
            activeSource = renderedSource,
            renderedSource = renderedSource,
            reasonCode = reason,
            humanReason = reason.humanReason,
            fixAction = if (reason == WallpaperReasonCode.NO_ASSET) {
                WallpaperFixAction.IMPORT_ASSET
            } else {
                WallpaperFixAction.NONE
            },
            animating = renderedSource == WallpaperSourceKind.IN_APP_LIVE && !inputs.inAppPausedByUser,
            playback = PlaybackMode.POSTER,
        )
    }

    /** requested = IN_APP_LIVE：光斑壁纸为程序化生成，无 API/解码闸门。 */
    private fun resolveInAppRequested(
        inputs: WallpaperSourceInputs,
        renderedSource: WallpaperSourceKind,
        dynamicReady: Boolean,
    ): WallpaperResolution {
        // 动态媒体在位 → 光斑让位（现状 inAppWallpaperRendered 语义同构），
        // 偏好不动；回让位原因 + 一键关让位源（T-11）。
        if (dynamicReady) {
            return WallpaperResolution(
                requested = WallpaperSourceKind.IN_APP_LIVE,
                activeSource = WallpaperSourceKind.DYNAMIC_MEDIA,
                renderedSource = WallpaperSourceKind.DYNAMIC_MEDIA,
                reasonCode = WallpaperReasonCode.YIELDED_TO_DYNAMIC,
                humanReason = WallpaperReasonCode.YIELDED_TO_DYNAMIC.humanReason,
                fixAction = WallpaperFixAction.TURN_OFF_RIVAL,
                animating = true,
                playback = PlaybackMode.LIVE,
            )
        }
        if (inputs.inAppPausedByUser) {
            return WallpaperResolution(
                requested = WallpaperSourceKind.IN_APP_LIVE,
                activeSource = WallpaperSourceKind.IN_APP_LIVE,
                renderedSource = WallpaperSourceKind.IN_APP_LIVE,
                reasonCode = WallpaperReasonCode.FROZEN_BY_USER,
                humanReason = WallpaperReasonCode.FROZEN_BY_USER.humanReason,
                fixAction = WallpaperFixAction.RESUME_PLAYBACK,
                animating = false,
                playback = PlaybackMode.POSTER,
            )
        }
        return WallpaperResolution(
            requested = WallpaperSourceKind.IN_APP_LIVE,
            activeSource = WallpaperSourceKind.IN_APP_LIVE,
            renderedSource = WallpaperSourceKind.IN_APP_LIVE,
            reasonCode = WallpaperReasonCode.OK,
            humanReason = WallpaperReasonCode.OK.humanReason,
            fixAction = WallpaperFixAction.NONE,
            animating = true,
            playback = PlaybackMode.LIVE,
        )
    }

    /**
     * N-WP-008 M0 · requested = SYSTEM_TRANSPARENCY（总控卡显式选「系统桥」）：
     * 候选在位即透传（即使动态媒体在位 —— 显式选择优先）；候选缺席
     * （OEM 自检失败 / 关了桥）→ 落下家 + 如实回显（§5.5 文案表，
     * 不弹错、不重试）。T0 由 WMS 合成、App 零帧 —— animating 恒 false
     * （帧心跳不冒充）。
     */
    private fun resolveTransparencyRequested(
        renderedSource: WallpaperSourceKind,
    ): WallpaperResolution {
        val live = renderedSource == WallpaperSourceKind.SYSTEM_TRANSPARENCY
        val reason = if (live) {
            WallpaperReasonCode.TRANSPARENCY_LIVE
        } else {
            WallpaperReasonCode.TRANSPARENCY_UNAVAILABLE
        }
        return WallpaperResolution(
            requested = WallpaperSourceKind.SYSTEM_TRANSPARENCY,
            activeSource = if (live) {
                WallpaperSourceKind.SYSTEM_TRANSPARENCY
            } else {
                renderedSource
            },
            renderedSource = renderedSource,
            reasonCode = reason,
            humanReason = reason.humanReason,
            fixAction = reason.fixAction,
            animating = false,
            playback = PlaybackMode.POSTER,
        )
    }

    /** requested = STATIC_IMAGE：静态图无动画是设计语义，非缺陷（S5 文案分化）。 */
    private fun resolveStaticRequested(renderedSource: WallpaperSourceKind): WallpaperResolution {
        val yielded = renderedSource != WallpaperSourceKind.STATIC_IMAGE
        val reason = if (yielded) {
            WallpaperReasonCode.YIELDED_TO_DYNAMIC
        } else {
            WallpaperReasonCode.STATIC_BY_DESIGN
        }
        return WallpaperResolution(
            requested = WallpaperSourceKind.STATIC_IMAGE,
            activeSource = renderedSource,
            renderedSource = renderedSource,
            reasonCode = reason,
            humanReason = reason.humanReason,
            fixAction = if (yielded) WallpaperFixAction.TURN_OFF_RIVAL else WallpaperFixAction.NONE,
            animating = renderedSource != WallpaperSourceKind.STATIC_IMAGE &&
                renderedSource != WallpaperSourceKind.NONE,
            playback = if (renderedSource == WallpaperSourceKind.DYNAMIC_MEDIA) {
                PlaybackMode.LIVE
            } else {
                PlaybackMode.POSTER
            },
        )
    }

    /**
     * 总控卡（P4）落地前的 requested 推导：按既有优先级取「开关已开的
     * 最高优先级源」，与 AbyssRoot 现状行为逐字一致 —— 渲染层接线
     * （P4）只换数据来源，不换语义。
     */
    fun requestedOf(
        staticEnabled: Boolean,
        inAppEnabled: Boolean,
        dynamicEnabled: Boolean,
        systemBridgeActive: Boolean = false,
    ): WallpaperSourceKind = when {
        dynamicEnabled -> WallpaperSourceKind.DYNAMIC_MEDIA
        systemBridgeActive -> WallpaperSourceKind.SYSTEM_TRANSPARENCY
        inAppEnabled -> WallpaperSourceKind.IN_APP_LIVE
        staticEnabled -> WallpaperSourceKind.STATIC_IMAGE
        else -> WallpaperSourceKind.NONE
    }
}

/** 壁纸源五分类（N-WP-008 M0 增 `SYSTEM_TRANSPARENCY`，第七轮方案 §4.2 同名口径）。 */
enum class WallpaperSourceKind {
    /** 未启用任何壁纸 / 背景。 */
    NONE,

    /** 静态图片背景（`core:appearance` 链路，静帧是设计语义）。 */
    STATIC_IMAGE,

    /** 应用内动态光斑壁纸（`feature:wallpaper` 程序化生成，30fps 漂移）。 */
    IN_APP_LIVE,

    /** 动态媒体背景（`feature:background`：GIF / 视频 / .mpkg 场景）。 */
    DYNAMIC_MEDIA,

    /**
     * N-WP-008 M0 · T0 系统壁纸透传（`core:wallpaper-bridge` 决策树产出
     * 候选，本裁决器终裁归属）：FLAG_SHOW_WALLPAPER 让 WMS 把系统壁纸
     * 窗口合成到本窗口背后，App 零帧零解码，动态壁纸实时帧天然成立。
     */
    SYSTEM_TRANSPARENCY,
}

/**
 * 裁决原因码（第七轮方案 §4.3 十码 + `IDLE` 补态）。
 *
 * 人话 ≤ 18 字（FR-023 / UI-001 预算口径）；`fixAction` 为该原因的
 * 一键修复入口（FR-013：Mono / 省电只给直达提示，不代改系统设置）。
 */
enum class WallpaperReasonCode(
    val humanReason: String,
    val fixAction: WallpaperFixAction,
) {
    /** 动态播放中（光斑漂移 / 媒体 LIVE）。 */
    OK("动态播放中", WallpaperFixAction.NONE),

    /** 未启用任何壁纸源（总控卡 NONE / 三开关全关）。 */
    IDLE("未启用壁纸", WallpaperFixAction.NONE),

    /** 动态背景开关开但未导入资产 —— 渲染层落到下家，不假装渲染。 */
    NO_ASSET("未导入壁纸", WallpaperFixAction.IMPORT_ASSET),

    /** 单色主题（Mono）下一切壁纸停用（ARC-012 D-8 零色相纪律）。 */
    GATE_MONO("单色下停用", WallpaperFixAction.OPEN_APPEARANCE),

    /** API < 31：本系统不支持动图播放（ADR-015 D-5）。 */
    GATE_API("系统不支持播放", WallpaperFixAction.OPEN_DIAGNOSTICS),

    /** 本机解码能力不足（视频 / GIF 软硬解均不可用）。 */
    GATE_DECODE("本机解不了", WallpaperFixAction.OPEN_DIAGNOSTICS),

    /** 省电模式已切静帧（POSTER，帧时钟冻结但资产在位）。 */
    GATE_POWER_SAVE("省电已静帧", WallpaperFixAction.OPEN_APPEARANCE),

    /** 退后台已切静帧（可见性闸门，回前台自动恢复）。 */
    GATE_BACKGROUND("后台已静帧", WallpaperFixAction.NONE),

    /** 用户暂停了播放（in-app 暂停开关 / 动态播放授权未开）。 */
    FROZEN_BY_USER("播放已暂停", WallpaperFixAction.RESUME_PLAYBACK),

    /** 更高优先级的动态源在位，本源让位（偏好保留，回滚零成本）。 */
    YIELDED_TO_DYNAMIC("让位动态背景", WallpaperFixAction.TURN_OFF_RIVAL),

    /** 静态图无动画 —— 设计语义，非缺陷（文案不冒充动态）。 */
    STATIC_BY_DESIGN("静态图无动画", WallpaperFixAction.NONE),

    /** N-WP-008 M0 · T0 透传生效中（系统壁纸层直接透进窗口，含动态壁纸）。 */
    TRANSPARENCY_LIVE("透传壁纸中", WallpaperFixAction.NONE),

    /** N-WP-008 M0 · 桥已开但本机型自检未过 / 桥被关 —— 落下家，如实回显。 */
    TRANSPARENCY_UNAVAILABLE("本机型不支持透传", WallpaperFixAction.OPEN_APPEARANCE),
}

/**
 * 一键修复动作（FR-013）：UI 层按码渲染入口；`OPEN_*` 只做页面直达，
 * 绝不代改系统设置 / 用户偏好。
 */
enum class WallpaperFixAction {
    /** 无需修复（正常态 / 设计语义）。 */
    NONE,

    /** 直达导入入口（动态背景未导入资产）。 */
    IMPORT_ASSET,

    /** 关闭让位源（一键切回本源，偏好回滚零成本）。 */
    TURN_OFF_RIVAL,

    /** 恢复播放（用户暂停态）。 */
    RESUME_PLAYBACK,

    /** 直达外观设置（Mono / 省电提示，不代改）。 */
    OPEN_APPEARANCE,

    /** 直达诊断中心（能力类闸门的详细解释）。 */
    OPEN_DIAGNOSTICS,
}

/** 裁决输入（纯 JVM；三源开关 + 资产在位性 + 环境快照 + 用户选择）。 */
data class WallpaperSourceInputs(
    /** 用户显式选择的源（总控卡 P4；过渡期用 [WallpaperSourceResolver.requestedOf]）。 */
    val requested: WallpaperSourceKind,
    /** 静态图背景开关（`core:appearance` 偏好）。 */
    val staticEnabled: Boolean,
    /** 应用内光斑壁纸开关（`feature:wallpaper` 偏好）。 */
    val inAppEnabled: Boolean,
    /** 动态媒体背景开关（`feature:background` 偏好）。 */
    val dynamicEnabled: Boolean,
    /** 动态媒体是否有生效资产（`spec.activeId != null`）。 */
    val dynamicHasActiveAsset: Boolean = false,
    /** 用户暂停光斑播放（帧时钟停走，偏好保留）。 */
    val inAppPausedByUser: Boolean = false,
    /** 环境快照（复用 [BackgroundEnv]，与 BackgroundPolicy 同一口径）。 */
    val env: BackgroundEnv = BackgroundEnv(),
    /**
     * N-WP-008 M0 · T0 透传候选（`core:wallpaper-bridge` 决策树产出：
     * 开关开 + 自检过 + 非 Mono + 未显式选应用内源）。默认 false ——
     * 不传即现状逐字不变（存量零回归）。
     */
    val systemBridgeActive: Boolean = false,
)

/** 裁决输出：UI 状态卡与渲染层共用的唯一结论（FR-009）。 */
data class WallpaperResolution(
    /** 用户选择的源（原样透传，供状态卡对照「想要的 vs 实际的」）。 */
    val requested: WallpaperSourceKind,
    /** 裁决后的生效源（开关开且有内容的最高优先级源）。 */
    val activeSource: WallpaperSourceKind,
    /** 渲染层实际画的源（闸门静帧不降源；无资产落到下家）。 */
    val renderedSource: WallpaperSourceKind,
    /** 原因码（人话见 [humanReason]；「不动 / 让位 / 静帧」必有码）。 */
    val reasonCode: WallpaperReasonCode,
    /** 人话原因（≤ 18 字，UI-001 预算口径）。 */
    val humanReason: String,
    /** 一键修复入口（NONE = 无需修复）。 */
    val fixAction: WallpaperFixAction,
    /** 当前是否真的在动（POSTER / 暂停 / 让位 = false，不假装播放）。 */
    val animating: Boolean,
    /** 动态媒体播放模式（LIVE / POSTER）；非动态源恒 POSTER。 */
    val playback: PlaybackMode,
)
