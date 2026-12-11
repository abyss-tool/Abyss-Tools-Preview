package com.abyss.tools.core.designsystem.component

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import com.abyss.tools.core.designsystem.theme.LocalMonoTheme
import kotlin.math.hypot

/**
 * 点击处圆形揭示基建（N-ANIM-001 动画二 · Compose 生产链路）。
 *
 * 视觉：详情页内容以**点击位置**为圆心、半径 0 → 屏幕斜对角线水波式
 * 扩散进入（内容伴随淡入）；返回时逆向收缩回原点击点（由宿主壳在
 * pop 转场期间驱动 [AbyssCircularRevealState.shrink]）。
 *
 * N-ANIM-002：本修饰符是卡片 → 详情视觉连续性的**唯一承接方**（容器
 * 变换 / 共享元素已随「零飞行」规格全链路下线）。纪律：
 *  - 动效 spec 一律由调用方从 `MaterialTheme.motionScheme` 取
 *    （ui_token_lint T3a/T3b 红线，本文件零自写 tween/spring）；
 *  - 四重降级 —— active=false / 系统移除动画 / Mono 档 / 缺圆心时
 *    修饰符原样返回（零裁剪零开销，页面全显）；
 *  - draw 阶段读值：fraction 经 Animatable 状态驱动仅 invalidate 绘制
 *    层，动画全程零重组（对齐 entranceStagger 纪律）。
 *
 * 坐标系约定：[AbyssCircularRevealState.center] 与
 * [LocalCircularRevealOrigin] 均为**组合根坐标系**（positionInRoot）；
 * 本修饰符绘制时按宿主自身 positionInRoot 换算本地圆心 —— 不依赖
 * 「内容层铺满根」的布局巧合。
 */

/** 壳提供的点击圆心槽（MutableState：capture 侧写、会话侧读清）；null = 未接线。 */
val LocalCircularRevealOrigin = compositionLocalOf<MutableState<Offset?>?> { null }

/**
 * 圆形揭示会话状态：fraction ∈ [0,1]（0 = 全隐，1 = 全显），半径由
 * 绘制侧实时取宿主尺寸斜对角线（窗口折叠 / 旋转自动跟随，无需重算）。
 *
 * `expand/shrink` 由宿主协程驱动（LaunchedEffect / rememberCoroutineScope）
 * —— 协程取消即中断（转场 / 页面销毁零 NPE 零泄漏，Animatable 语义）；
 * 中断后续跑从当前值继续（快速往返无跳变）。
 */
@Stable
class AbyssCircularRevealState internal constructor() {

    internal val fraction = Animatable(0f)

    /** 揭示圆心（组合根坐标系），会话建立时由壳写入。 */
    var center by mutableStateOf(Offset.Zero)

    /** 当前进度（draw 阶段读值零重组）。 */
    val current: Float get() = fraction.value

    /** 半径扩散：0 → 1（水波式进入）。 */
    suspend fun expand(spec: AnimationSpec<Float>) {
        fraction.animateTo(1f, spec)
    }

    /** 半径收缩：当前 → 0（逆收缩回原点）。 */
    suspend fun shrink(spec: AnimationSpec<Float>) {
        fraction.animateTo(0f, spec)
    }

    /**
     * 会话终止：进度瞬归零（非动画路径 —— selectTab / push 非会话屏时
     * 由壳调用，残留 fraction=1 会让下一次会话无水波直接全显）。
     */
    suspend fun reset() {
        fraction.snapTo(0f)
    }
}

@Composable
fun rememberAbyssCircularRevealState(): AbyssCircularRevealState =
    remember { AbyssCircularRevealState() }

/**
 * 圆形裁剪修饰符：active 时以 [state.center] 为圆心、半径 = fraction ×
 * 斜对角线裁剪内容，并随 fraction 淡入 —— fraction = 0 时不绘制任何
 * 内容（首帧全隐，待扩散启动，杜绝闪烁）。
 *
 * 四重降级（active / reducedMotion / Mono / 未接线）→ 原样返回。
 * 挂载顺序：尺寸修饰符之后、sharedBounds / 背景之前（裁剪作用于
 * 整个屏幕内容槽）。
 */
@Composable
fun Modifier.abyssCircularReveal(
    state: AbyssCircularRevealState,
    active: Boolean,
): Modifier {
    if (!active) return this
    if (rememberReducedMotion()) return this
    if (LocalMonoTheme.current) return this
    var hostOrigin by remember { mutableStateOf(Offset.Zero) }
    val circlePath = remember { Path() }
    return this
        .onGloballyPositioned { hostOrigin = it.positionInRoot() }
        // 内容淡入随 fraction（graphicsLayer draw 阶段读值，零重组）
        .graphicsLayer { alpha = state.current.coerceIn(0f, 1f) }
        .drawWithContent {
            val f = state.current
            if (f <= 0f) return@drawWithContent
            // 圆心 root → 本地（不依赖内容层铺满根的布局巧合）
            val c = state.center - hostOrigin
            // 全覆盖半径：斜对角线（任意圆心位置均覆盖全屏）
            val radius = f * hypot(size.width, size.height)
            if (radius <= 0f) return@drawWithContent
            circlePath.reset()
            // Path 无 addCircle —— 圆 = 特殊椭圆：Rect(center, radius) 正圆裁剪
            circlePath.addOval(Rect(center = c, radius = radius))
            clipPath(circlePath) { this@drawWithContent.drawContent() }
        }
}

/**
 * 点击圆心捕获（来源卡挂载，签名零改动）：passive 手势监听 ——
 * `awaitFirstDown(requireUnconsumed = false)` 只观察不消费，不干扰
 * `clickable` / `pressScale` / 滚动手势（事件继续沿修饰符链传递）；
 * down 点（卡片本地）+ 卡片 positionInRoot → 组合根坐标写入
 * [LocalCircularRevealOrigin]。
 *
 * 未接线（null，预览 / 分页壳独立组合树）→ 原样返回，零开销。
 * 滚动列表中 down 未成 tap 的情形只更新 origin 不 push，无害
 * （下一次真实点击覆盖）。
 */
@Composable
fun Modifier.revealOriginCapture(): Modifier {
    val origin = LocalCircularRevealOrigin.current ?: return this
    var cardOrigin by remember { mutableStateOf(Offset.Zero) }
    return this
        .onGloballyPositioned { cardOrigin = it.positionInRoot() }
        .pointerInput(origin) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                origin.value = cardOrigin + down.position
            }
        }
}
