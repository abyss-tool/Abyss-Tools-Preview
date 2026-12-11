package com.abyss.tools.feature.background

import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import com.abyss.tools.core.common.background.BackgroundFileSignature
import com.abyss.tools.core.common.background.MpkgContainerKind
import com.abyss.tools.core.common.background.MpkgScanIndex
import com.abyss.tools.core.common.background.MpkgScanItem
import com.abyss.tools.core.common.background.MpkgScanVerdict
import com.abyss.tools.core.common.background.PkgmContract
import com.abyss.tools.core.common.background.ScanChannel
import com.abyss.tools.core.common.background.ScanProgress
import com.abyss.tools.core.common.background.ScanRequest
import com.abyss.tools.core.common.background.ScanResult
import com.abyss.tools.core.common.diagnostics.DiagnosticsLog
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.zip.InflaterInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * N-BG-009 §5.3 · 全机扫描内核（`:feature:background`，Android 侧）。
 *
 * 三通道（D-3）：
 *  - A · [MediaStore.Files] 快速索引（无新增权限；读失败单条标
 *    `NEED_AUTH`，整通道失败其他通道照常展示，FR-011）；
 *  - B · SAF 目录树递归（`ACTION_OPEN_DOCUMENT_TREE` 持久授权；深度
 *    ≤16 / 单目录 ≤5000，超限跳过并记诊断，FR-012）；
 *  - C · Shizuku 只读 `find`（可选增强，本版只留纯 JVM 解析器
 *    [com.abyss.tools.core.common.background.MpkgFindOutputParser]，
 *    扫描器不发起任何 shell 调用，FR-013 默认关）。
 *
 * 单行分类**零第二套判定**（FR-010）：直接复用 N-BG-008 扩展后的
 * [BackgroundFileSignature.sniff] 决策表（`MPKG_PKGM` / `MPKG` /
 * `MEDIA` / `REJECTED` 四态 + `MpkgContainerKind` 容器归一）——
 * 扫描、预览、导入、外部打开与主卡路由同源。
 *
 * 护栏（§5.3.2 表，数值即规格）：单文件只读 32 字节；结果上限 2000
 * （超限截断 + 人话提示）；纯用户发起前台协程、可取消（取消即保留
 * 上一轮 Data，不显示半份列表）；**零 FGS、零 WorkManager 周期任务、
 * 零 BOOT_COMPLETED**（FR-014）。
 *
 * 去重 / 增量 / 索引见 [MpkgScanIndex] 与 [MpkgScanStore]（D-4：
 * `abyss-mpkg-scan-v1` 独立本地索引，非 DC-014 清单，FR-017）。
 */
class MpkgScanner(private val store: MpkgScanStore) {

    /** 候选行（通道产出；分类前中间态）。 */
    private data class RawRow(
        val uri: Uri,
        val displayName: String,
        val sizeBytes: Long,
        val lastModifiedMs: Long,
    )

    /**
     * 用户发起的一次扫描（前台协程；取消 = CancellationException 由调用方
     * 捕获后保留上一轮结果，本方法不吞取消）。
     */
    suspend fun scan(
        context: Context,
        request: ScanRequest,
        onProgress: suspend (ScanProgress) -> Unit = {},
    ): ScanResult = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val previous = store.load().orEmpty()
        val collected = mutableListOf<MpkgScanItem>()
        val channelsRan = mutableSetOf<ScanChannel>()
        var scanned = 0

        // ── 通道 A · MediaStore 快速索引 ─────────────────────────────
        if (ScanChannel.MEDIASTORE in request.channels) {
            channelsRan += ScanChannel.MEDIASTORE
            for (row in queryMediaStoreRows(appContext)) {
                currentCoroutineContext().ensureActive()
                scanned++
                classifyRow(appContext, row, ScanChannel.MEDIASTORE, previous)
                    ?.let { collected += it }
                if (scanned % PROGRESS_STEP == 0) {
                    onProgress(ScanProgress(scanned, collected.size, ScanChannel.MEDIASTORE))
                }
            }
            // N-WP-002 §4.4：图片壁纸行（媒体库 Images 表 —— 用户报告的
            // 「无法扫描 wallpaper 壁纸文件」主体即普通图片，本仓 .mpkg
            // 是自有格式，用户手里的壁纸文件给图片才是常态）。同权限
            // 闸门（READ_EXTERNAL_STORAGE）；行上限独立护栏，海量相册
            // 照片不淹没 .mpkg 件。
            for (row in queryImageRows(appContext)) {
                currentCoroutineContext().ensureActive()
                scanned++
                collected += imageRow(row)
                if (scanned % PROGRESS_STEP == 0) {
                    onProgress(ScanProgress(scanned, collected.size, ScanChannel.MEDIASTORE))
                }
            }
            onProgress(ScanProgress(scanned, collected.size, ScanChannel.MEDIASTORE))
        }

        // ── 通道 B · SAF 目录树递归 ──────────────────────────────────
        if (ScanChannel.TREE in request.channels && request.treeUris.isNotEmpty()) {
            channelsRan += ScanChannel.TREE
            for (treeUri in request.treeUris) {
                for (row in walkTreeRows(appContext, treeUri)) {
                    currentCoroutineContext().ensureActive()
                    scanned++
                    classifyRow(appContext, row, ScanChannel.TREE, previous)
                        ?.let { collected += it }
                    if (scanned % PROGRESS_STEP == 0) {
                        onProgress(ScanProgress(scanned, collected.size, ScanChannel.TREE))
                    }
                }
            }
        }

        // ── 去重合并 + 上限截断 + 索引落盘 ───────────────────────────
        val (items, truncated) = MpkgScanIndex.merge(collected, request.limit)
        if (truncated) {
            DiagnosticsLog.warn(
                DiagnosticsLog.Kind.GENERAL,
                subject = "mpkg-scan",
                message = "候选超限截断至 ${request.limit}",
            )
        }
        store.save(items)
        ScanResult(items = items, truncated = truncated, channels = channelsRan)
    }

    // ── 单行分类（32 字节 → N-BG-008 决策表 → 条目 / NEED_AUTH / 丢弃）──

    private fun classifyRow(
        context: Context,
        row: RawRow,
        channel: ScanChannel,
        previous: List<MpkgScanItem>,
    ): MpkgScanItem? {
        val uriText = row.uri.toString()
        // ① 增量命中（FR-016）：三元组未变 → 复用上轮判定，零 32 字节重读。
        MpkgScanIndex.cacheHit(previous, uriText, row.sizeBytes, row.lastModifiedMs)?.let { cached ->
            return cached.copy(sourceChannels = listOf(channel.name))
        }
        // ② 头 32 字节探读：失败 → NEED_AUTH 置灰保留（不整批失败，FR-011）。
        val head = readProbeHead(context, row.uri)
            ?: return MpkgScanItem(
                uri = uriText,
                displayName = row.displayName,
                sizeBytes = row.sizeBytes,
                lastModifiedMs = row.lastModifiedMs,
                fingerprint = "",
                container = MpkgContainerKind.NONE.name,
                containerLabel = null,
                sourceChannels = listOf(channel.name),
                readable = false,
                verdict = MpkgScanVerdict.NEED_AUTH.name,
            )
        // ③ 决策表分类（零第二套判定）：ZIP 头 → 有界枚举条目名判 scene
        //    （不复制文件、不落盘、不解压）。
        val isZip = head.size >= 4 &&
            head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte()
        val zipNames = if (isZip) BoundedZipReader.entryNames(context, row.uri) else emptyList()
        val signature = BackgroundFileSignature.sniff(
            head = head,
            displayName = row.displayName,
            declaredMime = null,
            zipHasScene = isZip && BackgroundFileSignature.zipHasSceneJson(zipNames),
        )
        // ④ 非壁纸包不列（fail-closed：普通 zip / APK / 媒体 / 未知一律不进清单）。
        return when (signature.kind) {
            BackgroundFileSignature.SourceKind.MPKG_PKGM,
            BackgroundFileSignature.SourceKind.MPKG_PKGV -> {
                // PKGM / PKGV：Stage-1 候选（needsStructuralProbe 恒 true）——
                // 结构合法性由预览阶段 PkgmContract.decode 全量复核（N-BG-008
                // Stage-2 同口径）；entryCount 越界 → 待校验。
                val entryCount = pkgmEntryCountAt(head)
                val magic = if (signature.container == MpkgContainerKind.PKGV) {
                    PkgmContract.MAGIC_PKGV
                } else {
                    PkgmContract.MAGIC
                }
                MpkgScanItem(
                    uri = uriText,
                    displayName = row.displayName,
                    sizeBytes = row.sizeBytes,
                    lastModifiedMs = row.lastModifiedMs,
                    fingerprint = MpkgScanIndex.fingerprint(head, row.sizeBytes),
                    container = signature.container.name,
                    containerLabel = magic + (signature.containerVersion ?: ""),
                    version = signature.containerVersion,
                    entryCount = entryCount,
                    sourceChannels = listOf(channel.name),
                    verdict = if (entryCount == null) {
                        MpkgScanVerdict.PENDING.name
                    } else {
                        MpkgScanVerdict.VALID.name
                    },
                    needsFullDecode = entryCount == null,
                )
            }
            BackgroundFileSignature.SourceKind.MPKG -> MpkgScanItem(
                uri = uriText,
                displayName = row.displayName,
                sizeBytes = row.sizeBytes,
                lastModifiedMs = row.lastModifiedMs,
                fingerprint = MpkgScanIndex.fingerprint(head, row.sizeBytes),
                container = MpkgContainerKind.ZIP_SCENE.name,
                containerLabel = com.abyss.tools.core.common.background.MPKG_LABEL_ZIP_SCENE,
                sourceChannels = listOf(channel.name),
                entryCount = zipNames.size,
                verdict = MpkgScanVerdict.VALID.name,
            )
            else -> null
        }
    }

    // ── 通道 A · MediaStore ─────────────────────────────────────────

    /** `DISPLAY_NAME LIKE '%.mpkg'`（SQLite LIKE 对 ASCII 大小写不敏感）。 */
    private fun queryMediaStoreRows(context: Context): List<RawRow> {
        // N-WP-001 R-03：可见性前置闸门（API 档位 + READ_EXTERNAL_STORAGE）。
        // API 29+ 的 scoped storage 下，无此权限的 MediaStore.Files 查询只
        // 返回本应用贡献的行（不抛异常、静默空结果）—— 原实现把「查不到
        // 别人的行」误当「没有文件」，授权前跳过查询并留诊断痕迹；UI 侧
        // （MpkgScanScreen）负责运行时请求与降级提示，内核只保证不空转。
        if (!mediaStoreChannelVisible(
                Build.VERSION.SDK_INT,
                ContextCompat.checkSelfPermission(
                    context,
                    android.Manifest.permission.READ_EXTERNAL_STORAGE,
                ) == PackageManager.PERMISSION_GRANTED,
            )
        ) {
            DiagnosticsLog.warn(
                DiagnosticsLog.Kind.GENERAL,
                subject = "mpkg-scan",
                message = "MediaStore 通道不可用（API 档位或存储权限未授权），跳过",
            )
            return emptyList()
        }
        val collection = MediaStore.Files.getContentUri("external")
        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DATE_MODIFIED,
        )
        val rows = mutableListOf<RawRow>()
        runCatching {
            context.contentResolver.query(
                collection,
                projection,
                "${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ?",
                arrayOf("%.mpkg"),
                "${MediaStore.MediaColumns.DATE_MODIFIED} DESC",
            )?.use { cursor ->
                while (cursor.moveToNext() && rows.size < CHANNEL_ROW_LIMIT) {
                    val name = cursor.getString(1) ?: continue
                    if (!name.endsWith(".mpkg", ignoreCase = true)) continue
                    rows += RawRow(
                        uri = ContentUris.withAppendedId(collection, cursor.getLong(0)),
                        displayName = name,
                        sizeBytes = cursor.getLong(2),
                        // MediaStore DATE_MODIFIED 口径为秒。
                        lastModifiedMs = cursor.getLong(3) * 1000L,
                    )
                }
            }
        }.onFailure { failure ->
            // 整通道失败 → 其他通道结果照常展示（§5.3.2 失败语义）。
            DiagnosticsLog.warn(
                DiagnosticsLog.Kind.GENERAL,
                subject = "mpkg-scan",
                message = "MediaStore 通道失败：${failure.javaClass.simpleName}",
            )
        }
        return rows
    }

    // ── 通道 A · 图片壁纸行（N-WP-002 §4.4）──────────────────────────

    /**
     * MediaStore.Images 图片行（MIME 白名单 {jpeg, png, webp} —— 与
     * core:appearance 的 AppearanceImageCache.ALLOWED_MIME 同一集合，
     * 改必双改：扫描列出的每张图都必须能落静态壁纸链路，gif / heif
     * 不在白名单即不列，不给「看得见设不了」的半吊子体验）。
     *
     * 分类零内容嗅探（表内即图片，MediaStore 已归类）；行上限独立护栏
     * [IMAGE_ROW_LIMIT]（近修改优先），海量相册照片不淹没 .mpkg 件。
     */
    private fun queryImageRows(context: Context): List<RawRow> {
        // 同通道 A 权限闸门（与 .mpkg 查询同口径，N-WP-001 R-03 语义）。
        if (!mediaStoreChannelVisible(
                Build.VERSION.SDK_INT,
                ContextCompat.checkSelfPermission(
                    context,
                    android.Manifest.permission.READ_EXTERNAL_STORAGE,
                ) == PackageManager.PERMISSION_GRANTED,
            )
        ) {
            return emptyList()
        }
        // EXTERNAL_CONTENT_URI（API 1 经典常量）：与 .mpkg 查询的
        // MediaStore.Files.getContentUri("external") 同一卷，无需 29+ 档位。
        val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DATE_MODIFIED,
            MediaStore.MediaColumns.MIME_TYPE,
        )
        val selection = buildString {
            append("(")
            WALLPAPER_IMAGE_MIMES.forEachIndexed { index, _ ->
                if (index > 0) append(" OR ")
                append("${MediaStore.MediaColumns.MIME_TYPE} = ?")
            }
            append(")")
        }
        val rows = mutableListOf<RawRow>()
        runCatching {
            context.contentResolver.query(
                collection,
                projection,
                selection,
                WALLPAPER_IMAGE_MIMES.toTypedArray(),
                "${MediaStore.MediaColumns.DATE_MODIFIED} DESC",
            )?.use { cursor ->
                while (cursor.moveToNext() && rows.size < IMAGE_ROW_LIMIT) {
                    val name = cursor.getString(1) ?: continue
                    rows += RawRow(
                        uri = ContentUris.withAppendedId(collection, cursor.getLong(0)),
                        displayName = name,
                        sizeBytes = cursor.getLong(2),
                        // MediaStore DATE_MODIFIED 口径为秒。
                        lastModifiedMs = cursor.getLong(3) * 1000L,
                    )
                }
            }
        }.onFailure { failure ->
            // 整通道失败 → 其他通道 / .mpkg 行照常展示（§5.3.2 失败语义）。
            DiagnosticsLog.warn(
                DiagnosticsLog.Kind.GENERAL,
                subject = "mpkg-scan",
                message = "图片行查询失败：${failure.javaClass.simpleName}",
            )
        }
        return rows
    }

    /** 图片行 → 扫描件（VALID 直判；零 IO —— mime 即分类，无 32 字节探读）。 */
    private fun imageRow(row: RawRow): MpkgScanItem =
        MpkgScanItem(
            uri = row.uri.toString(),
            displayName = row.displayName,
            sizeBytes = row.sizeBytes,
            lastModifiedMs = row.lastModifiedMs,
            fingerprint = "", // 无头读；merge 以 uri 为主键去重
            container = MpkgContainerKind.IMAGE.name,
            containerLabel = null,
            sourceChannels = listOf(ScanChannel.MEDIASTORE.name),
            readable = true,
            verdict = MpkgScanVerdict.VALID.name,
        )

    // ── 通道 B · SAF 目录树 ─────────────────────────────────────────

    /** 递归遍历授权树（深度 ≤16 / 单目录 ≤5000；超限跳过并记诊断）。 */
    private suspend fun walkTreeRows(context: Context, treeUriText: String): List<RawRow> {
        val treeUri = runCatching { Uri.parse(treeUriText) }.getOrNull() ?: return emptyList()
        val rows = mutableListOf<RawRow>()
        val pending = ArrayDeque<Pair<Uri, Int>>()
        runCatching {
            val rootId = DocumentsContract.getTreeDocumentId(treeUri)
            pending += DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, rootId) to 0
        }.onFailure { failure ->
            DiagnosticsLog.warn(
                DiagnosticsLog.Kind.GENERAL,
                subject = "mpkg-scan",
                message = "目录树解析失败：${failure.javaClass.simpleName}",
            )
        }
        while (pending.isNotEmpty()) {
            currentCoroutineContext().ensureActive()
            val (childrenUri, depth) = pending.removeFirst()
            var seen = 0
            runCatching {
                context.contentResolver.query(
                    childrenUri,
                    arrayOf(
                        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                        DocumentsContract.Document.COLUMN_MIME_TYPE,
                        DocumentsContract.Document.COLUMN_SIZE,
                        DocumentsContract.Document.COLUMN_LAST_MODIFIED,
                    ),
                    null,
                    null,
                    null,
                )?.use { cursor ->
                    while (cursor.moveToNext() && rows.size < CHANNEL_ROW_LIMIT) {
                        if (++seen > PER_DIR_LIMIT) {
                            // 超限跳过（不猜、不静默吞 —— 诊断留痕）。
                            DiagnosticsLog.warn(
                                DiagnosticsLog.Kind.GENERAL,
                                subject = "mpkg-scan",
                                message = "单目录条目超 ${PER_DIR_LIMIT} 跳过",
                            )
                            break
                        }
                        val docId = cursor.getString(0) ?: continue
                        val name = cursor.getString(1) ?: continue
                        val mime = cursor.getString(2)
                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                            if (depth + 1 <= MAX_TREE_DEPTH) {
                                pending += DocumentsContract.buildChildDocumentsUriUsingTree(
                                    treeUri,
                                    docId,
                                ) to depth + 1
                            }
                        } else if (name.endsWith(".mpkg", ignoreCase = true)) {
                            rows += RawRow(
                                uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId),
                                displayName = name,
                                sizeBytes = cursor.getLong(3),
                                lastModifiedMs = cursor.getLong(4),
                            )
                        }
                    }
                }
            }.onFailure { failure ->
                // 单目录失败不整批失败（授权失效目录 → 条目级 NEED_AUTH 由
                // classifyRow 的头读失败给出；此处仅诊断留痕）。
                DiagnosticsLog.warn(
                    DiagnosticsLog.Kind.GENERAL,
                    subject = "mpkg-scan",
                    message = "目录遍历失败：${failure.javaClass.simpleName}",
                )
            }
        }
        return rows
    }

    private companion object {
        /** 单通道候选行上限（护栏：结果上限 2000 的上游粗筛）。 */
        const val CHANNEL_ROW_LIMIT = 5000

        /** 目录递归深度上限（§5.3.2 表）。 */
        const val MAX_TREE_DEPTH = 16

        /** 单目录条目上限（§5.3.2 表）。 */
        const val PER_DIR_LIMIT = 5000

        /** 进度上报步长（避免每行一次重组风暴）。 */
        const val PROGRESS_STEP = 8

        /** 图片行上限（近修改优先）：相册海量照片不淹没 .mpkg 件。 */
        const val IMAGE_ROW_LIMIT = 500
    }
}

// ── 公共探读入口（feature:settings / app 消费；识别与 N-BG-008 主链同源）──

/**
 * N-WP-002 §4.4 · 图片壁纸 MIME 白名单（文件级公共常量：扫描内核与
 * 扫描页「打开其他文件」共用）—— 与 core:appearance 的
 * AppearanceImageCache.ALLOWED_MIME 同一集合，改必双改：扫描列出的
 * 每张图都必须能落静态壁纸链路，gif / heif 不在白名单即不列。
 */
val WALLPAPER_IMAGE_MIMES: List<String> = listOf("image/jpeg", "image/png", "image/webp")

/**
 * N-WP-001 · 通道 A 可见性决策（纯 JVM，可单测）：
 *  - API < 29：无 MediaStore.Files 表（N-BG-009 §5.3.1，由通道 B 兜底）；
 *  - API ≥ 29：scoped storage 下无 READ_EXTERNAL_STORAGE 的查询只返回
 *    本应用贡献的行（不抛异常、静默空结果）—— 见 queryMediaStoreRows
 *    前置闸门注释。
 */
fun mediaStoreChannelVisible(sdkInt: Int, readStorageGranted: Boolean): Boolean =
    sdkInt >= 29 && readStorageGranted

/**
 * 头 32 字节探读（FR-006）：失败返回 null（调用方按授权失效处理）；
 * 空文件返回空数组（决策表 fail-closed 拒绝）。
 */
fun readProbeHead(
    context: Context,
    uri: Uri,
    bytes: Int = 32,
): ByteArray? = runCatching {
    context.contentResolver.openInputStream(uri)?.use { input ->
        val buffer = ByteArray(bytes)
        var read = 0
        while (read < bytes) {
            val n = input.read(buffer, read, bytes - read)
            if (n < 0) break
            read += n
        }
        buffer.copyOf(read)
    }
}.getOrNull()

/**
 * ZIP 头且有唯一路径安全 scene.json（有界读取，只枚举条目名，不落盘；
 * N-BG-007 D-2 同口径 —— 任何解析失败按无 scene 处理，fail-closed）。
 */
fun zipHasSceneAt(context: Context, uri: Uri): Boolean =
    BackgroundFileSignature.zipHasSceneJson(BoundedZipReader.entryNames(context, uri))

/**
 * ZIP 条目名只读枚举（FR-022「浏览包内容」ZIP 形态供给；
 * 不解压不落盘，解析失败 → 空表 fail-closed）。
 */
fun zipEntryNamesAt(context: Context, uri: Uri): List<String> =
    BoundedZipReader.entryNames(context, uri)

/**
 * PKGM entryCount 域读取（仅展示徽标；与 N-BG-008 [BackgroundFileSignature.isPkgmHeader]
 * 同口径的 32 字节窗口）——域越界或数值越界 → null（待校验语义，
 * 结构合法性由预览阶段 [PkgmContract.decode] 定夺）。
 */
internal fun pkgmEntryCountAt(head: ByteArray): Int? {
    if (head.size < 8) return null
    val magicLen = u32le(head, 0)
    if (magicLen < 8 || magicLen > 64) return null
    val at = 4 + magicLen.toInt()
    if (at + 4 > head.size) return null
    val count = u32le(head, at)
    return if (count in 1..PkgmContract.MAX_ENTRIES.toLong()) count.toInt() else null
}

private fun u32le(bytes: ByteArray, offset: Int): Long =
    (bytes[offset].toLong() and 0xFF) or
        ((bytes[offset + 1].toLong() and 0xFF) shl 8) or
        ((bytes[offset + 2].toLong() and 0xFF) shl 16) or
        ((bytes[offset + 3].toLong() and 0xFF) shl 24)

/**
 * N-BG-009 §5.6 · 有界 ZIP 读取器（internal：扫描分类与预览共用）。
 *
 * 只做两件事，全部**零落盘**：
 *  - [entryNames]：读尾部 EOCD → 定位中央目录 → 枚举条目名
 *    （≤[MAX_CENTRAL_BYTES] / ≤[MAX_ENTRIES]，任何解析失败 → 空表，
 *    fail-closed；ZIP64 哨兵值直接放弃）；
 *  - [entryBytes]：按条目名读单条内容（STORED 原样 / DEFLATE 流式解压，
 *    ≤[MAX_READ_BYTES] 且解压结果 ≤ maxBytes —— 炸弹防御）。
 *
 * 与 [MpkgExtractor]（N-BG-005 解包链）互不触碰：本对象不写私有目录、
 * 不登记 DC-014 清单（D-4/D-5 浏览与预览零落盘纪律）。
 */
internal object BoundedZipReader {

    private const val EOCD_TAIL_BYTES = 66_000L
    private const val MAX_CENTRAL_BYTES = 1L * 1024 * 1024
    private const val MAX_ENTRIES = 4096
    private const val MAX_READ_BYTES = 8L * 1024 * 1024
    private const val LFH_FIXED = 30
    private const val CDH_FIXED = 46

    /** 中央目录单条目（解包需要的最小字段集）。 */
    private data class CdEntry(
        val name: String,
        val method: Int,
        val compSize: Long,
        val uncompSize: Long,
        val localOffset: Long,
    )

    /** 条目名枚举（失败 → 空表；绝不整包复制）。 */
    fun entryNames(context: Context, uri: Uri): List<String> {
        val size = probeSize(context, uri)
        if (size <= 0) return emptyList()
        return centralEntries(context, uri, size)?.map { it.name } ?: emptyList()
    }

    /**
     * 单条内容读取（STORED / DEFLATE；`maxBytes` 为解压上限，
     * 超限返回 null —— 不分配大数组，§5.6 大包 OOM 防御）。
     */
    fun entryBytes(context: Context, uri: Uri, entryName: String, maxBytes: Int): ByteArray? =
        runCatching {
            val size = probeSize(context, uri)
            if (size <= 0) return null
            val entry = centralEntries(context, uri, size)
                ?.firstOrNull { it.name == entryName }
                ?: return null
            if (entry.uncompSize > maxBytes || entry.compSize > MAX_READ_BYTES) return null
            if (entry.localOffset < 0 || entry.localOffset >= size) return null
            // 本地文件头（30B 定长 + 名 + 额外域）→ 数据区。
            val lfh = openAt(context, uri, entry.localOffset, LFH_FIXED) ?: return null
            if (lfh[0] != 0x50.toByte() || lfh[1] != 0x4B.toByte() ||
                lfh[2] != 0x03.toByte() || lfh[3] != 0x04.toByte()
            ) {
                return null
            }
            val nameLen = u16(lfh, 26).toInt()
            val extraLen = u16(lfh, 28).toInt()
            val dataOffset = entry.localOffset + LFH_FIXED + nameLen + extraLen
            if (dataOffset < 0 || dataOffset + entry.compSize > size) return null
            val compressed = openAt(context, uri, dataOffset, entry.compSize.toInt()) ?: return null
            when (entry.method) {
                0 -> compressed
                8 -> InflaterInputStream(compressed.inputStream()).use { inflated ->
                    val out = ByteArrayOutputStream(
                        entry.uncompSize.coerceAtMost(maxBytes.toLong()).toInt().coerceAtLeast(64),
                    )
                    val buffer = ByteArray(64 * 1024)
                    var total = 0
                    while (true) {
                        val n = inflated.read(buffer)
                        if (n < 0) break
                        total += n
                        if (total > maxBytes) return null
                        out.write(buffer, 0, n)
                    }
                    out.toByteArray()
                }
                else -> null
            }
        }.getOrNull()

    // ── 中央目录解析 ───────────────────────────────────────────────

    private fun centralEntries(context: Context, uri: Uri, fileSize: Long): List<CdEntry>? =
        runCatching {
            // EOCD 定位：读尾部窗口，从后向前找 PK\x05\x06。
            val tailLen = minOf(EOCD_TAIL_BYTES, fileSize).toInt()
            val tail = openAt(context, uri, fileSize - tailLen, tailLen) ?: return null
            var eocd = -1
            var i = tail.size - 22
            while (i >= 0) {
                if (tail[i] == 0x50.toByte() && tail[i + 1] == 0x4B.toByte() &&
                    tail[i + 2] == 0x05.toByte() && tail[i + 3] == 0x06.toByte()
                ) {
                    eocd = i
                    break
                }
                i--
            }
            if (eocd < 0) return null
            val cdSize = u32(tail, eocd + 12)
            val cdOffset = u32(tail, eocd + 16)
            // ZIP64 哨兵 / 越界 / 超限 → fail-closed 放弃（不猜）。
            if (cdSize <= 0 || cdSize > MAX_CENTRAL_BYTES) return null
            if (cdOffset == 0xFFFFFFFFL || cdSize == 0xFFFFFFFFL) return null
            if (cdOffset < 0 || cdOffset + cdSize > fileSize) return null
            val central = openAt(context, uri, cdOffset, cdSize.toInt()) ?: return null

            val entries = ArrayList<CdEntry>(16)
            var p = 0
            while (p + CDH_FIXED <= central.size) {
                if (central[p] != 0x50.toByte() || central[p + 1] != 0x4B.toByte() ||
                    central[p + 2] != 0x01.toByte() || central[p + 3] != 0x02.toByte()
                ) {
                    return null
                }
                val nameLen = u16(central, p + 28).toInt()
                val extraLen = u16(central, p + 30).toInt()
                val commentLen = u16(central, p + 32).toInt()
                val end = p + CDH_FIXED + nameLen + extraLen + commentLen
                if (end > central.size) return null
                if (nameLen > 0) {
                    entries += CdEntry(
                        name = String(central, p + CDH_FIXED, nameLen, Charsets.UTF_8),
                        method = u16(central, p + 10).toInt(),
                        compSize = u32(central, p + 20),
                        uncompSize = u32(central, p + 24),
                        localOffset = u32(central, p + 42),
                    )
                }
                p = end
                if (entries.size >= MAX_ENTRIES) break
            }
            // 目录须被完整消费（声明与实际不符 → fail-closed）。
            if (p != central.size) return null
            entries
        }.getOrNull()

    // ── 流工具 ─────────────────────────────────────────────────────

    private fun probeSize(context: Context, uri: Uri): Long = runCatching {
        context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
    }.getOrDefault(-1L)

    /** 定位读取（skip 循环推进；流断 / EOF → null，不吞错）。 */
    private fun openAt(context: Context, uri: Uri, offset: Long, length: Int): ByteArray? =
        runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                skipFully(input, offset)
                readFully(input, length)
            }
        }.getOrNull()

    private fun skipFully(input: InputStream, target: Long) {
        var skipped = 0L
        while (skipped < target) {
            val n = input.skip(target - skipped)
            if (n > 0) {
                skipped += n
            } else if (input.read() < 0) {
                throw IllegalStateException("流提前结束")
            } else {
                skipped += 1
            }
        }
    }

    private fun readFully(input: InputStream, length: Int): ByteArray {
        val out = ByteArray(length)
        var read = 0
        while (read < length) {
            val n = input.read(out, read, length - read)
            if (n < 0) throw IllegalStateException("流提前结束")
            read += n
        }
        return out
    }

    private fun u16(bytes: ByteArray, at: Int): Long =
        (bytes[at].toLong() and 0xFF) or ((bytes[at + 1].toLong() and 0xFF) shl 8)

    private fun u32(bytes: ByteArray, at: Int): Long =
        (bytes[at].toLong() and 0xFF) or
            ((bytes[at + 1].toLong() and 0xFF) shl 8) or
            ((bytes[at + 2].toLong() and 0xFF) shl 16) or
            ((bytes[at + 3].toLong() and 0xFF) shl 24)
}
