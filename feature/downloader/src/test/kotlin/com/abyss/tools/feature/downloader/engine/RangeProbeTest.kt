package com.abyss.tools.feature.downloader.engine

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** N-DL-001 FR-002 —— 探测解析矩阵（206 / 200 / filename* RFC 5987 / fail-closed）。 */
class RangeProbeTest {

    /** 可编程伪传输：按 URL 决定响应形态。 */
    private class ScriptedTransport(
        private val respond: (String) -> HttpRangeResponse,
    ) : HttpRangeTransport {
        override fun get(
            url: String,
            rangeStart: Long?,
            rangeEndInclusive: Long?,
            ifRange: String?,
        ): HttpRangeResponse = respond(url)
    }

    private fun response(
        code: Int,
        body: ByteArray = ByteArray(0),
        headers: Map<String, String> = emptyMap(),
    ): HttpRangeResponse = HttpRangeResponse(
        statusCode = code,
        // 键统一小写（与真实 HttpURLConnection headerFields 消费口径一致）
        headers = headers.mapKeys { (k, _) -> k.lowercase() }.mapValues { (_, v) -> listOf(v) },
        body = ByteArrayInputStream(body),
    )

    @Test
    fun `206 命中解析总长与验收头`() {
        val transport = ScriptedTransport {
            response(
                206,
                headers = mapOf(
                    "Content-Range" to "bytes 0-524287/1048576",
                    "Accept-Ranges" to "bytes",
                    "ETag" to "\"v1\"",
                    "Last-Modified" to "Wed, 08 Dec 2026 00:00:00 GMT",
                ),
            )
        }
        val result = RangeProbe.probe(transport, "https://example.com/a.zip")
        assertTrue(result.ranged)
        assertEquals(1048576L, result.totalBytes)
        assertEquals("\"v1\"", result.etag)
        assertEquals("Wed, 08 Dec 2026 00:00:00 GMT", result.lastModified)
        assertTrue(result.declaresAcceptRanges)
    }

    @Test
    fun `200 降级单连接按 Content-Length 取总长`() {
        val transport = ScriptedTransport {
            response(
                200,
                body = ByteArray(1024),
                headers = mapOf("Content-Length" to "1024"),
            )
        }
        val result = RangeProbe.probe(transport, "https://example.com/a.bin")
        assertEquals(false, result.ranged)
        assertEquals(1024L, result.totalBytes)
    }

    @Test
    fun `206 缺 Content-Range 总长 fail-closed 拒收`() {
        val transport = ScriptedTransport {
            response(206, headers = mapOf("Content-Length" to "100"))
        }
        var failed = false
        try {
            RangeProbe.probe(transport, "https://example.com/a.zip")
        } catch (e: IOException) {
            failed = true
        }
        assertTrue(failed)
    }

    @Test
    fun `200 缺 Content-Length fail-closed 拒收`() {
        val transport = ScriptedTransport { response(200) }
        var failed = false
        try {
            RangeProbe.probe(transport, "https://example.com/a.zip")
        } catch (e: IOException) {
            failed = true
        }
        assertTrue(failed)
    }

    @Test
    fun `404 映射为致命状态错误`() {
        val transport = ScriptedTransport { response(404) }
        var caught: DownloadTransportException? = null
        try {
            RangeProbe.probe(transport, "https://example.com/gone.zip")
        } catch (e: DownloadTransportException) {
            caught = e
        }
        assertEquals(DownloadErrorKind.FATAL_STATUS, caught?.kind)
        assertEquals(404, caught?.statusCode)
    }

    @Test
    fun `416 映射为总长不一致错误`() {
        val transport = ScriptedTransport { response(416) }
        var caught: DownloadTransportException? = null
        try {
            RangeProbe.probe(transport, "https://example.com/x.zip")
        } catch (e: DownloadTransportException) {
            caught = e
        }
        assertEquals(DownloadErrorKind.LENGTH_MISMATCH, caught?.kind)
    }

    // ── 建议文件名解析 ─────────────────────────────────────────────────

    @Test
    fun `filename* RFC 5987 中文直出`() {
        val name = RangeProbe.parseFilenameStar(
            "attachment; filename=\"fallback.zip\"; filename*=UTF-8''%E4%B8%AD%E6%96%87%E5%8C%85.zip",
        )
        assertEquals("中文包.zip", name)
    }

    @Test
    fun `filename* 非 UTF-8 charset 拒绝回落`() {
        val name = RangeProbe.parseFilenameStar("attachment; filename*=ISO-8859-1''caf%C3%A9.zip")
        assertNull(name)
    }

    @Test
    fun `plain filename 引号剥离`() {
        assertEquals(
            "app-release.apk",
            RangeProbe.parsePlainFilename("attachment; filename=\"app-release.apk\""),
        )
    }

    @Test
    fun `filename* 优先于 filename 与 URL 末段`() {
        val transport = ScriptedTransport {
            response(
                206,
                headers = mapOf(
                    "Content-Range" to "bytes 0-0/10",
                    "Content-Disposition" to "attachment; filename=\"fallback.zip\"; filename*=UTF-8''%E7%9C%9F%E5%90%8D.bin",
                ),
            )
        }
        val result = RangeProbe.probe(transport, "https://example.com/from-url.zip")
        assertEquals("真名.bin", result.suggestedName)
    }

    @Test
    fun `无 disposition 回落 URL 末段并去查询串`() {
        val transport = ScriptedTransport {
            response(206, headers = mapOf("Content-Range" to "bytes 0-0/10"))
        }
        val result = RangeProbe.probe(transport, "https://example.com/files/my%20file.zip?token=abc")
        assertEquals("my file.zip", result.suggestedName)
    }

    @Test
    fun `URL 无末段时建议名为空`() {
        val transport = ScriptedTransport {
            response(206, headers = mapOf("Content-Range" to "bytes 0-0/10"))
        }
        val result = RangeProbe.probe(transport, "https://example.com/")
        assertNull(result.suggestedName)
    }

    // ── 响应头辅助口径 ─────────────────────────────────────────────────

    @Test
    fun `contentRangeTotal 坏格式返回负一`() {
        val resp = response(206, headers = mapOf("Content-Range" to "bytes 0-99/"))
        assertEquals(-1L, resp.contentRangeTotal())
        val ok = response(206, headers = mapOf("Content-Range" to "bytes 0-99/1234"))
        assertEquals(1234L, ok.contentRangeTotal())
    }

    @Test
    fun `响应头大小写不敏感`() {
        val resp = HttpRangeResponse(
            statusCode = 206,
            headers = mapOf("etag" to listOf("\"e1\""), "accept-ranges" to listOf("bytes")),
            body = object : InputStream() {
                override fun read() = -1
            },
        )
        assertEquals("\"e1\"", resp.etag())
        assertTrue(resp.acceptRanges())
        assertTrue(resp.isRangedHit())
    }
}
