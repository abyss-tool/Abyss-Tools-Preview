package com.abyss.tools.feature.background

import android.graphics.drawable.AnimatedImageDrawable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.abyss.tools.core.common.background.AssetNormalizer
import com.abyss.tools.core.common.background.BackgroundAsset
import com.abyss.tools.core.common.background.BackgroundErrorCode
import com.abyss.tools.core.common.background.BackgroundQuality
import com.abyss.tools.core.common.background.PlaybackMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/**
 * N-BG-002 §3.1 · 可见播放面（ADR-015 D-3 双平面之一）；N-BG-007 §6.2 改造。
 *
 * **必须位于 `abyssBackdropSource` 采样源 Box 之外**（AbyssRoot 根 Box
 * 最底层）：30/24/15fps 全速播放动画与互动，帧更新**不得**使采样源
 * 玻璃重录（N-BG-002 FR-003）—— 玻璃折射由采样面 BackdropSnapshotBridge
 * 按 ≤4 次/秒低频快照独立供给，两平面共用同一资产 / 时钟。
 *
 * N-BG-007 修复（首帧必可见，FR-014/015）：
 *  - 装配用 [BackgroundPlaybackState.beginSwitch]（保留旧 poster）取代
 *    旧 `reset()`（先清空再装配 → 透明空窗，R-09）；
 *  - 组合期 `when` 分支只读**可观察字段**（`gifDrawable` / `latestFrame`，
 *    R-08：GIF 装配完成即自动升级画面，不依赖界面切换触发重组）；
 *  - LIVE 分派按归一 mime（[AssetNormalizer.posterRoute]）：旧清单
 *    `MPKG_MEDIA` 资产同样正确抽帧与播放（AC-013 向后兼容）；
 *  - 解码失败渲染人话提示条 + 旧画面保留（R-12：不再只写 playbackNote
 *    不展示 → 用户只看到「没画面」）。
 */
@Composable
fun AnimatedBackgroundLayer(
    repo: BackgroundRepository,
    asset: BackgroundAsset?,
    playback: PlaybackMode,
    quality: BackgroundQuality,
    state: BackgroundPlaybackState,
    scrim: Float,
    parallax: Offset,
    loop: Boolean,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current

    // ── 资产装配 / 播放循环（IO 全部 Dispatchers.IO）──────────────────
    LaunchedEffect(asset?.id, playback, quality) {
        if (asset == null) {
            state.release()
            return@LaunchedEffect
        }
        // ① 相位机：切换保留旧 poster（R-09：先生成后替换，无黑帧）。
        state.beginSwitch()
        val posterResult = withContext(Dispatchers.IO) {
            PosterExtractor.extract(context, repo, asset, quality).getOrNull()
        }
        if (posterResult == null) {
            // ② 失败可见（R-12）：人话提示条 + 旧 poster 保留 / 首次纯色底。
            state.fail(SafBackgroundAssetGateway.errorText(BackgroundErrorCode.E_BG_DECODE_FAILED))
            return@LaunchedEffect
        }
        // ③ poster 先行：POSTER_READY 即首帧可见（无需等 LIVE）。
        state.commitPoster(posterResult.poster, posterResult.stats)
        if (playback != PlaybackMode.LIVE) {
            return@LaunchedEffect
        }
        // ④ LIVE 装配：按归一 mime 分派（MPKG_MEDIA 旧资产按 mime 兼容）。
        when (AssetNormalizer.posterRoute(asset.kind, asset.mime)) {
            AssetNormalizer.PosterRoute.ANIMATED_FIRST_FRAME -> attachGif(repo, asset, state)
            AssetNormalizer.PosterRoute.VIDEO_FRAME -> runVideoLoop(repo, asset, quality, state, loop)
            AssetNormalizer.PosterRoute.STILL -> state.commitLive() // 静态图：poster 即终态
        }
    }

    // ── 绘制（可见面：全速；不参与玻璃采样）──────────────────────────
    // N-ANIM-003（换页动效下线收尾）：parallaxFrozen 冻结分支随换页转场
    // 一并移除 —— 直切换页没有转场期，冻结视差的触发源不复存在。
    Box(
        modifier
            .clipToBounds()
            .graphicsLayer {
                // 互动视差（N-BG-005 TOUCH / GYRO 归一化偏移 × 屏幕边）。
                translationX = parallax.x * size.width
                translationY = parallax.y * size.height
            },
    ) {
        val poster = state.poster
        val latest = state.latestFrame
        val route = asset?.let { AssetNormalizer.posterRoute(it.kind, it.mime) }
        when {
            // GIF：attachGif 写可观察字段 → 此分支自动升级（R-08 修复核心）。
            poster != null && playback == PlaybackMode.LIVE &&
                route == AssetNormalizer.PosterRoute.ANIMATED_FIRST_FRAME &&
                state.gifDrawable != null ->
                GifCanvas(state = state, quality = quality)

            poster != null && playback == PlaybackMode.LIVE &&
                route == AssetNormalizer.PosterRoute.VIDEO_FRAME && latest != null ->
                Image(
                    bitmap = latest,
                    contentDescription = null, // 装饰层
                    contentScale = ContentScale.Crop,
                    // DC-019（N-WP-007 FR-008）：视频帧显式高质量采样
                    //（默认双线性在缩小时丢细节，S1 画质根因之一）。
                    filterQuality = FilterQuality.High,
                    modifier = Modifier.matchParentSize(),
                )

            poster != null ->
                Image(
                    bitmap = poster,
                    contentDescription = null, // 装饰层
                    contentScale = ContentScale.Crop,
                    // DC-019（N-WP-007 FR-008）：poster 静帧同口径。
                    filterQuality = FilterQuality.High,
                    modifier = Modifier.matchParentSize(),
                )

            // 装配中 / 失败无旧帧：透出根 Box 纯色底（绝不黑帧）。
            else -> Unit
        }
        // scrim（FR-007：正文对比度 ≥4.5:1 由自适应 scrim 兜底；上限 0.55）。
        if (scrim > 0f && poster != null) {
            Box(
                Modifier
                    .matchParentSize()
                    .background(scrimColor().copy(alpha = scrim)),
            )
        }
        // FR-015（R-12）：失败人话提示条 —— 可见、可读、旧画面保留。
        state.playbackNote?.let { note ->
            Text(
                text = note,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(12.dp)
                    .background(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.88f),
                        shape = MaterialTheme.shapes.small,
                    )
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
    }
}

/** GIF 可见面：共享 AnimatedImageDrawable + 帧率 tick 驱动重绘。 */
@Composable
private fun GifCanvas(state: BackgroundPlaybackState, quality: BackgroundQuality) {
    var tick by remember { mutableIntStateOf(0) }
    // tick 上升沿驱动 Canvas 重绘；key 读可观察 gifDrawable —— attach 后
    // effect 自动重启（R-08：无需外部重组介入）。
    LaunchedEffect(state.gifDrawable, quality) {
        val interval = 1000L / quality.maxFps
        while (currentCoroutineContext().isActive) {
            tick += 1
            delay(interval)
        }
    }
    Canvas(Modifier.fillMaxSize()) {
        // 读 tick 建立订阅：tick 变化 → 本 draw 重执行 → 新帧呈现。
        if (tick >= 0) {
            val drawable = state.gifDrawable ?: return@Canvas
            drawIntoCanvas { canvas ->
                drawable.setBounds(0, 0, size.width.toInt(), size.height.toInt())
                drawable.draw(canvas.nativeCanvas)
            }
        }
    }
}

/** GIF LIVE 装配：解码共享 Drawable + 启动动画时钟 + 相位升级。 */
private suspend fun attachGif(
    repo: BackgroundRepository,
    asset: BackgroundAsset,
    state: BackgroundPlaybackState,
) {
    val file = repo.assetFile(asset.file)
    val drawable = withContext(Dispatchers.IO) {
        PosterExtractor.gifDrawable(file) as? AnimatedImageDrawable
    }
    if (drawable == null) {
        state.fail(SafBackgroundAssetGateway.errorText(BackgroundErrorCode.E_BG_DECODE_FAILED))
        return
    }
    drawable.start()
    state.attachGif(drawable, durationMs = null)
    state.commitLive()
}

/**
 * 视频 LIVE 帧循环：画质档帧率上限，先生成再原子替换（FR-009 无黑帧）；
 * 首帧到达即 commitLive（poster → LIVE 平滑升级，无透明空窗）。
 */
private suspend fun runVideoLoop(
    repo: BackgroundRepository,
    asset: BackgroundAsset,
    quality: BackgroundQuality,
    state: BackgroundPlaybackState,
    loop: Boolean,
) {
    val file = repo.assetFile(asset.file)
    val durationMs = withContext(Dispatchers.IO) {
        PosterExtractor.videoDurationMs(file) ?: asset.durationMs
    }
    if (durationMs == null || durationMs <= 0) {
        state.fail(SafBackgroundAssetGateway.errorText(BackgroundErrorCode.E_BG_DECODE_FAILED))
        return
    }
    state.attachVideoDuration(durationMs)
    val interval = 1000L / quality.maxFps
    var atUs = 0L
    var live = false
    while (currentCoroutineContext().isActive) {
        val frame = withContext(Dispatchers.IO) {
            runCatching { PosterExtractor.extractVideoFrameAt(file, atUs, quality) }.getOrNull()
        }
        if (frame != null) {
            // 先生成再替换（FR-009）：旧帧保留到新帧就绪，无黑帧。
            state.latestFrame = frame
            if (!live) {
                live = true
                state.commitLive()
            }
        }
        atUs += interval * 1000
        if (atUs >= durationMs * 1000) {
            if (!loop) break
            atUs = 0L
        }
        delay(interval)
    }
}

/** scrim 色（背景层之上）：按主题明度黑 / 白（与 AppearanceBackdrop 同口径）。 */
@Composable
private fun scrimColor(): Color =
    if (MaterialTheme.colorScheme.background.luminance() < 0.5f) {
        Color.Black
    } else {
        Color.White
    }
