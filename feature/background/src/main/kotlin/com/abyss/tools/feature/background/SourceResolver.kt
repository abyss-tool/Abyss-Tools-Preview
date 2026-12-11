package com.abyss.tools.feature.background

import android.content.Context
import android.content.res.AssetFileDescriptor
import android.net.Uri
import android.provider.OpenableColumns
import com.abyss.tools.core.common.background.BackgroundErrorCode
import com.abyss.tools.core.common.background.BackgroundFileSignature
import com.abyss.tools.core.common.background.PkgmContract
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipFile

/**
 * N-BG-007 §5.1 · SAF 来源解析器（Android 侧唯一搬运工，R-13）；
 * N-BG-008 §5.4 增补局部探测（`probe`）与同描述符搬运（`resolveFrom`）。
 *
 * **URI 只读一次**：字节流式复制到私有临时区 `backgrounds/.incoming/
 * <uuid>.tmp`（边读边算 SHA-256 / 截取头部魔数），后续全部判定与解包
 * 都基于本地文件 —— 授权失效 / Photo Picker 来源不再影响导入
 * （AC-012）；旧实现同一 URI 被打开 2–3 次（读字节 / bounds /
 * Retriever）。N-BG-008 D-3：正常路径由 `MpkgImportRouter` 先 `probe`
 * 一次拿到描述符，媒体 / ZIP 复用同一描述符 `resolveFrom` 整包搬运，
 * PKGM 零落盘直读 —— 整份字节只搬运一次、URI 只打开一次（FR-007）。
 *
 * 失败语义（fail-closed，不产生半份文件）：
 *  - 流打不开 / 中途断流 → `E_BG_URI_REVOKED`；
 *  - 超过 [MAX_INCOMING_BYTES]（对齐解包链 32MiB 前置门）→ `E_BG_RANGE`。
 *
 * `DISPLAY_NAME` / `getType` 仅作交叉校验线索（魔数判定见
 * [BackgroundFileSignature]，D-1：声明 MIME 不可信）。
 *
 * 体积口径互指（R-22，防后续误「对齐」）：[MAX_INCOMING_BYTES] 只约束
 * **整包复制通道**（媒体 / ZIP）；PKGM 零落盘通道的上限由
 * `PkgmContract.MAX_PACKAGE_BYTES`（256MiB）独立承担，两处常量各自独立。
 */
object SourceResolver {

    /** 私有临时区单文件前置上限（解包链 32MiB；媒体链另有 20MiB 再校验；
     *  仅约束整包复制通道 —— PKGM 零落盘通道不受此门，见 PkgmContract）。 */
    const val MAX_INCOMING_BYTES = 32L * 1024 * 1024

    /** 魔数探读长度（决策表最长 21 字节，取整 32）。 */
    const val HEAD_BYTES = 32

    /** 一次性来源快照（后续判定 / 解包 / 落盘全部基于它，不再回读 URI）。 */
    data class SourceSnapshot(
        val file: File,
        val head: ByteArray,
        val displayName: String?,
        val declaredMime: String?,
        val sizeBytes: Long,
        val sha256: String,
    )

    /**
     * N-BG-008 §5.3 Stage-0 局部探测快照（一次 `AssetFileDescriptor`）：
     * `head32 / fileSize / displayName / declaredMime / afd`。
     *
     * **fd 所有权**归调用方（`MpkgImportRouter`）—— 三个分支共用同一描述符，
     * 全路径 `use {}` 关闭（FR-016：失败零残留）。
     */
    data class ProbeSnapshot(
        val afd: AssetFileDescriptor,
        val head: ByteArray,
        val fileSize: Long,
        val displayName: String?,
        val declaredMime: String?,
    )

    /**
     * Stage-0 局部探测（FR-007）：只开一次 `AssetFileDescriptor`，读前
     * [HEAD_BYTES] 字节；`afd.length` 未知时查 `OpenableColumns.SIZE`
     * 交叉取得，仍未知即 `E_BG_URI_REVOKED`（fail-closed，不猜长度）。
     * `DISPLAY_NAME` / `getType` 仅作线索（取不到不阻断）。
     */
    fun probe(context: Context, uri: Uri): Result<ProbeSnapshot> = runCatching {
        val afd = context.contentResolver.openAssetFileDescriptor(uri, "r")
            ?: throw IllegalStateException(
                SafBackgroundAssetGateway.errorText(BackgroundErrorCode.E_BG_URI_REVOKED),
            )
        try {
            var fileSize = afd.length
            if (fileSize == AssetFileDescriptor.UNKNOWN_LENGTH) {
                fileSize = querySize(context, uri)
                    ?: throw IllegalStateException(
                        SafBackgroundAssetGateway.errorText(BackgroundErrorCode.E_BG_URI_REVOKED),
                    )
            }
            ProbeSnapshot(
                afd = afd,
                head = readHead(afd, HEAD_BYTES),
                fileSize = fileSize,
                displayName = queryDisplayName(context, uri),
                declaredMime = runCatching { context.contentResolver.getType(uri) }.getOrNull(),
            )
        } catch (t: Throwable) {
            runCatching { afd.close() } // 探测失败零残留（FR-016）
            throw t
        }
    }

    /**
     * 局部读取工具（FR-007）：读前 ≤n 字节，诚实返回实际长度（短读不吞错
     * —— 短于 n 的场景交调用方判定：Stage-0 按实际长度、Stage-2 严格不足
     * 即拒）。n 上限 `PkgmContract.HEAD_PROBE_BYTES`，杜绝误把整包探进来。
     */
    fun readHead(afd: AssetFileDescriptor, n: Int): ByteArray {
        require(n in 1..PkgmContract.HEAD_PROBE_BYTES) { "head probe size out of range: $n" }
        val out = ByteArray(n)
        val input = afd.createInputStream()
            ?: throw IOException("createInputStream unavailable")
        input.use { stream ->
            var read = 0
            while (read < n) {
                val got = stream.read(out, read, n - read)
                if (got < 0) break
                read += got
            }
            return out.copyOf(read)
        }
    }

    /**
     * N-BG-008 FR-007：同描述符整包搬运 —— 与 [resolve] 同一份复制 / 校验
     * 实现，只把字节源换成 Stage-0 已打开的 `AssetFileDescriptor`；
     * 正常路径 URI 只打开一次、整份字节只搬运一次（R-24）。
     */
    fun resolveFrom(
        afd: AssetFileDescriptor,
        displayName: String?,
        declaredMime: String?,
        repo: BackgroundRepository,
    ): Result<SourceSnapshot> = runCatching {
        val stream = afd.createInputStream()
            ?: throw IllegalStateException(
                SafBackgroundAssetGateway.errorText(BackgroundErrorCode.E_BG_URI_REVOKED),
            )
        stream.use { copyToSnapshot(it, displayName, declaredMime, repo) }
    }

    /**
     * N-BG-011：把已提取到私有临时区的文件包装成同一 [SourceSnapshot]，
     * 供 [SafBackgroundAssetGateway] 原子落盘 / 去重。**不复制文件**，
     * 只计算 SHA-256 / 头部魔数；文件所有权仍归调用方。
     */
    fun snapshotOf(file: File, displayName: String?, declaredMime: String?): SourceSnapshot {
        require(file.isFile && file.length() > 0) { "snapshot file missing or empty" }
        val digest = MessageDigest.getInstance("SHA-256")
        val head = ByteArray(HEAD_BYTES)
        var filled = 0
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                if (n == 0) continue
                if (filled < HEAD_BYTES) {
                    val take = minOf(n, HEAD_BYTES - filled)
                    System.arraycopy(buf, 0, head, filled, take)
                    filled += take
                }
                digest.update(buf, 0, n)
            }
        }
        return SourceSnapshot(
            file = file,
            head = head.copyOf(filled),
            displayName = displayName,
            declaredMime = declaredMime,
            sizeBytes = file.length(),
            sha256 = digest.digest().joinToString("") { "%02x".format(it) },
        )
    }

    /** SAF URI → 私有临时快照（IO 阻塞 —— 调用方走 Dispatchers.IO；
     *  N-BG-008 D-3：正常路径由 `resolveFrom` 接替，本入口保留作 Provider
     *  降级路径与既有调用点，语义零改动）。 */
    fun resolve(
        context: Context,
        uri: Uri,
        repo: BackgroundRepository,
    ): Result<SourceSnapshot> = runCatching {
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException(
                SafBackgroundAssetGateway.errorText(BackgroundErrorCode.E_BG_URI_REVOKED),
            )
        val displayName = queryDisplayName(context, uri)
        val declaredMime = runCatching { context.contentResolver.getType(uri) }.getOrNull()
        input.use { stream -> copyToSnapshot(stream, displayName, declaredMime, repo) }
    }

    /**
     * 复制 / 校验同源实现（resolve 与 resolveFrom 共用，杜绝两套口径漂移）：
     * 流式写入 `.incoming/<uuid>.tmp`、边读边算 SHA-256、截取头部魔数、
     * 32MiB 前置门（仅此通道）；失败删半份文件（fail-closed）。
     */
    private fun copyToSnapshot(
        input: InputStream,
        displayName: String?,
        declaredMime: String?,
        repo: BackgroundRepository,
    ): SourceSnapshot {
        val incoming = File(repo.dirForAssets(), ".incoming")
        if (!incoming.exists()) incoming.mkdirs()
        val tmp = File(incoming, "${UUID.randomUUID()}.tmp")
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            val head = ByteArray(HEAD_BYTES)
            var headFilled = 0
            var total = 0L
            try {
                tmp.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        if (n > 0) {
                            if (headFilled < HEAD_BYTES) {
                                val take = minOf(n, HEAD_BYTES - headFilled)
                                System.arraycopy(buffer, 0, head, headFilled, take)
                                headFilled += take
                            }
                            digest.update(buffer, 0, n)
                            output.write(buffer, 0, n)
                            total += n
                            if (total > MAX_INCOMING_BYTES) {
                                throw IllegalStateException(
                                    SafBackgroundAssetGateway.errorText(BackgroundErrorCode.E_BG_RANGE),
                                )
                            }
                        }
                    }
                }
            } catch (io: IOException) {
                // 中途断流与打不开同语义（R-13：不再回读 URI 重试）。
                throw IllegalStateException(
                    SafBackgroundAssetGateway.errorText(BackgroundErrorCode.E_BG_URI_REVOKED),
                    io,
                )
            }
            return SourceSnapshot(
                file = tmp,
                head = head.copyOf(headFilled),
                displayName = displayName,
                declaredMime = declaredMime,
                sizeBytes = total,
                sha256 = digest.digest().joinToString("") { "%02x".format(it) },
            )
        } catch (t: Throwable) {
            runCatching { tmp.delete() } // 不产生半份文件（FR-002）
            throw t
        }
    }

    /** zip 场景探测（D-2）：只枚举条目名，不解压不读内容。 */
    fun zipHasScene(file: File): Boolean = runCatching {
        ZipFile(file).use { zip ->
            BackgroundFileSignature.zipHasSceneJson(
                zip.entries().asSequence().map { it.name }.toList(),
            )
        }
    }.getOrDefault(false)

    /** DISPLAY_NAME（取不到为 null，不阻断 —— 仅交叉校验线索）。 */
    private fun queryDisplayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver
            .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
            }
    }.getOrNull()

    /** OpenableColumns.SIZE 交叉取长（Stage-0 afd.length 未知时的降级）。 */
    private fun querySize(context: Context, uri: Uri): Long? = runCatching {
        context.contentResolver
            .query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
            ?.use { cursor ->
                val idx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (idx >= 0 && cursor.moveToFirst() && !cursor.isNull(idx)) {
                    cursor.getLong(idx)
                } else {
                    null
                }
            }
    }.getOrNull()
}
