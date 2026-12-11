package com.abyss.tools.feature.background

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import com.abyss.tools.core.common.background.BackgroundErrorCode
import com.abyss.tools.core.common.background.MpkgContainerKind
import com.abyss.tools.core.common.background.MpkgContract
import com.abyss.tools.core.common.background.MPKG_LABEL_ZIP_SCENE
import com.abyss.tools.core.common.background.PkgmContract
import com.abyss.tools.core.common.background.toHumanMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * N-BG-009 §5.6 / D-5 · 扫描件预览供给（双形态分派，零落盘）。
 *
 *  - PKGM：[PkgmPackageDecoder.open] 全量契约解码（N-BG-008 Stage-2
 *    同口径）→ `preview.gif` 优先 / 首个 IMAGE 条目首帧
 *    （`inSampleSize` 采样 ≤512）+ `project.json` 摘要
 *    （[PkgmContract.projectSummary]，120 字截断）；
 *  - ZIP 场景包：[BoundedZipReader] 只读 `scene.json` 与 `scene.mediaFile`
 *    单条（不整包解压落盘）；主媒体为视频时**诚实回落徽标占位**
 *    （不显示假图）；
 *  - 大包（>256 MiB）由契约解码拒绝并回执人话，不尝试分配大数组；
 *  - 位图仅进程内 LRU（≤8 张），[clearMemory] 由扫描页离开时调用；
 *    解码失败 → null（UI 占位 + 人话），不崩、不阻塞其他条目。
 */
class MpkgPreviewSource(private val decoder: PkgmPackageDecoder = PkgmPackageDecoder()) {

    /** 预览数据（摘要字段缺失即 null —— UI 不猜内容）。 */
    data class Preview(
        val kind: MpkgContainerKind,
        val containerLabel: String?,
        val entryCount: Int? = null,
        val totalDataBytes: Long? = null,
        /** PKGM 分类计数徽标（kind → count，零计数不入列；标签由 UI 层本地化）。 */
        val kindCounts: List<Pair<PkgmContract.EntryKind, Int>> = emptyList(),
        val projectTitle: String? = null,
        val projectType: String? = null,
        val projectDescription: String? = null,
        /** ZIP 场景包：scene.mediaFile 引用。 */
        val sceneMediaFile: String? = null,
        /** ZIP 场景包：白名单媒体条目计数。 */
        val mediaCount: Int? = null,
        /** 缩略图（null = 无图 → 徽标占位，不显示假图）。 */
        val bitmap: Bitmap? = null,
    )

    /** 进程内位图 LRU（FR-023：≤8 张 / ≤512×512，不落盘）。 */
    private val bitmapCache = object : LruCache<String, Preview>(CACHE_MAX) {}

    /** 加载预览（IO 线程；失败经 [toHumanMessage] 人话化由调用方展示）。 */
    suspend fun load(
        context: Context,
        uri: Uri,
        kind: MpkgContainerKind,
        maxDim: Int = MAX_DIM,
    ): Result<Preview> = runCatching {
        withContext(Dispatchers.IO) {
            val appContext = context.applicationContext
            bitmapCache.get(cacheKey(uri, kind))?.let { return@withContext it }
            val preview = when (kind) {
                MpkgContainerKind.PKGM, MpkgContainerKind.PKGV -> loadPkgm(appContext, uri, maxDim)
                MpkgContainerKind.ZIP_SCENE -> loadZipScene(appContext, uri, maxDim)
                MpkgContainerKind.IMAGE -> loadDirectImage(appContext, uri, maxDim)
                MpkgContainerKind.NONE -> throw IllegalStateException(
                    SafBackgroundAssetGateway.errorText(BackgroundErrorCode.E_BG_MPKG_INVALID),
                )
            }
            bitmapCache.put(cacheKey(uri, kind), preview)
            preview
        }
    }

    /** 离开扫描页清空位图缓存（FR-023）。 */
    fun clearMemory() {
        bitmapCache.evictAll()
    }

    // ── PKGM 形态 ───────────────────────────────────────────────────

    private fun loadPkgm(context: Context, uri: Uri, maxDim: Int): Preview {
        // 全量契约解码（fail-closed：坏魔数 / 穿越路径 / 偏移越界 /
        // >256MiB 一律人话拒绝；Stage-1「待校验」在此定夺）。
        val opened = decoder.open(context, uri).getOrElse { failure -> throw failure }
        val manifest = opened.manifest
        val counts = PkgmContract.EntryKind.entries.map { kind ->
            kind to manifest.entries.count { it.kind == kind }
        }.filter { it.second > 0 }
        val summary = manifest.entries.firstOrNull { it.path == "project.json" }?.let { entry ->
            decoder.readText(context, opened, entry).getOrNull()
                ?.let { PkgmContract.projectSummary(it).getOrNull() }
        }
        // 缩略图：preview.gif 优先 → 首个 IMAGE 条目（GIF 首帧）。
        val imageEntry = manifest.entries.firstOrNull {
            it.path == "preview.gif" || it.path.endsWith("/preview.gif")
        } ?: manifest.entries.firstOrNull { it.kind == PkgmContract.EntryKind.IMAGE }
        val bitmap = imageEntry?.let { entry ->
            decoder.readEntry(context, opened, entry).getOrNull()
                ?.let { decodeSampled(it, maxDim) }
        }
        return Preview(
            kind = MpkgContainerKind.PKGM,
            containerLabel = manifest.magic,
            entryCount = manifest.entries.size,
            totalDataBytes = manifest.totalDataBytes,
            kindCounts = counts,
            projectTitle = summary?.title?.takeIf { it.isNotBlank() },
            projectType = summary?.type?.takeIf { it.isNotBlank() },
            projectDescription = summary?.description?.takeIf { it.isNotBlank() },
            bitmap = bitmap,
        )
    }

    // ── ZIP 场景形态 ────────────────────────────────────────────────

    private fun loadZipScene(context: Context, uri: Uri, maxDim: Int): Preview {
        val invalid = SafBackgroundAssetGateway.errorText(BackgroundErrorCode.E_BG_MPKG_INVALID)
        val names = BoundedZipReader.entryNames(context, uri)
        if (names.isEmpty()) throw IllegalStateException(invalid)
        val sceneName = names.firstOrNull { MpkgContract.isSceneEntryName(it) }
            ?: throw IllegalStateException(invalid)
        // 只读 scene.json 单条（≤256KB，不整包解压落盘）。
        val sceneBytes = BoundedZipReader.entryBytes(context, uri, sceneName, SCENE_MAX_BYTES)
            ?: throw IllegalStateException(invalid)
        val scene = MpkgContract.parseScene(sceneBytes.toString(Charsets.UTF_8))
            .getOrElse { failure -> throw IllegalStateException(failure.toHumanMessage()) }
        val mediaCount = names.count { name ->
            name.substringAfterLast('.', "").lowercase() in MpkgContract.MEDIA_EXTENSIONS
        }
        // 缩略图：主媒体为图片时读单条首帧；视频诚实回落徽标占位（D-5）。
        val ext = scene.mediaFile.substringAfterLast('.', "").lowercase()
        val bitmap = if (ext in IMAGE_EXTS) {
            BoundedZipReader.entryBytes(context, uri, scene.mediaFile, MEDIA_MAX_BYTES)
                ?.let { decodeSampled(it, maxDim) }
        } else {
            null
        }
        return Preview(
            kind = MpkgContainerKind.ZIP_SCENE,
            containerLabel = MPKG_LABEL_ZIP_SCENE,
            entryCount = names.size,
            sceneMediaFile = scene.mediaFile,
            mediaCount = mediaCount,
            bitmap = bitmap,
        )
    }

    // ── 普通图片形态（N-WP-002 §4.4）─────────────────────────────
    /**
     * 直接图片预览：两遍流式解码（bounds → 采样解码，不整读字节进内存），
     * ≤maxDim 采样与 mpkg 缩略图同口径；流断 / 坏图 → 人话失败（UI 占位）。
     */
    private fun loadDirectImage(context: Context, uri: Uri, maxDim: Int): Preview {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { input ->
            BitmapFactory.decodeStream(input, null, bounds)
        } ?: throw IllegalStateException("无法读取图片（来源已拒绝授权或已删除）")
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw IllegalStateException("这张图片无法解码，请换一张")
        }
        var sample = 1
        while (
            bounds.outWidth / (sample * 2) >= maxDim ||
            bounds.outHeight / (sample * 2) >= maxDim
        ) {
            sample *= 2
        }
        val bitmap = context.contentResolver.openInputStream(uri)?.use { input ->
            BitmapFactory.decodeStream(
                input,
                null,
                BitmapFactory.Options().apply { inSampleSize = sample },
            )
        }
        return Preview(
            kind = MpkgContainerKind.IMAGE,
            containerLabel = bounds.outMimeType,
            bitmap = bitmap,
        )
    }

    // ── 壁纸图提取（N-WP-003）────────────────────────────────────

    /**
     * N-WP-003 §3.1 · 包内壁纸图提取（「设为壁纸」主行动作的数据面）。
     *
     * PKGM 条目里 [PkgmContract.EntryKind.IMAGE] 按 dataSize 取最大者
     * （壁纸背景图通常是包内最大的图片资产；`preview.gif` 因体积小自然
     * 让位，无需解码比较分辨率）。字节上限与外观缓存 [MAX_WALLPAPER_BYTES]
     * 同口径；任何失败人话化由调用方展示，不落盘、不缓存整包。
     */
    suspend fun extractWallpaperImage(
        context: Context,
        uri: Uri,
    ): Result<PkgmWallpaperImage> = runCatching {
        withContext(Dispatchers.IO) {
            val appContext = context.applicationContext
            val opened = decoder.open(appContext, uri).getOrElse { failure -> throw failure }
            val entry = pickWallpaperEntry(opened.manifest.entries)
                ?: throw IllegalStateException("包内没有可用图片，无法设为壁纸")
            if (entry.dataSize > MAX_WALLPAPER_BYTES) {
                throw IllegalStateException(
                    "包内图片过大（${entry.dataSize / 1024 / 1024} MB，上限 " +
                        (MAX_WALLPAPER_BYTES / 1024 / 1024) + " MB）",
                )
            }
            val bytes = decoder.readEntry(appContext, opened, entry).getOrElse { failure -> throw failure }
            if (bytes.isEmpty()) {
                throw IllegalStateException("包内图片读取失败，请重试")
            }
            PkgmWallpaperImage(bytes = bytes, extension = wallpaperExtension(entry.path))
        }
    }

    // ── 工具 ───────────────────────────────────────────────────────

    private fun cacheKey(uri: Uri, kind: MpkgContainerKind): String = "$kind:${uri}"

    /** 采样解码（≤maxDim；坏字节 → null，不崩）。 */
    private fun decodeSampled(bytes: ByteArray, maxDim: Int): Bitmap? {
        if (bytes.isEmpty()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= maxDim || bounds.outHeight / (sample * 2) >= maxDim) {
            sample *= 2
        }
        return BitmapFactory.decodeByteArray(
            bytes,
            0,
            bytes.size,
            BitmapFactory.Options().apply { inSampleSize = sample },
        )
    }

    private companion object {
        const val CACHE_MAX = 8
        const val MAX_DIM = 512
        const val SCENE_MAX_BYTES = 256 * 1024
        const val MEDIA_MAX_BYTES = 8 * 1024 * 1024
        val IMAGE_EXTS = setOf("jpg", "jpeg", "png", "webp", "gif", "heif")

        /** N-WP-003：包内壁纸图字节上限（与 AppearanceImageCache 单图 32MB 同口径）。 */
        const val MAX_WALLPAPER_BYTES = 32L * 1024 * 1024
    }
}

// ── N-WP-003 · 包内壁纸图选取（纯 JVM，可单测）────────────────────────

/** 提取产物：原始图片字节 + 归一化扩展名（png / jpg / webp / gif）。 */
data class PkgmWallpaperImage(
    val bytes: ByteArray,
    val extension: String,
)

/**
 * N-WP-003 §3.1 · 选取规则（纯函数）：IMAGE 条目按 dataSize 取最大者；
 * 零字节条目忽略（清单炸弹防线）；无 IMAGE 条目 → null（UI 如实置灰）。
 */
internal fun pickWallpaperEntry(entries: List<PkgmContract.PkgmEntry>): PkgmContract.PkgmEntry? =
    entries
        .filter { it.kind == PkgmContract.EntryKind.IMAGE && it.dataSize > 0 }
        .maxByOrNull { it.dataSize }

/** 扩展名归一（classify 只放行 gif/jpg/jpeg/png/webp，其余兜底 png）。 */
internal fun wallpaperExtension(path: String): String =
    when (path.substringAfterLast('.', "").lowercase()) {
        "gif" -> "gif"
        "jpg", "jpeg" -> "jpg"
        "webp" -> "webp"
        else -> "png"
    }
