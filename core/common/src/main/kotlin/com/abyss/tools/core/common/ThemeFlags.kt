package com.abyss.tools.core.common

/**
 * ARC-014 D-1 · 主题档互斥裁决（纯函数，写入侧单点）。
 *
 * 裁决语义（「后开者胜」）：
 *  - 开启一档 → 另一档强制关闭（无论原先是否开启）；
 *  - 关闭一档 → 另一档保持不动（关闭不产生连带效应）；
 *  - 全局仅三个合法态：`(false, false)`（默认 M3E 玻璃）/ `(true, false)`
 *    （Mono）/ `(false, true)`（赛博）；`(true, true)` 为非法组合，经
 *    任意一次写入后必然消失。
 *
 * 设置仓储的 `monoTheme` / `cyberpunkTheme` 两个 setter 都必须经由本
 * 裁决落值（单一事实源，fail-closed：非法组合在单测矩阵中被拒绝）。
 * 读取侧不再二次裁决 —— 主题装配 `when {}` 分支顺序（mono 优先）构成
 * 防御性兜底：即使持久化层被外部写入坏值，界面也收敛到确定性档位。
 *
 * 放置 core:common（纯 JVM，可单测）：与 [PagingShellMode] /
 * [RenderSafeMode] 同为「模式档位判定内核」先例。
 */
data class ThemeFlags(
    val mono: Boolean,
    val cyberpunk: Boolean,
) {
    /** 合法态判定：`(true, true)` 非法 —— 供单测矩阵与防御性断言消费。 */
    val isLegal: Boolean
        get() = !(mono && cyberpunk)
}

/** 写入侧裁决：切换单色档（后开者胜 —— 开单色即关赛博）。 */
fun ThemeFlags.withMono(enabled: Boolean): ThemeFlags =
    if (enabled) copy(mono = true, cyberpunk = false) else copy(mono = false)

/** 写入侧裁决：切换赛博档（后开者胜 —— 开赛博即关单色）。 */
fun ThemeFlags.withCyberpunk(enabled: Boolean): ThemeFlags =
    if (enabled) copy(cyberpunk = true, mono = false) else copy(cyberpunk = false)
