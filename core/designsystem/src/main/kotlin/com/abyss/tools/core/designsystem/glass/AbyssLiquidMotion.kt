package com.abyss.tools.core.designsystem.glass

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 液滴运动状态 —— 「滑动时边缘渐变光」的单一驱动源。
 *
 * 设计要点（全部来自实机复刻教训，改动前务必读）：
 *
 * 1. **一个连续索引驱动所有视觉**：visualIndex 是浮点而非整数。液滴位移、
 *    图标对齐、拉伸、流光中心、按压体积全部由它派生，避免各层动画不同拍。
 *    参考 PrismalAGSL / LiquidGlassBar 的 DampedDragAnimation 复盘。
 * 2. **状态只在 draw / graphicsLayer 阶段读取**：本类对外只暴露 State<T>，
 *    组件绝不把 .value 读进 Composable 函数体（否则 60~120fps 重组）。
 *    官方 Compose 性能指南明确要求 lambda-based modifier 做阶段延迟。
 * 3. **静止不跑任何循环动画**：常驻底栏做无限缓动高光会让背景每帧重录，
 *    Convx 实测约 45fps 全屏重采样、耗电 ~400mA，最终把高光角度冻结在中点。
 *    本类只在拖动 / 切 tab / 显式滚动相位更新时变值，静止时零 invalidate。
 * 4. **速度只驱动流光；液滴形状永不拉伸（2026-12-11 变更）**：velocity
 *    归一化到 [-1,1]，stretch = |velocity| 只决定光带被「甩」到后方的
 *    距离与展宽（4d 流光 / AGSL uStretch）—— 不再参与任何 scaleX/scaleY
 *    形变（旧「横向拉长 1.34×」即用户反馈的「拖动会拉长」，已下线）；
 *    **松手不再按速度外推**（旧 `projected = index + velocity * 0.4`
 *    的动量甩档已删除）—— target = round(当前连续索引)，快甩不越档，
 *    吸附 spring 阻尼 0.9（小幅、无甩动）。取消（手势打断 / 系统返回）
 *    保守回到 fromIndex，不提交路由。
 */
@Stable
class AbyssLiquidMotion internal constructor(
    initialIndex: Float,
    /** 档位数（只读暴露：吸附目标的索引钳制上界）。 */
    val itemCount: Int,
    private val scope: CoroutineScope,
) {
    private val indexAnim = Animatable(initialIndex)
    private val pressAnim = Animatable(0f)
    private val stretchAnim = Animatable(0f)
    private val velocityAnim = Animatable(0f)

    // Animatable.value 本身由 snapshot state 支撑 —— 经轻量 State 包装暴露
    // （本 Compose 版本无 Animatable.asState() 扩展）：draw / graphicsLayer
    // 阶段读取时照常注册快照观察，draw 失效语义不变。
    private fun <T> stateOf(read: () -> T): State<T> = object : State<T> {
        override val value: T get() = read()
    }

    /** 连续选中位置（0 .. itemCount-1），draw 阶段读取。 */
    val visualIndex: State<Float> = stateOf { indexAnim.value }

    /** 按压体积 0..1，拖动 / 按下时膨胀。 */
    val press: State<Float> = stateOf { pressAnim.value }

    /** 横向拉伸 0..1，由速度驱动，松手回弹。 */
    val stretch: State<Float> = stateOf { stretchAnim.value }

    /** 归一化拖动速度 -1..1，决定流光偏向哪一侧。 */
    val velocity: State<Float> = stateOf { velocityAnim.value }

    /** 列表滚动相位（可选接线），量化后再传入，避免每像素 invalidate。 */
    private val _scrollPhase = mutableFloatStateOf(0f)
    val scrollPhase: State<Float> get() = _scrollPhase

    /** 拖动中标志：阻止外部 selectedIndex 回灌打断手势。 */
    private val _isDragging = mutableStateOf(false)
    val isDragging: State<Boolean> get() = _isDragging

    /**
     * 吸附中标志（N-UI-003 R05）：松手 → 吸附 spring 跑完的窗口。
     * 该窗口内外部 selectedIndex 仍不回灌（回灌会与吸附弹簧抢同一个
     * Animatable，液滴先弹回旧档再修正）；页面预览层凭它保持到收敛。
     */
    private val _isSettling = mutableStateOf(false)
    val isSettling: State<Boolean> get() = _isSettling

    /** 拖动起点档（整数）：cancelDrag 的保守回位目标（不提交路由）。 */
    private val _dragFromIndex = mutableIntStateOf(initialIndex.roundToInt().coerceIn(0, (itemCount - 1).coerceAtLeast(0)))
    val dragFromIndex: State<Int> get() = _dragFromIndex

    /** 拖动事件串行化：pointerInput 每帧回调都 launch 会并发 snapTo 同一 Animatable。 */
    private var dragJob: kotlinx.coroutines.Job? = null

    /** 吸附动画串行化：连续 endDrag / select 不并发抢 indexAnim。 */
    private var settleJob: kotlinx.coroutines.Job? = null

    private val maxIndex: Float get() = (itemCount - 1).coerceAtLeast(0).toFloat()

    /**
     * 外部 selectedIndex 变化时平滑滑过去（单一事实源，不在手势里改路由）。
     *
     * N-UI-003 R05 / §5.5：spring 阻尼 0.78 → 0.9 —— 小幅、无甩动，
     * 与「停哪落哪」的吸附语义同款手感。
     */
    fun select(index: Int) {
        settleJob?.cancel()
        settleJob = scope.launch {
            indexAnim.animateTo(
                index.coerceIn(0, itemCount - 1).toFloat(),
                spring(dampingRatio = 0.9f, stiffness = 420f),
            )
        }
    }

    fun onPress() {
        scope.launch { pressAnim.animateTo(1f, tween(90)) }
    }

    fun beginDrag() {
        _isDragging.value = true
        // R05：记录拖动起点档 —— cancelDrag 保守回位目标
        _dragFromIndex.intValue = indexAnim.value.roundToInt().coerceIn(0, itemCount - 1)
        dragJob?.cancel()
        dragJob = null
        onPress()
    }

    /**
     * 拖动增量（单位：tab 个数）与速度（px/s）。
     * 用 snapTo 而非 animateTo：手势期间液滴必须黏手，不能有弹簧滞后。
     */
    fun onDrag(deltaIndex: Float, velocityPxPerSec: Float, tabWidthPx: Float) {
        val target = (indexAnim.value + deltaIndex).coerceIn(0f, maxIndex)
        val normalized = (velocityPxPerSec / (tabWidthPx * 6f)).coerceIn(-1f, 1f)
        dragJob?.cancel()
        dragJob = scope.launch {
            indexAnim.snapTo(target)
            velocityAnim.snapTo(normalized)
            stretchAnim.snapTo((abs(normalized) * 0.9f + 0.12f).coerceIn(0f, 1f))
        }
    }

    /**
     * 松手：吸附 + 提交路由（N-UI-003 R05 重写）。
     *
     *  - **禁用动量外推**：target = round(当前连续索引)，快甩不越档
     *    （旧 `velocity * 0.4` 外推与「停在哪就落哪」直接冲突，已删除）；
     *  - 拉伸 / 速度 / 按压三项并行回弹，index 吸附 spring（阻尼 0.9）；
     *  - [onSettle] 在**吸附动画收尾**时才回调 —— 页面预览层与液滴同步
     *    收敛后再 selectTab，预览不闪回旧页（R05 §5.4 状态机 SETTLING 态）。
     */
    fun endDrag(onSettle: (Int) -> Unit) {
        _isDragging.value = false
        dragJob?.cancel()
        dragJob = null
        val target = indexAnim.value.roundToInt().coerceIn(0, itemCount - 1)
        _isSettling.value = true
        settleJob?.cancel()
        settleJob = scope.launch {
            launch { stretchAnim.animateTo(0f, spring(0.70f, 300f)) }
            launch { velocityAnim.animateTo(0f, spring(0.70f, 260f)) }
            launch { pressAnim.animateTo(0f, tween(180)) }
            indexAnim.animateTo(target.toFloat(), spring(dampingRatio = 0.9f, stiffness = 420f))
            _isSettling.value = false
            onSettle(target)
        }
    }

    /**
     * 取消：保守回 [dragFromIndex]（拖动起点档），不提交路由 —— 手势被打断
     * （系统返回 / 新手势抢占）时用户意图不可判定，回起点是最不惊讶的落点。
     */
    fun cancelDrag() {
        _isDragging.value = false
        dragJob?.cancel()
        dragJob = null
        scope.launch {
            launch { stretchAnim.animateTo(0f, spring(0.70f, 300f)) }
            launch { velocityAnim.animateTo(0f, spring(0.70f, 260f)) }
            launch { pressAnim.animateTo(0f, tween(180)) }
        }
        select(_dragFromIndex.intValue)
    }

    /**
     * 可选：列表滚动相位。调用方应把滚动量量化（例如每 24dp 一档 / 3° 一档）
     * 后再传入，别把 firstVisibleItemScrollOffset 原样灌进来。
     */
    fun updateScrollPhase(phase: Float) {
        _scrollPhase.floatValue = phase.coerceIn(-1f, 1f)
    }
}

@Composable
fun rememberAbyssLiquidMotion(
    selectedIndex: Int,
    itemCount: Int,
): AbyssLiquidMotion {
    val scope = rememberCoroutineScope()
    // selectedIndex 只作初始动画起点：key 里绝不能带它，否则每次切 tab 都
    // 重建整个 motion（弹簧从头开始，拖动状态被清空）。
    val motion = remember(itemCount, scope) {
        AbyssLiquidMotion(selectedIndex.toFloat(), itemCount, scope)
    }
    val currentSelected by rememberUpdatedState(selectedIndex)

    // 外部状态 → 内部动画；拖动 / 吸附中不回灌（手势与吸附优先），松手
    // 收敛后由 select / endDrag 收口。N-UI-003 R05：isSettling 窗口内
    // 同样不回灌 —— 外部 selectedIndex 还是旧档，回灌会与吸附弹簧抢
    // indexAnim（液滴先弹回旧档再修正的实机退化）。
    LaunchedEffect(motion.isDragging.value, motion.isSettling.value, currentSelected) {
        if (!motion.isDragging.value && !motion.isSettling.value) motion.select(currentSelected)
    }
    return motion
}
