package com.abyss.tools.core.shell

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * 生效态全局登记簿（U3，M3E 改版 §6.1「生效态概览」的数据源）。
 *
 * SHL-009 的 [ActionRunner] 每次裁决（Applied / Reverted / Blocked /
 * ProfileOnly）就地登记：**同一 actionId 后写覆盖先写**（每能力只保留
 * 最近一次生效态 —— 仪表盘四态计数要的是「现在的状态」不是历史流水，
 * 流水归既有诊断中心 DiagnosticsLog 管，两者不重复）。
 *
 * 工程纪律（对齐 DiagnosticsLog 的 object 先例）：core:shell 保持纯 JVM
 * —— 只用 kotlinx.coroutines 的 StateFlow，零 Android 依赖；消费方
 * （app 壳）collectAsState 后映射为纯参数喂给 UI（与 ShizukuUi 的
 * 「app 壳映射、feature 零 AAR 依赖」模式同构）。
 */
object EffectStateStore {

    /** 生效态裁决的四分类（core:shell 侧口径，UI 层各自映射呈现）。 */
    enum class Outcome { APPLIED, REVERTED, BLOCKED, PROFILE_ONLY }

    /** 单条登记：某能力最近一次生效态裁决。 */
    data class Entry(
        val actionId: String,
        val outcome: Outcome,
        val atMs: Long,
    )

    private val _entries = MutableStateFlow<Map<String, Entry>>(emptyMap())

    /** actionId → 最近一次裁决（快照只读视图）。 */
    val entries: StateFlow<Map<String, Entry>> = _entries.asStateFlow()

    /** 登记一次裁决（同 actionId 覆盖）。 */
    fun record(actionId: String, outcome: Outcome, atMs: Long) {
        _entries.update { it + (actionId to Entry(actionId, outcome, atMs)) }
    }

    /** 四分类计数（仪表盘概览行直接消费）。 */
    fun counts(): Map<Outcome, Int> {
        val byOutcome = _entries.value.values.groupingBy { it.outcome }.eachCount()
        return Outcome.entries.associateWith { byOutcome[it] ?: 0 }
    }

    /** 清空（单测隔离 / 诊断页「清除记录」复用）。 */
    fun reset() {
        _entries.value = emptyMap()
    }
}
