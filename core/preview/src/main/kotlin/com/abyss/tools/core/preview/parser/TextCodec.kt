package com.abyss.tools.core.preview.parser

import com.abyss.tools.core.preview.contract.TextProbe
import java.nio.charset.Charset

/**
 * N-FPV-004 · 文本编码探测。
 *
 * 顺序固定：BOM → 严格 UTF-8 → GB18030 → ISO-8859-1。只读前 64KB，
 * 不整读文件（8MB 日志绝不 readBytes()）。
 */
object TextCodec {

    data class Decoded(val text: String, val charset: String)

    const val PROBE_BYTES: Int = 64 * 1024

    fun detect(bytes: ByteArray): Decoded {
        if (bytes.isEmpty()) return Decoded("", "UTF-8")
        // BOM
        if (bytes.size >= 3 && u(bytes[0]) == 0xEF && u(bytes[1]) == 0xBB && u(bytes[2]) == 0xBF) {
            return Decoded(String(bytes, 3, bytes.size - 3, Charsets.UTF_8), "UTF-8")
        }
        if (bytes.size >= 2 && u(bytes[0]) == 0xFF && u(bytes[1]) == 0xFE) {
            return Decoded(String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE), "UTF-16LE")
        }
        if (bytes.size >= 2 && u(bytes[0]) == 0xFE && u(bytes[1]) == 0xFF) {
            return Decoded(String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE), "UTF-16BE")
        }
        if (isStrictUtf8(bytes)) return Decoded(String(bytes, Charsets.UTF_8), "UTF-8")

        val gb = tryDecode(bytes, charset("GB18030"))
        if (gb != null && replacementRatio(gb) < 0.01) return Decoded(gb, "GB18030")

        val latin = String(bytes, Charsets.ISO_8859_1)
        return Decoded(latin, "ISO-8859-1")
    }

    /** 内容启发式：可打印字符占比 + 行数（超长单行由调用方截断）。 */
    fun probe(bytes: ByteArray): TextProbe {
        if (bytes.isEmpty()) return TextProbe(decodable = true, printableRatio = 1f, lineCount = 0, charset = "UTF-8")
        var printable = 0
        var lines = 0
        var lastWasNl = true
        for (b in bytes) {
            val c = u(b)
            when {
                c == 0x0A -> {
                    lines++
                    lastWasNl = true
                }
                c == 0x09 || c == 0x0D || c in 0x20..0x7E -> printable++
                c >= 0x80 -> printable++ // UTF-8 多字节序列按可打印计
                else -> Unit
            }
            if (c != 0x0A) lastWasNl = false
        }
        if (!lastWasNl) lines++
        val ratio = printable.toFloat() / bytes.size
        return TextProbe(
            decodable = ratio >= 0.85f,
            printableRatio = ratio,
            lineCount = lines,
            charset = detect(bytes).charset,
        )
    }

    /** 严格 UTF-8 校验：任一非法序列即失败（fail-closed）。 */
    fun isStrictUtf8(bytes: ByteArray): Boolean {
        var i = 0
        val n = bytes.size
        while (i < n) {
            val b0 = u(bytes[i])
            if (b0 < 0x80) {
                i++
                continue
            }
            val extra: Int
            var min: Int
            var code: Int
            when {
                b0 and 0xE0 == 0xC0 -> {
                    extra = 1
                    min = 0x80
                    code = b0 and 0x1F
                }
                b0 and 0xF0 == 0xE0 -> {
                    extra = 2
                    min = 0x800
                    code = b0 and 0x0F
                }
                b0 and 0xF8 == 0xF0 -> {
                    extra = 3
                    min = 0x10000
                    code = b0 and 0x07
                }
                else -> return false
            }
            if (i + extra >= n) return false
            for (k in 1..extra) {
                val b = u(bytes[i + k])
                if (b and 0xC0 != 0x80) return false
                code = (code shl 6) or (b and 0x3F)
            }
            if (code < min) return false
            if (code in 0xD800..0xDFFF) return false
            i += extra + 1
        }
        return true
    }

    private fun tryDecode(bytes: ByteArray, cs: Charset): String? = runCatching {
        String(bytes, cs)
    }.getOrNull()

    private fun replacementRatio(text: String): Float {
        if (text.isEmpty()) return 1f
        var count = 0
        for (ch in text) if (ch == '\uFFFD') count++
        return count.toFloat() / text.length
    }

    private fun u(b: Byte): Int = b.toInt() and 0xFF

    private fun charset(name: String): Charset = Charset.forName(name)
}
