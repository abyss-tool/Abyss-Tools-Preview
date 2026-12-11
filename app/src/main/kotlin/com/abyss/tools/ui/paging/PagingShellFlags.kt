package com.abyss.tools.ui.paging

/**
 * N-UI-004 · 分页过渡壳灰度开关（P1 骨架，FR-001 / ADR-018 §4.1）。
 *
 * `PAGING_BRIDGE_V1` 默认**关闭**：关闭时 MainActivity 走旧壳，行为与
 * v0.11.83 基线逐字一致；View 树不 inflate、三个 View 系依赖不参与运行期。
 *
 * 为什么是编译期常量而不是用户设置：过渡壳是灰度可回滚开关，不是用户
 * 偏好 —— 窗口开启 / 关闭由发布侧裁决（N-UPD-002 灰度通道语义，P5 起经
 * 灰度配置下发；届时本常量升级为「缺省值 + 配置覆盖」，接口不变）。
 *
 * 消费点：MainActivity 双壳派发（P2 起接线）；`paging:*` Bundle 在 flag
 * 关闭后保留但不读取（fail-closed，ADR-018 §7 一级回滚）。
 */
object PagingShellFlags {
    /** 过渡壳灰度总闸（默认关；开启须走 ADR-018 §5 窗口与灰度流程）。 */
    const val PAGING_BRIDGE_V1: Boolean = false

    /** D8 落点子开关（O-1：VP2 原生 snap vs 停哪落哪，真机 A/B 后定稿）。 */
    const val PAGING_FLAT_SNAP_V1: Boolean = false
}
