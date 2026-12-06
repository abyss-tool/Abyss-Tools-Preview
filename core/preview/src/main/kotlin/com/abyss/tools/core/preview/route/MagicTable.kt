package com.abyss.tools.core.preview.route

import com.abyss.tools.core.preview.contract.MagicInfo

/**
 * N-FPV-003 · 魔数表（前 64 条）。
 *
 * 只读文件头 64 字节即可判定绝大多数容器格式；魔数优先级最高（100），
 * 与 MIME / 扩展名冲突时以魔数为准（N-FPV-001 §3）。
 *
 * 支持多段签名：RIFF 容器的类型在偏移 8（WEBP / WAV / AVI），
 * MP4 的 ftyp 在偏移 4 —— 单一 offset 不够，故用 [parts]。
 */
data class MagicSignature(
    val name: String,
    val mime: String?,
    /** (offset, hex) 列表，全部命中才算匹配。 */
    val parts: List<Pair<Int, String>>,
) {
    fun matches(head: ByteArray): Boolean = parts.all { (offset, hex) ->
        val bytes = hex.hexBytes()
        head.size >= offset + bytes.size &&
            head.copyOfRange(offset, offset + bytes.size).contentEquals(bytes)
    }

    fun info(head: ByteArray): MagicInfo? =
        if (matches(head)) MagicInfo(name, mime, parts.first().first, parts.joinToString(",") { it.second })
        else null
}

private fun String.hexBytes(): ByteArray {
    val clean = replace(" ", "").replace(":", "")
    return ByteArray(clean.length / 2) { i ->
        ((Character.digit(clean[i * 2], 16) shl 4) + Character.digit(clean[i * 2 + 1], 16)).toByte()
    }
}

object MagicTable {

    val signatures: List<MagicSignature> = listOf(
        // ── 图片 ────────────────────────────────────────────────────────
        MagicSignature("PNG", "image/png", listOf(0 to "89 50 4E 47 0D 0A 1A 0A")),
        MagicSignature("JPEG", "image/jpeg", listOf(0 to "FF D8 FF")),
        MagicSignature("GIF", "image/gif", listOf(0 to "47 49 46 38")),
        MagicSignature("WEBP", "image/webp", listOf(0 to "52 49 46 46", 8 to "57 45 42 50")),
        MagicSignature("BMP", "image/bmp", listOf(0 to "42 4D")),
        MagicSignature("ICO", "image/x-icon", listOf(0 to "00 00 01 00")),
        MagicSignature("HEIC", "image/heic", listOf(4 to "66 74 79 70", 8 to "68 65 69 63")),
        // ── 文档 ────────────────────────────────────────────────────────
        MagicSignature("PDF", "application/pdf", listOf(0 to "25 50 44 46 2D")),
        MagicSignature("OLE2", "application/x-ole-storage", listOf(0 to "D0 CF 11 E0 A1 B1 1A E1")),
        MagicSignature("RTF", "application/rtf", listOf(0 to "7B 5C 72 74 66")),
        // ── 压缩与容器 ──────────────────────────────────────────────────
        MagicSignature("ZIP", "application/zip", listOf(0 to "50 4B 03 04")),
        MagicSignature("ZIP_EMPTY", "application/zip", listOf(0 to "50 4B 05 06")),
        MagicSignature("ZIP_SPANNED", "application/zip", listOf(0 to "50 4B 07 08")),
        MagicSignature("GZIP", "application/gzip", listOf(0 to "1F 8B")),
        MagicSignature("BZIP2", "application/x-bzip2", listOf(0 to "42 5A 68")),
        MagicSignature("XZ", "application/x-xz", listOf(0 to "FD 37 7A 58 5A 00")),
        MagicSignature("7Z", "application/x-7z-compressed", listOf(0 to "37 7A BC AF 27 1C")),
        MagicSignature("RAR", "application/vnd.rar", listOf(0 to "52 61 72 21 1A 07")),
        MagicSignature("TAR", "application/x-tar", listOf(257 to "75 73 74 61 72")),
        MagicSignature("WASM", "application/wasm", listOf(0 to "00 61 73 6D")),
        // ── 可执行与字节码 ───────────────────────────────────────────────
        MagicSignature("ELF", "application/x-elf", listOf(0 to "7F 45 4C 46")),
        MagicSignature("DEX", "application/vnd.android.dex", listOf(0 to "64 65 78 0A 30 33")),
        MagicSignature("CLASS", "application/java-vm", listOf(0 to "CA FE BA BE")),
        MagicSignature("PE", "application/vnd.microsoft.portable-executable", listOf(0 to "4D 5A")),
        // ── 媒体 ────────────────────────────────────────────────────────
        MagicSignature("OGG", "audio/ogg", listOf(0 to "4F 67 67 53")),
        MagicSignature("MP3_ID3", "audio/mpeg", listOf(0 to "49 44 33")),
        MagicSignature("MP3", "audio/mpeg", listOf(0 to "FF FB")),
        MagicSignature("AVIF", "image/avif", listOf(4 to "66 74 79 70", 8 to "61 76 69 66")),
        MagicSignature("MP4", "video/mp4", listOf(4 to "66 74 79 70")),
        MagicSignature("MATROSKA", "video/x-matroska", listOf(0 to "1A 45 DF A3")),
        MagicSignature("WAV", "audio/wav", listOf(0 to "52 49 46 46", 8 to "57 41 56 45")),
        MagicSignature("AVI", "video/x-msvideo", listOf(0 to "52 49 46 46", 8 to "41 56 49 20")),
        MagicSignature("FLAC", "audio/flac", listOf(0 to "66 4C 61 43")),
        MagicSignature("MIDI", "audio/midi", listOf(0 to "4D 54 68 64")),
        // ── 数据与字体 ──────────────────────────────────────────────────
        MagicSignature("SQLITE", "application/vnd.sqlite3", listOf(0 to "53 51 4C 69 74 65 20 66 6F 72 6D 61 74 20 33 00")),
        MagicSignature("TTF", "font/ttf", listOf(0 to "00 01 00 00")),
        MagicSignature("OTF", "font/otf", listOf(0 to "4F 54 54 4F")),
        MagicSignature("WOFF", "font/woff", listOf(0 to "77 4F 46 46")),
        MagicSignature("WOFF2", "font/woff2", listOf(0 to "77 4F 46 32")),
        MagicSignature("JP2", "image/jp2", listOf(0 to "00 00 00 0C 6A 50 20 20")),
        MagicSignature("JPEGXL", "image/jxl", listOf(0 to "FF 0A")),
    )

    /** 命中的第一条签名（列表顺序即优先级，同前缀时更具体的在前）。 */
    fun match(head: ByteArray): MagicInfo? {
        if (head.isEmpty()) return null
        for (sig in signatures) {
            sig.info(head)?.let { return it }
        }
        return null
    }

    /** 供测试与文档使用的签名数量。 */
    val size: Int get() = signatures.size

    /** 按名字查签名（测试与降级判定用）。 */
    fun byName(name: String): MagicSignature? = signatures.firstOrNull { it.name == name }
}
