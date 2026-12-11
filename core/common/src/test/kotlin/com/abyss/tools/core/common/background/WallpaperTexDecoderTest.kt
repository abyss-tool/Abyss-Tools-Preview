package com.abyss.tools.core.common.background

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * N-BG-011 · TEX header / payload decoder regression suite.
 *
 * Fixtures are synthetic except the ETC2 and LZ4 vectors, which are copied from
 * the MIT-licensed mpkg-convert project and were cross-checked there against a
 * reference decoder.
 */
class WallpaperTexDecoderTest {

    // ── Builders ─────────────────────────────────────────────────────

    private fun i32(v: Int): ByteArray =
        ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array()

    private fun cstr(value: String): ByteArray =
        value.toByteArray(Charsets.US_ASCII) + byteArrayOf(0)

    private fun texV5(
        format: Int = 0,
        flags: Int = 0,
        imageWidth: Int = 2,
        imageHeight: Int = 2,
        mipWidth: Int = imageWidth,
        mipHeight: Int = imageHeight,
        payload: ByteArray,
        container: Int = 1,
        imageFormat: Int = -1,
        containerVideo: Boolean = false,
        lz4: Boolean = false,
        decompressedSize: Int = payload.size,
        mobileLayout: Boolean = false,
        forceV4: Boolean = false,
    ): ByteArray {
        val out = ArrayList<Byte>()
        fun add(vararg bs: ByteArray) = bs.forEach { out.addAll(it.toList()) }
        add(cstr("TEXV0005"), cstr("TEXI0001"))
        add(i32(format), i32(flags), i32(imageWidth), i32(imageHeight))
        add(i32(imageWidth), i32(imageHeight), i32(0))
        add(cstr("TEXB000$container"), i32(1))
        var effective = container
        when (container) {
            3 -> add(i32(imageFormat))
            4 -> {
                val extension = containerVideo || forceV4
                add(i32(imageFormat), i32(if (extension) 1 else 0))
                if (mobileLayout || !extension) effective = 3
            }
        }
        add(i32(1)) // mip count
        when (effective) {
            1 -> add(i32(mipWidth), i32(mipHeight), i32(payload.size))
            2, 3 -> add(
                i32(mipWidth), i32(mipHeight), i32(if (lz4) 1 else 0),
                i32(decompressedSize), i32(payload.size),
            )
            4 -> {
                add(i32(1), i32(2), cstr("p"), i32(1))
                add(
                    i32(mipWidth), i32(mipHeight), i32(if (lz4) 1 else 0),
                    i32(decompressedSize), i32(payload.size),
                )
            }
        }
        add(payload)
        return out.toByteArray()
    }

    private fun texV4(
        format: Int,
        width: Int,
        height: Int,
        payload: ByteArray,
    ): ByteArray {
        val out = ArrayList<Byte>()
        fun add(vararg bs: ByteArray) = bs.forEach { out.addAll(it.toList()) }
        add(cstr("TEXV0004"))
        add(i32(format), i32(0), i32(width), i32(height), i32(width), i32(height))
        add(i32(1), i32(width), i32(height), i32(payload.size), payload)
        return out.toByteArray()
    }

    private fun parse(bytes: ByteArray, mobile: Boolean = false) =
        WallpaperTexDecoder.parseHeader(bytes, bytes.size, mobile).getOrThrow()

    // ── Header + pixels ──────────────────────────────────────────────

    @Test
    fun `RGBA8888 header and pixels decode`() {
        val payload = ByteArray(2 * 2 * 4) { it.toByte() }
        val bytes = texV5(payload = payload)
        val h = parse(bytes)
        assertEquals(0, h.texFormat)
        assertEquals(2, h.width)
        assertEquals(2, h.height)
        assertFalse(h.isVideo)
        val image = WallpaperTexDecoder.decodeImage(bytes, h).getOrThrow()
            as WallpaperTexDecoder.TexImage.Rgba
        assertArrayEquals(payload, image.bytes)
    }

    @Test
    fun `DXT1 solid red decodes`() {
        val block = byteArrayOf(
            0x00, 0xF8.toByte(), 0x00, 0xF8.toByte(),
            0x00, 0x00, 0x00, 0x00,
        )
        val bytes = texV5(
            format = 7, imageWidth = 4, imageHeight = 4, payload = block,
        )
        val image = WallpaperTexDecoder.decodeImage(bytes, parse(bytes)).getOrThrow()
            as WallpaperTexDecoder.TexImage.Rgba
        assertEquals(4 * 4 * 4, image.bytes.size)
        for (i in 0 until 16) {
            assertEquals("R@$i", 255, image.bytes[4 * i].toInt() and 0xFF)
            assertEquals("G@$i", 0, image.bytes[4 * i + 1].toInt() and 0xFF)
            assertEquals("B@$i", 0, image.bytes[4 * i + 2].toInt() and 0xFF)
            assertEquals("A@$i", 255, image.bytes[4 * i + 3].toInt() and 0xFF)
        }
    }

    @Test
    fun `ETC2 vectors match reference`() {
        val blocks = res("selftest_blocks.bin")
        val expected = res("selftest_expected.bin")
        val bytes = texV5(
            format = WallpaperTexDecoder.TEX_FORMAT_ETC2_EAC,
            imageWidth = 4,
            imageHeight = 4,
            payload = blocks.copyOfRange(0, 16),
        )
        val image = WallpaperTexDecoder.decodeImage(bytes, parse(bytes)).getOrThrow()
            as WallpaperTexDecoder.TexImage.Rgba
        assertArrayEquals(expected.copyOfRange(0, 64), image.bytes)
    }

    @Test
    fun `TEXV0004 legacy raw texture decodes`() {
        val payload = ByteArray(2 * 2 * 4)
        val bytes = texV4(format = 0, width = 2, height = 2, payload = payload)
        val h = parse(bytes)
        assertEquals("TEXV0004", h.containerVersion)
        val image = WallpaperTexDecoder.decodeImage(bytes, h).getOrThrow()
            as WallpaperTexDecoder.TexImage.Rgba
        assertEquals(16, image.bytes.size)
    }

    @Test
    fun `LZ4 compressed mip decodes`() {
        val raw = ByteArray(16) { (it * 7).toByte() }
        val compressed = literalOnlyLz4(raw)
        val bytes = texV5(
            payload = compressed,
            container = 3,
            lz4 = true,
            decompressedSize = raw.size,
        )
        val h = parse(bytes)
        assertTrue(h.isLz4)
        val image = WallpaperTexDecoder.decodeImage(bytes, h).getOrThrow()
            as WallpaperTexDecoder.TexImage.Rgba
        assertArrayEquals(raw, image.bytes)
    }

    @Test
    fun `embedded PNG payload stays encoded`() {
        val png = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3,
        )
        val bytes = texV5(
            payload = png,
            container = 3,
            imageFormat = 13,
        )
        val image = WallpaperTexDecoder.decodeImage(bytes, parse(bytes)).getOrThrow()
            as WallpaperTexDecoder.TexImage.Encoded
        assertEquals("png", image.extension)
        assertEquals("image/png", image.mime)
        assertArrayEquals(png, image.bytes)
    }

    @Test
    fun `TEXB0004 extended image payload uses v4 record`() {
        val png = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 4, 5,
        )
        val bytes = texV5(
            payload = png,
            container = 4,
            imageFormat = 13,
            forceV4 = true,
        )
        val h = parse(bytes)
        assertEquals("TEXB0004", h.containerVersion)
        val image = WallpaperTexDecoder.decodeImage(bytes, h).getOrThrow()
            as WallpaperTexDecoder.TexImage.Encoded
        assertArrayEquals(png, image.bytes)
    }

    @Test
    fun `video texture exposes payload range for streaming`() {
        val fakeMp4 = ByteArray(24).also {
            "ftypisom".toByteArray(Charsets.US_ASCII).copyInto(it, 4)
        }
        val bytes = texV5(
            flags = 32,
            imageWidth = 1920,
            imageHeight = 1080,
            mipWidth = 1920,
            mipHeight = 1080,
            payload = fakeMp4,
        )
        val h = parse(bytes)
        assertTrue(h.isVideo)
        assertEquals(fakeMp4.size, h.payloadSize)
        assertTrue(WallpaperTexDecoder.looksLikeMp4(bytes.copyOfRange(h.payloadOffset, bytes.size)))
    }

    // ── Upstream LZ4 / ETC2 guard vectors ────────────────────────────

    @Test
    fun `LZ4 reference vectors decode`() {
        var count = 0
        res("lz4_cases.txt").toString(Charsets.UTF_8).lineSequence().forEach { line ->
            val t = line.trim()
            if (t.isEmpty() || t.startsWith("#")) return@forEach
            val parts = t.split("\t")
            if (parts.size < 3 || parts[2].isEmpty()) return@forEach
            val compressed = unhex(parts[1])
            val expected = unhex(parts[2])
            val actual = Lz4BlockDecoder.decompressToByteArray(
                ByteArrayInputStream(compressed),
                expected.size.toLong(),
            )
            assertArrayEquals(parts[0], expected, actual)
            count++
        }
        assertTrue(count > 0)
    }

    private fun literalOnlyLz4(raw: ByteArray): ByteArray {
        val out = ArrayList<Byte>()
        if (raw.size < 15) {
            out += ((raw.size shl 4) and 0xF0).toByte()
        } else {
            out += 0xF0.toByte()
            var remain = raw.size - 15
            while (remain >= 255) {
                out += 0xFF.toByte()
                remain -= 255
            }
            out += remain.toByte()
        }
        raw.forEach { out += it }
        return out.toByteArray()
    }

    private fun unhex(s: String): ByteArray {
        require(s.length % 2 == 0)
        return ByteArray(s.length / 2) { i ->
            ((Character.digit(s[2 * i], 16) shl 4) or Character.digit(s[2 * i + 1], 16)).toByte()
        }
    }

    private fun res(name: String): ByteArray =
        javaClass.classLoader!!.getResourceAsStream("background/$name")
            ?.readBytes()
            ?: error("missing test resource background/$name")
}
