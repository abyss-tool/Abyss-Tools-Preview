package com.abyss.tools.ui.paging

import android.animation.ValueAnimator
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.EdgeEffect
import androidx.core.animation.doOnEnd
import androidx.recyclerview.widget.RecyclerView
import com.abyss.tools.core.common.ElasticMath
import com.abyss.tools.core.common.PagingMotionTokens
import kotlin.math.abs

/**
 * 横向边界弹性工厂（N-UI-004 §8.5 解读 B / FR-013）：首 tab 继续右拖 /
 * 末 tab 继续左拖才生效（中间页横拖是正常分页）；注入方式 = 给 VP2 内部
 * RecyclerView 设置 edgeEffectFactory —— 经 `ViewPager2.getChildAt(0)
 * as RecyclerView` 取值并做类型校验，取不到则 fail-closed 关闭（降级为
 * 纯分页）。**禁止反射 RecyclerView 私有 mLeftGlow/mRightGlow**。
 *
 * 实现：自实现 onPull / onRelease / onAbsorb —— 对内容根（RecyclerView）
 * 施加 ≤ ELASTIC_HORIZONTAL_MAX_DP 的 translationX 与 ≤
 * ELASTIC_EDGE_TILT_DEG 的边界倾斜；API 31+ 的 stretch 语义不反射、
 * 不强用，26-30 与 31+ 同一手感（translation 兜底全版本一致，AC-035
 * 不反射红线）。回弹复用 ElasticMath 闭式解（与顶部弹性同一物理）。
 *
 * 不调 super 的 onXxx（基类只驱动 glow/stretch 绘制态，本效果零绘制，
 * translation/rotation 由 View 属性失效自行重绘）。
 */
class AbyssEdgeEffectFactory : RecyclerView.EdgeEffectFactory() {

    override fun createEdgeEffect(view: RecyclerView, direction: Int): EdgeEffect =
        AbyssEdgeEffect(view, direction)
}

/**
 * 单侧边界效果：位移方向由 [direction] 决定（LEFT = 首 tab 边界拖右，
 * RIGHT = 末 tab 边界拖左）。
 */
private class AbyssEdgeEffect(
    host: RecyclerView,
    private val direction: Int,
) : EdgeEffect(host.context) {

    private val host: View = host
    private val density = host.resources.displayMetrics.density
    private val maxPx = PagingMotionTokens.ELASTIC_HORIZONTAL_MAX_DP * density
    private val tiltMaxDeg = PagingMotionTokens.ELASTIC_EDGE_TILT_DEG

    /** 当前位移（px，> 0 = 内容跟手偏移量）。 */
    private var offsetPx = 0f
    private var releaseAnimator: ValueAnimator? = null

    override fun onPull(deltaDistance: Float) {
        onPull(deltaDistance, 0.5f)
    }

    override fun onPull(deltaDistance: Float, displacement: Float) {
        releaseAnimator?.cancel()
        releaseAnimator = null
        // deltaDistance 以「内容宽度」为 1 单位（EdgeEffect 语义）—— 折算 px
        val deltaPx = deltaDistance * host.width * 0.5f
        offsetPx = (offsetPx + abs(deltaPx)).coerceIn(0f, maxPx)
        applyTransform()
    }

    override fun onRelease() {
        if (offsetPx <= 0f) {
            resetTransform()
            return
        }
        springBack(velocityPxPerSec = 0f)
    }

    override fun onAbsorb(velocity: Int) {
        // fling 撞边界：速度转弹簧初速（px/s；量纲取绝对值沿当前边界回弹）
        if (offsetPx <= 0f) offsetPx = maxPx * 0.25f
        springBack(velocityPxPerSec = velocity.toFloat())
    }

    private fun springBack(velocityPxPerSec: Float) {
        releaseAnimator?.cancel()
        val initialDp = offsetPx / density
        val velocityDpPerSec = (abs(velocityPxPerSec) / density).coerceIn(0f, 4000f)
        val settleSec = ElasticMath.springSettleDurationSec(initialDp, velocityDpPerSec)
        if (settleSec <= 0f) {
            resetTransform()
            return
        }
        val animator = ValueAnimator.ofFloat(ElasticMath.TIME_ORIGIN_SEC, settleSec)
        // 派生时长 = 闭式解收敛上界（非硬编码动效数值，DC-020 纪律）
        animator.duration = (settleSec * 1000f).toLong()
        animator.interpolator = LinearInterpolator()
        animator.addUpdateListener { animation ->
            val elapsed = animation.animatedValue as Float
            offsetPx = ElasticMath.springDisplacement(elapsed, initialDp, velocityDpPerSec) * density
            applyTransform()
        }
        animator.doOnEnd { resetTransform() }
        releaseAnimator = animator
        animator.start()
    }

    private fun resetTransform() {
        releaseAnimator?.cancel()
        releaseAnimator = null
        offsetPx = 0f
        applyTransform()
    }

    private fun applyTransform() {
        // LEFT 边界：内容跟手右移；RIGHT 边界：内容跟手左移
        val sign = if (direction == RecyclerView.EdgeEffectFactory.DIRECTION_LEFT) 1f else -1f
        host.translationX = sign * offsetPx
        // 边界倾斜（≤ ELASTIC_EDGE_TILT_DEG，随位移线性渐近；0 位移即 0 倾斜）
        val fraction = if (maxPx > 0f) (offsetPx / maxPx).coerceIn(0f, 1f) else 0f
        host.rotationY = sign * tiltMaxDeg * fraction
    }
}
