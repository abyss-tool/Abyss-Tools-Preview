package com.abyss.tools.core.preview.parser

import com.abyss.tools.core.preview.contract.SheetCell
import com.abyss.tools.core.preview.contract.SheetData

/**
 * N-FPV-005 · CSV/TSV 解析状态机。
 *
 * 支持：引号包裹、双引号转义、CRLF/LF、BOM、分隔符自动探测（, ; \t |）。
 * 只物化 [maxRows] × [maxCols] 窗口，超出部分丢弃并标记 truncated。
 */
object CsvParser {

    data class Result(
        val rows: List<List<String>>,
        val delimiter: Char,
        val charset: String,
        val truncated: Boolean,
        val totalRows: Int,
    )

    fun parse(
        bytes: ByteArray,
        maxRows: Int = 200,
        maxCols: Int = 26,
        forcedDelimiter: Char? = null,
    ): Result {
        val decoded = TextCodec.detect(bytes)
        val text = decoded.text
        val delimiter = forcedDelimiter ?: detectDelimiter(text)
        val rows = ArrayList<List<String>>(minOf(maxRows, 1024))
        var totalRows = 0
        var truncated = false

        val field = StringBuilder()
        val record = ArrayList<String>()
        var inQuotes = false
        var recordHasContent = false
        var i = 0
        val n = text.length

        fun endField() {
            record.add(field.toString())
            field.setLength(0)
        }

        fun endRecord() {
            endField()
            totalRows++
            if (rows.size < maxRows) {
                val limited = if (record.size > maxCols) record.subList(0, maxCols).toList() else record.toList()
                if (limited.isNotEmpty() && !(limited.size == 1 && limited[0].isEmpty())) {
                    rows.add(limited)
                }
            } else {
                truncated = true
            }
            record.clear()
            recordHasContent = false
        }

        while (i < n) {
            val ch = text[i]
            when {
                inQuotes -> {
                    if (ch == '"') {
                        if (i + 1 < n && text[i + 1] == '"') {
                            field.append('"')
                            i++
                        } else {
                            inQuotes = false
                        }
                    } else {
                        field.append(ch)
                    }
                    recordHasContent = true
                }
                ch == '"' -> {
                    inQuotes = true
                    recordHasContent = true
                }
                ch == delimiter -> {
                    endField()
                    recordHasContent = true
                }
                ch == '\r' -> {
                    if (i + 1 < n && text[i + 1] == '\n') i++
                    endRecord()
                }
                ch == '\n' -> endRecord()
                else -> {
                    field.append(ch)
                    recordHasContent = true
                }
            }
            i++
        }
        if (field.isNotEmpty() || record.isNotEmpty() || recordHasContent) endRecord()

        return Result(rows, delimiter, decoded.charset, truncated, totalRows)
    }

    /** 分隔符探测：取前 8 行里「引号外」出现次数最多的候选。 */
    fun detectDelimiter(text: String): Char {
        val candidates = charArrayOf(',', ';', '\t', '|')
        val scores = IntArray(candidates.size)
        var line = 0
        var inQuotes = false
        var i = 0
        val n = minOf(text.length, 32 * 1024)
        while (i < n && line < 8) {
            val ch = text[i]
            if (ch == '"') inQuotes = !inQuotes
            if (!inQuotes) {
                if (ch == '\n') line++
                for (k in candidates.indices) if (ch == candidates[k]) scores[k]++
            }
            i++
        }
        val best = scores.indices.maxByOrNull { scores[it] } ?: 0
        return if (scores[best] == 0) ',' else candidates[best]
    }

    fun toSheet(name: String, result: Result, maxCols: Int): SheetData = SheetData(
        name = name,
        rows = result.rows.map { row -> row.map { SheetCell(it) } },
        truncated = result.truncated,
        maxCols = minOf(maxCols, result.rows.maxOfOrNull { it.size } ?: 0),
    )
}
