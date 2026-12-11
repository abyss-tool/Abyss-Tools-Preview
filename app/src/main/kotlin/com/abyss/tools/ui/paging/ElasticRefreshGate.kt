package com.abyss.tools.ui.paging

import com.abyss.tools.core.common.PagingMotionTokens

/**
 * 弹性 ↔ 刷新互斥裁决（N-UI-004 D5 / FR-012 / §8.4）：按页面契约
 * [PagerTabContract.refreshable] 裁决 overscroll 归属。
 *
 * 实施修正（相对设计稿 §8.4 的 48dp 冻结表，语义不变、机制收敛）：
 * View 侧（ElasticOverScrollLayout）与 Compose 侧（PullToRefreshBox）
 * 经 nestedScrollInterop 互操作，但**跨边界中段交回不支持** —— 下拉手势
 * 一旦在 View 侧被弹性层消费掉前 48dp，Compose 侧 PullToRefreshBox 将
 * 永远收不到完整手势（刷新入口失活，违反「刷新入口必须可见」）。故：
 *
 * - `refreshable = true`（仪表盘版本更新卡 / 插件中心索引）：弹性层从 0dp
 *   起整体让位（[shouldConsumePull] = false），页面内 PullToRefreshBox
 *   自主完成「下拉 → 指示器 → 刷新」（M3 原生手感，零网络逻辑改动）；
 * - `refreshable = false`（或未声明）：全量弹性（0 → MAX 渐近阻尼 + 弹簧
 *   回 0），**零网络请求**（fail-closed，AC-033 抓包断言）。
 *
 * 交回阈值 token 保留（[PagingMotionTokens.ELASTIC_REFRESH_HANDOFF_DP]）：
 * 终态回归 Compose（ADR-018 T-A）后同手势同语言，可在 Compose 内实现
 * 设计稿原表（0~48 弹性 → 冻结 → 交回）。
 */
object ElasticRefreshGate {

    /**
     * 该页下拉是否由 View 侧弹性层消费。
     * refreshable = true 的页 → false（让位页面内 PullToRefreshBox）。
     */
    fun shouldConsumePull(refreshable: Boolean): Boolean = !refreshable

    /** 设计稿交回阈值（终态 Compose 内统一手势时启用，本过渡态保守让位）。 */
    fun handoffThresholdDp(): Float = PagingMotionTokens.ELASTIC_REFRESH_HANDOFF_DP

    /** 冻结档位（终态实现 0~48 弹性 → 冻结 → 交回时消费）。 */
    fun frozenHandoffOffsetDp(): Float = PagingMotionTokens.ELASTIC_REFRESH_HANDOFF_DP
}
