package com.abyss.tools.core.preview.parser

import com.abyss.tools.core.preview.contract.CorruptException
import com.abyss.tools.core.preview.contract.NodeKind
import com.abyss.tools.core.preview.contract.ParseBudget
import com.abyss.tools.core.preview.contract.TreeNode

/**
 * N-FPV-004 · 严格 JSON 解析器（自研，零依赖）。
 *
 * 为什么不用 kotlinx.serialization：预览需要「保留 key 顺序 + 深度/节点硬闸 +
 * 失败位置可解释」，而序列化库的默认行为是整树物化，遇到深层嵌套容易栈溢出。
 * 这里用显式递归 + [ParseBudget]，超限抛 TooLarge 而不是 OOM。
 */
object JsonParser {

    fun parse(
        text: String,
        maxDepth: Int = 64,
        maxNodes: Int = 200_000,
    ): TreeNode {
        val budget = ParseBudget(maxDepth, maxNodes)
        val p = Cursor(text)
        p.skipWs()
        val root = p.parseValue(0, budget)
        p.skipWs()
        if (!p.atEnd()) throw CorruptException("JSON 位置 ${p.index} 有多余内容")
        return root
    }

    private class Cursor(private val text: String) {
        var index: Int = 0

        fun atEnd(): Boolean = index >= text.length

        fun peek(): Char = if (atEnd()) '\u0000' else text[index]

        fun skipWs() {
            while (index < text.length) {
                when (text[index]) {
                    ' ', '\t', '\n', '\r' -> index++
                    else -> return
                }
            }
        }

        fun expect(ch: Char) {
            if (atEnd() || text[index] != ch) {
                throw CorruptException("JSON 位置 $index 期望 '$ch'，实际 '${peek()}'")
            }
            index++
        }

        fun literal(word: String, kind: NodeKind): TreeNode {
            if (index + word.length > text.length || text.substring(index, index + word.length) != word) {
                throw CorruptException("JSON 位置 $index 期望 $word")
            }
            index += word.length
            return TreeNode(kind = kind, value = word, depth = 0)
        }

        fun parseValue(depth: Int, budget: ParseBudget): TreeNode {
            budget.enter(depth)
            budget.node()
            return when (peek()) {
                '{' -> parseObject(depth, budget)
                '[' -> parseArray(depth, budget)
                '"' -> TreeNode(NodeKind.String, value = parseString(), depth = depth)
                't' -> literal("true", NodeKind.Boolean).copy(depth = depth)
                'f' -> literal("false", NodeKind.Boolean).copy(depth = depth)
                'n' -> literal("null", NodeKind.Null).copy(depth = depth)
                else -> {
                    if (peek() == '-' || peek().isDigit()) {
                        TreeNode(NodeKind.Number, value = parseNumber(), depth = depth)
                    } else {
                        throw CorruptException("JSON 位置 $index 非法字符 '${peek()}'")
                    }
                }
            }
        }

        fun parseObject(depth: Int, budget: ParseBudget): TreeNode {
            expect('{')
            val children = ArrayList<TreeNode>()
            skipWs()
            if (peek() == '}') {
                index++
                return TreeNode(NodeKind.Object, children = children, depth = depth)
            }
            while (true) {
                skipWs()
                if (atEnd()) throw CorruptException("JSON 对象未闭合（位置 $index）")
                if (peek() != '"') throw CorruptException("JSON 位置 $index 期望键名")
                val key = parseString()
                skipWs()
                expect(':')
                skipWs()
                val value = parseValue(depth + 1, budget)
                children.add(value.copy(name = key, depth = depth + 1))
                skipWs()
                when (peek()) {
                    ',' -> index++
                    '}' -> {
                        index++
                        return TreeNode(NodeKind.Object, children = children, depth = depth)
                    }
                    else -> throw CorruptException("JSON 位置 $index 期望 ',' 或 '}'")
                }
            }
        }

        fun parseArray(depth: Int, budget: ParseBudget): TreeNode {
            expect('[')
            val children = ArrayList<TreeNode>()
            skipWs()
            if (peek() == ']') {
                index++
                return TreeNode(NodeKind.Array, children = children, depth = depth)
            }
            while (true) {
                skipWs()
                children.add(parseValue(depth + 1, budget))
                skipWs()
                when (peek()) {
                    ',' -> index++
                    ']' -> {
                        index++
                        return TreeNode(NodeKind.Array, children = children, depth = depth)
                    }
                    else -> throw CorruptException("JSON 位置 $index 期望 ',' 或 ']'")
                }
            }
        }

        fun parseString(): String {
            expect('"')
            val sb = StringBuilder()
            while (true) {
                if (atEnd()) throw CorruptException("JSON 字符串未闭合（位置 $index）")
                val ch = text[index]
                when {
                    ch == '"' -> {
                        index++
                        return sb.toString()
                    }
                    ch == '\\' -> {
                        index++
                        if (atEnd()) throw CorruptException("JSON 转义不完整（位置 $index）")
                        when (val esc = text[index]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (index + 4 >= text.length) throw CorruptException("JSON \\u 转义不完整")
                                val hex = text.substring(index + 1, index + 5)
                                val code = hex.toIntOrNull(16)
                                    ?: throw CorruptException("JSON \\u 转义非法：$hex")
                                sb.append(code.toChar())
                                index += 4
                            }
                            else -> throw CorruptException("JSON 非法转义 \\$esc（位置 $index）")
                        }
                        index++
                    }
                    else -> {
                        sb.append(ch)
                        index++
                    }
                }
            }
        }

        fun parseNumber(): String {
            val start = index
            if (peek() == '-') index++
            if (atEnd()) throw CorruptException("JSON 数字不完整")
            if (peek() == '0') {
                index++
            } else if (peek().isDigit()) {
                while (!atEnd() && peek().isDigit()) index++
            } else {
                throw CorruptException("JSON 位置 $index 非法数字")
            }
            if (!atEnd() && peek() == '.') {
                index++
                if (atEnd() || !peek().isDigit()) throw CorruptException("JSON 位置 $index 小数点后缺数字")
                while (!atEnd() && peek().isDigit()) index++
            }
            if (!atEnd() && (peek() == 'e' || peek() == 'E')) {
                index++
                if (!atEnd() && (peek() == '+' || peek() == '-')) index++
                if (atEnd() || !peek().isDigit()) throw CorruptException("JSON 指数不完整")
                while (!atEnd() && peek().isDigit()) index++
            }
            return text.substring(start, index)
        }
    }
}
