package com.abyss.tools.core.designsystem.glass

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.abyss.tools.core.common.AbyssEdgeTint
import com.abyss.tools.core.common.AbyssIndicatorStyle
import com.abyss.tools.core.designsystem.theme.AbyssDimens
import com.abyss.tools.core.designsystem.theme.CyberpunkColors
import com.abyss.tools.core.designsystem.theme.CyberpunkDecor
import com.abyss.tools.core.designsystem.theme.LocalMonoTheme
import com.abyss.tools.core.designsystem.theme.MonoColors
import com.abyss.tools.core.designsystem.theme.LocalCyberpunkTheme
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 主界面底部导航 —— 悬浮椭圆胶囊玻璃栏 + 会滑动的液滴小椭圆选中指示器。
 *
 * v0.9.6：移除 BarTint/BarStyle/DropletStyle 文件级硬编码常量，改为
 * 在 Composable 体内从 [LocalAbyssGlassPalette] 读取当前明暗档色板 ——
 * 修 v0.9.5 白天模式硬编码近黑 0xD90A0E13 的 Bug。整栏 blur 从 26dp 收敛
 * 到 14dp，浅色模式白膜已足够塑形，过度模糊会让底色透不出来发灰。
 *
 * N-UI-003（图标偏上 / 图标重复根治）：
 *  - R02 单一几何基准：[navGlyphBaseline] —— 以 [BarBodyHeight] 为唯一
 *    测量高度；液滴路径（② / 4c）图标几何中心 = 槽位几何中心（= 底栏
 *    几何中心），删除旧 `-8dp` 跨高度 offset 补偿；放大对整列统一缩放
 *    并固定 [TransformOrigin.Center]（缩放后几何中心不漂移）。
 *  - R03 单一图标源（裁决 D4）：[NavGlyphSource] 由 magnify 与
 *    indicatorStyle 一次性裁决当前唯一图标提供方 —— 任意开关组合下
 *    同一 tab 只有一个可见图标，杜绝「透镜折射 + 4c 副本」重影。
 *  - R05 拖动上抛已随 N-ANIM-003 换页动效整体下线（2026-12-11 用户指令
 *    「删掉换页动效」）：NavDragState / onDragStateChange 接线删除，
 *    拖动反馈只剩液滴自身的位移动画（本文件内闭环）。
 */
data class AbyssNavItem(
    val icon: ImageVector,
    val label: String,
    val badge: String? = null,
)

/**
 * R03 裁决 D4「单一图标源」：当前唯一可见图标的提供方。
 *
 *  - [LENS]：`magnify = false && FROSTED`（默认档）—— 选中图标由 ② 的
 *    `layerBackdrop` 经液滴透镜折射提供（既有路径，字形改为居中绘制）；
 *  - [SINGLE_FRONT]：`magnify = true || CLEAR` —— 图标由液滴 4c 唯一
 *    前景层提供；② 不再登记字形副本（透镜改采真实背景），③ 选中项
 *    alpha 恒 0 —— 三层绝不重复绘制同一字形。
 */
private enum class NavGlyphSource { LENS, SINGLE_FRONT }

/** R03：一次性裁决当前唯一图标提供方（设置项字段与存储值零改动）。 */
private fun resolveGlyphSource(
    magnify: Boolean,
    style: AbyssIndicatorStyle,
): NavGlyphSource = when {
    magnify || style == AbyssIndicatorStyle.CLEAR -> NavGlyphSource.SINGLE_FRONT
    else -> NavGlyphSource.LENS
}

/** 玻璃底栏基准高度（N-UI-002 FR-002：语义尺寸 token 化，值不变）。 */
val AbyssBottomBarHeight = AbyssDimens.GlassBottomBarHeight

/** ARC-012 §7.5：Mono 档底栏高度（64dp + 安全区由调用方注入，N-UI-002 token 化，值不变）。 */
private val MonoBarHeight = AbyssDimens.MonoBottomBarHeight

/** ARC-014 §7：赛博档底栏高度（与 Mono 同高，N-UI-002 token 化）。 */
private val CyberpunkBarHeight = AbyssDimens.CyberpunkBottomBarHeight

private val BarBodyHeight = 72.dp
private val DropletHeight = 56.dp
private val BarHorizontalPadding = 12.dp
private val SlotSpacing = 4.dp

/**
 * R02 单一垂直基准：② / ③ 图标行共用的垂直 padding（Base 列布局的
 * 图标 + 标签与液滴路径的居中图标都以 [BarBodyHeight] 为唯一测量高度，
 * 由 [NavGlyph] 的 `centerIcon` 形态保证几何中心 = 槽位几何中心 ——
 * 三套 y 口径收敛为一条公式，不再各自推导）。
 */
private val NavGlyphRowVerticalPadding = 6.dp

@Composable
private fun rememberBarStyle(): AbyssGlassStyle {
    // 整栏玻璃：blur 14dp（v0.9.6 从26dp收敛，浅色白膜不需要重模糊）；
    // N-UI-006：整栏不启用 lensDepth —— 大平面径向凸起会让背后整层内容
    // 畸变，透镜凸起只留给液滴小胶囊。
    return remember { resolveBarGlassStyle() }
}

/** N-UI-006：整栏样式纯函数（单测锚点 —— 光学参数冻结面）。 */
internal fun resolveBarGlassStyle(): AbyssGlassStyle = AbyssGlassStyle(
    blurRadius = 14.dp,
    lensHeight = 2.5.dp,
    lensAmount = 12.dp,
    chromaticAberration = true,
    lensDepth = false,
    // solidTint = null → 走 palette 默认 135° 对角渐变
)

@Composable
private fun rememberDropletStyle(indicatorStyle: AbyssIndicatorStyle): AbyssGlassStyle {
    val palette = LocalAbyssGlassPalette.current
    // FEAT-033：dropletStyle 的 remember(key) 只换参数对象 —— 指示器档位
    // 严禁进 rememberAbyssLiquidMotion 的 key（重建 motion 会清空拖动状态、
    // 弹簧从头起跳，见 AbyssLiquidMotion 已登记教训）。
    return remember(indicatorStyle, palette) { resolveDropletGlassStyle(indicatorStyle, palette) }
}

/**
 * N-UI-006：液滴样式纯函数（单测锚点）。
 *
 * 光学升级（依据技术调研截图结论 —— 真折射/色散/透镜凸起需 AGSL API 33+，
 * 低版本 lens() 整体跳过自动降级为纯模糊）：
 *  - 两档均启用 lensDepth（depthEffect）：折射梯度叠加径向凸起，中心
 *    内容微放大 —— 「水滴透镜」核心光学特征；
 *  - FROSTED 档色散解冻（FEAT-033 冻结范围收窄，见 N-UI-006 §3 修订
 *    记录）：玻璃珠边缘彩虹色散，受全局 LocalGlassChromatic 总闸；
 *  - 其余幅度参数（blur 4dp / lens 1.5dp·7dp / solidTint / edgeAlpha）
 *    仍逐字冻结 = v0.9.10 现状。
 */
internal fun resolveDropletGlassStyle(
    indicatorStyle: AbyssIndicatorStyle,
    palette: AbyssGlassPalette,
): AbyssGlassStyle = when (indicatorStyle) {
    // FROSTED 档：幅度参数逐字冻结 = v0.9.10 现状；N-UI-006 只解冻
    // 色散与透镜凸起两个光学开关。
    AbyssIndicatorStyle.FROSTED -> AbyssGlassStyle(
        blurRadius = 4.dp,
        blurEnabled = true,
        lensHeight = 1.5.dp,
        lensAmount = 7.dp,
        chromaticAberration = true,
        lensDepth = true,
        solidTint = palette.dropletTint,
        edgeAlpha = 1f,
    )
    // CLEAR 档（§4.2）：blurEnabled = false 跳过 vibrancy + blur（零
    // 模糊，背景 100% 清晰透出）；lens 只走边缘带（2.0/10dp）+ 色散；
    // 液滴膜 tint 用 clearDropletTint 极薄白/黑纱（≤0.08 alpha）；
    // N-UI-006：叠加透镜凸起（lensDepth）。
    AbyssIndicatorStyle.CLEAR -> AbyssGlassStyle(
        blurRadius = 0.dp,
        blurEnabled = false,
        lensHeight = 2.0.dp,
        lensAmount = 10.dp,
        chromaticAberration = true,
        lensDepth = true,
        solidTint = palette.clearDropletTint,
        edgeAlpha = 1f,
    )
}

@Composable
fun AbyssGlassBottomBar(
    backdrop: Backdrop?,
    items: List<AbyssNavItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    indicatorStyle: AbyssIndicatorStyle = AbyssIndicatorStyle.FROSTED,
    modifier: Modifier = Modifier,
) {
    // ARC-012 D-7：Mono 档换实底单样式底栏 —— 组件签名与
    // LocalAbyssGlassPalette 注入通道保持不变（模块纪律 1：业务零感知），
    // 指示器双样式在 Mono 档收敛为单样式（§附录 B Q4）。
    if (LocalMonoTheme.current) {
        MonoBottomBar(
            items = items,
            selectedIndex = selectedIndex,
            onSelect = onSelect,
            modifier = modifier,
        )
        return
    }
    // ARC-014 §7：赛博档换实底单样式底栏 —— 组件签名与
    // LocalAbyssGlassPalette 注入通道同样保持不变（模块纪律 1：业务
    // 零感知），荧光黄指示条为 Mono §7.5 白色指示条的同构镜像。
    if (LocalCyberpunkTheme.current) {
        CyberpunkBottomBar(
            items = items,
            selectedIndex = selectedIndex,
            onSelect = onSelect,
            modifier = modifier,
        )
        return
    }
    val motion = rememberAbyssLiquidMotion(selectedIndex, items.size)
    val iconsBackdrop = rememberLayerBackdrop()
    val magnify = LocalGlassDropletMagnify.current
    // R03 D4：一次性裁决当前唯一图标提供方。
    // N-WP-008 补丁二轮：无采样源（T0 透传让位 / FROSTED 断路 / 一切
    // backdrop == null 场景）时 ② 字形副本层不登记、LENS 档透镜折射
    // 无从提供选中图标 —— 此时统一裁决 SINGLE_FRONT，由 4c 前景层兜底
    // 绘制，杜绝「无源时选中图标整格消失」（安全模式存量缺陷一并收口）。
    val glyphSource = if (backdrop == null) {
        NavGlyphSource.SINGLE_FRONT
    } else {
        resolveGlyphSource(magnify, indicatorStyle)
    }
    // LENS 档透镜采 ②（字形副本层）；SINGLE_FRONT 档 ② 不登记字形，
    // 透镜改采真实背景（纯背景采样 —— 折射内容而非图标，图标让位 4c）。
    val lensBackdrop: Backdrop? = when {
        backdrop == null -> null
        glyphSource == NavGlyphSource.LENS -> iconsBackdrop
        else -> backdrop
    }
    val currentOnSelect by rememberUpdatedState(onSelect)
    val currentSelectedIndex by rememberUpdatedState(selectedIndex)
    val density = LocalDensity.current
    val palette = LocalAbyssGlassPalette.current
    // v0.11.12：边缘光总闸（0 = 设置页「边缘渐变光」已关）—— 液滴 4d 与
    // 整栏 top rim（Glass.kt surfaceBlock）共用同一系数，开关才名副其实。
    val edgeGlow = LocalGlassEdgeGlow.current
    val edgeTint = LocalGlassEdgeTint.current
    val edgeColor = resolveEdgeColor(palette, edgeTint)
    val barStyle = rememberBarStyle()
    val dropletStyle = rememberDropletStyle(indicatorStyle)

    // FEAT-033：4b 薄膜 alpha 与 4d 边缘光模式按档位分支；FROSTED 档数值
    // 与 v0.9.10 逐字一致（dropletIndicatorAlpha / press*0.08 / FLOW）。
    val indicatorAlpha = when (indicatorStyle) {
        AbyssIndicatorStyle.FROSTED -> palette.dropletIndicatorAlpha
        AbyssIndicatorStyle.CLEAR -> palette.clearIndicatorAlpha
    }
    val indicatorPressGain = if (indicatorStyle == AbyssIndicatorStyle.FROSTED) 0.08f else 0.04f
    val rimMode = if (indicatorStyle == AbyssIndicatorStyle.CLEAR) AbyssRimMode.CLEAR else AbyssRimMode.FLOW
    // v0.11.22：色温档位对流光生效；FROSTED + 冷白保持原 Color.White 观感零回归。
    val rimColor = if (indicatorStyle == AbyssIndicatorStyle.FROSTED && edgeTint == AbyssEdgeTint.COLD) {
        Color.White
    } else {
        edgeColor
    }

    var barWidthPx by remember { mutableIntStateOf(0) }
    val count = items.size.coerceAtLeast(1)
    val padPx = with(density) { BarHorizontalPadding.toPx() }
    val spacingPx = with(density) { SlotSpacing.toPx() }
    val slotWidthPx = if (barWidthPx > 0) {
        ((barWidthPx - 2f * padPx - spacingPx * (count - 1)) / count).coerceAtLeast(1f)
    } else {
        0f
    }
    val stridePx = slotWidthPx + spacingPx
    val slotWidthDp = with(density) { slotWidthPx.toDp() }
    val dropletX: () -> Float = { padPx + motion.visualIndex.value * stridePx }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(BarBodyHeight)
            .onGloballyPositioned { barWidthPx = it.size.width }
            .pointerInput(items.size, motion, stridePx) {
                var lastUptime = 0L
                detectHorizontalDragGestures(
                    onDragStart = { lastUptime = 0L; motion.beginDrag() },
                    onDragEnd = {
                        // 拖动吸附收尾才提交路由（液滴先收敛再切页）；
                        // target 与当前 tab 相同 → 不触发二次切页。
                        motion.endDrag { target ->
                            if (target != currentSelectedIndex) currentOnSelect(target)
                        }
                    },
                    onDragCancel = { motion.cancelDrag() },
                ) { change, dragAmount ->
                    change.consume()
                    val now = change.uptimeMillis
                    val dtMs = if (lastUptime == 0L) 16L else (now - lastUptime).coerceAtLeast(1L)
                    lastUptime = now
                    val velocityPxPerSec = dragAmount / (dtMs / 1000f)
                    if (stridePx > 0f) {
                        motion.onDrag(dragAmount / stridePx, velocityPxPerSec, stridePx)
                    }
                }
            },
    ) {
        // ① 整栏玻璃
        AbyssGlassSurface(
            backdrop = backdrop,
            shape = CircleShape,
            style = barStyle,
            modifier = Modifier.matchParentSize(),
        ) {}

        // ② 背景采样源（R03 D4）：LENS 档登记「居中字形副本」供液滴透镜
        // 折射（图标几何中心 = 槽位几何中心，R02）；SINGLE_FRONT 档不登记
        // 字形（空层）—— 透镜改采真实背景，杜绝「折射 + 4c 副本」双重图标。
        Row(
            modifier = Modifier
                .matchParentSize()
                .graphicsLayer { alpha = 0f }
                .then(if (backdrop != null) Modifier.layerBackdrop(iconsBackdrop) else Modifier)
                .padding(horizontal = BarHorizontalPadding, vertical = NavGlyphRowVerticalPadding),
            horizontalArrangement = Arrangement.spacedBy(SlotSpacing),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (glyphSource == NavGlyphSource.LENS) {
                items.forEachIndexed { index, item ->
                    NavGlyph(
                        item = item,
                        tint = if (index == selectedIndex) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        // 满高约束：图标几何中心 = 槽位几何中心（= 底栏几何中心）
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        showLabel = false,
                        centerIcon = true,
                    )
                }
            }
        }

        // ③ 可见 Base 层
        Row(
            modifier = Modifier
                .matchParentSize()
                .padding(horizontal = BarHorizontalPadding, vertical = NavGlyphRowVerticalPadding),
            horizontalArrangement = Arrangement.spacedBy(SlotSpacing),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items.forEachIndexed { index, item ->
                val interaction = remember { MutableInteractionSource() }
                val tint = if (index == selectedIndex) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
                NavGlyph(
                    item = item,
                    tint = tint,
                    showLabel = true,
                    modifier = Modifier
                        .weight(1f)
                        .graphicsLayer {
                            val d = abs(motion.visualIndex.value - index)
                            alpha = ((d - 0.5f) / 0.25f).coerceIn(0f, 1f)
                        }
                        .clip(CircleShape)
                        .clickable(
                            interactionSource = interaction,
                            indication = null,
                        ) { currentOnSelect(index) },
                )
            }
        }

        // ④ 液滴小椭圆
        if (barWidthPx > 0) {
            Box(Modifier.matchParentSize()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .offset { IntOffset(dropletX().roundToInt(), 0) }
                        .width(slotWidthDp)
                        .height(DropletHeight)
                        .graphicsLayer {
                            // N-UI-003 变更（2026-12-11 用户反馈「拖动会拉长」）：
                            // 速度驱动的横向拉伸形变（旧 scaleX = 1 + stretch*0.34、
                            // scaleY = 1 - stretch*0.10）全量下线 —— 拖动中液滴
                            // 横向最长被拉到 1.34×（叠按压 1.42×），观感即「拉长」。
                            // 现在只保留等轴按压膨胀（press，两轴同比例 +6%），
                            // 「液态感」由 4d 流光（stretch/velocity 甩光带）继续
                            // 承担 —— 形状永不再被拉长。
                            val bulb = 1f + motion.press.value * 0.06f
                            scaleX = bulb
                            scaleY = bulb
                        }
                        .clip(CircleShape),
                ) {
                    // 4a 玻璃透镜
                    AbyssGlassSurface(
                        backdrop = lensBackdrop,
                        shape = CircleShape,
                        style = dropletStyle,
                        m3Container = MaterialTheme.colorScheme.surfaceContainerHighest,
                        modifier = Modifier.matchParentSize(),
                    ) {}

                    // 4b 选中色薄膜（FEAT-033：FROSTED palette.dropletIndicatorAlpha
                    // + press*0.08；CLEAR clearIndicatorAlpha + press*0.04，压低
                    // 保证背景文字/图标清晰可读）
                    Box(
                        Modifier
                            .matchParentSize()
                            .graphicsLayer {
                                alpha = indicatorAlpha + motion.press.value * indicatorPressGain
                            }
                            .background(MaterialTheme.colorScheme.primary, CircleShape),
                    )

                    // 4c 唯一图标层（SINGLE GLYPH · R02/R03）：SINGLE_FRONT 档
                    // 绘制唯一一份选中图标 —— 逐项绝对定位（「自身槽位 - 液滴
                    // 位置」，v0.11.22 公式不变）；容器与液滴同高、居中对齐
                    // （几何中心 = 液滴中心，无跨高度 offset 补偿）；放大对整列
                    // 统一缩放（TransformOrigin.Center，几何中心不漂移）。
                    if (glyphSource == NavGlyphSource.SINGLE_FRONT) {
                        Box(Modifier.matchParentSize()) {
                            items.forEachIndexed { index, item ->
                                Box(
                                    modifier = Modifier
                                        .offset {
                                            IntOffset(
                                                (padPx + index * stridePx - dropletX()).roundToInt(),
                                                0,
                                            )
                                        }
                                        .requiredWidth(slotWidthDp)
                                        .requiredHeight(DropletHeight)
                                        .graphicsLayer {
                                            val distance = abs(motion.visualIndex.value - index)
                                            alpha = ((0.62f - distance) / 0.34f).coerceIn(0f, 1f)
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    NavGlyph(
                                        item = item,
                                        tint = MaterialTheme.colorScheme.primary,
                                        showLabel = false,
                                        centerIcon = true,
                                        iconScale = if (magnify) 1.18f else 1f,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                            }
                        }
                    }

                    // 4d 边缘渐变光（FEAT-033：FROSTED = FLOW 速度甩光带（现状）；
                    // CLEAR = 静态玻璃高光，光带冻结中心、rim 增益、四角点光）
                    Box(
                        Modifier
                            .matchParentSize()
                            .abyssLiquidRim(
                                motion,
                                mode = rimMode,
                                rimColor = rimColor,
                                glow = edgeGlow,
                            ),
                    )

                    // 4e 液滴轮廓渐变描边（v0.11.22）：与整栏 ① 的边缘渐变高光
                    // 同一色温、同一总闸；关闭时整条不绘制。
                    // N-UI-007：停靠位置改由 [resolveRimSweepBrush] 从 225°
                    // 受光角推导 —— 与整栏描边、AGSL 高光同一光源（旧实现
                    // 亮带在右缘 0.08/0.92，与左上主光打架）。
                    if (edgeGlow > 0f) {
                        val dropletBorder = remember(edgeColor) {
                            resolveRimSweepBrush(edgeColor)
                        }
                        Box(
                            Modifier
                                .matchParentSize()
                                .clip(CircleShape)
                                .border(1.dp, dropletBorder, CircleShape)
                                .graphicsLayer { alpha = edgeGlow },
                        )
                    }
                }
            }
        }
    }
}

/**
 * ARC-012 §7.5 单色档底栏：实底 `#1C1C1C` + 顶部 1dp 分割线，选中项
 * 顶部 2dp 白色指示条（32dp 宽，2dp 圆角）；无 blur / lens / 液滴 / 彩色。
 *
 *  - 选中 = 白色线框图标 + `#FFFFFF` 11sp 文字；未选中 = `#888888`
 *    （实测 4.81:1，AA）；
 *  - badge 收敛为 4dp 白点且不带数字（不用红色 badge —— 零色相）；
 *  - 不用白色填充块区分选中（会与 Hero 主按钮白块竞争，D-3 同源裁决）。
 */
@Composable
private fun MonoBottomBar(
    items: List<AbyssNavItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(MonoColors.Surface),
    ) {
        // 顶部 1dp 分割线（§7.5：实底 + 分割线替代玻璃 rim）
        Box(
            Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(MonoColors.Track),
        )
        Row(Modifier.fillMaxWidth().height(MonoBarHeight)) {
            items.forEachIndexed { index, item ->
                val selected = index == selectedIndex
                val tint = if (selected) MonoColors.On else MonoColors.NavUnselected
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(
                            onClickLabel = "切换到${item.label}",
                            role = Role.Button,
                        ) { onSelect(index) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    // 项顶部 2dp 白色指示条（选中）；未选中保持同槽位，文字基线不跳
                    Box(
                        Modifier
                            .width(32.dp)
                            .height(2.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(if (selected) MonoColors.On else Color.Transparent),
                    )
                    Spacer(Modifier.size(6.dp))
                    if (item.badge != null) {
                        // §7.5：badge 用 4dp 白点且不带数字
                        BadgedBox(
                            badge = {
                                Box(
                                    Modifier
                                        .size(4.dp)
                                        .clip(CircleShape)
                                        .background(MonoColors.On),
                                )
                            },
                        ) {
                            Icon(
                                imageVector = item.icon,
                                contentDescription = item.label,
                                tint = tint,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                    } else {
                        Icon(
                            imageVector = item.icon,
                            contentDescription = item.label,
                            tint = tint,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                    Spacer(Modifier.size(2.dp))
                    Text(
                        text = item.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = tint,
                    )
                }
            }
        }
    }
}

/**
 * ARC-014 §7 赛博档实底底栏：实底 `#14141F` + 顶部 1dp 分割线，选中项
 * 顶部 2dp 荧光黄指示条（32dp 宽，2dp 圆角）；无 blur / lens / 液滴。
 *
 *  - 选中 = 荧光黄图标 + 11sp 文字（16.29:1 AAA on 实底）；未选中 =
 *    `#7C8698`（实测 4.98:1，AA）；
 *  - badge 收敛为 4dp 荧光黄点且不带数字（对齐 Mono 档 §7.5 白点裁决，
 *    小体量霓虹面积记入 70-20-10 的一成配额内）；
 *  - 顶部 1dp 分割线用 `#2E2E44` 装饰层（1.38:1，禁止承载信息）——
 *    实底 + 分割线替代玻璃 rim，与 Mono 档同构。
 */
@Composable
private fun CyberpunkBottomBar(
    items: List<AbyssNavItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    // ARC-014 M3 D-13：选中强调色改消费 colorScheme.primary —— 强调色子档
    // 跟随（红态红条 / 青态青条，视频整体换色语义）；未选中仍静态中性灰。
    val accent = MaterialTheme.colorScheme.primary
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(CyberpunkColors.Surface),
    ) {
        // 顶部 1dp 分割线（§7：实底 + 分割线替代玻璃 rim）
        Box(
            Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(CyberpunkColors.Outline),
        )
        Row(Modifier.fillMaxWidth().height(CyberpunkBarHeight)) {
            items.forEachIndexed { index, item ->
                val selected = index == selectedIndex
                val tint = if (selected) accent else CyberpunkColors.NavUnselected
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(
                            onClickLabel = "切换到${item.label}",
                            role = Role.Button,
                        ) { onSelect(index) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    // 项顶部 2dp 强调指示条（选中）；未选中保持同槽位，文字基线不跳。
                    // ARC-014 M3 D-14：选中指示条加同色纵向辉光（视频霓虹辉光
                    // 复刻 —— 同色低透明度渐隐，纯绘制无模糊开销）。
                    Box(
                        Modifier
                            .width(32.dp)
                            .height(6.dp)
                            .drawBehind {
                                val glowH = 6.dp.toPx()
                                val barH = 2.dp.toPx()
                                if (selected) {
                                    drawRect(
                                        color = accent.copy(alpha = CyberpunkDecor.IndicatorGlowAlpha),
                                        topLeft = Offset.Zero,
                                        size = Size(size.width, glowH),
                                    )
                                    drawRect(
                                        color = accent,
                                        topLeft = Offset.Zero,
                                        size = Size(size.width, barH),
                                    )
                                }
                            },
                    )
                    Spacer(Modifier.size(6.dp))
                    if (item.badge != null) {
                        // §7：badge 用 4dp 强调色点且不带数字（子档跟随）
                        BadgedBox(
                            badge = {
                                Box(
                                    Modifier
                                        .size(4.dp)
                                        .clip(CircleShape)
                                        .background(accent),
                                )
                            },
                        ) {
                            Icon(
                                imageVector = item.icon,
                                contentDescription = item.label,
                                tint = tint,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                    } else {
                        Icon(
                            imageVector = item.icon,
                            contentDescription = item.label,
                            tint = tint,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                    Spacer(Modifier.size(2.dp))
                    Text(
                        text = item.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = tint,
                    )
                }
            }
        }
    }
}

/**
 * 槽位字形（② 采样副本 / ③ Base 层 / 4c 唯一图标层共用，R02 单一基准）：
 *
 *  - `centerIcon = false`（③ Base 列布局）：图标 + 标签两段列
 *    （[NavGlyphRowVerticalPadding] 统一垂直 padding）—— 未选中项可读标签；
 *  - `centerIcon = true`（② / 4c 液滴路径）：容器填满槽位高、图标几何
 *    中心 = 槽位几何中心（= 底栏几何中心）；[iconScale] 对整个图标块
 *    `graphicsLayer` 缩放并固定 [TransformOrigin.Center] —— 放大后几何
 *    中心不漂移（旧实现只缩 Icon 且用 -8dp 跨高度补偿，视觉重心上移）。
 */
@Composable
private fun NavGlyph(
    item: AbyssNavItem,
    tint: Color,
    modifier: Modifier = Modifier,
    showLabel: Boolean = true,
    iconScale: Float = 1f,
    /**
     * 标签透明度。0 = 保留排版占位但不可见 —— 列布局里需要与可见层完全
     * 同构的列高才能让图标落在同一 y（隐藏标签会少掉 label 行高）。
     */
    labelAlpha: Float = 1f,
    /** R02：图标几何中心对齐槽位几何中心（液滴路径）。 */
    centerIcon: Boolean = false,
) {
    if (centerIcon) {
        Box(
            modifier = modifier.graphicsLayer {
                scaleX = iconScale
                scaleY = iconScale
                transformOrigin = TransformOrigin.Center
            },
            contentAlignment = Alignment.Center,
        ) {
            if (item.badge != null) {
                BadgedBox(
                    badge = {
                        Text(
                            text = item.badge,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onError,
                            modifier = Modifier
                                .clip(MaterialTheme.shapes.small)
                                .background(MaterialTheme.colorScheme.error)
                                .padding(horizontal = 4.dp),
                        )
                    },
                ) {
                    GlyphIcon(item, tint)
                }
            } else {
                GlyphIcon(item, tint)
            }
        }
        return
    }
    Column(
        modifier = modifier.padding(vertical = NavGlyphRowVerticalPadding),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (item.badge != null) {
            BadgedBox(
                badge = {
                    Text(
                        text = item.badge,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onError,
                        modifier = Modifier
                            .clip(MaterialTheme.shapes.small)
                            .background(MaterialTheme.colorScheme.error)
                            .padding(horizontal = 4.dp),
                    )
                },
            ) {
                GlyphIcon(item, tint)
            }
        } else {
            GlyphIcon(item, tint)
        }
        if (showLabel) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = item.label,
                style = MaterialTheme.typography.labelMedium,
                color = tint.copy(alpha = tint.alpha * labelAlpha),
            )
        }
    }
}

@Composable
private fun GlyphIcon(item: AbyssNavItem, tint: Color) {
    Icon(
        imageVector = item.icon,
        contentDescription = item.label,
        tint = tint,
        modifier = Modifier.size(24.dp),
    )
}
