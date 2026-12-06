package com.abyss.tools.core.preview.parser

import com.abyss.tools.core.preview.contract.Source

/**
 * N-FPV-005 · PDF 头部探测。
 *
 * 系统 PdfRenderer 打不开加密文档，所以必须在渲染前知道「是否加密」。
 * 页数用 `/Type /Page` 计数近似（扫首尾各 2MB），拿不到就返回 -1，
 * 由 UI 层用 PdfRenderer 的真实 pageCount 兜底。
 */
object PdfProbe {

    data class Info(
        val pageCount: Int,
        val encrypted: Boolean,
        val title: String?,
        val producer: String?,
        val version: String?,
    )

    private val PAGE_COUNT = Regex("/Type\\s*/Page(?![s/])")
    private val COUNT = Regex("/Count\\s+(\\d+)")
    private val TITLE = Regex("/Title\\s*\\(([^)]{1,200})\\)")
    private val PRODUCER = Regex("/Producer\\s*\\(([^)]{1,200})\\)")

    fun probe(source: Source): Info {
        val headBytes = source.readAt(0, 2 * 1024 * 1024)
        if (headBytes.size < 5 || !headBytes.copyOfRange(0, 5).decodeToString().startsWith("%PDF-")) {
            throw com.abyss.tools.core.preview.contract.CorruptException("不是 PDF 文件（缺少 %PDF- 头）")
        }
        val version = headBytes.copyOfRange(5, minOf(headBytes.size, 8)).decodeToString().trim()

        val tailBytes = if (source.size > 4L * 1024 * 1024) {
            source.readAt(source.size - 2 * 1024 * 1024, 2 * 1024 * 1024)
        } else {
            ByteArray(0)
        }
        val text = buildString {
            append(String(headBytes, Charsets.ISO_8859_1))
            if (tailBytes.isNotEmpty()) append(String(tailBytes, Charsets.ISO_8859_1))
        }

        val encrypted = text.contains("/Encrypt")
        val pages = PAGE_COUNT.findAll(text).count().takeIf { it > 0 } ?: -1
        val countValue = COUNT.findAll(text).mapNotNull { it.groupValues[1].toIntOrNull() }.maxOrNull()
        val title = TITLE.find(text)?.groupValues?.get(1)
        val producer = PRODUCER.find(text)?.groupValues?.get(1)

        return Info(
            pageCount = if (countValue != null && countValue > pages) countValue else pages,
            encrypted = encrypted,
            title = title,
            producer = producer,
            version = version,
        )
    }
}
