package com.abyss.tools.privilege

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context

/**
 * UsageStats 前台应用传感器（N-ACC-001 FR-002 / N-POL-001 触发源预留）。
 *
 * N-ICON-002（2026-12-10）转**拉取式**：场景化自动切换下线后不再常驻
 * 轮询线程，消费方（`DeviceTelemetrySampler`）按需调 [latestForeground]
 * 取「近窗前台包名」只读快照；无 FGS、无开机自启链（Android 16 行为
 * 变更合规）。
 *
 * 诚实边界（FR-002 原文不变）：
 *  - 未授予使用情况访问权限 → [latestForeground] 返回 null（无数据 ≠
 *    无前台应用），调用方必须「当作未知」而非「当作桌面」（fail-closed）；
 *  - `UsageStatsManager` 无数据 ≠ 无前台应用 —— 绝不猜测、不回退无障碍。
 */
object UsageStatsForegroundSensor {

    /** 事件回看窗口：取近 10s 的 ACTIVITY_RESUMED（容忍一轮丢帧）。 */
    private const val LOOKBACK_MS = 10_000L

    /**
     * 最近一次前台应用包名（近 [LOOKBACK_MS] 窗口内最后一条
     * ACTIVITY_RESUMED）；无权限 / 无数据 / 解析失败 → null（绝不猜）。
     */
    fun latestForeground(context: Context): String? = runCatching {
        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
            ?: return@runCatching null
        val now = System.currentTimeMillis()
        val events = usm.queryEvents(now - LOOKBACK_MS, now)
        var foreground: String? = null
        val event = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            // ACTIVITY_RESUMED（= 1，API 29 命名；26–28 设备上即 MOVE_TO_FOREGROUND
            // 同值常量，编译期内联无运行时差异）
            if (event.eventType == UsageEvents.Event.ACTIVITY_RESUMED) {
                foreground = event.packageName
            }
        }
        foreground?.takeIf { it != context.packageName && it !in SYSTEM_UI_PACKAGES }
    }.getOrNull()

    private val SYSTEM_UI_PACKAGES = setOf("com.android.systemui", "com.android.launcher3")
}
