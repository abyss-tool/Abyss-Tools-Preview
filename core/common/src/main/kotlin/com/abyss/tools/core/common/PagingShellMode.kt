package com.abyss.tools.core.common

/**
 * N-UI-004 §5.1 · 分页过渡壳导航模式与状态快照（纯 JVM，ARC-008 口径）。
 *
 * [PagingShellMode] 是双壳派发的唯一判别枚举；[PagingNavState] 是过渡壳
 * 运行期状态快照（供埋点 / 降级矩阵 / 无障碍播报读取）。零 Android /
 * 零 View / 零 Compose 依赖 —— 宿主条件（窗口宽度、深度、动效开关）由
 * `:app` 侧实测后作为参数传入，本层只做纯判定（可单测，CI 零 Android）。
 *
 * 消费关系：`:app` 的 `ui/paging` 桥接层与本枚举同批接线；`feature` 模块
 * 永远不引用本文件之外的过渡壳类型（接口隔离，D6）。
 */
enum class PagingShellMode {
    /** 旧壳（v0.11.83 基线）：AnimatedContent + AbyssGlassBottomBar + 单栈。 */
    COMPOSE_LEGACY,

    /** 过渡壳（S1）：BNV + VP2 + 每 tab ComposeView，按 ADR-018 带退出判据。 */
    VIEW_PAGING,
}

/**
 * 过渡壳运行期状态快照。`tabIndex` 非法值不得构造（fail-closed，FR-003 /
 * AC-024：越界一律丢弃回 tab 0，绝不猜测）。
 */
data class PagingNavState(
    val tabIndex: Int,
    val detailDepth: Int,
    val userInputEnabled: Boolean,
    val motionEnabled: Boolean,
) {
    init {
        require(tabIndex in 0..3) { "tabIndex 越界：$tabIndex（四 tab 0..3，FR-003 fail-closed）" }
        require(detailDepth >= 1) { "detailDepth 至少为 1（顶层）：$detailDepth" }
    }
}

/**
 * 双壳派发判定（N-UI-004 FR-002 / §6.4 / §6.5 的纯函数内核）：
 *
 * - `flagEnabled = false` → 恒走旧壳（AC-001：flag 关时 v0.11.83 零回归）；
 * - 宽屏（`compactWidth = false`，≥600dp）→ 不启用过渡壳，沿用
 *   `NavigationSuiteScaffold`（§6.5，避免 BNV 与 rail 双导航并存）；
 * - 详情页（`detailDepth > 1`）→ 回落旧壳分支，横滑由 VP2 侧另行禁用
 *   （FR-002：不出现双套导航并存，AC-002/AC-004）。
 */
fun pagingShellMode(
    flagEnabled: Boolean,
    compactWidth: Boolean,
    detailDepth: Int,
): PagingShellMode {
    require(detailDepth >= 1) { "detailDepth 至少为 1（顶层）：$detailDepth" }
    return if (flagEnabled && compactWidth && detailDepth == 1) {
        PagingShellMode.VIEW_PAGING
    } else {
        PagingShellMode.COMPOSE_LEGACY
    }
}
