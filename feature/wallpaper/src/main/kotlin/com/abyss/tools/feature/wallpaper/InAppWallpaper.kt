package com.abyss.tools.feature.wallpaper

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.OpenableColumns
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

/**
 * N-WP-002 · 应用内壁纸（N-WP-009 v3：用户自选本地图片 / 视频）。
 *
 * v3 方向裁决（2026-12-11 用户指令「自定义壁纸是要能自己上传图片或视频」）：
 * 预设光斑主题引擎（WallpaperThemes / WallpaperScene）全量下线，改为
 * **用户从相册选图 / 选视频 → 拷入应用私有目录 → 应用内自渲染**：
 *  - 图片：IO 后台按屏幕尺寸降采样解码，静态铺满（ContentScale.Crop）；
 *  - 视频：MediaMetadataRetriever 逐帧抽取循环（与 .mpkg 动态背景链
 *    PosterExtractor 同一 CPU 解码路线，不引 MediaPlayer / ExoPlayer），
 *    30fps 节流、循环播放、省电冻结；
 *  - 素材拷贝进 `filesDir`（不依赖 SAF 授权跨重启存活，与静态背景链
 *    「私有缓存 + 单一事实源」同纪律；相册 URI 的临时授权不持久）。
 *
 * 与原「设为动态壁纸」系统链的根本差异保持不变：应用与生效完全在本
 * 应用内闭环 —— 点「设为壁纸」即写入本地偏好并翻转渲染层（无系统
 * Intent、无权限、无降级链，任何 ROM 上行为一致）。
 *
 * 分层（对齐 ADR-015 D-3 双平面语义）：
 *  - [InAppWallpaperLayer]：可见播放面 —— 全屏 Compose 渲染，必须位于
 *    `abyssBackdropSource` 采样源 Box 之外（帧更新不触发玻璃重录）；
 *  - [WallpaperGlassBridge]：玻璃采样面 —— 采样源 Box 内底栏区域，视频
 *    以 ≤4 次/秒低频位图快照驱动玻璃重录；图片为静态位图。
 *
 * 优先级：动态背景（.mpkg）> 应用内壁纸 > 静态外观背景 > 纯色；
 * Mono 主题下自动停用（ARC-012 D-8 零色相纪律，与动态背景同口径）。
 */

/** 自定义壁纸素材类型（导入时按系统 MIME 判定，fail-closed）。 */
enum class WallpaperKind(val storage: String) {
    IMAGE("image"),
    VIDEO("video"),
    ;

    companion object {
        /** fail-closed：未知值回落 null（无素材）。 */
        fun fromStorage(raw: String?): WallpaperKind? =
            entries.firstOrNull { it.storage == raw }
    }
}

/**
 * MIME → 素材类型（纯 JVM，可单测）：image 前缀 → 图片，video 前缀 → 视频，
 * 其余（含 null / 非 media）→ null（不支持，导入拒绝）。
 * NB：此处不写 image 斜杠星号的通配形态 —— Kotlin 块注释支持嵌套，
 * 星斜杠字面量会吞掉本 KDoc 的闭合符（CI 实证：Unclosed comment）。
 */
fun wallpaperKindOfMime(mime: String?): WallpaperKind? = when {
    mime == null -> null
    mime.startsWith("image/", ignoreCase = true) -> WallpaperKind.IMAGE
    mime.startsWith("video/", ignoreCase = true) -> WallpaperKind.VIDEO
    else -> null
}

/** 导入结果（人话映射在 UI 层，本类型只承载裁决）。 */
sealed interface WallpaperImportResult {
    /** 成功（素材已拷入私有目录并选为当前素材，未自动启用）。 */
    data class Success(val kind: WallpaperKind) : WallpaperImportResult

    /** 系统未给出 media MIME（不支持的内容类型）。 */
    data object Unsupported : WallpaperImportResult

    /** 超出大小上限（视频 256MiB / 图片 64MiB，与 LOCAL_MPKG 限额同源）。 */
    data object TooLarge : WallpaperImportResult

    /** 拷贝 / 读取失败（URI 失效、IO 异常等）。 */
    data object Failed : WallpaperImportResult
}

/** 视频素材大小上限（与 .mpkg 本地导入限额同源，N-BG-011）。 */
internal const val WALLPAPER_VIDEO_MAX_BYTES = 256L * 1024 * 1024

/** 图片素材大小上限。 */
internal const val WALLPAPER_IMAGE_MAX_BYTES = 64L * 1024 * 1024

class InAppWallpaperController(context: Context) {

    init {
        live = this
    }

    private val appContext: Context = context.applicationContext
    private val prefs: SharedPreferences =
        appContext.getSharedPreferences(WallpaperPrefs.PREFS_NAME, Context.MODE_PRIVATE)

    /** 应用内壁纸开关（Compose state —— 写入即扇出到 AbyssRoot 渲染层）。 */
    var enabled by mutableStateOf(WallpaperPrefs.readInAppEnabled(prefs))
        private set

    /** 当前素材类型（null = 未选择素材）。 */
    var kind by mutableStateOf(WallpaperPrefs.readKind(prefs))
        private set

    /** 当前素材展示名（相册 DISPLAY_NAME；null = 未选择）。 */
    var sourceName by mutableStateOf(prefs.getString(WallpaperPrefs.KEY_SOURCE_NAME, null))
        private set

    /** 素材稳定键（渲染层 LaunchedEffect 的 key：路径 + 类型）。 */
    val sourceKey: String? get() = sourceFile()?.let { "${it.absolutePath}:${kind?.storage}" }

    /**
     * 素材文件（不存在或类型缺失 = 无素材；fail-closed 同步清态，不冒充）。
     */
    fun sourceFile(): File? {
        val k = kind ?: return null
        val file = File(appContext.filesDir, WallpaperPrefs.sourceFileName(k))
        return if (file.isFile) file else null
    }

    /**
     * 导入相册素材：IO 拷贝进私有目录 → 翻转素材态（不自动启用 —— 预览
     * 确认后由 [enable] 生效）。旧素材文件同批覆盖（单一素材槽位）。
     */
    suspend fun importMedia(uri: Uri, displayName: String? = null): WallpaperImportResult =
        withContext(Dispatchers.IO) {
            val resolver = appContext.contentResolver
            val mime = runCatching { resolver.getType(uri) }.getOrNull()
            val kind = wallpaperKindOfMime(mime)
                ?: return@withContext WallpaperImportResult.Unsupported
            val cap = if (kind == WallpaperKind.VIDEO) WALLPAPER_VIDEO_MAX_BYTES else WALLPAPER_IMAGE_MAX_BYTES

            // 大小预检（openAssetFileDescriptor 拿声明长度；-1 = 未知，拷贝期兜底）
            val declared = runCatching {
                resolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
            }.getOrDefault(-1L)
            if (declared > cap) return@withContext WallpaperImportResult.TooLarge

            val target = File(appContext.filesDir, WallpaperPrefs.sourceFileName(kind))
            val copied = runCatching {
                resolver.openInputStream(uri)?.use { input ->
                    target.outputStream().use { output ->
                        var total = 0L
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            total += read
                            if (total > cap) return@runCatching false
                            output.write(buffer, 0, read)
                        }
                        true
                    }
                } ?: false
            }.getOrDefault(false)
            if (!copied) {
                target.delete()
                return@withContext WallpaperImportResult.Failed
            }

            // 展示名：优先调用方传入，缺省查 DISPLAY_NAME，再缺省按类型人话。
            val name = displayName
                ?: runCatching {
                    resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                        ?.use { cursor ->
                            if (cursor.moveToFirst()) cursor.getString(0) else null
                        }
                }.getOrNull()
                ?: if (kind == WallpaperKind.VIDEO) "本地视频" else "本地图片"

            // 清掉另一类型的旧素材（槽位互斥，磁盘不积压）
            val other = File(
                appContext.filesDir,
                WallpaperPrefs.sourceFileName(
                    if (kind == WallpaperKind.VIDEO) WallpaperKind.IMAGE else WallpaperKind.VIDEO,
                ),
            )
            other.delete()

            WallpaperPrefs.writeKind(prefs, kind)
            prefs.edit().putString(WallpaperPrefs.KEY_SOURCE_NAME, name).apply()
            this@InAppWallpaperController.kind = kind
            sourceName = name
            WallpaperImportResult.Success(kind)
        }

    /** 移除素材（未启用态下的显式清空：删文件 + 清偏好；启用态先让位）。 */
    fun clearMedia() {
        if (enabled) disable()
        WallpaperKind.entries.forEach { k ->
            File(appContext.filesDir, WallpaperPrefs.sourceFileName(k)).delete()
        }
        WallpaperPrefs.writeKind(prefs, null)
        prefs.edit().remove(WallpaperPrefs.KEY_SOURCE_NAME).apply()
        kind = null
        sourceName = null
    }

    /** 设为壁纸（应用内即时生效 —— 本地状态翻转，不依赖任何系统组件）。 */
    fun enable() {
        if (kind == null || sourceFile() == null) return
        enabled = true
        WallpaperPrefs.writeInAppEnabled(prefs, true)
    }

    /** 关闭壁纸（回滚零成本：静态链路 / 纯色原样恢复）。 */
    fun disable() {
        enabled = false
        WallpaperPrefs.writeInAppEnabled(prefs, false)
    }

    companion object {

        /**
         * 存活实例登记（AbyssRoot 组合期构造即登记；控制器只持偏好与
         * Compose 状态，Context 取 applicationContext —— 进程级持有无泄漏面）。
         */
        private var live: InAppWallpaperController? = null

        /**
         * N-WP-003 §3.3 · 跨入口静态壁纸让位（MpkgOpenActivity 薄壳无
         * 控制器注入）：写偏好 + 同步存活实例 —— 主壳后台存活时同帧
         * 让位；未存活时下次构造读偏好即生效。替换语义与
         * [InAppWallpaperController.disable] 完全一致。
         */
        fun yieldToStaticWallpaper(context: Context) {
            val prefs = context.getSharedPreferences(WallpaperPrefs.PREFS_NAME, Context.MODE_PRIVATE)
            WallpaperPrefs.writeInAppEnabled(prefs, false)
            live?.enabled = false
        }

        /**
         * N-BG-010（FR-010 · P4）：存活实例只读口 —— 总控卡「切换源」
         * 联动翻开关（主壳后台存活时同帧生效；未存活 null，下次构造读
         * 偏好即生效）。与 yieldToStaticWallpaper 的 live 模式同构。
         */
        fun liveOrNull(): InAppWallpaperController? = live
    }
}

/**
 * 渲染裁决（纯 JVM，可单测）：应用内壁纸是否落到渲染层。
 *
 * 三重闸门：开关本身 / Mono 主题（零色相纪律，ARC-012 D-8）/
 * 动态背景生效（.mpkg 导入资产优先，N-BG-001 §3.3 互斥语义同构）。
 */
fun inAppWallpaperRendered(
    enabled: Boolean,
    mono: Boolean,
    dynamicBackgroundActive: Boolean,
): Boolean = enabled && !mono && !dynamicBackgroundActive

/**
 * 可见面蒙层（纯 JVM，可单测）：按主题明度自动黑 / 白。
 * 浅色蒙层可调（FR-006：默认 0.25，AbyssRoot 从设置读入传参，值域 0..0.75）；
 * 深色蒙层常量保留不参数化（用户素材普遍高对比，深色轻蒙层足够）。
 */
fun inAppWallpaperScrim(darkTheme: Boolean, lightScrim: Float = IN_APP_SCRIM_LIGHT_DEFAULT): Float =
    if (darkTheme) IN_APP_SCRIM_DARK else lightScrim.coerceIn(0f, IN_APP_SCRIM_LIGHT_MAX)

/** DC-019（FR-006 / AC-004）：深色蒙层常量（不参数化）。 */
const val IN_APP_SCRIM_DARK = 0.12f

/** DC-019（FR-006 / AC-004）：浅色蒙层默认（0.7 硬编码根治）。 */
const val IN_APP_SCRIM_LIGHT_DEFAULT = 0.25f

/** DC-019：浅色蒙层值域上限（与 DC-013 scrim 同口径）。 */
const val IN_APP_SCRIM_LIGHT_MAX = 0.75f

/** 视频帧间隔（毫秒，30fps —— 与原光斑引擎帧率口径一致）。 */
internal const val WALLPAPER_FRAME_INTERVAL_MS = 33L

/** 视频解码长边上限（px：画质与 CPU 的平衡点，与 .mpkg 标准档同量级）。 */
internal const val WALLPAPER_VIDEO_DECODE_LONG_EDGE_PX = 1080

/** 玻璃采样频率（毫秒）—— 与 SamplePolicy.SAMPLE_4FPS 的 250ms 同口径。 */
internal const val GLASS_SAMPLE_INTERVAL_MS = 250L

/**
 * 玻璃采样面降采样分母默认档（DC-019 FR-005 / AC-005：1 高清 / 2 默认 /
 * 3 性能；图片素材的采样位图按 1/N 解码，视频共用可见面帧）。
 */
internal const val DEFAULT_GLASS_SNAPSHOT_SCALE = 2

// ── 解码内核（IO 专用；任何失败返回 null，渲染层保持上一帧 / 纯色底）──────

internal object CustomWallpaperDecoder {

    /** 静态图片解码：两遍流式采样（bounds → inSampleSize → 解码）。 */
    fun decodeStill(file: File, longEdgePx: Int): ImageBitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (
            bounds.outWidth / (sample * 2) >= longEdgePx &&
            bounds.outHeight / (sample * 2) >= longEdgePx
        ) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        BitmapFactory.decodeFile(file.absolutePath, opts)?.asImageBitmap()
    }.getOrNull()

    /** 视频时长（毫秒；不可读 = null，调用方按无效素材处理）。 */
    fun videoDurationMs(file: File): Long? = runCatching {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(file.absolutePath)
            retriever
                .extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()
                ?.takeIf { it > 0 }
        } finally {
            runCatching { retriever.release() }
        }
    }.getOrNull()

    /** 视频抽帧：优先 getScaledFrameAtTime 限长边，低版本整帧解码。 */
    fun extractVideoFrame(file: File, atUs: Long, longEdgePx: Int): ImageBitmap? = runCatching {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(file.absolutePath)
            val frame: Bitmap? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                val srcW = retriever
                    .extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                val srcH = retriever
                    .extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                if (srcW > longEdgePx || srcH > longEdgePx) {
                    val scale = longEdgePx.toFloat() / maxOf(srcW, srcH)
                    retriever.getScaledFrameAtTime(
                        atUs,
                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                        (srcW * scale).toInt().coerceAtLeast(1),
                        (srcH * scale).toInt().coerceAtLeast(1),
                    )
                } else {
                    retriever.getFrameAtTime(atUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                }
            } else {
                retriever.getFrameAtTime(atUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            }
            frame?.asImageBitmap()
        } finally {
            runCatching { retriever.release() }
        }
    }.getOrNull()
}

// ── 播放态（可见面与采样面共享单一帧源，BackgroundPlaybackState 同构）──────

/**
 * 自定义壁纸播放态：poster（静态图 / 视频首帧）+ latestFrame（视频当前帧）。
 *
 * 可见面（[InAppWallpaperLayer]）是唯一写入方（IO 解码循环）；玻璃采样面
 * （[WallpaperGlassBridge]）只读 —— 与 BackdropSnapshotBridge 的「两平面
 * 共用同一资产 / 时钟」纪律同构（ADR-015 D-3），视频不双解码。
 */
@Stable
class CustomWallpaperPlayback internal constructor() {
    /** 静态位（图片素材 / 视频首帧；null = 未就绪）。 */
    var poster by mutableStateOf<ImageBitmap?>(null)
        internal set

    /** 视频当前帧（null = 静态图或首帧未升级）。 */
    var latestFrame by mutableStateOf<ImageBitmap?>(null)
        internal set

    /** 解码失败（人话提示与纯色兜底的裁决位）。 */
    var failed by mutableStateOf(false)
        internal set

    internal fun reset() {
        poster = null
        latestFrame = null
        failed = false
    }
}

/** 播放态装配（组合期单实例；离场由渲染层 LaunchedEffect 生命周期收口）。 */
@Composable
fun rememberCustomWallpaperPlayback(): CustomWallpaperPlayback = remember { CustomWallpaperPlayback() }

/** 省电快照（probe 失败回落 false —— 降级为继续播放，不成为崩溃源）。 */
private fun probePowerSave(context: Context): Boolean = runCatching {
    (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isPowerSaveMode ?: false
}.getOrDefault(false)

/**
 * 省电冻结：省电模式广播即时刷新（冻结 = 视频停在当前帧，不耗解码；
 * 与 BackgroundPolicy 省电冻结语义同构；解除即原地续播）。
 */
@Composable
private fun rememberPowerSave(): androidx.compose.runtime.MutableState<Boolean> {
    val context = LocalContext.current
    val powerSave = remember { mutableStateOf(probePowerSave(context)) }
    DisposableEffect(Unit) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, intent: Intent?) {
                powerSave.value = probePowerSave(context)
            }
        }
        context.registerReceiver(receiver, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED))
        onDispose { context.unregisterReceiver(receiver) }
    }
    return powerSave
}

/**
 * N-WP-009 v3 · 可见播放面（双平面之一）。
 *
 * 图片：IO 解码一次静态铺满；视频：MediaMetadataRetriever 30fps 抽帧循环
 *（先生成再替换，无黑帧；循环到头归零续播）；省电冻结时钟（画面静止）。
 * **必须位于 `abyssBackdropSource` 采样源 Box 之外**（帧更新不得使采样
 * 源玻璃重录 —— 玻璃由 [WallpaperGlassBridge] 低频独立供给）。
 *
 * @param playback 播放态（与玻璃采样面共享同一实例 —— 视频单次解码）
 * @param decodeLongEdgePx 解码长边上限（预览面可传更小值省 CPU）
 */
@Composable
fun InAppWallpaperLayer(
    wallpaper: InAppWallpaperController,
    playback: CustomWallpaperPlayback,
    modifier: Modifier = Modifier,
    scrimLight: Float = IN_APP_SCRIM_LIGHT_DEFAULT,
    decodeLongEdgePx: Int = WALLPAPER_VIDEO_DECODE_LONG_EDGE_PX,
    // N-WP-007（FR-014 · P4）：帧心跳回调 —— 仅在视频真实出新帧（省电
    // 冻结 / 静态图不跳）时触发；null = 零开销（默认）。
    onFrameTick: (() -> Unit)? = null,
) {
    val powerSaveState = rememberPowerSave()

    // 装配 / 解码循环（素材键变化即重启；IO 全部 Dispatchers.IO）。
    LaunchedEffect(wallpaper.sourceKey) {
        val key = wallpaper.sourceKey
        val file = wallpaper.sourceFile()
        if (key == null || file == null) {
            playback.reset()
            return@LaunchedEffect
        }
        playback.reset()
        when (wallpaper.kind) {
            WallpaperKind.IMAGE -> {
                val poster = withContext(Dispatchers.IO) {
                    CustomWallpaperDecoder.decodeStill(file, decodeLongEdgePx)
                }
                if (poster != null) playback.poster = poster else playback.failed = true
            }

            WallpaperKind.VIDEO -> {
                val durationMs = withContext(Dispatchers.IO) {
                    CustomWallpaperDecoder.videoDurationMs(file)
                }
                if (durationMs == null) {
                    playback.failed = true
                    return@LaunchedEffect
                }
                // 首帧先行（poster 即终态兜底，后续 latestFrame 原子替换升级）
                val first = withContext(Dispatchers.IO) {
                    CustomWallpaperDecoder.extractVideoFrame(file, 0L, decodeLongEdgePx)
                }
                if (first == null) {
                    playback.failed = true
                    return@LaunchedEffect
                }
                playback.poster = first
                var atUs = 0L
                while (isActive) {
                    delay(WALLPAPER_FRAME_INTERVAL_MS)
                    if (powerSaveState.value) continue // 冻结：画面静止不耗解码
                    atUs += WALLPAPER_FRAME_INTERVAL_MS * 1000
                    if (atUs >= durationMs * 1000) atUs = 0L
                    val frame = withContext(Dispatchers.IO) {
                        runCatching {
                            CustomWallpaperDecoder.extractVideoFrame(file, atUs, decodeLongEdgePx)
                        }.getOrNull()
                    }
                    if (frame != null) {
                        // 先生成再替换：旧帧保留到新帧就绪（无黑帧）
                        playback.latestFrame = frame
                        onFrameTick?.invoke()
                    }
                }
            }

            null -> Unit
        }
    }

    // 蒙层色（黑 / 白按主题明度，同 AppearanceBackdrop / AnimatedBackgroundLayer 口径）。
    val darkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val scrimColor = if (darkTheme) Color.Black else Color.White
    val scrim = inAppWallpaperScrim(darkTheme, scrimLight)

    Box(modifier.clipToBounds()) {
        // 当前帧：视频实时帧 → 首帧/静态图（先就绪先显示，无透明空窗）
        val current = playback.latestFrame ?: playback.poster
        if (current != null) {
            Image(
                bitmap = current,
                contentDescription = null, // 装饰层
                contentScale = ContentScale.Crop,
                // DC-019（FR-008）：显式高质量采样（缩小时保细节）。
                filterQuality = FilterQuality.High,
                modifier = Modifier.fillMaxSize(),
            )
        }
        // 蒙层（对比度兜底）：深色轻蒙层统一画面，浅色重蒙层保正文对比度。
        if (current != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(scrimColor.copy(alpha = scrim)),
            )
        }
    }
}

/**
 * N-WP-009 v3 · 玻璃采样面（双平面之二，液态玻璃兼容的核心）。
 *
 * 必须位于 `abyssBackdropSource` 采样源 Box 之内（底栏采样区，与
 * BackdropSnapshotBridge 同位同口径）：图片 = 静态位图常驻（按采样档
 * 1/N 解码）；视频 = 以 ≤4 次/秒把 [CustomWallpaperPlayback.latestFrame]
 * 替换进采样层（位图替换即整层失效即重录，玻璃折射到壁纸，相位差
 * ≤250ms —— 不冒充实时折射）。
 *
 * @param snapshotScale 采样档（1 高清 / 2 默认 / 3 性能；仅图片素材生效
 * —— 视频帧与可见面共用解码，无独立采样分辨率，如实标注）
 */
@Composable
fun WallpaperGlassBridge(
    wallpaper: InAppWallpaperController,
    playback: CustomWallpaperPlayback,
    modifier: Modifier = Modifier,
    snapshotScale: Int = DEFAULT_GLASS_SNAPSHOT_SCALE,
) {
    val scale = snapshotScale.coerceIn(1, 3)
    val density = LocalDensity.current
    val configuration = LocalConfiguration.current
    val screenLongEdgePx = with(density) {
        maxOf(configuration.screenWidthDp, configuration.screenHeightDp).dp.toPx()
    }.roundToInt()
    // 图片采样位图长边：屏幕长边 / 采样档（玻璃高斯模糊后不可辨）
    val glassDecodeEdge = (screenLongEdgePx / scale).coerceAtLeast(360)

    when (wallpaper.kind) {
        WallpaperKind.IMAGE -> {
            // 静态位图：按采样档解码一次常驻（无循环零重录扰动）
            var glassPoster by remember { mutableStateOf<ImageBitmap?>(null) }
            LaunchedEffect(wallpaper.sourceKey, scale) {
                val file = wallpaper.sourceFile()
                glassPoster = if (file != null) {
                    withContext(Dispatchers.IO) {
                        CustomWallpaperDecoder.decodeStill(file, glassDecodeEdge)
                    }
                } else {
                    null
                }
            }
            val current = glassPoster ?: return
            Image(
                bitmap = current,
                contentDescription = null, // 采样面：只供玻璃折射，非可见内容
                contentScale = ContentScale.Crop,
                filterQuality = FilterQuality.High,
                alignment = Alignment.BottomCenter,
                modifier = modifier,
            )
        }

        WallpaperKind.VIDEO -> {
            // 低频快照：首帧（poster）立即到位，此后 ≤4fps 跟随可见面帧
            var snapshot by remember { mutableStateOf<ImageBitmap?>(null) }
            LaunchedEffect(wallpaper.sourceKey) {
                snapshot = playback.poster
                while (true) {
                    delay(GLASS_SAMPLE_INTERVAL_MS)
                    val next = playback.latestFrame ?: playback.poster
                    if (next != null && next != snapshot) snapshot = next
                }
            }
            val current = snapshot ?: return
            Image(
                bitmap = current,
                contentDescription = null, // 采样面：只供玻璃折射，非可见内容
                contentScale = ContentScale.Crop,
                filterQuality = FilterQuality.High,
                alignment = Alignment.BottomCenter,
                modifier = modifier,
            )
        }

        null -> Unit
    }
}

/** 偏好读写（SharedPreferences "wallpaper_prefs"；v3：素材类型 + 展示名）。 */
object WallpaperPrefs {
    const val PREFS_NAME = "wallpaper_prefs"

    internal const val KEY_KIND = "source_kind"
    internal const val KEY_SOURCE_NAME = "source_name"

    // N-WP-002：应用内壁纸生效开关（状态与渲染完全在本应用内闭环）。
    private const val KEY_IN_APP_ENABLED = "in_app_enabled"

    /** 应用内壁纸是否生效（默认关闭 —— 零打扰纪律）。 */
    fun readInAppEnabled(prefs: SharedPreferences): Boolean =
        prefs.getBoolean(KEY_IN_APP_ENABLED, false)

    fun writeInAppEnabled(prefs: SharedPreferences, enabled: Boolean) {
        prefs.edit().putBoolean(KEY_IN_APP_ENABLED, enabled).apply()
    }

    /** 当前素材类型（未知值回落 null —— fail-closed，不猜测）。 */
    fun readKind(prefs: SharedPreferences): WallpaperKind? =
        WallpaperKind.fromStorage(prefs.getString(KEY_KIND, null))

    fun writeKind(prefs: SharedPreferences, kind: WallpaperKind?) {
        if (kind == null) {
            prefs.edit().remove(KEY_KIND).apply()
        } else {
            prefs.edit().putString(KEY_KIND, kind.storage).apply()
        }
    }

    /** 素材文件名（类型固定槽位；同类型重复导入覆盖，异类型互斥清理）。 */
    fun sourceFileName(kind: WallpaperKind): String = when (kind) {
        WallpaperKind.IMAGE -> "custom_wallpaper_image"
        WallpaperKind.VIDEO -> "custom_wallpaper_video"
    }
}
