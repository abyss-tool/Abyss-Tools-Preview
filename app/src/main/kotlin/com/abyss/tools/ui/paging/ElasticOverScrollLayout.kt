package com.abyss.tools.ui.paging

import android.animation.ValueAnimator
import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import androidx.core.animation.doOnEnd
import androidx.core.view.NestedScrollingParent3
import androidx.core.view.ViewCompat
import com.abyss.tools.core.common.ElasticMath
import com.abyss.tools.core.common.PagingMotionTokens
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.min

/**
 * 顶部弹性滚动容器（N-UI-004 §8.1 解读 A / FR-011 / AC-031）：
 * NestedScrollingParent3 —— 只在「垂直 + 内容已到顶 + 下拉」时把未消费
 * 滚动转成阻尼位移（ElasticMath.offsetOf 渐近上限），松手按弹簧闭式解
 * 回 0（ValueAnimator 只做插值驱动，物理在 core:common，不引
 * dynamicanimation —— D6）。
 *
 * 手势仲裁（§8.6）：只认垂直轴（方向锁语义由「仅垂直轴参与」结构性
 * 保证），横向永远留给 VP2 分页，绝不吞（AC-032）；Compose 页面的
 * overscroll 经 tab 根部的 rememberNestedScrollInteropConnection 上抛到
 * 本容器（§8.3）。
 *
 * 接口三代齐全（NSP1 无 type / NSP2 带 type / NSP3 带 consumed，与
 * CoordinatorLayout 同构）：无 type 变体以 TYPE_TOUCH 委派，6 参
 * onNestedScroll 以零长 consumed 数组委派 7 参 —— 分发方（ViewParentCompat
 * / interop connection）无论走哪一代都收敛到同一物理。
 *
 * 底部边界不产生弹性；motionEnabled = false（reducedMotion / Mono /
 * SafeMode / LowRam，FR-021）时整体直通、零形变。
 */
class ElasticOverScrollLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : FrameLayout(context, attrs), NestedScrollingParent3 {

    /** 当前弹性位移（px，> 0 = 内容被拉下）。 */
    private var elasticOffsetPx = 0f

    /** 手指累计原始位移（px，喂阻尼函数的 raw 输入）。 */
    private var rawAccumPx = 0f

    /** 弹簧回弹驱动（闭式解采样）。 */
    private var springAnimator: ValueAnimator? = null

    /** 动效总闸（FR-021：任一降级命中即关）。 */
    private var motionEnabled = true

    /** 当前 tab 是否声明可刷新（D5：可刷新页整体让位页面内 PullToRefreshBox）。 */
    private var refreshable = false

    private val density = resources.displayMetrics.density
    private val maxOffsetPx = PagingMotionTokens.ELASTIC_MAX_OFFSET_DP * density

    /** 动效总闸（false 时即刻复位形变，直通一切滚动）。 */
    fun setMotionEnabled(enabled: Boolean) {
        motionEnabled = enabled
        if (!enabled) cancelStretch()
    }

    /** 当前 tab 契约刷新声明（切页时由 NavLinkController 更新）。 */
    fun setRefreshable(value: Boolean) {
        refreshable = value
    }

    // ── NSP2（带 type）：主实现 ───────────────────────────────────────

    override fun onStartNestedScroll(child: View, target: View, axes: Int, type: Int): Boolean {
        // 方向锁（FR-014）：只接垂直轴 —— 横向永远留给 VP2 分页（AC-032）；
        // 动效关闭档不参与嵌套滚动（直通，零形变）。
        return PagingMotionTokens.ELASTIC_ENABLED && motionEnabled &&
            (axes and ViewCompat.SCROLL_AXIS_VERTICAL) != 0
    }

    override fun onNestedScrollAccepted(child: View, target: View, axes: Int, type: Int) {
        // 新手势开始：停掉在途回弹，形变保持现值由手指接管
        springAnimator?.cancel()
        springAnimator = null
    }

    override fun onStopNestedScroll(target: View, type: Int) {
        releaseSpring()
    }

    override fun onNestedPreScroll(target: View, dx: Int, dy: Int, consumed: IntArray, type: Int) {
        // 手指回推（dy < 0）且仍有形变：先回收到 0，再让页面正常滚动
        if (dy < 0 && elasticOffsetPx > 0f && motionEnabled) {
            relaxPreScroll(dy, consumed)
        }
    }

    override fun onNestedScroll(
        target: View,
        dxConsumed: Int,
        dyConsumed: Int,
        dxUnconsumed: Int,
        dyUnconsumed: Int,
        type: Int,
    ) {
        // NSP2 六参变体：无 consumed 出参 —— 以本地数组走同一物理
        onNestedScroll(
            target, dxConsumed, dyConsumed, dxUnconsumed, dyUnconsumed, type,
            IntArray(2),
        )
    }

    override fun onNestedScroll(
        target: View,
        dxConsumed: Int,
        dyConsumed: Int,
        dxUnconsumed: Int,
        dyUnconsumed: Int,
        type: Int,
        consumed: IntArray,
    ) {
        // 内容已到顶 + 继续下拉（dyUnconsumed > 0）→ 弹性形变（FR-011）；
        // 可刷新页整体让位（ElasticRefreshGate / D5 实施修正）。
        if (dyUnconsumed > 0 && motionEnabled && ElasticRefreshGate.shouldConsumePull(refreshable)) {
            rawAccumPx += dyUnconsumed
            val targetPx = ElasticMath.offsetOf(rawAccumPx / density) * density
            val absorbed = (targetPx - elasticOffsetPx).toInt().coerceAtLeast(0)
            elasticOffsetPx = targetPx
            consumed[1] += min(absorbed, dyUnconsumed)
            applyTranslation()
        }
    }

    // ── NSP1（无 type）：TYPE_TOUCH 委派 ──────────────────────────────

    override fun onStartNestedScroll(child: View, target: View, axes: Int): Boolean =
        onStartNestedScroll(child, target, axes, ViewCompat.TYPE_TOUCH)

    override fun onNestedScrollAccepted(child: View, target: View, axes: Int) =
        onNestedScrollAccepted(child, target, axes, ViewCompat.TYPE_TOUCH)

    override fun onStopNestedScroll(target: View) =
        onStopNestedScroll(target, ViewCompat.TYPE_TOUCH)

    override fun onNestedScroll(
        target: View,
        dxConsumed: Int,
        dyConsumed: Int,
        dxUnconsumed: Int,
        dyUnconsumed: Int,
    ) {
        onNestedScroll(target, dxConsumed, dyConsumed, dxUnconsumed, dyUnconsumed, ViewCompat.TYPE_TOUCH)
    }

    override fun onNestedPreScroll(target: View, dx: Int, dy: Int, consumed: IntArray) =
        onNestedPreScroll(target, dx, dy, consumed, ViewCompat.TYPE_TOUCH)

    override fun onNestedFling(target: View, velocityX: Float, velocityY: Float, consumed: Boolean): Boolean {
        // 子已消费的 fling 不截获（本层只在形变未清零时于 preFling 收弹簧）
        return false
    }

    override fun onNestedPreFling(target: View, velocityX: Float, velocityY: Float): Boolean {
        if (elasticOffsetPx > 0f && motionEnabled) {
            releaseSpring(velocityY)
            return true // 甩动能量交给弹簧，不让页面带着形变惯性滚动
        }
        return false
    }

    // ── 弹性物理（§8.2）─────────────────────────────────────────────

    /** 手指回推回收（dy < 0）：形变优先归零，余额交还页面正常滚动。 */
    private fun relaxPreScroll(dy: Int, consumed: IntArray) {
        val relaxPx = min(elasticOffsetPx, -dy.toFloat())
        elasticOffsetPx -= relaxPx
        rawAccumPx = rawInversePx()
        consumed[1] += -relaxPx.toInt()
        applyTranslation()
    }

    /** 弹簧回弹（§8.2 闭式解）。 */
    private fun releaseSpring(velocityPxPerSec: Float = 0f) {
        if (elasticOffsetPx <= 0f) {
            cancelStretch()
            return
        }
        springAnimator?.cancel()
        val initialDp = elasticOffsetPx / density
        // 速度钳制（防 fling 竞速把闭式解推到天文数字）
        val velocityDpPerSec = (velocityPxPerSec / density).coerceIn(-4000f, 4000f)
        val settleSec = ElasticMath.springSettleDurationSec(initialDp, velocityDpPerSec)
        if (settleSec <= 0f) {
            cancelStretch()
            return
        }
        val animator = ValueAnimator.ofFloat(ElasticMath.TIME_ORIGIN_SEC, settleSec)
        // 派生时长 = 闭式解收敛上界（非硬编码动效数值，DC-020 纪律）
        animator.duration = (settleSec * 1000f).toLong()
        animator.interpolator = LinearInterpolator()
        animator.addUpdateListener { animation ->
            val elapsed = animation.animatedValue as Float
            elasticOffsetPx = ElasticMath.springDisplacement(elapsed, initialDp, velocityDpPerSec) * density
            applyTranslation()
        }
        animator.doOnEnd { cancelStretch() }
        springAnimator = animator
        animator.start()
    }

    /** 形变清零（含 raw 累计与在途动画）。 */
    private fun cancelStretch() {
        springAnimator?.cancel()
        springAnimator = null
        elasticOffsetPx = 0f
        rawAccumPx = 0f
        applyTranslation()
    }

    /** 阻尼函数反演回 raw 累计（回收形变时保持续拉手感连续）。 */
    private fun rawInversePx(): Float {
        val maxDp = PagingMotionTokens.ELASTIC_MAX_OFFSET_DP
        val offsetDp = elasticOffsetPx / density
        if (offsetDp <= 0f) return 0f
        val ratio = (offsetDp / maxDp).coerceIn(1e-6f, 1f - 1e-6f)
        return (-maxDp * PagingMotionTokens.ELASTIC_RESISTANCE * ln(1f - ratio)) * density
    }

    private fun applyTranslation() {
        // 形变作用于内容根（translationY，只拉不推，渐近上限钳制）
        translationY = abs(elasticOffsetPx).coerceAtMost(maxOffsetPx)
    }
}
