package com.abyss.tools.core.designsystem.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * ═══════════════════════════════════════════════════════════════════
 *  语义间距 / 尺寸 / 容器 role token 层（N-UI-002，FR-002）
 * ═══════════════════════════════════════════════════════════════════
 *
 * 设计裁决（N-UI-002 §4.3 形状与栅格 / D-01）：
 *  - 只收敛 token，不换主题体系：全部常量与 [Theme] 三档判定正交，
 *    深浅色 / 动态取色 / Mono 三档共用同一组间距与尺寸；
 *  - 业务页禁止再手写间距字面量梯度 —— 页面左右边距 20dp、卡片内边距
 *    16dp、区块间距 24dp（基线 8dp + 隔断 16dp）、组内行距 8~12dp；
 *  - 既有 `dp` 值按 PR-2 ~ PR-5 批次迁移，本文件只增不改。
 */

/**
 * 语义间距阶梯（§4.3）：4 / 8 / 12 / 16 / 20 / 24 / 32 七级。
 *
 * 命名规则与数字阶梯一一对应（XS=4 … XXXL=32），另含三个高频复合位：
 * [Screen]（页面左右边距 20dp）、[Card]（卡片内边距 16dp）、
 * [Section]（区块间距 24dp = 8dp 基线 + 16dp 隔断）。
 */
object AbyssSpacing {
    /** 4dp：图标内距 / 紧凑行距。 */
    val XS: Dp = 4.dp

    /** 8dp：栅格基线（组内行距下限 / 组件内距）。 */
    val S: Dp = 8.dp

    /** 12dp：组内行距上限 / 图标与文字间距。 */
    val M: Dp = 12.dp

    /** 16dp：卡片内边距（§4.3）。 */
    val L: Dp = 16.dp

    /** 20dp：页面左右边距（§4.3）。 */
    val XL: Dp = 20.dp

    /** 24dp：区块间距（基线 8dp + 隔断 16dp，§4.3）。 */
    val XXL: Dp = 24.dp

    /** 32dp：大区块 / 三态占位内距。 */
    val XXXL: Dp = 32.dp

    /** 页面左右边距（§4.3：20dp）—— 业务页 `padding(horizontal = AbyssSpacing.Screen)`。 */
    val Screen: Dp = XL

    /** 卡片内边距（§4.3：16dp）—— [com.abyss.tools.core.designsystem.component.AbyssCard] 默认消费。 */
    val Card: Dp = L

    /** 区块间距（§4.3：24dp）—— LazyColumn 区块间隔 / Column 分区间距。 */
    val Section: Dp = XXL
}

/**
 * 语义尺寸阶梯（§4.3 触控 / ARC-005 底栏 / ARC-012 Mono 底栏）。
 */
object AbyssDimens {
    /** 可点元素最小触控目标（§4.3：≥ 48dp × 48dp）。 */
    val MinTouchTarget: Dp = 48.dp

    /** 玻璃底栏高度（ARC-005 / FEAT-033：76dp + 安全区）。 */
    val GlassBottomBarHeight: Dp = 76.dp

    /** Mono 实底底栏高度（ARC-012：64dp + 顶部 2dp 白色指示条）。 */
    val MonoBottomBarHeight: Dp = 64.dp

    /** Mono 底栏顶部指示条高度（ARC-012：2dp）。 */
    val MonoBottomBarIndicatorHeight: Dp = 2.dp

    /** 赛博实底底栏高度（ARC-014：64dp + 顶部 2dp 荧光黄指示条，与 Mono 同高）。 */
    val CyberpunkBottomBarHeight: Dp = 64.dp

    /** 赛博底栏顶部指示条高度（ARC-014：2dp）。 */
    val CyberpunkBottomBarIndicatorHeight: Dp = 2.dp
}

/**
 * ARC-014 M2 · 赛博档质感深化 token 层（HUD 装饰 / glitch 换档转场）。
 *
 * 全部常量只供本档消费（[com.abyss.tools.core.designsystem.component.CyberpunkHudOverlay] /
 * [com.abyss.tools.core.designsystem.component.CyberpunkGlitchHost]），与
 * 明暗 / 动态取色 / Mono 三档判定正交，业务页零感知。
 */
object CyberpunkDecor {
    /** HUD 扫描线间距（§6.2：每 4dp 一条 1dp 横线，CRT 静态纹理）。 */
    val ScanlineSpacing: Dp = 4.dp

    /** HUD 扫描线粗细（1dp）。 */
    val ScanlineHeight: Dp = 1.dp

    /** HUD 扫描线透明度（§6.2 红线：≤ 0.06 —— 装饰层禁止承载信息）。 */
    const val ScanlineAlpha: Float = 0.05f

    /** 四角 L 角标臂长（义眼 HUD 瞄准框语义，装饰层）。 */
    val HudBracketArm: Dp = 18.dp

    /** 四角 L 角标描边粗细。 */
    val HudBracketStroke: Dp = 1.5.dp

    /** 四角 L 角标与屏幕边缘内缩（避开状态栏图标与底栏安全区）。 */
    val HudBracketInset: Dp = 12.dp

    /** 四角 L 角标透明度（冷青 13.98:1 on Bg，仅装饰）。 */
    const val HudBracketAlpha: Float = 0.85f

    /** 换档 glitch 转场时长（§6.3：约 250ms 一次性切片位移 + 通道分离）。 */
    const val GlitchDurationMs: Int = 250

    /** glitch 切片最大水平位移振幅（绘制期正弦抖动上限，非布局位移）。 */
    val GlitchSliceMaxShift: Dp = 14.dp

    /** glitch 切片条带基色透明度（乘进度包络，峰值不超此值）。 */
    const val GlitchSliceAlpha: Float = 0.16f

    // ── M3（v0.12.20）· HUD 密度深化 token（ARC-014 D-14，视频条码装饰复刻）──

    /** 顶部条码装饰条厚度（视频口径 ~3dp 等比换算；全宽、装饰层禁承载信息）。 */
    val BarcodeStripHeight: Dp = 3.dp

    /** 条码亮段透明度（primary 消费 —— 强调色子档跟随；装饰可见但不抢信息）。 */
    const val BarcodeBrightAlpha: Float = 0.22f

    /** 条码暗段透明度（Track 装饰层 —— 明暗交替制造「条码」节律）。 */
    const val BarcodeDimAlpha: Float = 0.10f

    /** 右缘刻度线间距（视频右缘竖排刻度线复刻；装饰层）。 */
    val EdgeTickSpacing: Dp = 24.dp

    /** 右缘刻度线长度（横向 6dp 短线）。 */
    val EdgeTickLength: Dp = 6.dp

    /** 右缘刻度线粗细。 */
    val EdgeTickStroke: Dp = 1.dp

    /** 右缘刻度线透明度（primary 消费，子档跟随）。 */
    const val EdgeTickAlpha: Float = 0.18f

    /** 卡面霓虹描边透明度（D-14：赛博档卡面 1dp primary 描边，强调色子档跟随）。 */
    const val CardAccentStrokeAlpha: Float = 0.45f

    /** 卡面霓虹描边粗细（视频双层描边的外层口径，内层由 surface 明度差承担）。 */
    val CardAccentStrokeWidth: Dp = 1.dp

    /** 底栏选中指示条辉光透明度（视频霓虹辉光复刻；同色低透明度纵向渐隐）。 */
    const val IndicatorGlowAlpha: Float = 0.35f
}

/**
 * 间距 / 尺寸注入通道（N-UI-002 §7.1：`object` 常量 + `CompositionLocal`）。
 *
 * static（而非 compositionOf）：token 是纯常量，永不随主题档切换 ——
 * 读值不参与重组，与 `LocalMonoTheme`（动态注入）语义互补。业务页经
 * `LocalAbyssSpacing.current` / `LocalAbyssDimens.current` 消费，
 * 迁移既有 `dp` 字面量时只替换取值来源，不动布局结构。
 */
val LocalAbyssSpacing = staticCompositionLocalOf { AbyssSpacing }
val LocalAbyssDimens = staticCompositionLocalOf { AbyssDimens }

/**
 * 容器 / 内容 role 解析层（N-UI-002 FR-002 / §4.1 颜色）。
 *
 * 只返回 `MaterialTheme.colorScheme.*`（§7.1 约束）—— Mono 档自动中性：
 * `AbyssTheme` 在 mono=true 时已把整张色板换成 [AbyssMonoColors]（全中性
 * role），本层零分支即得零色相投影（§4.1 三档自动投影的机制本身）。
 *
 * 业务页取色一律经本层或 `MaterialTheme.colorScheme`，禁止 `Color(0x…)`
 * 字面量（ui_token_lint T1）；调用侧显式 `color =` 纪律不变（N-UI-001 D-03）。
 */
object AbyssSurfaceRoles {
    /** 页面底（§4.1：background）。 */
    @Composable
    fun screen(): Color = MaterialTheme.colorScheme.background

    /** 卡片底 · 低档（§4.1：surfaceContainerLow）。 */
    @Composable
    fun cardLow(): Color = MaterialTheme.colorScheme.surfaceContainerLow

    /** 卡片底 · 中档（§4.1：surfaceContainer）。 */
    @Composable
    fun cardMedium(): Color = MaterialTheme.colorScheme.surfaceContainer

    /** 卡片底 · 高档（§4.1：surfaceContainerHigh）。 */
    @Composable
    fun cardHigh(): Color = MaterialTheme.colorScheme.surfaceContainerHigh

    /** 卡片底 · 最高档（§4.1：surfaceContainerHighest）。 */
    @Composable
    fun cardHighest(): Color = MaterialTheme.colorScheme.surfaceContainerHighest

    /** 主文字（§4.1：onSurface —— 信息承载一律显式取此值）。 */
    @Composable
    fun textPrimary(): Color = MaterialTheme.colorScheme.onSurface

    /** 次文字（§4.1：onSurfaceVariant）。 */
    @Composable
    fun textSecondary(): Color = MaterialTheme.colorScheme.onSurfaceVariant
}
