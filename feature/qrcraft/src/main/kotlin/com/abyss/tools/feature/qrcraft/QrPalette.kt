package com.abyss.tools.feature.qrcraft

import androidx.compose.ui.graphics.Color
import com.abyss.tools.core.designsystem.theme.PresetSwatches

/** 一组配色预设（前景 = 码点色，背景 = 静区/底色）。 */
data class QrColorPreset(
    val name: String,
    val foreground: Color,
    val background: Color,
)

/**
 * 二维码配色常量（唯一来源 —— 十六进制全部集中在此，禁止散落硬编码）。
 *
 * 全部「深色前景 × 浅色背景」：zxing 的 RGBLuminanceSource 按 RGB 加权算
 * 亮度，深前景浅背景是稳定可扫的必要条件；刻意避开纯蓝紫系（工程视觉纪律）。
 * 色系：深渊青（onSurface 同族）两档 + 墨黑纸白 + 暖橙 + 墨绿 + 绯红。
 */
object QrPalette {

    // N-UI-002 FR-004：色彩学字面值对收敛到 core:designsystem 调色板层
    // （PresetSwatches —— 业务页零 hex），本对象只留编排与命名。
    val presets: List<QrColorPreset> = listOf(
        QrColorPreset(name = "深渊青", foreground = PresetSwatches.QrAbyssFg, background = PresetSwatches.QrAbyssBg),
        QrColorPreset(name = "深海", foreground = PresetSwatches.QrDeepSeaFg, background = PresetSwatches.QrDeepSeaBg),
        QrColorPreset(name = "墨黑纸白", foreground = PresetSwatches.QrInkFg, background = PresetSwatches.QrInkBg),
        QrColorPreset(name = "暖橙", foreground = PresetSwatches.QrWarmOrangeFg, background = PresetSwatches.QrWarmOrangeBg),
        QrColorPreset(name = "墨绿", foreground = PresetSwatches.QrInkGreenFg, background = PresetSwatches.QrInkGreenBg),
        QrColorPreset(name = "绯红", foreground = PresetSwatches.QrCrimsonFg, background = PresetSwatches.QrCrimsonBg),
    )
}
