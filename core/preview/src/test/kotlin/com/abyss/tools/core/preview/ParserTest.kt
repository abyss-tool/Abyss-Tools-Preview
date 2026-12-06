package com.abyss.tools.core.preview

import com.abyss.tools.core.preview.contract.TooLargeException
import com.abyss.tools.core.preview.contract.UnsafeXmlException
import com.abyss.tools.core.preview.contract.UnsafeArchiveException
import com.abyss.tools.core.preview.parser.CsvParser
import com.abyss.tools.core.preview.parser.JsonParser
import com.abyss.tools.core.preview.parser.MarkdownParser
import com.abyss.tools.core.preview.parser.TextCodec
import com.abyss.tools.core.preview.parser.XmlParser
import com.abyss.tools.core.preview.parser.YamlParser
import com.abyss.tools.core.preview.parser.CodeLexer
import com.abyss.tools.core.preview.parser.TokenType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class TextCodecTest {

    @Test
    fun `utf8 bom is stripped`() {
        val bytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "hello".toByteArray()
        val decoded = TextCodec.detect(bytes)
        assertEquals("hello", decoded.text)
        assertEquals("UTF-8", decoded.charset)
    }

    @Test
    fun `utf16 le bom`() {
        val text = "hi"
        val bytes = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) +
            text.toByteArray(Charsets.UTF_16LE)
        assertEquals("hi", TextCodec.detect(bytes).text)
    }

    @Test
    fun `gb18030 fallback`() {
        val bytes = "中文".toByteArray(charset("GB18030"))
        val decoded = TextCodec.detect(bytes)
        assertEquals("中文", decoded.text)
        assertEquals("GB18030", decoded.charset)
    }

    @Test
    fun `strict utf8 rejects invalid continuation`() {
        assertFalse(TextCodec.isStrictUtf8(byteArrayOf(0xC3.toByte())))
    }

    @Test
    fun `probe reports printable ratio`() {
        val probe = TextCodec.probe("hello\nworld".toByteArray())
        assertTrue(probe.decodable)
        assertEquals(2, probe.lineCount)
    }
}

class CsvParserTest {

    @Test
    fun `quoted field with comma and escaped quote`() {
        val csv = "a,b\n\"x, y\",\"he said \"\"hi\"\"\"\n"
        val result = CsvParser.parse(csv.toByteArray())
        assertEquals(',', result.delimiter)
        assertEquals(listOf("a", "b"), result.rows[0])
        assertEquals(listOf("x, y", "he said \"hi\""), result.rows[1])
    }

    @Test
    fun `delimiter detection prefers semicolon`() {
        val csv = "a;b;c\n1;2;3\n"
        assertEquals(';', CsvParser.detectDelimiter(csv))
    }

    @Test
    fun `crlf and blank lines`() {
        val csv = "a,b\r\n\r\n1,2\r\n"
        val result = CsvParser.parse(csv.toByteArray())
        assertEquals(2, result.rows.size)
    }

    @Test
    fun `window truncates rows`() {
        val csv = (1..50).joinToString("\n") { "$it,x" }
        val result = CsvParser.parse(csv.toByteArray(), maxRows = 10)
        assertTrue(result.truncated)
        assertEquals(10, result.rows.size)
        assertEquals(50, result.totalRows)
    }

    @Test
    fun `columns are capped`() {
        val csv = "1,2,3,4,5\n6,7,8,9,10\n"
        val result = CsvParser.parse(csv.toByteArray(), maxCols = 2)
        assertEquals(2, result.rows[0].size)
    }
}

class JsonParserTest {

    @Test
    fun `nested object preserves key order`() {
        val root = JsonParser.parse("""{"z":1,"a":{"b":[1,2,3]},"c":null}""")
        assertEquals(listOf("z", "a", "c"), root.children.map { it.name })
        assertEquals(3, root.children[1].children[0].children.size)
    }

    @Test
    fun `escapes are decoded`() {
        val root = JsonParser.parse("""{"s":"a\"b\\c\nA"}""")
        assertEquals("a\"b\\c\nA", root.children[0].value)
    }

    @Test
    fun `trailing garbage is rejected`() {
        try {
            JsonParser.parse("""{"a":1} x""")
            fail("expected failure")
        } catch (e: com.abyss.tools.core.preview.contract.CorruptException) {
            assertTrue(e.message!!.contains("多余"))
        }
    }

    @Test
    fun `depth limit trips`() {
        val deep = "[".repeat(80) + "]".repeat(80)
        try {
            JsonParser.parse(deep, maxDepth = 10)
            fail("expected TooLarge")
        } catch (e: TooLargeException) {
            assertTrue(e.message!!.contains("深度"))
        }
    }

    @Test
    fun `unicode escape`() {
        val root = JsonParser.parse("""{"k":"\u4e2d"}""")
        assertEquals("中", root.children[0].value)
    }
}

class XmlParserTest {

    @Test
    fun `elements attributes and text`() {
        val root = XmlParser.parse("""<root a="1"><child>hi</child></root>""")
        assertEquals("root", root.name)
        assertEquals("1", root.attributes["a"])
        assertEquals("hi", root.children[0].children[0].value)
    }

    @Test
    fun `doctype is rejected`() {
        try {
            XmlParser.parse("""<!DOCTYPE foo [<!ENTITY xxe SYSTEM "file:///etc/passwd">]><a/>""")
            fail("expected UnsafeXml")
        } catch (e: UnsafeXmlException) {
            assertTrue(e.message!!.isNotEmpty())
        }
    }

    @Test
    fun `custom entity is rejected`() {
        try {
            XmlParser.parse("""<a>&evil;</a>""")
            fail("expected UnsafeXml")
        } catch (e: UnsafeXmlException) {
            assertTrue(e.message!!.contains("实体"))
        }
    }

    @Test
    fun `cdata is preserved`() {
        val root = XmlParser.parse("<a><![CDATA[x < y]]></a>")
        assertEquals("x < y", root.children[0].value)
    }

    @Test
    fun `mismatched closing tag fails`() {
        try {
            XmlParser.parse("<a><b></a>")
            fail("expected failure")
        } catch (e: com.abyss.tools.core.preview.contract.CorruptException) {
            assertTrue(e.message!!.contains("闭合"))
        }
    }
}

class YamlParserTest {

    @Test
    fun `nested mapping and sequence`() {
        val root = YamlParser.parse(
            """
            name: abyss
            items:
              - one
              - two
            nested:
              key: value
            """.trimIndent(),
        )
        assertEquals("abyss", root.children.first { it.name == "name" }.value)
        assertEquals(2, root.children.first { it.name == "items" }.children.size)
        assertEquals("value", root.children.first { it.name == "nested" }.children[0].value)
    }

    @Test
    fun `block scalar`() {
        val root = YamlParser.parse("text: |\n  line1\n  line2\n")
        assertEquals("line1\nline2", root.children[0].value)
    }

    @Test
    fun `flow sequence`() {
        val root = YamlParser.parse("a: [1, 2, 3]\n")
        assertEquals(3, root.children[0].children.size)
    }

    @Test
    fun `scalar types`() {
        val root = YamlParser.parse("i: 1\nb: true\nn: null\ns: text\n")
        assertEquals("Number", root.children[0].kind.name)
        assertEquals("Boolean", root.children[1].kind.name)
        assertEquals("Null", root.children[2].kind.name)
    }
}

class MarkdownParserTest {

    @Test
    fun `headings paragraphs and code fence`() {
        val md = """
            # Title

            Hello **world**.

            ```kotlin
            val a = 1
            ```
        """.trimIndent()
        val result = MarkdownParser.parse(md)
        assertTrue(result.blocks[0] is com.abyss.tools.core.preview.contract.DocBlock.Heading)
        assertTrue(result.blocks.any { it is com.abyss.tools.core.preview.contract.DocBlock.Code })
        assertEquals("Title", result.toc.first().title)
    }

    @Test
    fun `table and list`() {
        val md = """
            | a | b |
            | --- | --- |
            | 1 | 2 |

            - one
            - [x] done
        """.trimIndent()
        val result = MarkdownParser.parse(md)
        assertTrue(result.blocks.any { it is com.abyss.tools.core.preview.contract.DocBlock.Table })
        val list = result.blocks.first { it is com.abyss.tools.core.preview.contract.DocBlock.ListBlock }
                as com.abyss.tools.core.preview.contract.DocBlock.ListBlock
        assertEquals(2, list.items.size)
        assertEquals(true, list.items[1].checked)
    }

    @Test
    fun `inline link and emphasis`() {
        val spans = MarkdownParser.parseInline("see [docs](https://example.com) now")
        assertTrue(spans.any { it.link != null })
    }
}

class CodeLexerTest {

    @Test
    fun `kotlin keywords and strings`() {
        val lines = CodeLexer.lex("val name = \"abyss\"", "kotlin")
        val tokens = lines[0]
        assertTrue(tokens.any { it.type == TokenType.Keyword && it.text == "val" })
        assertTrue(tokens.any { it.type == TokenType.String && it.text.contains("abyss") })
    }

    @Test
    fun `line comment consumes rest of line`() {
        val tokens = CodeLexer.lex("val a = 1 // note", "kotlin")[0]
        assertTrue(tokens.any { it.type == TokenType.Comment && it.text.contains("note") })
    }

    @Test
    fun `python hash comment`() {
        val tokens = CodeLexer.lex("# comment\nx = 1", "python")
        assertEquals(TokenType.Comment, tokens[0][0].type)
    }

    @Test
    fun `unknown language falls back to plain`() {
        val tokens = CodeLexer.lex("let x = 1", "brainfuck")[0]
        assertTrue(tokens.isNotEmpty())
    }
}

class EdgeCaseTest {

    @Test
    fun `csv with utf8 bom`() {
        val bytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "a,b\n1,2".toByteArray()
        val result = CsvParser.parse(bytes)
        assertEquals("a", result.rows[0][0])
    }

    @Test
    fun `json node limit trips`() {
        val text = "[" + (1..5000).joinToString(",") + "]"
        try {
            JsonParser.parse(text, maxNodes = 100)
            fail("expected TooLarge")
        } catch (e: TooLargeException) {
            assertTrue(e.message!!.contains("节点"))
        }
    }

    @Test
    fun `markdown setext heading`() {
        val result = MarkdownParser.parse("Title\n=====\n\nbody")
        val heading = result.blocks.first() as com.abyss.tools.core.preview.contract.DocBlock.Heading
        assertEquals(1, heading.level)
    }

    @Test
    fun `yaml anchor alias`() {
        val root = YamlParser.parse("base: &b value\nother: *b\n")
        assertEquals("value", root.children.first { it.name == "other" }.value)
    }

    @Test
    fun `hex dump paging boundaries`() {
        val bytes = ByteArray(33) { 1 }
        val rows = com.abyss.tools.core.preview.parser.HexDump.rows(bytes)
        assertEquals(3, rows.size)
        assertEquals(32L, rows[2].offset)
    }

    @Test
    fun `xml depth limit trips`() {
        val deep = "<a>".repeat(80) + "</a>".repeat(80)
        try {
            XmlParser.parse(deep, maxDepth = 10)
            fail("expected TooLarge")
        } catch (e: TooLargeException) {
            assertTrue(e.message!!.contains("深度"))
        }
    }
}
