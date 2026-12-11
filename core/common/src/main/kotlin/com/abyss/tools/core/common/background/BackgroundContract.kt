package com.abyss.tools.core.common.background

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * DC-014 · abyss-background-v1 唯一本地数据契约（N-BG-001 §4）。
 *
 * 承载自定义背景资产的本地清单 `background_manifest.json`：
 *  - 解析 / 校验全部落在本纯 JVM 对象（AGENTS.md 模块纪律 5 / ARC-008），
 *    Android 侧只负责 URI → 私有文件 → 契约的搬运；
 *  - 坏 JSON / 未知枚举 / 坏 sha256 / 路径穿越 / 越界数值一律
 *    `Result.failure`，绝不静默降级成「成功」（ADR-007 fail-closed）；
 *  - JSON 沿用仓内既有解析方式（kotlinx.serialization，与 core:update
 *    同款；不引第三方媒体 / 解包库）。
 *
 * 与既有 DC-013（abyss-appearance-prefs-v1 静态图偏好）的分界：
 * 本契约只管动态媒体背景（GIF / 视频 / `.mpkg` 解包媒体），静态图背景
 * 偏好仍由 SettingsRepository 直管（两套互斥，见 N-BG-001 §3.3）。
 *
 * 闸门口径（FR-010 / FR-014）：清单里的 `playback.mode` + `playbackGate`
 * 是**写入时刻**的一致性快照 —— LIVE 必须伴随全 true 闸门（不悄悄改写成
 * POSTER 冒充已播放）；运行期降级由 [BackgroundPolicy.resolve] 按环境
 * 快照现算，不回写清单（回写即伪造闸门，违反 D-5「不静默」纪律）。
 */
object BackgroundContract {

    const val SCHEMA = "abyss-background-v1"

    /** 资产库上限（防私有目录膨胀；DC-014 FR-005）。 */
    const val MAX_ASSETS = 24

    /** SAF 单文件上限（20 MiB）。 */
    const val MAX_SIZE_BYTES = 20L * 1024 * 1024

    /**
     * N-BG-011：从本机壁纸包内提取出的媒体上限（256 MiB）。
     * 仅 `source = LOCAL_MPKG` 可用；直接 SAF 媒体仍走 20 MiB 上限。
     */
    const val MAX_MPKG_MEDIA_BYTES = 256L * 1024 * 1024

    /** scrim 上限（0–0.55）。 */
    const val MAX_SCRIM = 0.55f

    /** 视差系数上限（0–0.2；与 WallpaperScene.PARALLAX_FACTOR 同口径）。 */
    const val MAX_PARALLAX = 0.2f

    private val json = Json {
        ignoreUnknownKeys = false
        prettyPrint = true
    }

    // ── 枚举白名单（fail-closed：未知值拒绝，不静默回落）────────────────

    private val KIND_WHITELIST = setOf("IMAGE", "ANIMATED_IMAGE", "VIDEO", "MPKG_MEDIA")
    private val SOURCE_WHITELIST = setOf("LOCAL_SAF", "BUILTIN_POSTER", "LOCAL_MPKG")
    private val PLAYBACK_WHITELIST = setOf("LIVE", "POSTER")
    private val SAMPLE_WHITELIST = setOf("SAMPLE_1FPS", "SAMPLE_4FPS", "SAMPLE_PAUSED")
    private val FIT_WHITELIST = setOf("CENTER_CROP", "FIT", "PARALLAX")
    private val QUALITY_WHITELIST = setOf("HIGH", "BALANCED", "PERFORMANCE")
    private val GLASS_PROFILE_WHITELIST =
        setOf("AUTO", "LIGHT_NEUTRAL", "DARK_NEUTRAL", "NEUTRAL")
    private val INTERACTION_WHITELIST =
        setOf("TOUCH", "GYRO", "TIME_OF_DAY", "POWER_STATE")
    private val PLAYLIST_WHITELIST = setOf("INTERVAL", "BY_TIME_OF_DAY")
    private val MIME_WHITELIST = setOf(
        "image/jpeg", "image/png", "image/webp", "image/heif", "image/gif", "image/bmp",
        "video/mp4", "video/webm",
    )
    private val EXT_WHITELIST =
        setOf("jpg", "jpeg", "png", "webp", "heif", "gif", "bmp", "mp4", "webm")

    /** 解析（DC-014 FR-001…FR-014 全量 fail-closed 校验）。 */
    fun parse(raw: String): Result<BackgroundSpec> = runCatching {
        val spec = json.decodeFromString<BackgroundSpec>(raw)
        validate(spec).getOrThrow()
    }

    /** 编码（稳定字段顺序，夹具可逐字比对；AC-002 往返一致）。 */
    fun encode(spec: BackgroundSpec): String = json.encodeToString(spec)

    /** 全量校验：parse 内部也走同一函数，encode 前的写入口径一致。 */
    fun validate(spec: BackgroundSpec): Result<BackgroundSpec> = runCatching {
        if (spec.schema != SCHEMA) {
            throw ContractException(BackgroundErrorCode.E_BG_BAD_SCHEMA)
        }
        if (spec.revision < 0) {
            throw ContractException(BackgroundErrorCode.E_BG_RANGE)
        }
        if (spec.assets.size > MAX_ASSETS) {
            throw ContractException(BackgroundErrorCode.E_BG_RANGE)
        }
        if (spec.activeId != null && spec.assets.none { it.id == spec.activeId }) {
            throw ContractException(BackgroundErrorCode.E_BG_RANGE)
        }
        spec.assets.forEach { validateAsset(it) }
        if (spec.playback.mode !in PLAYBACK_WHITELIST) {
            throw ContractException(BackgroundErrorCode.E_BG_UNKNOWN_ENUM)
        }
        if (spec.samplePolicy !in SAMPLE_WHITELIST) {
            throw ContractException(BackgroundErrorCode.E_BG_UNKNOWN_ENUM)
        }
        if (spec.render.fit !in FIT_WHITELIST ||
            spec.render.quality !in QUALITY_WHITELIST ||
            spec.render.glassProfile !in GLASS_PROFILE_WHITELIST
        ) {
            throw ContractException(BackgroundErrorCode.E_BG_UNKNOWN_ENUM)
        }
        // FR-010：LIVE 必须伴随全 true 闸门；缺一即拒绝，不静默改写为 POSTER。
        if (spec.playback.mode == "LIVE" && !spec.playbackGate.all) {
            throw ContractException(BackgroundErrorCode.E_BG_PLAYBACK_GATE_DENIED)
        }
        // FR-014：SAMPLE_4FPS 需播放闸门全 true。
        if (spec.samplePolicy == "SAMPLE_4FPS" && !spec.playbackGate.all) {
            throw ContractException(BackgroundErrorCode.E_BG_PLAYBACK_GATE_DENIED)
        }
        // FR-011：muted 为常量 true（视频 / 动图全程静音）。
        if (!spec.playback.muted) {
            throw ContractException(BackgroundErrorCode.E_BG_RANGE)
        }
        validateInteraction(spec.interaction)
        validatePackage(spec.pkg)
        if (spec.playlist.enabled) {
            if (spec.playlist.mode !in PLAYLIST_WHITELIST) {
                throw ContractException(BackgroundErrorCode.E_BG_UNKNOWN_ENUM)
            }
            if (spec.playlist.mode == "INTERVAL" && spec.playlist.intervalMin < 1) {
                throw ContractException(BackgroundErrorCode.E_BG_RANGE)
            }
            val known = spec.assets.map { it.id }.toSet()
            if (spec.playlist.ids.any { it !in known }) {
                throw ContractException(BackgroundErrorCode.E_BG_RANGE)
            }
            spec.playlist.byTimeOfDay.forEach { r ->
                if (r.hour !in 0..23 || r.id !in known) {
                    throw ContractException(BackgroundErrorCode.E_BG_RANGE)
                }
            }
        }
        if (spec.render.scrim < 0f || spec.render.scrim > MAX_SCRIM) {
            throw ContractException(BackgroundErrorCode.E_BG_RANGE)
        }
        if (spec.render.parallaxFactor < 0f || spec.render.parallaxFactor > MAX_PARALLAX) {
            throw ContractException(BackgroundErrorCode.E_BG_RANGE)
        }
        spec
    }

    private fun validateAsset(a: BackgroundAsset) {
        if (a.kind !in KIND_WHITELIST) {
            throw ContractException(BackgroundErrorCode.E_BG_UNKNOWN_ENUM)
        }
        if (a.source !in SOURCE_WHITELIST) {
            // 禁止 REMOTE / URL 字段进入契约（FR-008 零出站请求）。
            throw ContractException(BackgroundErrorCode.E_BG_UNKNOWN_ENUM)
        }
        if (a.mime !in MIME_WHITELIST) {
            throw ContractException(BackgroundErrorCode.E_BG_UNSUPPORTED_MIME)
        }
        if (!validateDigest(a.sha256) || a.id != a.sha256) {
            throw ContractException(BackgroundErrorCode.E_BG_BAD_DIGEST)
        }
        if (!validateFileRef(a.file)) {
            throw ContractException(BackgroundErrorCode.E_BG_PATH_TRAVERSAL)
        }
        if (a.posterFile != null && !validateFileRef(a.posterFile)) {
            throw ContractException(BackgroundErrorCode.E_BG_PATH_TRAVERSAL)
        }
        val maxBytes = if (a.source == "LOCAL_MPKG") {
            MAX_MPKG_MEDIA_BYTES
        } else {
            MAX_SIZE_BYTES
        }
        if (a.sizeBytes <= 0 || a.sizeBytes > maxBytes) {
            throw ContractException(BackgroundErrorCode.E_BG_RANGE)
        }
        if (a.width <= 0 || a.height <= 0) {
            throw ContractException(BackgroundErrorCode.E_BG_RANGE)
        }
    }

    private fun validateInteraction(i: InteractionConfig) {
        if (i.kinds.any { it !in INTERACTION_WHITELIST }) {
            // AUDIO 或任何音频权限相关字段一律拒绝（FR-012）。
            throw ContractException(BackgroundErrorCode.E_BG_INTERACTION_DENIED)
        }
    }

    private fun validatePackage(p: PackageConfig) {
        if (p.format != "MPKG" && p.format != "NONE") {
            throw ContractException(BackgroundErrorCode.E_BG_UNKNOWN_ENUM)
        }
        // N-BG-007 R-17：sceneFile 走 scene.json 专属口径 —— EXT_WHITELIST
        // 只含媒体扩展名（json 不在内），沿用媒体口径会把每次合法 `.mpkg`
        // 登记整单拒成 E_BG_PATH_TRAVERSAL（登记链断裂点，§3 RCA）。
        if (p.sceneFile != null && !validateSceneFileRef(p.sceneFile)) {
            throw ContractException(BackgroundErrorCode.E_BG_PATH_TRAVERSAL)
        }
        if (p.entryCount > 64 || p.unpackedBytes > 64L * 1024 * 1024 || p.maxRatio > 64) {
            throw ContractException(BackgroundErrorCode.E_BG_MPKG_BOMB)
        }
    }

    /** sceneFile 专属：`backgrounds/` 前缀 + 安全路径 + 文件名恒为 scene.json。 */
    private fun validateSceneFileRef(ref: String): Boolean {
        if (ref.isEmpty() || ref.startsWith("/") || ref.startsWith("\\") ||
            ref.contains("..") || ref.contains('\\')
        ) {
            return false
        }
        val segments = ref.split('/')
        if (segments.size < 2 || segments.first() != "backgrounds") {
            return false
        }
        return segments.last() == MpkgContract.SCENE_FILE
    }

    /** 64 位小写十六进制（FR-003）。 */
    fun validateDigest(hex: String): Boolean =
        hex.length == 64 && hex.all { it in '0'..'9' || it in 'a'..'f' }

    /**
     * 私有目录相对路径白名单校验（FR-002）：
     * 只允许 `backgrounds/<…>.<白名单扩展名>` 形态；绝对路径、`../`、
     * 反斜杠、非白名单扩展名一律拒绝。
     */
    fun validateFileRef(ref: String): Boolean {
        if (ref.isEmpty() || ref.startsWith("/") || ref.startsWith("\\") ||
            ref.contains("..") || ref.contains('\\')
        ) {
            return false
        }
        val segments = ref.split('/')
        if (segments.size < 2 || segments.first() != "backgrounds") {
            return false
        }
        val fileName = segments.last()
        val dot = fileName.lastIndexOf('.')
        if (dot <= 0 || dot == fileName.length - 1) {
            return false
        }
        return fileName.substring(dot + 1).lowercase() in EXT_WHITELIST
    }
}

/** 契约异常：带错误码，UI 层转人话回执（不裸抛给用户）。 */
class ContractException(
    val code: BackgroundErrorCode,
    detail: String? = null,
) : Exception("${code.name}${detail?.let { ": $it" } ?: ""}")

// ── 可序列化 DTO（字段表 = DC-014 §4.2）─────────────────────────────────

@Serializable
data class BackgroundSpec(
    val schema: String = BackgroundContract.SCHEMA,
    val revision: Int = 1,
    val enabled: Boolean = false,
    val activeId: String? = null,
    val assets: List<BackgroundAsset> = emptyList(),
    val render: RenderConfig = RenderConfig(),
    val playback: PlaybackConfig = PlaybackConfig(),
    val samplePolicy: String = "SAMPLE_1FPS",
    val playbackGate: PlaybackGateDto = PlaybackGateDto(),
    val playlist: PlaylistConfig = PlaylistConfig(),
    val interaction: InteractionConfig = InteractionConfig(),
    @SerialName("package") val pkg: PackageConfig = PackageConfig(),
    val systemWallpaper: SystemWallpaperConfig = SystemWallpaperConfig(),
)

@Serializable
data class BackgroundAsset(
    val id: String,
    val kind: String,
    val source: String,
    val file: String,
    val posterFile: String? = null,
    val mime: String,
    val sha256: String,
    val width: Int,
    val height: Int,
    val sizeBytes: Long,
    val durationMs: Long? = null,
    val importedAt: String,
    val uriRef: String? = null,
)

@Serializable
data class RenderConfig(
    val fit: String = "CENTER_CROP",
    val cropLeft: Float = 0f,
    val cropTop: Float = 0f,
    val cropRight: Float = 1f,
    val cropBottom: Float = 1f,
    val parallaxFactor: Float = 0.08f,
    val scrim: Float = 0f,
    val quality: String = "BALANCED",
    val glassProfile: String = "AUTO",
)

/**
 * 写入时刻的闸门快照。默认全 true = v1「一切就绪」模板（LIVE 是 v1 默认
 * 播放模式，ADR-015 D-5）；导入 / 启用时按真实环境快照写入 ——
 * 闸门不满足时写入 mode = POSTER + 对应 false 位，运行期由
 * [BackgroundPolicy] 现算降级，不回写。
 */
@Serializable
data class PlaybackGateDto(
    val apiOk: Boolean = true,
    val decodeOk: Boolean = true,
    val powerOk: Boolean = true,
    val visible: Boolean = true,
    val userOptIn: Boolean = true,
) {
    val all: Boolean get() = apiOk && decodeOk && powerOk && visible && userOptIn
}

@Serializable
data class PlaybackConfig(
    /** v1 默认 LIVE（ADR-015 D-5）；POSTER 仅作能力不达标时的写入档。 */
    val mode: String = "LIVE",
    /** 由 quality 派生（15 / 24 / 30）。 */
    val fps: Int = 24,
    val muted: Boolean = true,
    val loop: Boolean = true,
)

@Serializable
data class PlaylistConfig(
    /** M1 交付（ADR-015 D-7）；无资产时开启等价空集，select 返回 null。 */
    val enabled: Boolean = true,
    val mode: String = "INTERVAL",
    val ids: List<String> = emptyList(),
    val intervalMin: Int = 60,
    val byTimeOfDay: List<TimeRule> = emptyList(),
)

@Serializable
data class TimeRule(
    val hour: Int,
    val id: String,
)

@Serializable
data class InteractionConfig(
    val enabled: Boolean = true,
    /** GYRO 默认不启用（须用户显式开关，N-BG-005 FR-007）。 */
    val kinds: List<String> = listOf("TOUCH", "TIME_OF_DAY", "POWER_STATE"),
    val gyroUserOptIn: Boolean = false,
)

@Serializable
data class PackageConfig(
    val format: String = "NONE",
    val sourceSha256: String? = null,
    val dir: String? = null,
    val entryCount: Int = 0,
    val unpackedBytes: Long = 0,
    val maxRatio: Int = 0,
    val sceneFile: String? = null,
)

@Serializable
data class SystemWallpaperConfig(
    val appliedAt: String? = null,
    val flags: List<String> = emptyList(),
    val lastResult: String? = null,
)
