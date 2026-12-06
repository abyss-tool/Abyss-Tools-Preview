package com.abyss.tools.core.preview.parser

/**
 * N-FPV-008 · Hex dump 渲染模型。
 *
 * 16 字节一行：偏移列（8 位十六进制）+ 三组十六进制 + ASCII 侧栏。
 * 只按页生成字符串，绝不把整个文件读进内存。
 */
object HexDump {

    const val BYTES_PER_LINE: Int = 16
    const val DEFAULT_PAGE_BYTES: Int = 4 * 1024

    data class Row(val offset: Long, val hex: String, val ascii: String)

    fun rows(bytes: ByteArray, baseOffset: Long = 0L): List<Row> {
        val out = ArrayList<Row>(bytes.size / BYTES_PER_LINE + 1)
        var i = 0
        while (i < bytes.size) {
            val end = minOf(i + BYTES_PER_LINE, bytes.size)
            val hex = StringBuilder()
            val ascii = StringBuilder()
            for (k in i until end) {
                val v = bytes[k].toInt() and 0xFF
                hex.append(String.format("%02X ", v))
                if ((k - i) == 7) hex.append(' ')
                ascii.append(if (v in 32..126) v.toChar() else '.')
            }
            out.add(Row(baseOffset + i, hex.toString().trimEnd(), ascii.toString()))
            i = end
        }
        return out
    }

    /** 分页：页大小必须是 16 的整数倍，保证行边界稳定。 */
    fun pageOf(offset: Long, pageSize: Int = DEFAULT_PAGE_BYTES): Long =
        (offset / pageSize) * pageSize

    fun offsetOfPage(page: Long, pageSize: Int = DEFAULT_PAGE_BYTES): Long = page
}
