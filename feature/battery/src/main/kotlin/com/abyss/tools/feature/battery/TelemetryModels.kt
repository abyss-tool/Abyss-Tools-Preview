package com.abyss.tools.feature.battery

import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * 设备健康遥测数据模型（N-VIZ-001，P1 · M3 / DC-018 `abyss-telemetry-v1`）。
 *
 * 纪律（spec FR 表逐条对应）：
 *  - FR-001 纯 JVM 数据模型 + JSONL 追加写（`filesDir/telemetry/
 *    telemetry-YYYYMMDD.jsonl`，单行一 JSON）；
 *  - FR-002 采集调度由 WorkManager 承担（[TelemetryWorker]），本文件零
 *    Android 依赖、零网络依赖（AC-002：模块依赖图不含 core:update /
 *    okhttp，CI 门禁静态断言）；
 *  - FR-004 数据不出端：导出仅由用户显式触发（[TelemetryExport]，
 *    内容不含设备标识符与账号）；
 *  - FR-005 7 天滚动清理（[TelemetryStore.purgeOlderThan]）+ 显式全清
 *    （[TelemetryStore.clearAll]，删除后不可恢复由 UI 二次确认把关）；
 *  - 失败语义：温度 / 内存节点不可读 → 字段 null（绝不填 0）；坏 JSON
 *    行跳过并计数（不整文件丢弃）；磁盘写失败 → [Result.failure] 且
 *    [lastWriteError] 置值（Worker 停止采样，UI 显示 Error）。
 */

// ── DC-018 样本模型（不可读字段一律 null，绝不填 0）────────────────────

@Serializable
data class TelemetryBattery(
    /** 电量百分比 0-100；不可读 → null。 */
    val pct: Int? = null,
    /** 充电态；不可读 → null。 */
    val charging: Boolean? = null,
    /** 电池温度（0.1℃ 单位整数，BatteryManager 口径）；不可读 → null。 */
    val tempDeciC: Int? = null,
)

@Serializable
data class TelemetryMemory(
    /** 可用内存 MB；不可读 → null。 */
    val availMb: Long? = null,
    val totalMb: Long? = null,
)

@Serializable
data class TelemetryStorage(
    val availBytes: Long? = null,
    val totalBytes: Long? = null,
)

@Serializable
data class TelemetryNetEntry(
    val pkg: String,
    val rxBytes: Long,
    val txBytes: Long,
)

@Serializable
data class TelemetrySample(
    val schema: String = "abyss-telemetry-v1",
    /** 采样时刻 epoch ms（聚合与滚动清理的时间轴基准）。 */
    val sampledAt: Long,
    val battery: TelemetryBattery? = null,
    val memory: TelemetryMemory? = null,
    val storage: TelemetryStorage? = null,
    val netByApp: List<TelemetryNetEntry> = emptyList(),
    /** 前台应用类别（UsageStats 推导；不可读 → null 降级，不猜）。 */
    val foregroundCategory: String? = null,
)

object TelemetryParsers {

    /** 严格 JSON：坏行解码直接抛（调用方按「坏行跳过」口径处理，不整档丢弃）。 */
    private val json = Json {
        ignoreUnknownKeys = true
    }

    fun encodeLine(sample: TelemetrySample): String =
        json.encodeToString(TelemetrySample.serializer(), sample)

    /** 返回 null = 坏行（调用方计数 + 记诊断，继续处理后续行）。 */
    fun decodeLine(line: String): TelemetrySample? = runCatching {
        val sample = json.decodeFromString(TelemetrySample.serializer(), line)
        if (sample.schema != "abyss-telemetry-v1") null else sample
    }.getOrNull()
}

// ── 本地时序库（filesDir/telemetry/，JSONL 追加写）──────────────────────

/**
 * 遥测存储（构造只依赖 java.io.File —— 纯 JVM，TemporaryFolder 可单测）。
 *
 * 文件布局：`telemetry-YYYYMMDD.jsonl`（本地时区日切分）；追加写用
 * `Files.append` 语义（BufferedWriter append）；**写失败置
 * [lastWriteError]**（磁盘写满 → 停止采样，UI Error）；每次 append 前
 * 顺带执行 7 天滚动清理（AC-004：清理后目录内无过期文件）。
 */
class TelemetryStore(
    private val dir: File,
    private val clock: () -> Long = System::currentTimeMillis,
    private val zone: ZoneId = ZoneId.systemDefault(),
) {

    /** 坏行累计数（读档口径：跳过不丢弃，诊断展示）。 */
    var badLines: Int = 0
        private set

    /** 最近一次写失败原因（磁盘写满等；null = 健康）。 */
    @Volatile
    var lastWriteError: String? = null
        private set

    // ── 写入（追加 + 滚动清理）────────────────────────────────────

    /** 追加一条样本；失败 → failure（[lastWriteError] 置值，采样方应停止）。 */
    fun append(sample: TelemetrySample): Result<Unit> = runCatching {
        dir.mkdirs()
        val file = fileFor(sample.sampledAt)
        try {
            file.appendText(TelemetryParsers.encodeLine(sample) + "\n")
        } catch (e: IOException) {
            lastWriteError = "磁盘写入失败（可能已满）：${e.message ?: e.javaClass.simpleName}"
            throw e
        }
        purgeOlderThan(RETENTION_DAYS)
        Unit
    }

    // ── 读取（区间 + 坏行跳过）────────────────────────────────────

    /** 读取 [fromMs, toMs] 区间全部样本（乱序输入先按 sampledAt 排序）。 */
    fun loadRange(fromMs: Long, toMs: Long): List<TelemetrySample> {
        badLines = 0
        val samples = mutableListOf<TelemetrySample>()
        listFiles().forEach { file ->
            file.forEachLine { line ->
                val trimmed = line.trim()
                if (trimmed.isEmpty()) return@forEachLine
                val sample = TelemetryParsers.decodeLine(trimmed)
                if (sample == null) {
                    badLines++
                } else if (sample.sampledAt in fromMs..toMs) {
                    samples += sample
                }
            }
        }
        return samples.sortedBy { it.sampledAt }
    }

    /** 全部样本（清理确认前的规模展示等）。 */
    fun loadAll(): List<TelemetrySample> = loadRange(Long.MIN_VALUE, Long.MAX_VALUE)

    // ── 清理（滚动 + 全清）───────────────────────────────────────

    /**
     * 删除保留期外的日文件（返回删除数）。文件名即日期 —— 不打开文件，
     * 清理成本与样本量无关（AC-004）。
     */
    fun purgeOlderThan(days: Int): Int {
        val cutoff = LocalDate.now(zone).minusDays(days.toLong())
        var deleted = 0
        listFiles().forEach { file ->
            val date = dateOf(file) ?: return@forEach // 命名不符 → 不动（不猜）
            if (date.isBefore(cutoff)) {
                if (file.delete()) deleted++
            }
        }
        return deleted
    }

    /** 全清（FR-005「清理本设备遥测」：删除后不可恢复，UI 二次确认把关）。 */
    fun clearAll(): Result<Int> = runCatching {
        var deleted = 0
        listFiles().forEach { file ->
            if (file.delete()) deleted++
        }
        deleted
    }

    fun sampleFileCount(): Int = listFiles().size

    private fun listFiles(): List<File> =
        dir.listFiles { f -> f.isFile && f.name.startsWith(FILE_PREFIX) && f.name.endsWith(".jsonl") }
            .orEmpty()
            .sortedBy { it.name }

    private fun fileFor(epochMs: Long): File {
        val date = java.time.Instant.ofEpochMilli(epochMs).atZone(zone).toLocalDate()
        return File(dir, "$FILE_PREFIX${date.format(DATE_FORMAT)}.jsonl")
    }

    private fun dateOf(file: File): LocalDate? = runCatching {
        val raw = file.name.removePrefix(FILE_PREFIX).removeSuffix(".jsonl")
        LocalDate.parse(raw, DATE_FORMAT)
    }.getOrNull()

    companion object {
        const val DIRECTORY = "telemetry"
        const val FILE_PREFIX = "telemetry-"
        /** FR-005：默认保留 7 天，超期自动滚动清理。 */
        const val RETENTION_DAYS = 7
        private val DATE_FORMAT = java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd")

        fun create(root: File): TelemetryStore = TelemetryStore(File(root, DIRECTORY))
    }
}

// ── 导出载荷（FR-004：显式导出，零设备标识符）──────────────────────────

/**
 * 导出内容构建（纯函数，可单测）：`{schema, generatedAtMs, retentionDays,
 * samples[]}`。**不含**设备标识符 / 账号 / 安装 ID —— 敏感字段零出现由
 * [TelemetryTest] 断言（AC-005：DiagnosticBundleTest 同款口径）。
 */
object TelemetryExport {

    const val EXPORT_SCHEMA = "abyss-telemetry-export-v1"

    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = false
    }

    fun build(samples: List<TelemetrySample>, clock: () -> Long = System::currentTimeMillis): String {
        val samplesJson = JsonArray(samples.map { sample ->
            json.encodeToJsonElement(TelemetrySample.serializer(), sample)
        })
        val root = kotlinx.serialization.json.buildJsonObject {
            put("schema", EXPORT_SCHEMA)
            put("generatedAtMs", clock())
            put("retentionDays", TelemetryStore.RETENTION_DAYS)
            put("sampleCount", samples.size)
            put("samples", samplesJson)
        }
        return root.toString()
    }

    /** 敏感字段断言口径（AC-005）：导出文本不得含标识符键。 */
    val FORBIDDEN_KEYS = listOf(
        "androidId", "deviceId", "serial", "imei", "meid", "macAddress",
        "advertisingId", "accountId", "userName", "phoneNumber",
    )
}
