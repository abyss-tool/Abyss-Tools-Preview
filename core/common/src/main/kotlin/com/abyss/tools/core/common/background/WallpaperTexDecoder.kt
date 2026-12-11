package com.abyss.tools.core.common.background

import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets

/**
 * Wallpaper Engine `.tex` header / payload decoder (pure JVM).
 *
 * The format knowledge is a Kotlin port of the MIT-licensed `mpkg-convert`
 * decoder by 缥缈之上 (https://github.com/piaomiaozhishang/mpkg-convert),
 * itself based on RePKG (MIT) and libsquish. The added streaming-oriented
 * header model keeps the payload offset so callers can copy a video texture
 * without loading the whole package entry into memory.
 *
 * Supported containers:
 *  - TEXV0004 (legacy, raw TEXB0001-like mip records)
 *  - TEXV0005 + TEXI0001 + TEXB0001..0004
 *
 * Supported decoded payloads:
 *  - embedded PNG/JPEG/GIF/WebP/... (FreeImageFormat)
 *  - raw RGBA8888 / RG88 / R8
 *  - DXT1 / DXT3 / DXT5
 *  - ETC2_RGBA8 (CPU fallback)
 *  - LZ4-compressed mip 0
 *  - MP4 video texture (descriptor only; the caller streams the payload)
 */
object WallpaperTexDecoder {

    const val MAX_HEADER_BYTES = 64 * 1024
    const val TEX_FORMAT_ETC2_EAC = 5
    const val FREE_IMAGE_MP4 = 35

    private const val FLAG_IS_VIDEO_TEXTURE = 32

    /** FreeImageFormat -> extension (subset relevant to Wallpaper Engine). */
    private val FREE_IMAGE_EXTENSIONS = mapOf(
        0 to "bmp", 1 to "ico", 2 to "jpg", 3 to "jng", 4 to "koa", 5 to "lbm",
        6 to "mng", 7 to "pbm", 8 to "pbm", 9 to "pcd", 10 to "pcx", 11 to "pgm",
        12 to "pgm", 13 to "png", 14 to "ppm", 15 to "ppm", 16 to "ras", 17 to "tga",
        18 to "tif", 19 to "wbmp", 20 to "psd", 21 to "cut", 22 to "xbm", 23 to "xpm",
        24 to "dds", 25 to "gif", 26 to "hdr", 27 to "g3", 28 to "sgi", 29 to "exr",
        30 to "j2k", 31 to "jp2", 32 to "pfm", 33 to "pict", 34 to "raw", 35 to "mp4",
    )

    private val MIME_BY_EXTENSION = mapOf(
        "png" to "image/png",
        "jpg" to "image/jpeg",
        "jpeg" to "image/jpeg",
        "gif" to "image/gif",
        "webp" to "image/webp",
        "bmp" to "image/bmp",
    )

    data class TexHeader(
        val containerVersion: String,
        val texFormat: Int,
        val flags: Int,
        /** Raw TEXI image dimensions, when present. */
        val imageWidth: Int,
        val imageHeight: Int,
        /** Mip 0 dimensions (may include power-of-two padding). */
        val mipWidth: Int,
        val mipHeight: Int,
        val imageFormat: Int,
        val isVideo: Boolean,
        val isLz4: Boolean,
        val payloadOffset: Int,
        val payloadSize: Int,
        val decompressedSize: Long,
    ) {
        val width: Int get() = if (imageWidth > 0) imageWidth else mipWidth
        val height: Int get() = if (imageHeight > 0) imageHeight else mipHeight
        val pixelCount: Long get() = width.toLong() * height.toLong()
    }

    sealed interface TexImage {
        data class Encoded(
            val width: Int,
            val height: Int,
            val bytes: ByteArray,
            val extension: String,
            val mime: String,
        ) : TexImage

        data class Rgba(
            val width: Int,
            val height: Int,
            val bytes: ByteArray,
        ) : TexImage
    }

    /**
     * Parse only the header / first mip descriptor.
     *
     * @param texBytes prefix containing at least the whole header
     * @param texSize full entry size, used to bound the payload range
     * @param mobileLayout true for PKGM (mobile) packages; TEXB0004 mip layout differs
     */
    fun parseHeader(
        texBytes: ByteArray,
        texSize: Int,
        mobileLayout: Boolean,
    ): Result<TexHeader> = runCatching {
        require(texSize >= 0) { "negative tex size" }
        val c = Cursor(texBytes, minOf(texSize, texBytes.size))
        val magic = c.readCString(16)
        return@runCatching when (magic) {
            "TEXV0004" -> parseV4(c, texSize)
            "TEXV0005" -> parseV5(c, texSize, mobileLayout)
            else -> throw TexFormatException("unsupported TEX magic: $magic")
        }
    }

    /**
     * Decode mip 0 of a static texture. Video textures must be streamed through
     * [payloadOffset] / [TexHeader.payloadSize] instead of this method.
     */
    fun decodeImage(texBytes: ByteArray, header: TexHeader): Result<TexImage> = runCatching {
        require(!header.isVideo) { "video texture must be streamed" }
        val payload = payloadBytes(texBytes, header)
        val ext = FREE_IMAGE_EXTENSIONS[header.imageFormat]
        if (header.imageFormat >= 0 && ext != null && ext != "raw" && ext != "mp4") {
            val mime = mimeOfExtension(ext)
                ?: throw TexFormatException("unsupported embedded image format: $ext")
            return@runCatching TexImage.Encoded(
                width = header.width,
                height = header.height,
                bytes = payload,
                extension = ext,
                mime = mime,
            )
        }

        val mip = decodePixels(header.texFormat, header.mipWidth, header.mipHeight, payload)
            ?: throw TexFormatException("unsupported tex format: ${header.texFormat}")
        val rgba = cropRgba(mip, header.mipWidth, header.mipHeight, header.width, header.height)
        TexImage.Rgba(header.width, header.height, rgba)
    }

    fun mimeOfExtension(extension: String): String? =
        MIME_BY_EXTENSION[extension.lowercase()]

    /** Extract/decompress mip 0 into memory. Caller must enforce pixel/size limits. */
    fun payloadBytes(texBytes: ByteArray, header: TexHeader): ByteArray {
        val start = header.payloadOffset
        val end = start.toLong() + header.payloadSize.toLong()
        if (start < 0 || end > texBytes.size) {
            throw TexFormatException("tex payload out of bounds")
        }
        val raw = texBytes.copyOfRange(start, end.toInt())
        return if (header.isLz4) {
            Lz4BlockDecoder.decompressToByteArray(
                ByteArrayInputStream(raw),
                header.decompressedSize,
            )
        } else {
            raw
        }
    }

    fun looksLikeMp4(bytes: ByteArray): Boolean {
        if (bytes.size < 12) return false
        if (bytes[4] != 'f'.code.toByte() || bytes[5] != 't'.code.toByte() ||
            bytes[6] != 'y'.code.toByte() || bytes[7] != 'p'.code.toByte()
        ) {
            return false
        }
        val brand = String(bytes, 8, 4, StandardCharsets.US_ASCII).lowercase()
        return brand in setOf("isom", "iso2", "mp41", "mp42", "avc1", "avc3", "msnv", "m4v ")
    }

    // ── Container parsers ────────────────────────────────────────────

    private fun parseV4(c: Cursor, texSize: Int): TexHeader {
        val texFormat = c.i32()
        val flags = c.i32()
        c.i32() // texture width
        c.i32() // texture height
        val imageWidth = c.i32()
        val imageHeight = c.i32()
        val imageCount = c.i32()
        if (imageCount != 1) {
            throw TexFormatException("TEXV0004 imageCount=$imageCount")
        }
        val mipWidth = c.i32()
        val mipHeight = c.i32()
        val payloadSize = c.i32()
        requireDimensions(mipWidth, mipHeight)
        if (payloadSize < 0) throw TexFormatException("negative payload size")
        val payloadOffset = c.position
        if (payloadOffset.toLong() + payloadSize.toLong() > texSize.toLong()) {
            throw TexFormatException("TEXV0004 payload out of bounds")
        }
        return TexHeader(
            containerVersion = "TEXV0004",
            texFormat = texFormat,
            flags = flags,
            imageWidth = imageWidth,
            imageHeight = imageHeight,
            mipWidth = mipWidth,
            mipHeight = mipHeight,
            imageFormat = -1,
            isVideo = false,
            isLz4 = false,
            payloadOffset = payloadOffset,
            payloadSize = payloadSize,
            decompressedSize = payloadSize.toLong(),
        )
    }

    private fun parseV5(c: Cursor, texSize: Int, mobileLayout: Boolean): TexHeader {
        val texi = c.readCString(16)
        if (texi != "TEXI0001") throw TexFormatException("unsupported TEX image magic: $texi")

        val texFormat = c.i32()
        val flags = c.i32()
        c.i32() // texture width
        c.i32() // texture height
        val imageWidth = c.i32()
        val imageHeight = c.i32()
        c.i32() // unkInt0
        val headerSaysVideo = (flags and FLAG_IS_VIDEO_TEXTURE) != 0

        val containerMagic = c.readCString(16)
        val imageCount = c.i32()
        if (imageCount <= 0) throw TexFormatException("imageCount=$imageCount")

        var imageFormat = -1
        val version = when (containerMagic) {
            "TEXB0001" -> 1
            "TEXB0002" -> 2
            "TEXB0003" -> {
                imageFormat = c.i32()
                3
            }
            "TEXB0004" -> {
                imageFormat = c.i32()
                val hasMipExtension = c.i32()
                if (hasMipExtension > 1) {
                    // Conditional texture variants use a different layout. The
                    // current importer can safely fall back to another asset
                    // rather than interpreting the variant table as mip bytes.
                    throw TexFormatException("conditional TEX variants are not supported")
                }
                if (hasMipExtension == 1 && imageFormat == -1) {
                    imageFormat = FREE_IMAGE_MP4
                }
                // PKGM writes the compact v3 mip record even under the TEXB0004
                // spelling. Desktop TEXB0004 uses the extended record only when
                // the per-mip extension bit is set.
                if (mobileLayout) 3 else if (hasMipExtension == 1) 4 else 3
            }
            else -> throw TexFormatException("unsupported TEX container: $containerMagic")
        }

        val mipCount = c.i32()
        if (mipCount <= 0) throw TexFormatException("mipCount=$mipCount")

        val mipWidth: Int
        val mipHeight: Int
        val isLz4: Boolean
        val decompressedSize: Long
        val payloadSize: Int
        when (version) {
            1 -> {
                mipWidth = c.i32()
                mipHeight = c.i32()
                payloadSize = c.i32()
                isLz4 = false
                decompressedSize = payloadSize.toLong()
            }
            2, 3 -> {
                mipWidth = c.i32()
                mipHeight = c.i32()
                isLz4 = c.i32() == 1
                decompressedSize = c.u32()
                payloadSize = c.i32()
            }
            4 -> {
                if (c.i32() != 1) throw TexFormatException("unexpected TEX v4 param1")
                if (c.i32() != 2) throw TexFormatException("unexpected TEX v4 param2")
                c.readCString(256)
                if (c.i32() != 1) throw TexFormatException("unexpected TEX v4 param3")
                mipWidth = c.i32()
                mipHeight = c.i32()
                isLz4 = c.i32() == 1
                decompressedSize = c.u32()
                payloadSize = c.i32()
            }
            else -> throw TexFormatException("unsupported TEX container version: $version")
        }
        requireDimensions(mipWidth, mipHeight)
        if (payloadSize < 0 || decompressedSize < 0) {
            throw TexFormatException("negative tex payload size")
        }
        val payloadOffset = c.position
        if (payloadOffset.toLong() + payloadSize.toLong() > texSize.toLong()) {
            throw TexFormatException("tex payload out of bounds")
        }
        val isVideo = headerSaysVideo || imageFormat == FREE_IMAGE_MP4
        return TexHeader(
            containerVersion = containerMagic,
            texFormat = texFormat,
            flags = flags,
            imageWidth = imageWidth,
            imageHeight = imageHeight,
            mipWidth = mipWidth,
            mipHeight = mipHeight,
            imageFormat = imageFormat,
            isVideo = isVideo,
            isLz4 = isLz4,
            payloadOffset = payloadOffset,
            payloadSize = payloadSize,
            decompressedSize = decompressedSize,
        )
    }

    // ── Pixel decoders ───────────────────────────────────────────────

    private fun decodePixels(format: Int, width: Int, height: Int, bytes: ByteArray): ByteArray? {
        if (width <= 0 || height <= 0) return null
        val pixels = width.toLong() * height.toLong()
        if (pixels > Int.MAX_VALUE / 4) return null
        return when (format) {
            0 -> {
                requireBytes(bytes, pixels * 4)
                bytes.copyOf(pixels.toInt() * 4)
            }
            4 -> {
                requireBlocks(bytes, width, height, 16)
                DxtDecoder.decompress(width, height, bytes, DxtDecoder.DXT5)
            }
            6 -> {
                requireBlocks(bytes, width, height, 16)
                DxtDecoder.decompress(width, height, bytes, DxtDecoder.DXT3)
            }
            7 -> {
                requireBlocks(bytes, width, height, 8)
                DxtDecoder.decompress(width, height, bytes, DxtDecoder.DXT1)
            }
            8 -> {
                requireBytes(bytes, pixels * 2)
                val out = ByteArray(pixels.toInt() * 4)
                for (i in 0 until pixels.toInt()) {
                    out[4 * i] = bytes[2 * i]
                    out[4 * i + 1] = bytes[2 * i + 1]
                    out[4 * i + 2] = 0
                    out[4 * i + 3] = (-1).toByte()
                }
                out
            }
            9 -> {
                requireBytes(bytes, pixels)
                val out = ByteArray(pixels.toInt() * 4)
                for (i in 0 until pixels.toInt()) {
                    val v = bytes[i]
                    out[4 * i] = v
                    out[4 * i + 1] = v
                    out[4 * i + 2] = v
                    out[4 * i + 3] = (-1).toByte()
                }
                out
            }
            TEX_FORMAT_ETC2_EAC -> decodeEtc2(width, height, bytes)
            else -> null
        }
    }

    private fun decodeEtc2(width: Int, height: Int, bytes: ByteArray): ByteArray {
        val blocksW = (width + 3) / 4
        val blocksH = (height + 3) / 4
        requireBytes(bytes, blocksW.toLong() * blocksH * 16)
        val rgba = ByteArray(width * height * 4)
        val one = ByteArray(64)
        var block = 0
        for (by in 0 until blocksH) {
            for (bx in 0 until blocksW) {
                Etc2CpuDecoder.decodeBlock(bytes, block * 16, one, 0)
                block++
                for (py in 0 until 4) {
                    val y = by * 4 + py
                    if (y >= height) continue
                    for (px in 0 until 4) {
                        val x = bx * 4 + px
                        if (x >= width) continue
                        val src = (py * 4 + px) * 4
                        val dst = (y * width + x) * 4
                        rgba[dst] = one[src]
                        rgba[dst + 1] = one[src + 1]
                        rgba[dst + 2] = one[src + 2]
                        rgba[dst + 3] = one[src + 3]
                    }
                }
            }
        }
        return rgba
    }

    private fun cropRgba(
        src: ByteArray,
        srcWidth: Int,
        srcHeight: Int,
        outWidth: Int,
        outHeight: Int,
    ): ByteArray {
        if (outWidth == srcWidth && outHeight == srcHeight) return src
        if (outWidth <= 0 || outHeight <= 0 || outWidth > srcWidth || outHeight > srcHeight) {
            throw TexFormatException("invalid crop ${outWidth}x$outHeight from ${srcWidth}x$srcHeight")
        }
        val out = ByteArray(outWidth * outHeight * 4)
        for (y in 0 until outHeight) {
            System.arraycopy(src, y * srcWidth * 4, out, y * outWidth * 4, outWidth * 4)
        }
        return out
    }

    private fun requireDimensions(width: Int, height: Int) {
        if (width <= 0 || height <= 0) {
            throw TexFormatException("invalid dimensions ${width}x$height")
        }
    }

    private fun requireBytes(bytes: ByteArray, needed: Long) {
        if (needed < 0 || needed > bytes.size.toLong()) {
            throw TexFormatException("payload short: need $needed, got ${bytes.size}")
        }
    }

    private fun requireBlocks(bytes: ByteArray, width: Int, height: Int, blockBytes: Int) {
        val blocks = ((width + 3) / 4).toLong() * ((height + 3) / 4).toLong()
        requireBytes(bytes, blocks * blockBytes)
    }

    private class Cursor(private val data: ByteArray, private val limit: Int) {
        var position: Int = 0
            private set

        fun i32(): Int {
            if (position + 4 > limit || position + 4 > data.size) {
                throw TexFormatException("truncated TEX header")
            }
            val p = position
            val v = (data[p].toInt() and 0xFF) or
                ((data[p + 1].toInt() and 0xFF) shl 8) or
                ((data[p + 2].toInt() and 0xFF) shl 16) or
                ((data[p + 3].toInt() and 0xFF) shl 24)
            position += 4
            return v
        }

        fun u32(): Long = i32().toLong() and 0xFFFFFFFFL

        fun readCString(maxLength: Int): String {
            val start = position
            while (position < limit && position < data.size && data[position] != 0.toByte()) {
                position++
                if (position - start > maxLength) {
                    throw TexFormatException("TEX string exceeds $maxLength bytes")
                }
            }
            if (position >= limit || position >= data.size) {
                throw TexFormatException("unterminated TEX string")
            }
            val value = String(data, start, position - start, StandardCharsets.US_ASCII)
            position++ // NUL
            return value
        }
    }

    class TexFormatException(message: String) : RuntimeException(message)
}
