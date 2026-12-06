package com.abyss.tools.core.preview.ui.content

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.abyss.tools.core.preview.contract.DocBlock
import com.abyss.tools.core.preview.contract.PreviewDescriptor
import com.abyss.tools.core.preview.contract.ReaderPrefs
import com.abyss.tools.core.preview.contract.Source

/**
 * N-FPV-001 · 描述符分发器：UI 层唯一认 PreviewDescriptor 的地方。
 *
 * 新增格式 = 新增一个 descriptor 分支 + 一个 Content 实现，
 * 不改动契约层与解析层（对齐 SPI 的开闭原则）。
 */
@Composable
fun DescriptorContent(
    descriptor: PreviewDescriptor,
    source: Source?,
    uri: String,
    prefs: ReaderPrefs,
    query: String,
    modifier: Modifier = Modifier,
    scrollTo: Int = -1,
    onOpenEntry: (String) -> Unit = {},
) {
    when (descriptor) {
        is PreviewDescriptor.Text -> TextContent(descriptor, prefs, query, modifier)
        is PreviewDescriptor.Code -> CodeContent(descriptor, prefs, query, modifier)
        is PreviewDescriptor.Markdown -> MarkdownContent(descriptor, prefs, modifier, scrollTo)
        is PreviewDescriptor.Structured -> TreeContent(descriptor, prefs, modifier)
        is PreviewDescriptor.Table -> TableContent(descriptor, prefs, modifier)
        is PreviewDescriptor.Pdf -> if (source != null) {
            PdfContent(source, descriptor, prefs, modifier)
        }
        is PreviewDescriptor.Image -> if (source != null) {
            ImageContent(source, descriptor, modifier)
        }
        is PreviewDescriptor.Media -> MediaContent(uri, modifier)
        is PreviewDescriptor.Html -> HtmlContent(descriptor.sanitized, modifier)
        is PreviewDescriptor.Archive -> ArchiveContent(descriptor, prefs, modifier, onOpenEntry)
        is PreviewDescriptor.Apk -> ApkContent(descriptor, modifier)
        is PreviewDescriptor.Font -> if (source != null) {
            FontContent(source, descriptor, prefs, modifier)
        }
        is PreviewDescriptor.Binary -> BinaryContent(descriptor, prefs, modifier)
        is PreviewDescriptor.Document -> DocumentContent(descriptor, prefs, modifier)
        is PreviewDescriptor.Vector -> SvgContent(descriptor.scene, modifier)
    }
}

/** 导出纯文本（分享 / 复制用）；不可导出的格式返回 null。 */
fun exportText(descriptor: PreviewDescriptor?): String? = when (descriptor) {
    null -> null
    is PreviewDescriptor.Text -> descriptor.lines.joinToString("\n")
    is PreviewDescriptor.Code -> descriptor.lines.joinToString("\n")
    is PreviewDescriptor.Markdown -> descriptor.blocks.joinToString("\n\n") { blockText(it) }
    is PreviewDescriptor.Structured -> descriptor.raw
    is PreviewDescriptor.Table -> descriptor.sheets.joinToString("\n\n") { sheet ->
        sheet.name + "\n" + sheet.rows.joinToString("\n") { row ->
            row.joinToString("\t") { it.value }
        }
    }
    is PreviewDescriptor.Document -> descriptor.blocks.joinToString("\n\n") { blockText(it) }
    else -> null
}

/** 可查找行：文本/代码/Markdown/结构化/表格参与，PDF 与二进制不参与。 */
fun searchableLines(descriptor: PreviewDescriptor?): List<String> = when (descriptor) {
    null -> emptyList()
    is PreviewDescriptor.Text -> descriptor.lines
    is PreviewDescriptor.Code -> descriptor.lines
    is PreviewDescriptor.Markdown -> descriptor.blocks.map { blockText(it) }
    is PreviewDescriptor.Structured -> descriptor.raw.lines()
    is PreviewDescriptor.Table -> descriptor.sheets.flatMap { sheet ->
        sheet.rows.map { row -> row.joinToString(" ") { it.value } }
    }
    is PreviewDescriptor.Document -> descriptor.blocks.map { blockText(it) }
    else -> emptyList()
}

fun searchHits(descriptor: PreviewDescriptor?, query: String, caseSensitive: Boolean = false): List<Int> {
    if (descriptor == null || query.isBlank()) return emptyList()
    val needle = if (caseSensitive) query else query.lowercase()
    return searchableLines(descriptor).mapIndexedNotNull { index, line ->
        val hay = if (caseSensitive) line else line.lowercase()
        if (hay.contains(needle)) index else null
    }
}

private fun blockText(block: DocBlock): String = when (block) {
    is DocBlock.Heading -> block.inlines.joinToString("") { it.text }
    is DocBlock.Paragraph -> block.inlines.joinToString("") { it.text }
    is DocBlock.Code -> block.code
    is DocBlock.ListBlock -> block.items.joinToString(" ") { it.inlines.joinToString("") { s -> s.text } }
    is DocBlock.Quote -> block.inlines.joinToString("") { it.text }
    is DocBlock.Table -> (block.header + block.rows.flatten()).joinToString(" ")
    is DocBlock.Image -> block.alt
    is DocBlock.Slide -> block.inlines.joinToString("") { it.text }
    DocBlock.Divider -> ""
}

/** 内容区统一留白（页边距档位）。 */
@Composable
fun contentPadding(prefs: ReaderPrefs): androidx.compose.foundation.layout.PaddingValues {
    val horizontal = when (prefs.margin) {
        0 -> 8
        1 -> 16
        else -> 28
    }
    return androidx.compose.foundation.layout.PaddingValues(
        start = androidx.compose.ui.unit.Dp(horizontal.toFloat()),
        end = androidx.compose.ui.unit.Dp(horizontal.toFloat()),
        top = androidx.compose.ui.unit.Dp(4f),
        bottom = androidx.compose.ui.unit.Dp(24f),
    )
}

@Composable
fun EmptyDescriptor(modifier: Modifier = Modifier) {
    androidx.compose.foundation.layout.Box(modifier.fillMaxSize())
}
