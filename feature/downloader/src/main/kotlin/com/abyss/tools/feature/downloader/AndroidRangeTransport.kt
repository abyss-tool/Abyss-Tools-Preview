package com.abyss.tools.feature.downloader

import com.abyss.tools.feature.downloader.engine.HttpRangeResponse
import com.abyss.tools.feature.downloader.engine.HttpRangeTransport
import java.io.ByteArrayInputStream
import java.io.FilterInputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * N-DL-001 FR-015 —— Android 传输实现（HttpURLConnection）。
 *
 * 安全默认：**系统默认证书校验，不提供任何「信任所有证书」开关**
 * （上游 FR-SEC-01 Android 口径；全仓零自定义 SSLSocketFactory /
 * HostnameVerifier）。HTTP 明文 URL 允许（用户显式输入的直链，与浏览器
 * 同语义），页面徽标如实标注。
 *
 * 取消语义：body 的 close() 同时 disconnect() —— 在途阻塞读立即断连
 * 抛 IO，引擎读循环据此退出（不依赖协程取消时序）。
 */
class AndroidRangeTransport(
    private val userAgent: String,
) : HttpRangeTransport {

    override fun get(
        url: String,
        rangeStart: Long?,
        rangeEndInclusive: Long?,
        ifRange: String?,
    ): HttpRangeResponse {
        val conn = open(url)
        try {
            if (rangeStart != null) {
                conn.addRequestProperty("Range", "bytes=$rangeStart-${rangeEndInclusive ?: ""}")
            }
            if (ifRange != null) {
                conn.addRequestProperty("If-Range", ifRange)
            }
            val code = conn.responseCode
            val headers = HashMap<String, List<String>>()
            conn.headerFields.forEach { (k, v) ->
                if (k != null) headers[k.lowercase()] = v
            }
            val raw: InputStream? = if (code in 200..399) conn.inputStream else conn.errorStream
            // close() = 关流 + 断连（取消在途请求的可靠通道）
            val body = object : FilterInputStream(raw ?: ByteArrayInputStream(ByteArray(0))) {
                override fun close() {
                    try {
                        super.close()
                    } finally {
                        conn.disconnect()
                    }
                }
            }
            return HttpRangeResponse(code, headers, body)
        } catch (e: Exception) {
            conn.disconnect()
            throw e
        }
    }

    private fun open(url: String): HttpURLConnection {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = CONNECT_TIMEOUT_MS
        conn.readTimeout = READ_TIMEOUT_MS
        conn.instanceFollowRedirects = true
        conn.setRequestProperty("User-Agent", userAgent)
        return conn
    }

    companion object {
        const val CONNECT_TIMEOUT_MS = 15_000
        const val READ_TIMEOUT_MS = 30_000
    }
}
