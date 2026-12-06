package com.abyss.tools.core.preview.parser

import com.abyss.tools.core.preview.contract.CorruptException
import com.abyss.tools.core.preview.contract.NodeKind
import com.abyss.tools.core.preview.contract.ParseBudget
import com.abyss.tools.core.preview.contract.TreeNode
import com.abyss.tools.core.preview.contract.UnsafeXmlException

/**
 * N-FPV-009 · 硬化 XML 解析器。
 *
 * 与 Android 官方 XXE 指引一致：「最安全的做法是始终完全禁用 DTD」。
 * 本解析器不提供任何开关：
 *  - 见到 `<!DOCTYPE` 立即抛 [UnsafeXmlException]；
 *  - 见到 `<!ENTITY` 立即抛 [UnsafeXmlException]；
 *  - 不解析外部实体、不加载外部 DTD、不展开参数实体；
 *  - 深度 / 节点数超限抛 TooLarge。
 *
 * 只支持预览所需的子集：元素、属性、文本、CDATA、注释、PI。
 * 不做命名空间解析（保留原始 QName，属性名原样保留）。
 */
object XmlParser {

    fun parse(
        text: String,
        maxDepth: Int = 64,
        maxNodes: Int = 200_000,
    ): TreeNode {
        val budget = ParseBudget(maxDepth, maxNodes)
        val c = Cursor(text)
        c.skipBom()
        c.skipProlog()
        c.skipWs()
        if (c.atEnd()) throw CorruptException("XML 文档为空")
        if (c.peek() != '<') throw CorruptException("XML 根元素必须以 '<' 开始（位置 ${c.index}）")
        val root = c.parseElement(0, budget)
        c.skipWsAndMisc()
        if (!c.atEnd()) throw CorruptException("XML 根元素之后有多余内容（位置 ${c.index}）")
        return root
    }

    private class Cursor(private val text: String) {
        var index: Int = 0

        fun atEnd(): Boolean = index >= text.length

        fun peek(): Char = if (atEnd()) '\u0000' else text[index]

        fun startsWith(s: String): Boolean = text.startsWith(s, index)

        fun skipBom() {
            if (text.startsWith("\uFEFF")) index++
        }

        fun skipProlog() {
            while (true) {
                skipWs()
                if (startsWith("<?")) {
                    skipUntil("?>")
                } else if (startsWith("<!--")) {
                    skipUntil("-->")
                } else {
                    return
                }
            }
        }

        fun skipWsAndMisc() {
            while (true) {
                skipWs()
                when {
                    startsWith("<?") -> skipUntil("?>")
                    startsWith("<!--") -> skipUntil("-->")
                    else -> return
                }
            }
        }

        fun skipWs() {
            while (index < text.length && text[index].isWhitespace()) index++
        }

        fun skipUntil(token: String) {
            val found = text.indexOf(token, index)
            if (found < 0) throw CorruptException("XML 未闭合的块（期望 $token，位置 $index）")
            index = found + token.length
        }

        /** 解析一个元素，返回 Element 节点。 */
        fun parseElement(depth: Int, budget: ParseBudget): TreeNode {
            budget.enter(depth)
            budget.node()
            if (peek() != '<') throw CorruptException("XML 位置 $index 期望 '<'")
            index++

            // 声明 / 注释 / CDATA 只允许出现在元素内部由调用方处理
            if (startsWith("!")) {
                throw UnsafeXmlException("XML 位置 $index 出现声明块 <!…>，预览只接受普通元素")
            }

            val name = parseName()
            val attributes = LinkedHashMap<String, String>()
            var selfClosing = false

            while (true) {
                skipWs()
                if (atEnd()) throw CorruptException("XML 元素 <$name> 未闭合")
                when (peek()) {
                    '/' -> {
                        index++
                        expect('>')
                        selfClosing = true
                        break
                    }
                    '>' -> {
                        index++
                        break
                    }
                    else -> {
                        val attrName = parseName()
                        skipWs()
                        expect('=')
                        skipWs()
                        val quote = peek()
                        if (quote != '"' && quote != '\'') {
                            throw CorruptException("XML 属性值必须加引号（位置 $index）")
                        }
                        index++
                        val start = index
                        val end = text.indexOf(quote, start)
                        if (end < 0) throw CorruptException("XML 属性值未闭合（位置 $start）")
                        attributes[attrName] = decodeEntities(text.substring(start, end), start)
                        index = end + 1
                    }
                }
            }

            if (selfClosing) {
                return TreeNode(NodeKind.Element, name = name, attributes = attributes, depth = depth)
            }

            val children = ArrayList<TreeNode>()
            while (true) {
                if (atEnd()) throw CorruptException("XML 元素 <$name> 未闭合")
                if (startsWith("</")) {
                    index += 2
                    skipWs()
                    val closeName = parseName()
                    skipWs()
                    expect('>')
                    if (closeName != name) {
                        throw CorruptException("XML 闭合标签不匹配：<$name> vs </$closeName>")
                    }
                    return TreeNode(
                        kind = NodeKind.Element,
                        name = name,
                        attributes = attributes,
                        children = children,
                        depth = depth,
                    )
                }
                when {
                    startsWith("<!--") -> skipUntil("-->")
                    startsWith("<![CDATA[") -> {
                        val end = text.indexOf("]]>", index + 9)
                        if (end < 0) throw CorruptException("XML CDATA 未闭合")
                        val raw = text.substring(index + 9, end)
                        if (raw.isNotEmpty()) {
                            budget.node()
                            children.add(TreeNode(NodeKind.Text, value = raw, depth = depth + 1))
                        }
                        index = end + 3
                    }
                    startsWith("<?") -> skipUntil("?>")
                    peek() == '<' -> children.add(parseElement(depth + 1, budget))
                    else -> {
                        val start = index
                        while (!atEnd() && peek() != '<') index++
                        if (index == start) throw CorruptException("XML 位置 $index 非法字符")
                        val raw = text.substring(start, index)
                        val decoded = decodeEntities(raw, start)
                        if (decoded.isNotBlank()) {
                            budget.node()
                            children.add(
                                TreeNode(
                                    NodeKind.Text,
                                    value = decoded.trim(),
                                    depth = depth + 1,
                                ),
                            )
                        }
                    }
                }
            }
        }

        fun parseName(): String {
            skipWs()
            val start = index
            if (atEnd() || !isNameStart(peek())) {
                throw CorruptException("XML 位置 $index 非法名称起始字符 '${peek()}'")
            }
            index++
            while (!atEnd() && isNameChar(peek())) index++
            return text.substring(start, index)
        }

        fun expect(ch: Char) {
            if (atEnd() || peek() != ch) {
                throw CorruptException("XML 位置 $index 期望 '$ch'，实际 '${peek()}'")
            }
            index++
        }

        private fun isNameStart(c: Char): Boolean =
            c.isLetter() || c == '_' || c == ':'

        private fun isNameChar(c: Char): Boolean =
            c.isLetterOrDigit() || c == '_' || c == ':' || c == '-' || c == '.'

        fun decodeEntities(raw: String, base: Int): String {
            if (raw.indexOf('&') < 0) return raw
            val sb = StringBuilder(raw.length)
            var i = 0
            while (i < raw.length) {
                val ch = raw[i]
                if (ch != '&') {
                    sb.append(ch)
                    i++
                    continue
                }
                val semi = raw.indexOf(';', i + 1)
                if (semi < 0) throw CorruptException("XML 实体未闭合（位置 ${base + i}）")
                when (val entity = raw.substring(i + 1, semi)) {
                    "lt" -> sb.append('<')
                    "gt" -> sb.append('>')
                    "amp" -> sb.append('&')
                    "quot" -> sb.append('"')
                    "apos" -> sb.append('\'')
                    else -> {
                        if (entity.startsWith("#x") || entity.startsWith("#X")) {
                            val code = entity.substring(2).toIntOrNull(16)
                                ?: throw CorruptException("XML 非法数字实体 &$entity;")
                            sb.append(code.toChar())
                        } else if (entity.startsWith("#")) {
                            val code = entity.substring(1).toIntOrNull()
                                ?: throw CorruptException("XML 非法数字实体 &$entity;")
                            sb.append(code.toChar())
                        } else {
                            throw UnsafeXmlException("XML 自定义实体 &$entity; 已被拒绝")
                        }
                    }
                }
                i = semi + 1
            }
            return sb.toString()
        }
    }
}
