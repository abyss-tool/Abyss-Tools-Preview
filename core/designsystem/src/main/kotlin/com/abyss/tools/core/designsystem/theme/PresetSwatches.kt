package com.abyss.tools.core.designsystem.theme

import androidx.compose.ui.graphics.Color

/**
 * 用户可选预设色板（N-UI-002 FR-004 / §4.1 注记）。
 *
 * 收敛面：「用户可选字面色」与「色彩学字面值对」两类预设 —— 语义上
 * 不适用 colorScheme role（用户挑的就是具体色，不是用途），按 M3E
 * 改版 D-1「静态语义色集中在调色板定义层成对定义」同款裁决收口：
 *  - 色值字面量的家 = 本文件（core:designsystem 调色板层，
 *    ui_token_lint T1 扫描面的唯一豁免处，业务页零 hex）；
 *  - 消费方（feature 页的数据模型）一律 `PresetSwatches.*` 取值。
 *
 * 全部刻意避开蓝紫系（工程视觉纪律，与 QrPalette 原注释同源）。
 * Mono 档语义：悬浮球 / 二维码均属 RemoteViews / 画布级渲染（内核
 * 在宿主主题之外），预设色不随三档投影 —— 与 RemoteViewSimPalette
 * 同口径（ARC-012 对渲染内核的零改动裁决）。
 */
object PresetSwatches {
    // ── 灵动岛悬浮球预设（feature:island · IslandColorPreset 消费）────

    /** 悬浮球 · 深渊青。 */
    val IslandAbyssTeal: Color = Color(0xFF14B8A6)

    /** 悬浮球 · 暖橙。 */
    val IslandWarmOrange: Color = Color(0xFFF2762E)

    /** 悬浮球 · 绯红。 */
    val IslandCrimson: Color = Color(0xFFE0455A)

    /** 悬浮球 · 墨绿。 */
    val IslandInkGreen: Color = Color(0xFF2F7D5B)

    // ── 二维码配色预设（feature:qrcraft · QrPalette 消费）──────────────
    //  全部「深色前景 × 浅色背景」：zxing RGBLuminanceSource 按 RGB 加权
    //  亮度，深前景浅背景是稳定可扫的必要条件。

    /** 二维码 · 深渊青（前景 / 背景）。 */
    val QrAbyssFg: Color = Color(0xFF08363E)
    val QrAbyssBg: Color = Color(0xFFE6F6F9)

    /** 二维码 · 深海（前景 / 背景）。 */
    val QrDeepSeaFg: Color = Color(0xFF04222A)
    val QrDeepSeaBg: Color = Color(0xFFBFE9F2)

    /** 二维码 · 墨黑纸白（前景 / 背景）。 */
    val QrInkFg: Color = Color(0xFF141414)
    val QrInkBg: Color = Color(0xFFFFFFFF)

    /** 二维码 · 暖橙（前景 / 背景）。 */
    val QrWarmOrangeFg: Color = Color(0xFF7A3B00)
    val QrWarmOrangeBg: Color = Color(0xFFFFF1E0)

    /** 二维码 · 墨绿（前景 / 背景）。 */
    val QrInkGreenFg: Color = Color(0xFF0C3D26)
    val QrInkGreenBg: Color = Color(0xFFE3F5EB)

    /** 二维码 · 绯红（前景 / 背景）。 */
    val QrCrimsonFg: Color = Color(0xFF77121F)
    val QrCrimsonBg: Color = Color(0xFFFBE9EC)
}
