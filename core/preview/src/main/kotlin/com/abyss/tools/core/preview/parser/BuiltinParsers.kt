package com.abyss.tools.core.preview.parser

import com.abyss.tools.core.preview.contract.DegradeReason
import com.abyss.tools.core.preview.contract.FormatParser
import com.abyss.tools.core.preview.contract.FormatSignal
import com.abyss.tools.core.preview.contract.Match
import com.abyss.tools.core.preview.contract.PreviewDescriptor
import com.abyss.tools.core.preview.contract.PreviewRequest
import com.abyss.tools.core.preview.contract.PreviewResult
import com.abyss.tools.core.preview.contract.Source
import java.io.File

/**
 * N-FPV-001 · 内置解析器集合。
 *
 * 优先级分段（与规格书一致）：
 *  0–99 兜底、100–199 结构化文本、200–299 文档、300+ 容器与二进制。
 *
 * 每个解析器只回答「我能不能处理」和「处理结果是什么」，不负责降级
 * （降级链在 [PreviewParser] 里统一编排）。
 */
object BuiltinParsers {

    val all: List<FormatParser> = listOf(
        BinaryParser(),
        TextParser(),
        CsvParserAdapter(),
        JsonParserAdapter(),
        XmlParserAdapter(),
        YamlParserAdapter(),
        MarkdownParserAdapter(),
        CodeParserAdapter(),
        HtmlParserAdapter(),
        ImageParserAdapter(),
        SvgParserAdapter(),
        PdfParserAdapter(),
        XlsxParserAdapter(),
        DocxParserAdapter(),
        PptxParserAdapter(),
        ArchiveParserAdapter(),
        ApkParserAdapter(),
        EpubParserAdapter(),
        RtfParserAdapter(),
        FontParserAdapter(),
        MediaParserAdapter(),
    )

}

// ── 工具（顶层 internal，供本包解析器复用）──────────────────────────────

internal fun readText(source: Source, maxBytes: Int): String {
    val bytes = source.readAt(0, maxBytes)
    return TextCodec.detect(bytes).text
}

internal fun localFile(source: Source): File =
    source.localFile() ?: throw com.abyss.tools.core.preview.contract.UnsupportedFormatException(
        "该格式需要可随机访问的本地副本",
    )

internal fun isZip(magic: com.abyss.tools.core.preview.contract.MagicInfo?): Boolean =
    magic != null && (magic.name == "ZIP" || magic.name == "ZIP_EMPTY" || magic.name == "ZIP_SPANNED")

// ── 二进制兜底 ───────────────────────────────────────────────────────────

class BinaryParser : FormatParser {
    override val key = "binary"
    override val priority = 0

    override fun supports(signal: FormatSignal): Match = Match.Likely

    override suspend fun parse(source: Source, request: PreviewRequest): PreviewResult {
        val head = source.readAt(0, 4096)
        val sha = Sha256.of(source)
        return PreviewResult.Ok(
            PreviewDescriptor.Binary(
                magic = signalMagic(source),
                sha256 = sha,
                head = head,
                size = source.size,
            ),
        )
    }

    private fun signalMagic(source: Source): com.abyss.tools.core.preview.contract.MagicInfo? {
        val head = source.readAt(0, 64)
        return com.abyss.tools.core.preview.route.MagicTable.match(head)
    }
}

// ── 文本 ─────────────────────────────────────────────────────────────────

class TextParser : FormatParser {
    override val key = "text"
    override val priority = 10
    private val maxLines = 5_000

    override fun supports(signal: FormatSignal): Match {
        val ext = signal.extension
        if (ext == "txt" || ext == "log" || ext == "text") return Match.Exact
        val probe = signal.textProbe ?: return Match.None
        return if (probe.decodable) Match.Likely else Match.None
    }

    override suspend fun parse(source: Source, request: PreviewRequest): PreviewResult {
        val bytes = source.readAt(0, minOf(source.size, 8L * 1024 * 1024).toInt())
        val decoded = TextCodec.detect(bytes)
        val allLines = decoded.text.lines()
        val truncated = allLines.size > maxLines
        val lines = if (truncated) allLines.take(maxLines) else allLines
        return PreviewResult.Ok(
            PreviewDescriptor.Text(
                lines = lines,
                encoding = decoded.charset,
                truncated = truncated,
                lineCount = allLines.size,
            ),
        )
    }
}

// ── 代码 ─────────────────────────────────────────────────────────────────

class CodeParserAdapter : FormatParser {
    override val key = "code"
    override val priority = 140
    private val maxLines = 5_000

    override fun supports(signal: FormatSignal): Match {
        val ext = signal.extension ?: return Match.None
        if (com.abyss.tools.core.preview.route.ExtensionTable.familyOfExtension(ext) ==
            com.abyss.tools.core.preview.route.FormatFamily.Code
        ) {
            return Match.Exact
        }
        return Match.None
    }

    override suspend fun parse(source: Source, request: PreviewRequest): PreviewResult {
        val bytes = source.readAt(0, minOf(source.size, 8L * 1024 * 1024).toInt())
        val decoded = TextCodec.detect(bytes)
        val allLines = decoded.text.lines()
        val truncated = allLines.size > maxLines
        val lines = if (truncated) allLines.take(maxLines) else allLines
        val language = request.options.language
            ?: com.abyss.tools.core.preview.route.ExtensionTable.languageOf(request.displayName)
        return PreviewResult.Ok(
            PreviewDescriptor.Code(
                lines = lines,
                language = language,
                encoding = decoded.charset,
                truncated = truncated,
            ),
        )
    }
}

// ── Markdown ─────────────────────────────────────────────────────────────

class MarkdownParserAdapter : FormatParser {
    override val key = "markdown"
    override val priority = 130

    override fun supports(signal: FormatSignal): Match {
        val ext = signal.extension
        if (ext == "md" || ext == "markdown" || ext == "mdown" || ext == "mkd") return Match.Exact
        return Match.None
    }

    override suspend fun parse(source: Source, request: PreviewRequest): PreviewResult {
        val text = readText(source, 2 * 1024 * 1024)
        val result = MarkdownParser.parse(text)
        return PreviewResult.Ok(PreviewDescriptor.Markdown(result.blocks, result.toc))
    }
}

// ── JSON ─────────────────────────────────────────────────────────────────

class JsonParserAdapter : FormatParser {
    override val key = "json"
    override val priority = 120

    override fun supports(signal: FormatSignal): Match {
        val ext = signal.extension
        if (ext == "json" || ext == "json5" || ext == "jsonl" || ext == "geojson") return Match.Exact
        val mime = com.abyss.tools.core.preview.route.MimeNormalizer.normalize(signal.mime)
        return if (mime == "application/json") Match.Exact else Match.None
    }

    override suspend fun parse(source: Source, request: PreviewRequest): PreviewResult {
        val text = readText(source, 4 * 1024 * 1024)
        val root = JsonParser.parse(text, request.options.maxTreeDepth, request.options.maxTreeNodes)
        return PreviewResult.Ok(
            PreviewDescriptor.Structured(
                root = root,
                format = com.abyss.tools.core.preview.contract.StructuredFormat.Json,
                raw = text,
                truncated = false,
            ),
        )
    }
}

// ── XML ──────────────────────────────────────────────────────────────────

class XmlParserAdapter : FormatParser {
    override val key = "xml"
    override val priority = 120

    override fun supports(signal: FormatSignal): Match {
        val ext = signal.extension
        if (ext == "xml" || ext == "plist" || ext == "xsl" || ext == "xsd") return Match.Exact
        val mime = com.abyss.tools.core.preview.route.MimeNormalizer.normalize(signal.mime)
        return if (mime != null && (mime == "application/xml" || mime == "text/xml")) Match.Exact else Match.None
    }

    override suspend fun parse(source: Source, request: PreviewRequest): PreviewResult {
        val text = readText(source, 4 * 1024 * 1024)
        val root = XmlParser.parse(text, request.options.maxTreeDepth, request.options.maxTreeNodes)
        return PreviewResult.Ok(
            PreviewDescriptor.Structured(
                root = root,
                format = com.abyss.tools.core.preview.contract.StructuredFormat.Xml,
                raw = text,
                truncated = false,
            ),
        )
    }
}

// ── YAML ─────────────────────────────────────────────────────────────────

class YamlParserAdapter : FormatParser {
    override val key = "yaml"
    override val priority = 120

    override fun supports(signal: FormatSignal): Match {
        val ext = signal.extension
        if (ext == "yml" || ext == "yaml") return Match.Exact
        return Match.None
    }

    override suspend fun parse(source: Source, request: PreviewRequest): PreviewResult {
        val text = readText(source, 4 * 1024 * 1024)
        val root = YamlParser.parse(text, request.options.maxTreeDepth, request.options.maxTreeNodes)
        return PreviewResult.Ok(
            PreviewDescriptor.Structured(
                root = root,
                format = com.abyss.tools.core.preview.contract.StructuredFormat.Yaml,
                raw = text,
                truncated = false,
            ),
        )
    }
}

// ── CSV ──────────────────────────────────────────────────────────────────

class CsvParserAdapter : FormatParser {
    override val key = "csv"
    override val priority = 110

    override fun supports(signal: FormatSignal): Match {
        val ext = signal.extension
        if (ext == "csv" || ext == "tsv") return Match.Exact
        val mime = com.abyss.tools.core.preview.route.MimeNormalizer.normalize(signal.mime)
        return if (mime == "text/csv" || mime == "text/tab-separated-values") Match.Exact else Match.None
    }

    override suspend fun parse(source: Source, request: PreviewRequest): PreviewResult {
        val bytes = source.readAt(0, minOf(source.size, 8L * 1024 * 1024).toInt())
        val result = CsvParser.parse(
            bytes = bytes,
            maxRows = request.options.sheetWindowRows,
            maxCols = request.options.sheetWindowCols,
        )
        val sheet = CsvParser.toSheet(request.displayName ?: "Sheet1", result, request.options.sheetWindowCols)
        return PreviewResult.Ok(PreviewDescriptor.Table(listOf(sheet), 0, result.truncated))
    }
}

// ── HTML ─────────────────────────────────────────────────────────────────

class HtmlParserAdapter : FormatParser {
    override val key = "html"
    override val priority = 150

    override fun supports(signal: FormatSignal): Match {
        val ext = signal.extension
        if (ext == "html" || ext == "htm" || ext == "xhtml") return Match.Exact
        val mime = com.abyss.tools.core.preview.route.MimeNormalizer.normalize(signal.mime)
        return if (mime == "text/html") Match.Exact else Match.None
    }

    override suspend fun parse(source: Source, request: PreviewRequest): PreviewResult {
        val raw = readText(source, 2 * 1024 * 1024)
        val sanitized = sanitize(raw)
        return PreviewResult.Ok(PreviewDescriptor.Html(sanitized, extractTitle(raw)))
    }

    private fun extractTitle(raw: String): String? =
        Regex("<title[^>]*>([^<]{0,200})</title>", RegexOption.IGNORE_CASE)
            .find(raw)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotBlank() }

    /**
     * HTML 净化：剥 script/style/iframe/object/embed/on* 事件与 javascript: URL。
     * WebView 侧还有 blockNetworkLoads + shouldInterceptRequest 双保险。
     */
    fun sanitize(raw: String): String {
        var text = raw
        for (tag in listOf("script", "style", "iframe", "object", "embed", "noscript")) {
            text = Regex("<$tag[^>]*>.*?</$tag>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                .replace(text, "")
        }
        text = Regex("<script[^>]*/>", RegexOption.IGNORE_CASE).replace(text, "")
        text = Regex("\\son[a-zA-Z]+\\s*=\\s*(\"[^\"]*\"|'[^']*'|[^\\s>]+)", RegexOption.IGNORE_CASE)
            .replace(text, "")
        text = Regex("javascript:", RegexOption.IGNORE_CASE).replace(text, "blocked:")
        text = Regex("<link[^>]*>", RegexOption.IGNORE_CASE).replace(text, "")
        return text
    }
}

// ── 图片 ─────────────────────────────────────────────────────────────────

class ImageParserAdapter : FormatParser {
    override val key = "image"
    override val priority = 200

    override fun supports(signal: FormatSignal): Match {
        val magic = signal.magic?.name
        if (magic in setOf("PNG", "JPEG", "GIF", "WEBP", "BMP", "ICO", "HEIC", "JP2")) return Match.Exact
        val ext = signal.extension
        if (ext in setOf("png", "jpg", "jpeg", "gif", "webp", "bmp", "ico", "heic", "heif", "jp2")) {
            return Match.Likely
        }
        val mime = com.abyss.tools.core.preview.route.MimeNormalizer.normalize(signal.mime)
        return if (com.abyss.tools.core.preview.route.MimeNormalizer.isImage(mime)) Match.Likely else Match.None
    }

    override suspend fun parse(source: Source, request: PreviewRequest): PreviewResult {
        val head = source.readAt(0, 128 * 1024)
        val info = ImageProbe.probe(head)
        return PreviewResult.Ok(
            PreviewDescriptor.Image(
                width = info.width,
                height = info.height,
                animated = info.animated,
                format = info.format,
            ),
        )
    }
}

internal object ImageProbe {
    data class Info(val width: Int, val height: Int, val animated: Boolean, val format: String)

    fun probe(bytes: ByteArray): Info {
        return when {
            bytes.size > 24 && u32be(bytes, 0) == 0x89504E47L -> Info(
                u32be(bytes, 16).toInt(), u32be(bytes, 20).toInt(), false, "PNG",
            )
            bytes.size > 10 && bytes[0] == 'G'.code.toByte() -> Info(
                u16le(bytes, 6), u16le(bytes, 8), true, "GIF",
            )
            bytes.size > 26 && bytes[0] == 'B'.code.toByte() && bytes[1] == 'M'.code.toByte() -> Info(
                u32le(bytes, 18).toInt(), u32le(bytes, 22).toInt(), false, "BMP",
            )
            bytes.size > 30 && bytes[0] == 'R'.code.toByte() && bytes[1] == 'I'.code.toByte() &&
                bytes[8] == 'W'.code.toByte() -> Info(0, 0, false, "WEBP")
            bytes.size > 4 && u16be(bytes, 0) == 0xFFD8 -> jpeg(bytes)
            else -> Info(0, 0, false, "UNKNOWN")
        }
    }

    private fun jpeg(bytes: ByteArray): Info {
        var i = 2
        while (i + 9 < bytes.size) {
            if (bytes[i] != 0xFF.toByte()) {
                i++
                continue
            }
            val marker = bytes[i + 1].toInt() and 0xFF
            if (marker in 0xC0..0xCF && marker != 0xC4 && marker != 0xC8 && marker != 0xCC) {
                return Info(u16be(bytes, i + 7), u16be(bytes, i + 5), false, "JPEG")
            }
            val len = u16be(bytes, i + 2)
            if (len < 2) break
            i += 2 + len
        }
        return Info(0, 0, false, "JPEG")
    }

    private fun u16le(b: ByteArray, o: Int): Int = (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8)
    private fun u16be(b: ByteArray, o: Int): Int = ((b[o].toInt() and 0xFF) shl 8) or (b[o + 1].toInt() and 0xFF)
    private fun u32le(b: ByteArray, o: Int): Long =
        (b[o].toLong() and 0xFF) or ((b[o + 1].toLong() and 0xFF) shl 8) or
            ((b[o + 2].toLong() and 0xFF) shl 16) or ((b[o + 3].toLong() and 0xFF) shl 24)
    private fun u32be(b: ByteArray, o: Int): Long =
        ((b[o].toLong() and 0xFF) shl 24) or ((b[o + 1].toLong() and 0xFF) shl 16) or
            ((b[o + 2].toLong() and 0xFF) shl 8) or (b[o + 3].toLong() and 0xFF)
}

// ── SVG ──────────────────────────────────────────────────────────────────

class SvgParserAdapter : FormatParser {
    override val key = "svg"
    override val priority = 210

    override fun supports(signal: FormatSignal): Match {
        val ext = signal.extension
        if (ext == "svg") return Match.Exact
        val mime = com.abyss.tools.core.preview.route.MimeNormalizer.normalize(signal.mime)
        return if (mime == "image/svg+xml") Match.Exact else Match.None
    }

    override suspend fun parse(source: Source, request: PreviewRequest): PreviewResult {
        val text = readText(source, 2 * 1024 * 1024)
        val scene = SvgParser.parse(text)
        return PreviewResult.Ok(PreviewDescriptor.Vector(scene))
    }
}

// ── PDF ──────────────────────────────────────────────────────────────────

class PdfParserAdapter : FormatParser {
    override val key = "pdf"
    override val priority = 220

    override fun supports(signal: FormatSignal): Match {
        if (signal.magic?.name == "PDF") return Match.Exact
        return if (signal.extension == "pdf") Match.Likely else Match.None
    }

    override suspend fun parse(source: Source, request: PreviewRequest): PreviewResult {
        val info = PdfProbe.probe(source)
        val descriptor = PreviewDescriptor.Pdf(
            pageCount = info.pageCount,
            encrypted = info.encrypted,
            title = info.title,
            producer = info.producer,
        )
        return if (info.encrypted) {
            PreviewResult.Degraded(descriptor, DegradeReason.Encrypted)
        } else {
            PreviewResult.Ok(descriptor)
        }
    }
}

// ── 表格 / Office ────────────────────────────────────────────────────────

class XlsxParserAdapter : FormatParser {
    override val key = "xlsx"
    override val priority = 230

    override fun supports(signal: FormatSignal): Match {
        val ext = signal.extension
        if (ext == "xlsx" || ext == "xlsm" || ext == "xlsb") return Match.Exact
        if (ext == "xls") return Match.None
        val mime = com.abyss.tools.core.preview.route.MimeNormalizer.normalize(signal.mime)
        return if (mime == "application/vnd.abyss.sheet") Match.Exact else Match.None
    }

    override suspend fun parse(source: Source, request: PreviewRequest): PreviewResult {
        val file = localFile(source)
        val inspector = ArchiveInspector(
            ArchiveLimits(
                maxEntries = request.options.maxEntries,
                maxRatio = request.options.maxUncompressedRatio,
            ),
        )
        val sheets = XlsxParser.parse(
            file = file,
            inspector = inspector,
            maxRows = request.options.sheetWindowRows,
            maxCols = request.options.sheetWindowCols,
        )
        return PreviewResult.Ok(PreviewDescriptor.Table(sheets, 0, sheets.any { it.truncated }))
    }
}

class DocxParserAdapter : FormatParser {
    override val key = "docx"
    override val priority = 240

    override fun supports(signal: FormatSignal): Match {
        val ext = signal.extension
        if (ext == "docx") return Match.Exact
        if (ext == "doc") return Match.None
        return Match.None
    }

    override suspend fun parse(source: Source, request: PreviewRequest): PreviewResult {
        val file = localFile(source)
        val inspector = ArchiveInspector(
            ArchiveLimits(
                maxEntries = request.options.maxEntries,
                maxRatio = request.options.maxUncompressedRatio,
            ),
        )
        val (blocks, images) = OfficeParser.parseDocx(file, inspector)
        val toc = ArrayList<com.abyss.tools.core.preview.contract.TocEntry>()
        blocks.forEachIndexed { index, block ->
            val heading = block as? com.abyss.tools.core.preview.contract.DocBlock.Heading
                ?: return@forEachIndexed
            toc.add(
                com.abyss.tools.core.preview.contract.TocEntry(
                    heading.level,
                    heading.inlines.joinToString("") { it.text },
                    index,
                ),
            )
        }
        val enriched = blocks + images.map { com.abyss.tools.core.preview.contract.DocBlock.Image("图片", it) }
        return PreviewResult.Ok(
            PreviewDescriptor.Document(enriched, toc, com.abyss.tools.core.preview.contract.DocKind.Docx),
        )
    }
}

class PptxParserAdapter : FormatParser {
    override val key = "pptx"
    override val priority = 250

    override fun supports(signal: FormatSignal): Match {
        val ext = signal.extension
        if (ext == "pptx") return Match.Exact
        if (ext == "ppt") return Match.None
        return Match.None
    }

    override suspend fun parse(source: Source, request: PreviewRequest): PreviewResult {
        val file = localFile(source)
        val inspector = ArchiveInspector(
            ArchiveLimits(
                maxEntries = request.options.maxEntries,
                maxRatio = request.options.maxUncompressedRatio,
            ),
        )
        val blocks = OfficeParser.parsePptx(file, inspector)
        return PreviewResult.Ok(
            PreviewDescriptor.Document(blocks, emptyList(), com.abyss.tools.core.preview.contract.DocKind.Pptx),
        )
    }
}

// ── 压缩包 / APK ────────────────────────────────────────────────────────

class ArchiveParserAdapter : FormatParser {
    override val key = "archive"
    override val priority = 300

    override fun supports(signal: FormatSignal): Match {
        val magic = signal.magic?.name
        if (magic in setOf("ZIP", "ZIP_EMPTY", "ZIP_SPANNED", "GZIP", "7Z", "RAR", "TAR", "BZIP2", "XZ")) {
            return Match.Likely
        }
        val ext = signal.extension
        if (ext == "zip" || ext == "jar" || ext == "7z" || ext == "rar" || ext == "tar" || ext == "gz") {
            return Match.Likely
        }
        return Match.None
    }

    override suspend fun parse(source: Source, request: PreviewRequest): PreviewResult {
        val limits = ArchiveLimits(
            maxEntries = request.options.maxEntries,
            maxRatio = request.options.maxUncompressedRatio,
        )

        // tar / tar.gz：纯流式解析，不需要 ZipFile 的本地副本
        val head = source.readAt(0, 512)
        val isGzip = head.size >= 2 && (head[0].toInt() and 0xFF) == 0x1F &&
            (head[1].toInt() and 0xFF) == 0x8B
        if (TarInspector.isTarHeader(head)) {
            return tarListing(source.open(), limits)
        }
        if (isGzip) {
            // .tgz / .tar.gz 优先按 tar 解；裸 gzip 解不出 tar 则降级 Binary
            val gzip = runCatching { java.util.zip.GZIPInputStream(source.open()) }.getOrNull()
                ?: return PreviewResult.Ok(PreviewDescriptor.Archive(emptyList(), false))
            val probe = ByteArray(512)
            var read = 0
            while (read < probe.size) {
                val n = runCatching { gzip.read(probe, read, probe.size - read) }.getOrDefault(-1)
                if (n < 0) break
                read += n
            }
            val innerHead = probe.copyOf(read)
            if (TarInspector.isTarHeader(innerHead)) {
                return tarListing(
                    java.io.SequenceInputStream(java.io.ByteArrayInputStream(innerHead), gzip),
                    limits,
                )
            }
            return PreviewResult.Ok(PreviewDescriptor.Archive(emptyList(), false))
        }

        val file = localFile(source)
        val inspector = ArchiveInspector(limits)
        val info = inspector.inspect(file)
        return PreviewResult.Ok(PreviewDescriptor.Archive(info.entries, info.truncated))
    }

    private fun tarListing(stream: java.io.InputStream, limits: ArchiveLimits): PreviewResult {
        return stream.use { input ->
            val result = TarInspector(limits).inspect(input)
            PreviewResult.Ok(PreviewDescriptor.Archive(result.entries, result.truncated))
        }
    }
}

class ApkParserAdapter : FormatParser {
    override val key = "apk"
    override val priority = 310

    override fun supports(signal: FormatSignal): Match {
        if (signal.extension == "apk" && isZip(signal.magic)) return Match.Exact
        if (signal.extension == "apk") return Match.Likely
        return Match.None
    }

    override suspend fun parse(source: Source, request: PreviewRequest): PreviewResult {
        val file = localFile(source)
        val inspector = ArchiveInspector(
            ArchiveLimits(
                maxEntries = request.options.maxEntries,
                maxRatio = request.options.maxUncompressedRatio,
            ),
        )
        val meta = ApkInspector.inspect(file, inspector)
        val info = inspector.inspect(file)
        return PreviewResult.Ok(PreviewDescriptor.Apk(meta, info.entries.take(500)))
    }
}

// ── 字体 ─────────────────────────────────────────────────────────────────

class FontParserAdapter : FormatParser {
    override val key = "font"
    override val priority = 320

    override fun supports(signal: FormatSignal): Match {
        val magic = signal.magic?.name
        if (magic in setOf("TTF", "OTF", "WOFF", "WOFF2")) return Match.Exact
        val ext = signal.extension
        return if (ext in setOf("ttf", "otf", "ttc", "woff", "woff2")) Match.Likely else Match.None
    }

    override suspend fun parse(source: Source, request: PreviewRequest): PreviewResult {
        val file = localFile(source)
        val info = FontInspector.inspect(file)
        return PreviewResult.Ok(
            PreviewDescriptor.Font(info.family, info.style, info.glyphCount),
        )
    }
}

// ── 音视频 ───────────────────────────────────────────────────────────────

class MediaParserAdapter : FormatParser {
    override val key = "media"
    override val priority = 330

    override fun supports(signal: FormatSignal): Match {
        val magic = signal.magic?.name
        if (magic in setOf("MP3", "MP3_ID3", "OGG", "FLAC", "WAV", "MP4", "MATROSKA", "AVI", "MIDI")) {
            return Match.Exact
        }
        val mime = com.abyss.tools.core.preview.route.MimeNormalizer.normalize(signal.mime)
        if (com.abyss.tools.core.preview.route.MimeNormalizer.isMedia(mime)) return Match.Likely
        val ext = signal.extension
        return if (ext in setOf("mp3", "wav", "flac", "ogg", "m4a", "mp4", "mkv", "webm", "avi", "mov")) {
            Match.Likely
        } else {
            Match.None
        }
    }

    override suspend fun parse(source: Source, request: PreviewRequest): PreviewResult {
        val ext = signalFormat(source)
        return PreviewResult.Ok(PreviewDescriptor.Media("media/$ext", null))
    }

    private fun signalFormat(source: Source): String {
        val head = source.readAt(0, 16)
        return when (com.abyss.tools.core.preview.route.MagicTable.match(head)?.name) {
            "MP3", "MP3_ID3" -> "mpeg"
            "OGG" -> "ogg"
            "FLAC" -> "flac"
            "WAV" -> "wav"
            "MP4" -> "mp4"
            "MATROSKA" -> "webm"
            "AVI" -> "x-msvideo"
            "MIDI" -> "midi"
            else -> "octet-stream"
        }
    }
}

// ── EPUB / RTF ─────────────────────────────────────────────────────────

/** EPUB 书籍信息：书名 / 作者 / 章节清单；章节内容由嵌套预览按需打开。 */
class EpubParserAdapter : FormatParser {
    override val key = "epub"
    override val priority = 260

    override fun supports(signal: FormatSignal): Match {
        if (signal.extension == "epub" && isZip(signal.magic)) return Match.Exact
        return if (signal.extension == "epub") Match.Likely else Match.None
    }

    override suspend fun parse(source: Source, request: PreviewRequest): PreviewResult {
        val file = localFile(source)
        val inspector = ArchiveInspector(
            ArchiveLimits(
                maxEntries = request.options.maxEntries,
                maxRatio = request.options.maxUncompressedRatio,
            ),
        )
        val book = EpubInspector.inspect(file, inspector)
        val blocks = ArrayList<com.abyss.tools.core.preview.contract.DocBlock>()
        if (!book.title.isNullOrBlank()) {
            blocks.add(
                com.abyss.tools.core.preview.contract.DocBlock.Heading(
                    1,
                    listOf(com.abyss.tools.core.preview.contract.RichSpan(book.title)),
                ),
            )
        }
        if (!book.author.isNullOrBlank()) {
            blocks.add(
                com.abyss.tools.core.preview.contract.DocBlock.Paragraph(
                    listOf(com.abyss.tools.core.preview.contract.RichSpan(book.author)),
                ),
            )
        }
        blocks.add(
            com.abyss.tools.core.preview.contract.DocBlock.ListBlock(
                ordered = true,
                items = book.chapters.map { chapter ->
                    com.abyss.tools.core.preview.contract.ListItem(
                        inlines = listOf(
                            com.abyss.tools.core.preview.contract.RichSpan(
                                chapter.label ?: chapter.href,
                            ),
                        ),
                    )
                },
            ),
        )
        return PreviewResult.Ok(
            com.abyss.tools.core.preview.contract.PreviewDescriptor.Document(
                blocks = blocks,
                toc = emptyList(),
                kind = com.abyss.tools.core.preview.contract.DocKind.Epub,
            ),
        )
    }
}

/** RTF：控制字剥离 → 纯文本窗口。 */
class RtfParserAdapter : FormatParser {
    override val key = "rtf"
    override val priority = 245
    private val maxLines = 5_000

    override fun supports(signal: FormatSignal): Match {
        if (signal.magic?.name == "RTF") return Match.Exact
        return if (signal.extension == "rtf") Match.Likely else Match.None
    }

    override suspend fun parse(source: Source, request: PreviewRequest): PreviewResult {
        val bytes = source.readAt(0, minOf(source.size, 8L * 1024 * 1024).toInt())
        val text = RtfTextExtractor.extract(bytes)
        val allLines = text.lines()
        val truncated = allLines.size > maxLines
        val lines = if (truncated) allLines.take(maxLines) else allLines
        return PreviewResult.Ok(
            PreviewDescriptor.Text(
                lines = lines,
                encoding = "RTF",
                truncated = truncated,
                lineCount = allLines.size,
            ),
        )
    }
}
