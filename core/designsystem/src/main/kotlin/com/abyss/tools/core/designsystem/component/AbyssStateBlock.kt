package com.abyss.tools.core.designsystem.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.abyss.tools.core.common.UiState
import com.abyss.tools.core.designsystem.theme.AbyssSpacing

/**
 * 远端数据统一三态块（N-UI-002 FR-010 / §4.5 组件映射 —— 新增统一件）。
 *
 * 收敛面：`LoadingState` / `ErrorState` / `EmptyState` 在 25 个功能页的
 * 分散调用与「Data 里手写 if-empty 分支」—— 统一为一个按 [UiState]
 * 分发的容器（ARC-007 三态语义零改动，`UiState` 模型不改，§7.2）：
 *
 *  - Loading：只显骨架（[MonoSkeleton] 三行错宽，ARC-012 §9）—— 禁止
 *    显示上次缓存值或「—」（ARC-007 / D-5：「—」只表示不适用）；
 *  - Error：人话错误 + 重试（[ErrorState]，retryable=false 时不给重试
 *    假按钮 —— 死点击红线 pr_guard R1 同构）；
 *  - Data：[isEmpty] 谓词命中 → 空态一句（[EmptyState]）；否则交给
 *    [content] 渲染。
 *
 * 兼容（N-UI-002 §4.5）：既有三个 Composable 保留为薄包装，零破坏
 * 调用点；旧页按 PR-2 ~ PR-5 批次迁移，新页一律优先用本组件。
 *
 * @param isEmpty 空数据判定（如 `{ it.list.isEmpty() }`）；null = 不判空
 *  （Data 直接渲染，调用方自管空态）。
 */
@Composable
fun <T> AbyssStateBlock(
    uiState: UiState<T>,
    modifier: Modifier = Modifier,
    onRetry: (() -> Unit)? = null,
    isEmpty: ((T) -> Boolean)? = null,
    content: @Composable (T) -> Unit,
) {
    when (uiState) {
        UiState.Loading -> SkeletonBlock(modifier = modifier)
        is UiState.Error -> ErrorState(
            message = uiState.message,
            modifier = modifier,
            onRetry = if (uiState.retryable) onRetry else null,
        )
        is UiState.Data -> {
            val value = uiState.value
            if (isEmpty != null && isEmpty(value)) {
                EmptyState(
                    title = "暂无数据",
                    message = "这里空空如也",
                    modifier = modifier,
                )
            } else {
                content(value)
            }
        }
    }
}

/**
 * 骨架占位块（Loading 态唯一视觉，FR-010）：三行错宽 [MonoSkeleton] ——
 * 标题行满宽 20dp 高、正文行 0.72 倍宽、辅助行 0.45 倍宽，与信息卡栅格
 * 同构（§4.3）；不渲染任何假数据文案。
 */
@Composable
fun SkeletonBlock(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = AbyssSpacing.M),
        verticalArrangement = Arrangement.spacedBy(AbyssSpacing.S),
    ) {
        MonoSkeleton(
            modifier = Modifier
                .fillMaxWidth()
                .height(20.dp),
        )
        MonoSkeleton(
            modifier = Modifier
                .fillMaxWidth(0.72f)
                .height(14.dp),
        )
        MonoSkeleton(
            modifier = Modifier
                .fillMaxWidth(0.45f)
                .height(14.dp),
        )
    }
}
