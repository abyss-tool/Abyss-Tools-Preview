package com.abyss.tools.core.preview.parser

/**
 * N-FPV-003 · RTF 纯文本抽取（自研，零依赖）。
 *
 * RTF 是带花括号分组的控制字语言。本抽取器只做「读起来是文字」的降级渲染：
 *  - 目标组（destination：\fonttbl / \colortbl / \stylesheet / \info / \pict /
 *    \object 以及 `{\*\xxx}` 可丢弃组）整组丢弃；
 *  - `\par` / `\line` / `\pard` → 换行、`\tab` → 制表符；
 *  - `\'hh` 十六进制转义、`\uNNNN?` Unicode 转义（替代字符丢弃）；
 *  - 其余控制字（字母序列 + 可选数字参数）整体丢弃；
 *  - 花括号本身丢弃。
 *
 * 不做：字体、颜色、表格网格、图片、对象 —— 预览只需要文本内容。
 */
object RtfTextExtractor {

    private val SKIP_DESTINATIONS = setOf(
        "fonttbl", "colortbl", "stylesheet", "info", "pict", "object",
        "themedata", "datastore", "listtable", "listoverridetable",
        "generator", "xmlnstbl", "filetbl", "colorschememapping",
    )

    fun extract(bytes: ByteArray, maxChars: Int = 500_000): String {
        val text = String(bytes, Charsets.ISO_8859_1)
        val sb = StringBuilder(minOf(text.length, maxChars))
        var i = 0
        val n = text.length
        // 每层花括号：1 = 该组内容跳过
        val stack = ArrayDeque<Int>()
        var skipping = 0
        // 上一个符号是 `\*`（可丢弃目标标记）：下一个控制字所在组整体跳过
        var pendingDiscard = false

        fun append(ch: Char) {
            if (skipping == 0 && sb.length < maxChars) sb.append(ch)
        }

        fun markGroupSkipped() {
            if (stack.isNotEmpty()) {
                val flag = stack.removeLast()
                stack.addLast(1)
                if (flag != 1) skipping++
            } else {
                skipping++
            }
        }

        while (i < n) {
            val c = text[i]
            when {
                c == '{' -> {
                    stack.addLast(if (skipping > 0) 1 else 0)
                    if (skipping > 0) skipping++
                    i++
                }
                c == '}' -> {
                    if (stack.isNotEmpty() && stack.removeLast() == 1) skipping--
                    i++
                }
                c == '\\' -> {
                    if (i + 1 >= n) break
                    when (val next = text[i + 1]) {
                        '*' -> {
                            pendingDiscard = true
                            i += 2
                        }
                        '\'' -> {
                            if (i + 3 < n) {
                                val hex = text.substring(i + 2, i + 4)
                                if (hex.toIntOrNull(16) != null) append(hex.toInt(16).toChar())
                                i += 4
                            } else {
                                i += 2
                            }
                        }
                        '\\' -> {
                            append('\\')
                            i += 2
                        }
                        '{' -> {
                            append('{')
                            i += 2
                        }
                        '}' -> {
                            append('}')
                            i += 2
                        }
                        '~' -> {
                            append(' ')
                            i += 2
                        }
                        else -> {
                            if (next.isLetter()) {
                                var j = i + 1
                                while (j < n && text[j].isLetter()) j++
                                val word = text.substring(i + 1, j)
                                if (j < n && (text[j] == '-' || text[j].isDigit())) {
                                    if (text[j] == '-') j++
                                    while (j < n && text[j].isDigit()) j++
                                }
                                when {
                                    word == "u" -> {
                                        val unicode = parseUnicode(text, i + 2)
                                        if (unicode != null) {
                                            if (unicode.code != 0) append(unicode)
                                            // 跳过替代字符（一个非 RTF 符号）
                                            if (j < n && text[j] != '\\' && text[j] != '{' && text[j] != '}') j++
                                            i = j
                                            continue
                                        }
                                    }
                                    word == "par" || word == "line" || word == "pard" -> append('\n')
                                    word == "tab" -> append('\t')
                                    word in SKIP_DESTINATIONS || pendingDiscard -> {
                                        if (pendingDiscard || word in SKIP_DESTINATIONS) {
                                            markGroupSkipped()
                                        }
                                    }
                                    else -> Unit
                                }
                                pendingDiscard = false
                                // RTF 控制字后的第一个空格是分隔符（被消耗，不算内容）
                                if (j < n && text[j] == ' ') j++
                                i = j
                            } else {
                                i += 2
                            }
                        }
                    }
                }
                c == '\n' || c == '\r' -> i++
                else -> {
                    append(c)
                    i++
                }
            }
        }
        return sb.toString().trim()
    }

    /** `\uNNNN?`：N 为有符号 16 位；解析失败返回 null（按普通控制字处理）。 */
    private fun parseUnicode(text: String, start: Int): Char? {
        var k = start
        var negative = false
        if (k < text.length && text[k] == '-') {
            negative = true
            k++
        }
        var value = 0
        var digits = 0
        while (k < text.length && text[k].isDigit()) {
            value = value * 10 + (text[k] - '0')
            k++
            digits++
        }
        if (digits == 0) return null
        val code = if (negative) -value else value
        return code.toChar()
    }
}
