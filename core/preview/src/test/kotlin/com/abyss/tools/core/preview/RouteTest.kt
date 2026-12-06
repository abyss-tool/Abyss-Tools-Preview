package com.abyss.tools.core.preview

import com.abyss.tools.core.preview.contract.FormatSignal
import com.abyss.tools.core.preview.contract.MagicInfo
import com.abyss.tools.core.preview.route.MagicTable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** 测试夹具：构造 zip / 信号。 */
object Fixtures {

    fun zip(vararg entries: Pair<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for ((name, content) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray())
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    fun signal(
        head: ByteArray,
        magic: MagicInfo? = MagicTable.match(head),
        mime: String? = null,
        ext: String? = null,
        decodable: Boolean = false,
    ) = FormatSignal(
        head = head,
        magic = magic,
        mime = mime,
        extension = ext,
        textProbe = com.abyss.tools.core.preview.contract.TextProbe(decodable, if (decodable) 1f else 0f, 1, "UTF-8"),
        fileName = null,
    )
}

class MagicTableTest {

    @Test
    fun `png signature is recognized`() {
        val head = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) + ByteArray(8)
        assertEquals("PNG", MagicTable.match(head)?.name)
    }

    @Test
    fun `zip signature is recognized`() {
        val head = byteArrayOf(0x50, 0x4B, 0x03, 0x04) + ByteArray(8)
        assertEquals("ZIP", MagicTable.match(head)?.name)
    }

    @Test
    fun `pdf signature is recognized`() {
        val head = "%PDF-1.7".toByteArray()
        assertEquals("PDF", MagicTable.match(head)?.name)
    }

    @Test
    fun `dex signature is recognized`() {
        val head = "dex\n035\u0000".toByteArray()
        assertEquals("DEX", MagicTable.match(head)?.name)
    }

    @Test
    fun `unknown bytes have no magic`() {
        assertNull(MagicTable.match(ByteArray(64) { 0x55 }))
    }

    @Test
    fun `table has at least 40 signatures`() {
        assertTrue(MagicTable.size >= 40)
    }

    @Test
    fun `multi part signature webp`() {
        val head = "RIFF".toByteArray() + ByteArray(4) + "WEBP".toByteArray() + ByteArray(8)
        assertEquals("WEBP", MagicTable.match(head)?.name)
    }
}

class MimeNormalizerTest {

    @Test
    fun `ooxml aliases collapse to sheet family`() {
        val mime = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        assertEquals(
            "application/vnd.abyss.sheet",
            com.abyss.tools.core.preview.route.MimeNormalizer.normalize(mime),
        )
        assertTrue(com.abyss.tools.core.preview.route.MimeNormalizer.isSheet(mime))
    }

    @Test
    fun `octet stream is opaque`() {
        assertTrue(com.abyss.tools.core.preview.route.MimeNormalizer.isOpaque("application/octet-stream"))
        assertTrue(com.abyss.tools.core.preview.route.MimeNormalizer.isOpaque(null))
    }

    @Test
    fun `parameters are stripped`() {
        assertEquals("text/html", com.abyss.tools.core.preview.route.MimeNormalizer.normalize("text/html; charset=utf-8"))
    }

    @Test
    fun `apk alias`() {
        assertTrue(
            com.abyss.tools.core.preview.route.MimeNormalizer.normalize("application/vnd.android.package-archive")
                == "application/vnd.abyss.apk",
        )
    }
}

class ExtensionTableTest {

    @Test
    fun `extension extraction`() {
        assertEquals("kt", com.abyss.tools.core.preview.route.ExtensionTable.extensionOf("a/b/c.Demo.kt"))
        assertNull(com.abyss.tools.core.preview.route.ExtensionTable.extensionOf("noext"))
        assertNull(com.abyss.tools.core.preview.route.ExtensionTable.extensionOf(".hidden"))
    }

    @Test
    fun `code family`() {
        assertEquals(
            com.abyss.tools.core.preview.route.FormatFamily.Code,
            com.abyss.tools.core.preview.route.ExtensionTable.familyOf("Main.kt"),
        )
        assertEquals(
            com.abyss.tools.core.preview.route.FormatFamily.Xml,
            com.abyss.tools.core.preview.route.ExtensionTable.familyOf("a.xml"),
        )
    }

    @Test
    fun `language mapping`() {
        assertEquals("kotlin", com.abyss.tools.core.preview.route.ExtensionTable.languageOf("A.kt"))
        assertEquals("python", com.abyss.tools.core.preview.route.ExtensionTable.languageOf("a.py"))
        assertNull(com.abyss.tools.core.preview.route.ExtensionTable.languageOf("a.unknown"))
    }
}

class PreviewRouterTest {

    private val registry = com.abyss.tools.core.preview.contract.ParserRegistry(
        com.abyss.tools.core.preview.parser.BuiltinParsers.all,
    )
    private val router = com.abyss.tools.core.preview.route.PreviewRouter(registry)

    @Test
    fun `xlsx wins over generic zip`() {
        val bytes = Fixtures.zip("xl/workbook.xml" to "<workbook/>")
        val signal = Fixtures.signal(bytes, mime = null, ext = "xlsx")
        val decision = router.resolve(signal)
        assertEquals("xlsx", decision.key)
    }

    @Test
    fun `apk wins over zip`() {
        val bytes = Fixtures.zip("AndroidManifest.xml" to "x")
        val signal = Fixtures.signal(bytes, ext = "apk")
        assertEquals("apk", router.resolve(signal).key)
    }

    @Test
    fun `plain zip falls back to archive`() {
        val bytes = Fixtures.zip("a.txt" to "hello")
        val signal = Fixtures.signal(bytes, ext = "zip")
        assertEquals("archive", router.resolve(signal).key)
    }

    @Test
    fun `conflict is reported`() {
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) + ByteArray(8)
        val signal = Fixtures.signal(png, ext = "jpg")
        assertTrue(router.conflicts(signal).isNotEmpty())
    }

    @Test
    fun `markdown routes by extension`() {
        val signal = Fixtures.signal("# hi".toByteArray(), magic = null, ext = "md", decodable = true)
        assertEquals("markdown", router.resolve(signal).key)
    }
}

class ParserRegistryTest {

    private class Fake(
        override val key: String,
        override val priority: Int,
        private val match: com.abyss.tools.core.preview.contract.Match,
    ) : com.abyss.tools.core.preview.contract.FormatParser {
        override fun supports(signal: FormatSignal) = match
        override suspend fun parse(
            source: com.abyss.tools.core.preview.contract.Source,
            request: com.abyss.tools.core.preview.contract.PreviewRequest,
        ) = com.abyss.tools.core.preview.contract.PreviewResult.Failed(
            com.abyss.tools.core.preview.contract.DegradeReason.Unsupported,
            com.abyss.tools.core.preview.contract.FallbackKind.None,
        )
    }

    @Test
    fun `higher priority wins among exact matches`() {
        val registry = com.abyss.tools.core.preview.contract.ParserRegistry(
            listOf(
                Fake("low", 100, com.abyss.tools.core.preview.contract.Match.Exact),
                Fake("high", 200, com.abyss.tools.core.preview.contract.Match.Exact),
            ),
        )
        assertEquals("high", registry.resolve(Fixtures.signal(ByteArray(4)))?.key)
    }

    @Test
    fun `tie breaks by key alphabetical`() {
        val registry = com.abyss.tools.core.preview.contract.ParserRegistry(
            listOf(
                Fake("b", 100, com.abyss.tools.core.preview.contract.Match.Exact),
                Fake("a", 100, com.abyss.tools.core.preview.contract.Match.Exact),
            ),
        )
        assertEquals("a", registry.resolve(Fixtures.signal(ByteArray(4)))?.key)
    }

    @Test
    fun `override replaces same key`() {
        val base = Fake("pdf", 220, com.abyss.tools.core.preview.contract.Match.Exact)
        val custom = Fake("pdf", 400, com.abyss.tools.core.preview.contract.Match.Exact)
        val registry = com.abyss.tools.core.preview.contract.ParserRegistry(listOf(base)) + listOf(custom)
        assertNotNull(registry.byKey("pdf"))
        assertEquals(1, registry.all.count { it.key == "pdf" })
    }

    @Test
    fun `hint forces parser`() {
        val registry = com.abyss.tools.core.preview.contract.ParserRegistry(
            com.abyss.tools.core.preview.parser.BuiltinParsers.all,
        )
        val signal = Fixtures.signal(ByteArray(64), magic = null)
        val forced = registry.resolve(signal, com.abyss.tools.core.preview.contract.PreviewHint.Text)
        assertEquals("text", forced?.key)
    }
}
