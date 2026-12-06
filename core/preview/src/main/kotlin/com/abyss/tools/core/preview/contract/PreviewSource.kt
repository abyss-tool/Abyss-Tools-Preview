package com.abyss.tools.core.preview.contract

import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile

/**
 * N-FPV-001 · 只读数据源抽象。
 *
 * 解析层只认 [Source]，不碰 Context / ContentResolver —— 这是「路由与解析可纯
 * JVM 测试」成立的前提。Android 实现见 render 层 [com.abyss.tools.core.preview.render.AndroidSources]。
 *
 * 安全约束：
 *  - 永远只读：实现层不得返回可写 FD；
 *  - 有界读取：[readAt] 一次最多读 [MAX_CHUNK] 字节，防一次性 readBytes() 撑爆堆；
 *  - 可选本地副本：ZipFile / PdfRenderer 需要可随机访问的文件，[localFile] 由
 *    实现层在 app 私有目录提供临时副本（随机文件名，用毕删除）。
 */
interface Source : Closeable {
    /** 源大小（未知时返回 -1，解析层必须按「未知」处理）。 */
    val size: Long

    /** 打开一个新的只读流。 */
    @Throws(IOException::class)
    fun open(): InputStream

    /** 读取 [offset, offset+length) 区间；越界自动截断。 */
    @Throws(IOException::class)
    fun readAt(offset: Long, length: Int): ByteArray {
        val total = if (size > 0) size else Long.MAX_VALUE
        val want = minOf(length.toLong(), (total - offset).coerceAtLeast(0L)).toInt()
        if (want <= 0) return ByteArray(0)
        open().use { input ->
            var skipped = 0L
            while (skipped < offset) {
                val s = input.skip(offset - skipped)
                if (s <= 0) break
                skipped += s
            }
            val buffer = ByteArray(want)
            var read = 0
            while (read < want) {
                val n = input.read(buffer, read, want - read)
                if (n < 0) break
                read += n
            }
            return if (read == want) buffer else buffer.copyOf(read)
        }
    }

    /** 可随机访问的本地文件副本；不支持则返回 null（解析层须有降级路径）。 */
    @Throws(IOException::class)
    fun localFile(): File? = null

    companion object {
        /** 单次读取上限：4MB（hex 头 / 魔数 / 表格窗口都远小于此）。 */
        const val MAX_CHUNK: Int = 4 * 1024 * 1024
    }
}

/** 内存数据源：单测与「示例文件」入口使用。 */
class ByteArraySource(private val data: ByteArray) : Source {
    override val size: Long = data.size.toLong()
    override fun open(): InputStream = data.inputStream()
    override fun readAt(offset: Long, length: Int): ByteArray {
        if (offset >= data.size) return ByteArray(0)
        val end = minOf(data.size.toLong(), offset + length).toInt()
        return data.copyOfRange(offset.toInt(), end)
    }

    override fun close() = Unit
}

/** 文件数据源：app 私有副本 / 示例文件。 */
class FileSource(private val file: File) : Source {
    override val size: Long = file.length()
    override fun open(): InputStream = FileInputStream(file)
    override fun localFile(): File = file

    override fun readAt(offset: Long, length: Int): ByteArray {
        if (offset >= size) return ByteArray(0)
        val want = minOf(length.toLong(), size - offset).toInt()
        val buffer = ByteArray(want)
        var read = 0
        RandomAccessFile(file, "r").use { raf ->
            raf.seek(offset)
            while (read < want) {
                val n = raf.read(buffer, read, want - read)
                if (n < 0) break
                read += n
            }
        }
        return if (read == want) buffer else buffer.copyOf(read)
    }

    override fun close() = Unit
}

/** 预览域异常基类：所有解析失败都收敛为 [DegradeReason]，由编排层映射。 */
open class PreviewException(
    val reason: DegradeReason,
    message: String,
    cause: Throwable? = null,
) : IOException(message, cause)

class UnsupportedFormatException(message: String) :
    PreviewException(DegradeReason.Unsupported, message)

class EncryptedException(message: String) :
    PreviewException(DegradeReason.Encrypted, message)

class CorruptException(message: String, cause: Throwable? = null) :
    PreviewException(DegradeReason.Corrupt, message, cause)

class TooLargeException(message: String) :
    PreviewException(DegradeReason.TooLarge, message)

class UnsafeArchiveException(message: String) :
    PreviewException(DegradeReason.UnsafeArchive, message)

class UnsafeXmlException(message: String) :
    PreviewException(DegradeReason.UnsafeXml, message)

class TimeoutException(message: String = "解析超时") :
    PreviewException(DegradeReason.Timeout, message)

/** 结构化解析的共享预算：深度 / 节点 / 条目三闸，超限抛 [TooLargeException]。 */
class ParseBudget(
    private val maxDepth: Int,
    private val maxNodes: Int,
) {
    private var nodes: Int = 0

    fun enter(depth: Int) {
        if (depth > maxDepth) throw TooLargeException("嵌套深度超过 $maxDepth")
    }

    fun node() {
        nodes++
        if (nodes > maxNodes) throw TooLargeException("节点数超过 $maxNodes")
    }

    val nodeCount: Int get() = nodes
}
