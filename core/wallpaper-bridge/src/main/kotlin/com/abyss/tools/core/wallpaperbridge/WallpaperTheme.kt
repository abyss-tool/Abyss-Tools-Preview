package com.abyss.tools.core.wallpaperbridge

/**
 * N-WP-008 v2.1 §5.2 · T1 语义映射输出（零权限兜底，常驻并行层）。
 *
 * 源头四查询（全部零权限、不读任何像素，完全不触碰 FR-008）：
 * `getWallpaperColors(FLAG_SYSTEM)` + `OnColorsChangedListener`（API 27+）/
 * `getWallpaperId(FLAG_SYSTEM)`（失效键）/ `getWallpaperInfo()`（动态判定）。
 *
 * M0 驱动面：scrim 黑白判定（[wallpaperScrimOf]）+ 设置页状态行 / 色点。
 * M3 colorScheme 主色与表面色注入属后续批次（AbyssTheme 第三色源改造，
 * 与 dynamicColor（Material You）/ mono 双开关的融合另评 —— 本批不碰色板）。
 */
data class WallpaperThemeSnapshot(
    val wallpaperId: Int,
    val isLive: Boolean,
    val primaryColor: Int?,
    val secondaryColor: Int?,
    val tertiaryColor: Int?,
    /** API 31+：HINT_SUPPORTS_DARK_TEXT / HINT_SUPPORTS_DARK_THEME（0 = 无提示）。 */
    val colorHints: Int,
    val capturedAtMs: Long,
) {
    companion object {
        /** API 26 无 WallpaperColors（27+）—— 快照缺席的哨兵语义由 null 表达。 */
        val HINT_SUPPORTS_DARK_TEXT = 0x1
        val HINT_SUPPORTS_DARK_THEME = 0x2
    }
}

/**
 * N-WP-008 v2.1 §5.1 改动点 3 / §10 单测项 · 颜色→scrim 映射（纯 JVM）。
 *
 * 语义与 `inAppWallpaperScrim()`（feature:wallpaper，DC-019）同款口径：
 * 壁纸偏暗（HINT_SUPPORTS_DARK_THEME）→ 深色轻蒙层统一画面（0.12 常量
 * 不参数化）；壁纸偏亮 / 无提示 → 可调浅色蒙层（默认 0.25，值域 0..0.75）。
 * HINT（系统色直方图）优先于自行算亮度（§5.2）；无快照 / 无 hint 时回落
 * 主题明度判定（调用方传 darkTheme）。
 */
fun wallpaperScrimOf(
    snapshot: WallpaperThemeSnapshot?,
    darkTheme: Boolean,
    lightScrim: Float = WALLPAPER_SCRIM_LIGHT_DEFAULT,
): Float {
    val wallpaperIsDark = wallpaperScrimIsDark(snapshot, darkTheme)
    return if (wallpaperIsDark) {
        WALLPAPER_SCRIM_DARK
    } else {
        lightScrim.coerceIn(0f, WALLPAPER_SCRIM_LIGHT_MAX)
    }
}

/**
 * 壁纸明暗单一判定口径（透明度与纱色共用，防两处口径漂移）。
 *
 * 用户反馈「颜色失真 / 太暗」的根因修正：HINT_SUPPORTS_DARK_TEXT 语义
 * 是「暗字可读」—— 即壁纸偏亮；旧实现误把它当暗壁纸处理（命中即盖
 * 0.12 黑纱），亮壁纸被整片压暗失真。现修正为亮壁纸 → 白纱口径；
 * HINT_SUPPORTS_DARK_THEME（壁纸偏暗）→ 黑纱口径不变。
 */
fun wallpaperScrimIsDark(
    snapshot: WallpaperThemeSnapshot?,
    darkTheme: Boolean,
): Boolean = when {
    snapshot == null -> darkTheme
    snapshot.colorHints and WallpaperThemeSnapshot.HINT_SUPPORTS_DARK_THEME != 0 -> true
    snapshot.colorHints and WallpaperThemeSnapshot.HINT_SUPPORTS_DARK_TEXT != 0 -> false
    snapshot.primaryColor != null -> snapshot.primaryColor.isDarkColor()
    else -> darkTheme
}

/** 简化亮度判定（hint 缺席时的兜底；ARGB 直算，不读像素）。 */
internal fun Int.isDarkColor(): Boolean {
    val r = (this shr 16) and 0xFF
    val g = (this shr 8) and 0xFF
    val b = this and 0xFF
    // ITU-R BT.601 加权（与 HINT 同向：感知亮度 < 0.5 判暗）。
    return (0.299f * r + 0.587f * g + 0.114f * b) / 255f < 0.5f
}

/** DC-019 同款常量（不参数化，与 IN_APP_SCRIM_DARK 同值同源注释对齐）。 */
const val WALLPAPER_SCRIM_DARK = 0.12f

/** DC-019 同款默认（0.7 洗白根治口径）。 */
const val WALLPAPER_SCRIM_LIGHT_DEFAULT = 0.25f

/** DC-019 同款值域上限。 */
const val WALLPAPER_SCRIM_LIGHT_MAX = 0.75f

/**
 * N-WP-008 v2.1 §5.5 / §6.1 · 生效态快照工厂（SHL-009：状态行直读，
 * 不藏在注释里）。
 *
 * honestLabel 取降级决策树三列文案（§5.5 表）；invalidatedBy 每态非空
 * （§4.3 失效事件清单，单测钉死）。
 */
fun buildWallpaperSnapshot(
    source: WallpaperSource,
    theme: WallpaperThemeSnapshot?,
    capturedAtMs: Long,
): WallpaperSnapshot = WallpaperSnapshot(
    source = source,
    wallpaperId = theme?.wallpaperId ?: 0,
    isLive = theme?.isLive ?: false,
    primaryColor = theme?.primaryColor,
    secondaryColor = theme?.secondaryColor,
    tertiaryColor = theme?.tertiaryColor,
    colorHints = theme?.colorHints ?: 0,
    honestLabel = wallpaperHonestLabelOf(source),
    invalidatedBy = wallpaperInvalidatorsOf(source),
    capturedAtMs = capturedAtMs,
)

/** §5.5 三列文案（用户可见口径，如实标注不冒充）。 */
fun wallpaperHonestLabelOf(source: WallpaperSource): String = when (source) {
    WallpaperSource.SYSTEM_TRANSPARENCY -> "已同步系统壁纸（含动态壁纸）"
    WallpaperSource.SEMANTIC_COLORS -> "按系统壁纸配色显示，未透传壁纸"
    WallpaperSource.BITMAP_MIRROR -> "已镜像系统壁纸（静态帧）"
    WallpaperSource.FRAME_CAPTURE -> "诊断快照（一次性，实验）"
    WallpaperSource.IN_APP_SCENE -> "应用内背景"
    WallpaperSource.SOLID_COLOR -> "已回退到默认背景"
}

/** §4.3 失效事件登记（每态非空 —— SHL-009 生效态断言）。 */
fun wallpaperInvalidatorsOf(source: WallpaperSource): Set<String> = when (source) {
    WallpaperSource.SYSTEM_TRANSPARENCY ->
        setOf("wallpaper_changed", "probe_rerun", "user_choice_changed")
    WallpaperSource.SEMANTIC_COLORS ->
        setOf("colors_changed", "wallpaper_changed", "mono_changed")
    WallpaperSource.BITMAP_MIRROR ->
        setOf("wallpaper_changed", "shizuku_stopped", "permission_revoked", "process_death")
    WallpaperSource.FRAME_CAPTURE ->
        setOf("wallpaper_changed", "user_exit")
    WallpaperSource.IN_APP_SCENE ->
        setOf("user_choice_changed", "mono_changed")
    WallpaperSource.SOLID_COLOR ->
        setOf("wallpaper_changed")
}
