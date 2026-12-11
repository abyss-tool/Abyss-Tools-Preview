package com.abyss.tools.feature.background

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import com.abyss.tools.core.common.background.BackgroundAsset
import com.abyss.tools.core.common.background.BackgroundErrorCode
import com.abyss.tools.core.common.background.CropMath
import java.io.ByteArrayOutputStream

/**
 * N-BG-004 §3 · 通道 B：系统静态壁纸网关（可选桥接，主通道为通道 A）。
 *
 * - 只写 **poster 静帧**（视频 / GIF / `.mpkg` 互动一律不进系统侧）；
 * - 写入前 `isWallpaperSupported()` + `isSetWallpaperAllowed()` 双检
 *   （设备策略禁止 → `E_BG_WALLPAPER_NOT_ALLOWED`，通道 A 不受影响）；
 * - `visibleCropHint` 由 [CropMath.centerCropHint] 按真实屏幕比例生成，
 *   禁止 fitXY 式拉伸形变（FR-005）；
 * - 不读系统当前壁纸（FR-008 红线：不调用 getDrawable / getWallpaperFile）；
 * - `SET_WALLPAPER` 为普通权限（targetSdk 28），无需运行时弹窗。
 */
interface SystemWallpaperGateway {
    /** 二次确认已由 UI 层完成后才调用；内部再做能力前置校验。 */
    fun applyStatic(
        asset: BackgroundAsset,
        poster: Bitmap,
        flags: Set<WallpaperFlag> = setOf(WallpaperFlag.SYSTEM, WallpaperFlag.LOCK),
    ): Result<Unit>
}

/** 写入位置（用户可选；OEM 对 LOCK 支持不一致 → 结果如实回显）。 */
enum class WallpaperFlag { SYSTEM, LOCK }

/** 能力前置（纯数据快照，便于测试与回显）。 */
data class WallpaperCaps(
    val supported: Boolean,
    val allowed: Boolean,
) {
    val ok: Boolean get() = supported && allowed
}

/** WallpaperManager 实现（Android 侧唯一搬运工；Binder 链路必须非主线程调用）。 */
class AndroidSystemWallpaperGateway(private val context: Context) : SystemWallpaperGateway {

    fun caps(): WallpaperCaps = runCatching {
        val wm = WallpaperManager.getInstance(context)
        WallpaperCaps(
            supported = wm.isWallpaperSupported,
            allowed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                wm.isSetWallpaperAllowed
            } else {
                true
            },
        )
    }.getOrDefault(WallpaperCaps(supported = false, allowed = false))

    override fun applyStatic(
        asset: BackgroundAsset,
        poster: Bitmap,
        flags: Set<WallpaperFlag>,
    ): Result<Unit> = runCatching {
        val caps = caps()
        if (!caps.ok) {
            throw IllegalStateException(SafBackgroundAssetGateway.errorText(BackgroundErrorCode.E_BG_WALLPAPER_NOT_ALLOWED))
        }
        val wm = WallpaperManager.getInstance(context)
        // 居中裁剪提示（真实屏幕比例；防拉伸形变）。
        val screenW = wm.desiredMinimumWidth.takeIf { it > 0 } ?: poster.width
        val screenH = wm.desiredMinimumHeight.takeIf { it > 0 } ?: poster.height
        val crop = CropMath.centerCropHint(poster.width, poster.height, screenW, screenH)
        val hint = Rect(
            (crop.left * poster.width).toInt(),
            (crop.top * poster.height).toInt(),
            (crop.right * poster.width).toInt(),
            (crop.bottom * poster.height).toInt(),
        )
        // 位图 → 字节流（JPEG 95：壁纸场景质量 / 体积折中）。
        val bytes = ByteArrayOutputStream().use { out ->
            poster.compress(Bitmap.CompressFormat.JPEG, 95, out)
            out.toByteArray()
        }
        val which = flags.fold(0) { acc, flag ->
            acc or when (flag) {
                WallpaperFlag.SYSTEM -> WallpaperManager.FLAG_SYSTEM
                WallpaperFlag.LOCK -> WallpaperManager.FLAG_LOCK
            }
        }
        if (which == 0) {
            throw IllegalStateException(SafBackgroundAssetGateway.errorText(BackgroundErrorCode.E_BG_RANGE))
        }
        bytes.inputStream().use { stream ->
            wm.setStream(stream, hint, true, which)
        }
    }
}
