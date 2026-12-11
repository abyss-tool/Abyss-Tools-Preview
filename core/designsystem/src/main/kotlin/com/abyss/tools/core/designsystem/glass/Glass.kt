package com.abyss.tools.core.designsystem.glass

import android.os.Build
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.BackdropEffectScope
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.emptyBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.highlight.HighlightStyle
import com.kyant.backdrop.shadow.InnerShadow
import com.abyss.tools.core.common.AbyssEdgeTint
import com.abyss.tools.core.designsystem.theme.LocalCyberpunkTheme
import com.abyss.tools.core.designsystem.theme.LocalMonoTheme
/**
 * ═══════════════════════════════════════════════════════════════════
 *  液态玻璃系统（Kyant0/AndroidLiquidGlass vendored 底座）
 * ═══════════════════════════════════════════════════════════════════
 *
 * 业务 UI 禁止直接散落玻璃 API —— 一律经由本包。底层库替换时只改
 * glass 包，业务组件零感知（对齐 Android-Guru-Agent 的 GlassSurface 纪律）。
 *
 * 真实能力分层（诚实声明，禁止冒充）：
 *  - Backdrop 档（backdrop != null 且 API 31+）：真实采样源内容 →
 *    GPU RenderEffect blur →（API 33+）AGSL lens 折射/色散 → 霜面
 *    135°对角渐变 tint（浅色白膜/深色黑膜）→ 三段式边缘 rim →
 *    InnerShadow 厚度定界 + 冷灰外投影。
 *  - M3 卡面档（无源 或 API < 31）：标准 Material 3 卡面
 *    （surfaceContainerHigh 色阶 + 形状阶梯 + 标准阴影），零 GPU 管线。
 *
 * 明暗双档（v0.9.6）：色板由 Theme 注入 [LocalAbyssGlassPalette]，不再
 * 文件级常量硬编码深色值，修 v0.9.5 白天模式底部导航栏近黑 Bug。
 *
 * 采样收敛（v0.8.0）：真实液态玻璃当前仅底栏一处（闸门在 AbyssRoot），
 * 页内玻璃件一律 M3 卡面档。
 *
 * 自嵌套防线（v0.7.2）：vendored 库内建 isRecordingSelf 重入守卫。
 * 成环断路器（v0.7.4）：GlassRecordingGuard 判环拒绝跨源循环。
 * 嵌套深度预算（v0.7.4）：超 MAX_GLASS_NESTING_DEPTH 内层自动降级。
 */

/** 玻璃强度（0.4f 弱 ~ 1.6f 强）：设置页滑杆实时驱动 blur/lens 参数。 */
val LocalGlassIntensity = compositionLocalOf { 1f }

/**
 * 折射色散总开关（FEAT-042 精调面板）：false = 关闭 lens 的彩虹边缘
 * （lens 本体与模糊不受影响）。与逐件 [AbyssGlassStyle.chromaticAberration]
 * 取与（AND）—— 件级关闭 + 全局关闭任一命中即无色散。
 */
val LocalGlassChromatic = compositionLocalOf { true }

/**
 * 透镜凸起开关（N-UI-006 光学升级）：传给 vendored lens 的 depthEffect ——
 * 折射梯度上叠加径向分量，中心内容被微微放大，是「水滴透镜」的核心
 * 光学特征（对齐技术调研截图结论：真折射需 AGSL API 33+，仅液滴等
 * 小胶囊启用；整栏大平面不启用，避免背后整层内容畸变）。默认 false
 * 零回归 —— 只有液滴档显式开启。
 */
val LocalGlassLensDepth = compositionLocalOf { true }

/**
 * 边缘光泽系数（0f 无光泽 ~ 1f 默认，FEAT-042 精调面板）：乘进
 * [AbyssGlassStyle.edgeAlpha] —— 0 时玻璃件只剩采样与膜色，适合
 * 低光环境或 OLED 纯黑背景上压发光。
 */
val LocalGlassEdgeGlow = compositionLocalOf { 1f }

/**
 * 玻璃膜浓度（0.1f 极透 ~ 1f 默认，FEAT-042 精调面板）：缩放整栏
 * 135° 对角渐变 tint（白膜/黑膜）的 alpha —— 影响玻璃底色存在感，
 * 不影响模糊/折射/描边。液滴等 solidTint 件不受此系数影响。
 */
val LocalGlassTintOpacity = compositionLocalOf { 1f }

/**
 * 模糊强度系数（v0.11.22 液态玻璃精调）：乘进 [AbyssGlassStyle.blurRadius]，
 * 0.4 = 极简磨砂，1.6 = 浓雾面。与 [LocalGlassIntensity] 相乘后统一夹取。
 */
val LocalGlassBlurScale = compositionLocalOf { 1f }

/**
 * 折射强度系数（v0.11.22 液态玻璃精调）：乘进 lens 的 refractionHeight /
 * refractionAmount，0.4 = 轻微折射，1.6 = 强透镜。只影响边缘带折射，不影响模糊。
 */
val LocalGlassLensScale = compositionLocalOf { 1f }

/**
 * 液滴放大图标开关（v0.11.22）：false 时液滴内不再绘制 1.18× 的放大图标，
 * 只保留玻璃透镜与选中色薄膜（更接近纯 iOS 液滴的观感）。
 */
val LocalGlassDropletMagnify = compositionLocalOf { true }

/** 边缘光色温档位（v0.11.22）：冷白 / 暖金 / 极光。 */
val LocalGlassEdgeTint = compositionLocalOf { AbyssEdgeTint.COLD }

/**
 * 玻璃嵌套深度（v0.7.4）：玻璃件组合树内的层级，根为 0。
 * 供 [AbyssGlassSurface] 计算深度预算 —— 超深内层自动 Frosted。
 */
val LocalGlassNestingDepth = compositionLocalOf { 0 }

/** 玻璃最大嵌套深度（第 0 层 = 顶层玻璃件，可再嵌 2 层）。 */
const val MAX_GLASS_NESTING_DEPTH = 2

/**
 * lens（AGSL RuntimeShader 折射/色散）是否可用：由调用方注入；
 * 单项能力降级使用 runCatching 守卫，v0.9.6 移除跨会话断路器后
 * 默认 true，失败即跳过该项效果不影响进程存活。
 */
val LocalGlassLensEnabled = compositionLocalOf { true }

@Composable
fun rememberAbyssBackdrop(): LayerBackdrop = rememberLayerBackdrop()

fun Modifier.abyssBackdropSource(backdrop: LayerBackdrop): Modifier =
    layerBackdrop(backdrop)

/**
 * 玻璃样式参数集（真实采样档的单一调节面 —— 模糊 / 折射 / 受光）。
 * v0.9.6：移除硬编码 `tint`/`edgeColor`/`innerShadowColor`/`elevation`
 * 默认值，改为从 [AbyssGlassPalette] 读；留 blur/lens 等强度参数。
 */
data class AbyssGlassStyle(
    val blurRadius: Dp = 14.dp,
    /**
     * 模糊开关（FEAT-033）：false = Clear 档 —— effects 链整段跳过
     * vibrancy() + blur()（0 半径仍可能产生一次 GPU pass，故用布尔契约
     * 而非 blurRadius = 0 「隐式关模糊」），背景像素不被模糊、不被饱和度
     * 增强；lens / highlight / innerShadow / shadow 不受影响。
     */
    val blurEnabled: Boolean = true,
    val lensHeight: Dp = 2.dp,
    val lensAmount: Dp = 10.dp,
    val chromaticAberration: Boolean = true,
    /**
     * 透镜凸起（N-UI-006）：true = lens 的 depthEffect 分量开启 —— 折射
     * 梯度叠加径向凸起，中心内容微放大（水滴透镜光学特征）。AGSL
     * API 33+ 独占；低版本 lens() 整体跳过，本字段无副作用。
     */
    val lensDepth: Boolean = false,
    val edgeAlpha: Float = 0.9f,
    /** 覆写 tint（null 则用 palette 默认渐变；液滴等小胶囊传单色） */
    val solidTint: Color? = null,
)

/**
 * 统一玻璃容器。用法：
 * ```
 * val backdrop = rememberAbyssBackdrop()
 * Box(Modifier.fillMaxSize()) {
 *     Content(Modifier.abyssBackdropSource(backdrop))
 *     AbyssGlassSurface(backdrop, Modifier.align(Alignment.BottomCenter)) { ... }
 * }
 * ```
 */
@Composable
fun AbyssGlassSurface(
    modifier: Modifier = Modifier,
    backdrop: Backdrop? = null,
    shape: Shape = MaterialTheme.shapes.extraLarge,
    style: AbyssGlassStyle = AbyssGlassStyle(),
    /** M3 卡面档容器色覆写（缺省 surfaceContainerHigh） */
    m3Container: Color? = null,
    content: @Composable () -> Unit,
) {
    val intensity = LocalGlassIntensity.current
    val blurScale = LocalGlassBlurScale.current
    val lensScale = LocalGlassLensScale.current
    val nestingDepth = LocalGlassNestingDepth.current
    val lensEnabled = LocalGlassLensEnabled.current
    val lensDepthGlobal = LocalGlassLensDepth.current
    val chromatic = LocalGlassChromatic.current
    val edgeGlow = LocalGlassEdgeGlow.current
    val tintOpacity = LocalGlassTintOpacity.current
    val edgeTint = LocalGlassEdgeTint.current
    val palette = LocalAbyssGlassPalette.current
    val edgeColor = resolveEdgeColor(palette, edgeTint)
    // ARC-012 §4.5 / ARC-014 D-8（M2 修订）：主题档结构性关闭真实采样 ——
    // Mono / 赛博档下液态玻璃整档失效（底栏另有实底绘制）：即便未来
    // 某调用方传入活源 backdrop，也在此归口层被拦下、结构性落 M3 卡面
    // 档，绝不出现「档内残留玻璃」。此前这一约束由调用侧约定（只底栏
    // 一处接活源）维持，M2 起升格为组件层硬契约 ——
    // 「玻璃件在 Mono / 赛博档不生效」不再依赖调用方自觉。
    val mono = LocalMonoTheme.current
    val cyberpunk = LocalCyberpunkTheme.current
    // N-BG-002 §3.4：背景自适应乘性系数（仅缩放 tint alpha，用户 FEAT-042
    // 精调值 tintOpacity 仍优先生效 —— 二者相乘，自适应只 0.6–1.2 内微调）。
    val bgAdjust = LocalBackgroundGlassAdjustment.current
    val canRender = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val canSampleLive = canRender && nestingDepth < MAX_GLASS_NESTING_DEPTH && !mono && !cyberpunk
    val hasLiveSource = backdrop != null && canSampleLive

    // ── M3 卡面档
    if (!hasLiveSource) {
        Surface(
            modifier = modifier,
            shape = shape,
            color = m3Container ?: MaterialTheme.colorScheme.surfaceContainerHigh,
            shadowElevation = 1.dp,
        ) {
            CompositionLocalProvider(LocalGlassNestingDepth provides nestingDepth + 1) {
                content()
            }
        }
        return
    }

    val effectiveBackdrop: Backdrop = backdrop ?: emptyBackdrop()

    val shapeBlock = remember(shape) { { shape } }

    val effectsBlock: BackdropEffectScope.() -> Unit = remember(
        style, intensity, blurScale, lensScale, lensEnabled, lensDepthGlobal, chromatic,
    ) {
        {
            // OEM RenderEffect/AGSL 差异防御：单项失败降级为无该效果，
            // 组合树与进程存活优先（runCatching 单项守卫）。
            // FEAT-033（Clear 档）：blurEnabled = false 时整段跳过 vibrancy
            // + blur —— 背景像素不被模糊、不被饱和度增强；lens 保留供边缘
            // 带折射（仅边缘带，中心区域清晰）。
            // FEAT-042：色散与件级开关取与（件级 CLEAR/FROSTED 自定义优先保留）。
            // N-UI-006：depthEffect = 件级 lensDepth 且全局 LocalGlassLensDepth ——
            // 双闸取与，液滴透镜凸起可在设置层整体关断。
            if (style.blurEnabled) {
                runCatching { vibrancy() }
                runCatching { blur((style.blurRadius * intensity * blurScale).toPx()) }
            }
            if (style.lensHeight > 0.dp && lensEnabled) {
                runCatching {
                    lens(
                        refractionHeight = (style.lensHeight * intensity * lensScale).toPx(),
                        refractionAmount = (style.lensAmount * intensity * lensScale).toPx(),
                        depthEffect = style.lensDepth && lensDepthGlobal,
                        chromaticAberration = style.chromaticAberration && chromatic,
                    )
                }
            }
        }
    }

    val highlightBlock = remember(style, palette, edgeGlow, edgeColor) {
        {
            Highlight(
                width = 0.8.dp,
                blurRadius = 1.2.dp,
                alpha = (style.edgeAlpha * edgeGlow).coerceIn(0f, 1f),
                style = resolveHighlightStyle(edgeColor, palette),
            )
        }
    }

    val innerShadowBlock = remember(palette) {
        {
            InnerShadow(
                radius = 6.dp,
                offset = DpOffset(0.dp, 3.dp),
                color = palette.innerShadowColor,
                alpha = 1f,
            )
        }
    }

    val surfaceBlock: DrawScope.() -> Unit = remember(
        style, palette, tintOpacity, edgeGlow, edgeColor, bgAdjust, shape,
    ) {
        {
            // N-UI-007：shape 进 remember key —— 下方 sweep 描边 createOutline
            // 捕获了 shape，动态形状调用方（当前无，但 API 面允许）换形状时若
            // key 缺位会画旧轮廓（其余效果块 shapeBlock 已有 shape key，此处
            // 补齐后三块一致）。
            val tint = style.solidTint
            if (tint != null) {
                // 液滴等小胶囊：单色填充（FEAT-042 膜浓度只管整栏渐变，
                // 液滴膜白纱/黑纱已是极低 alpha，再缩就没了）
                drawRect(tint)
            } else {
                // 整栏：135°对角渐变填充（iOS 26 液态玻璃白膜/黑膜）；
                // FEAT-042：膜浓度系数缩放渐变两端 alpha（0.1 = 极透玻璃）
                // N-BG-002：背景自适应 tintScale 乘性叠加（0.6–1.2 微调）。
                drawRect(
                    brush = Brush.linearGradient(
                        colors = listOf(
                            palette.barTintStart.copy(
                                alpha = palette.barTintStart.alpha * tintOpacity * bgAdjust.tintScale,
                            ),
                            palette.barTintEnd.copy(
                                alpha = palette.barTintEnd.alpha * tintOpacity * bgAdjust.tintScale,
                            ),
                        ),
                        start = Offset.Zero,
                        end = Offset(size.width, size.height),
                    ),
                )
                // 顶部 1px 三段式 rim：左暗-峰亮-右暗。
                // v0.11.12：这条光带此前不受任何开关约束（Slider 归零只压
                // Highlight）—— 现在与 Highlight / 液滴边缘流光同受
                // LocalGlassEdgeGlow 总闸控制，0 时整条不绘制。
                // N-UI-007：峰位从居中 0.5 左移到 [TOP_RIM_PEAK_T]（0.30）——
                // 顶边受光最强处在左上主光（225°）的投影侧，与 AGSL
                // DefaultHighlight 同一光源，不再「居中发光」。
                val rimHeightPx = 1.dp.toPx()
                val rimWidth = size.width
                if (rimWidth > 0f && edgeGlow > 0f) {
                    drawRect(
                        brush = Brush.horizontalGradient(
                            *arrayOf(
                                0f to edgeColor.copy(alpha = 0f),
                                TOP_RIM_PEAK_T to edgeColor.copy(
                                    alpha = edgeColor.alpha * edgeGlow,
                                ),
                                1f to edgeColor.copy(alpha = 0f),
                            ),
                            startX = rimWidth * TOP_RIM_SPAN_START_T,
                            endX = rimWidth * TOP_RIM_SPAN_END_T,
                        ),
                        size = Size(rimWidth, rimHeightPx),
                    )
                    // v0.11.22：真正的「边缘渐变高光」—— 沿胶囊轮廓扫一圈
                    // 渐变描边，让开关关闭时整条渐变边光与 1px 顶 rim 一起
                    // 消失。N-UI-007：停靠位置与权重改由 [resolveEdgeSweepStops]
                    // 从 225° 受光角推导（旧实现亮带在右缘 0.06/0.94，与
                    // AGSL 高光的左上主光相互打架 —— 同一块玻璃两个光源）。
                    val outline = shape.createOutline(size, layoutDirection, this)
                    drawOutline(
                        outline = outline,
                        brush = resolveRimSweepBrush(edgeColor),
                        style = Stroke(width = 1.4.dp.toPx()),
                        alpha = edgeGlow,
                    )
                }
            }
        }
    }

    Box(
        modifier = modifier
            .shadow(
                elevation = 12.dp,
                shape = shape,
                clip = false,
                ambientColor = palette.ambientShadowColor,
                spotColor = palette.spotShadowColor,
            )
            .graphicsLayer {
                this.shape = shape
                this.clip = true
            }
            .drawBackdrop(
                backdrop = effectiveBackdrop,
                shape = shapeBlock,
                effects = effectsBlock,
                highlight = highlightBlock,
                shadow = { null },
                innerShadow = innerShadowBlock,
                onDrawSurface = surfaceBlock,
            ),
        contentAlignment = Alignment.Center,
    ) {
        CompositionLocalProvider(LocalGlassNestingDepth provides nestingDepth + 1) {
            content()
        }
    }
}

/**
 * 边缘光颜色解析（v0.11.22）：按色温档位覆写 palette 的 rim 色，alpha 沿用
 * palette（明暗双档的受光强度不变，只换色相）。
 */
internal fun resolveEdgeColor(palette: AbyssGlassPalette, tint: AbyssEdgeTint): Color = when (tint) {
    AbyssEdgeTint.COLD -> palette.rimColor
    AbyssEdgeTint.WARM -> Color(0xFFFFC98A).copy(alpha = palette.rimColor.alpha)
    AbyssEdgeTint.AURORA -> Color(0xFF7DD8FF).copy(alpha = palette.rimColor.alpha)
}

// ── N-UI-007 · 光向统一：Canvas 轮廓光带的 225° 受光模型 ──────────────────
//
// 背景：N-UI-006 已把 AGSL 高光升级为 225° 方向性受光（左上主光 + 右下
// 环境补光），但 Canvas 绘制的两处轮廓光带（整栏 sweep 描边 / 液滴 4e
// 描边）仍是旧「右缘受光」模型（亮带在 0.06/0.94 两段）—— 同一块玻璃
// 上叠加两个互相打架的光源。本批把 Canvas 光带全部改为从同一受光角推导，
// 与 AGSL 高光同向；API 31/32（无 AGSL 高光档）由此免费获得方向性受光
// （技术调研截图结论：低版本降级为磨砂模糊时，受光感无需 AGSL）。

/** 受光法线角（N-UI-007）：AGSL DefaultHighlight 与 Canvas 光带共用的光源方向。 */
internal const val GLASS_LIGHT_ANGLE_DEG = 225f

/**
 * 光向角 → sweep 停靠位置。sweep 渐变 0f = 3 点钟起顺时针（0.25 = 6 点 /
 * 0.5 = 9 点 / 0.75 = 12 点），与屏幕坐标（y 向下）下数学角同向 ——
 * 225° 受光边缘（左上角）恰落在 t = 225 / 360 = 0.625。
 */
internal fun lightAngleToSweepT(angleDeg: Float): Float =
    (((angleDeg % 360f) + 360f) % 360f) / 360f

/** sweep 光带停靠点：t 位置 × 边缘光 alpha 系数（单测锚点，EdgeLightModelTest）。 */
internal data class RimSweepStop(val t: Float, val alphaScale: Float)

/** 左上主光峰值 / 相邻边次级亮带 / 对角环境补光的 alpha 权重。 */
internal const val RIM_SWEEP_PEAK_ALPHA = 0.90f
internal const val RIM_SWEEP_SECONDARY_ALPHA = 0.55f
internal const val RIM_SWEEP_AMBIENT_ALPHA = 0.38f

/**
 * 225° 受光模型的 sweep 停笛推导（N-UI-007）:
 *  - 主光峰位 = [GLASS_LIGHT_ANGLE_DEG] 映射（0.625，左上角）；
 *  - 次级亮带 = 峰位 ± 45°（相邻的左 / 顶两边中点）；
 *  - 环境补光 = 对角（右下角，AGSL DefaultHighlight 的 abs(dot) 对角亮线同源）；
 *  - 右上 / 底边两段无光（abs(dot) 模型下恒暗的两条边）；
 *  - 0f 与 1f 双端点归零，保证环回处（3 点钟）渐变连续。
 */
internal fun resolveEdgeSweepStops(): List<RimSweepStop> {
    val peak = lightAngleToSweepT(GLASS_LIGHT_ANGLE_DEG)
    val ambient = (peak + 0.5f) % 1f
    val secondaryLow = (peak + 0.875f) % 1f
    val secondaryHigh = (peak + 0.125f) % 1f
    val darkClock = (peak + 0.25f) % 1f
    val darkCounter = (peak + 0.625f) % 1f
    return listOf(
        RimSweepStop(0f, 0f),
        RimSweepStop(ambient, RIM_SWEEP_AMBIENT_ALPHA),
        RimSweepStop(darkCounter, 0f),
        RimSweepStop(secondaryLow, RIM_SWEEP_SECONDARY_ALPHA),
        RimSweepStop(peak, RIM_SWEEP_PEAK_ALPHA),
        RimSweepStop(secondaryHigh, RIM_SWEEP_SECONDARY_ALPHA),
        RimSweepStop(darkClock, 0f),
        RimSweepStop(1f, 0f),
    ).sortedBy { it.t }
}

/**
 * Canvas 轮廓光带刷（N-UI-007）：整栏 sweep 描边与液滴 4e 描边共用同一
 * 225° 受光模型 —— 光向单一事实源，两处先同步同调。center 缺省
 * （[androidx.compose.ui.geometry.Offset.Unspecified]），绘制期取绘制区域
 * 中心（旧实现两处都传矩形中心，语义等价）。
 */
internal fun resolveRimSweepBrush(edgeColor: Color): Brush = Brush.sweepGradient(
    *resolveEdgeSweepStops()
        .map { it.t to edgeColor.copy(alpha = edgeColor.alpha * it.alphaScale) }
        .toTypedArray(),
)

/** 顶部 1px rim 主光带峰位（N-UI-007：225° 左上主光的顶边投影，偏左不居中）。 */
internal const val TOP_RIM_PEAK_T = 0.30f

/** 顶 rim 渐变跨度（0.04 ~ 0.92，旧 0.1 ~ 0.9 收窄两端暗边）。 */
internal const val TOP_RIM_SPAN_START_T = 0.04f
internal const val TOP_RIM_SPAN_END_T = 0.92f

/**
 * 高光样式解析（N-UI-006 光学升级）：方向性镜面高光替代均匀描边光。
 *
 *  - [HighlightStyle.Default]（AGSL，API 33+）：受光法线 225°（左上主光 +
 *    右下环境补光，falloff 1.5 聚焦对角亮带）—— 对齐截图调研里 iOS 级
 *    液态玻璃库（Glasmio / AndroidLiquidGlassView）的「真实受光」卖点；
 *  - API 31/32：Default.createShader 返回 null → 纯色描边（即旧 Plain
 *    观感），降级链零额外代码；
 *  - BlendMode 沿用 palette 明暗分档（浅色 SrcOver 防过曝 / 深色 Plus），
 *    与旧 Plain 实现同源。
 */
internal fun resolveHighlightStyle(
    edgeColor: Color,
    palette: AbyssGlassPalette,
): HighlightStyle = HighlightStyle.Default(
    color = edgeColor,
    blendMode = palette.highlightBlendMode,
    // N-UI-007：受光角升格为共享常量 —— Canvas 轮廓光带（resolveEdgeSweepStops）
    // 从同一角度推导，AGSL 高光与 Canvas 光带永不再各自为政。
    angle = GLASS_LIGHT_ANGLE_DEG,
    falloff = 1.5f,
)
