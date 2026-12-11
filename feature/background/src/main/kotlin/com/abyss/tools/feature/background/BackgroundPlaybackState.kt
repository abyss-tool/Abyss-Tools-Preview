package com.abyss.tools.feature.background

import android.graphics.Bitmap
import android.graphics.drawable.AnimatedImageDrawable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.abyss.tools.core.common.background.BackgroundQuality
import com.abyss.tools.core.common.background.SamplePolicy
import kotlin.math.max

/**
 * N-BG-007 §6.1 / FR-013 · 渲染相位机（poster 先行、失败可见）。
 *
 *  - `IDLE → POSTER_READY → LIVE_READY`：poster 先到先显示，LIVE 装配后
 *    平滑升级（无透明空窗）；任一步失败 → `FAILED` + 人话提示条；
 *  - 组合期分支只读本枚举与可观察字段（R-08：`gifDrawable` 曾为普通
 *    `var`，赋值不触发重组 → GIF 只在外部重组时闪现一帧）。
 */
enum class RenderPhase { IDLE, POSTER_READY, LIVE_READY, FAILED }

/**
 * N-BG-002 §3.1 / ADR-015 D-3 · 双平面共享播放状态；N-BG-007 §6.1 改造。
 *
 * 可见播放面（AnimatedBackgroundLayer，全速）与玻璃采样面
 * （BackdropSnapshotBridge，≤4 次/秒）共用同一份资产与时钟：
 *  - **全字段可观察**（FR-013）：`poster` / `latestFrame` / `gifDrawable` /
 *    `durationMs` / `phase` 全部 `mutableStateOf` —— 装配完成即重组，
 *    不依赖界面切换（R-08 / S3）；
 *  - **poster 先行**（FR-014 / N-BG-003 FR-009）：[beginSwitch] 保留旧
 *    poster（旧画面不下线），新 poster 就绪才 [commitPoster] 原子替换 ——
 *    资产切换无黑帧、无透明空窗（R-09 修复：旧 `reset()` 先清空再装配）。
 *
 * 采样快照按策略频率**重绘**而非重解码：视频帧复用 [latestFrame]；
 * GIF 在 ≤720 长边的缩略画布上重绘当前帧（玻璃本就模糊，低分辨率
 * 采样不可辨），避免全尺寸位图以采样频率制造 LOS 垃圾。
 */
class BackgroundPlaybackState {

    /** 渲染相位（FR-014：IDLE → POSTER_READY → LIVE_READY / FAILED）。 */
    var phase: RenderPhase by mutableStateOf(RenderPhase.IDLE)
        private set

    /** 静帧（导入即抽好；静态图 / POSTER / 快照兜底）。 */
    var poster: ImageBitmap? by mutableStateOf(null)
        private set

    /** 背景统计（AdaptiveGlass 输入）。 */
    var stats: PosterExtractor.BackgroundStats by mutableStateOf(
        PosterExtractor.BackgroundStats(0.5f, 0.02f),
    )
        private set

    /** GIF 动画实例（可见面与采样面共享 —— 同一动画时钟；可观察，R-08）。 */
    var gifDrawable: AnimatedImageDrawable? by mutableStateOf(null)
        private set

    /** 视频当前帧（可见面解码产出；采样面零成本引用）。 */
    var latestFrame: ImageBitmap? by mutableStateOf(null)

    /** 当前媒体时长（ms；null = 无限 / 静态）。 */
    var durationMs: Long? by mutableStateOf(null)
        private set

    /** 解码失败人话回执（FAILED 相位可见提示条；R-12：不再只写不显）。 */
    var playbackNote: String? by mutableStateOf(null)

    /**
     * 资产切换开始（FR-013）：清 LIVE 装配与旧回执，**保留旧 poster**
     * （旧画面不下线 —— 新 poster 就绪才覆盖，N-BG-003 FR-009）。
     */
    fun beginSwitch() {
        gifDrawable = null
        latestFrame = null
        durationMs = null
        playbackNote = null
        phase = RenderPhase.IDLE
    }

    /** 新 poster 就绪：原子替换 + 相位升级（POSTER_READY 即首帧可见）。 */
    fun commitPoster(poster: ImageBitmap, stats: PosterExtractor.BackgroundStats) {
        this.poster = poster
        this.stats = stats
        phase = RenderPhase.POSTER_READY
    }

    /** LIVE 装配完成（GIF attach / 视频首帧到达 / 静态图终态）。 */
    fun commitLive() {
        phase = RenderPhase.LIVE_READY
    }

    /** 装配失败：人话提示条 + 旧 poster 保留（R-12：绝不静默透明）。 */
    fun fail(note: String) {
        playbackNote = note
        phase = RenderPhase.FAILED
    }

    /** 全清（仅 asset == null / 关闭总开关；位图交给 GC）。 */
    fun release() {
        poster = null
        latestFrame = null
        gifDrawable = null
        durationMs = null
        playbackNote = null
        stats = PosterExtractor.BackgroundStats(0.5f, 0.02f)
        phase = RenderPhase.IDLE
    }

    /** 可见面装配 GIF 实例（start 由渲染侧调用，共享时钟）。 */
    fun attachGif(drawable: AnimatedImageDrawable?, durationMs: Long?) {
        gifDrawable = drawable
        this.durationMs = durationMs
    }

    fun attachVideoDuration(durationMs: Long?) {
        this.durationMs = durationMs
    }

    /**
     * 采样面捕获当前帧（按策略频率调用；返回缩略位图）：
     *  - 视频帧已是缩放位图 → 直接引用（零拷贝）；
     *  - GIF → ≤720 长边缩略画布重绘当前帧（零重复解码）；
     *  - 静态 / 兜底 → poster。
     */
    fun captureSnapshot(quality: BackgroundQuality, policy: SamplePolicy): ImageBitmap? {
        if (policy == SamplePolicy.SAMPLE_PAUSED) return poster
        latestFrame?.let { return it }
        gifDrawable?.let { gif ->
            val srcW = gif.intrinsicWidth.coerceAtLeast(1)
            val srcH = gif.intrinsicHeight.coerceAtLeast(1)
            val target = max(SNAPSHOT_LONG_EDGE, quality.maxLongEdge / 2).coerceAtMost(SNAPSHOT_LONG_EDGE)
            val scale = minOf(
                target.toFloat() / srcW,
                target.toFloat() / srcH,
                1f,
            )
            val w = (srcW * scale).toInt().coerceAtLeast(1)
            val h = (srcH * scale).toInt().coerceAtLeast(1)
            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(bitmap)
            gif.setBounds(0, 0, w, h)
            gif.draw(canvas)
            return bitmap.asImageBitmap()
        }
        return poster
    }

    companion object {
        /** 采样快照长边上限（玻璃本就模糊；低分辨率采样不可辨）。 */
        const val SNAPSHOT_LONG_EDGE = 720
    }
}
