package com.abyss.tools.core.wallpaperbridge

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.platform.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * N-WP-008 M1 · T2 系统壁纸位图镜像（2026-12-11 落地，ADR-019 最小实现）。
 *
 * ## 背景（用户反馈「玻璃与液滴面板所有功能失效」的根因）
 *
 * T0 透传态下系统壁纸由 WMS 合成在应用窗口**之下**，应用侧 GraphicsLayer
 * 采不到壁纸像素 —— N-WP-008 补丁二轮因此让玻璃采样链整条下线
 * （`effectiveBackdrop = null`，底栏 / 液滴回落 M3 半透卡面）。代价：
 * 桥模式下设置页的全部玻璃调校（强度 / 模糊 / 折射 / 色散 / 边缘光 /
 * 膜浓度 / 液滴放大）在真机上一律不可见 ——「面板全失效」。
 *
 * ## 修复（规格既定的 T2 位图镜像路线）
 *
 * 透传态把系统壁纸读成一张**低分辨率位图镜像**，画进底栏采样区 ——
 * 玻璃链保持活态：真透传观感不变（背景仍由窗口直透），底栏玻璃折射
 * 的是壁纸镜像（模糊后与实况不可辨）。
 *
 * ## 能力边界（诚实声明，不冒充）
 *
 *  - 动态壁纸（视频）镜像为**静态快照**，不逐帧追踪 —— 玻璃本身是
 *    低频低分辨率采样，视觉不可辨；镜像读不到（OEM 拒读 / 无快照）
 *    时回落旧让位行为（M3 卡面），不阻塞透传；
 *  - 刷新时机 = 事件驱动（壁纸 id 变化 / 回前台），不轮询 —— 与 T0
 *    探针的 ON_RESUME 重探同一生命周期观察器模式；
 *  - 零权限：`WallpaperManager.getDrawable()` 读系统壁纸不需要任何
 *    运行时权限（SecurityException 兜底捕获按「镜像不可得」降级）。
 */
@Composable
fun rememberSystemWallpaperMirror(
    /** 透传生效中（false = 不产出镜像，零系统调用零开销）。 */
    active: Boolean,
    /** 系统壁纸 id（T1 监听产出 —— 换壁纸即换 id，驱动镜像重读）。 */
    wallpaperId: Int,
    /** 镜像长边上限（px；玻璃低频低分辨率采样，1080 已绰绰有余）。 */
    maxLongEdgePx: Int = 1080,
): ImageBitmap? {
    if (!active) return null
    val context = LocalContext.current

    // ON_RESUME 重读（与 T0 探针同款：每回前台至多一次，事件驱动非轮询）。
    var resumeEpoch by remember { mutableIntStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) resumeEpoch += 1
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var mirror by remember { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(wallpaperId, resumeEpoch, maxLongEdgePx) {
        mirror = withContext(Dispatchers.IO) {
            SystemWallpaperBitmapReader.read(context, maxLongEdgePx)
        }
    }
    return mirror
}

/** 系统壁纸读取与降采样（IO 专用；任何失败返回 null = 镜像不可得）。 */
internal object SystemWallpaperBitmapReader {

    fun read(context: Context, maxLongEdgePx: Int): ImageBitmap? = runCatching {
        val wm = WallpaperManager.getInstance(context)
        val drawable: Drawable? = wm.drawable
        val raw = drawable?.asBitmap() ?: return null
        val longEdge = maxOf(raw.width, raw.height)
        if (longEdge <= maxLongEdgePx || longEdge <= 0) {
            raw.asImageBitmap()
        } else {
            val scale = maxLongEdgePx.toFloat() / longEdge
            Bitmap.createScaledBitmap(
                raw,
                (raw.width * scale).toInt().coerceAtLeast(1),
                (raw.height * scale).toInt().coerceAtLeast(1),
                true,
            ).asImageBitmap()
        }
    }.getOrNull()

    /** Drawable → Bitmap（BitmapDrawable 直取；其余按 intrinsic 尺寸绘制）。 */
    private fun Drawable.asBitmap(): Bitmap? {
        (this as? BitmapDrawable)?.bitmap?.let { return it }
        val w = intrinsicWidth.coerceAtLeast(1)
        val h = intrinsicHeight.coerceAtLeast(1)
        if (w <= 1 || h <= 1) return null // 无尺寸（如纯色 / 未初始化）不硬凑
        return runCatching {
            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            setBounds(0, 0, w, h)
            draw(canvas)
            bitmap
        }.getOrNull()
    }
}
