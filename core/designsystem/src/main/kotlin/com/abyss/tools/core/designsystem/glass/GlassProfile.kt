package com.abyss.tools.core.designsystem.glass

/**
 * 玻璃渲染档位（ARC-005 三层能力的运行期档位枚举 · N-UI-004 §4.5 追加档）。
 *
 * - [FULL]：旧壳全效果（flag 关闭）—— AbyssGlassSurface / 液滴 / lens 全保留；
 * - [PAGING_BRIDGE]：分页过渡壳档 —— 静态 tint、无实时 lens / 无实时 blur，
 *   采样由 BackdropBridge 单点提供，禁止每页各起一份 RenderEffect（D4 裁决：
 *   桥接态可见降级，终态回归 Compose 时恢复全部玻璃资产，见 ADR-018）；
 * - [SAFE]：安全档（CORE-006 同口径）—— RenderSafeMode 降级 / GlassProbe
 *   失败 / 低内存：无玻璃、无弹性、无平移，纯直切。
 *
 * Mono 档（ARC-012）不在此枚举 —— 由 LocalMonoTheme 独立裁决（零动效 +
 * 实底栏 + 中性色板），与玻璃档位正交。
 */
enum class GlassProfile {
    FULL,
    PAGING_BRIDGE,
    SAFE,
}

/**
 * 过渡壳玻璃档位推导（N-UI-004 FR-016 / §4.5）：
 * 安全红线（RenderSafeMode engaged / 低内存）优先级最高，其次过渡壳降级档，
 * 默认全效果。业务 UI 一律经由 glass 包读取档位（AGENTS.md 模块纪律 1），
 * 不得在 :app 直接调 vendor:backdrop。
 */
fun resolveGlassProfile(
    pagingBridgeEnabled: Boolean,
    safemodeEngaged: Boolean,
    lowMemory: Boolean,
): GlassProfile = when {
    safemodeEngaged || lowMemory -> GlassProfile.SAFE
    pagingBridgeEnabled -> GlassProfile.PAGING_BRIDGE
    else -> GlassProfile.FULL
}
