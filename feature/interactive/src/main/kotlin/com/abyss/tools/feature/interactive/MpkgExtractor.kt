package com.abyss.tools.feature.interactive

import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import com.abyss.tools.core.common.background.BackgroundAsset
import com.abyss.tools.core.common.background.BackgroundErrorCode
import com.abyss.tools.core.common.background.BackgroundFileSignature
import com.abyss.tools.core.common.background.InteractionConfig
import com.abyss.tools.core.common.background.MpkgContract
import com.abyss.tools.core.common.background.PackageConfig
import com.abyss.tools.core.common.background.PlaybackGateDto
import com.abyss.tools.core.common.background.PlaybackGateSnapshot
import com.abyss.tools.core.common.background.SceneDescriptor
import com.abyss.tools.feature.background.BackgroundRepository
import com.abyss.tools.feature.background.SafBackgroundAssetGateway
import com.abyss.tools.feature.background.SourceResolver
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipFile

/**
 * N-BG-005 §4 · `.mpkg` 本地解包器（平台 `ZipFile`，零第三方解包库）；
 * N-BG-007 §5.4 改造（R-03~R-06 / R-14 / R-17 修复）。
 *
 * 解包顺序即规格（fail-closed，任何一步失败不产生半份资产）：
 *  [SourceResolver.SourceSnapshot]（URI 已读一次落私有临时区，本类零
 *  URI 回读，R-13）→ [MpkgContract.inspect] 全量校验（条目数 ≤64 /
 *  总字节 ≤64MiB / 单条压缩比 ≤64:1 / 路径穿越 / 扩展名白名单；scene
 *  允许子目录且全局唯一，FR-005）→ 逐条解压到 `packages/<sha>/`
 *  （scene 按原路径落盘）→ scene 解析 + 主媒体**归属校验**（必须在
 *  白名单媒体条目内）→ 主媒体真实类型经 [BackgroundFileSignature]
 *  魔数判定（FR-006：删除 mimeOf 扩展名猜测）→ 尺寸 / 时长探测 →
 *  `kind` 归一为媒体形态（D-3：IMAGE / ANIMATED_IMAGE / VIDEO，来源由
 *  `source = LOCAL_MPKG` + `pkg` 表达，FR-007）→ 媒体 + package 元数据 +
 *  互动配置**一次原子写**回填 DC-014 清单（闸门 = 写入时刻真实快照）。
 *
 * 能力边界（UI 须声明）：不执行 `.mpkg` 内脚本 / so / dex / html 条目，
 * 手机端不运行桌面互动脚本 —— 四类轻量互动见 [InteractionSource]。
 */
class MpkgExtractor(private val repo: BackgroundRepository) {

    /** 解包产物（媒体按 scene 描述登记；清单原子写由 [register] 承担）。 */
    data class MpkgAsset(
        val sourceSha256: String,
        val packageDir: File,
        val sceneEntryName: String,
        val scene: SceneDescriptor,
        val media: BackgroundAsset,
        val entryCount: Int,
        val unpackedBytes: Long,
        val maxRatio: Int,
    )

    /**
     * 解包主入口（IO 阻塞 —— 调用方走 Dispatchers.IO）。
     * 返回的 [MpkgAsset.media] 已是 DC-014 资产形态（未写清单）。
     */
    fun extract(snapshot: SourceResolver.SourceSnapshot): Result<MpkgAsset> = runCatching {
        if (snapshot.sizeBytes > MAX_PACKAGE_BYTES) {
            throw IllegalStateException(
                SafBackgroundAssetGateway.errorText(BackgroundErrorCode.E_BG_MPKG_BOMB),
            )
        }
        val sourceSha = snapshot.sha256
        ZipFile(snapshot.file).use { zip ->
            // ① 解压前全量校验（ZipFile 只读元数据，不落盘）。
            val entries = zip.entries().asSequence().toList()
                .map { e ->
                    MpkgContract.ZipEntryInfo(
                        name = e.name,
                        size = e.size,
                        compressedSize = e.compressedSize,
                        isDirectory = e.isDirectory,
                    )
                }
            val manifest = MpkgContract.inspect(entries).getOrElse { throw it }

            // ② 逐条解压到 packages/<sha>/（scene 按原路径落盘，FR-005）。
            val pkgDir = File(File(repo.dirForAssets(), "packages"), sourceSha)
            if (pkgDir.exists()) pkgDir.deleteRecursively()
            if (!pkgDir.mkdirs()) {
                throw IllegalStateException(
                    SafBackgroundAssetGateway.errorText(BackgroundErrorCode.E_BG_MPKG_INVALID),
                )
            }
            try {
                val sceneName = manifest.sceneEntry?.name
                    ?: throw IllegalStateException(
                        SafBackgroundAssetGateway.errorText(BackgroundErrorCode.E_BG_MPKG_INVALID),
                    )
                val sceneEntry = zip.getEntry(sceneName)
                if (sceneEntry != null) {
                    File(pkgDir, sceneName).parentFile?.mkdirs()
                    zip.getInputStream(sceneEntry).use { input ->
                        File(pkgDir, sceneName).outputStream().use { output ->
                            input.copyTo(output)
                        }
                    }
                }
                manifest.mediaEntries.forEach { entry ->
                    val target = File(pkgDir, entry.name)
                    target.parentFile?.mkdirs()
                    zip.getInputStream(zip.getEntry(entry.name) ?: return@forEach).use { input ->
                        target.outputStream().use { output -> input.copyTo(output) }
                    }
                }
                // ③ scene.json fail-closed 解析 + 主媒体归属校验（FR-005）。
                val sceneRaw = File(pkgDir, sceneName).readText()
                val scene = MpkgContract.parseScene(sceneRaw).getOrElse { throw it }
                if (MpkgContract.mediaEntryOf(scene, manifest) == null) {
                    throw IllegalStateException(
                        SafBackgroundAssetGateway.errorText(BackgroundErrorCode.E_BG_MPKG_INVALID),
                    )
                }
                val mediaFile = File(pkgDir, scene.mediaFile)
                if (!mediaFile.isFile) {
                    throw IllegalStateException(
                        SafBackgroundAssetGateway.errorText(BackgroundErrorCode.E_BG_MPKG_INVALID),
                    )
                }
                // ④ 主媒体真实类型（FR-006：魔数判定，删 mimeOf 扩展名猜测）。
                val signature = BackgroundFileSignature.sniff(
                    head = headOf(mediaFile),
                    displayName = scene.mediaFile,
                    declaredMime = null,
                    zipHasScene = false,
                )
                if (signature.kind != BackgroundFileSignature.SourceKind.MEDIA) {
                    throw IllegalStateException(
                        signature.reason
                            ?: SafBackgroundAssetGateway.errorText(BackgroundErrorCode.E_BG_UNSUPPORTED_MIME),
                    )
                }
                val mime = signature.mime
                    ?: throw IllegalStateException(
                        SafBackgroundAssetGateway.errorText(BackgroundErrorCode.E_BG_UNSUPPORTED_MIME),
                    )
                val assetKind = signature.assetKind
                    ?: throw IllegalStateException(
                        SafBackgroundAssetGateway.errorText(BackgroundErrorCode.E_BG_UNSUPPORTED_MIME),
                    )
                // ⑤ 尺寸 / 时长探测 + 媒体签名（视频同时登记 durationMs）。
                val dims = probeMedia(mediaFile, mime)
                    ?: throw IllegalStateException(
                        SafBackgroundAssetGateway.errorText(BackgroundErrorCode.E_BG_DECODE_FAILED),
                    )
                val mediaSha = sha256Of(mediaFile)
                val media = BackgroundAsset(
                    id = mediaSha,
                    kind = assetKind,
                    source = "LOCAL_MPKG",
                    file = "backgrounds/packages/$sourceSha/${scene.mediaFile}",
                    posterFile = null,
                    mime = mime,
                    sha256 = mediaSha,
                    width = dims.width,
                    height = dims.height,
                    sizeBytes = mediaFile.length(),
                    durationMs = dims.durationMs,
                    importedAt = java.time.OffsetDateTime.now().toString(),
                    uriRef = null,
                )
                MpkgAsset(
                    sourceSha256 = sourceSha,
                    packageDir = pkgDir,
                    sceneEntryName = sceneName,
                    scene = scene,
                    media = media,
                    entryCount = entries.count { !it.isDirectory },
                    unpackedBytes = manifest.totalUnpackedBytes,
                    maxRatio = manifest.maxRatio,
                )
            } catch (t: Throwable) {
                // fail-closed：半份产物一律清理，不静默留目录。
                pkgDir.deleteRecursively()
                throw t
            }
        }
    }

    /**
     * 解包产物落清单：媒体资产 + package 元数据 + 互动配置 **一次原子写**
     * （DC-014 FR-013）；闸门 = 写入时刻真实快照（FR-010 / R-14），
     * `mode` 由 `gate.all` 决定；闸门不全时 SAMPLE_4FPS 同步降级
     * （清单一致性）。`sceneFile` 按实际条目路径登记（子目录合法，
     * R-17：契约侧走 scene.json 专属校验口径）。
     */
    fun register(asset: MpkgAsset, gate: PlaybackGateDto): Result<BackgroundAsset> {
        return repo.update { current ->
            val assets = if (current.assets.any { it.id == asset.media.id }) {
                current.assets.map { if (it.id == asset.media.id) asset.media else it }
            } else {
                current.assets + asset.media
            }
            current.copy(
                assets = assets,
                enabled = true,
                activeId = asset.media.id,
                playback = current.playback.copy(mode = PlaybackGateSnapshot.modeOf(gate)),
                playbackGate = gate,
                samplePolicy = if (gate.all) current.samplePolicy else "SAMPLE_1FPS",
                pkg = PackageConfig(
                    format = "MPKG",
                    sourceSha256 = asset.sourceSha256,
                    dir = "backgrounds/packages/${asset.sourceSha256}",
                    entryCount = asset.entryCount,
                    unpackedBytes = asset.unpackedBytes,
                    maxRatio = asset.maxRatio,
                    sceneFile = "backgrounds/packages/${asset.sourceSha256}/${asset.sceneEntryName}",
                ),
                interaction = InteractionConfig(
                    enabled = asset.scene.interaction.enabled,
                    kinds = asset.scene.interaction.kinds,
                    gyroUserOptIn = asset.scene.interaction.gyroUserOptIn,
                ),
            )
        }.map { asset.media }
    }

    // ── 内部工具 ────────────────────────────────────────────────

    /** 尺寸 / 时长探测结果（图片 durationMs = null）。 */
    private data class MediaProbe(val width: Int, val height: Int, val durationMs: Long?)

    /** 按真实 mime 分派（图片走 bounds 零解码；视频走 MediaMetadataRetriever）。 */
    private fun probeMedia(file: File, mime: String): MediaProbe? = runCatching {
        if (mime.startsWith("video/")) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(file.absolutePath)
                val w = retriever
                    .extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()
                val h = retriever
                    .extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()
                val durationMs = retriever
                    .extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                if (w != null && h != null && w > 0 && h > 0) {
                    MediaProbe(w, h, durationMs)
                } else {
                    null
                }
            } finally {
                runCatching { retriever.release() }
            }
        } else {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            if (bounds.outWidth > 0 && bounds.outHeight > 0) {
                MediaProbe(bounds.outWidth, bounds.outHeight, null)
            } else {
                null
            }
        }
    }.getOrNull()

    /** 主媒体头部探读（魔数判定用；不足 32 字节按实际返回）。 */
    private fun headOf(file: File): ByteArray = runCatching {
        file.inputStream().use { input ->
            val head = ByteArray(SourceResolver.HEAD_BYTES)
            var filled = 0
            while (filled < head.size) {
                val n = input.read(head, filled, head.size - filled)
                if (n < 0) break
                filled += n
            }
            head.copyOf(filled)
        }
    }.getOrDefault(ByteArray(0))

    /** 流式 SHA-256（媒体可达 20MiB，不整文件进内存）。 */
    private fun sha256Of(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                if (n > 0) digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        /** 压缩包本体上限（解压后总字节另有 ≤64MiB 校验）。 */
        const val MAX_PACKAGE_BYTES = 32L * 1024 * 1024
    }
}
