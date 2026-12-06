package com.abyss.tools.core.preview.contract

/**
 * N-FPV-001 · 解析器 SPI。
 *
 * 与规格书的 PreviewRenderer 对齐，但拆成两层：
 *  - [FormatParser]（纯 Kotlin）：魔数/MIME/扩展名判定 + 解析，可纯 JVM 单测；
 *  - UI 层 DescriptorRenderer：把 [PreviewDescriptor] 画成 Compose。
 *
 * 这样「最易出错的格式识别与降级逻辑」彻底离开 Compose，符合分层纪律。
 */

/** 内容启发式探测结果：是否可按文本渲染。 */
data class TextProbe(
    val decodable: Boolean,
    val printableRatio: Float,
    val lineCount: Int,
    val charset: String?,
)

/** 路由输入：魔数 + MIME + 扩展名 + 文本启发式，四路证据一次给齐。 */
class FormatSignal(
    val head: ByteArray,
    val magic: MagicInfo?,
    val mime: String?,
    val extension: String?,
    val textProbe: TextProbe?,
    val fileName: String?,
) {
    val hasHead: Boolean get() = head.isNotEmpty()

    fun startsWith(vararg signatures: String): Boolean =
        signatures.any { sig ->
            val bytes = sig.decodeToString().toByteArray(Charsets.ISO_8859_1)
            head.size >= bytes.size && head.copyOfRange(0, bytes.size).contentEquals(bytes)
        }

    fun asciiHead(length: Int = 64): String {
        val n = minOf(length, head.size)
        return buildString(n) {
            for (i in 0 until n) {
                val c = head[i].toInt() and 0xFF
                append(if (c in 32..126) c.toChar() else '.')
            }
        }
    }
}

/** 匹配强度：Exact 优先于 Likely，None 不参与解析。 */
enum class Match { Exact, Likely, None }

/** 单一格式解析器：一个格式一个实现，注册进 [ParserRegistry]。 */
interface FormatParser {
    /** 稳定 key（如 "pdf" / "xlsx"），同时是 UI 层分发键。 */
    val key: String

    /**
     * 优先级：0–99 兜底、100–199 结构化文本、200–299 文档、300+ 容器与二进制。
     * 同优先级按 key 字典序，保证确定性（N-FPV-001 §3）。
     */
    val priority: Int

    fun supports(signal: FormatSignal): Match

    /**
     * 解析：只允许返回 Ok / Degraded，异常由编排层统一映射到降级链。
     * 实现必须遵守 [PreviewOptions] 的全部预算。
     */
    suspend fun parse(source: Source, request: PreviewRequest): PreviewResult
}

/**
 * 注册表：priority 降序 + key 字典序，确定性 tie-break。
 * 宿主可用 `+` 合并同 key 高优先级实现覆盖内置解析器。
 */
class ParserRegistry(parsers: List<FormatParser>) {
    private val ordered: List<FormatParser> =
        parsers.sortedWith(compareByDescending<FormatParser> { it.priority }.thenBy { it.key })
    private val byKey: Map<String, FormatParser> = ordered.associateBy { it.key }

    val all: List<FormatParser> get() = ordered

    fun byKey(key: String): FormatParser? = byKey[key]

    /** 三级路由的最终裁决：先 Exact，再 Likely，最后 null（落 Binary）。 */
    fun resolve(signal: FormatSignal, hint: PreviewHint = PreviewHint.Auto): FormatParser? {
        if (hint != PreviewHint.Auto) {
            val forced = byKey[hintKey(hint)]
            if (forced != null) return forced
        }
        val exact = ordered.filter { it.supports(signal) == Match.Exact }
        if (exact.isNotEmpty()) return exact.first()
        val likely = ordered.filter { it.supports(signal) == Match.Likely }
        return likely.firstOrNull()
    }

    operator fun plus(extra: List<FormatParser>): ParserRegistry =
        ParserRegistry(ordered.filter { base -> extra.none { it.key == base.key } } + extra)

    private fun hintKey(hint: PreviewHint): String = when (hint) {
        PreviewHint.Text -> "text"
        PreviewHint.Code -> "code"
        PreviewHint.Image -> "image"
        PreviewHint.Pdf -> "pdf"
        PreviewHint.Sheet -> "xlsx"
        PreviewHint.Archive -> "archive"
        PreviewHint.Auto -> ""
    }

    companion object {
        fun of(vararg parsers: FormatParser): ParserRegistry = ParserRegistry(parsers.toList())
    }
}
