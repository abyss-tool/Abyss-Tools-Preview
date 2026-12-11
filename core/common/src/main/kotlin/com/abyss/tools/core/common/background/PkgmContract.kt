package com.abyss.tools.core.common.background

/**
 * N-BG-006 §3.1 · `.mpkg` 真实容器（PKGM）解码契约（纯 JVM，零 Android 依赖）。
 *
 * Wallpaper Engine 导出的 PKG 家族是 `PKGM` / `PKGV` 前缀的**明文偏移容器**
 * （非 ZIP）：
 *  - 头部：u32 magicLen（=8）+ `"PKGM"` / `"PKGV"` + 4 字节 ASCII 版本 +
 *    u32 条目数；
 *  - 条目表 × N：u32 pathLen + UTF-8 路径 + u32 dataOffset + u32 dataSize；
 *  - 数据区：紧随条目表，明文不压缩，偏移相对数据区起点。
 *
 * 与 [MpkgContract]（N-BG-005 ZIP 形态）互补：本契约只**解码与浏览**，
 * 不解包落盘、不登记资产、不执行任何条目内容（fail-closed）。
 */
object PkgmContract {

    /** 移动端容器魔数（N-BG-006 §2 实测；保留既有常量语义）。 */
    const val MAGIC = "PKGM"

    /** 桌面端 scene.pkg 容器魔数（N-BG-011 扩展）。 */
    const val MAGIC_PKGV = "PKGV"

    internal val CONTAINER_MAGICS = setOf(MAGIC, MAGIC_PKGV)

    /** 条目数上限（防清单炸弹；真实样本 63，余量 32 倍）。 */
    const val MAX_ENTRIES = 2048

    /** 单路径字节上限（UTF-8 口径）。 */
    const val MAX_PATH_BYTES = 260

    /** 包体上限：浏览只读不解压，上限宽于 N-BG-005 的 32MiB 落盘口径。 */
    const val MAX_PACKAGE_BYTES = 256L * 1024 * 1024

    /**
     * Android 侧头部探读建议值：条目表极限 ≈ 2048 × (4 + 260 + 8) ≈ 557KB，
     * 2MiB 覆盖表 + 头部绰绰有余；不足以覆盖条目表即失败（不静默截断）。
     */
    const val HEAD_PROBE_BYTES = 2 * 1024 * 1024

    /** 版本号字节长度（"0016" ~ "0019" 等四位 ASCII 数字）。 */
    private const val VERSION_BYTES = 4

    /** [PkgmProjectSummary.description] 截断长度（浏览卡片预算）。 */
    private const val SUMMARY_DESC_LIMIT = 120

    /** 浏览分类（N-BG-006 §4 三平面：文本 / 图片 / 二进制元信息）。 */
    enum class EntryKind { JSON, SHADER, IMAGE, VIDEO, TEXTURE, MODEL, FONT, TEXT, BINARY }

    /** 解码后的单条条目（偏移相对数据区起点）。 */
    data class PkgmEntry(
        val path: String,
        val dataOffset: Long,
        val dataSize: Long,
        val kind: EntryKind,
    )

    /** 容器清单（校验通过后输出）。 */
    data class PkgmManifest(
        /** Full 8-byte family/version prefix, e.g. `PKGM0019` / `PKGV0012`. */
        val magic: String,
        /** Normalized container family. */
        val container: MpkgContainerKind,
        val version: String,
        /** 数据区在文件内的绝对起点（= 头部 + 条目表总长）。 */
        val dataRegionStart: Long,
        val entries: List<PkgmEntry>,
        val totalDataBytes: Long,
    )

    /** `project.json` 摘要（浏览器首屏元数据卡）。 */
    data class PkgmProjectSummary(
        val title: String,
        val type: String,
        val description: String,
    )

    /**
     * 容器解码（顺序即规格 N-BG-006 §5，全维度 fail-closed）：
     * 包体上限 → magicLen 域 → 魔数 + 版本 → 条目数域 → 逐条
     * （pathLen 域 / UTF-8 严格解码 / 穿越拒绝 / 偏移域）→ 数据区闭合。
     *
     * @param headBytes 文件头部探读字节（建议 [HEAD_PROBE_BYTES]；只需覆盖
     *   头部 + 完整条目表，数据区内容不参与解码）
     * @param fileSize 文件总字节
     */
    fun decode(headBytes: ByteArray, fileSize: Long): Result<PkgmManifest> = runCatching {
        if (fileSize <= 0 || fileSize > MAX_PACKAGE_BYTES) {
            throw ContractException(BackgroundErrorCode.E_BG_MPKG_BOMB, "包体 $fileSize 超限")
        }
        val view = ByteView(headBytes)
        val magicLen = view.u32()
        if (magicLen < MAGIC.length + VERSION_BYTES || magicLen > 64) {
            throw ContractException(BackgroundErrorCode.E_BG_MPKG_INVALID, "magicLen $magicLen")
        }
        val family = view.ascii(4)
        if (family !in CONTAINER_MAGICS) {
            throw ContractException(BackgroundErrorCode.E_BG_MPKG_INVALID, "魔数不符")
        }
        val version = view.ascii(magicLen - 4)
        if (version.length != VERSION_BYTES || version.any { it !in '0'..'9' }) {
            throw ContractException(BackgroundErrorCode.E_BG_MPKG_INVALID, "版本非四位数字")
        }
        val entryCount = view.u32()
        if (entryCount < 1 || entryCount > MAX_ENTRIES) {
            throw ContractException(BackgroundErrorCode.E_BG_MPKG_INVALID, "条目数 $entryCount 越界")
        }

        // 第一遍：解析条目表（记录表尾即数据区起点；偏移域校验需数据区大小，二遍收口）。
        val entries = ArrayList<PkgmEntry>(entryCount.toInt())
        val seen = HashSet<String>(entryCount.toInt())
        repeat(entryCount.toInt()) {
            val pathLen = view.u32()
            if (pathLen < 1 || pathLen > MAX_PATH_BYTES) {
                throw ContractException(BackgroundErrorCode.E_BG_MPKG_INVALID, "路径长度 $pathLen 越界")
            }
            val pathBytes = view.bytes(pathLen)
            val path = decodeUtf8Strict(pathBytes)
                ?: throw ContractException(BackgroundErrorCode.E_BG_MPKG_INVALID, "路径非合法 UTF-8")
            if (isTraversal(path)) {
                throw ContractException(BackgroundErrorCode.E_BG_PATH_TRAVERSAL, "路径穿越")
            }
            if (!seen.add(path)) {
                throw ContractException(BackgroundErrorCode.E_BG_MPKG_INVALID, "路径重复")
            }
            val offset = view.u32()
            val size = view.u32()
            entries += PkgmEntry(path, offset, size, classify(path))
        }
        val dataRegionStart = view.consumed
        val dataRegionSize = fileSize - dataRegionStart
        if (dataRegionSize < 0) {
            throw ContractException(BackgroundErrorCode.E_BG_MPKG_INVALID, "数据区为负")
        }

        // 第二遍：偏移域收口（不依赖链式连续 —— 那是打包器习惯而非格式承诺）。
        var total = 0L
        for (e in entries) {
            if (e.dataSize < 0 || e.dataOffset < 0 ||
                e.dataOffset > dataRegionSize || e.dataSize > dataRegionSize - e.dataOffset
            ) {
                throw ContractException(BackgroundErrorCode.E_BG_MPKG_INVALID, "条目偏移越界")
            }
            total += e.dataSize
        }
        PkgmManifest(
            magic = family + version,
            container = if (family == MAGIC_PKGV) {
                MpkgContainerKind.PKGV
            } else {
                MpkgContainerKind.PKGM
            },
            version = version,
            dataRegionStart = dataRegionStart,
            entries = entries,
            totalDataBytes = total,
        )
    }

    /**
     * 条目分类（N-BG-006 FR-003；按扩展名，大小写不敏感，无扩展名归 BINARY）。
     */
    fun classify(path: String): EntryKind {
        val name = path.substringAfterLast('/')
        val ext = name.substringAfterLast('.', "").lowercase()
        return when (ext) {
            "json" -> EntryKind.JSON
            "frag", "vert", "glsl" -> EntryKind.SHADER
            "gif", "jpg", "jpeg", "png", "webp" -> EntryKind.IMAGE
            "mp4", "m4v", "webm" -> EntryKind.VIDEO
            "tex" -> EntryKind.TEXTURE
            "mdl" -> EntryKind.MODEL
            "otf", "ttf" -> EntryKind.FONT
            "txt", "md", "cfg", "ini" -> EntryKind.TEXT
            else -> EntryKind.BINARY
        }
    }

    /**
     * `project.json` 摘要（FR-004）：title / type / description（截断 120 字）。
     * 未知键忽略；缺字段回空串；坏 JSON fail-closed（不猜内容）。
     */
    fun projectSummary(projectJson: String): Result<PkgmProjectSummary> = runCatching {
        val root = kotlinx.serialization.json.Json.parseToJsonElement(projectJson)
            as? kotlinx.serialization.json.JsonObject
            ?: throw ContractException(BackgroundErrorCode.E_BG_MPKG_INVALID, "project 非对象")
        fun str(key: String): String =
            (root[key] as? kotlinx.serialization.json.JsonPrimitive)?.content ?: ""
        PkgmProjectSummary(
            title = str("title").ifBlank { str("name") },
            type = str("type"),
            description = str("description").take(SUMMARY_DESC_LIMIT),
        )
    }

    /**
     * JSON 浏览重排（FR-005）：合法输入缩进重排；失败**原文返回**
     * —— 格式化是浏览增强，不因格式化失败阻断内容查看。
     */
    fun prettyJson(raw: String): String = runCatching {
        val element = kotlinx.serialization.json.Json.parseToJsonElement(raw)
        kotlinx.serialization.json.Json {
            prettyPrint = true
            prettyPrintIndent = "  "
        }.encodeToString(kotlinx.serialization.json.JsonElement.serializer(), element)
    }.getOrDefault(raw)

    // ── 内部工具 ─────────────────────────────────────────────────────

    /**
     * 路径穿越拒绝：绝对路径 / 上跳段 / 反斜杠 / NUL 与控制字符 / 空段。
     * 注：空格合法（真实样本存在含空格文件名，N-BG-006 §2）。
     */
    private fun isTraversal(path: String): Boolean =
        path.startsWith("/") || path.startsWith("\\") || path.contains("..") ||
            path.contains('\\') || path.any { it.code <= 0x1F } ||
            path.split('/').any { it.isEmpty() || it == "." }

    /** 严格 UTF-8 解码：任何非法字节序列返回 null（不吞错、不替换字符）。 */
    private fun decodeUtf8Strict(bytes: ByteArray): String? = try {
        val decoder = java.nio.charset.StandardCharsets.UTF_8.newDecoder()
        decoder.decode(java.nio.ByteBuffer.wrap(bytes)).toString()
    } catch (_: java.nio.charset.CharacterCodingException) {
        null
    }

    /** 头部小端字节游标（只读；越界即抛 [ContractException]，不静默截断）。 */
    private class ByteView(private val data: ByteArray) {
        var consumed = 0L
            private set

        fun u32(): Long {
            val p = consumed
            if (p < 0 || p + 4 > data.size) {
                throw ContractException(BackgroundErrorCode.E_BG_MPKG_INVALID, "头部探读不足")
            }
            val v = (data[p.toInt()].toLong() and 0xFF) or
                ((data[p.toInt() + 1].toLong() and 0xFF) shl 8) or
                ((data[p.toInt() + 2].toLong() and 0xFF) shl 16) or
                ((data[p.toInt() + 3].toLong() and 0xFF) shl 24)
            consumed = p + 4
            return v
        }

        fun bytes(n: Long): ByteArray {
            val p = consumed
            if (p < 0 || n < 0 || p + n > data.size) {
                throw ContractException(BackgroundErrorCode.E_BG_MPKG_INVALID, "头部探读不足")
            }
            val out = data.copyOfRange(p.toInt(), (p + n).toInt())
            consumed = p + n
            return out
        }

        fun ascii(n: Long): String {
            val raw = bytes(n)
            if (raw.any { it.toLong() and 0xFF > 0x7F }) {
                throw ContractException(BackgroundErrorCode.E_BG_MPKG_INVALID, "非 ASCII 魔数区")
            }
            return String(raw, java.nio.charset.StandardCharsets.US_ASCII)
        }
    }
}
