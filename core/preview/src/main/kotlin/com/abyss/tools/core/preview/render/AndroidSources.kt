package com.abyss.tools.core.preview.render

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.abyss.tools.core.preview.contract.PageBitmap
import com.abyss.tools.core.preview.contract.PdfPageSource
import com.abyss.tools.core.preview.contract.Source
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.UUID
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.graphics.pdf.PdfRenderer.Page

/**
 * N-FPV-001 · Android 侧数据源。
 *
 * 只读：`openInputStream` / `openFileDescriptor(..., "r")`，绝不申请写权限。
 * 压缩包 / 字体 / PDF 需要可随机访问的本地副本时，复制到 cacheDir/preview/tmp
 * 并用随机 UUID 命名（防路径穿越），[close] 时删除。
 */
object AndroidSources {

    fun from(context: Context, uriString: String, displayName: String? = null): Source {
        val uri = Uri.parse(uriString)
        return when (uri.scheme) {
            ContentResolverSource.SCHEME_FILE ->
                com.abyss.tools.core.preview.contract.FileSource(
                    File(uri.path ?: throw IOException("file:// 路径为空")),
                )
            else -> ContentResolverSource(context.applicationContext, uri, displayName)
        }
    }

    fun fromFile(file: File): Source = com.abyss.tools.core.preview.contract.FileSource(file)
}

/** ContentResolver 实现：SAF / FileProvider 通用。 */
class ContentResolverSource(
    private val context: Context,
    private val uri: Uri,
    private val displayName: String?,
) : Source {

    private val tempDir: File by lazy {
        File(context.cacheDir, "preview/tmp").apply { mkdirs() }
    }

    private var tempFile: File? = null

    override val size: Long by lazy {
        runCatching {
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
        }.getOrDefault(-1L)
    }

    override fun open(): InputStream =
        context.contentResolver.openInputStream(uri) ?: throw IOException("无法打开文件：$uri")

    override fun localFile(): File {
        tempFile?.let { return it }
        val target = File(tempDir, "${UUID.randomUUID()}.bin")
        open().use { input ->
            FileOutputStream(target).use { output -> input.copyTo(output, 64 * 1024) }
        }
        tempFile = target
        return target
    }

    override fun close() {
        tempFile?.delete()
        tempFile = null
    }

    companion object {
        const val SCHEME_FILE = "file"
    }
}

/**
 * N-FPV-005 · PDF 页渲染器（系统 PdfRenderer，零 .so）。
 *
 * 渲染在 Dispatchers.Default，位图上限 4096px/边；每次只保留一页打开，
 * [close] 时释放 renderer（DisposableEffect 调用）。
 */
class PdfPageRenderer(private val source: Source) : PdfPageSource {

    private var renderer: PdfRenderer? = null
    private var rendererPageCount = -1

    private suspend fun ensureOpen(): PdfRenderer = withContext(Dispatchers.Default) {
        renderer?.let { return@withContext it }
        val file = source.localFile() ?: throw IOException("PDF 需要本地副本")
        val fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        val r = PdfRenderer(fd)
        renderer = r
        rendererPageCount = r.pageCount
        r
    }

    override val pageCount: Int
        get() = rendererPageCount

    suspend fun open(): Int {
        ensureOpen()
        return rendererPageCount
    }

    override suspend fun render(index: Int, targetWidthPx: Int): PageBitmap? =
        withContext(Dispatchers.Default) {
            val r = ensureOpen()
            if (index < 0 || index >= r.pageCount) return@withContext null
            val page: Page = r.openPage(index)
            try {
                val scale = (targetWidthPx.toFloat() / page.width).coerceIn(0.1f, 8f)
                val width = (page.width * scale).toInt().coerceIn(64, MAX_EDGE)
                val height = (page.height * scale).toInt().coerceIn(64, MAX_EDGE)
                val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                bitmap.eraseColor(android.graphics.Color.WHITE)
                page.render(bitmap, null, android.graphics.Matrix(), Page.RENDER_MODE_FOR_DISPLAY)
                val pixels = IntArray(width * height)
                bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
                bitmap.recycle()
                PageBitmap(width, height, pixels)
            } finally {
                page.close()
            }
        }

    override fun close() {
        renderer?.close()
        renderer = null
        rendererPageCount = -1
    }

    companion object {
        const val MAX_EDGE: Int = 4096
    }
}

/** 图片解码：inSampleSize 降采样，拒绝超大位图（宽×高 > 64MP）。 */
object ImageLoader {

    data class Result(val bitmap: Bitmap, val sampleSize: Int)

    fun decode(source: Source, maxWidth: Int, maxHeight: Int): Result? {
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        source.open().use { android.graphics.BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        if (bounds.outWidth.toLong() * bounds.outHeight.toLong() > MAX_PIXELS) return null
        var sample = 1
        while (bounds.outWidth / sample > maxWidth * 2 || bounds.outHeight / sample > maxHeight * 2) {
            sample *= 2
        }
        val options = android.graphics.BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bitmap = source.open().use {
            android.graphics.BitmapFactory.decodeStream(it, null, options)
        } ?: return null
        return Result(bitmap, sample)
    }

    private const val MAX_PIXELS: Long = 64_000_000L
}
