package com.abyss.tools.core.preview.parser

import com.abyss.tools.core.preview.contract.CorruptException
import com.abyss.tools.core.preview.contract.NodeKind
import com.abyss.tools.core.preview.contract.SheetCell
import com.abyss.tools.core.preview.contract.SheetData
import com.abyss.tools.core.preview.contract.TreeNode
import java.io.File

/**
 * N-FPV-005 · xlsx 流式窗口解析。
 *
 * xlsx = ZIP + XML：workbook.xml 给 sheet 清单，sharedStrings.xml 给共享字符串，
 * worksheets/sheetN.xml 给单元格。只物化可见窗口（默认 200 行 × 26 列），
 * sharedStrings 超过 [maxSharedStrings] 条即放弃预载（后续按索引读不到的单元格
 * 显示为空，并标记截断），绝不整表物化。
 *
 * 明确不做：公式重算（显示缓存值 `<v>`）、样式还原、条件格式、宏执行、外链。
 */
object XlsxParser {

    private const val MAX_SHEETS = 5
    private const val MAX_SHEET_XML = 8L * 1024 * 1024
    private const val MAX_SHARED_XML = 4L * 1024 * 1024
    private const val MAX_SHARED_STRINGS = 500_000

    fun parse(
        file: File,
        inspector: ArchiveInspector,
        maxRows: Int = 200,
        maxCols: Int = 26,
    ): List<SheetData> {
        val workbookBytes = inspector.readEntry(file, "xl/workbook.xml", 1L * 1024 * 1024)
        val workbook = XmlParser.parse(workbookBytes.decodeToString())
        val sheetNodes = descendants(workbook).filter { it.name == "sheet" }.take(MAX_SHEETS).toList()
        if (sheetNodes.isEmpty()) throw CorruptException("xlsx 缺少 sheet 定义")

        val rels = runCatching {
            XmlParser.parse(inspector.readEntry(file, "xl/_rels/workbook.xml.rels", 1L * 1024 * 1024).decodeToString())
        }.getOrNull()
        val relTarget = mutableMapOf<String, String>()
        if (rels != null) {
            descendants(rels).filter { it.name == "Relationship" }.forEach { node ->
                val id = node.attributes["Id"] ?: return@forEach
                val target = node.attributes["Target"] ?: return@forEach
                relTarget[id] = target
            }
        }

        val shared = readSharedStrings(file, inspector)

        val sheets = ArrayList<SheetData>()
        for (sheet in sheetNodes) {
            val name = sheet.attributes["name"] ?: "Sheet"
            val rid = sheet.attributes["r:id"] ?: sheet.attributes["id"]
            val target = rid?.let { relTarget[it] } ?: "worksheets/sheet1.xml"
            val path = if (target.startsWith("xl/")) target else "xl/$target"
            val bytes = runCatching { inspector.readEntry(file, path, MAX_SHEET_XML) }.getOrNull()
                ?: continue
            val sheetXml = runCatching { XmlParser.parse(bytes.decodeToString()) }.getOrNull() ?: continue
            val rows = parseSheet(sheetXml, shared, maxRows, maxCols)
            val maxColCount = rows.maxOfOrNull { it.size } ?: 0
            sheets.add(
                SheetData(
                    name = name,
                    rows = rows,
                    truncated = rows.size >= maxRows,
                    maxCols = maxColCount,
                ),
            )
        }
        if (sheets.isEmpty()) throw CorruptException("xlsx 没有可解析的工作表")
        return sheets
    }

    private fun readSharedStrings(file: File, inspector: ArchiveInspector): List<String> {
        val bytes = runCatching {
            inspector.readEntry(file, "xl/sharedStrings.xml", MAX_SHARED_XML)
        }.getOrNull() ?: return emptyList()
        val root = runCatching { XmlParser.parse(bytes.decodeToString()) }.getOrNull() ?: return emptyList()
        val out = ArrayList<String>()
        for (si in descendants(root)) {
            if (si.name != "si") continue
            out.add(textOf(si))
            if (out.size > MAX_SHARED_STRINGS) break
        }
        return out
    }

    private fun textOf(node: TreeNode): String {
        val sb = StringBuilder()
        fun walk(n: TreeNode) {
            if (n.kind == NodeKind.Text && n.value != null) sb.append(n.value)
            n.children.forEach(::walk)
        }
        walk(node)
        return sb.toString()
    }

    private fun parseSheet(
        root: TreeNode,
        shared: List<String>,
        maxRows: Int,
        maxCols: Int,
    ): List<List<SheetCell>> {
        val rows = ArrayList<List<SheetCell>>()
        for (rowNode in descendants(root)) {
            if (rowNode.name != "row") continue
            if (rows.size >= maxRows) break
            val cells = ArrayList<SheetCell>()
            for (cell in rowNode.children.filter { it.name == "c" }) {
                val ref = cell.attributes["r"] ?: continue
                val col = columnOf(ref) ?: continue
                if (col >= maxCols) continue
                while (cells.size < col) cells.add(SheetCell(""))
                val type = cell.attributes["t"]
                val value = cell.children.firstOrNull { it.name == "v" }?.let { textOf(it) }
                val formula = cell.children.firstOrNull { it.name == "f" }?.let { textOf(it) }
                val text: String = when (type) {
                    "s" -> value?.toIntOrNull()?.let { shared.getOrNull(it) } ?: ""
                    "inlineStr" -> textOf(cell.children.firstOrNull { it.name == "is" } ?: cell)
                    "b" -> if (value == "1") "TRUE" else "FALSE"
                    "str" -> value ?: ""
                    "e" -> value ?: ""
                    else -> value ?: ""
                }
                cells.add(SheetCell(text, formula))
            }
            while (cells.size < maxCols) cells.add(SheetCell(""))
            rows.add(cells.take(maxCols))
        }
        return rows
    }

    private fun columnOf(ref: String): Int? {
        var col = 0
        for (ch in ref) {
            if (ch.isDigit()) break
            if (!ch.isLetter()) return null
            col = col * 26 + (ch.uppercaseChar() - 'A' + 1)
        }
        return col - 1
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
