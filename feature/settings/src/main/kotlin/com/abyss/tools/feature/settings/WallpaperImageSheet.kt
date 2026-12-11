package com.abyss.tools.feature.settings

import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.abyss.tools.core.common.background.MpkgContainerKind
import com.abyss.tools.core.common.background.toHumanMessage
import com.abyss.tools.feature.background.MpkgPreviewSource
import com.abyss.tools.core.designsystem.component.rememberSheetHideExit
import androidx.compose.material3.ExperimentalMaterial3Api

/**
 * N-WP-002 §4.4 · 图片壁纸预览面板（ModalBottomSheet，与 MpkgPreviewSheet
 * 同构的三平面：缩略图 / 摘要 / 动作）。
 *
 * 移动端壁纸 App 主行动作：看图 → 设为壁纸。应用走静态外观背景链路
 * （私有缓存 + SettingsRepository 单一事实源），由调用方接线（扫描页
 * 持 settings / wallpaper 控制器）；预览复用 [MpkgPreviewSource] 的
 * IMAGE 形态（两遍流式采样解码，LRU 与清理由扫描页统一管理）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WallpaperImageSheet(
    displayName: String?,
    uri: Uri,
    previewSource: MpkgPreviewSource,
    busy: Boolean,
    onApply: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current

    // 平滑退场（过渡动画优化）：设为壁纸先播 M3 隐场动画再触发应用链路 ——
    // 调用方的状态翻转发生在动画收尾后，弹层不再瞬移消失；busy 守卫语义
    // 不变（隐场期间按钮已不可再点）。
    val sheetState = rememberModalBottomSheetState()
    val exitOnApply = rememberSheetHideExit(sheetState, onApply)

    // 预览三态：加载中 / 失败人话 / 就绪（produceState 自动取消旧加载）。
    val preview by produceState<Result<MpkgPreviewSource.Preview>?>(
        initialValue = null,
        key1 = uri,
    ) {
        value = previewSource.load(context, uri, MpkgContainerKind.IMAGE)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // ── 标题行：显示名 + 图片徽标 ─────────────────────────────
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = displayName ?: "壁纸图片",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "预览",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.secondaryContainer)
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = "图片",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }

            // ── 缩略图平面 ───────────────────────────────────────────
            when (val result = preview) {
                null -> Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(200.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator()
                }
                else -> result.fold(
                    onSuccess = { data ->
                        ImageBody(data)
                        MimeLine(data)
                    },
                    onFailure = { failure ->
                        Text(
                            text = failure.toHumanMessage(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                    },
                )
            }

            // ── 动作行：设为壁纸（移动端壁纸 App 主行动作）────────────
            Button(
                onClick = exitOnApply,
                enabled = !busy && preview?.isSuccess == true,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = MaterialTheme.shapes.large,
            ) {
                Text(
                    // N-BG-010（FR-021 · P4）：静态图明示无动画 ——
                    // 不冒充动态（S5：打开的是静帧是设计语义）。
                    text = if (busy) "正在应用" else "设为壁纸（静态图无动画）",
                    style = MaterialTheme.typography.titleMedium,
                )
            }

            Text(
                text = "设为应用内静态壁纸 · 返回主页即生效",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 图片缩略图（自适应高度 ≤320dp，等比不裁切）。 */
@Composable
private fun ImageBody(data: MpkgPreviewSource.Preview) {
    val bitmap = data.bitmap
    if (bitmap != null) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = "预览图",
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 320.dp)
                .clip(MaterialTheme.shapes.medium),
        )
    } else {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(120.dp)
                .clip(MaterialTheme.shapes.medium)
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = data.containerLabel ?: "图片",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 摘要行（mime 徽标位 —— containerLabel 归一 mime）。 */
@Composable
private fun MimeLine(data: MpkgPreviewSource.Preview) {
    val label = data.containerLabel ?: return
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.tertiary),
        )
        Spacer(Modifier.size(8.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
