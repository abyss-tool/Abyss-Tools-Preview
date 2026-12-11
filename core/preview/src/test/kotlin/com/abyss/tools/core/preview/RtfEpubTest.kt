package com.abyss.tools.core.preview

import com.abyss.tools.core.preview.contract.PreviewDescriptor
import com.abyss.tools.core.preview.contract.PreviewResult
import com.abyss.tools.core.preview.parser.ArchiveInspector
import com.abyss.tools.core.preview.parser.EpubInspector
import com.abyss.tools.core.preview.parser.RtfTextExtractor
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RtfExtractorTest {

    @Test
    fun `control words are stripped and par becomes newline`() {
        val rtf = """{\rtf1\ansi Hello \b world\b0 \par {\fonttbl\f0 Arial;}second line}"""
        val text = RtfTextExtractor.extract(rtf.toByteArray())
        assertEquals("Hello world\nsecond line", text)
    }

    @Test
    fun `unicode escapes are decoded`() {
        val rtf = """{\rtf1 A\u65?B}"""
        assertEquals("AAB", RtfTextExtractor.extract(rtf.toByteArray()))
    }

    @Test
    fun `hex escapes are decoded`() {
        val rtf = """{\rtf1 A\'42C}"""
        assertEquals("ABC", RtfTextExtractor.extract(rtf.toByteArray()))
    }

    @Test
    fun `discardable destination groups are skipped`() {
        val rtf = """{\rtf1 {\*\generator Abyss 1.0}visible}"""
        assertEquals("visible", RtfTextExtractor.extract(rtf.toByteArray()))
    }

    @Test
    fun `escaped braces survive`() {
        val rtf = """{\rtf1 a\{b\}}"""
        assertEquals("a{b}", RtfTextExtractor.extract(rtf.toByteArray()))
    }
}

class EpubInspectorTest {

    private fun epubBytes(): ByteArray = Fixtures.zip(
        "META-INF/container.xml" to
            """<container><rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles></container>""",
        "OEBPS/content.opf" to
            """<package xmlns:dc="http://purl.org/dc/elements/1.1/">
               <metadata><dc:title>Demo Book</dc:title><dc:creator>Abyss</dc:creator></metadata>
               <manifest>
                 <item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/>
                 <item id="c1" href="ch1.xhtml" media-type="application/xhtml+xml"/>
                 <item id="c2" href="ch2.xhtml" media-type="application/xhtml+xml"/>
               </manifest>
               <spine toc="ncx"><itemref idref="c1"/><itemref idref="c2"/></spine>
               </package>""",
        "OEBPS/toc.ncx" to
            """<ncx><navMap>
               <navPoint id="n1"><navLabel><text>Chapter One</text></navLabel><content src="ch1.xhtml"/></navPoint>
               </navMap></ncx>""",
        "OEBPS/ch1.xhtml" to "<html><body><p>first</p></body></html>",
        "OEBPS/ch2.xhtml" to "<html><body><p>second</p></body></html>",
    )

    @Test
    fun `epub book info is extracted`() {
        val file = java.io.File.createTempFile("preview", ".epub")
        file.writeBytes(epubBytes())
        file.deleteOnExit()
        val book = EpubInspector.inspect(file, ArchiveInspector())
        assertEquals("Demo Book", book.title)
        assertEquals("Abyss", book.author)
        assertEquals(2, book.chapters.size)
        assertEquals("Chapter One", book.chapters[0].label)
        assertEquals("ch2.xhtml", book.chapters[1].href)
    }

    @Test
    fun `epub routes to document descriptor`() = runBlocking {
        val file = java.io.File.createTempFile("preview", ".epub")
        file.writeBytes(epubBytes())
        file.deleteOnExit()
        val parser = com.abyss.tools.core.preview.parser.PreviewParser()
        val result = parser.parse(
            com.abyss.tools.core.preview.contract.FileSource(file),
            com.abyss.tools.core.preview.contract.PreviewRequest(
                uri = "mem://a.epub",
                displayName = "a.epub",
            ),
        )
        assertTrue(result is PreviewResult.Ok)
        val doc = (result as PreviewResult.Ok).descriptor as PreviewDescriptor.Document
        assertEquals(com.abyss.tools.core.preview.contract.DocKind.Epub, doc.kind)
        assertTrue(doc.blocks.any { it is com.abyss.tools.core.preview.contract.DocBlock.ListBlock })
    }

    @Test
    fun `rtf routes to text descriptor`() = runBlocking {
        val source = com.abyss.tools.core.preview.contract.ByteArraySource(
            """{\rtf1\ansi Hello \par world}""".toByteArray(),
        )
        val parser = com.abyss.tools.core.preview.parser.PreviewParser()
        val result = parser.parse(
            source,
            com.abyss.tools.core.preview.contract.PreviewRequest(
                uri = "mem://a.rtf",
                displayName = "a.rtf",
            ),
        )
        assertTrue(result is PreviewResult.Ok)
        val text = (result as PreviewResult.Ok).descriptor as PreviewDescriptor.Text
        assertEquals("Hello\nworld", text.lines.joinToString("\n"))
    }
}
