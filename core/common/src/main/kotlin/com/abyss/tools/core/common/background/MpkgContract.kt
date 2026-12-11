package com.abyss.tools.core.common.background

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * N-BG-005 §3 / ADR-015 D-6 · `.mpkg` 解包契约（纯 JVM，零 Android 依赖）。
 *
 * `.mpkg` 是桌面专有封装，本仓**本地解包**为媒体 + `scene.json`：
 *  - [inspect]：解压前全量校验清单（条目数 / 总字节 / 压缩比 / 路径穿越 /
 *    扩展名白名单），解压炸弹一律 `E_BG_MPKG_BOMB` 拒绝；
 *    scene 判定放宽为「路径安全 + basename 精确等于 scene.json + 全局
 *    唯一」（N-BG-007 FR-005 / R-04：允许 `scenes/scene.json` 子目录）；
 *  - [parseScene]：场景描述 fail-closed 解析（未知 schema / 未知枚举 /
 *    越界视差一律拒绝，不猜版本）；
 *  - 只保留白名单媒体 + `scene.json`；脚本 / so / dex / html 条目不属于
 *    本契约受理范围（inspect 直接拒绝而非「丢弃后继续」—— 语义上包内
 *    出现可执行条目即视为来源不明，fail-closed）。
 */
object MpkgContract {

    /** 解压防护阈值（N-BG-005 FR-002；数值即规格）。 */
    const val MAX_ENTRIES = 64
    const val MAX_UNPACKED_BYTES = 64L * 1024 * 1024
    const val MAX_RATIO = 64

    const val SCENE_SCHEMA = "abyss-scene-v1"
    const val SCENE_FILE = "scene.json"

    /** 只保留媒体 + scene.json（jpg/jpeg/png/webp/heif/gif/mp4/webm）。 */
    val MEDIA_EXTENSIONS =
        setOf("jpg", "jpeg", "png", "webp", "heif", "gif", "mp4", "webm")

    /** zip 条目快照（Android 侧 ZipFile 枚举后转成本类型，隔离平台依赖）。 */
    data class ZipEntryInfo(
        val name: String,
        val size: Long,
        val compressedSize: Long,
        val isDirectory: Boolean,
    )

    /** 解包清单（校验通过后回填，逐项登记进 DC-014 assets[]）。 */
    data class MpkgManifest(
        val mediaEntries: List<ZipEntryInfo>,
        val sceneEntry: ZipEntryInfo?,
        val totalUnpackedBytes: Long,
        val maxRatio: Int,
    )

    private val json = Json {
        ignoreUnknownKeys = false
    }

    /**
     * 解压前全量校验（顺序即规格，N-BG-005 §4）：
     * 条目数 ≤64 → 单条压缩比 ≤64:1 → 解压总字节 ≤64MiB → 路径穿越 /
     * 绝对路径拒绝 → 扩展名白名单（媒体 + scene.json）。
     */
    fun inspect(entries: List<ZipEntryInfo>): Result<MpkgManifest> = runCatching {
        val real = entries.filterNot { it.isDirectory }
        if (real.size > MAX_ENTRIES || entries.size > MAX_ENTRIES) {
            throw ContractException(BackgroundErrorCode.E_BG_MPKG_BOMB, "条目数 ${entries.size} > $MAX_ENTRIES")
        }
        var total = 0L
        var maxRatio = 0
        val media = mutableListOf<ZipEntryInfo>()
        var scene: ZipEntryInfo? = null
        for (e in real) {
            val ratio = if (e.compressedSize > 0) {
                (e.size / e.compressedSize).toInt().coerceAtLeast(1)
            } else {
                if (e.size > 0) Int.MAX_VALUE else 1
            }
            if (ratio > MAX_RATIO) {
                throw ContractException(BackgroundErrorCode.E_BG_MPKG_BOMB, "${e.name} 压缩比 $ratio:$MAX_RATIO")
            }
            if (ratio != Int.MAX_VALUE) maxRatio = maxOf(maxRatio, ratio)
            total += e.size
            if (total > MAX_UNPACKED_BYTES) {
                throw ContractException(BackgroundErrorCode.E_BG_MPKG_BOMB, "解压总量 $total > $MAX_UNPACKED_BYTES")
            }
            if (isTraversal(e.name)) {
                throw ContractException(BackgroundErrorCode.E_BG_MPKG_INVALID, "路径越界 ${e.name}")
            }
            when {
                isSceneEntryName(e.name) -> {
                    // N-BG-007 FR-005：basename 精确相等 + 全局唯一（双 scene 拒绝）。
                    if (scene != null) {
                        throw ContractException(
                            BackgroundErrorCode.E_BG_MPKG_INVALID,
                            "重复 $SCENE_FILE",
                        )
                    }
                    scene = e
                }
                extOf(e.name) in MEDIA_EXTENSIONS -> media += e
                else -> throw ContractException(
                    BackgroundErrorCode.E_BG_MPKG_INVALID,
                    "非白名单条目 ${e.name}",
                )
            }
        }
        if (scene == null) {
            throw ContractException(BackgroundErrorCode.E_BG_MPKG_INVALID, "缺 $SCENE_FILE")
        }
        MpkgManifest(
            mediaEntries = media,
            sceneEntry = scene,
            totalUnpackedBytes = total,
            maxRatio = maxRatio,
        )
    }

    /** `scene.json` fail-closed 解析（未知 schema / 枚举 / 越界视差拒绝）。 */
    fun parseScene(raw: String): Result<SceneDescriptor> = runCatching {
        val scene = json.decodeFromString<SceneDescriptorDto>(raw)
        if (scene.schema != SCENE_SCHEMA) {
            throw ContractException(BackgroundErrorCode.E_BG_SCENE_BAD_SCHEMA)
        }
        if (scene.mediaFile.isBlank() || isTraversal(scene.mediaFile)) {
            throw ContractException(BackgroundErrorCode.E_BG_PATH_TRAVERSAL)
        }
        if (extOf(scene.mediaFile) !in MEDIA_EXTENSIONS) {
            throw ContractException(BackgroundErrorCode.E_BG_UNSUPPORTED_MIME)
        }
        if (scene.parallaxFactor < 0f || scene.parallaxFactor > 0.2f) {
            throw ContractException(BackgroundErrorCode.E_BG_RANGE)
        }
        if (scene.interaction.kinds.any { it !in setOf("TOUCH", "GYRO", "TIME_OF_DAY", "POWER_STATE") }) {
            throw ContractException(BackgroundErrorCode.E_BG_INTERACTION_DENIED)
        }
        SceneDescriptor(
            schema = scene.schema,
            mediaFile = scene.mediaFile,
            loop = scene.loop,
            interaction = scene.interaction,
        )
    }

    /**
     * scene 条目判定（N-BG-007 FR-005 / D-2）：路径安全 + basename 精确
     * 等于 [SCENE_FILE]（子目录合法，如 `scenes/scene.json`）。
     * [BackgroundFileSignature.zipHasSceneJson] 与 [inspect] 共用本口径。
     */
    fun isSceneEntryName(name: String): Boolean =
        !isTraversal(name) && name.substringAfterLast('/') == SCENE_FILE

    /**
     * 主媒体归属校验（FR-005）：`scene.mediaFile` 必须是清单内白名单媒体
     * 条目（防 scene 引用不存在 / 非白名单路径；返回 null = 不归属）。
     */
    fun mediaEntryOf(scene: SceneDescriptor, manifest: MpkgManifest): ZipEntryInfo? =
        manifest.mediaEntries.firstOrNull { it.name == scene.mediaFile }

    private fun isTraversal(name: String): Boolean =
        name.startsWith("/") || name.startsWith("\\") || name.contains("..") ||
            name.contains('\\') || name.startsWith(".")

    private fun extOf(name: String): String {
        val normalized = name.substringAfterLast('/')
        val dot = normalized.lastIndexOf('.')
        return if (dot <= 0) "" else normalized.substring(dot + 1).lowercase()
    }
}

/** 解析后的场景描述（媒体引用 / 循环 / 互动配置）。 */
data class SceneDescriptor(
    val schema: String,
    val mediaFile: String,
    val loop: Boolean,
    val interaction: SceneInteraction,
)

@Serializable
internal data class SceneDescriptorDto(
    val schema: String,
    val mediaFile: String,
    val loop: Boolean = true,
    /** 视差系数（0–0.2；与 WallpaperScene.PARALLAX_FACTOR 同口径）。 */
    val parallaxFactor: Float = 0.08f,
    val interaction: SceneInteraction = SceneInteraction(),
)

@Serializable
data class SceneInteraction(
    val enabled: Boolean = true,
    val kinds: List<String> = listOf("TOUCH", "TIME_OF_DAY", "POWER_STATE"),
    val gyroUserOptIn: Boolean = false,
)
