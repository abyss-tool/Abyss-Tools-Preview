package com.abyss.tools.core.designsystem.component

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import com.abyss.tools.core.designsystem.theme.AbyssSpacing
import com.abyss.tools.core.designsystem.theme.CyberpunkDecor
import com.abyss.tools.core.designsystem.theme.LocalCyberpunkTheme
import com.abyss.tools.core.designsystem.theme.LocalMonoTheme
import com.abyss.tools.core.designsystem.theme.MonoColors

/**
 * 统一卡片容器（N-UI-002 FR-002 / §4.5 组件映射 —— 新增统一件）。
 *
 * 收敛面：各页散落的 `Box/Surface + 手写 background / padding / clip`
 * 组合 —— 颜色与形状一律走 `MaterialTheme.colorScheme` / `shapes`
 * （ARC-006 唯一入口），动效 / 交互由调用方 modifier 附加。
 *
 * 三档投影（§4.1 颜色）：
 *  - 固定深浅 / 动态取色档：容器 = [containerRole]（默认
 *    `surfaceContainerLow`），内容色 = `onSurface`（组件托管 —— 卡内
 *    `Text` 缺省即得 onSurface，与主题层 `LocalContentColor` 双保险）；
 *  - Mono 档（由 [LocalMonoTheme] 驱动，§4.1 Mono 列）：容器强制
 *    [MonoColors.Surface]（#1C1C1C，卡片底唯一值），内容色
 *    [MonoColors.On]（#FFFFFF，≥17:1）—— 即使调用方传入带色相的
 *    role，Mono 档像素也零色相（R=G=B，ARC-012 D-6）；
 *  - 赛博档（ARC-014 M3 D-14，由 [LocalCyberpunkTheme] 驱动）：卡面加
 *    1dp 强调色描边（colorScheme.primary @ 0.45，强调色子档跟随 —— 红态
 *    红描边 / 青态青描边），复刻视频主题「每个面板双层描边」的 HUD 框线
 *    语言；霓虹只上描边（70-20-10 允许位），描边不承载信息。
 *
 * 栅格（§4.3）：内边距默认 [AbyssSpacing.Card]（16dp）、圆角默认
 * `shapes.large`（16dp —— optical roundness：外 16 − padding 16/2 ≈
 * 内 8 = `shapes.small`，嵌套层级自然成立）；信息密集组件（诊断表 /
 * 终端输出 / 指令面板）可显式传 `shape = MaterialTheme.shapes.medium`
 * 收紧圆角（≤28dp 裁决不变）。
 *
 * 兼容（N-UI-002 D-05 / FR-006）：全新增 API，`SectionHeader` /
 * `InfoRow` / `ListRowCard` 等既有 Composable 签名与 landmarks 字面量
 * 零改动；旧页按 PR-2 ~ PR-5 批次迁移，新页一律优先用本组件。
 */
@Composable
fun AbyssCard(
    modifier: Modifier = Modifier,
    shape: Shape = MaterialTheme.shapes.large,
    containerRole: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    contentPadding: Dp = AbyssSpacing.Card,
    content: @Composable ColumnScope.() -> Unit,
) {
    val mono = LocalMonoTheme.current
    // ARC-014 M3 D-14：赛博档卡面 1dp 强调描边（colorScheme.primary，子档
    // 跟随；Mono 与默认档保持无描边现状，零回归）。
    val cyber = LocalCyberpunkTheme.current
    Surface(
        modifier = modifier,
        shape = shape,
        color = if (mono) MonoColors.Surface else containerRole,
        contentColor = if (mono) MonoColors.On else MaterialTheme.colorScheme.onSurface,
        border = if (cyber && !mono) {
            BorderStroke(
                width = CyberpunkDecor.CardAccentStrokeWidth,
                color = MaterialTheme.colorScheme.primary.copy(
                    alpha = CyberpunkDecor.CardAccentStrokeAlpha,
                ),
            )
        } else {
            null
        },
    ) {
        Column(
            modifier = Modifier.padding(contentPadding),
            content = content,
        )
    }
}
