package com.abyss.tools.core.preview.parser

import java.io.File
import java.io.RandomAccessFile

/**
 * N-FPV-007 · 字体元信息读取（sfnt name / maxp 表）。
 *
 * 只解析表目录与两张小表，不加载字形、不安装到系统、不写回源文件。
 * family 取 nameID=1，style 取 nameID=2，字形数取 maxp.numGlyphs。
 */
object FontInspector {

    data class Info(
        val family: String?,
        val style: String?,
        val glyphCount: Int?,
        val format: String,
    )

    fun inspect(file: File): Info {
        RandomAccessFile(file, "r").use { raf ->
            val header = ByteArray(12)
            if (raf.read(header) < 12) throw com.abyss.tools.core.preview.contract.CorruptException("字体文件过短")
            val magic = u32(header, 0)
            val format = when (magic) {
                0x00010000L -> "TTF"
                0x4F54544FL -> "OTF"
                0x74746366L -> "TTC"
                else -> "sfnt"
            }
            val numTables = u16(header, 4)
            var nameOffset = -1L
            var nameLength = -1L
            var maxpOffset = -1L
            for (i in 0 until numTables) {
                val record = ByteArray(16)
                if (raf.read(record) < 16) break
                val tag = String(record, 0, 4, Charsets.ISO_8859_1)
                val offset = u32(record, 8)
                val length = u32(record, 12)
                when (tag) {
                    "name" -> {
                        nameOffset = offset
                        nameLength = length
                    }
                    "maxp" -> maxpOffset = offset
                }
            }

            var family: String? = null
            var style: String? = null
            if (nameOffset >= 0 && nameLength > 0) {
                val table = ByteArray(nameLength.toInt().coerceAtMost(1 shl 20))
                raf.seek(nameOffset)
                raf.readFully(table)
                val names = readNames(table)
                family = names[1]
                style = names[2]
            }

            var glyphCount: Int? = null
            if (maxpOffset >= 0) {
                val maxp = ByteArray(6)
                raf.seek(maxpOffset)
                if (raf.read(maxp) >= 6) glyphCount = u16(maxp, 4)
            }

            return Info(family, style, glyphCount, format)
        }
    }

    private fun readNames(table: ByteArray): Map<Int, String> {
        if (table.size < 6) return emptyMap()
        val count = u16(table, 2)
        val stringOffset = u16(table, 4)
        val out = HashMap<Int, String>()
        for (i in 0 until count) {
            val base = 6 + i * 12
            if (base + 12 > table.size) break
            val platformId = u16(table, base)
            val nameId = u16(table, base + 6)
            val length = u16(table, base + 8)
            val offset = u16(table, base + 10)
            if (nameId !in intArrayOf(1, 2, 4, 6)) continue
            val start = stringOffset + offset
            if (start + length > table.size) continue
            val value = when (platformId) {
                0, 3 -> String(table, start, length, Charsets.UTF_16BE)
                else -> String(table, start, length, Charsets.ISO_8859_1)
            }
            if (value.isNotBlank()) out.putIfAbsent(nameId, value)
        }
        return out
    }

    private fun u16(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xFF shl 8) or (bytes[offset + 1].toInt() and 0xFF)

    private fun u32(bytes: ByteArray, offset: Int): Long =
        (bytes[offset].toLong() and 0xFF shl 24) or
            (bytes[offset + 1].toLong() and 0xFF shl 16) or
            (bytes[offset + 2].toLong() and 0xFF shl 8) or
            (bytes[offset + 3].toLong() and 0xFF)
}
