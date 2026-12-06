package com.abyss.tools.core.preview.parser

import com.abyss.tools.core.preview.contract.DocBlock
import com.abyss.tools.core.preview.contract.DocKind
import com.abyss.tools.core.preview.contract.NodeKind
import com.abyss.tools.core.preview.contract.RichSpan
import com.abyss.tools.core.preview.contract.TreeNode
import java.io.File

/**
 * N-FPV-005 · docx / pptx 结构化抽取。
 *
 * 只做「看一眼内容」的只读结构化预览：
 *  - docx：标题（pStyle Heading1..6）/ 段落 / 表格 / 图片条目；
 *  - pptx：按幻灯片序号输出文本段落；
 *  - 不还原排版、不渲染 SmartArt / 图表矢量、不执行宏。
 *
 * 失败即抛异常，由编排层降级到纯文本抽取。
 */
object OfficeParser {

    private const val MAX_OFFICE_XML = 12L * 1024 * 1024

    fun parseDocx(file: File, inspector: ArchiveInspector): Pair<List<DocBlock>, List<String>> {
        val bytes = inspector.readEntry(file, "word/document.xml", MAX_OFFICE_XML)
        val root = XmlParser.parse(bytes.decodeToString())
        val blocks = ArrayList<DocBlock>()
        walkParagraphs(root, blocks)
        val images = inspector.listEntries(file, "word/media/", limit = 200)
        return blocks to images
    }

    fun parsePptx(file: File, inspector: ArchiveInspector): List<DocBlock> {
        val slideNames = inspector.listEntries(file, "ppt/slides/", limit = 400)
            .filter { it.endsWith(".xml") }
            .sortedBy { name -> Regex("(\\d+)").find(name)?.groupValues?.get(1)?.toIntOrNull() ?: 0 }
        val blocks = ArrayList<DocBlock>()
        for ((index, name) in slideNames.withIndex()) {
            val bytes = runCatching { inspector.readEntry(file, name, MAX_OFFICE_XML) }.getOrNull() ?: continue
            val root = runCatching { XmlParser.parse(bytes.decodeToString()) }.getOrNull() ?: continue
            val paragraphs = ArrayList<List<RichSpan>>()
            for (p in descendants(root)) {
                if (local(p.name) != "p") continue
                val text = textOf(p).trim()
                if (text.isNotEmpty()) paragraphs.add(listOf(RichSpan(text)))
            }
            blocks.add(DocBlock.Slide(index + 1, paragraphs.flatten()))
        }
        return blocks
    }

    fun kindOf(fileName: String?): DocKind? = when (fileName?.substringAfterLast('.', "")?.lowercase()) {
        "docx", "doc" -> DocKind.Docx
        "pptx", "ppt" -> DocKind.Pptx
        else -> null
    }

    // ── docx 内部 ────────────────────────────────────────────────────────

    private fun walkParagraphs(root: TreeNode, out: MutableList<DocBlock>) {
        // 只遍历 body 的直接子节点：表格单元格里的段落不重复输出
        val body = descendants(root).firstOrNull { local(it.name) == "body" } ?: root
        for (node in body.children) {
            when (local(node.name)) {
                "p" -> out.add(paragraphOf(node))
                "tbl" -> out.add(tableOf(node))
            }
        }
    }

    private fun paragraphOf(p: TreeNode): DocBlock {
        val style = p.children.firstOrNull { local(it.name) == "pPr" }
            ?.children?.firstOrNull { local(it.name) == "pStyle" }
            ?.attributes?.let { it["w:val"] ?: it["val"] }
        val text = textOf(p)
        if (text.isBlank()) return DocBlock.Paragraph(emptyList())
        val level = headingLevel(style)
        return if (level != null) {
            DocBlock.Heading(level, listOf(RichSpan(text.trim())))
        } else {
            DocBlock.Paragraph(listOf(RichSpan(text.trim())))
        }
    }

    private fun headingLevel(style: String?): Int? {
        if (style.isNullOrBlank()) return null
        val lower = style.lowercase()
        if (lower == "title") return 1
        if (lower.startsWith("heading")) {
            return lower.removePrefix("heading").toIntOrNull()?.coerceIn(1, 6)
        }
        if (lower.startsWith("标题")) {
            return lower.removePrefix("标题").toIntOrNull()?.coerceIn(1, 6)
        }
        return null
    }

    private fun tableOf(table: TreeNode): DocBlock {
        val rows = ArrayList<List<String>>()
        for (tr in table.children.filter { local(it.name) == "tr" }) {
            val cells = tr.children.filter { local(it.name) == "tc" }.map { cell -> textOf(cell).trim() }
            rows.add(cells)
        }
        if (rows.isEmpty()) return DocBlock.Paragraph(emptyList())
        return DocBlock.Table(rows.first(), rows.drop(1))
    }

    /** OOXML 元素带命名空间前缀（w: / a: / p:），比较时只取 local name。 */
    private fun local(name: String?): String = (name ?: "").substringAfter(':')

    private fun textOf(node: TreeNode): String {
        val sb = StringBuilder()
        fun walk(n: TreeNode) {
            if (n.kind == NodeKind.Text && n.value != null) sb.append(n.value)
            n.children.forEach(::walk)
        }
        walk(node)
        return sb.toString()
    }

    private fun descendants(root: TreeNode): Sequence<TreeNode> = sequence {
        val stack = ArrayDeque<TreeNode>()
        stack.addLast(root)
        while (stack.isNotEmpty()) {
            val node = stack.removeLast()
            yield(node)
            for (i in node.children.indices.reversed()) stack.addLast(node.children[i])
        }
    }
}
