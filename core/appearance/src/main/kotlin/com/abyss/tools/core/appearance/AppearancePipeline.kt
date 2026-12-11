package com.abyss.tools.core.appearance

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.File

/**
 * 背景渲染管线（ARC-013 §5.4 / §5.6 Android 侧薄实现）：
 *
 *  ① 读取：私有缓存文件（首选，`AppearanceImageCache`）→ 内容 URI（兜底，
 *     授权撤销时为 null）；
 *  ② 边界探测 → 像素预算采样（N-WP-005：屏幕像素 × 2.5，下限 2M；
 *     纯函数 [pickSampleSize] 可 JVM 单测）；
 *  ③ 解码（OOM runCatching 兜底）→ EXIF 方向旋转（框架 ExifInterface，
 *     读取失败 fail-open rotation=0）；
 *  ④ 灰度化（Mono 档）→ 静态预模糊（[StackBlurKernel] 纯 Kotlin 两趟
 *     滑动窗口，磨砂输入 = 内存降采样副本，sharp 层不再被画质档连带
 *     降采样）→ 产出 sharp / blurred 两个 ImageBitmap；灰度与磨砂全关时
 *     零像素搬运（解码产物直供快路径）；
 *  ⑤ 任何一步失败 → null（调用方回落纯色背景，ADR-007 fail-closed，
 *     绝不静默当作成功）。
 *
 * 运行期零 GPU pass、零 RenderEffect（ADR-013-B）：模糊是图片一次性
 * 静态预模糊结果缓存，半径变化只在滑杆停止（去抖 120ms）后重算一次。
 */
object AppearancePipeline {

    /** 渲染产物：sharp = 原图层（灰度化后）；blurred = 预模糊层（未启用模糊时 null）。 */
    data class RenderResult(
        val sharp: ImageBitmap,
        val blurred: ImageBitmap?,
        // N-WP-007 / DC-019（FR-016 · P2b）：L2 磨砂霜面层位图 ——
        // FrostKernel 输出（强度已烧进像素），绘制侧 alpha 恒 1。
        val frost: ImageBitmap? = null,
    )

    fun render(
        context: Context,
        settings: AppearanceSettings,
        screenW: Int,
        screenH: Int,
        frost: FrostSpec? = null,
        darkTheme: Boolean = false,
    ): RenderResult? {
        val uri = settings.imageUri ?: return null
        val file = resolveSource(context, uri) ?: return null
        // ② 边界探测 → 像素预算采样（N-WP-005 画质修复：旧宽度单维采样
        // 在宽高比错配时高度不足由 Crop 放大补齐发虚；新语义以像素预算
        // （屏幕像素 × 2.5，下限 2M）为内存硬上界，预算内取最小采样 ——
        // 画质最大化，磨档开关不再影响 sharp 层清晰度）。
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        decodeFile(file, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val budgetPx = (screenW.toLong() * screenH * 5 / 2).coerceAtLeast(2_000_000L)
        val sample = pickSampleSize(bounds.outWidth, bounds.outHeight, budgetPx)
        // ③ 解码 + EXIF 旋转（runCatching 兜 OOM）
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = runCatching {
            val raw = decodeFile(file, opts) ?: return null
            val rotation = readRotation(file)
            if (rotation != 0) {
                val m = Matrix().apply { postRotate(rotation.toFloat()) }
                Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
                    .also { if (it !== raw) raw.recycle() }
            } else {
                raw
            }
        }.getOrNull() ?: return null
        // ④ 像素处理（N-WP-005 重构）：灰度路径先行（Mono 档强制）；磨砂
        // 输入 = sharp 层的内存降采样副本 —— 与 sharp 共享同一灰度结果，
        // 层间色彩一致（旧实现同样先灰度后模糊）；灰度与磨砂全关时零
        // 像素搬运（解码位图直供快路径，省 ~10MB 瞬时 IntArray）。
        val sharp: Bitmap = if (settings.grayscale) {
            val w = decoded.width
            val h = decoded.height
            var pixels = IntArray(w * h)
            decoded.getPixels(pixels, 0, w, 0, 0, w, h)
            decoded.recycle()
            pixels = grayscale(pixels)
            Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
        } else {
            // 快路径：无灰度无像素级处理 —— 解码位图原样直供（asImageBitmap
            // 是包装非拷贝，此分支禁止 recycle）
            decoded
        }
        val blurredBitmap = if (settings.blur.enabled) {
            runCatching {
                val ds = settings.blur.quality.downscale
                val bw = (sharp.width / ds).coerceAtLeast(1)
                val bh = (sharp.height / ds).coerceAtLeast(1)
                val scaled = Bitmap.createScaledBitmap(sharp, bw, bh, true)
                val scaledPixels = IntArray(bw * bh)
                scaled.getPixels(scaledPixels, 0, bw, 0, 0, bw, bh)
                // 极小图（如 1×1 预览档）降采样原尺寸不变时 createScaledBitmap
                // 返回原实例 —— 此处不得误 recycle sharp 层本体
                if (scaled !== sharp) scaled.recycle()
                val blurredPixels = try {
                    StackBlurKernel.blur(scaledPixels, bw, bh, settings.blur.radius)
                } catch (e: IllegalArgumentException) {
                    // radius 已在读取侧回落合法域，此处为二重防线：拒绝渲染而非崩溃
                    return@runCatching null
                }
                Bitmap.createBitmap(blurredPixels, bw, bh, Bitmap.Config.ARGB_8888)
            }.getOrNull()
        } else {
            null
        }
        // N-WP-007 / DC-019（FR-016 · P2b）：L2 磨霜层 —— 输入 = 模糊层
        //（高斯开，共享同一降采样副本）/ sharp（高斯关，全分辨率）；强度
        // 已烧进像素（tint + grain 都是 intensity 的函数），绘制侧零再算。
        // FrostKernel 纯函数（seed 固定逐像素可复现）；任何失败回落
        // 无霜面（fail-closed，不成为渲染失败源）。
        val frostBitmap = if (frost != null && frost.enabled && frost.intensity > 0f) {
            runCatching {
                val src: Bitmap = blurredBitmap ?: sharp
                val fw = src.width
                val fh = src.height
                if (fw > 0 && fh > 0) {
                    val pixels = IntArray(fw * fh)
                    src.getPixels(pixels, 0, fw, 0, 0, fw, fh)
                    val frosted = FrostKernel.apply(pixels, fw, fh, frost.intensity, darkTheme)
                    Bitmap.createBitmap(frosted, fw, fh, Bitmap.Config.ARGB_8888)
                } else {
                    null
                }
            }.getOrNull()
        } else {
            null
        }
        return RenderResult(
            sharp = sharp.asImageBitmap(),
            blurred = blurredBitmap?.asImageBitmap(),
            frost = frostBitmap?.asImageBitmap(),
        )
    }

    /** 缓存文件优先（渲染不依赖 URI 授权存活）；缓存缺失时从 URI 补拷一次。 */
    private fun resolveSource(context: Context, uri: String): File? {
        AppearanceImageCache.cachedFile(context)?.let { return it }
        if (!uri.startsWith("content://")) return null
        // copyFromUri 自身即 Result（fail-closed），失败回落纯色
        return AppearanceImageCache.copyFromUri(context, android.net.Uri.parse(uri)).getOrNull()
    }

    private fun decodeFile(file: File, opts: BitmapFactory.Options): Bitmap? =
        runCatching { BitmapFactory.decodeFile(file.absolutePath, opts) }.getOrNull()

    /** EXIF 方向 → 旋转角（读取失败 fail-open 为 0：不旋转也不失败）。 */
    private fun readRotation(file: File): Int = runCatching {
        when (
            ExifInterface(file.absolutePath)
                .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        ) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90
            ExifInterface.ORIENTATION_ROTATE_180 -> 180
            ExifInterface.ORIENTATION_ROTATE_270 -> 270
            else -> 0
        }
    }.getOrDefault(0)
}
