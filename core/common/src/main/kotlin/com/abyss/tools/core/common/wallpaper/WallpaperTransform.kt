package com.abyss.tools.core.common.wallpaper

/**
 * N-WP-007（第七轮方案 §4.2）· 设备屏幕规格与壁纸变换纯函数（P2，纯 JVM）。
 *
 * ## 为什么在 core:common
 *
 * 「一屏一坐标系」的基座：预览面 / 可见面 / 采样面三面共用同一
 * [WallpaperTransform]，改一处三处同帧生效（FR-004）；变换必须是
 * **绘制期参数**（零重解码，FR-017）且可在 CI 零 Android 单测。
 *
 * ## 值域与语义（与既有偏好对齐，N-WP-004/005 口径）
 *
 *  - `scale` 0.8f..3.0f（捏合缩放，双指中心为锚）；
 *  - `offsetX/offsetY` -1f..1f 归一化平移（±1 = 贴边，以内容溢出量为
 *    基准；`contentOverflows == false`（FIT 留白态）拖动为无害空操作）；
 *  - 全部纯函数：`applyDrag` / `applyPinch` / `reset`，无副作用。
 */
data class WallpaperTransform(
    val scale: Float = 1f,
    val offsetX: Float = 0f,
    val offsetY: Float = 0f,
) {
    companion object {
        const val MIN_SCALE = 0.8f
        const val MAX_SCALE = 3f

        /** 复位基准（N-WP-004 默认构图）。 */
        val RESET = WallpaperTransform(scale = 1f, offsetX = 0f, offsetY = 0f)

        /** fail-closed：越界拒绝（require 抛出）而非静默截断（ADR-007）。 */
        fun scaleOrThrow(raw: Float): Float {
            require(raw in MIN_SCALE..MAX_SCALE) { "缩放越界：$raw（合法区间 $MIN_SCALE..$MAX_SCALE）" }
            return raw
        }

        fun offsetOrThrow(raw: Float): Float {
            require(raw in -1f..1f) { "平移越界：$raw（合法区间 -1..1）" }
            return raw
        }
    }
}

/**
 * 单指拖动：位移增量（像素）按「内容溢出量」归一化为 ±1 域偏移增量。
 *
 * @param dragDxPx / dragDyPx 手指位移（像素，含方向）。
 * @param contentOverflows 内容是否溢出容器（FIT 留白态 = false →
 *   空操作，FR-003：无害不误触）。
 * @param overflowX / overflowY 当前内容溢出量（像素；由调用方按
 *   fit + scale 几何计算）。
 */
fun WallpaperTransform.applyDrag(
    dragDxPx: Float,
    dragDyPx: Float,
    contentOverflows: Boolean,
    overflowX: Float = 0f,
    overflowY: Float = 0f,
): WallpaperTransform {
    if (!contentOverflows || (dragDxPx == 0f && dragDyPx == 0f)) return this
    // 归一化分母 = 溢出量（±1 = 贴边）；溢出量为 0 的轴不动。
    val dx = if (overflowX > 0f) (dragDxPx / overflowX) else 0f
    val dy = if (overflowY > 0f) (dragDyPx / overflowY) else 0f
    return copy(
        offsetX = (offsetX + dx).coerceIn(-1f, 1f),
        offsetY = (offsetY + dy).coerceIn(-1f, 1f),
    )
}

/**
 * 双指捏合：焦距比例直接乘进 scale（钳制 0.8..3.0）。
 *
 * 捏合与拖动两自由度正交（T-02）：捏合不改 offset（锚点居中语义
 * 与 graphicsLayer 变换链一致）；贴边止动由 offset 钳制承载。
 */
fun WallpaperTransform.applyPinch(zoomFactor: Float): WallpaperTransform {
    if (zoomFactor == 1f) return this
    return copy(
        scale = (scale * zoomFactor)
            .coerceIn(WallpaperTransform.MIN_SCALE, WallpaperTransform.MAX_SCALE),
    )
}

/** 双击重置（FR-003）。 */
fun WallpaperTransform.reset(): WallpaperTransform = WallpaperTransform.RESET
