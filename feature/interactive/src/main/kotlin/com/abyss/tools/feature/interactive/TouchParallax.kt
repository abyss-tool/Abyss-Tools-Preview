package com.abyss.tools.feature.interactive

import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import com.abyss.tools.core.common.background.InteractionMath

/**
 * N-BG-005 §5 · TOUCH 轻量互动（触点视差，默认开）。
 *
 * 挂在 AbyssRoot 根 Box：父级 pointerInput 与子内容共享事件流 ——
 * 子内容（列表 / 按钮）消费的事件不扰动，落在空白区的拖动驱动背景
 * 视差偏移（[InteractionMath.parallaxOffset] 归一化，系数与
 * WallpaperScene.PARALLAX_FACTOR = 0.08f 同口径）。
 *
 * 边界（FR-011）：偏移只作用于可见播放面的 graphicsLayer，
 * **不触发** `LayerBackdrop` 重录（采样面独立节流）。
 */
fun Modifier.touchParallax(
    enabled: Boolean,
    onParallax: (Offset) -> Unit,
): Modifier {
    if (!enabled) return this
    return pointerInput(Unit) {
        detectDragGestures { change, dragAmount ->
            change.consume()
            val next = InteractionMath.parallaxOffset(
                tiltX = dragAmount.x,
                tiltY = dragAmount.y,
                factor = InteractionMath.DEFAULT_PARALLAX_FACTOR,
            )
            onParallax(Offset(next.x, next.y))
        }
    }
}
