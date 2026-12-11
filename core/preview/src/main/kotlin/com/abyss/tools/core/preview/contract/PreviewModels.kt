package com.abyss.tools.core.preview.contract

/**
 * N-FPV-001 · 文件预览契约层（纯 Kotlin，零 Android 依赖）。
 *
 * 设计要点：
 *  - [PreviewRequest] 只持有 Uri 字符串而非 android.net.Uri —— 契约层可在纯 JVM
 *    单测里直接构造，不需要 Robolectric；
 *  - [PreviewDescriptor] 只描述「解析结果」，不持有 Bitmap / PdfRenderer 之类
 *    的 Android 对象 —— 渲染所需的页位图经 [PdfPageSource] 以像素数组交付，
 *    UI 层再转 ImageBitmap；
 *  - 任何失败都以 [DegradeReason] 表达，绝不静默当作成功（fail-closed）。
 */

/** 预览请求：一个只读 Uri + 展示名 + 可选 MIME + 用户显式指定倾向。 */
data class PreviewRequest(
    val uri: String,
    val displayName: String? = null,
    val mimeType: String? = null,
    val hint: PreviewHint = PreviewHint.Auto,
    val options: PreviewOptions = PreviewOptions(),
)

/** 用户显式指定的解析倾向（Auto = 三级路由自动判定）。 */
enum class PreviewHint { Auto, Text, Code, Image, Pdf, Sheet, Archive }

/**
 * 预览预算：所有上限都是硬闸，超限即降级，绝不「先读进来再说」。
 * 默认值与 N-FPV-009 对齐（探测 200ms / 解析 30s / 解压比 100:1）。
 */
data class PreviewOptions(
    /** 源文件大小上限：超过直接走元信息兜底。 */
    val maxBytes: Long = 64L * 1024 * 1024,
    /** 解析超时（毫秒）：超时取消协程并落降级。 */
    val parseTimeoutMs: Long = 30_000L,
    /** 压缩包条目数上限。 */
    val maxEntries: Int = 10_000,
    /** 解压比上限（uncompressed / compressed），防 zip bomb。 */
    val maxUncompressedRatio: Int = 100,
    /** 结构化文档（JSON/XML/YAML）树深度上限。 */
    val maxTreeDepth: Int = 64,
    /** 结构化文档节点总数上限。 */
    val maxTreeNodes: Int = 200_000,
    /** 表格窗口行数（只物化可见窗口）。 */
    val sheetWindowRows: Int = 200,
    /** 表格窗口列数。 */
    val sheetWindowCols: Int = 26,
    /** 代码语言提示（null = 扩展名 + 启发式识别）。 */
    val language: String? = null,
)

/** 降级原因：每一条都必须在 UI 上可解释、可执行。 */
enum class DegradeReason {
    /** 无法识别或明确不支持的格式。 */
    Unsupported,
    /** 文件已加密（PDF 密码 / 加密压缩条目）。 */
    Encrypted,
    /** 文件结构损坏（截断的 zip / 非法 XML）。 */
    Corrupt,
    /** 超过大小 / 条目 / 深度预算。 */
    TooLarge,
    /** 解析超时被熔断。 */
    Timeout,
    /** SAF 授权失效或无读权限。 */
    NoPermission,
    /** 底层 IO 错误。 */
    IoError,
    /** 压缩包触发 zip bomb / 路径穿越防线。 */
    UnsafeArchive,
    /** XML 触发 DTD / ENTITY 防线（XXE）。 */
    UnsafeXml,
}

/** 兜底形态：降级链最后一级由哪个页面承接。 */
enum class FallbackKind { Metadata, HexDump, OpenExternal, None }

/** 解析结果三态：Ok / Degraded（带原因）/ Failed（带兜底形态）。 */
sealed interface PreviewResult {
    val reason: DegradeReason?

    data class Ok(val descriptor: PreviewDescriptor) : PreviewResult {
        override val reason: DegradeReason? = null
    }

    data class Degraded(
        val descriptor: PreviewDescriptor,
        override val reason: DegradeReason,
    ) : PreviewResult

    data class Failed(
        override val reason: DegradeReason,
        val fallback: FallbackKind,
    ) : PreviewResult
}

/** 解析阶段：UI 据此渲染骨架屏 / 进度 / 错误态。 */
enum class Stage { Idle, Probing, Parsing, Rendering, Ready, Error }

/**
 * 阅读偏好：按「格式族」分别记忆（PDF 缩放不污染代码字号）。
 * 持久化由 UI 层实现（SharedPreferences），契约层只定义模型。
 */
data class ReaderPrefs(
    val theme: ThemeMode = ThemeMode.System,
    /** 字号档位 0..4（作用于正文字阶，不做全局缩放）。 */
    val textScale: Int = 2,
    /** 行距档位 0..2。 */
    val lineSpacing: Int = 1,
    /** 页边距档位 0..2。 */
    val margin: Int = 1,
    /** 代码是否自动换行。 */
    val codeWrap: Boolean = false,
    /** 代码是否显示行号。 */
    val codeLineNumbers: Boolean = true,
    /** PDF 页面模式（双页仅大屏生效）。 */
    val pageMode: PageMode = PageMode.Single,
    /** PDF 护眼滤镜强度 0..100（0 = 关闭）。 */
    val sepia: Int = 0,
    /** PDF 夜间反色（与护眼互斥）。 */
    val invert: Boolean = false,
)

enum class ThemeMode { System, Light, Dark, Sepia }

enum class PageMode { Continuous, Single, Double }

/** UI 状态快照：Compose 只认这个对象，解析层不直接驱动 UI。 */
data class PreviewUiState(
    val stage: Stage = Stage.Idle,
    val progress: Float? = null,
    val descriptor: PreviewDescriptor? = null,
    val error: DegradeReason? = null,
    val degradeReason: DegradeReason? = null,
    val prefs: ReaderPrefs = ReaderPrefs(),
    val fileName: String = "",
    val fileSize: Long = 0L,
    val sha256: String? = null,
)

// ── 描述符模型 ───────────────────────────────────────────────────────────

/** 描述符：解析层与 UI 层之间唯一的数据契约。 */
sealed interface PreviewDescriptor {
    /** 纯文本（含日志）。 */
    data class Text(
        val lines: List<String>,
        val encoding: String,
        val truncated: Boolean,
        val lineCount: Int,
    ) : PreviewDescriptor

    /** 代码文件（带语法 token）。 */
    data class Code(
        val lines: List<String>,
        val language: String?,
        val encoding: String,
        val truncated: Boolean,
    ) : PreviewDescriptor

    /** Markdown 渲染文档。 */
    data class Markdown(
        val blocks: List<DocBlock>,
        val toc: List<TocEntry>,
    ) : PreviewDescriptor

    /** JSON / XML / YAML 结构化树。 */
    data class Structured(
        val root: TreeNode,
        val format: StructuredFormat,
        val raw: String,
        val truncated: Boolean,
    ) : PreviewDescriptor

    /** 表格（xlsx / csv）。 */
    data class Table(
        val sheets: List<SheetData>,
        val active: Int,
        val truncated: Boolean,
    ) : PreviewDescriptor

    /** PDF：只描述元信息，页位图由 UI 层经 [PdfPageSource] 按需渲染。 */
    data class Pdf(
        val pageCount: Int,
        val encrypted: Boolean,
        val title: String?,
        val producer: String?,
    ) : PreviewDescriptor

    /** 位图（含 GIF / WebP 动图）。 */
    data class Image(
        val width: Int,
        val height: Int,
        val animated: Boolean,
        val format: String,
    ) : PreviewDescriptor

    /** 音视频。 */
    data class Media(
        val mime: String,
        val durationMs: Long?,
    ) : PreviewDescriptor

    /** HTML（已剥离外链的沙箱文档）。 */
    data class Html(
        val sanitized: String,
        val title: String?,
    ) : PreviewDescriptor

    /** 压缩包目录。 */
    data class Archive(
        val entries: List<EntryMeta>,
        val truncated: Boolean,
    ) : PreviewDescriptor

    /** APK：Manifest 元信息 + 条目 + 签名证书摘要。 */
    data class Apk(
        val meta: ApkMeta,
        val entries: List<EntryMeta>,
    ) : PreviewDescriptor

    /** 字体。 */
    data class Font(
        val family: String?,
        val style: String?,
        val glyphCount: Int?,
    ) : PreviewDescriptor

    /** 未知二进制：魔数 + SHA-256 + hex 头。 */
    data class Binary(
        val magic: MagicInfo?,
        val sha256: String,
        val head: ByteArray,
        val size: Long,
    ) : PreviewDescriptor {
        override fun equals(other: Any?): Boolean = other is Binary && other.sha256 == sha256
        override fun hashCode(): Int = sha256.hashCode()
    }

    /** docx / pptx 结构化文档。 */
    data class Document(
        val blocks: List<DocBlock>,
        val toc: List<TocEntry>,
        val kind: DocKind,
    ) : PreviewDescriptor

    /** SVG 矢量场景。 */
    data class Vector(
        val scene: SvgScene,
    ) : PreviewDescriptor
}

enum class StructuredFormat { Json, Xml, Yaml }

enum class DocKind { Docx, Pptx, Epub }

/** 富文本片段：Markdown / docx / pptx 共用。 */
data class RichSpan(
    val text: String,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val code: Boolean = false,
    val strike: Boolean = false,
    val link: String? = null,
)

/** 文档块。 */
sealed interface DocBlock {
    data class Heading(val level: Int, val inlines: List<RichSpan>) : DocBlock
    data class Paragraph(val inlines: List<RichSpan>) : DocBlock
    data class Code(val language: String?, val code: String) : DocBlock
    data class ListBlock(val ordered: Boolean, val items: List<ListItem>) : DocBlock
    data class Quote(val inlines: List<RichSpan>) : DocBlock
    data class Table(val header: List<String>, val rows: List<List<String>>) : DocBlock
    data object Divider : DocBlock
    data class Image(val alt: String, val reference: String) : DocBlock
    data class Slide(val index: Int, val inlines: List<RichSpan>) : DocBlock
}

data class ListItem(
    val inlines: List<RichSpan>,
    val checked: Boolean? = null,
    val children: List<DocBlock> = emptyList(),
)

/** 目录项：anchor 指向块下标，点击滚动定位。 */
data class TocEntry(val level: Int, val title: String, val anchor: Int)

/** 结构化树节点（JSON / XML / YAML 统一）。 */
data class TreeNode(
    val kind: NodeKind,
    val name: String? = null,
    val value: String? = null,
    val attributes: Map<String, String> = emptyMap(),
    val children: List<TreeNode> = emptyList(),
    val depth: Int = 0,
) {
    val childCount: Int get() = children.size
}

enum class NodeKind { Object, Array, Element, Text, String, Number, Boolean, Null }

/** 表格单元：value 为缓存值，formula 为公式原文（仅 xlsx）。 */
data class SheetCell(val value: String, val formula: String? = null)

data class SheetData(
    val name: String,
    val rows: List<List<SheetCell>>,
    val truncated: Boolean,
    val maxCols: Int,
)

/** 压缩包条目元信息。 */
data class EntryMeta(
    val name: String,
    val size: Long,
    val compressedSize: Long,
    val crc: Long,
    val directory: Boolean,
    val time: Long,
)

/** APK Manifest 元信息。 */
data class ApkMeta(
    val packageName: String,
    val versionName: String?,
    val versionCode: Long?,
    val minSdk: Int?,
    val targetSdk: Int?,
    val label: String?,
    val iconPath: String?,
    val permissions: List<String>,
    val certs: List<CertInfo>,
)

data class CertInfo(
    val subject: String,
    val serial: String,
    val algorithm: String,
    val sha256: String,
)

/** 魔数识别结果。 */
data class MagicInfo(
    val name: String,
    val mime: String?,
    val offset: Int,
    val signature: String,
)

/** PDF 页位图（像素数组，UI 层转 ImageBitmap）。 */
class PageBitmap(
    val width: Int,
    val height: Int,
    val pixels: IntArray,
)

/** PDF 页渲染 SPI：实现层持有 PdfRenderer，UI 层只调用这两个方法。 */
interface PdfPageSource : AutoCloseable {
    val pageCount: Int
    suspend fun render(index: Int, targetWidthPx: Int): PageBitmap?
}

/** SVG 场景：解析层产出几何描述，UI 层用 Canvas 绘制。 */
data class SvgScene(
    val width: Float,
    val height: Float,
    val viewBox: FloatArray?,
    val shapes: List<SvgShape>,
)

sealed interface SvgShape {
    val fill: Long?
    val stroke: Long?
    val strokeWidth: Float

    data class Rect(
        val x: Float,
        val y: Float,
        val width: Float,
        val height: Float,
        val rx: Float,
        val ry: Float,
        override val fill: Long?,
        override val stroke: Long?,
        override val strokeWidth: Float,
    ) : SvgShape

    data class Circle(
        val cx: Float,
        val cy: Float,
        val r: Float,
        override val fill: Long?,
        override val stroke: Long?,
        override val strokeWidth: Float,
    ) : SvgShape

    data class Ellipse(
        val cx: Float,
        val cy: Float,
        val rx: Float,
        val ry: Float,
        override val fill: Long?,
        override val stroke: Long?,
        override val strokeWidth: Float,
    ) : SvgShape

    data class Line(
        val x1: Float,
        val y1: Float,
        val x2: Float,
        val y2: Float,
        override val fill: Long?,
        override val stroke: Long?,
        override val strokeWidth: Float,
    ) : SvgShape

    data class Polyline(
        val points: FloatArray,
        val closed: Boolean,
        override val fill: Long?,
        override val stroke: Long?,
        override val strokeWidth: Float,
    ) : SvgShape

    data class Path(
        val commands: List<PathCommand>,
        override val fill: Long?,
        override val stroke: Long?,
        override val strokeWidth: Float,
    ) : SvgShape
}

sealed interface PathCommand {
    data class Move(val x: Float, val y: Float) : PathCommand
    data class LineTo(val x: Float, val y: Float) : PathCommand
    data class CurveTo(
        val x1: Float,
        val y1: Float,
        val x2: Float,
        val y2: Float,
        val x: Float,
        val y: Float,
    ) : PathCommand
    data class QuadTo(
        val x1: Float,
        val y1: Float,
        val x: Float,
        val y: Float,
    ) : PathCommand
    data object Close : PathCommand
}

/** 统一查找接口：各内容渲染器实现，返回命中位置。 */
interface Searchable {
    fun search(query: String, caseSensitive: Boolean): List<SearchHit>
}

data class SearchHit(val index: Int, val line: Int, val column: Int, val preview: String)
