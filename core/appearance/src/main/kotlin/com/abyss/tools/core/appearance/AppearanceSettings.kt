package com.abyss.tools.core.appearance

/**
 * 外观背景偏好数据模型（ARC-013 §5.3 / DC-013 · abyss-appearance-prefs-v1）。
 *
 * 纯 JVM：零 Android 依赖 —— 契约与回落规则可在 CI 零 Android 依赖单测
 * （对齐 ARC-008 / core:update 的接口隔离做法）。偏好单一事实源仍是
 * feature:settings 的 SettingsRepository（D-5 裁决：不新建第二份
 * SharedPreferences），本类型只是其 Compose state 的聚合快照，经
 * [LocalAppearanceSettings] 注入渲染层。
 */

/** 模糊应用范围（ARC-013 §5.2 appearance_bg_blur_target）。 */
enum class BlurTarget {
    GLOBAL,
    HEADER,
    BOTTOM_BAR,
    CARDS,
    ;

    companion object {
        /** fail-closed：未知枚举一律回落 GLOBAL（不静默当作成功，也不抛给用户）。 */
        fun fromStorage(raw: String?): BlurTarget =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: GLOBAL
    }
}

/** 解码画质（降采样分母；ARC-013 §5.2 appearance_bg_quality）。 */
enum class BlurQuality(val downscale: Int) {
    LOW(8),
    BALANCED(4),
    HIGH(2),
    ;

    companion object {
        /** fail-closed：未知枚举一律回落 BALANCED。 */
        fun fromStorage(raw: String?): BlurQuality =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: BALANCED
    }
}

/**
 * 模糊规格：radius 以「降采样后像素」计（ARC-013 §5.3），
 * 静态预模糊内核消费 —— 运行期零 GPU pass（ADR-013-B）。
 */
data class BlurSpec(
    val enabled: Boolean = false,
    val radius: Int = DEFAULT_RADIUS,
    val target: BlurTarget = BlurTarget.GLOBAL,
    val quality: BlurQuality = BlurQuality.BALANCED,
) {
    companion object {
        const val MAX_RADIUS = 32
        const val DEFAULT_RADIUS = 12

        /** fail-closed：越界拒绝（require 抛出）而非静默截断（ADR-007）。 */
        fun radiusOrThrow(raw: Int): Int {
            require(raw in 0..MAX_RADIUS) { "模糊半径越界：$raw（合法区间 0..$MAX_RADIUS）" }
            return raw
        }
    }
}

/**
 * 壁纸填充方式（N-WP-005 · appearance_bg_fit）：决定位图映射到屏幕的
 * 几何语义，与缩放（scale）/ 平移（offset）正交组合。
 */
enum class WallpaperFit {
    /** 裁切填满：等比缩放至覆盖全屏，超出部分裁掉（默认，壁纸语义）。 */
    CROP,
    /** 完整显示：等比缩放至完整可见，不足处留背景底色。 */
    FIT,
    /** 拉伸铺满：宽高各自独立拉伸至全屏（不保比例，可能变形）。 */
    STRETCH,
    ;

    companion object {
        /** fail-closed：未知枚举一律回落 CROP（不静默当作成功，也不抛给用户）。 */
        fun fromStorage(raw: String?): WallpaperFit =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: CROP
    }
}

/**
 * 外观背景聚合设置（ARC-013 §5.2 全表的值域收敛层）：
 * 非法持久化值在读取侧回落默认（见 SettingsRepository 各 property），
 * 本类型到达渲染层时全部为合法域。
 */
data class AppearanceSettings(
    val enabled: Boolean = false,
    val imageUri: String? = null,
    val blur: BlurSpec = BlurSpec(),
    /**
     * 0f..0.75f（DC-013；N-WP-005 默认轻至 0.1 —— 蒙层只兜对比度底，
     * 不再默认压暗 / 洗白壁纸色彩；设壁纸入口直落 0f 全彩）。
     */
    val scrim: Float = 0.1f,
    /** Mono 档强制 true（ADR-013-C）；默认彩色（N-WP-004：壁纸语义下色彩即预期）。 */
    val grayscale: Boolean = false,
    /** 0.8f..3.0f 图片缩放（N-WP-004 扩域：壁纸裁切构图）。 */
    val scale: Float = 1f,
    /** 填充方式（N-WP-005：裁切填满 / 完整显示 / 拉伸铺满）。 */
    val fit: WallpaperFit = WallpaperFit.CROP,
    /**
     * -1f..1f 归一化平移（N-WP-005 · appearance_bg_offset_x/y）：以内容
     * 超出容器的溢出量为基准（±1 = 贴边），绘制期参数不触发重解码；
     * 内容小于容器（FIT 留白态）时渲染层忽略平移保持居中。
     */
    val offsetX: Float = 0f,
    val offsetY: Float = 0f,
) {
    companion object {
        val DISABLED = AppearanceSettings()

        /** fail-closed：越界拒绝（require 抛出）而非静默截断。 */
        fun scrimOrThrow(raw: Float): Float {
            require(raw in 0f..0.75f) { "蒙层越界：$raw（合法区间 0..0.75）" }
            return raw
        }

        /** fail-closed：越界拒绝（require 抛出）而非静默截断。 */
        fun scaleOrThrow(raw: Float): Float {
            require(raw in 0.8f..3f) { "缩放越界：$raw（合法区间 0.8..3.0）" }
            return raw
        }

        /** fail-closed：越界拒绝（require 抛出）而非静默截断。 */
        fun offsetOrThrow(raw: Float): Float {
            require(raw in -1f..1f) { "平移越界：$raw（合法区间 -1..1）" }
            return raw
        }
    }
}

/**
 * Mono 档强制灰度化（ADR-013-C）：单色界面（ARC-012 零色相）下背景位图
 * 必须灰度 —— 在聚合快照上收敛（AbyssRoot / 设置页预览同构调用），
 * 渲染层零感知。
 */
fun AppearanceSettings.monoEnforced(mono: Boolean): AppearanceSettings =
    if (mono) copy(grayscale = true) else this

/**
 * N-WP-006 · 存量蒙层迁移判定（纯 JVM，可单测）。
 *
 * 历史上由**程序写入**的三个蒙层值（非用户主动调整的足迹）：
 *  - `0.45f`：ARC-013 初代默认（`AppearanceSettings.scrim`，#155）；
 *  - `0.25f`：N-WP-004 读取默认（2c9ad89）；
 *  - `0.2f`：N-WP-004「设为壁纸」三入口统一落值（2c9ad89）。
 *
 * N-WP-005 起壁纸语义 = 全彩直出（默认 0.1 / 四入口 0f），但**存量
 * 持久化值升级后原样生效** —— 老用户壁纸继续被历史蒙层罩着（本轮
 * 用户截图三图对照的直接根因之一）。迁移语义：存量值恰等于这三个
 * 程序足迹值时视为「程序写入」，等值迁移到 `0f`；其余任意值 = 用户
 * 主动调整过的偏好，**原样保留**（程序不覆盖用户选择）。
 *
 * 等值比较的可靠性：SharedPreferences putFloat/getFloat 是 IEEE-754
 * 位型精确往返，且历史写入源均为上述字面量常量 —— `==` 判定安全。
 */
fun legacyScrimMigrates(raw: Float): Boolean =
    raw == 0.45f || raw == 0.25f || raw == 0.2f

/**
 * 模糊内核纯函数接口（ARC-013 §5.3 / ADR-013-B）：输入 ARGB 像素数组，
 * 输出同尺寸模糊数组 —— 与 Bitmap 解耦，可 JVM 单测（零 Android 依赖）。
 */
interface BlurKernel {
    fun blur(src: IntArray, w: Int, h: Int, radius: Int): IntArray
}
