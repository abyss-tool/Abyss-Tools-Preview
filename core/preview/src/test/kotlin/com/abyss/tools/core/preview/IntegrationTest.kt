package com.abyss.tools.core.preview

import com.abyss.tools.core.preview.contract.ByteArraySource
import com.abyss.tools.core.preview.contract.DegradeReason
import com.abyss.tools.core.preview.contract.PreviewDescriptor
import com.abyss.tools.core.preview.contract.PreviewOptions
import com.abyss.tools.core.preview.contract.PreviewRequest
import com.abyss.tools.core.preview.contract.PreviewResult
import com.abyss.tools.core.preview.contract.Source
import com.abyss.tools.core.preview.contract.UnsafeArchiveException
import com.abyss.tools.core.preview.parser.ArchiveInspector
import com.abyss.tools.core.preview.parser.ArchiveLimits
import com.abyss.tools.core.preview.parser.HexDump
import com.abyss.tools.core.preview.parser.PdfProbe
import com.abyss.tools.core.preview.parser.PreviewParser
import com.abyss.tools.core.preview.parser.Sha256
import com.abyss.tools.core.preview.parser.SvgParser
import com.abyss.tools.core.preview.parser.XlsxParser
import com.abyss.tools.core.preview.parser.OfficeParser
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

private fun tempZip(bytes: ByteArray, suffix: String = ".zip"): File {
    val file = File.createTempFile("preview-test", suffix)
    file.writeBytes(bytes)
    file.deleteOnExit()
    return file
}

class PreviewParserTest {

    private val parser = PreviewParser()

    private fun request(
        name: String,
        mime: String? = null,
        options: PreviewOptions = PreviewOptions(),
    ) = PreviewRequest(uri = "mem://$name", displayName = name, mimeType = mime, options = options)

    @Test
    fun `markdown is parsed`() = runBlocking {
        val source = ByteArraySource("# Title\n\nhello **world**".toByteArray())
        val result = parser.parse(source, request("a.md"))
        assertTrue(result is PreviewResult.Ok)
        assertTrue((result as PreviewResult.Ok).descriptor is PreviewDescriptor.Markdown)
    }

    @Test
    fun `json is parsed into tree`() = runBlocking {
        val source = ByteArraySource("""{"a":[1,2]}""".toByteArray())
        val result = parser.parse(source, request("a.json")) as PreviewResult.Ok
        val structured = result.descriptor as PreviewDescriptor.Structured
        assertEquals(1, structured.root.childCount)
    }

    @Test
    fun `csv becomes table`() = runBlocking {
        val source = ByteArraySource("a,b\n1,2".toByteArray())
        val result = parser.parse(source, request("a.csv")) as PreviewResult.Ok
        val table = result.descriptor as PreviewDescriptor.Table
        assertEquals(1, table.sheets.size)
        assertEquals("a", table.sheets[0].rows[0][0].value)
    }

    @Test
    fun `pdf header is detected`() = runBlocking {
        val source = ByteArraySource("%PDF-1.4\n1 0 obj\n<< /Type /Catalog >>\nendobj\n%%EOF".toByteArray())
        val result = parser.parse(source, request("a.pdf")) as PreviewResult.Ok
        val pdf = result.descriptor as PreviewDescriptor.Pdf
        assertEquals(false, pdf.encrypted)
    }

    @Test
    fun `encrypted pdf degrades`() = runBlocking {
        val bytes = "%PDF-1.4\n/Encrypt 4 0 R\n%%EOF".toByteArray()
        val result = parser.parse(ByteArraySource(bytes), request("a.pdf"))
        assertTrue(result is PreviewResult.Degraded)
        assertEquals(DegradeReason.Encrypted, (result as PreviewResult.Degraded).reason)
    }

    @Test
    fun `zip becomes archive`() = runBlocking {
        val bytes = Fixtures.zip("a.txt" to "hello")
        // ZipFile 需要可随机访问的文件，内存源会走降级链
        val source = com.abyss.tools.core.preview.contract.FileSource(tempZip(bytes))
        val result = parser.parse(source, request("a.zip")) as PreviewResult.Ok
        val archive = result.descriptor as PreviewDescriptor.Archive
        assertEquals(1, archive.entries.size)
    }

    @Test
    fun `oversized file fails closed`() = runBlocking {
        val source = ByteArraySource(ByteArray(256))
        val result = parser.parse(source, request("a.txt", options = PreviewOptions(maxBytes = 16)))
        assertTrue(result is PreviewResult.Failed)
        assertEquals(DegradeReason.TooLarge, (result as PreviewResult.Failed).reason)
    }

    @Test
    fun `tar becomes archive`() = runBlocking {
        val tar = TarBuilder.build("a.txt" to "hello", "b/c.txt" to "world")
        val source = ByteArraySource(tar)
        val result = parser.parse(source, request("a.tar")) as PreviewResult.Ok
        val archive = result.descriptor as PreviewDescriptor.Archive
        assertEquals(2, archive.entries.size)
        assertEquals("b/c.txt", archive.entries[1].name)
    }

    @Test
    fun `corrupt zip falls back to binary`() = runBlocking {
        val bytes = "PK\u0003\u0004garbage".toByteArray()
        val result = parser.parse(ByteArraySource(bytes), request("a.zip"))
        assertTrue(result is PreviewResult.Degraded)
        assertTrue((result as PreviewResult.Degraded).descriptor is PreviewDescriptor.Binary)
    }

    @Test
    fun `corrupt json degrades to text`() = runBlocking {
        val result = parser.parse(ByteArraySource("{ broken".toByteArray()), request("a.json"))
        assertTrue(result is PreviewResult.Degraded)
        assertEquals(DegradeReason.Corrupt, (result as PreviewResult.Degraded).reason)
        assertTrue(result.descriptor is PreviewDescriptor.Text)
    }

    @Test
    fun `unknown text falls back to text`() = runBlocking {
        val result = parser.parse(ByteArraySource("just text".toByteArray()), request("a.unknownext"))
        assertTrue(result is PreviewResult.Ok || result is PreviewResult.Degraded)
    }
}

class ArchiveLimitsTest {

    @Test
    fun `path traversal is rejected`() {
        val bytes = Fixtures.zip("../evil.txt" to "x")
        try {
            ArchiveInspector().inspect(tempZip(bytes))
            fail("expected UnsafeArchive")
        } catch (e: UnsafeArchiveException) {
            assertTrue(e.message!!.contains("穿越"))
        }
    }

    @Test
    fun `absolute path is rejected`() {
        val bytes = Fixtures.zip("/etc/passwd" to "x")
        try {
            ArchiveInspector().inspect(tempZip(bytes))
            fail("expected UnsafeArchive")
        } catch (e: UnsafeArchiveException) {
            assertTrue(e.message!!.contains("绝对路径"))
        }
    }

    @Test
    fun `deep nesting is rejected`() {
        val name = (1..40).joinToString("/") { "d" }
        val bytes = Fixtures.zip("$name/file.txt" to "x")
        try {
            ArchiveInspector(ArchiveLimits(maxDepth = 32)).inspect(tempZip(bytes))
            fail("expected UnsafeArchive")
        } catch (e: UnsafeArchiveException) {
            assertTrue(e.message!!.contains("层级"))
        }
    }

    @Test
    fun `bomb ratio trips`() {
        val payload = "a".repeat(1024 * 1024)
        val bytes = Fixtures.zip("bomb.txt" to payload)
        try {
            ArchiveInspector(ArchiveLimits(maxRatio = 100)).inspect(tempZip(bytes))
            fail("expected UnsafeArchive")
        } catch (e: UnsafeArchiveException) {
            assertTrue(e.message!!.contains("解压比"))
        }
    }

    @Test
    fun `entry count limit trips`() {
        val bytes = Fixtures.zip(*Array(20) { "f$it.txt" to "x" })
        try {
            ArchiveInspector(ArchiveLimits(maxEntries = 10)).inspect(tempZip(bytes))
            fail("expected UnsafeArchive")
        } catch (e: UnsafeArchiveException) {
            assertTrue(e.message!!.contains("条目数"))
        }
    }

    @Test
    fun `entry list is read with sizes`() {
        val bytes = Fixtures.zip("dir/" to "", "dir/a.txt" to "hello")
        val info = ArchiveInspector().inspect(tempZip(bytes))
        assertTrue(info.entries.any { it.name == "dir/a.txt" && it.size == 5L })
    }
}

class OfficeParserTest {

    @Test
    fun `xlsx sheets shared strings and formulas`() {
        val bytes = Fixtures.zip(
            "xl/workbook.xml" to """<workbook xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets><sheet name="Sheet1" sheetId="1" r:id="rId1"/></sheets></workbook>""",
            "xl/_rels/workbook.xml.rels" to """<Relationships><Relationship Id="rId1" Target="worksheets/sheet1.xml"/></Relationships>""",
            "xl/sharedStrings.xml" to """<sst><si><t>hello</t></si><si><t>world</t></si></sst>""",
            "xl/worksheets/sheet1.xml" to """<worksheet><sheetData><row r="1"><c r="A1" t="s"><v>0</v></c><c r="B1" t="s"><v>1</v></c></row><row r="2"><c r="A2"><v>42</v></c><c r="B2"><f>A2*2</f><v>84</v></c></row></sheetData></worksheet>""",
        )
        val file = tempZip(bytes, ".xlsx")
        val sheets = XlsxParser.parse(file, ArchiveInspector())
        assertEquals(1, sheets.size)
        assertEquals("Sheet1", sheets[0].name)
        assertEquals("hello", sheets[0].rows[0][0].value)
        assertEquals("world", sheets[0].rows[0][1].value)
        assertEquals("42", sheets[0].rows[1][0].value)
        assertEquals("A2*2", sheets[0].rows[1][1].formula)
    }

    @Test
    fun `docx headings paragraphs tables`() {
        val bytes = Fixtures.zip(
            "word/document.xml" to """<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body><w:p><w:pPr><w:pStyle w:val="Heading1"/></w:pPr><w:r><w:t>Title</w:t></w:r></w:p><w:p><w:r><w:t>Hello</w:t></w:r></w:p><w:tbl><w:tr><w:tc><w:p><w:r><w:t>a</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:t>b</w:t></w:r></w:p></w:tc></w:tr></w:tbl></w:body></w:document>""",
        )
        val file = tempZip(bytes, ".docx")
        val (blocks, images) = OfficeParser.parseDocx(file, ArchiveInspector())
        val heading = blocks.filterIsInstance<com.abyss.tools.core.preview.contract.DocBlock.Heading>().first()
        assertEquals(1, heading.level)
        assertEquals("Title", heading.inlines.joinToString("") { it.text })
        assertTrue(blocks.any { it is com.abyss.tools.core.preview.contract.DocBlock.Table })
        assertTrue(images.isEmpty())
    }

    @Test
    fun `pptx slides`() {
        val bytes = Fixtures.zip(
            "ppt/slides/slide1.xml" to """<p:sld xmlns:a="drawing"><a:p><a:t>First</a:t></a:p></p:sld>""",
            "ppt/slides/slide2.xml" to """<p:sld xmlns:a="drawing"><a:p><a:t>Second</a:t></a:p></p:sld>""",
        )
        val blocks = OfficeParser.parsePptx(tempZip(bytes, ".pptx"), ArchiveInspector())
        assertEquals(2, blocks.size)
    }
}

class HashAndDumpTest {

    @Test
    fun `sha256 known vector`() {
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            Sha256.ofBytes("abc".toByteArray()),
        )
    }

    @Test
    fun `sha256 streams source`() {
        val source = ByteArraySource("abc".toByteArray())
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            Sha256.of(source),
        )
    }

    @Test
    fun `hex rows are 16 bytes per line`() {
        val bytes = ByteArray(40) { it.toByte() }
        val rows = HexDump.rows(bytes)
        assertEquals(3, rows.size)
        assertEquals(0L, rows[0].offset)
        assertEquals(16L, rows[1].offset)
        assertTrue(rows[0].ascii.startsWith("."))
    }

    @Test
    fun `pdf probe reads header`() {
        val info = PdfProbe.probe(ByteArraySource("%PDF-1.7\n%%EOF".toByteArray()))
        assertEquals("1.7", info.version)
    }
}

class SvgParserTest {

    @Test
    fun `rect and circle are parsed`() {
        val scene = SvgParser.parse(
            """<svg xmlns="http://www.w3.org/2000/svg" width="10" height="10"><rect x="1" y="2" width="3" height="4" fill="#ff0000"/><circle cx="5" cy="5" r="2"/></svg>""",
        )
        assertEquals(2, scene.shapes.size)
        assertEquals(10f, scene.width)
    }

    @Test
    fun `path commands are converted`() {
        val commands = SvgParser.parsePath("M0 0 L10 0 L10 10 Z")
        assertNotNull(commands)
        assertEquals(4, commands!!.size)
    }

    @Test
    fun `colors are parsed`() {
        assertEquals(0xFFFF0000, SvgParser.parseColor("#ff0000"))
        assertEquals(0xFF000000, SvgParser.parseColor("black"))
        assertEquals(null, SvgParser.parseColor("none"))
    }

    @Test
    fun `svg doctype is rejected`() {
        try {
            SvgParser.parse("<!DOCTYPE svg [<!ENTITY x SYSTEM 'file:///etc/passwd'>]><svg/>")
            fail("expected UnsafeXml")
        } catch (e: com.abyss.tools.core.preview.contract.UnsafeXmlException) {
            assertTrue(e.message!!.isNotEmpty())
        }
    }
}
