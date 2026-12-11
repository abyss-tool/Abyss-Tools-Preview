package com.abyss.tools.feature.background

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.media.MediaMetadataRetriever
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.abyss.tools.core.common.background.AssetNormalizer
import com.abyss.tools.core.common.background.BackgroundAsset
import com.abyss.tools.core.common.background.BackgroundErrorCode
import com.abyss.tools.core.common.background.BackgroundQuality
import com.abyss.tools.core.common.background.CropMath
import java.io.File
import kotlin.math.min

/**
 * N-BG-003 FR-001 · poster 抽帧与背景统计（供 POSTER 降级档、采样快照
 * 与通道 B 共用同一产物）；N-BG-007 FR-008 改造：抽帧分派按归一 mime
 * （[AssetNormalizer.posterRoute]）—— 旧清单 `MPKG_MEDIA` 资产按 mime
 * 兜底分流（AC-013 向后兼容：`MPKG_MEDIA + video/mp4` 走视频抽帧，
 * R-06 修复的核心断言）。
 *
 * - 静态图 = 按画质长边降采样原图；GIF = 首帧；视频 = `OPTION_CLOSEST_SYNC`
 *   首个同步帧（快，壁纸场景足够）；
 * - 全部解码经 [CropMath.inSampleSize] 降采样，禁止全尺寸 ARGB_8888；
 * - 同步产出亮度 / 方差统计（16×16 灰度网格，供 AdaptiveGlass.derive）；
 * - 失败 fail-closed：`E_BG_DECODE_FAILED`（人话回执见 DC-014 §5）。
 */
object PosterExtractor {

    /** 背景统计（0..1 归一化；AdaptiveGlass 与低纹理提示的输入）。 */
    data class BackgroundStats(
        val luma: Float,
        val variance: Float,
    )

    /** 抽帧 + 统计（一次 IO 产出两份，poster 不落盘 —— 内存缓存由调用方管理）。 */
    data class PosterResult(
        val poster: ImageBitmap,
        val stats: BackgroundStats,
    )

    fun extract(context: Context, repo: BackgroundRepository, asset: BackgroundAsset, quality: BackgroundQuality): Result<PosterResult> {
        return runCatching {
            val file = repo.assetFile(asset.file)
            if (!file.isFile) {
                throw IllegalStateException(SafBackgroundAssetGateway.errorText(BackgroundErrorCode.E_BG_URI_REVOKED))
            }
            val bitmap: Bitmap = when (AssetNormalizer.posterRoute(asset.kind, asset.mime)) {
                AssetNormalizer.PosterRoute.VIDEO_FRAME -> extractVideoFrame(file, 0L)
                AssetNormalizer.PosterRoute.ANIMATED_FIRST_FRAME -> extractGifFirstFrame(context, file)
                AssetNormalizer.PosterRoute.STILL -> decodeDownscaled(file, quality)
            } ?: throw IllegalStateException(
                SafBackgroundAssetGateway.errorText(BackgroundErrorCode.E_BG_DECODE_FAILED),
            )
            // 统一长边降采样（质量档上限），防 4K 级位图常驻。
            val scaled = downscaleToQuality(bitmap, quality)
            PosterResult(
                poster = scaled.asImageBitmap(),
                stats = analyzeStats(scaled),
            )
        }
    }

    /** 视频指定时间帧（采样快照与 poster 共用；OPTION_CLOSEST_SYNC 保速度）。 */
    fun extractVideoFrame(file: File, atUs: Long): Bitmap? {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(file.absolutePath)
            return retriever.getFrameAtTime(atUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        } finally {
            runCatching { retriever.release() }
        }
    }

    /**
     * 可见面帧步进（画质档长边上限缩放抽取；API 27+ 走 getScaledFrameAtTime
     * 防全尺寸位图以播放频率制造 LOS 垃圾，API 26 回落整帧 + 手工缩放）。
     */
    fun extractVideoFrameAt(file: File, atUs: Long, quality: BackgroundQuality): androidx.compose.ui.graphics.ImageBitmap? {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(file.absolutePath)
            val frame: Bitmap? = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O_MR1) {
                val srcW = retriever
                    .extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                val srcH = retriever
                    .extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                if (srcW > quality.maxLongEdge || srcH > quality.maxLongEdge) {
                    val scale = quality.maxLongEdge.toFloat() / maxOf(srcW, srcH)
                    retriever.getScaledFrameAtTime(
                        atUs,
                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                        (srcW * scale).toInt().coerceAtLeast(1),
                        (srcH * scale).toInt().coerceAtLeast(1),
                    )
                } else {
                    retriever.getFrameAtTime(atUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                }
            } else {
                retriever.getFrameAtTime(atUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            }
            return frame?.asImageBitmap()
        } finally {
            runCatching { retriever.release() }
        }
    }

    /** GIF 首帧（经 ImageDecoder 单帧解码，不启动动画循环）。 */
    fun extractGifFirstFrame(context: Context, file: File): Bitmap? {
        val source = ImageDecoder.createSource(file)
        return runCatching {
            ImageDecoder.decodeBitmap(source) { decoder, _, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        }.getOrNull()
    }

    /** 静态图降采样解码。 */
    fun decodeDownscaled(file: File, quality: BackgroundQuality): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val sample = CropMath.inSampleSize(
            maxOf(bounds.outWidth, bounds.outHeight),
            quality.maxLongEdge,
        )
        return BitmapFactory.decodeFile(
            file.absolutePath,
            BitmapFactory.Options().apply { inSampleSize = sample },
        )
    }

    /** GIF 动画 Drawable（可见播放面共用一个实例 —— 内部时钟共享）。 */
    fun gifDrawable(file: File): Drawable? = runCatching {
        val source = ImageDecoder.createSource(file)
        ImageDecoder.decodeDrawable(source) as? AnimatedImageDrawable
    }.getOrNull()

    // ── 内部工具 ────────────────────────────────────────────────────

    private fun downscaleToQuality(src: Bitmap, quality: BackgroundQuality): Bitmap {
        val longEdge = maxOf(src.width, src.height)
        if (longEdge <= quality.maxLongEdge) return src
        val scale = quality.maxLongEdge.toFloat() / longEdge
        val w = (src.width * scale).toInt().coerceAtLeast(1)
        val h = (src.height * scale).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(src, w, h, true)
    }

    /** 16×16 灰度网格统计：平均亮度（0..1）与归一化方差（0..1）。 */
    internal fun analyzeStats(bitmap: Bitmap): BackgroundStats {
        if (bitmap.isRecycled) return BackgroundStats(0.5f, 0.02f)
        val side = 16
        val scaled = if (bitmap.width <= side && bitmap.height <= side) {
            bitmap
        } else {
            Bitmap.createScaledBitmap(bitmap, side, side, true)
        }
        val gray = FloatArray(side * side)
        var sum = 0f
        for (y in 0 until side) {
            for (x in 0 until side) {
                val p = scaled.getPixel(x, y)
                val l = (
                    0.2126f * ((p shr 16) and 0xFF) +
                        0.7152f * ((p shr 8) and 0xFF) +
                        0.0722f * (p and 0xFF)
                    ) / 255f
                gray[y * side + x] = l
                sum += l
            }
        }
        val mean = sum / gray.size
        var acc = 0f
        for (g in gray) {
            val d = g - mean
            acc += d * d
        }
        val variance = (acc / gray.size).coerceIn(0f, 0.25f) / 0.25f
        return BackgroundStats(luma = mean.coerceIn(0f, 1f), variance = variance)
    }

    /** 位图 → Canvas 绘制工具（GIF 快照捕获用）。 */
    internal fun drawToBitmap(drawable: Drawable, width: Int, height: Int): Bitmap {
        val w = width.coerceAtLeast(1)
        val h = height.coerceAtLeast(1)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        drawable.setBounds(0, 0, w, h)
        drawable.draw(canvas)
        return out
    }

    /** 视频时长（μs→ms；失败 null = 按无限循环处理）。 */
    internal fun videoDurationMs(file: File): Long? = runCatching {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(file.absolutePath)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
        } finally {
            runCatching { retriever.release() }
        }
    }.getOrNull()

    /** 采样快照上限保护（防把中端机刷爆：快照长边 ≤ 可见面）。 */
    internal fun minEdge(a: Int, b: Int): Int = min(a, b)
}
