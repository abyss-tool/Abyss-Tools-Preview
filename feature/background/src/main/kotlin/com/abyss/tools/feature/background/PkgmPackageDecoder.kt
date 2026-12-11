package com.abyss.tools.feature.background

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.abyss.tools.core.common.background.BackgroundErrorCode
import com.abyss.tools.core.common.background.PkgmContract
import java.io.InputStream
import java.io.OutputStream

/**
 * N-BG-006 §3.2 · PKGM 真实容器 Android 解码器（只读浏览，零落盘）；
 * N-BG-008 §5.5 抽出 [decodeHead] 供导入路由器 Stage-2 复用同一校验与
 * 错误映射（FR-011：杜绝两套 decode 口径漂移；`open` / `readEntry` /
 * `OpenedPackage` 语义零变更）。
 *
 *  - [open]：SAF URI → AssetFileDescriptor 探读头部 [PkgmContract.HEAD_PROBE_BYTES]
 *    字节 → [decodeHead]（fail-closed）；不复制文件、不整包进内存；
 *  - [readEntry]：条目级随机访问 —— 按 `dataRegionStart + dataOffset` 定位
 *    只读 `dataSize` 字节（短读 / 长读校验，不吞错）；
 *  - [readText] / [decodeImage]：浏览三平面的内容供给。
 *
 * 与 [MpkgExtractor]（N-BG-005 ZIP 解包链）互不触碰：本类不写私有目录、
 * 不登记 DC-014 清单、不执行任何条目内容。
 */
class PkgmPackageDecoder {

    /** 已打开的浏览会话（manifest + 源 URI + 文件大小；零派生状态）。 */
    data class OpenedPackage(
        val manifest: PkgmContract.PkgmManifest,
        val source: Uri,
        val fileSize: Long,
    )

    /**
     * 头部字节 → 契约解码 → 浏览会话（N-BG-008 §5.5：`open()` 与
     * `MpkgImportRouter` Stage-2 共用同一校验与错误映射 —— `PkgmContract.decode`
     * 的 `ContractException.code` 映射 `E_BG_MPKG_INVALID` / `E_BG_MPKG_BOMB` /
     * `E_BG_PATH_TRAVERSAL` 人话，绝不出现「认得出但打不开」的中间态）。
     *
     * @param headBytes 文件头部探读字节（建议覆盖头部 + 完整条目表）
     * @param fileSize 文件总字节
     * @param source 源 URI（仅随会话携带，供条目级读取）
     */
    fun decodeHead(headBytes: ByteArray, fileSize: Long, source: Uri): Result<OpenedPackage> =
        runCatching {
            val manifest = PkgmContract.decode(headBytes, fileSize)
                .getOrElse { failure ->
                    throw IllegalStateException(
                        SafBackgroundAssetGateway.errorText(
                            (failure as? com.abyss.tools.core.common.background.ContractException)
                                ?.code ?: BackgroundErrorCode.E_BG_MPKG_INVALID,
                        ),
                    )
                }
            OpenedPackage(manifest, source, fileSize)
        }

    /**
     * 打开容器（FR-006）：头部探读 + 契约解码（内部走 [decodeHead] 同一口径）。
     * 每次调用独立打开描述符 —— 浏览器关闭即无痕（零落盘 FR-008）；
     * N-BG-008 FR-010：同时是导入路由器 Stage-2 的降级路径
     * （`MpkgImportRouter` 同描述符二次流失败时独立局部打开一次）。
     */
    fun open(context: Context, uri: Uri): Result<OpenedPackage> = runCatching {
        context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
            val fileSize = afd.length
            if (fileSize <= 0) {
                throw IllegalStateException(errorText(BackgroundErrorCode.E_BG_URI_REVOKED))
            }
            val probeLen = minOf(PkgmContract.HEAD_PROBE_BYTES.toLong(), fileSize).toInt()
            val head = ByteArray(probeLen)
            afd.createInputStream()?.use { input ->
                var read = 0
                while (read < probeLen) {
                    val n = input.read(head, read, probeLen - read)
                    if (n < 0) break
                    read += n
                }
                if (read < probeLen) {
                    throw IllegalStateException(errorText(BackgroundErrorCode.E_BG_URI_REVOKED))
                }
            } ?: throw IllegalStateException(errorText(BackgroundErrorCode.E_BG_URI_REVOKED))
            decodeHead(head, fileSize, uri).getOrThrow()
        } ?: throw IllegalStateException(errorText(BackgroundErrorCode.E_BG_URI_REVOKED))
    }

    /**
     * 条目级随机访问（FR-006）：定位 `dataRegionStart + dataOffset`，
     * 只读 `dataSize` 字节；短读 / 流断即失败（fail-closed）。
     */
    fun readEntry(context: Context, opened: OpenedPackage, entry: PkgmContract.PkgmEntry): Result<ByteArray> =
        readRange(context, opened, entry, 0L, entry.dataSize)

    /**
     * N-BG-011：读取条目内的一段连续字节（图片解码 / TEX 头探读用）。
     * 只分配调用方明确请求的长度；越界请求 fail-closed。
     */
    fun readRange(
        context: Context,
        opened: OpenedPackage,
        entry: PkgmContract.PkgmEntry,
        offsetInEntry: Long,
        length: Long,
    ): Result<ByteArray> = runCatching {
        if (offsetInEntry < 0 || length < 0 || length > Int.MAX_VALUE ||
            offsetInEntry > entry.dataSize || length > entry.dataSize - offsetInEntry
        ) {
            throw IllegalStateException(errorText(BackgroundErrorCode.E_BG_MPKG_INVALID))
        }
        val out = ByteArray(length.toInt())
        openRangeStream(context, opened, entry, offsetInEntry, length).getOrThrow().use { input ->
            var read = 0
            while (read < out.size) {
                val n = input.read(out, read, out.size - read)
                if (n < 0) {
                    throw IllegalStateException(errorText(BackgroundErrorCode.E_BG_DECODE_FAILED))
                }
                read += n
            }
        }
        out
    }

    /** 条目前缀探读（不读取整条 TEX / 视频）。 */
    fun readEntryPrefix(
        context: Context,
        opened: OpenedPackage,
        entry: PkgmContract.PkgmEntry,
        maxBytes: Int,
    ): Result<ByteArray> = readRange(
        context,
        opened,
        entry,
        0L,
        minOf(entry.dataSize, maxBytes.toLong()),
    )

    /**
     * N-BG-011：流式复制条目内片段到 [out]。视频纹理可达到数百 MiB，
     * 绝不整段进内存；实际写入长度不足即失败。
     */
    fun copyRangeTo(
        context: Context,
        opened: OpenedPackage,
        entry: PkgmContract.PkgmEntry,
        offsetInEntry: Long,
        length: Long,
        out: OutputStream,
    ): Result<Long> = runCatching {
        if (offsetInEntry < 0 || length < 0 ||
            offsetInEntry > entry.dataSize || length > entry.dataSize - offsetInEntry
        ) {
            throw IllegalStateException(errorText(BackgroundErrorCode.E_BG_MPKG_INVALID))
        }
        var written = 0L
        openRangeStream(context, opened, entry, offsetInEntry, length).getOrThrow().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (written < length) {
                val want = minOf(buffer.size.toLong(), length - written).toInt()
                val n = input.read(buffer, 0, want)
                if (n < 0) {
                    throw IllegalStateException(errorText(BackgroundErrorCode.E_BG_DECODE_FAILED))
                }
                if (n > 0) {
                    out.write(buffer, 0, n)
                    written += n
                }
            }
        }
        written
    }

    /**
     * 打开条目内片段的有界输入流（LZ4 视频纹理解压用）。关闭返回值会关闭
     * 底层 ContentResolver 流。
     */
    fun openRangeStream(
        context: Context,
        opened: OpenedPackage,
        entry: PkgmContract.PkgmEntry,
        offsetInEntry: Long,
        length: Long,
    ): Result<InputStream> = runCatching {
        if (offsetInEntry < 0 || length < 0 ||
            offsetInEntry > entry.dataSize || length > entry.dataSize - offsetInEntry
        ) {
            throw IllegalStateException(errorText(BackgroundErrorCode.E_BG_MPKG_INVALID))
        }
        val input = context.contentResolver.openInputStream(opened.source)
            ?: throw IllegalStateException(errorText(BackgroundErrorCode.E_BG_URI_REVOKED))
        try {
            val absolute = opened.manifest.dataRegionStart + entry.dataOffset + offsetInEntry
            skipFully(input, absolute)
            BoundedInputStream(input, length)
        } catch (t: Throwable) {
            runCatching { input.close() }
            throw t
        }
    }

    private fun skipFully(input: InputStream, count: Long) {
        var skipped = 0L
        while (skipped < count) {
            val n = input.skip(count - skipped)
            if (n > 0) {
                skipped += n
            } else {
                if (input.read() < 0) {
                    throw IllegalStateException(errorText(BackgroundErrorCode.E_BG_URI_REVOKED))
                }
                skipped += 1
            }
        }
    }

    private class BoundedInputStream(
        private val delegate: InputStream,
        private var remaining: Long,
    ) : InputStream() {
        override fun read(): Int {
            if (remaining <= 0) return -1
            val b = delegate.read()
            if (b >= 0) remaining--
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (remaining <= 0) return -1
            val n = delegate.read(b, off, minOf(len.toLong(), remaining).toInt())
            if (n > 0) remaining -= n
            return n
        }

        override fun close() = delegate.close()
    }

    /** 文本条目（JSON / SHADER / TEXT）UTF-8 读取。 */
    fun readText(context: Context, opened: OpenedPackage, entry: PkgmContract.PkgmEntry): Result<String> =
        readEntry(context, opened, entry).mapCatching { it.toString(Charsets.UTF_8) }

    /** 图片条目解码（FR-007；GIF 首帧由 BitmapFactory 自带语义给出）。 */
    fun decodeImage(context: Context, opened: OpenedPackage, entry: PkgmContract.PkgmEntry): Result<Bitmap> =
        readEntry(context, opened, entry).mapCatching { bytes ->
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                ?: throw IllegalStateException(errorText(BackgroundErrorCode.E_BG_DECODE_FAILED))
        }

    // ── 错误映射（复用 DC-014 §5 文案）────────────────────────────

    private fun errorText(code: BackgroundErrorCode): String =
        SafBackgroundAssetGateway.errorText(code)
}
