package com.abyss.tools.feature.downloader.engine

import java.io.IOException
import java.net.URLDecoder

/**
 * N-DL-001 FR-002 —— 探测（上游 FR-GEN-03 同构）。
 *
 * 以 `Range: bytes=0-524287`（512 KiB 探测片）探测源，产出：
 * 总长（Content-Range 的 total 段 / 200 时的 Content-Length）、
 * Range 支持与否（206 才认，Accept-Ranges 头仅作旁证 —— fail-closed：
 * 声明了却给不出 206 的源按不支持处理，绝不静默按多线程跑）、
 * ETag / Last-Modified（If-Range 依据，FR-006）、
 * 建议文件名（Content-Disposition filename* RFC 5987 > filename > URL 末段）。
 */
object RangeProbe {

    /** 探测片 512 KiB - 1（Range 0..524287 恰好 512 KiB）。 */
    const val PROBE_END: Long = 524287L

    data class ProbeResult(
        val totalBytes: Long,
        /** true = 206 实证支持 Range（可多线程 / 可续传）。 */
        val ranged: Boolean,
        val etag: String?,
        val lastModified: String?,
        val suggestedName: String?,
        /** 旁证：响应头是否声明 Accept-Ranges: bytes。 */
        val declaresAcceptRanges: Boolean,
    )

    /** 探测一个源（IO 异常 / 4xx-5xx 原样抛出，由调用方分类）。 */
    fun probe(transport: HttpRangeTransport, url: String): ProbeResult {
        transport.get(url, 0L, PROBE_END, ifRange = null).use { resp ->
            val etag = resp.etag()
            val lastModified = resp.lastModified()
            val declares = resp.acceptRanges()
            val name = parseSuggestedName(resp.contentDisposition(), url)
            return when (resp.statusCode) {
                206 -> {
                    // 206 必须带可解析的 Content-Range total；缺失即 fail-closed
                    // 拒收（上游 AC 口径：不猜总长）。
                    val total = resp.contentRangeTotal()
                    if (total <= 0L) {
                        throw IOException("206 无 Content-Range 总长")
                    }
                    ProbeResult(total, ranged = true, etag, lastModified, name, declares)
                }
                200 -> {
                    // 对 Range 请求回 200 = 服务端忽略 Range（或内容变了）——
                    // 按「不支持 Range」降级单连接，总长取 Content-Length。
                    val total = resp.contentLength()
                    if (total <= 0L) {
                        throw IOException("200 无 Content-Length 总长")
                    }
                    ProbeResult(total, ranged = false, etag, lastModified, name, declares)
                }
                else -> throw DownloadTransportException(
                    kind = kindOf(resp.statusCode),
                    statusCode = resp.statusCode,
                    message = "探测失败 HTTP ${resp.statusCode}",
                )
            }
        }
    }

    /** HTTP 状态码 → 错误分类（上游 FR-DL-05 分层）。 */
    fun kindOf(statusCode: Int): DownloadErrorKind = when (statusCode) {
        416 -> DownloadErrorKind.LENGTH_MISMATCH
        403 -> DownloadErrorKind.FORBIDDEN
        401, 404, 410 -> DownloadErrorKind.FATAL_STATUS
        else -> DownloadErrorKind.CONNECT
    }

    /**
     * 建议文件名：`filename*=UTF-8''%E4%B8%AD`（RFC 5987，中文名直出）
     * > `filename="..."` > URL 末段（去查询串，URL 解码）。
     */
    fun parseSuggestedName(disposition: String?, url: String): String? {
        disposition?.let { raw ->
            parseFilenameStar(raw)?.let { return it }
            parsePlainFilename(raw)?.let { return it }
        }
        return nameFromUrl(url)
    }

    /** `filename*=UTF-8''%E4%B8%AD%E6%96%87.zip` → `中文.zip`（charset 段只认 UTF-8，其余拒绝）。 */
    fun parseFilenameStar(disposition: String): String? {
        val idx = disposition.indexOf("filename*")
        if (idx < 0) return null
        val value = disposition.substring(idx + "filename*".length)
            .substringBefore(';')
            .trim()
            .removePrefix("=")
            .trim('"', ' ')
        // 形如 UTF-8''%E4%B8%AD —— charset 与值之间以 '' 分隔
        val split = value.split("''", limit = 2)
        if (split.size != 2) return null
        val charset = split[0].uppercase()
        if (charset != "UTF-8") return null
        return runCatching { URLDecoder.decode(split[1], "UTF-8") }.getOrNull()
    }

    /** `filename="abc.zip"` / `filename=abc.zip` → `abc.zip`（引号剥离）。 */
    fun parsePlainFilename(disposition: String): String? {
        val idx = disposition.indexOf("filename")
        if (idx < 0 || disposition.startsWith("filename*", idx)) return null
        val value = disposition.substring(idx + "filename".length)
            .substringBefore(';')
            .trim()
            .removePrefix("=")
            .trim()
        return value.removeSurrounding("\"").takeIf { it.isNotBlank() }
    }

    /** URL 末段（去 query / fragment，百分号解码；空白 / 无名 → null）。 */
    fun nameFromUrl(url: String): String? {
        val path = url.substringBefore('?').substringBefore('#')
        val last = path.substringAfterLast('/')
        if (last.isBlank()) return null
        val decoded = runCatching { URLDecoder.decode(last, "UTF-8") }.getOrDefault(last)
        return decoded.takeIf { it.isNotBlank() && it.length <= 255 }
    }
}
