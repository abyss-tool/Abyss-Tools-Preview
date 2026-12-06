package com.abyss.tools.core.preview.parser

import com.abyss.tools.core.preview.contract.DocBlock
import com.abyss.tools.core.preview.contract.ListItem
import com.abyss.tools.core.preview.contract.RichSpan
import com.abyss.tools.core.preview.contract.TocEntry

/**
 * N-FPV-004 · Markdown 子集解析器（自研，零依赖）。
 *
 * 覆盖阅读所需的块级与行内语法：
 *  ATX 标题、Setext 标题、围栏代码、无序/有序/任务列表、引用、分隔线、
 *  GFM 管道表格、段落、行内代码、粗体/斜体/删除线、链接、图片、自动链接。
 *
 * 明确不做（离线边界）：
 *  - 不渲染 HTML 标签（标签本身被剥离，只保留文本）；
 *  - 不解析 Mermaid / LaTeX 数学块（原样作为代码块展示）；
 *  - 不发起任何网络请求（图片只保留引用字符串，由 UI 层决定是否本地解析）。
 */
object MarkdownParser {

    data class Result(val blocks: List<DocBlock>, val toc: List<TocEntry>)

    fun parse(text: String, maxBlocks: Int = 20_000): Result {
        val normalized = text.replace("\r\n", "\n").replace('\r', '\n')
        val lines = normalized.split('\n')
        val blocks = ArrayList<DocBlock>()
        var i = 0
        var paragraphStart = -1
        val paragraph = StringBuilder()

        fun flushParagraph() {
            if (paragraph.isEmpty()) return
            val body = paragraph.toString().trim()
            paragraph.setLength(0)
            if (body.isNotEmpty()) blocks.add(DocBlock.Paragraph(parseInline(body)))
            paragraphStart = -1
        }

        while (i < lines.size) {
            val raw = lines[i]
            val line = raw.trimEnd()
            val trimmed = line.trim()

            if (trimmed.isEmpty()) {
                flushParagraph()
                i++
                continue
            }

            // 围栏代码
            val fence = fenceOf(trimmed)
            if (fence != null) {
                flushParagraph()
                val info = trimmed.substring(fence.length).trim()
                val body = StringBuilder()
                i++
                while (i < lines.size) {
                    val l = lines[i].trim()
                    if (l.startsWith(fence) && l.trim(fence[0]).isEmpty()) {
                        i++
                        break
                    }
                    body.append(lines[i]).append('\n')
                    i++
                }
                blocks.add(DocBlock.Code(language = info.ifBlank { null }, code = body.toString().trimEnd('\n')))
                continue
            }

            // Setext 标题（段落之后紧跟 === / ---，允许任意长度 ≥2）
            val isSetextH1 = trimmed.length >= 2 && trimmed.all { it == '=' }
            val isSetextH2 = trimmed.length >= 2 && trimmed.all { it == '-' }
            if (paragraphStart >= 0 && (isSetextH1 || isSetextH2)) {
                val level = if (isSetextH1) 1 else 2
                val title = paragraph.toString().trim()
                paragraph.setLength(0)
                paragraphStart = -1
                blocks.add(DocBlock.Heading(level, parseInline(title)))
                i++
                continue
            }

            // 分隔线
            if (isThematicBreak(trimmed)) {
                flushParagraph()
                blocks.add(DocBlock.Divider)
                i++
                continue
            }

            // ATX 标题
            val heading = atxHeading(trimmed)
            if (heading != null) {
                flushParagraph()
                blocks.add(DocBlock.Heading(heading.first, parseInline(heading.second)))
                i++
                continue
            }

            // 引用
            if (trimmed.startsWith(">")) {
                flushParagraph()
                val quoted = ArrayList<String>()
                while (i < lines.size && lines[i].trim().startsWith(">")) {
                    quoted.add(lines[i].trim().removePrefix(">").removePrefix(" "))
                    i++
                }
                val inner = parse(quoted.joinToString("\n"), maxBlocks)
                blocks.add(DocBlock.Quote(inner.blocks.flatMap { inlineOf(it) }))
                continue
            }

            // 表格
            if (i + 1 < lines.size && trimmed.contains('|') && isTableSeparator(lines[i + 1].trim())) {
                flushParagraph()
                val header = splitRow(trimmed)
                i += 2
                val rows = ArrayList<List<String>>()
                while (i < lines.size && lines[i].trim().contains('|') && lines[i].trim().isNotEmpty()) {
                    rows.add(splitRow(lines[i].trim()))
                    i++
                }
                blocks.add(DocBlock.Table(header, rows))
                continue
            }

            // 列表
            val listMarker = listMarkerOf(trimmed)
            if (listMarker != null) {
                flushParagraph()
                val ordered = listMarker.first
                val items = ArrayList<ListItem>()
                val baseIndent = line.length - line.trimStart().length
                while (i < lines.size) {
                    val l = lines[i]
                    val t = l.trim()
                    if (t.isEmpty()) {
                        i++
                        continue
                    }
                    val indent = l.length - l.trimStart().length
                    if (indent < baseIndent) break
                    val marker = listMarkerOf(t) ?: break
                    if (marker.first != ordered) break
                    var content = t.substring(marker.second.length).trim()
                    var checked: Boolean? = null
                    if (content.startsWith("[ ] ")) {
                        checked = false
                        content = content.substring(4)
                    } else if (content.startsWith("[x] ") || content.startsWith("[X] ")) {
                        checked = true
                        content = content.substring(4)
                    }
                    i++
                    val children = ArrayList<DocBlock>()
                    val continuation = StringBuilder()
                    while (i < lines.size) {
                        val cl = lines[i]
                        if (cl.trim().isEmpty()) {
                            if (i + 1 < lines.size && lines[i + 1].length - lines[i + 1].trimStart().length > indent) {
                                continuation.append('\n')
                                i++
                                continue
                            }
                            break
                        }
                        val ci = cl.length - cl.trimStart().length
                        if (ci <= indent) break
                        continuation.append(cl.trim()).append('\n')
                        i++
                    }
                    if (continuation.isNotEmpty()) {
                        children.add(DocBlock.Paragraph(parseInline(continuation.toString().trim())))
                    }
                    items.add(
                        ListItem(
                            inlines = parseInline(content),
                            checked = checked,
                            children = children,
                        ),
                    )
                }
                blocks.add(DocBlock.ListBlock(ordered, items))
                continue
            }

            // 段落
            if (paragraph.isEmpty()) paragraphStart = i
            if (paragraph.isNotEmpty()) paragraph.append('\n')
            paragraph.append(trimmed)
            i++

            if (blocks.size > maxBlocks) break
        }
        flushParagraph()

        val toc = ArrayList<TocEntry>()
        blocks.forEachIndexed { index, block ->
            val heading = block as? DocBlock.Heading ?: return@forEachIndexed
            toc.add(TocEntry(heading.level, plainText(heading.inlines), index))
        }
        return Result(blocks, toc)
    }

    // ── 行内解析 ─────────────────────────────────────────────────────────

    fun parseInline(text: String): List<RichSpan> {
        val spans = ArrayList<RichSpan>()
        val buf = StringBuilder()
        var bold = false
        var italic = false
        var strike = false
        var i = 0
        val n = text.length

        fun flush() {
            if (buf.isEmpty()) return
            spans.add(RichSpan(buf.toString(), bold = bold, italic = italic, strike = strike))
            buf.setLength(0)
        }

        while (i < n) {
            val ch = text[i]
            when {
                ch == '\\' && i + 1 < n -> {
                    buf.append(text[i + 1])
                    i += 2
                }
                text.startsWith("**", i) || text.startsWith("__", i) -> {
                    flush()
                    bold = !bold
                    i += 2
                }
                text.startsWith("~~", i) -> {
                    flush()
                    strike = !strike
                    i += 2
                }
                ch == '*' || ch == '_' -> {
                    flush()
                    italic = !italic
                    i++
                }
                ch == '`' -> {
                    flush()
                    val end = text.indexOf('`', i + 1)
                    if (end > i) {
                        spans.add(RichSpan(text.substring(i + 1, end), code = true))
                        i = end + 1
                    } else {
                        buf.append('`')
                        i++
                    }
                }
                ch == '!' && text.startsWith("![", i) -> {
                    flush()
                    val close = text.indexOf(']', i + 2)
                    if (close > 0 && close + 1 < n && text[close + 1] == '(') {
                        val end = text.indexOf(')', close + 2)
                        if (end > 0) {
                            val alt = text.substring(i + 2, close)
                            val url = text.substring(close + 2, end)
                            spans.add(RichSpan(alt.ifBlank { "图片" }, link = url))
                            i = end + 1
                            continue
                        }
                    }
                    buf.append('!')
                    i++
                }
                ch == '[' -> {
                    flush()
                    val close = text.indexOf(']', i + 1)
                    if (close > 0 && close + 1 < n && text[close + 1] == '(') {
                        val end = text.indexOf(')', close + 2)
                        if (end > 0) {
                            val label = text.substring(i + 1, close)
                            val url = text.substring(close + 2, end)
                            spans.add(RichSpan(label, link = url))
                            i = end + 1
                            continue
                        }
                    }
                    buf.append('[')
                    i++
                }
                ch == '<' -> {
                    val close = text.indexOf('>', i + 1)
                    if (close > 0) {
                        val inner = text.substring(i + 1, close)
                        if (inner.startsWith("http://") || inner.startsWith("https://")) {
                            flush()
                            spans.add(RichSpan(inner, link = inner))
                        } else {
                            flush()
                            spans.add(RichSpan(inner))
                        }
                        i = close + 1
                    } else {
                        buf.append('<')
                        i++
                    }
                }
                else -> {
                    buf.append(ch)
                    i++
                }
            }
        }
        flush()
        return spans
    }

    fun plainText(spans: List<RichSpan>): String = spans.joinToString("") { it.text }

    private fun inlineOf(block: DocBlock): List<RichSpan> = when (block) {
        is DocBlock.Paragraph -> block.inlines
        is DocBlock.Heading -> block.inlines
        is DocBlock.Quote -> block.inlines
        else -> emptyList()
    }

    private fun fenceOf(line: String): String? {
        for (fence in listOf("```", "~~~")) {
            if (line.startsWith(fence)) return fence
        }
        return null
    }

    private fun atxHeading(line: String): Pair<Int, String>? {
        if (!line.startsWith("#")) return null
        var level = 0
        while (level < line.length && line[level] == '#') level++
        if (level > 6) return null
        if (level >= line.length || line[level] != ' ') return null
        return level to line.substring(level).trim()
    }

    private fun isThematicBreak(line: String): Boolean {
        if (line.length < 3) return false
        val ch = line[0]
        if (ch != '-' && ch != '*' && ch != '_') return false
        var count = 0
        for (c in line) {
            when {
                c == ch -> count++
                c == ' ' -> Unit
                else -> return false
            }
        }
        return count >= 3
    }

    private fun isTableSeparator(line: String): Boolean {
        if (!line.contains('-')) return false
        val cleaned = line.trim().trim('|')
        if (cleaned.isEmpty()) return false
        val cells = cleaned.split('|')
        return cells.all { cell ->
            val c = cell.trim()
            c.isNotEmpty() && (c.all { it == '-' || it == ':' } && c.contains('-'))
        }
    }

    private fun splitRow(line: String): List<String> {
        val trimmed = line.trim().trim('|')
        val cells = ArrayList<String>()
        val buf = StringBuilder()
        var i = 0
        while (i < trimmed.length) {
            val ch = trimmed[i]
            when {
                ch == '\\' && i + 1 < trimmed.length && trimmed[i + 1] == '|' -> {
                    buf.append('|')
                    i += 2
                }
                ch == '|' -> {
                    cells.add(buf.toString().trim())
                    buf.setLength(0)
                    i++
                }
                else -> {
                    buf.append(ch)
                    i++
                }
            }
        }
        cells.add(buf.toString().trim())
        return cells
    }

    private fun listMarkerOf(line: String): Pair<Boolean, String>? {
        for (marker in listOf("- ", "* ", "+ ")) {
            if (line.startsWith(marker)) return false to marker
        }
        var i = 0
        while (i < line.length && line[i].isDigit()) i++
        if (i in 1..9 && i + 1 < line.length && line[i] == '.' && line[i + 1] == ' ') {
            return true to line.substring(0, i + 2)
        }
        return null
    }
}
