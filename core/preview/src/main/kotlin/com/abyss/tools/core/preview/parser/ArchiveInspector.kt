package com.abyss.tools.core.preview.parser

import com.abyss.tools.core.preview.contract.EntryMeta
import com.abyss.tools.core.preview.contract.UnsafeArchiveException
import java.io.File
import java.util.zip.ZipFile

/**
 * N-FPV-009 · 压缩包安全巡检。
 *
 * 与 `:core:update` 补丁引擎同一套防线（阈值以 N-FPV-009 为准）：
 *  - 条目数 ≤ [maxEntries]
 *  - 总解压 ≤ [maxTotalBytes]
 *  - 解压比 ≤ [maxRatio]（zip bomb 主判据）
 *  - 路径穿越（`..` / 绝对路径 / 反斜杠）直接拒绝
 *  - 目录深度 ≤ [maxDepth]
 *
 * 注意：本类只「列目录」，不解压。真正的解压发生在 APK / Office 条目的
 * 按需读取路径，那里同样受 [readEntry] 的单条目上限约束。
 */
class ArchiveLimits(
    val maxEntries: Int = 10_000,
    val maxTotalBytes: Long = 512L * 1024 * 1024,
    val maxRatio: Int = 100,
    val maxDepth: Int = 32,
    val maxEntryBytes: Long = 256L * 1024 * 1024,
) {
    fun checkEntryName(name: String) {
        if (name.isEmpty()) return
        if (name.startsWith("/") || name.startsWith("\\")) {
            throw UnsafeArchiveException("压缩包条目使用绝对路径：$name")
        }
        if (name.contains("\\")) throw UnsafeArchiveException("压缩包条目含反斜杠：$name")
        val segments = name.split('/')
        if (segments.any { it == ".." }) throw UnsafeArchiveException("压缩包条目路径穿越：$name")
        if (segments.count { it.isNotEmpty() } > maxDepth) {
            throw UnsafeArchiveException("压缩包条目层级过深（>$maxDepth）：$name")
        }
    }
}

data class ArchiveInfo(
    val entries: List<EntryMeta>,
    val totalUncompressed: Long,
    val totalCompressed: Long,
    val ratio: Double,
    val truncated: Boolean,
)

class ArchiveInspector(private val limits: ArchiveLimits = ArchiveLimits()) {

    fun inspect(file: File): ArchiveInfo {
        ZipFile(file).use { zip ->
            val entries = ArrayList<EntryMeta>()
            var totalUncompressed = 0L
            var totalCompressed = 0L
            var count = 0
            var truncated = false
            val enumeration = zip.entries()
            while (enumeration.hasMoreElements()) {
                val entry = enumeration.nextElement()
                count++
                if (count > limits.maxEntries) {
                    throw UnsafeArchiveException("压缩包条目数超过 ${limits.maxEntries}")
                }
                limits.checkEntryName(entry.name)
                val size = entry.size
                val compressed = entry.compressedSize
                if (size > limits.maxEntryBytes) {
                    throw UnsafeArchiveException("单个条目超过 ${limits.maxEntryBytes} 字节：${entry.name}")
                }
                totalUncompressed += size
                if (totalUncompressed > limits.maxTotalBytes) {
                    throw UnsafeArchiveException("解压总量超过 ${limits.maxTotalBytes} 字节")
                }
                if (compressed > 0) totalCompressed += compressed
                if (entries.size < limits.maxEntries) {
                    entries.add(
                        EntryMeta(
                            name = entry.name,
                            size = size,
                            compressedSize = compressed,
                            crc = entry.crc,
                            directory = entry.isDirectory,
                            time = entry.time,
                        ),
                    )
                } else {
                    truncated = true
                }
            }
            val ratio = if (totalCompressed > 0) {
                totalUncompressed.toDouble() / totalCompressed.toDouble()
            } else {
                0.0
            }
            if (ratio > limits.maxRatio) {
                throw UnsafeArchiveException(
                    "解压比 ${"%.1f".format(ratio)}:1 超过上限 ${limits.maxRatio}:1（疑似 zip bomb）",
                )
            }
            return ArchiveInfo(entries, totalUncompressed, totalCompressed, ratio, truncated)
        }
    }

    /** 按需读取单个条目（受单条目上限约束），用于 APK Manifest / Office XML。 */
    fun readEntry(file: File, name: String, maxBytes: Long = limits.maxEntryBytes): ByteArray {
        ZipFile(file).use { zip ->
            val entry = zip.getEntry(name) ?: throw UnsafeArchiveException("压缩包缺少条目：$name")
            if (entry.size > maxBytes) {
                throw UnsafeArchiveException("条目 $name 超过读取上限 ${maxBytes} 字节")
            }
            return zip.getInputStream(entry).use { input ->
                val buffer = ByteArray(64 * 1024)
                val out = java.io.ByteArrayOutputStream()
                var total = 0L
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    total += n
                    if (total > maxBytes) throw UnsafeArchiveException("条目 $name 读取超过上限")
                    out.write(buffer, 0, n)
                }
                out.toByteArray()
            }
        }
    }

    fun hasEntry(file: File, name: String): Boolean = ZipFile(file).use { it.getEntry(name) != null }

    /** 列出匹配前缀的条目名（如 word/media/）。 */
    fun listEntries(file: File, prefix: String, limit: Int = 200): List<String> {
        ZipFile(file).use { zip ->
            val out = ArrayList<String>()
            val e = zip.entries()
            while (e.hasMoreElements() && out.size < limit) {
                val name = e.nextElement().name
                if (name.startsWith(prefix)) out.add(name)
            }
            return out
        }
    }
}
