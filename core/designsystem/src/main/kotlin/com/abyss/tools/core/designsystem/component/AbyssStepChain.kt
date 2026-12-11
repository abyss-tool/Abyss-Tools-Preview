package com.abyss.tools.core.designsystem.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/**
 * 依赖链步进组（U2 收口②，M3E 改版 §6.4「依赖链 ButtonGroup、当前步
 * shape morph 强调」的本仓数据面适配）：
 *
 * 方案原型的四步（装底座 → 授权 → 等资产 → 装消费方）中「等资产」的
 * 就绪态属底座插件运行时（HandshakeGuide 在插件仓），本仓不可见 ——
 * 按「不静默编造状态」纪律收敛为本仓有真实数据的三步：
 * Linux 底座 / Shizuku 授权 / 承载插件，每步 done/enabled/reason 均由
 * 调用方从真实状态推导，禁止占位假状态。
 *
 * 形状语言（方案 §4.3 + §6.4）：
 *  - 已完成步：check_circle 图标 + 置灰不可点（enabled=false 无点击语义，
 *    非死点击 —— R1 红线）；步名并入朗读（「已完成」）；
 *  - 当前步（首个未完成且可行动）：ToggleButton checked = true →
 *    connected checkedShape（largeIncreased 20dp 胶囊）morph 强调 ——
 *    「下一步去哪」在余光里可见；
 *  - 未就绪步：enabled = false，原因由调用方在卡片状态行给出（不猜）。
 *
 * connected*ButtonShapes（material3 1.5.0 稳定 API）负责首/中/尾的
 * 视觉续接；形状全部取 MaterialTheme.shapes 十级阶梯 token（ARC-006
 * FR-002：业务页不硬编码，本文件在调色板定义层豁免面内）。
 *
 * 布局注：1.5.0 的 ButtonGroup 容器带必传 overflowIndicator（溢出指示
 * 器，面向动态长度组）；本组件步数固定 ≤3 永不溢出，直排 Row +
 * connected 形状的视觉语言等价（CI run #47924671523 实证签名后简化）。
 */
data class AbyssStep(
    /** 短标签（步名，如「Linux 底座」）。 */
    val label: String,
    /** 已完成（真实状态推导；完成步显示 check 并转为不可点）。 */
    val done: Boolean,
    /** 可行动（未完成且当前可执行）；false 时置灰且不可点。 */
    val enabled: Boolean = true,
    /** 未就绪/不可行动的人话原因（供调用方状态行展示）。 */
    val reason: String? = null,
)

@Composable
fun AbyssStepChain(
    steps: List<AbyssStep>,
    onStepClick: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (steps.isEmpty()) return
    // 当前步 = 首个未完成步；全部完成时无当前步（末步已完成形态收尾）
    val current = steps.indexOfFirst { !it.done }
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        steps.forEachIndexed { index, step ->
            // 形状三连：checked = largeIncreased（当前步胶囊强调），
            // pressed / 默认 = large（40dp 按钮档，§4.3 阶梯 token）
            val shapes = when {
                index == 0 -> ButtonGroupDefaults.connectedLeadingButtonShapes(
                    checkedShape = MaterialTheme.shapes.largeIncreased,
                    pressedShape = MaterialTheme.shapes.large,
                    shape = MaterialTheme.shapes.large,
                )
                index == steps.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes(
                    checkedShape = MaterialTheme.shapes.largeIncreased,
                    pressedShape = MaterialTheme.shapes.large,
                    shape = MaterialTheme.shapes.large,
                )
                else -> ButtonGroupDefaults.connectedMiddleButtonShapes(
                    checkedShape = MaterialTheme.shapes.largeIncreased,
                    pressedShape = MaterialTheme.shapes.large,
                    shape = MaterialTheme.shapes.large,
                )
            }
            val done = step.done
            // 完成步 / 未就绪步均置灰不可点（enabled=false 不产生点击语义，
            // 与「收了 onClick 却无动作」的死点击红线相反）；仅可行动步接线。
            val actionable = !done && step.enabled
            ToggleButton(
                checked = index == current,
                onCheckedChange = { onStepClick(index) },
                enabled = actionable,
                shapes = shapes,
                icon = {
                    if (done) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null, // 步名由 content 朗读，图标不重复
                        )
                    }
                },
                content = {
                    Text(
                        text = step.label,
                        // 语义完整化：完成/当前/未就绪状态并入朗读（不只读步名）
                        modifier = Modifier.semantics {
                            contentDescription = when {
                                done -> "${step.label}（已完成）"
                                !step.enabled -> "${step.label}（未就绪）"
                                else -> "${step.label}（当前步）"
                            }
                        },
                    )
                },
            )
        }
    }
}
