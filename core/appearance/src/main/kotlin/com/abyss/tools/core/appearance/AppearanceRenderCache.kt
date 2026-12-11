package com.abyss.tools.core.appearance

/**
 * N-WP-006 · 壁纸渲染缓存键（纯 JVM，可单测）。
 *
 * 键 = 需要**重新解码 / 模糊**的全部参数指纹（AppearanceBackdrop 旧
 * LaunchedEffect 八键的等价收敛）：imageUri / grayscale / blur 四元
 * （enabled / radius / quality——target 是绘制期布局参数不入键，见下）
 * / 屏参。绘制期参数（scrim / scale / fit / offsetX / offsetY /
 * blur.target）**不入键**：它们即时重组零重解码，入键反而每次调整
 * 都丢弃缓存重渲。
 *
 * 失效安全性（为什么不需要文件指纹）：换壁纸四入口写缓存文件时
 * `bgUri` 必然更新为新的 content:// URI —— 键含 imageUri，换图即
 * miss 即重渲；同一 URI 内容不变是平台契约。`enabled` 不入键：
 * 关→开走渲染层的 enabled 闸（组合位不变 remember 保留旧结果，
 * 结果仍是该 URI 的正确渲染产物）。
 */
fun renderCacheKey(
    settings: AppearanceSettings,
    screenW: Int,
    screenH: Int,
    frost: FrostSpec? = null,
    darkTheme: Boolean = false,
): String = buildString {
    append(settings.imageUri ?: "-")
    append('|').append(settings.grayscale)
    append('|').append(settings.blur.enabled)
    append('|').append(settings.blur.radius)
    append('|').append(settings.blur.quality.name)
    append('|').append(screenW).append('x').append(screenH)
    // N-WP-007 / DC-019（FR-020 · P2b）：磨霜层缓存键独立 —— 高斯
    // 参数不变、只调霜面强度时，sharp / blurred 复用旧产物，仅霜面
    // 重算（霜面变化是像素级处理，必须入键触发重渲染）。
    append("|f:").append(frost?.enabled ?: false)
            .append(':').append(frost?.intensity ?: 0f)
            .append(':').append(darkTheme)
}

/**
 * N-WP-006 · 渲染产物进程级缓存（单 entry）。
 *
 * 用户反馈「壁纸在那一瞬间加载不出来」的渲染侧根因：RenderResult 只
 * 存在组合期 `remember` 里 —— Activity 重建（来电打断 / 低内存回收 /
 * 前后台切换）后组合状态归零，壁纸要重走「120ms 去抖 + IO 全量解码
 * （大图数百 ms）」的冷路径，期间壁纸空窗 = 闪屏观感。
 *
 * 本缓存把成功渲染产物提升到**进程级**（单 entry，键 = 参数指纹）：
 *  - Activity 重建 / 回前台 / 页面导航：组合期同步 peek 命中，**首帧
 *    即上屏**（零延迟零 IO）；
 *  - 参数变化（换图 / 灰度 / 磨砂半径）：新键 miss → 走原渲染管线，
 *    成功后覆盖 entry（旧位图引用自然交由 GC，**绝不 recycle** ——
 *    上层 Image 可能仍持有并在绘制，recycle 会触发 use-after-recycle
 *    崩溃）；
 *  - 渲染失败不缓存（fail-closed：回落纯色，下次组合重试，与
 *    ADR-007 语义一致）；
 *  - 内存上界不变：单 entry = 像素预算（屏 × 2.5 ≈ 26MB）+ 可选磨砂
 *    层，与原单次渲染产物同量级，不新增峰值。
 *
 * 主屏与设置页 1:1 预览卡共享同一键（屏参来自 LocalConfiguration，
 * 两处一致）—— 预览即缓存命中，与「预览即所得」的 N-WP-005 语义
 * 同构。
 */
object AppearanceRenderCache {

    private data class Entry(
        val key: String,
        val result: AppearancePipeline.RenderResult,
    )

    @Volatile
    private var entry: Entry? = null

    /** 命中即返回渲染产物；miss 返回 null（调用方走渲染管线）。 */
    fun peek(key: String): AppearancePipeline.RenderResult? =
        entry?.takeIf { it.key == key }?.result

    /** 渲染成功后覆盖写入（单 entry；旧引用交 GC，不 recycle）。 */
    fun store(key: String, result: AppearancePipeline.RenderResult) {
        entry = Entry(key, result)
    }
}
