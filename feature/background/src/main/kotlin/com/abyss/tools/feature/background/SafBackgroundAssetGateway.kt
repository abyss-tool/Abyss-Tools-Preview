package com.abyss.tools.feature.background

import android.content.Context
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.os.Build
import com.abyss.tools.core.common.background.AssetNormalizer
import com.abyss.tools.core.common.background.BackgroundAsset
import com.abyss.tools.core.common.background.BackgroundContract
import com.abyss.tools.core.common.background.BackgroundEnv
import com.abyss.tools.core.common.background.BackgroundErrorCode
import com.abyss.tools.core.common.background.BackgroundFileSignature
import com.abyss.tools.core.common.background.PlaybackGateDto
import com.abyss.tools.core.common.background.PlaybackGateSnapshot
import java.io.File
import java.io.IOException

/**
 * N-BG-001 FR-001/FR-002 · SAF 导入网关；N-BG-007 §5.3 改造。
 *
 *  - 输入改为 [SourceResolver.SourceSnapshot]（URI 已由 SourceResolver
 *    读一次落到私有临时区，本网关零 URI 回读，R-13）；
 *  - mime / kind / ext 取 [BackgroundFileSignature.SignatureResult]
 *    （内容魔数权威，D-1）；尺寸 / 时长 / fps 基于**本地临时文件**
 *    解码探测（FR-009）；扩展名二次候选探测失败按「文件类型不匹配」拒；
 *  - 落盘 = 临时文件原子改名 `backgrounds/<sha256>.<ext>`（盘上只一份）；
 *  - `uriRef` 不落 SAF 文档 id（R-16）；
 *  - [register] 闸门 = 写入时刻真实环境快照（FR-010 / R-14，不再
 *    `gate = true` 硬编码沿用清单旧值）；闸门不全时 SAMPLE_4FPS 同步
 *    降级 SAMPLE_1FPS（清单一致性，DC-014 FR-014）。
 *  - 直接 SAF：单文件 ≤20 MiB、视频 ≤1080×2400 / ≤30fps（N-BG-003 FR-004；
 *    fps 元数据缺失时不因「无法判定」拒收，R-15）。
 *  - N-BG-011 包内媒体：`ImportProfile.PACKAGE_MEDIA` 允许 ≤256 MiB、
 *    ≤4K / ≤60fps；最终播放仍由画质档与真实解码探测约束。
 */
object SafBackgroundAssetGateway {

    /** 直接 SAF 导入的视频上限（OEM 合成安全线，N-BG-003 FR-004）。 */
    const val MAX_VIDEO_WIDTH = 1080
    const val MAX_VIDEO_HEIGHT = 2400
    const val MAX_VIDEO_FPS = 30

    /** 壁纸包内媒体上限：4K / 60fps 原片允许导入，播放仍受画质档约束。 */
    const val MAX_PACKAGE_VIDEO_WIDTH = 3840
    const val MAX_PACKAGE_VIDEO_HEIGHT = 3840
    const val MAX_PACKAGE_VIDEO_FPS = 60

    enum class ImportProfile { SAF, PACKAGE_MEDIA }

    /** 探测结果（解码探测，无任何 I/O 副作用）。 */
    data class Probe(
        val mime: String,
        val kind: String,
        val width: Int,
        val height: Int,
        val durationMs: Long?,
        val fps: Int?,
    )

    /**
     * 本地快照 + 签名 → DC-014 资产。任何一步失败 fail-closed（人话），
     * 临时文件交由调用方清场（成功路径已原子改名 / 去重即弃）。
     */
    fun import(
        snapshot: SourceResolver.SourceSnapshot,
        signature: BackgroundFileSignature.SignatureResult,
        repo: BackgroundRepository,
        source: String = "LOCAL_SAF",
        profile: ImportProfile = ImportProfile.SAF,
    ): Result<BackgroundAsset> {
        val mime = signature.mime
            ?: return Result.failure(IllegalStateException(errorText(BackgroundErrorCode.E_BG_UNSUPPORTED_MIME)))
        val maxBytes = if (profile == ImportProfile.PACKAGE_MEDIA) {
            BackgroundContract.MAX_MPKG_MEDIA_BYTES
        } else {
            BackgroundContract.MAX_SIZE_BYTES
        }
        if (snapshot.sizeBytes > maxBytes) {
            return Result.failure(IllegalStateException(errorText(BackgroundErrorCode.E_BG_RANGE)))
        }
        // 解码探测（尺寸 / 时长 / fps；基于本地临时文件，R-13 / FR-009）。
        val probe = probe(snapshot.file, mime)
            ?: return Result.failure(
                IllegalStateException(
                    // 扩展名二次候选未被解码确认 → 类型不匹配（R-03 错配族）。
                    if (signature.extCandidate) {
                        BackgroundFileSignature.REASON_MISMATCH
                    } else {
                        errorText(BackgroundErrorCode.E_BG_DECODE_FAILED)
                    },
                ),
            )
        if (probe.kind == "VIDEO") {
            val maxWidth = if (profile == ImportProfile.PACKAGE_MEDIA) {
                MAX_PACKAGE_VIDEO_WIDTH
            } else {
                MAX_VIDEO_WIDTH
            }
            val maxHeight = if (profile == ImportProfile.PACKAGE_MEDIA) {
                MAX_PACKAGE_VIDEO_HEIGHT
            } else {
                MAX_VIDEO_HEIGHT
            }
            val maxFps = if (profile == ImportProfile.PACKAGE_MEDIA) {
                MAX_PACKAGE_VIDEO_FPS
            } else {
                MAX_VIDEO_FPS
            }
            if (probe.width > maxWidth || probe.height > maxHeight ||
                (probe.fps ?: 0) > maxFps
            ) {
                return Result.failure(IllegalStateException(errorText(BackgroundErrorCode.E_BG_RANGE)))
            }
        }
        val ext = signature.ext
            ?: return Result.failure(IllegalStateException(errorText(BackgroundErrorCode.E_BG_UNSUPPORTED_MIME)))

        // 落盘：临时文件原子改名 `backgrounds/<sha256>.<ext>`（id = sha256
        // 单一事实源；同 sha256 幂等 —— 重复导入不占新位，tmp 即弃）。
        val target = File(repo.dirForAssets(), "${snapshot.sha256}.$ext")
        return runCatching {
            if (target.exists()) {
                snapshot.file.delete()
            } else if (!snapshot.file.renameTo(target)) {
                throw IOException(errorText(BackgroundErrorCode.E_BG_DECODE_FAILED))
            }
            BackgroundAsset(
                id = snapshot.sha256,
                kind = signature.assetKind ?: AssetNormalizer.kindOf(mime),
                source = source,
                file = "backgrounds/${snapshot.sha256}.$ext",
                posterFile = null,
                mime = mime,
                sha256 = snapshot.sha256,
                width = probe.width,
                height = probe.height,
                sizeBytes = snapshot.sizeBytes,
                durationMs = probe.durationMs,
                importedAt = nowIso8601(),
                uriRef = "saf:imported", // R-16：不落 SAF 文档 id / 路径
            )
        }
    }

    /**
     * 登记进清单（导入 + 去重 + 激活，一次原子写）；闸门为写入时刻真实
     * 快照（FR-010）：`mode` 由 `gate.all` 决定（LIVE ⇔ 全 true）。
     */
    fun register(
        repo: BackgroundRepository,
        asset: BackgroundAsset,
        gate: PlaybackGateDto,
    ): Result<BackgroundAsset> {
        val result = repo.update { current ->
            // 同 sha256 幂等（重复导入不占新位）。
            val assets = if (current.assets.any { it.id == asset.id }) {
                current.assets.map { if (it.id == asset.id) asset else it }
            } else {
                current.assets + asset
            }
            if (assets.size > BackgroundContract.MAX_ASSETS) {
                throw IllegalStateException(errorText(BackgroundErrorCode.E_BG_RANGE))
            }
            current.copy(
                assets = assets,
                enabled = true,
                activeId = asset.id,
                playback = current.playback.copy(mode = PlaybackGateSnapshot.modeOf(gate)),
                playbackGate = gate,
                // 闸门不全时 4FPS 采样档同步降级（清单一致性，DC-014 FR-014）。
                samplePolicy = if (gate.all) current.samplePolicy else "SAMPLE_1FPS",
            )
        }
        return result.map { asset }
    }

    /**
     * 导入 / 启用时刻闸门快照（§5.5 / R-14）：按真实环境一次性计算，
     * 不沿用清单旧值；运行期由 BackgroundPolicy.resolve 现算，不回写。
     * decodeOk = `MediaCodecList` 真实探测（WEBM 无硬解写 POSTER，不静默
     * 假装 —— probeDecode 归口 BackgroundWiring）。
     */
    fun importGate(context: Context, mono: Boolean, videoMime: String?): PlaybackGateDto {
        val env = BackgroundEnv(
            apiLevel = Build.VERSION.SDK_INT,
            powerSave = probePowerSave(context),
            lowMemory = isLowRamDevice(context),
            visible = true, // 导入 / 启用发生在设置页（前台）
            mono = mono,
            userOptInLive = true,
            decodeOk = probeDecode(videoMime),
        )
        return PlaybackGateSnapshot.gateOf(env, env.decodeOk)
    }

    // ── 探测（全部基于本地文件，零 URI 回读）─────────────────────

    private fun probe(file: File, mime: String): Probe? = runCatching {
        if (mime.startsWith("video/")) {
            probeVideo(file, mime)
        } else {
            probeImage(file, mime)
        }
    }.getOrNull()

    /** 静态图 / 动图：只探边界（inJustDecodeBounds：零像素分配）。 */
    private fun probeImage(file: File, mime: String): Probe {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val w = bounds.outWidth
        val h = bounds.outHeight
        if (w <= 0 || h <= 0) {
            throw IOException(errorText(BackgroundErrorCode.E_BG_DECODE_FAILED))
        }
        return Probe(
            mime = mime,
            kind = AssetNormalizer.kindOf(mime),
            width = w,
            height = h,
            durationMs = null,
            fps = null,
        )
    }

    private fun probeVideo(file: File, mime: String): Probe {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(file.absolutePath)
            val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull()
                ?: throw IOException(errorText(BackgroundErrorCode.E_BG_DECODE_FAILED))
            val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull()
                ?: throw IOException(errorText(BackgroundErrorCode.E_BG_DECODE_FAILED))
            val durationMs = retriever
                .extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
            return Probe(
                mime = mime,
                kind = "VIDEO",
                width = w,
                height = h,
                durationMs = durationMs,
                // R-15：fps 元数据缺失 → null（不因「无法判定」拒收）。
                fps = retriever
                    .extractMetadata(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE)
                    ?.toDoubleOrNull()?.takeIf { it > 0.0 && it.isFinite() }?.toInt(),
            )
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun nowIso8601(): String =
        java.time.OffsetDateTime.now().toString()

    /** 错误码 → 人话（UI 层直接展示；与 DC-014 §5 表一致）。 */
    fun errorText(code: BackgroundErrorCode): String = code.userMessage
}
