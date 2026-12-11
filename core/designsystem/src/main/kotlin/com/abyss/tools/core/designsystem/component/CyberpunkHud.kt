package com.abyss.tools.core.designsystem.component

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.dp
import com.abyss.tools.core.designsystem.theme.CyberpunkColors
import com.abyss.tools.core.designsystem.theme.CyberpunkDecor
import com.abyss.tools.core.designsystem.theme.LocalCyberpunkTheme

/**
 * ARC-014 M2 §6.2 → M3 D-14 · 赛博档 HUD 装饰层（扫描线 + 四角 L 角标
 * + 顶部条码装饰条 + 右缘刻度线）。
 *
 *  - **纯装饰层，禁承载信息**（§6.2 红线）：扫描线 alpha 0.05（≤ 0.06
 *    上限），只制造 CRT 静态纹理，不影响任何文字对比度；四角 L 角标为
 *    义眼 HUD 瞄准框语义；条码条 / 刻度线为视频「条码状装饰 / 右缘竖排
 *    刻度」复刻 —— 全部强调元素消费 `colorScheme.primary`（D-13：强调色
 *    子档跟随，红态红条码 / 青态青条码，与视频整体换色语义一致）；
 *  - **穿透点击**：本层只有 drawBehind 绘制，无任何 pointerInput ——
 *    Compose 命中测试只命中输入处理节点，纯绘制层结构性不拦截触摸；
 *  - **零组合成本**：档外整层不组合（if 早退），档内无动画、无状态，
 *    条码段宽为确定性常量表（无运行期随机 —— 截图可复现），减弱动效
 *    无需特判（纯静态纹理，非动效）；
 *  - 装配点：`AbyssRoot` 内容之上、底栏之下（z 序见 §9.1）—— 底栏为
 *    近黑实底，扫描线不覆盖底栏，保持指示条语义干净。
 */
@Composable
fun CyberpunkHudOverlay(modifier: Modifier = Modifier) {
    if (!LocalCyberpunkTheme.current) return
    // D-13：装饰强调色消费当前子档 primary（红态红 / 青态青 / 黄态黄）。
    val accent = MaterialTheme.colorScheme.primary
    Box(
        modifier = modifier
            .fillMaxSize()
            .drawBehind {
                // ── 扫描线：每 4dp 一条 1dp 横线（alpha 0.05，§6.2 红线内）──
                val scanline = CyberpunkColors.On.copy(alpha = CyberpunkDecor.ScanlineAlpha)
                val lineH = CyberpunkDecor.ScanlineHeight.toPx()
                val step = CyberpunkDecor.ScanlineSpacing.toPx()
                var y = 0f
                while (y < size.height) {
                    drawRect(
                        color = scanline,
                        topLeft = Offset(0f, y),
                        size = Size(size.width, lineH),
                    )
                    y += step
                }
                // ── 顶部条码装饰条（M3 D-14，视频条码状装饰复刻）──────────
                // 确定性段宽表（编译期常量，无运行期随机）；亮暗交替 =
                // primary @ 0.22 与 Track @ 0.10 交替，全宽铺满。
                val stripH = CyberpunkDecor.BarcodeStripHeight.toPx()
                var x = 0f
                var segIndex = 0
                while (x < size.width) {
                    val segW = CyberpunkBarcodeSegments[segIndex % CyberpunkBarcodeSegments.size] * density
                    val bright = segIndex % 2 == 0
                    drawRect(
                        color = if (bright) {
                            accent.copy(alpha = CyberpunkDecor.BarcodeBrightAlpha)
                        } else {
                            CyberpunkColors.Track.copy(alpha = CyberpunkDecor.BarcodeDimAlpha)
                        },
                        topLeft = Offset(x, 0f),
                        size = Size(segW, stripH),
                    )
                    x += segW
                    segIndex++
                }
                // ── 右缘刻度线（M3 D-14，视频右缘竖排刻度线复刻）──────────
                val tick = accent.copy(alpha = CyberpunkDecor.EdgeTickAlpha)
                val tickLen = CyberpunkDecor.EdgeTickLength.toPx()
                val tickStroke = CyberpunkDecor.EdgeTickStroke.toPx()
                val tickStep = CyberpunkDecor.EdgeTickSpacing.toPx()
                var ty = tickStep
                while (ty < size.height) {
                    drawLine(
                        color = tick,
                        start = Offset(size.width, ty),
                        end = Offset(size.width - tickLen, ty),
                        strokeWidth = tickStroke,
                    )
                    ty += tickStep
                }
                // ── 四角 L 角标（义眼 HUD 瞄准框，装饰层禁承载信息）──────
                // M3：角标改消费 primary（视频红态红角标口径，子档跟随）。
                val arm = CyberpunkDecor.HudBracketArm.toPx()
                val inset = CyberpunkDecor.HudBracketInset.toPx()
                val stroke = CyberpunkDecor.HudBracketStroke.toPx()
                val bracket = accent.copy(alpha = CyberpunkDecor.HudBracketAlpha)
                val left = inset
                val top = inset
                val right = size.width - inset
                val bottom = size.height - inset
                // 左上
                drawLine(bracket, Offset(left, top + arm), Offset(left, top), stroke)
                drawLine(bracket, Offset(left, top), Offset(left + arm, top), stroke)
                // 右上
                drawLine(bracket, Offset(right - arm, top), Offset(right, top), stroke)
                drawLine(bracket, Offset(right, top), Offset(right, top + arm), stroke)
                // 左下
                drawLine(bracket, Offset(left, bottom - arm), Offset(left, bottom), stroke)
                drawLine(bracket, Offset(left, bottom), Offset(left + arm, bottom), stroke)
                // 右下
                drawLine(bracket, Offset(right - arm, bottom), Offset(right, bottom), stroke)
                drawLine(bracket, Offset(right, bottom), Offset(right, bottom - arm), stroke)
            },
    )
}

/**
 * 条码装饰条确定性段宽表（M3 D-14）：单位 dp，8 段一个循环。
 * 无运行期随机 —— 真机逐帧与 Robolectric 截图测试可复现。
 */
private val CyberpunkBarcodeSegments = intArrayOf(10, 4, 7, 3, 12, 5, 8, 6)
