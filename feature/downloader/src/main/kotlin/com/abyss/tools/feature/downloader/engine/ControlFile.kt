package com.abyss.tools.feature.downloader.engine

import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/**
 * N-DL-001 FR-004 / §6 —— 控制文件（`abyssdl-v1`）持久化。
 *
 * 双文件语义（上游 FR-DL-01 同构）：
 *  - `<name>.abyssdl.part`：预分配数据文件（引擎管理，完成断言通过才改名）；
 *  - `<name>.abyssdl.json`：本对象 —— 写盘必须 `tmp → fsync → 原子替换`，
 *    禁止原地覆写；坏 JSON / 字段越界一律拒载（fail-closed），调用方按
 *    「不当作真值」降级处理。
 */
object ControlFileStore {

    const val FORMAT = "abyssdl-v1"
    const val CONTROL_SUFFIX = ".abyssdl.json"
    const val PART_SUFFIX = ".abyssdl.part"
    const val TMP_SUFFIX = ".abyssdl.json.tmp"

    /** 上游 §6.2 状态字符串 ↔ 枚举（持久化面只认这四个字面量）。 */
    private val CHUNK_STATES = setOf("pending", "inflight", "done", "verified")

    @Serializable
    data class ChunkSpanJson(
        val start: Long,
        val endInclusive: Long,
        val state: String,
        val pos: Long,
    )

    @Serializable
    data class ControlFileV1(
        val ver: String,
        val seq: Long,
        val taskId: String,
        val createdAt: Long,
        val updatedAt: Long,
        val url: String,
        val mirrors: List<String>,
        val outName: String,
        val total: Long,
        val etag: String? = null,
        val lastModified: String? = null,
        val ranges: Boolean = true,
        val chunkSize: Long,
        val chunks: List<ChunkSpanJson>,
        val wholeFileSha256: String? = null,
        val verifyState: String = "NONE",
        /** FR-004 诚实告警位：控制文件损坏 / 数据文件缺失后全量重下。 */
        val degraded: Boolean = false,
    )

    /** fail-closed：未知键 / 坏 JSON / 结构漂移一律拒载（上游 NFR-3）。 */
    private val json = Json {
        ignoreUnknownKeys = false
        encodeDefaults = true
    }

    fun controlFile(dir: File, outName: String): File = File(dir, outName + CONTROL_SUFFIX)

    fun partFile(dir: File, outName: String): File = File(dir, outName + PART_SUFFIX)

    fun finalFile(dir: File, outName: String): File = File(dir, outName)

    /** 扫描目录下全部控制文件（冷启任务清单重建，FR-001）。 */
    fun listControlFiles(dir: File): List<File> =
        dir.listFiles { f -> f.name.endsWith(CONTROL_SUFFIX) }?.sortedBy { it.name } ?: emptyList()

    /**
     * 原子写盘：`tmp → FileOutputStream.fd.sync() → Files.move(REPLACE_EXISTING)`。
     * fsync 先于任何块被标 verified（上游 §6.2 写盘铁律）。
     */
    fun write(dir: File, control: ControlFileV1) {
        dir.mkdirs()
        val dst = controlFile(dir, control.outName)
        val tmp = File(dir, control.outName + TMP_SUFFIX)
        val bytes = json.encodeToString(ControlFileV1.serializer(), control).encodeToByteArray()
        FileOutputStream(tmp).use { out ->
            out.write(bytes)
            out.flush()
            out.fd.sync()
        }
        try {
            Files.move(
                tmp.toPath(),
                dst.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
        } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
            // 个别文件系统不支持原子移动 —— 退化为「替换」仍满足
            // 「先完整写 tmp 再替换」，禁原地覆写的不变量不变。
            Files.move(tmp.toPath(), dst.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    /** 拒载一切坏输入：坏 JSON / 版本不符 / 字段越界（调用方降级，不当真值）。 */
    fun load(file: File): ControlFileV1 {
        val control = try {
            json.decodeFromString(ControlFileV1.serializer(), file.readText())
        } catch (e: SerializationException) {
            throw ControlFileException("控制文件损坏：${e.message}", e)
        } catch (e: IllegalArgumentException) {
            throw ControlFileException("控制文件损坏：${e.message}", e)
        }
        validate(control)
        return control
    }

    private fun validate(c: ControlFileV1) {
        if (c.ver != FORMAT) throw ControlFileException("控制文件版本不符：${c.ver}")
        if (c.total <= 0L) throw ControlFileException("控制文件总长非法：${c.total}")
        if (c.chunkSize <= 0L) throw ControlFileException("控制文件块大小非法")
        if (c.taskId.isBlank() || c.outName.isBlank() || c.url.isBlank()) {
            throw ControlFileException("控制文件关键字段为空")
        }
        if (c.chunks.isEmpty()) throw ControlFileException("控制文件块表为空")
        var cursor = 0L
        c.chunks.forEach { span ->
            if (span.state !in CHUNK_STATES) throw ControlFileException("块状态非法：${span.state}")
            if (span.start != cursor) throw ControlFileException("块表有洞或乱序：$span")
            if (span.endInclusive < span.start || span.endInclusive >= c.total) {
                throw ControlFileException("块区间越界：$span")
            }
            if (span.pos !in span.start..(span.endInclusive + 1)) {
                throw ControlFileException("块 pos 越界：$span")
            }
            cursor = span.endInclusive + 1
        }
        if (cursor != c.total) throw ControlFileException("块表未覆盖总长")
    }

    /** 控制文件 ↔ 引擎块表互转（ChunkState 与持久化字面量的唯一换算处）。 */
    fun toSpanJson(spans: List<ChunkSpan>): List<ChunkSpanJson> =
        spans.map { ChunkSpanJson(it.start, it.endInclusive, it.state.name.lowercase(), it.pos) }

    fun fromSpanJson(spans: List<ChunkSpanJson>): List<ChunkSpan> =
        spans.map { ChunkSpan(it.start, it.endInclusive, ChunkState.valueOf(it.state.uppercase()), it.pos) }
}

/** 控制文件拒载异常（人话 message 直接进 TaskSnapshot.error）。 */
class ControlFileException(message: String, cause: Throwable? = null) : Exception(message, cause)
