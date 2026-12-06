package com.abyss.tools.core.preview.route

/**
 * N-FPV-003 · MIME 归一化。
 *
 * ContentResolver 给出的 MIME 可能带参数、可能是通配、可能是 OOXML 长名，
 * 也可能是 `application/octet-stream`（此时必须放弃 MIME 证据，交给魔数/扩展名）。
 */
object MimeNormalizer {

    private val aliases: Map<String, String> = mapOf(
        // OOXML / ODF
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" to "application/vnd.abyss.sheet",
        "application/vnd.openxmlformats-officedocument.spreadsheetml.template" to "application/vnd.abyss.sheet",
        "application/vnd.openxmlformats-officedocument.presentationml.presentation" to "application/vnd.abyss.slideshow",
        "application/vnd.openxmlformats-officedocument.presentationml.slideshow" to "application/vnd.abyss.slideshow",
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document" to "application/vnd.abyss.document",
        "application/vnd.openxmlformats-officedocument.wordprocessingml.template" to "application/vnd.abyss.document",
        "application/vnd.ms-excel" to "application/vnd.abyss.sheet-legacy",
        "application/vnd.ms-powerpoint" to "application/vnd.abyss.slideshow-legacy",
        "application/msword" to "application/vnd.abyss.document-legacy",
        "application/vnd.oasis.opendocument.spreadsheet" to "application/vnd.abyss.sheet",
        "application/vnd.oasis.opendocument.presentation" to "application/vnd.abyss.slideshow",
        "application/vnd.oasis.opendocument.text" to "application/vnd.abyss.document",
        // 容器
        "application/x-zip-compressed" to "application/zip",
        "application/x-zip" to "application/zip",
        "application/vnd.android.package-archive" to "application/vnd.abyss.apk",
        "application/x-rar-compressed" to "application/vnd.rar",
        "application/x-7z-compressed" to "application/x-7z-compressed",
        "application/x-gzip" to "application/gzip",
        "application/x-tar" to "application/x-tar",
        // 文本族
        "application/x-javascript" to "text/javascript",
        "application/x-sh" to "text/x-shellscript",
        "application/x-yaml" to "application/yaml",
        "text/x-yaml" to "application/yaml",
        "text/x-markdown" to "text/markdown",
        "text/x-python" to "text/x-python",
        "text/x-java-source" to "text/x-java",
        "image/svg" to "image/svg+xml",
        "image/x-ms-bmp" to "image/bmp",
        "image/jpg" to "image/jpeg",
        "audio/mpeg3" to "audio/mpeg",
        "video/x-m4v" to "video/mp4",
    )

    /** 归一化：小写、去参数、别名折叠；未知返回原值（去参数后）。 */
    fun normalize(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val base = raw.substringBefore(';').trim().lowercase()
        if (base.isEmpty()) return null
        return aliases[base] ?: base
    }

    /** 是否是「没有信息量」的 MIME（必须放弃 MIME 证据）。 */
    fun isOpaque(mime: String?): Boolean {
        val m = normalize(mime) ?: return true
        return m == "application/octet-stream" || m == "binary/octet-stream" || m == "*/*"
    }

    /** 是否属于图片族。 */
    fun isImage(mime: String?): Boolean = normalize(mime)?.startsWith("image/") == true

    /** 是否属于音视频族。 */
    fun isMedia(mime: String?): Boolean {
        val m = normalize(mime) ?: return false
        return m.startsWith("audio/") || m.startsWith("video/")
    }

    /** 是否是表格族。 */
    fun isSheet(mime: String?): Boolean {
        val m = normalize(mime) ?: return false
        return m == "application/vnd.abyss.sheet" ||
            m == "application/vnd.abyss.sheet-legacy" ||
            m == "text/csv" ||
            m == "text/tab-separated-values"
    }

    /** 是否是 Office 文档族。 */
    fun isOffice(mime: String?): Boolean {
        val m = normalize(mime) ?: return false
        return m == "application/vnd.abyss.document" ||
            m == "application/vnd.abyss.document-legacy" ||
            m == "application/vnd.abyss.slideshow" ||
            m == "application/vnd.abyss.slideshow-legacy"
    }

    /** 是否是压缩包族。 */
    fun isArchive(mime: String?): Boolean {
        val m = normalize(mime) ?: return false
        return m == "application/zip" || m == "application/gzip" ||
            m == "application/x-tar" || m == "application/vnd.rar" ||
            m == "application/x-7z-compressed" || m == "application/x-bzip2" ||
            m == "application/x-xz"
    }
}
