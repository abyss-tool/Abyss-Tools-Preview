package com.abyss.tools.core.designsystem.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * ═══════════════════════════════════════════════════════════════════
 *  单色（Mono）主题档 token 层（ARC-012，v0.11.x）
 * ═══════════════════════════════════════════════════════════════════
 *
 * 设计裁决（ARC-012 第 3 / 4 章）：
 *  - 这不是换配色，是换主题体系：零彩色（页面任意像素 R=G=B），
 *    状态只用「明度 + 形状 + 图标 + 文案」四通道表达（D-6）；
 *  - 全部 token 定义在 core:designsystem（token 定义层，ui_token_lint
 *    豁免面），业务页继续走 colorScheme 语义 role，零硬编码（ARC-006
 *    FR-002 纪律不变）；
 *  - `#555555` 实测 2.29:1，**禁止承载信息**（§4.4）—— 只画描边 /
 *    轨道 / 装饰；可读文字一律 `#FFFFFF`（≥17:1）或 `#999999`（≥5.9:1）。
 *
 * 本文件只放色值与两个排版 token；主题装配（mono 参数短路 dynamicColor、
 * 注入 Mono 玻璃色板）见 [Theme.kt]。
 */

/**
 * 单色中性阶（§4.1 基础色板 + §4.2 扩展中性阶，全部 R=G=B）。
 * 色值来源：草案给定 7 值原样保留，工程必需项（§4.2）补齐。
 */
object MonoColors {
    /** 页面背景（§4.1 mono.bg）。 */
    val Bg = Color(0xFF0F0F0F)

    /** 卡片背景（§4.1 mono.surface）。 */
    val Surface = Color(0xFF1C1C1C)

    /** 数据概览卡（§4.2，比卡片更暗，降低存在感）。 */
    val SurfaceLow = Color(0xFF161616)

    /** 主文字 / 主按钮底（§4.1 mono.on / mono.inverse）。 */
    val On = Color(0xFFFFFFFF)

    /** 次要文字（§4.1 mono.onVariant，5.98:1 on Surface，AA）。 */
    val OnVariant = Color(0xFF999999)

    /** 禁用 / 描边（§4.1 mono.disabled / mono.outline，2.29:1 —— 仅装饰层！）。 */
    val Disabled = Color(0xFF555555)

    /** 进度条轨道 / 卡片描边 / 分割线（§4.2 mono.track）。 */
    val Track = Color(0xFF2A2A2A)

    /** 按压态 / Ripple（§4.2 mono.pressed）。 */
    val Pressed = Color(0xFF242424)

    /** 骨架屏基色（§4.2 mono.skeleton）。 */
    val Skeleton = Color(0xFF202020)

    /** 底部导航未选中（§4.2 mono.navUnselected，4.81:1 on Surface，AA）。 */
    val NavUnselected = Color(0xFF888888)

    /** 对话框遮罩（§4.2 mono.scrim，黑 @ 60%）。 */
    val Scrim = Color(0x99000000)
}

/**
 * Mono 档 M3 色板（§12.1）：所有 role 一律映射到中性值，禁止残留色相 ——
 * 业务组件消费的任意 role（primaryContainer / errorContainer / tertiary …）
 * 在 Mono 档下自动收敛为黑/白/灰，业务页零改动即可去色。
 *
 * 关键映射（§4.5 现有彩色清理清单）：
 *  - primary = 白 / onPrimary = 黑：Hero 主按钮白底黑字（单屏唯一实心块，D-3）；
 *  - error = `#999999`：错误不再用色（§4.3），人话 + 描边重试承担反馈；
 *  - surfaceContainer 阶梯：Lowest=Bg → Low=SurfaceLow → Container/High=
 *    Surface → Highest=Track，明度只用于分层，不用于表意。
 */
internal val AbyssMonoColors = darkColorScheme(
    primary = MonoColors.On,
    onPrimary = MonoColors.Bg,
    primaryContainer = MonoColors.Track,
    onPrimaryContainer = MonoColors.On,
    inversePrimary = MonoColors.On,
    secondary = MonoColors.On,
    onSecondary = MonoColors.Bg,
    secondaryContainer = MonoColors.Track,
    onSecondaryContainer = MonoColors.On,
    tertiary = MonoColors.On,
    onTertiary = MonoColors.Bg,
    tertiaryContainer = MonoColors.Track,
    onTertiaryContainer = MonoColors.On,
    background = MonoColors.Bg,
    onBackground = MonoColors.On,
    surface = MonoColors.Surface,
    onSurface = MonoColors.On,
    surfaceVariant = MonoColors.Surface,
    onSurfaceVariant = MonoColors.OnVariant,
    surfaceTint = MonoColors.On,
    inverseSurface = MonoColors.On,
    inverseOnSurface = MonoColors.Bg,
    error = MonoColors.OnVariant,
    onError = MonoColors.Bg,
    errorContainer = MonoColors.Track,
    onErrorContainer = MonoColors.On,
    outline = MonoColors.Disabled,
    outlineVariant = MonoColors.Track,
    scrim = MonoColors.Scrim,
    surfaceContainerLowest = MonoColors.Bg,
    surfaceContainerLow = MonoColors.SurfaceLow,
    surfaceContainer = MonoColors.Surface,
    surfaceContainerHigh = MonoColors.Surface,
    surfaceContainerHighest = MonoColors.Track,
)

/**
 * §5 排版 token：数据卡大数字（displayNum 40/48/700）。
 * M3 Typography 无 40sp 槽位，作为主题层自定义 token 供数据概览卡消费；
 * `tnum` 等宽数字 —— `4/8 → 5/8` 时右侧数字不跳动（§5）。
 */
val AbyssDisplayNum = TextStyle(
    fontWeight = FontWeight.Bold,
    fontSize = 40.sp,
    lineHeight = 48.sp,
    fontFeatureSettings = "tnum",
)

/**
 * §5 排版 token：统计值等宽数字（tabularNum 14/20/500，tnum）。
 */
val AbyssTabularNum = TextStyle(
    fontWeight = FontWeight.Medium,
    fontSize = 14.sp,
    lineHeight = 20.sp,
    fontFeatureSettings = "tnum",
)
