package com.abyss.tools.feature.background

import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import com.abyss.tools.core.common.background.BackgroundAsset
import com.abyss.tools.core.common.background.BackgroundQuality
import com.abyss.tools.core.common.background.SamplePolicy
import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/**
 * N-BG-002 §3.1 · 玻璃采样面（ADR-015 D-3 双平面之二）。
 *
 * **必须位于 `abyssBackdropSource` 采样源 Box 之内**（第一个子节点，
 * 与既有 AppearanceBackdrop 同位）：按 [SamplePolicy] 以 ≤1 / ≤4 次/秒
 * 的频率把当前帧低频快照画进采样源 —— 玻璃重录**仅由采样档驱动**
 * （N-BG-002 FR-003 / FR-004：可见播放面 30fps 帧更新不触发重录）。
 *
 * 实现口径（ADR-015 D-3 落点的等价简化）：快照以采样源 Box 内的
 * [Image] 位图替换实现 —— `LayerBackdrop` 录制的是采样源 Box 的整层
 * 输出，位图替换即整层失效即重录，语义与「外部位图输入接口」等价，
 * `vendor:backdrop` 零改动（ADR-014 的 vendor 零改动承诺得以保留）。
 *
 * 相位差（ADR-015 §5 代价 1）：玻璃折射最多 1 秒前（SAMPLE_4FPS 为
 * 250ms）的快照 —— UI 必须标注「玻璃取低频帧」，不冒充实时折射。
 */
@Composable
fun BackdropSnapshotBridge(
    asset: BackgroundAsset?,
    policy: SamplePolicy,
    quality: BackgroundQuality,
    state: BackgroundPlaybackState,
    modifier: Modifier = Modifier,
) {
    // 未启用动态背景：零内容（不影响既有静态链路，不占采样面）。
    if (asset == null) return

    if (policy == SamplePolicy.SAMPLE_PAUSED) {
        // 冻结档：poster 常驻（响应式 —— poster 到达 / 资产切换各重录一次，
        // 此后零重录；省电 / 低内存 / 不可见 / FROSTED 的统一降级出口）。
        val poster = state.poster ?: return
        Image(
            bitmap = poster,
            contentDescription = null, // 采样面：只供玻璃折射，非可见内容
            contentScale = ContentScale.Crop,
            modifier = modifier,
        )
        return
    }

    // 节流档：首帧订阅（N-BG-007 FR-016 / R-11）—— POSTER_READY 到达立即
    // 提交一次快照（不再等 1 秒轮询补首帧）；此后按策略频率替换
    // （≤1 / ≤4 次/秒，硬上限 D-4）。
    var snapshot by remember(asset.id, policy) { mutableStateOf<ImageBitmap?>(state.poster) }
    LaunchedEffect(asset.id, policy, state.phase) {
        fun captureNow() {
            val current = state.captureSnapshot(quality, policy)
            if (current != null && current != snapshot) {
                snapshot = current
            }
        }
        captureNow()
        val interval = 1000L / policy.maxFps
        while (isActive) {
            delay(interval)
            captureNow()
        }
    }
    val current = snapshot ?: return
    Image(
        bitmap = current,
        contentDescription = null, // 采样面：只供玻璃折射，非可见内容
        contentScale = ContentScale.Crop,
        modifier = modifier,
    )
}
