package com.abyss.tools.core.common

/**
 * N-ICON-001 FR-005 / SEC-010 · 深链恢复闸门决策（C-09，纯 JVM）。
 *
 * 背景：`RestoreAliasActivity`（`abyss://restore`）exported + BROWSABLE
 * 是隐匿模式的功能前提（隐匿后桌面图标全部消失，浏览器/笔记里的链接是
 * 唯一可达入口）—— 但这也意味着**任意第三方 App 都能随时拉起该页**。
 * 旧实现拉起即执行 `restore()`（恢复默认档图标），没有任何用户确认：
 *
 *  · 恶意后台 App 可静默「去隐匿化」，击穿隐匿模式的隐私预期；
 *  · 非隐匿态下深链会重置用户已选图标档位（boy/cyan/red/blue → girl）。
 *
 * 决策（纯函数，零 Android 依赖，可单测）：
 *  · 未隐匿 → [RestoreGateDecision.NO_OP_NOT_HIDDEN]：深链仅在隐匿态有
 *    意义，人话提示后结束，绝不动图标档位；
 *  · 已隐匿 → [RestoreGateDecision.CONFIRM_REQUIRED]：恢复 = 去隐匿化
 *    （SEC-010 高危动作），必须经用户在确认页点头才执行 —— 第三方拉起
 *    只能得到一个可取消的确认页，而不是静默生效。
 *
 * 审计留痕（谁动了图标）由 Activity 侧写入 DiagnosticsLog（N-EXP-002）。
 */
enum class RestoreGateDecision {
    /** 未隐匿：深链无意义，提示后结束，不执行任何组件状态变更。 */
    NO_OP_NOT_HIDDEN,

    /** 已隐匿：恢复前必须经用户确认（SEC-010 高危动作确认纪律）。 */
    CONFIRM_REQUIRED,
}

/** 深链恢复闸门（N-ICON-001 FR-005）。纯函数，输入隐匿真值，输出闸门决策。 */
object RestoreGatePolicy {

    fun resolve(hidden: Boolean): RestoreGateDecision =
        if (hidden) RestoreGateDecision.CONFIRM_REQUIRED else RestoreGateDecision.NO_OP_NOT_HIDDEN
}
