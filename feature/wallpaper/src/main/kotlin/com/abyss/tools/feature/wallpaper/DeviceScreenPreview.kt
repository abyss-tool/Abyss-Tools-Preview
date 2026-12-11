package com.abyss.tools.feature.wallpaper

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.abyss.tools.core.common.wallpaper.DeviceScreenSpec
import com.abyss.tools.core.common.wallpaper.WallpaperTransform
import com.abyss.tools.core.common.wallpaper.applyDrag
import com.abyss.tools.core.common.wallpaper.applyPinch
import com.abyss.tools.core.common.wallpaper.reset

/**
 * N-WP-007（第七轮方案 §4.4 / FR-002~004 · P3）· 设备屏幕镜像预览。
 *
 * ## 与旧预览的差异（S2 根治）
 *
 *  - 旧：壁纸页固定 16:9、设置页 `fillMaxWidth + min 200dp` —— 三处尺寸
 *    各异；
 *  - 新：容器比例 = [DeviceScreenSpec.aspect]（真实设备比例，旋转 / 折叠 /
 *    分屏实时刷新），壁纸画面 ContentScale.Crop 铺满。
 *    （N-WP-009 v3：光斑建场引擎已随预设主题下线，本组件保留屏幕
 *    镜像预览形态。）
 *
 * ## 结构（自底向上）
 *
 *  1. [content] —— 背景画面层（壁纸画面 / 静态背景渲染层），消费方注入；
 *     手势变换（scale + translation）只作用于本层（系统栏示意不跟手）；
 *  2. 挖孔示意（[DeviceScreenSpec.hasCutout] 时顶部中央小圆点）；
 *  3. 状态栏示意条（顶部 [DeviceScreenSpec.statusBarDp]）；
 *  4. 导航栏示意条（底部 [DeviceScreenSpec.navBarDp]）；
 *  5. 圆角容器（[DeviceScreenSpec.cornerDp] 示意值 —— 非真实圆角，
 *     Display 圆角无公共 API，如实标注）。
 *
 * ## 手势（FR-003 · P2a 纯函数接线）
 *
 *  - 单指拖动 → [WallpaperTransform.applyDrag]：溢出量 = 容器尺寸 ×
 *    (scale − 1)（内容基准铺满容器，与 `AppearanceBackdrop` 的
 *    graphicsLayer 变换链同一公式 —— 预览与全屏逐像素对位）；
 *    scale ≤ 1（无溢出）时为无害空操作（FIT 留白态语义，T-02）；
 *  - 双指捏合 → [WallpaperTransform.applyPinch]（0.8~3 乘性钳制；
 *    捏合不改 offset，两自由度正交）；
 *  - 双击 → [WallpaperTransform.reset]；
 *  - 所有事件在容器内消费（`detectTransformGestures` / `onDoubleTap`
 *    自带 consume；与外层滚动容器显式分权，N-WP-007 风险表）。
 *
 * [onGesture] 由消费方持久化写回偏好（三入口同帧生效，FR-004）；
 * [transform] 为消费方当前持久化值（外部变化 —— 如「恢复默认」按钮 ——
 * 经 `remember(transform)` 键自动同步进本地手势态）。
 */
@Composable
fun DeviceScreenPreview(
    device: DeviceScreenSpec,
    modifier: Modifier = Modifier,
    transform: WallpaperTransform = WallpaperTransform(),
    onGesture: ((WallpaperTransform) -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    var containerSize by remember { mutableStateOf(IntSize.Zero) }

    // 手势态：初值 = 消费方持久化值；外部重置（恢复默认）经 remember 键同步。
    var current by remember(transform) { mutableStateOf(transform) }

    // 溢出量（容器像素，与 pan 同坐标系）：内容基准铺满容器 →
    // scale 放大后的溢出 = 容器尺寸 × (scale − 1)；scale ≤ 1 → 0（空操作）。
    val overflowX = if (containerSize.width > 0 && current.scale > 1f) {
        containerSize.width * (current.scale - 1f)
    } else {
        0f
    }
    val overflowY = if (containerSize.height > 0 && current.scale > 1f) {
        containerSize.height * (current.scale - 1f)
    } else {
        0f
    }
    val contentOverflows = current.scale > 1f && overflowX > 0f

    val gestureModifier = if (onGesture != null) {
        Modifier
            .pointerInput(contentOverflows, overflowX, overflowY) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val next = current
                        .applyPinch(zoom)
                        .applyDrag(
                            dragDxPx = pan.x,
                            dragDyPx = pan.y,
                            contentOverflows = contentOverflows,
                            overflowX = overflowX,
                            overflowY = overflowY,
                        )
                    if (next != current) {
                        current = next
                        onGesture(next)
                    }
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = {
                    val next = current.reset()
                    current = next
                    onGesture(next)
                })
            }
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(device.aspect)
            .onSizeChanged { containerSize = it }
            .clip(MaterialTheme.shapes.extraLarge)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
            .semantics { contentDescription = "设备屏幕镜像预览" }
            .then(gestureModifier),
    ) {
        // ⓪ 背景画面层：手势变换（scale + translation）只作用于本层
        //（系统栏示意不跟手）；translation 与 AppearanceBackdrop 同公式
        //（offset × 溢出量 / 2，±1 = 贴边）。
        Box(
            modifier = Modifier
                .matchParentSize()
                .graphicsLayer {
                    scaleX = current.scale
                    scaleY = current.scale
                    translationX = current.offsetX * (overflowX / 2f)
                    translationY = current.offsetY * (overflowY / 2f)
                },
            content = content,
        )
        // ① 挖孔示意（hasCutout 时）：状态栏条中央小圆点。
        if (device.hasCutout) {
            androidx.compose.foundation.layout.Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .offset(y = (device.statusBarDp / 2).dp)
                    .size(10.dp)
                    .background(
                        color = MaterialTheme.colorScheme.scrim.copy(alpha = 0.55f),
                        shape = CircleShape,
                    ),
            )
        }
        // ② 状态栏示意条。
        androidx.compose.foundation.layout.Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .height(device.statusBarDp.dp)
                .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.22f)),
        )
        // ③ 导航栏示意条。
        androidx.compose.foundation.layout.Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(device.navBarDp.dp)
                .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.22f)),
        )
    }
}
