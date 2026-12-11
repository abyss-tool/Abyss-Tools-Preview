package com.abyss.tools.core.preview.parser

import com.abyss.tools.core.preview.contract.EntryMeta
import com.abyss.tools.core.preview.contract.TooLargeException
import com.abyss.tools.core.preview.contract.UnsafeArchiveException
import java.io.EOFException
import java.io.InputStream

/**
 * N-FPV-006 · tar / tar.gz 流式巡检（M3）。
 *
 * 纯流式：逐个读 512 字节头，数据块用 skip 跳过，绝不整包解压到内存或磁盘。
 * 与 [ArchiveLimits] 同一套防线：
 *  - 条目名拒绝 `..` / 绝对路径 / 反斜杠 / 超深层级；
 *  - 条目数与总解压量超限即中止（gzip bomb 由总量闸兜底）。
 *
 * 支持的子集：ustar / GNU tar 基本头、目录（typeflag '5'）、符号链接占位、
 * GNU LongLink（'L'）长文件名；pax 扩展头（'x'/'g'）跳过。
 */
class TarInspector(private val limits: ArchiveLimits = ArchiveLimits()) {

    data class Result(
        val entries: List<EntryMeta>,
        val totalBytes: Long,
        val truncated: Boolean,
    )

    fun inspect(input: InputStream): Result {
        val entries = ArrayList<EntryMeta>()
        var total = 0L
        var truncated = false
        var pendingLongName: String? = null

        while (true) {
            val header = readFully(input, HEADER_SIZE.toLong())
            if (header.size < HEADER_SIZE) break
            if (header.all { it == 0.toByte() }) break // 结尾双零块

            val typeFlag = header[TYPE_FLAG_OFFSET]
            var name = readString(header, 0, 100)
            val prefix = readString(header, 345, 155)
            if (prefix.isNotEmpty()) name = "$prefix/$name"
            val size = parseSize(header, SIZE_OFFSET, 12)
            val time = parseOctal(header, MTIME_OFFSET, 12)
    
            // GNU 长文件名：下一个数据块是真实名字
            if (typeFlag == 'L'.code.toByte()) {
                val nameBlock = readFully(input, align512(size))
                pendingLongName = readString(nameBlock, 0, size.toInt())
                continue
            }
            // pax 扩展头 / 全局头：跳过
            if (typeFlag == 'x'.code.toByte() || typeFlag == 'g'.code.toByte()) {
                skipFully(input, align512(size))
                continue
            }
            if (pendingLongName != null) {
                name = pendingLongName
                pendingLongName = null
            }

            val entryCount = entries.size
            if (entryCount + 1 > limits.maxEntries) {
                throw UnsafeArchiveException("tar 条目数超过 ${limits.maxEntries}")
            }
            limits.checkEntryName(name)
            total += size
            if (total > limits.maxTotalBytes) {
                throw UnsafeArchiveException("tar 解压总量超过 ${limits.maxTotalBytes} 字节")
            }

            val directory = typeFlag == '5'.code.toByte() || name.endsWith("/")
            val isSymlink = typeFlag == '2'.code.toByte()
            if (isSymlink) {
                throw UnsafeArchiveException("tar 含符号链接条目，已拒绝：$name")
            }

            entries.add(
                EntryMeta(
                    name = name,
                    size = size,
                    compressedSize = size,
                    crc = 0L,
                    directory = directory,
                    time = time,
                ),
            )

            // 数据块整体跳过（size 向上取整到 512 的倍数），绝不物化
            skipFully(input, align512(size))
        }
        return Result(entries, total, truncated)
    }

    // ── tar 头解析 ───────────────────────────────────────────────────────

    private fun readString(block: ByteArray, offset: Int, length: Int): String {
        val end = minOf(offset + length, block.size)
        var stop = offset
        while (stop < end && block[stop] != 0.toByte()) stop++
        return String(block, offset, stop - offset, Charsets.UTF_8).trim()
    }

    /** GNU 大文件用 base-256（首字节 0x80）编码，其余为八进制字符串。 */
    private fun parseSize(block: ByteArray, offset: Int, length: Int): Long {
        val first = block[offset].toInt() and 0xFF
        if (first and 0x80 != 0) {
            var value = (first and 0x7F).toLong()
            for (i in 1 until length) {
                value = (value shl 8) or (block[offset + i].toLong() and 0xFF)
            }
            return value
        }
        return parseOctal(block, offset, length)
    }

    private fun parseOctal(block: ByteArray, offset: Int, length: Int): Long {
        val text = readString(block, offset, length)
        if (text.isEmpty()) return 0L
        return text.filter { it != ' ' }.toLongOrNull(8) ?: 0L
    }

    private fun align512(size: Long): Long = (size + HEADER_SIZE - 1) / HEADER_SIZE * HEADER_SIZE

    private fun readFully(input: InputStream, length: Long): ByteArray {
        val buffer = ByteArray(length.toInt().coerceAtMost(MAX_READ))
        var read = 0
        while (read < buffer.size) {
            val n = input.read(buffer, read, buffer.size - read)
            if (n < 0) break
            read += n
        }
        return if (read == buffer.size) buffer else buffer.copyOf(read)
    }

    private fun skipFully(input: InputStream, length: Long) {
        var remaining = length
        while (remaining > 0) {
            val skipped = input.skip(remaining)
            if (skipped > 0) {
                remaining -= skipped
                continue
            }
            // skip 返回 0：读一个字节探底
            if (input.read() < 0) throw EOFException("tar 数据块提前结束")
            remaining -= 1
        }
    }

    companion object {
        const val HEADER_SIZE: Int = 512
        private const val TYPE_FLAG_OFFSET: Int = 156
        private const val SIZE_OFFSET: Int = 124
        private const val MTIME_OFFSET: Int = 136
        private const val MAX_READ: Int = 1024 * 1024

        /** ustar 魔数在偏移 257（"ustar\0" / GNU "ustar  \0"）。 */
        fun isTarHeader(head: ByteArray): Boolean {
            if (head.size < 262) return false
            val magic = String(head, 257, 5, Charsets.ISO_8859_1)
            return magic == "ustar"
        }
    }
}
