package com.abyss.tools.core.designsystem.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color

/**
 * ═══════════════════════════════════════════════════════════════════
 *  霓虹夜城（Cyberpunk）主题档 token 层（ARC-014，v0.12.x）
 * ═══════════════════════════════════════════════════════════════════
 *
 * 设计裁决（ARC-014 第 3 / 4 章；M3 依演示视频逐帧拆解修订）：
 *  - 这不是换配色，是加主题档：语义 role 分工 + 70-20-10 面积纪律
 *    （七成近黑基底 + 两成中性分层 + 一成以内霓虹强调）；
 *  - **M3 · 强调色子档（D-13，视频「红青双态换装」复刻）**：三份平行
 *    role 映射 —— [CyberpunkAccent.EYE_RED] 义眼红（视频红态，默认）、
 *    [CyberpunkAccent.NEON_CYAN] 霓虹青（视频青态）、
 *    [CyberpunkAccent.FLUX_YELLOW] 荧光黄（M2 存量档）。同一套布局仅
 *    替换强调色族，与视频主题「点击区域状态整体换色」语义一致；
 *  - 页面基底改为**纯黑 `#000000`**（视频口径；M1/M2 的夜之城黑
 *    `#0A0A14` 升级 —— OLED 省电 + 视频同源观感，全部实测对比度只升
 *    不降）；卡片面板 `#14141F`、次级面板 `#1C1C2A` 不变；
 *  - 官方荒坂红 `#E8232E` 实测 4.42:1 不达信息层 4.5:1 红线，错误态
 *    统一采用提亮档 [CyberpunkColors.ErrorText] `#FF5A63`（6.89:1 on
 *    纯黑）—— 品牌正确性让位于可读性实测（ARC-012 §3.3 纪律沿用）；
 *  - [CyberpunkColors.Outline] `#2E2E44` 实测 1.38:1，**禁止承载信息**
 *    —— 只画描边 / 轨道 / 装饰。
 *
 * 全部 token 定义在 core:designsystem（token 定义层，`ui_token_lint`
 * 豁免面），业务页继续走 colorScheme 语义 role，零硬编码（ARC-006
 * FR-002 纪律不变）。本文件只放色值；主题装配（cyberpunk 参数短路
 * dynamicColor、注入 Cyber 玻璃色板、强调色子档分发）见 [Theme.kt]。
 */
object CyberpunkColors {
    /** 页面背景（视频口径纯黑；M1/M2 的 #0A0A14 已升级）。 */
    val Bg = Color(0xFF000000)

    /** 卡片背景（cp.surface）。 */
    val Surface = Color(0xFF14141F)

    /** 次级面板（§5 surfaceVariant 同值，明度只用于分层）。 */
    val SurfaceVariant = Color(0xFF1C1C2A)

    /** 主文字（19.18:1 AAA on 纯黑）。 */
    val On = Color(0xFFF2F5F7)

    /** 次要文字（6.80:1 on 纯黑；5.92:1 on Surface，AA）。 */
    val OnVariant = Color(0xFF8A93A6)

    /** 描边 / 轨道（1.38:1 —— 仅装饰层！）。 */
    val Outline = Color(0xFF2E2E44)

    /** 进度轨道 / 分割线 / outlineVariant（装饰层）。 */
    val Track = Color(0xFF22222F)

    /** 按压态 / Ripple。 */
    val Pressed = Color(0xFF1A1A28)

    /** 骨架屏基色。 */
    val Skeleton = Color(0xFF1C1C2A)

    /** 底部导航未选中（5.72:1 AA on 纯黑；4.98:1 on Surface 实底）。 */
    val NavUnselected = Color(0xFF7C8698)

    /** 错误文字 · 荒坂红提亮档（6.89:1 AA on 纯黑；原色 #E8232E 仅装饰）。 */
    val ErrorText = Color(0xFFFF5A63)

    /** 对话框遮罩（黑 @ 60%，对齐 Mono 档）。 */
    val Scrim = Color(0x99000000)
}

/**
 * ARC-014 M3 · D-13 赛博强调色子档（视频红 / 青双态换装复刻）。
 *
 * 视频演示的手机主题以「区域状态」切换整体色相：红态（默认）与青态共用
 * 同一套布局，仅替换强调色族；荧光黄档为 M1/M2 已上线的存量语义（保留
 * 为第三选择，老用户可切回）。
 *
 * 工程纪律：
 *  - **纯 Kotlin 枚举（零 Compose 状态）**：持久化字符串经 [parse]
 *    fail-closed 收敛 —— 未知 / 损坏值一律回落 [EYE_RED]（默认档），
 *    绝不猜测（与 ThemeFlags 同源纪律）；
 *  - [swatch] / [label] / [labelEn] 为设置页选择器消费的 token 属性
 *    （色值仍定义在 designsystem 本层，业务页零硬编码）；
 *  - 子档只换「强调色族」（primary / secondary / tertiary 与容器预混
 *    底），近黑基底（[CyberpunkColors.Bg] / Surface 阶梯）三档共享。
 */
enum class CyberpunkAccent(val key: String) {
    /** 义眼红（视频红态 · 默认档）：主操作红 / 系统状态青 / 周期警示黄。 */
    EYE_RED("eye_red"),

    /** 霓虹青（视频青态）：主操作青 / 次强调品红 / 周期警示黄。 */
    NEON_CYAN("neon_cyan"),

    /** 荧光黄（M2 存量档）：主操作黄 / 系统状态冷青 / 高危品红。 */
    FLUX_YELLOW("flux_yellow");

    /** 选择器色样（= 各档 primary；token 层持有，业务页经此消费）。 */
    val swatch: Color
        get() = when (this) {
            EYE_RED -> Color(0xFFFF2E3D)
            NEON_CYAN -> Color(0xFF35E0FF)
            FLUX_YELLOW -> Color(0xFFFCEE0A)
        }

    /** 选择器中文名（【中文】+ ALL-CAPS 英文副标，视频双层文案风格）。 */
    val label: String
        get() = when (this) {
            EYE_RED -> "义眼红"
            NEON_CYAN -> "霓虹青"
            FLUX_YELLOW -> "荧光黄"
        }

    /** 选择器 ALL-CAPS 英文副标（HUD 标签风格）。 */
    val labelEn: String
        get() = when (this) {
            EYE_RED -> "EYE RED"
            NEON_CYAN -> "NEON CYAN"
            FLUX_YELLOW -> "FLUX YELLOW"
        }

    companion object {
        /** 持久化解析（fail-closed）：未知 / 空 / 损坏值回落默认档 EYE_RED。 */
        fun parse(raw: String?): CyberpunkAccent =
            entries.firstOrNull { it.key == raw } ?: EYE_RED
    }
}

/**
 * 义眼红档 token 集（视频红态 · 默认）：主操作义眼红 `#FF2E3D`
 *（5.71:1 on 纯黑）+ 亮红内容色 `#FF5560`（视频「辉光核心」色，5.28:1
 * on 容器）+ 系统状态青 `#00E5FF`（13.65:1 AAA）+ 周期警示黄 `#FFD400`
 *（14.67:1 AAA）。
 */
internal object CyberpunkEyeRed {
    val Primary = Color(0xFFFF2E3D)
    val OnPrimaryContainer = Color(0xFFFF5560)
    val Secondary = Color(0xFF00E5FF)
    val Tertiary = Color(0xFFFFD400)
    val PrimaryContainer = Color(0xFF301723)
    val SecondaryContainer = Color(0xFF122D3A)
    val TertiaryContainer = Color(0xFF302B1B)
    val InversePrimary = Color(0xFF6B0F14)
}

/** 霓虹青档 token 集（视频青态）：主操作 `#35E0FF`（13.26:1 AAA）+ 次强调品红。 */
internal object CyberpunkNeonCyan {
    val Primary = Color(0xFF35E0FF)
    val Secondary = Color(0xFFFF2E9C)
    val Tertiary = Color(0xFFFFD400)
    val PrimaryContainer = Color(0xFF182C3A)
    val SecondaryContainer = Color(0xFF30172E)
    val TertiaryContainer = Color(0xFF302B1B)
    val InversePrimary = Color(0xFF005A66)
}

/** 荧光黄档 token 集（M2 存量语义，原 #FCEE0A 三色体系原样保留）。 */
internal object CyberpunkFluxYellow {
    val Primary = Color(0xFFFCEE0A)
    val Secondary = Color(0xFF00F0FF)
    val Tertiary = Color(0xFFFF2E9C)
    val PrimaryContainer = Color(0xFF302E1C)
    val SecondaryContainer = Color(0xFF122E3A)
    val TertiaryContainer = Color(0xFF30172E)
    val InversePrimary = Color(0xFF6B6200)
}

/**
 * 赛博档 M3 色板分发（ARC-014 §3.2 / M3 D-13）：业务组件消费的任意
 * role（primaryContainer / errorContainer / tertiary …）在赛博档下
 * 自动获得当前子档的霓虹语义，业务页零改动。
 *
 * 关键映射裁决（三子档共通）：
 *  - primary = 各档强调色 / onPrimary = 纯黑：Hero 主按钮强调底黑字
 *    （单屏唯一实心强调块，沿用 Mono 档 D-3 主操作唯一裁决）；
 *  - `*Container` 家族 = 对应霓虹 @ 12% 预混合到 `#14141F` 的等价实底
 *    （「1px 霓虹描边 + 低透明度同色填充」的不透明预合成形态），
 *    `on*Container` = 对应霓虹亮色（4.75:1 ~ 11.33:1，全部 AA+）——
 *    容器近黑、霓虹上文字，70-20-10 面积纪律由 role 映射结构性保证；
 *  - 义眼红档的 onPrimaryContainer 用视频亮红 `#FF5560`（提亮 5.28:1，
 *    纯 #FF2E3D on 12% 预混仅 4.49:1 差 0.01 —— 主动修正）；
 *  - surfaceContainer 阶梯：Lowest=Bg → Low=#101019 → Container=Surface
 *    → High=SurfaceVariant → Highest=Track，明度只用于分层，不用于表意。
 */
internal fun cyberpunkColorSchemeOf(accent: CyberpunkAccent): ColorScheme = when (accent) {
    CyberpunkAccent.EYE_RED -> AbyssCyberpunkRedColors
    CyberpunkAccent.NEON_CYAN -> AbyssCyberpunkCyanColors
    CyberpunkAccent.FLUX_YELLOW -> AbyssCyberpunkYellowColors
}

private fun cyberpunkScheme(
    primary: Color,
    onPrimaryContainer: Color,
    secondary: Color,
    tertiary: Color,
    primaryContainer: Color,
    secondaryContainer: Color,
    tertiaryContainer: Color,
    inversePrimary: Color,
): ColorScheme = darkColorScheme(
    primary = primary,
    onPrimary = CyberpunkColors.Bg,
    primaryContainer = primaryContainer,
    onPrimaryContainer = onPrimaryContainer,
    inversePrimary = inversePrimary,
    secondary = secondary,
    onSecondary = CyberpunkColors.Bg,
    secondaryContainer = secondaryContainer,
    onSecondaryContainer = secondary,
    tertiary = tertiary,
    onTertiary = CyberpunkColors.Bg,
    tertiaryContainer = tertiaryContainer,
    onTertiaryContainer = tertiary,
    background = CyberpunkColors.Bg,
    onBackground = CyberpunkColors.On,
    surface = CyberpunkColors.Surface,
    onSurface = CyberpunkColors.On,
    surfaceVariant = CyberpunkColors.SurfaceVariant,
    onSurfaceVariant = CyberpunkColors.OnVariant,
    surfaceTint = primary,
    inverseSurface = CyberpunkColors.On,
    inverseOnSurface = CyberpunkColors.Bg,
    error = CyberpunkColors.ErrorText,
    onError = CyberpunkColors.Bg,
    errorContainer = Color(0xFF301C1D),
    onErrorContainer = CyberpunkColors.ErrorText,
    outline = CyberpunkColors.Outline,
    outlineVariant = CyberpunkColors.Track,
    scrim = CyberpunkColors.Scrim,
    surfaceContainerLowest = CyberpunkColors.Bg,
    surfaceContainerLow = Color(0xFF101019),
    surfaceContainer = CyberpunkColors.Surface,
    surfaceContainerHigh = CyberpunkColors.SurfaceVariant,
    surfaceContainerHighest = CyberpunkColors.Track,
)

/** 义眼红档（视频红态 · 默认）：实测 on 纯黑 —— 红 5.71 / 青 13.65 / 黄 14.67 / 提亮红 6.89（全 AA+）。 */
internal val AbyssCyberpunkRedColors = cyberpunkScheme(
    primary = CyberpunkEyeRed.Primary,
    onPrimaryContainer = CyberpunkEyeRed.OnPrimaryContainer,
    secondary = CyberpunkEyeRed.Secondary,
    tertiary = CyberpunkEyeRed.Tertiary,
    primaryContainer = CyberpunkEyeRed.PrimaryContainer,
    secondaryContainer = CyberpunkEyeRed.SecondaryContainer,
    tertiaryContainer = CyberpunkEyeRed.TertiaryContainer,
    inversePrimary = CyberpunkEyeRed.InversePrimary,
)

/** 霓虹青档（视频青态）：实测 on 纯黑 —— 青 13.26 / 品红 6.12 / 黄 14.67（全 AA+）。 */
internal val AbyssCyberpunkCyanColors = cyberpunkScheme(
    primary = CyberpunkNeonCyan.Primary,
    onPrimaryContainer = CyberpunkNeonCyan.Primary,
    secondary = CyberpunkNeonCyan.Secondary,
    tertiary = CyberpunkNeonCyan.Tertiary,
    primaryContainer = CyberpunkNeonCyan.PrimaryContainer,
    secondaryContainer = CyberpunkNeonCyan.SecondaryContainer,
    tertiaryContainer = CyberpunkNeonCyan.TertiaryContainer,
    inversePrimary = CyberpunkNeonCyan.InversePrimary,
)

/** 荧光黄档（M2 存量）：实测 on 纯黑 —— 黄 17.37 / 冷青 14.91 / 品红 6.12（全 AA+）。 */
internal val AbyssCyberpunkYellowColors = cyberpunkScheme(
    primary = CyberpunkFluxYellow.Primary,
    onPrimaryContainer = CyberpunkFluxYellow.Primary,
    secondary = CyberpunkFluxYellow.Secondary,
    tertiary = CyberpunkFluxYellow.Tertiary,
    primaryContainer = CyberpunkFluxYellow.PrimaryContainer,
    secondaryContainer = CyberpunkFluxYellow.SecondaryContainer,
    tertiaryContainer = CyberpunkFluxYellow.TertiaryContainer,
    inversePrimary = CyberpunkFluxYellow.InversePrimary,
)
