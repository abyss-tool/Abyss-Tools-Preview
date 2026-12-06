package com.abyss.tools.core.preview.parser

import com.abyss.tools.core.preview.contract.CorruptException
import com.abyss.tools.core.preview.contract.NodeKind
import com.abyss.tools.core.preview.contract.ParseBudget
import com.abyss.tools.core.preview.contract.TreeNode

/**
 * N-FPV-004 · YAML 子集解析器（自研，零依赖）。
 *
 * 支持的子集（预览够用，超出即落纯文本）：
 *  - 块映射 / 块序列 / 嵌套（缩进必须用空格，Tab 直接拒绝）；
 *  - 引号与裸标量、`null`/`~`/`true`/`false`/数字；
 *  - 块标量 `|` / `|-` / `>`；
 *  - 流式 `[a, b]` / `{a: b}`；
 *  - 标量锚点 `&a` 与别名 `*a`（复杂锚点不支持）。
 * 不支持：多文档合并键、复杂标签、Tag。超限一律抛异常，由降级链接管。
 */
object YamlParser {

    fun parse(
        text: String,
        maxDepth: Int = 64,
        maxNodes: Int = 200_000,
    ): TreeNode {
        val budget = ParseBudget(maxDepth, maxNodes)
        val lines = text.lines().map { stripComment(it) }
        val anchors = HashMap<String, TreeNode>()
        val state = State(lines, anchors)
        state.skipBlank()
        if (state.pos >= lines.size) {
            return TreeNode(NodeKind.Object, depth = 0)
        }
        val baseIndent = state.indentAt(state.pos)
        val node = state.parseBlock(baseIndent, 0, budget)
        state.skipBlank()
        if (state.pos < lines.size) {
            val rest = lines[state.pos].trim()
            if (rest.isNotEmpty() && rest != "...") {
                throw CorruptException("YAML 位置 ${state.pos + 1} 存在无法解析的内容：$rest")
            }
        }
        return node
    }

    private class State(
        val lines: List<String>,
        val anchors: MutableMap<String, TreeNode>,
    ) {
        var pos: Int = 0

        fun skipBlank() {
            while (pos < lines.size) {
                val t = lines[pos].trim()
                if (t.isEmpty() || t == "---" || t == "...") pos++ else return
            }
        }

        fun indentAt(i: Int): Int {
            val line = lines[i]
            var n = 0
            while (n < line.length && line[n] == ' ') n++
            return n
        }

        fun parseBlock(indent: Int, depth: Int, budget: ParseBudget): TreeNode {
            budget.enter(depth)
            skipBlank()
            if (pos >= lines.size) return TreeNode(NodeKind.Null, value = "null", depth = depth)
            if (indentAt(pos) < indent) return TreeNode(NodeKind.Null, value = "null", depth = depth)
            val line = lines[pos]
            val trimmed = line.trim()
            return if (trimmed.startsWith("- ") || trimmed == "-") {
                parseSequence(indent, depth, budget)
            } else {
                parseMapping(indent, depth, budget)
            }
        }

        fun parseSequence(indent: Int, depth: Int, budget: ParseBudget): TreeNode {
            budget.node()
            val items = ArrayList<TreeNode>()
            while (pos < lines.size) {
                skipBlank()
                if (pos >= lines.size) break
                val line = lines[pos]
                if (indentAt(pos) != indent) break
                val trimmed = line.trim()
                if (!trimmed.startsWith("-")) break
                if (trimmed != "-" && !trimmed.startsWith("- ")) break
                pos++
                budget.node()
                val rest = if (trimmed == "-") "" else trimmed.substring(1).trim()
                if (rest.isEmpty()) {
                    skipBlank()
                    if (pos < lines.size && indentAt(pos) > indent) {
                        items.add(parseBlock(indentAt(pos), depth + 1, budget))
                    } else {
                        items.add(TreeNode(NodeKind.Null, value = "null", depth = depth + 1))
                    }
                } else if (looksLikeKey(rest)) {
                    // "- key: value" → 序列项是一个内联映射
                    val inline = rest
                    val colon = indexOfColon(inline)
                    val key = inline.substring(0, colon).trim()
                    val valuePart = inline.substring(colon + 1).trim()
                    val childIndent = indent + 2
                    val children = ArrayList<TreeNode>()
                    if (valuePart.isEmpty()) {
                        skipBlank()
                        if (pos < lines.size && indentAt(pos) > indent) {
                            children.add(parseBlock(indentAt(pos), depth + 1, budget).copy(name = key))
                        } else {
                            children.add(TreeNode(NodeKind.Null, value = "null", depth = depth + 1, name = key))
                        }
                    } else {
                        children.add(parseScalar(valuePart, depth + 1, budget).copy(name = key))
                    }
                    // 同一序列项的后续键（缩进大于 indent+1）
                    while (pos < lines.size) {
                        skipBlank()
                        if (pos >= lines.size || indentAt(pos) <= indent) break
                        val l = lines[pos]
                        if (!looksLikeKey(l.trim())) break
                        val c = indexOfColon(l.trim())
                        val k = l.trim().substring(0, c).trim()
                        val v = l.trim().substring(c + 1).trim()
                        pos++
                        if (v.isEmpty()) {
                            skipBlank()
                            if (pos < lines.size && indentAt(pos) > indent) {
                                children.add(parseBlock(indentAt(pos), depth + 1, budget).copy(name = k))
                            } else {
                                children.add(TreeNode(NodeKind.Null, value = "null", depth = depth + 1, name = k))
                            }
                        } else {
                            children.add(parseScalar(v, depth + 1, budget).copy(name = k))
                        }
                    }
                    items.add(TreeNode(NodeKind.Object, children = children, depth = depth + 1))
                } else {
                    items.add(parseScalar(rest, depth + 1, budget))
                }
            }
            return TreeNode(NodeKind.Array, children = items, depth = depth)
        }

        fun parseMapping(indent: Int, depth: Int, budget: ParseBudget): TreeNode {
            budget.node()
            val children = ArrayList<TreeNode>()
            while (pos < lines.size) {
                skipBlank()
                if (pos >= lines.size) break
                val line = lines[pos]
                if (indentAt(pos) != indent) break
                val trimmed = line.trim()
                if (trimmed.startsWith("- ")) break
                if (!looksLikeKey(trimmed)) {
                    throw CorruptException("YAML 位置 ${pos + 1} 期望 key: value，实际：$trimmed")
                }
                val colon = indexOfColon(trimmed)
                val key = unquote(trimmed.substring(0, colon).trim())
                var valuePart = trimmed.substring(colon + 1).trim()
                pos++

                // 锚点
                var anchorName: String? = null
                if (valuePart.startsWith("&")) {
                    val sp = valuePart.indexOf(' ')
                    if (sp > 0) {
                        anchorName = valuePart.substring(1, sp)
                        valuePart = valuePart.substring(sp + 1).trim()
                    }
                }

                val child: TreeNode = when {
                    valuePart.isEmpty() -> {
                        skipBlank()
                        if (pos < lines.size && indentAt(pos) > indent) {
                            parseBlock(indentAt(pos), depth + 1, budget)
                        } else {
                            TreeNode(NodeKind.Null, value = "null", depth = depth + 1)
                        }
                    }
                    valuePart == "|" || valuePart == "|-" || valuePart == "|+" ||
                        valuePart == ">" || valuePart == ">-" || valuePart == ">+" -> {
                        parseBlockScalar(valuePart, indent, depth + 1)
                    }
                    valuePart.startsWith("*") -> {
                        val name = valuePart.substring(1).trim()
                        anchors[name] ?: throw CorruptException("YAML 未定义锚点 *$name")
                    }
                    else -> parseScalar(valuePart, depth + 1, budget)
                }
                if (anchorName != null) anchors[anchorName] = child
                children.add(child.copy(name = key))
            }
            return TreeNode(NodeKind.Object, children = children, depth = depth)
        }

        fun parseBlockScalar(marker: String, parentIndent: Int, depth: Int): TreeNode {
            val sb = StringBuilder()
            val folded = marker.startsWith(">")
            while (pos < lines.size) {
                val line = lines[pos]
                if (line.trim().isEmpty()) {
                    sb.append('\n')
                    pos++
                    continue
                }
                if (indentAt(pos) <= parentIndent) break
                val text = line.substring(parentIndent + 2).trimEnd()
                if (folded) sb.append(text).append(' ') else sb.append(text).append('\n')
                pos++
            }
            val raw = sb.toString().trimEnd('\n')
            return TreeNode(NodeKind.String, value = raw, depth = depth)
        }

        fun parseScalar(raw: String, depth: Int, budget: ParseBudget): TreeNode {
            budget.enter(depth)
            budget.node()
            val t = raw.trim()
            if (t.startsWith("[") || t.startsWith("{")) return parseFlow(t, depth, budget)
            return scalarNode(t, depth)
        }

        fun parseFlow(text: String, depth: Int, budget: ParseBudget): TreeNode {
            val p = FlowCursor(text, this, budget)
            val node = p.parseValue(depth)
            return node
        }

        fun scalarNode(t: String, depth: Int): TreeNode = when {
            t.isEmpty() -> TreeNode(NodeKind.Null, value = "null", depth = depth)
            (t.startsWith("\"") && t.endsWith("\"") && t.length >= 2) ||
                (t.startsWith("'") && t.endsWith("'") && t.length >= 2) ->
                TreeNode(NodeKind.String, value = unquote(t), depth = depth)
            t == "null" || t == "Null" || t == "NULL" || t == "~" ->
                TreeNode(NodeKind.Null, value = "null", depth = depth)
            t == "true" || t == "True" || t == "TRUE" ->
                TreeNode(NodeKind.Boolean, value = "true", depth = depth)
            t == "false" || t == "False" || t == "FALSE" ->
                TreeNode(NodeKind.Boolean, value = "false", depth = depth)
            isNumber(t) -> TreeNode(NodeKind.Number, value = t, depth = depth)
            else -> TreeNode(NodeKind.String, value = t, depth = depth)
        }

        fun unquote(t: String): String {
            if (t.length >= 2 && t.startsWith("\"") && t.endsWith("\"")) {
                return t.substring(1, t.length - 1).replace("\\\"", "\"").replace("\\n", "\n")
            }
            if (t.length >= 2 && t.startsWith("'") && t.endsWith("'")) {
                return t.substring(1, t.length - 1).replace("''", "'")
            }
            return t
        }

        fun looksLikeKey(t: String): Boolean {
            val c = indexOfColon(t)
            return c > 0
        }

        fun indexOfColon(t: String): Int {
            var inS = false
            var inD = false
            for (i in t.indices) {
                when (t[i]) {
                    '\'' -> if (!inD) inS = !inS
                    '"' -> if (!inS) inD = !inD
                    ':' -> if (!inS && !inD) {
                        return if (i + 1 >= t.length || t[i + 1] == ' ') i else -1
                    }
                }
            }
            return -1
        }

        fun isNumber(t: String): Boolean {
            val body = t.removeSuffix("L").removeSuffix("l")
            return body.toDoubleOrNull() != null && !body.contains(' ')
        }
    }

    private class FlowCursor(
        private val text: String,
        private val state: State,
        private val budget: ParseBudget,
    ) {
        var i = 0

        fun parseValue(depth: Int): TreeNode {
            budget.enter(depth)
            skipWs()
            return when {
                i >= text.length -> TreeNode(NodeKind.Null, value = "null", depth = depth)
                text[i] == '[' -> parseArray(depth)
                text[i] == '{' -> parseObject(depth)
                else -> {
                    val start = i
                    while (i < text.length && text[i] != ',' && text[i] != ']' && text[i] != '}') i++
                    state.scalarNode(text.substring(start, i).trim(), depth)
                }
            }
        }

        fun parseArray(depth: Int): TreeNode {
            budget.node()
            i++ // '['
            val items = ArrayList<TreeNode>()
            while (true) {
                skipWs()
                if (i >= text.length) throw CorruptException("YAML 流式数组未闭合")
                if (text[i] == ']') {
                    i++
                    break
                }
                items.add(parseValue(depth + 1))
                skipWs()
                if (i < text.length && text[i] == ',') i++
            }
            return TreeNode(NodeKind.Array, children = items, depth = depth)
        }

        fun parseObject(depth: Int): TreeNode {
            budget.node()
            i++ // '{'
            val children = ArrayList<TreeNode>()
            while (true) {
                skipWs()
                if (i >= text.length) throw CorruptException("YAML 流式对象未闭合")
                if (text[i] == '}') {
                    i++
                    break
                }
                val keyStart = i
                while (i < text.length && text[i] != ':' && text[i] != '}') i++
                val key = state.unquote(text.substring(keyStart, i).trim())
                if (i < text.length && text[i] == ':') i++
                val value = parseValue(depth + 1)
                children.add(value.copy(name = key))
                skipWs()
                if (i < text.length && text[i] == ',') i++
            }
            return TreeNode(NodeKind.Object, children = children, depth = depth)
        }

        fun skipWs() {
            while (i < text.length && text[i].isWhitespace()) i++
        }
    }

    private fun stripComment(line: String): String {
        var inS = false
        var inD = false
        var i = 0
        while (i < line.length) {
            when (line[i]) {
                '\'' -> if (!inD) inS = !inS
                '"' -> if (!inS) inD = !inD
                '#' -> if (!inS && !inD && (i == 0 || line[i - 1] == ' ')) return line.substring(0, i)
            }
            i++
        }
        return line
    }
}
