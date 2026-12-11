package com.abyss.tools.core.common

/**
 * 快捷工具偏好归一化（N-UI-003 R08）：纯 JVM、零 Android 依赖，可直接单测。
 *
 * 存储 contract（`SettingsRepository` / `abyss_settings`）：
 *  - `quick_tool_ids` = 有序、逗号分隔的工具 id 串（如 `system-control,terminal`）；
 *  - 读取必须经 [normalize] 归一化，坏值 fail-closed 回默认表，绝不抛。
 *
 * 归一化规则（顺序固定）：
 *  1. `null` / 空白 → [DEFAULT]；
 *  2. 按逗号切分 → 逐项 trim；
 *  3. 丢弃未知 id（不在 [catalogIds] 合法域内，含空段）；
 *  4. 去重（保序 —— LinkedHashSet 语义，用户排序不被打乱）；
 *  5. 截断到 [MAX] 条；
 *  6. 全部被丢弃 → [DEFAULT]（空态只存在于编辑面板内存态，落盘值永远可渲染）。
 */
object QuickToolsPrefs {

    /** 快捷工具上限（编辑面板「添加」在满额时停用；归一化截断同源）。 */
    const val MAX = 8

    /** 默认快捷工具表 = 既有 `ToolCatalog.QUICK_TOOL_IDS`（降级为「默认表」，不再是唯一数据源）。 */
    val DEFAULT: List<String> = ToolCatalog.QUICK_TOOL_IDS

    /**
     * 归一化存储值为可渲染的有序 id 列表。
     *
     * @param raw        prefs 里的原始串（可能为 null / 坏值 / 超长 / 重复）
     * @param catalogIds 合法 id 域（`ToolCatalog.allIds`）；未知 id 静默丢弃不抛
     */
    fun normalize(raw: String?, catalogIds: Set<String>): List<String> {
        if (raw.isNullOrBlank()) return DEFAULT
        val seen = LinkedHashSet<String>()
        for (token in raw.split(',')) {
            val id = token.trim()
            // 截断在循环内联判定（先到 MAX 先得，后续同批 id 不再入列）
            if (id.isNotEmpty() && id in catalogIds && seen.size < MAX) {
                seen += id
            }
        }
        if (seen.isEmpty()) return DEFAULT
        return seen.toList()
    }
}
