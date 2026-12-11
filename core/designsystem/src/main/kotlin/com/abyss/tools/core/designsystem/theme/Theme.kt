package com.abyss.tools.core.designsystem.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.abyss.tools.core.designsystem.R
import com.abyss.tools.core.designsystem.component.rememberReducedMotion
import com.abyss.tools.core.designsystem.glass.AbyssGlassPalette
import com.abyss.tools.core.designsystem.glass.LocalAbyssGlassPalette
import com.abyss.tools.core.designsystem.glass.derivedGlassPalette

/**
 * 深渊色板 —— 近黑蓝底 + 冷冽青蓝主色（「深渊之光」隐喻）。
 *
 * v0.9.6：
 *  - 新增 `darkTheme: Boolean?` 参数（null = 跟随系统），支持外观三态；
 *  - 注入 [LocalAbyssGlassPalette]：浅色传 Light 白色液态玻璃色板、
 *    深色传 Dark 深渊色板，修 v0.9.5 白天模式底栏硬编码近黑 Bug。
 */

private val AbyssDarkColors = darkColorScheme(
    primary = Color(0xFF7EC8FF),
    onPrimary = Color(0xFF00293D),
    primaryContainer = Color(0xFF0E425F),
    onPrimaryContainer = Color(0xFFCBE5FF),
    secondary = Color(0xFF4FD8EB),
    onSecondary = Color(0xFF00323A),
    secondaryContainer = Color(0xFF0F454F),
    onSecondaryContainer = Color(0xFFB4EBF7),
    tertiary = Color(0xFFB9A6FF),
    onTertiary = Color(0xFF221040),
    tertiaryContainer = Color(0xFF392968),
    onTertiaryContainer = Color(0xFFDCC7FF),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF0A0E13),
    onBackground = Color(0xFFDCE3EA),
    surface = Color(0xFF0F141B),
    onSurface = Color(0xFFDCE3EA),
    surfaceContainerLowest = Color(0xFF090D12),
    surfaceContainerLow = Color(0xFF12171E),
    surfaceContainer = Color(0xFF161C24),
    surfaceContainerHigh = Color(0xFF1C242E),
    surfaceContainerHighest = Color(0xFF27303C),
    surfaceVariant = Color(0xFF1A222D),
    onSurfaceVariant = Color(0xFFB3C0CF),
    outline = Color(0xFF5A6B7D),
    outlineVariant = Color(0xFF2C3743),
    inverseSurface = Color(0xFFDCE3EA),
    inverseOnSurface = Color(0xFF12161C),
    inversePrimary = Color(0xFF1E5F86),
)

private val AbyssLightColors = lightColorScheme(
    primary = Color(0xFF1E5F86),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFCBE5FF),
    onPrimaryContainer = Color(0xFF001E2E),
    secondary = Color(0xFF0F6B7A),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFB4EBF7),
    onSecondaryContainer = Color(0xFF002027),
    tertiary = Color(0xFF5A43A5),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFDCC7FF),
    onTertiaryContainer = Color(0xFF17005E),
    error = Color(0xFF93000A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    background = Color(0xFFF7FAFE),
    onBackground = Color(0xFF101418),
    surface = Color(0xFFFDFCFF),
    onSurface = Color(0xFF101418),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF0F5FA),
    surfaceContainer = Color(0xFFEAF0F6),
    surfaceContainerHigh = Color(0xFFE4EBF2),
    surfaceContainerHighest = Color(0xFFDEE6EE),
    surfaceVariant = Color(0xFFDEE8F1),
    onSurfaceVariant = Color(0xFF41484F),
    outline = Color(0xFF717881),
    outlineVariant = Color(0xFFC1C7CF),
)

private val AbyssTypography = Typography(
    displayLarge = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 57.sp,
        lineHeight = 64.sp,
        letterSpacing = (-0.25).sp,
    ),
    displayMedium = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 45.sp,
        lineHeight = 52.sp,
    ),
    displaySmall = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 36.sp,
        lineHeight = 44.sp,
    ),
    headlineLarge = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 32.sp,
        lineHeight = 40.sp,
    ),
    headlineMedium = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 28.sp,
        lineHeight = 36.sp,
    ),
    headlineSmall = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 24.sp,
        lineHeight = 32.sp,
    ),
    titleLarge = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 22.sp,
        lineHeight = 28.sp,
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 16.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.15.sp,
    ),
    titleSmall = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.1.sp,
    ),
    bodyLarge = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.5.sp,
    ),
    bodyMedium = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.25.sp,
    ),
    bodySmall = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.4.sp,
    ),
    labelLarge = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.1.sp,
    ),
    labelMedium = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.5.sp,
    ),
    labelSmall = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.5.sp,
    ),
)

/**
 * 十级形状阶梯（M3 Expressive，U1，方案 §4.3）：
 *  - `large 20 → 16`：与信息密集组件的 12dp 卡面拉开 optical roundness 层级；
 *  - 新增 `largeIncreased 20`（中等强调、40dp 胶囊按钮）；
 *  - 新增 `extraLargeIncreased 32`（hero 容器）与 `extraExtraLarge 48`
 *    （极少数 hero 时刻）；
 *  - `full` 为 Shapes 只读属性（默认 CircleShape，非构造参数）—— 按钮 /
 *    chip / 徽章 / Applied 态徽章直接消费 `shapes.full` token（D-2 四通道
 *    之一），不在此重复设置。
 *  嵌套遵守 optical roundness（外半径 − padding ≈ 内半径）；信息密集组件
 * （诊断表 / 终端输出）不得用 28dp 以上圆角（D-3 分层裁决）。
 */
private val AbyssShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    largeIncreased = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
    extraLargeIncreased = RoundedCornerShape(32.dp),
    extraExtraLarge = RoundedCornerShape(48.dp),
)

/**
 * ARC-014 M2 · 赛博档拉丁字体：Rajdhani 静态三字重拉丁子集（SIL OFL 1.1，
 * res/font，~60KB/字重；子集覆盖 Basic Latin / Latin-1 / Latin Ext-A /
 * 常用标点与箭头，授权与来源见 docs/THIRD_PARTY_NOTICES.md）。
 *
 * 只换拉丁与数字的字形（赛博朋克 2077 界面字体），中文与 emoji 走系统
 * 回退（Noto Sans SC）—— 字体回退由平台字体协商自动完成，业务页零
 * 改动。字重映射：400=Regular / 500~600=SemiBold（最近可用档收敛）/
 * 700=Bold。
 */
val Rajdhani = FontFamily(
    Font(R.font.rajdhani_regular, FontWeight.Normal),
    Font(R.font.rajdhani_semibold, FontWeight.SemiBold),
    Font(R.font.rajdhani_bold, FontWeight.Bold),
)

/**
 * ARC-014 M2 · 赛博档切角形状阶梯（义眼 HUD 45° 切角族）：整档替换
 * [MaterialTheme.shapes] —— 卡片 / 按钮 / 芯片 / 对话框自动获得 HUD
 * 几何，业务页零改动；「真圆」语义组件（`shapes.full` 开关滑轨等）
 * 不受影响（full 是 Shapes 只读属性，恒为 CircleShape）。切角尺寸
 * 刻意小于既有圆角阶梯（M1 值的 1/2 档），信息密集组件不放大，
 * 触控目标与布局尺寸零变化（切角只裁四角几何）。
 */
private val CyberpunkShapes = Shapes(
    extraSmall = CutCornerShape(2.dp),
    small = CutCornerShape(4.dp),
    medium = CutCornerShape(6.dp),
    large = CutCornerShape(8.dp),
    largeIncreased = CutCornerShape(10.dp),
    extraLarge = CutCornerShape(12.dp),
    extraLargeIncreased = CutCornerShape(14.dp),
    extraExtraLarge = CutCornerShape(20.dp),
)

/**
 * ARC-014 M2 · 赛博档排版映射：整张 [AbyssTypography] 换装 [Rajdhani] ——
 * 拉丁与数字自动 HUD 化，中文回落系统字体不变；label 族字距 +0.4sp
 * 制造 HUD 标签的疏排感。业务页照常消费 `MaterialTheme.typography`，
 * 零改动（theme 层换装，非逐页适配）。
 */
private val AbyssCyberpunkTypography = AbyssTypography.withCyberTypeface(Rajdhani)

/**
 * label 族字距平移（+0.4sp HUD 疏排，D-10）：经 `.value` 取值相加后用
 * `.sp` 工厂重建 —— 基准 letterSpacing 全部为 sp 单位（[AbyssTypography]
 * 15 槽位逐一手写），不依赖 `TextUnit.plus` 扩展操作符（避免隐式 import
 * 契约，跨 Compose 版本零漂移）。
 */
private fun TextUnit.plusSp(delta: Float): TextUnit = (value + delta).sp

private fun Typography.withCyberTypeface(ff: FontFamily): Typography = copy(
    displayLarge = displayLarge.copy(fontFamily = ff),
    displayMedium = displayMedium.copy(fontFamily = ff),
    displaySmall = displaySmall.copy(fontFamily = ff),
    headlineLarge = headlineLarge.copy(fontFamily = ff),
    headlineMedium = headlineMedium.copy(fontFamily = ff),
    headlineSmall = headlineSmall.copy(fontFamily = ff),
    titleLarge = titleLarge.copy(fontFamily = ff),
    titleMedium = titleMedium.copy(fontFamily = ff),
    titleSmall = titleSmall.copy(fontFamily = ff),
    bodyLarge = bodyLarge.copy(fontFamily = ff),
    bodyMedium = bodyMedium.copy(fontFamily = ff),
    bodySmall = bodySmall.copy(fontFamily = ff),
    labelLarge = labelLarge.copy(fontFamily = ff, letterSpacing = labelLarge.letterSpacing.plusSp(0.4f)),
    labelMedium = labelMedium.copy(fontFamily = ff, letterSpacing = labelMedium.letterSpacing.plusSp(0.4f)),
    labelSmall = labelSmall.copy(fontFamily = ff, letterSpacing = labelSmall.letterSpacing.plusSp(0.4f)),
)

/**
 * ARC-012 D-8：单色（Mono）主题档开关的 CompositionLocal —— 由
 * [AbyssTheme] 注入，组件层（玻璃底栏 / ChipTone / 骨架屏）据此切换
 * 中性映射，业务页零感知。动态（compositionOf）而非 static：设置页
 * 切换开关时整棵树即时重组，不残留旧档色彩。
 */
val LocalMonoTheme = compositionLocalOf { false }

/**
 * ARC-014 D-3：赛博朋克主题档开关的 CompositionLocal —— 与 [LocalMonoTheme]
 * 同构，由 [AbyssTheme] 注入，组件层（玻璃底栏实底分支等框架级组件）据此
 * 切换，业务页零感知。动态（compositionOf）：设置页切换开关时整棵树
 * 即时重组，不残留旧档色彩。互斥裁决（ThemeFlags，写入侧单点）保证
 * mono / cyberpunk 至多一档开启；本档与业务组件消费仅凭此 Local 驱动，
 * 色彩仍一律走 colorScheme 语义 role（ARC-006 FR-002 纪律不变）。
 */
val LocalCyberpunkTheme = compositionLocalOf { false }

/**
 * ARC-014 M3 · D-13：赛博强调色子档的 CompositionLocal —— 义眼红 /
 * 霓虹青 / 荧光黄三选（视频「红青双态换装」复刻）。动态注入：设置页
 * 切换子档时整树即时换色；[CyberpunkGlitchHost] 据此在子档翻转时播放
 * 换态 glitch 转场（视频红→青切换同款）。仅赛博档内生效（档外恒
 * EYE_RED 缺省，无消费面）。色彩消费仍一律走 colorScheme 语义 role
 * —— 子档只换 role 映射，组件层零分支。
 */
val LocalCyberpunkAccent = compositionLocalOf { CyberpunkAccent.EYE_RED }

/**
 * 深渊主题（v0.9.6：注入玻璃色板 + 支持外观三态；U1：动效 token 主题化）。
 *
 * @param darkTheme 深浅色：`true`=深色、`false`=浅色、`null`=跟随系统。
 * @param dynamicColor Android 12+ 且用户开启「跟随壁纸取色」时启用 Material You；
 *   玻璃色板同时按动态色派生，保持玻璃质感不丢失主题主色。
 * @param mono ARC-012 D-8：单色主题档（默认关闭，设置页「外观」分区可切）。
 *   开启时 `dynamicColor` 强制失效（零色相优先于壁纸种子色），M3 色板换
 *   [AbyssMonoColors]（全中性 role），玻璃注入 Mono 色板（无 blur / lens，
 *   §4.5）；关闭即回到现有 M3E 玻璃主题 —— 回滚路径即开关本身。
 * @param cyberpunk ARC-014 D-3：赛博朋克主题档（默认关闭，设置页「外观」
 *   分区可切，与 mono 互斥 —— 写入侧经 ThemeFlags「后开者胜」单点裁决，
 *   读取侧由下方 when{} 分支顺序 mono 优先构成防御性兜底）。开启时
 *   `dynamicColor` 强制失效（主题语义优先于壁纸种子色），M3 色板换
 *   [cyberpunkColorSchemeOf]（义眼红 / 霓虹青 / 荧光黄三子档，容器近黑
 *   实底），玻璃注入 Cyber 色板；不强制灰度（裁决三：外观背景用户偏好
 *   原样生效，与 Mono 档 ADR-013-C 对照）；关闭即回到现有主题 ——
 *   回滚路径即开关本身。
 * @param cyberpunkAccent ARC-014 M3 D-13：赛博强调色子档（默认
 *   [CyberpunkAccent.EYE_RED] 义眼红 —— 演示视频红态口径）。仅
 *   `cyberpunk = true` 时生效；未知 / 损坏持久化值经
 *   [CyberpunkAccent.parse] fail-closed 回落义眼红档。
 *
 * U1（M3 Expressive 改版 §4.4/§4.5）：动效从自写 tween/spring 收敛到
 * `MaterialTheme.motionScheme`（material3 1.5.0 稳定 API）—— 业务组件经
 * `MaterialTheme.motionScheme.fastSpatialSpec()` 等六个 spec 消费，物理
 * 弹簧参数（spatial 过冲 / effects 不过冲）由主题统一供给。
 * `rememberReducedMotion()` 升级为总闸：命中时降级 `MotionScheme.standard()`
 * （直切语义不变），fail-open 策略沿用（动效检测自身绝不能成为新故障源）。
 */
@Composable
fun AbyssTheme(
    darkTheme: Boolean? = null,
    dynamicColor: Boolean = false,
    mono: Boolean = false,
    cyberpunk: Boolean = false,
    cyberpunkAccent: CyberpunkAccent = CyberpunkAccent.EYE_RED,
    content: @Composable () -> Unit,
) {
    val isDark = darkTheme ?: isSystemInDarkTheme()
    // ARC-012 D-8 / ARC-014 D-2：主题档短路动态取色 —— Android 12+ 也不取
    // 壁纸色，「主题语义优先于壁纸种子色」；关闭两档时动态取色行为与现状
    // 逐字一致。mono 分支顺序在 cyberpunk 之前：互斥裁决已在写入侧保证至多
    // 一档开启，此顺序仅为持久化层被外部写入坏值时的确定性兜底。
    val effectiveDynamic = dynamicColor && !mono && !cyberpunk
    val colorScheme = when {
        mono -> AbyssMonoColors
        cyberpunk -> cyberpunkColorSchemeOf(cyberpunkAccent)
        effectiveDynamic && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        else -> if (isDark) AbyssDarkColors else AbyssLightColors
    }
    // 玻璃色板：Mono 档注入中性实底色板（§4.5：无 blur / 无 lens）；
    // 赛博档注入近黑实底 + 霓虹 rim 色板（ARC-014 §7：底栏另有实底绘制，
    // 本色板保底注入）；动态取色档用派生色板；其余固定明暗档色板
    val glassPalette = when {
        mono -> AbyssGlassPalette.Mono
        cyberpunk -> AbyssGlassPalette.Cyberpunk
        effectiveDynamic && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> derivedGlassPalette(isDark)
        else -> if (isDark) AbyssGlassPalette.Dark else AbyssGlassPalette.Light
    }
    // 动效方案（U1）：物理弹簧体系取代 duration/easing；reduced motion 总闸
    val motionScheme = if (rememberReducedMotion()) {
        MotionScheme.standard()
    } else {
        MotionScheme.expressive()
    }
    CompositionLocalProvider(
        LocalMonoTheme provides mono,
        LocalCyberpunkTheme provides cyberpunk,
        // ARC-014 M3 D-13：子档注入（档外恒 EYE_RED 缺省，无消费面）；
        // 动态注入 → 切换子档即整树换色 + glitch 宿主可感知翻转。
        LocalCyberpunkAccent provides if (cyberpunk) cyberpunkAccent else CyberpunkAccent.EYE_RED,
        LocalAbyssGlassPalette provides glassPalette,
        // N-UI-002 FR-002：语义间距 / 尺寸 token 注入（static —— 纯常量，
        // 不随三档切换，业务页经 LocalAbyssSpacing / LocalAbyssDimens 消费，
        // 替代散落的 dp 字面量梯度）；三档判定式与下方 LocalContentColor
        // 语义零改动。
        LocalAbyssSpacing provides AbyssSpacing,
        LocalAbyssDimens provides AbyssDimens,
        // N-UI-001 D-03：信息文字底色兼底 —— material3 的 LocalContentColor
        // 缺省是纯黑，深色 / Mono 档页面底色近黑时，未显式取色的 Text/Icon
        // 会黑底黑字近乎不可见（截图缺陷根因）。主题层统一提供 onSurface，
        // 与各页显式取色双保险；业务组件显式 color 的优先级不变。
        LocalContentColor provides colorScheme.onSurface,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            motionScheme = motionScheme,
            // ARC-014 M2：赛博档整档注入切角形状阶梯 + Rajdhani 排版 ——
            // 开关切换即整树换装（动态 CompositionLocal 驱动重组），关闭
            // 瞬间回到 M3 圆角 + 默认字体，零残留（回滚路径即开关本身）。
            typography = if (cyberpunk) AbyssCyberpunkTypography else AbyssTypography,
            shapes = if (cyberpunk) CyberpunkShapes else AbyssShapes,
            content = content,
        )
    }
}

/**
 * N-WP-004 · 背景平面激活时的容器半透明化（「不透明的地方太多」修复）。
 *
 * 只调整**容器填充**角色（surface 家族 / surfaceVariant / secondary·
 * tertiaryContainer / surfaceContainer 五档），文字（on*）与主色 /
 * 反色角色零改动。N-WP-005 把默认 alpha 从 0.78 收到 **0.55**：旧值
 * 透出率仅 22%，叠加蒙层后与实底几乎不可区分（用户五轮反馈「不透明
 * 的地方太多」仍复现）；0.55 下壁纸透出 45%，文字对比度由容器底色 +
 * 蒙层（可调，默认 0.1）双保险，壁纸语义优先。无背景平面时不调用
 * （视觉零变化）。这是 U2③「内容容器必须透明」层级语义的推广：
 * 容器从「不透明实底」降为「玻璃式半透」，壁纸从卡片下透出。
 */
fun ColorScheme.translucentBackdropSurfaces(alpha: Float = 0.55f): ColorScheme = copy(
    surface = surface.copy(alpha = alpha),
    surfaceVariant = surfaceVariant.copy(alpha = alpha),
    surfaceContainer = surfaceContainer.copy(alpha = alpha),
    surfaceContainerLow = surfaceContainerLow.copy(alpha = alpha),
    surfaceContainerLowest = surfaceContainerLowest.copy(alpha = alpha),
    surfaceContainerHigh = surfaceContainerHigh.copy(alpha = alpha),
    surfaceContainerHighest = surfaceContainerHighest.copy(alpha = alpha),
    secondaryContainer = secondaryContainer.copy(alpha = alpha),
    tertiaryContainer = tertiaryContainer.copy(alpha = alpha),
)
