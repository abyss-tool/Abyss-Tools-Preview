package com.abyss.tools.core.common.background

import java.security.MessageDigest
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long

/**
 * N-BG-009 §5.3 / §5.4 · 全机扫描模型与本地索引契约（纯 JVM）。
 *
 * `abyss-mpkg-scan-v1` 是**发现层缓存**，不是 DC-014 资产清单（D-4）：
 * 不写 `BackgroundRepository`、不递增 `revision`、不登记资产、不进诊断
 * 导出；只存最小字段、7 天 TTL、可一键清理（FR-017）。
 *
 * 字段纪律（§5.4 表）：
 *  - `uri` 只存 `content://` 稳定引用（仅复开，不进 UI 全文展示）；
 *  - 不存包内条目正文 / bitmap / `project.json` 全文 / 设备标识符；
 *  - 读取时 schema / 字段类型 fail-closed；坏行跳过并让调用方记诊断，
 *    不整文件丢弃（同 N-VIZ-001 口径）。
 */

/** 扫描通道（A = MediaStore 快速索引；B = SAF 目录树；C = Shizuku 只读 find，可选）。 */
enum class ScanChannel { MEDIASTORE, TREE, SHIZUKU }

/** ZIP 场景包徽标（N-BG-005 受理形态；扫描 / 预览共用展示口径）。 */
const val MPKG_LABEL_ZIP_SCENE = "ZIP 场景包"

/** 扫描件判定：可读可判 / 授权失效（置灰保留）/ 待校验（头不足）。 */
enum class MpkgScanVerdict { VALID, NEED_AUTH, PENDING }

/** 一次用户发起的扫描请求（前台协程、可取消，FR-014）。 */
data class ScanRequest(
    val channels: Set<ScanChannel> = setOf(ScanChannel.MEDIASTORE, ScanChannel.TREE),
    /** 通道 B 的已授权目录树根（持久授权 URI 字符串）。 */
    val treeUris: List<String> = emptyList(),
    val limit: Int = MpkgScanIndex.RESULT_LIMIT,
)

/** 扫描进度（Loading 态：「已扫 N 个 · 找到 M 个」+ 通道徽标）。 */
data class ScanProgress(
    val scanned: Int,
    val candidates: Int,
    val channel: ScanChannel,
    val currentDirHint: String? = null,
)

/** 扫描结果：去重合并后的清单 + 截断标记 + 实际跑过的通道。 */
data class ScanResult(
    val items: List<MpkgScanItem>,
    val truncated: Boolean,
    val channels: Set<ScanChannel>,
)

/** 单个扫描件（§5.4 JSON 的 Kotlin 形态；序列化字段名与索引文件一致）。 */
@Serializable
data class MpkgScanItem(
    val uri: String,
    val displayName: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    /** sha256(head32 + size)；NEED_AUTH 条目无头可读 → 空串。 */
    val fingerprint: String = "",
    /** [MpkgContainerKind.name]（识别层容器归一）。 */
    val container: String = MpkgContainerKind.NONE.name,
    val containerLabel: String? = null,
    val version: String? = null,
    val entryCount: Int? = null,
    val previewPath: String? = null,
    val projectTitle: String? = null,
    val sourceChannels: List<String> = emptyList(),
    val readable: Boolean = true,
    val verdict: String = MpkgScanVerdict.VALID.name,
    val needsFullDecode: Boolean = false,
)

/** 索引文件形态（`filesDir/mpkg_scan/index.json`）。 */
object MpkgScanIndex {

    const val SCHEMA = "abyss-mpkg-scan-v1"
    const val TTL_DAYS = 7
    const val RESULT_LIMIT = 2000

    @Serializable
    data class IndexData(
        val schema: String = SCHEMA,
        val generatedAt: Long,
        val ttlDays: Int = TTL_DAYS,
        val items: List<MpkgScanItem> = emptyList(),
    )

    private val json = Json {
        ignoreUnknownKeys = false
        encodeDefaults = true
    }

    /**
     * 指纹（FR-015）：sha256(head32 + size) —— 不整包哈希，
     * 避免 9.5MB × N 的扫描 IO。
     */
    fun fingerprint(head: ByteArray, sizeBytes: Long): String {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(head)
        digest.update(
            byteArrayOf(
                (sizeBytes and 0xFF).toByte(),
                ((sizeBytes shr 8) and 0xFF).toByte(),
                ((sizeBytes shr 16) and 0xFF).toByte(),
                ((sizeBytes shr 24) and 0xFF).toByte(),
                ((sizeBytes shr 32) and 0xFF).toByte(),
                ((sizeBytes shr 40) and 0xFF).toByte(),
                ((sizeBytes shr 48) and 0xFF).toByte(),
                ((sizeBytes shr 56) and 0xFF).toByte(),
            ),
        )
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** 序列化（写盘前调用方负责原子替换）。 */
    fun serialize(data: IndexData): String =
        json.encodeToString(IndexData.serializer(), data)

    /**
     * 反序列化（fail-closed，FR-016）：
     *  - 顶层非对象 / schema 不符 / 字段类型坏 → null（整份丢弃重扫）；
     *  - 单条 item 坏 → 跳过该条（不整文件丢弃，§5.4「校验」行）。
     */
    fun deserialize(raw: String): IndexData? = runCatching {
        val root = Json.parseToJsonElement(raw) as? JsonObject ?: return null
        val schema = (root["schema"] as? JsonPrimitive)?.takeIf { it.isString }?.content
        if (schema != SCHEMA) return null
        val generatedAt = runCatching { root["generatedAt"]?.jsonPrimitive?.long }.getOrNull()
            ?: return null
        val ttlDays = runCatching { root["ttlDays"]?.jsonPrimitive?.long?.toInt() }.getOrNull()
            ?: TTL_DAYS
        val items = mutableListOf<MpkgScanItem>()
        val array = root["items"]?.jsonArray ?: return null
        for (element in array) {
            // 坏行跳过（记诊断由调用方承担：此处只保证不进 UI）。
            val item = runCatching {
                json.decodeFromJsonElement(MpkgScanItem.serializer(), element)
            }.getOrNull() ?: continue
            items += item
        }
        IndexData(
            generatedAt = generatedAt,
            ttlDays = ttlDays,
            items = items,
        )
    }.getOrNull()

    /** 7 天 TTL（FR-016：过期条目冷启自动剔除）。 */
    fun isExpired(generatedAt: Long, nowMs: Long): Boolean =
        nowMs - generatedAt > TTL_DAYS * 24L * 60 * 60 * 1000

    /**
     * 增量缓存命中（FR-016）：`(uri, size, lastModified)` 三元组未变
     * → 直接复用上轮条目，跳过 32 字节重读（AC-010 IO 计数断言口径）。
     */
    fun cacheHit(
        previous: List<MpkgScanItem>,
        uri: String,
        sizeBytes: Long,
        lastModifiedMs: Long,
    ): MpkgScanItem? = previous.firstOrNull {
        it.uri == uri && it.sizeBytes == sizeBytes && it.lastModifiedMs == lastModifiedMs
    }

    /**
     * 去重合并（FR-015）：`fingerprint` 主键 + `uri` 双键；
     * 跨通道命中合并 `sourceChannels`；结果上限 [RESULT_LIMIT]
     * （超出截断，truncated = true，UI 人话提示）。
     */
    fun merge(items: List<MpkgScanItem>, limit: Int = RESULT_LIMIT): Pair<List<MpkgScanItem>, Boolean> {
        val merged = LinkedHashMap<String, MpkgScanItem>()
        for (item in items) {
            val key = if (item.fingerprint.isNotEmpty()) {
                "fp:${item.fingerprint}"
            } else {
                "uri:${item.uri}"
            }
            val existing = merged[key]
            merged[key] = if (existing == null) {
                item
            } else {
                // 同一文件跨通道：合并来源徽标，保留首个可读判定（不猜）。
                val channels = (existing.sourceChannels + item.sourceChannels).distinct()
                val preferred = if (existing.verdict == MpkgScanVerdict.VALID.name) existing else item
                preferred.copy(sourceChannels = channels)
            }
        }
        val all = merged.values.toList()
        val truncated = all.size > limit
        return (if (truncated) all.take(limit) else all) to truncated
    }
}
