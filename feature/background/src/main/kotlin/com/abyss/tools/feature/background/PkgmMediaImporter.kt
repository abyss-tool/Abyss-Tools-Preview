package com.abyss.tools.feature.background

import android.content.Context
import android.graphics.Bitmap
import com.abyss.tools.core.common.background.BackgroundErrorCode
import com.abyss.tools.core.common.background.BackgroundFileSignature
import com.abyss.tools.core.common.background.MpkgContainerKind
import com.abyss.tools.core.common.background.PkgmContract
import com.abyss.tools.core.common.background.PkgmMediaPlanner
import com.abyss.tools.core.common.background.WallpaperTexDecoder
import java.io.File
import java.nio.ByteBuffer
import java.util.UUID

/**
 * N-BG-011 · extract playable media from a validated PKGM / PKGV container and
 * register it through the existing DC-014 background asset pipeline.
 *
 * This deliberately does **not** execute SceneScript, shaders or particles. It
 * recovers what can be played faithfully on Android today:
 *  - direct MP4/WebM entries;
 *  - MP4 video textures (raw or LZ4-compressed);
 *  - static TEX textures (RGBA / DXT / ETC2 / embedded PNG/JPEG/GIF/WebP);
 *  - plain image entries (including preview images) as a final fallback.
 *
 * Large media is streamed to the private `.incoming/` area and then handed to
 * [SafBackgroundAssetGateway] for the same probe / SHA-256 / atomic rename /
 * dedupe / gate snapshot semantics as a normal SAF import.
 */
class PkgmMediaImporter(
    private val decoder: PkgmPackageDecoder = PkgmPackageDecoder(),
) {

    data class Imported(
        val kind: String,
        val assetId: String,
    )

    /** IO-blocking by design; callers run this inside Dispatchers.IO. */
    fun import(
        context: Context,
        repo: BackgroundRepository,
        opened: PkgmPackageDecoder.OpenedPackage,
        mono: Boolean,
    ): Result<Imported> = runCatching {
        val plan = buildPlan(context, opened)
        if (plan.isEmpty()) {
            throw IllegalStateException("包内没有可导入媒体")
        }

        var lastFailure: Throwable? = null
        for (candidate in plan) {
            val temp = newTempFile(repo)
            try {
                val media = when (candidate) {
                    is PkgmMediaPlanner.DirectVideo -> extractDirectVideo(context, opened, candidate, temp)
                    is PkgmMediaPlanner.TexVideo -> extractTexVideo(context, opened, candidate, temp)
                    is PkgmMediaPlanner.TexImage -> extractTexImage(context, opened, candidate, temp)
                    is PkgmMediaPlanner.PlainImage -> extractPlainImage(context, opened, candidate, temp)
                }
                if (media == null) {
                    temp.delete()
                    continue
                }
                val snapshot = SourceResolver.snapshotOf(
                    file = temp,
                    displayName = "wallpaper.${media.extension}",
                    declaredMime = media.mime,
                )
                val signature = BackgroundFileSignature.SignatureResult(
                    kind = BackgroundFileSignature.SourceKind.MEDIA,
                    mime = media.mime,
                    assetKind = media.assetKind,
                    ext = media.extension,
                    reason = null,
                )
                val asset = SafBackgroundAssetGateway.import(
                    snapshot = snapshot,
                    signature = signature,
                    repo = repo,
                    source = "LOCAL_MPKG",
                    profile = SafBackgroundAssetGateway.ImportProfile.PACKAGE_MEDIA,
                ).getOrElse { throw it }
                val gate = SafBackgroundAssetGateway.importGate(
                    context,
                    mono,
                    media.mime.takeIf { it.startsWith("video/") },
                )
                val registered = SafBackgroundAssetGateway.register(repo, asset, gate)
                    .getOrElse { throw it }
                return@runCatching Imported(kind = registered.kind, assetId = registered.id)
            } catch (t: Throwable) {
                lastFailure = t
            } finally {
                runCatching { temp.delete() }
            }
        }
        throw lastFailure ?: IllegalStateException(
            SafBackgroundAssetGateway.errorText(BackgroundErrorCode.E_BG_DECODE_FAILED),
        )
    }

    private fun buildPlan(
        context: Context,
        opened: PkgmPackageDecoder.OpenedPackage,
    ): List<PkgmMediaPlanner.Candidate> {
        val mobile = opened.manifest.container == MpkgContainerKind.PKGM
        val headers = HashMap<String, WallpaperTexDecoder.TexHeader>()
        for (entry in opened.manifest.entries) {
            if (PkgmMediaPlanner.extensionOf(entry.path) != "tex" || entry.dataSize <= 0) continue
            val prefix = decoder.readEntryPrefix(
                context,
                opened,
                entry,
                WallpaperTexDecoder.MAX_HEADER_BYTES,
            ).getOrNull() ?: continue
            val header = WallpaperTexDecoder.parseHeader(
                texBytes = prefix,
                texSize = entry.dataSize.toInt(),
                mobileLayout = mobile,
            ).getOrNull() ?: continue
            headers[entry.path] = header
        }
        return PkgmMediaPlanner.plan(opened.manifest.entries, headers)
    }

    // ── Candidate extraction ─────────────────────────────────────────

    private fun extractDirectVideo(
        context: Context,
        opened: PkgmPackageDecoder.OpenedPackage,
        candidate: PkgmMediaPlanner.DirectVideo,
        temp: File,
    ): ExtractedMedia? {
        val ext = PkgmMediaPlanner.extensionOf(candidate.path)
        val mime = when (ext) {
            "mp4", "m4v" -> "video/mp4"
            "webm" -> "video/webm"
            else -> return null
        }
        if (candidate.entry.dataSize > MAX_VIDEO_BYTES) return null
        temp.outputStream().use { out ->
            decoder.copyRangeTo(
                context,
                opened,
                candidate.entry,
                offsetInEntry = 0L,
                length = candidate.entry.dataSize,
                out = out,
            ).getOrThrow()
        }
        if (!looksLikeVideo(temp, ext)) return null
        return ExtractedMedia("VIDEO", mime, if (ext == "m4v") "mp4" else ext)
    }

    private fun extractTexVideo(
        context: Context,
        opened: PkgmPackageDecoder.OpenedPackage,
        candidate: PkgmMediaPlanner.TexVideo,
        temp: File,
    ): ExtractedMedia? {
        val header = candidate.header
        if (header.decompressedSize > MAX_VIDEO_BYTES || header.payloadSize > MAX_VIDEO_BYTES) {
            return null
        }
        temp.outputStream().use { out ->
            if (header.isLz4) {
                decoder.openRangeStream(
                    context,
                    opened,
                    candidate.entry,
                    offsetInEntry = header.payloadOffset.toLong(),
                    length = header.payloadSize.toLong(),
                ).getOrThrow().use { input ->
                    Lz4BlockDecoderBridge.decompress(input, header.decompressedSize, out)
                }
            } else {
                decoder.copyRangeTo(
                    context,
                    opened,
                    candidate.entry,
                    offsetInEntry = header.payloadOffset.toLong(),
                    length = header.payloadSize.toLong(),
                    out = out,
                ).getOrThrow()
            }
        }
        if (!looksLikeVideo(temp, "mp4")) return null
        return ExtractedMedia("VIDEO", "video/mp4", "mp4")
    }

    private fun extractTexImage(
        context: Context,
        opened: PkgmPackageDecoder.OpenedPackage,
        candidate: PkgmMediaPlanner.TexImage,
        temp: File,
    ): ExtractedMedia? {
        val header = candidate.header
        if (candidate.entry.dataSize > MAX_TEX_IMAGE_BYTES ||
            header.payloadSize.toLong() > MAX_TEX_IMAGE_BYTES ||
            header.decompressedSize > MAX_RGBA_BYTES ||
            header.pixelCount <= 0 ||
            header.pixelCount > MAX_IMAGE_PIXELS
        ) {
            return null
        }
        val entryBytes = decoder.readEntry(context, opened, candidate.entry).getOrNull() ?: return null
        return when (val image = WallpaperTexDecoder.decodeImage(entryBytes, header).getOrNull()) {
            is WallpaperTexDecoder.TexImage.Encoded -> {
                if (image.bytes.size > MAX_IMAGE_BYTES) return null
                temp.writeBytes(image.bytes)
                ExtractedMedia(
                    assetKind = if (image.extension == "gif") "ANIMATED_IMAGE" else "IMAGE",
                    mime = image.mime,
                    extension = image.extension,
                )
            }
            is WallpaperTexDecoder.TexImage.Rgba -> {
                if (image.bytes.size > MAX_RGBA_BYTES) return null
                encodeRgbaPng(image.width, image.height, image.bytes, temp)
                ExtractedMedia("IMAGE", "image/png", "png")
            }
            null -> null
        }
    }

    private fun extractPlainImage(
        context: Context,
        opened: PkgmPackageDecoder.OpenedPackage,
        candidate: PkgmMediaPlanner.PlainImage,
        temp: File,
    ): ExtractedMedia? {
        if (candidate.entry.dataSize > MAX_IMAGE_BYTES) return null
        val ext = PkgmMediaPlanner.extensionOf(candidate.path)
        val mime = when (ext) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            "bmp" -> "image/bmp"
            "heic", "heif" -> "image/heif"
            else -> return null
        }
        temp.outputStream().use { out ->
            decoder.copyRangeTo(
                context,
                opened,
                candidate.entry,
                offsetInEntry = 0L,
                length = candidate.entry.dataSize,
                out = out,
            ).getOrThrow()
        }
        return ExtractedMedia(
            assetKind = if (ext == "gif") "ANIMATED_IMAGE" else "IMAGE",
            mime = mime,
            extension = if (ext == "jpeg") "jpg" else ext,
        )
    }

    private fun encodeRgbaPng(width: Int, height: Int, rgba: ByteArray, temp: File) {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        try {
            bitmap.copyPixelsFromBuffer(ByteBuffer.wrap(rgba))
            temp.outputStream().use { out ->
                if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                    throw IllegalStateException(
                        SafBackgroundAssetGateway.errorText(BackgroundErrorCode.E_BG_DECODE_FAILED),
                    )
                }
            }
        } finally {
            bitmap.recycle()
        }
    }

    private fun looksLikeVideo(file: File, ext: String): Boolean {
        if (file.length() <= 0L) return false
        val head = ByteArray(16)
        val n = file.inputStream().use { it.read(head) }
        if (n < 4) return false
        return if (ext == "webm") {
            head[0] == 0x1A.toByte() && head[1] == 0x45.toByte() &&
                head[2] == 0xDF.toByte() && head[3] == 0xA3.toByte()
        } else {
            n >= 12 && head[4] == 'f'.code.toByte() && head[5] == 't'.code.toByte() &&
                head[6] == 'y'.code.toByte() && head[7] == 'p'.code.toByte()
        }
    }

    private fun newTempFile(repo: BackgroundRepository): File {
        val incoming = File(repo.dirForAssets(), ".incoming")
        if (!incoming.exists()) incoming.mkdirs()
        return File(incoming, "${UUID.randomUUID()}.tmp")
    }

    private data class ExtractedMedia(
        val assetKind: String,
        val mime: String,
        val extension: String,
    )

    private companion object {
        const val MAX_VIDEO_BYTES = 256L * 1024 * 1024
        const val MAX_IMAGE_BYTES = 32L * 1024 * 1024
        const val MAX_TEX_IMAGE_BYTES = 64L * 1024 * 1024
        const val MAX_RGBA_BYTES = 64L * 1024 * 1024
        const val MAX_IMAGE_PIXELS = 16_777_216L // 4096²
    }
}

/** Small indirection keeps the pure-JVM LZ4 decoder out of the importer API. */
private object Lz4BlockDecoderBridge {
    fun decompress(input: java.io.InputStream, expected: Long, out: java.io.OutputStream) {
        com.abyss.tools.core.common.background.Lz4BlockDecoder.decompress(input, expected, out)
    }
}
