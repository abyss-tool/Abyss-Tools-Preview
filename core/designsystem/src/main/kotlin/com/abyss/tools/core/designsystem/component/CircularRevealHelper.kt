package com.abyss.tools.core.designsystem.component

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.view.View
import android.view.ViewAnimationUtils
import androidx.core.view.doOnPreDraw
import kotlin.math.hypot

/**
 * 传统 View 体系圆形揭示基建（N-ANIM-001 动画二 · View 侧标准范式）。
 *
 * 视觉与 Compose 侧（[AbyssCircularRevealState]）同语义：以点击位置为
 * 圆心、半径 0 → 斜对角线水波式扩散；`revealExit` 逆向收缩 —— 返回键
 * 「先播逆动画、收尾再销毁页面」的完整范式见文末 KDoc 示例。
 *
 * 生命周期安全（挂即动画、离即回收）：
 *  - 未 attach 的视图直接回调 [onEnd] 不启动（无窗口令牌无法上屏）；
 *  - detach 即 cancel（addOnAttachStateChangeListener 自摘）—— 页面
 *    销毁途中动画不残留、回调不空指针（listener 只持有 View 弱语义，
 *    与视图同生命周期，非静态持有）；
 *  - onEnd 恰好触发一次（含取消路径）。
 *
 * 时长常量随本基建文件登记（与 Motion.kt 的 ENTRANCE_STAGGER_STEP_MS
 * 同款先例：token 定义层合法持有；业务侧禁止自写时长）。
 */
object CircularRevealHelper {

    /** 进入扩散时长（水波式覆盖全屏）。 */
    const val REVEAL_ENTER_DURATION_MS = 340L

    /** 逆收缩时长（收回原点，稍快于进入 —— 返回不等人）。 */
    const val REVEAL_EXIT_DURATION_MS = 260L

    /** 全覆盖半径：屏幕宽高斜对角线（任意圆心位置均覆盖）。 */
    fun maxRadius(width: Float, height: Float): Float = hypot(width, height)

    /**
     * 进入扩散：目标视图**渲染完成后**（doOnPreDraw）才启动 —— 避免透明
     * 主题 Activity 首帧白闪（规格红线：先渲染后动画）。圆心 [cx]/[cy] 为
     * 视图**本地坐标系**像素整数（ViewAnimationUtils 同口径；Activity A →
     * B 传屏坐标时由调用方换算，见文末范式）。返回 Animator 供调用方
     * 主动 cancel；未 attach 直接 onEnd。
     */
    fun revealEnter(
        view: View,
        cx: Int,
        cy: Int,
        duration: Long = REVEAL_ENTER_DURATION_MS,
        onEnd: (() -> Unit)? = null,
    ): Animator? {
        if (!view.isAttachedToWindow) {
            onEnd?.invoke()
            return null
        }
        val animator = ViewAnimationUtils.createCircularReveal(
            view,
            cx,
            cy,
            0f,
            maxRadius(view.width.toFloat(), view.height.toFloat()),
        )
        animator.duration = duration
        bindLifecycle(view, animator, onEnd)
        // 目标渲染完成再启动（doOnPreDraw = 首帧绘制前，零闪烁窗口）
        view.doOnPreDraw {
            if (view.isAttachedToWindow) animator.start() else onEnd?.invoke()
        }
        return animator
    }

    /**
     * 逆收缩：半径收缩回 0 后回调 [onEnd]（返回键语义 —— 先播逆动画、
     * 收尾再 finish()，页面在动画结束前保持完整可见）。
     */
    fun revealExit(
        view: View,
        cx: Int,
        cy: Int,
        duration: Long = REVEAL_EXIT_DURATION_MS,
        onEnd: (() -> Unit)? = null,
    ): Animator? {
        if (!view.isAttachedToWindow) {
            onEnd?.invoke()
            return null
        }
        val animator = ViewAnimationUtils.createCircularReveal(
            view,
            cx,
            cy,
            maxRadius(view.width.toFloat(), view.height.toFloat()),
            0f,
        )
        animator.duration = duration
        bindLifecycle(view, animator, onEnd)
        animator.start()
        return animator
    }

    /** 绑定视图生命周期：detach 即 cancel；onEnd 恰好一次（含取消）。 */
    private fun bindLifecycle(view: View, animator: Animator, onEnd: (() -> Unit)?) {
        var ended = false
        val detachCancel = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit
            override fun onViewDetachedFromWindow(v: View) {
                animator.cancel()
            }
        }
        animator.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                if (ended) return
                ended = true
                view.removeOnAttachStateChangeListener(detachCancel)
                onEnd?.invoke()
            }
        })
        view.addOnAttachStateChangeListener(detachCancel)
    }
}

/*
 * ── Activity A → B 完整范式（KDoc 载体，随基建落库）───────────────────
 *
 * A 侧（点击坐标用 MotionEvent rawX/rawY 换算为目标视图本地坐标）：
 *
 *     card.setOnTouchListener { v, event ->
 *         if (event.action != MotionEvent.ACTION_UP) return@setOnTouchListener false
 *         // rawX/rawY 是屏幕绝对坐标 → 减去目标视图在屏上的原点得本地
 *         //（ViewAnimationUtils 圆心口径：像素整数）
 *         val loc = IntArray(2).also { v.getLocationOnScreen(it) }
 *         val cx = (event.rawX - loc[0]).toInt()
 *         val cy = (event.rawY - loc[1]).toInt()
 *         startActivity(
 *             Intent(this, DetailActivity::class.java)
 *                 .putExtra("reveal_cx", cx)
 *                 .putExtra("reveal_cy", cy),
 *         )
 *         false
 *     }
 *
 * B 侧（透明主题 —— 沿用 Theme.Abyss.Translucent：windowIsTranslucent +
 *     透明背景，Manifest 注册 android:theme="@style/Theme.Abyss.Translucent"）：
 *
 *     class DetailActivity : AppCompatActivity() {
 *         private val cx by lazy { intent.getIntExtra("reveal_cx", 0) }
 *         private val cy by lazy { intent.getIntExtra("reveal_cy", 0) }
 *
 *         override fun onCreate(savedInstanceState: Bundle?) {
 *             super.onCreate(savedInstanceState)
 *             setContentView(R.layout.activity_detail)  // 根视图透明背景
 *             // 目标渲染完成后再启动（doOnPreDraw 内部兜底，不闪烁）
 *             CircularRevealHelper.revealEnter(root, cx, cy)
 *         }
 *
 *         override fun onBackPressed() {
 *             // 返回逆收缩：先播逆动画、收尾再销毁（生命周期安全兜底：
 *             // detach 自动 cancel，收尾回调仍恰好一次）
 *             CircularRevealHelper.revealExit(root, cx, cy) { finish() }
 *         }
 *     }
 */
