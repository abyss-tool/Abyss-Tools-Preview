package com.abyss.tools.core.preview.parser

import com.abyss.tools.core.preview.contract.Source
import java.security.MessageDigest

/** N-FPV-008 · 流式 SHA-256：分块计算，可取消，绝不整读文件。 */
object Sha256 {

    fun of(source: Source, onProgress: ((Long) -> Unit)? = null): String {
        val digest = MessageDigest.getInstance("SHA-256")
        source.open().use { input ->
            val buffer = ByteArray(64 * 1024)
            var readTotal = 0L
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
                readTotal += n
                onProgress?.invoke(readTotal)
            }
        }
        return digest.digest().toHex()
    }

    fun ofBytes(data: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(data).toHex()

    fun ByteArray.toHex(): String {
        val sb = StringBuilder(size * 2)
        for (b in this) {
            val v = b.toInt() and 0xFF
            sb.append(HEX[v ushr 4]).append(HEX[v and 0x0F])
        }
        return sb.toString()
    }

    private const val HEX = "0123456789abcdef"
}
