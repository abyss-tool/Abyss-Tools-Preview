package com.abyss.tools.core.preview.route

import com.abyss.tools.core.preview.contract.FormatSignal
import com.abyss.tools.core.preview.contract.Match
import com.abyss.tools.core.preview.contract.ParserRegistry
import com.abyss.tools.core.preview.contract.PreviewHint

/**
 * N-FPV-001 · 三级路由裁决。
 *
 * 证据优先级固定：魔数（100）→ MIME（50）→ 扩展名（20）→ 内容启发式（10）。
 * 路由只负责「给谁解析」与「为什么」，真正解析交给 [com.abyss.tools.core.preview.contract.FormatParser]。
 *
 * 冲突不静默：魔数与扩展名不一致时（如 .xlsx 实为裸 ZIP），[conflicts] 记录
 * 一条人类可读的原因，UI 可在降级提示里展示。
 */
data class RouteDecision(
    val key: String?,
    val confidence: Match,
    val reason: String,
    val conflicts: List<String> = emptyList(),
)

class PreviewRouter(private val registry: ParserRegistry) {

    fun resolve(signal: FormatSignal, hint: PreviewHint = PreviewHint.Auto): RouteDecision {
        val conflicts = conflicts(signal)
        val parser = registry.resolve(signal, hint)
            ?: return RouteDecision(null, Match.None, "no-parser", conflicts)
        val confidence = parser.supports(signal)
        return RouteDecision(
            key = parser.key,
            confidence = confidence,
            reason = reasonOf(signal, parser.key),
            conflicts = conflicts,
        )
    }

    /** 证据冲突记录（只读日志，不上报）。 */
    fun conflicts(signal: FormatSignal): List<String> {
        val result = mutableListOf<String>()
        val magicName = signal.magic?.name
        val ext = signal.extension
        if (magicName != null && ext != null) {
            val expected = expectedMagicFor(ext)
            if (expected.isNotEmpty() && magicName !in expected) {
                result.add("magic=$magicName ext=.$ext")
            }
        }
        val mime = MimeNormalizer.normalize(signal.mime)
        if (mime != null && signal.magic?.mime != null && !MimeNormalizer.isOpaque(mime)) {
            if (mime != signal.magic.mime && !mime.startsWith("text/")) {
                result.add("mime=$mime magic-mime=${signal.magic.mime}")
            }
        }
        return result
    }

    private fun reasonOf(signal: FormatSignal, key: String): String = when {
        signal.magic != null -> "magic:${signal.magic.name}→$key"
        !signal.mime.isNullOrBlank() -> "mime:${signal.mime}→$key"
        signal.extension != null -> "ext:${signal.extension}→$key"
        else -> "heuristic:$key"
    }

    private fun expectedMagic(ext: String): List<String> = when (ext) {
        "png" -> listOf("PNG")
        "jpg", "jpeg" -> listOf("JPEG")
        "gif" -> listOf("GIF")
        "webp" -> listOf("WEBP")
        "pdf" -> listOf("PDF")
        "zip", "jar", "xlsx", "docx", "pptx", "apk", "xlsm", "xlsb" ->
            listOf("ZIP", "ZIP_EMPTY", "ZIP_SPANNED")
        "gz", "tgz" -> listOf("GZIP")
        "7z" -> listOf("7Z")
        "rar" -> listOf("RAR")
        "mp3" -> listOf("MP3", "MP3_ID3")
        "mp4", "m4v" -> listOf("MP4")
        "ttf" -> listOf("TTF")
        "otf" -> listOf("OTF")
        "sqlite", "db" -> listOf("SQLITE")
        else -> emptyList()
    }
}
