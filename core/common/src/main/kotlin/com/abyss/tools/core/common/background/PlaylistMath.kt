package com.abyss.tools.core.common.background

/**
 * N-BG-003 §3.1 / ADR-015 D-7 · 播放列表数学（纯 JVM）。
 *
 * 两种模式（M1 交付）：
 *  - INTERVAL：间隔循环 —— 播满 [PlaylistConfig.intervalMin] 分钟换下一个；
 *  - BY_TIME_OF_DAY：按一天中的时间（hour → id）切换场景媒体。
 *
 * 切换方「先生成新快照再原子替换」由调用方（渲染层）承担，本对象只做
 * 无副作用的选择计算。
 */
object PlaylistMath {

    /**
     * 间隔模式选片：返回本轮应显示的资产 id。
     *
     * @param ids 播放列表资产 id（有序循环）
     * @param intervalMin 间隔（分钟，≥1）
     * @param startMinutes 起播以来经过的分钟数（单调递增）
     * @param startIndex 起播时的列表下标（进程内保持，冷启重算）
     * @return 空列表 → null；否则 `ids[(startIndex + startMinutes / intervalMin) % size]`
     */
    fun selectByInterval(
        ids: List<String>,
        intervalMin: Int,
        startMinutes: Int,
        startIndex: Int = 0,
    ): String? {
        if (ids.isEmpty()) return null
        if (intervalMin < 1) return ids.first()
        val safeIndex = startIndex.coerceAtLeast(0)
        return ids[(safeIndex + startMinutes / intervalMin).mod(ids.size)]
    }

    /**
     * 按时间选片：当前小时命中的规则（同小时取首条），无命中回落
     * [fallbackId]；规则集为空 → null。
     */
    fun selectByTimeOfDay(
        rules: List<TimeRule>,
        nowMinutes: Int,
        fallbackId: String? = null,
    ): String? {
        if (rules.isEmpty()) return fallbackId
        val hour = (nowMinutes / 60).mod(24)
        return rules.firstOrNull { it.hour == hour }?.id
            ?: fallbackId
            ?: rules.minByOrNull { (it.hour - hour).mod(24) }?.id
    }

    /**
     * 统一入口（契约 + 时钟 → 应显示的 assetId）：
     * 播放列表关闭 / 空集 → null = 沿用 [spec] 当前 activeId；
     * 主模式无命中 → 回落另一模式；两模式都空 → null。
     */
    fun select(
        spec: BackgroundSpec,
        nowMinutes: Int,
        startMinutes: Int = 0,
        startIndex: Int = 0,
    ): String? {
        if (!spec.playlist.enabled) return null
        return when (spec.playlist.mode) {
            "BY_TIME_OF_DAY" ->
                selectByTimeOfDay(spec.playlist.byTimeOfDay, nowMinutes)
                    ?: selectByInterval(spec.playlist.ids, spec.playlist.intervalMin, startMinutes, startIndex)
            else ->
                selectByInterval(spec.playlist.ids, spec.playlist.intervalMin, startMinutes, startIndex)
                    ?: selectByTimeOfDay(spec.playlist.byTimeOfDay, nowMinutes)
        }
    }
}
