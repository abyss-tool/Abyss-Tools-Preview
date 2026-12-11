package com.abyss.tools.feature.settings

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.abyss.tools.core.common.background.MpkgContainerKind
import com.abyss.tools.core.common.background.PkgmContract
import com.abyss.tools.core.common.background.toHumanMessage
import com.abyss.tools.feature.background.MpkgPreviewSource
import com.abyss.tools.feature.background.PkgmPackageDecoder
import com.abyss.tools.feature.background.zipEntryNamesAt
import com.abyss.tools.core.designsystem.component.rememberSheetHideExit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * N-BG-009 §5.6 / D-5 · 扫描件预览面板（ModalBottomSheet，零落盘）。
 *
 * 三平面（缩略图 / 摘要 / 动作）双形态分派：
 *  - PKGM：`preview.gif` 首帧 + `project.json` 摘要 + 完整浏览器入口 +
 *    「设为壁纸」主行动作（N-WP-003：提取包内最大图片 → 应用内静态
 *    壁纸链路；无图片条目时如实置灰 —— 预览绝不冒充可播放）；
 *  - ZIP 场景包：`scene.mediaFile` 首帧（视频诚实回落徽标占位）+
 *    条目名只读列表 + 导入转交（用户显式点按，FR-022）。
 *
 * 边界声明固定两行（FR-024，N-WP-003 修订口径）：「手机端不运行桌面
 * 互动脚本」+ PKGM「图片可设为壁纸，互动效果不运行」—— 浏览与提取
 * 均诚实，不冒充可播放。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MpkgPreviewSheet(
    displayName: String?,
    uri: Uri,
    kind: MpkgContainerKind,
    previewSource: MpkgPreviewSource,
    decoder: PkgmPackageDecoder,
    onImportZipScene: () -> Unit,
    onSetWallpaper: () -> Unit,
    wallpaperBusy: Boolean,
    onDismiss: () -> Unit,
    onFeedback: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // 平滑退场（过渡动画优化）：导入 / 设为壁纸先播 M3 隐场动画再回调 ——
    // 调用方的状态翻转发生在动画收尾后，弹层不再瞬移消失；busy 守卫
    // 语义不变（隐场期间动作已不可再点）。
    val sheetState = rememberModalBottomSheetState()
    val exitOnImport = rememberSheetHideExit(sheetState, onImportZipScene)
    val exitOnWallpaper = rememberSheetHideExit(sheetState, onSetWallpaper)

    // N-BG-009 FR-022：PKGM「浏览包内容」→ 复用完整只读浏览器（N-BG-006，
    // 关闭回到预览平面；两个 sheet 不同时存在）。
    var browserPackage by remember {
        mutableStateOf<PkgmPackageDecoder.OpenedPackage?>(null)
    }
    // ZIP 形态「浏览包内容」→ 条目名只读列表（展开态）。
    var zipEntries by remember { mutableStateOf<List<String>?>(null) }

    // N-BG-009 FR-022：PKGM「浏览包内容」→ 复用完整只读浏览器（N-BG-006，
    // 关闭回到预览平面；两个 sheet 不同时存在）。局部化 + 提前返回。
    val browsing = browserPackage
    if (browsing != null) {
        PkgmBrowserSheet(
            opened = browsing,
            decoder = decoder,
            onDismiss = { browserPackage = null },
        )
        return
    }

    // 预览数据（三态：加载中 / 失败人话 / 就绪）。
    val preview by produceState<Result<MpkgPreviewSource.Preview>?>(
        initialValue = null,
        key1 = uri,
        key2 = kind,
    ) {
        value = previewSource.load(context, uri, kind)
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
            // ── 标题行：显示名 + 容器徽标 ─────────────────────────────
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = displayName ?: "壁纸包",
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
                Badge(text = when (kind) {
                    MpkgContainerKind.PKGM -> "移动容器"
                    MpkgContainerKind.PKGV -> "桌面容器"
                    else -> "场景包"
                })
            }

            // ── 缩略图平面 ───────────────────────────────────────────
            when (val result = preview) {
                null -> Box(
                    modifier = Modifier.fillMaxWidth().height(120.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "加载中",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                else -> result.fold(
                    onSuccess = { data -> PreviewBody(data, kind) },
                    onFailure = { failure ->
                        Text(
                            text = failure.toHumanMessage(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                    },
                )
            }

            // ── ZIP 条目名只读列表（FR-022：只枚举语义，不解压）───────
            zipEntries?.let { names ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.medium)
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "包内条目 ${names.size} 项",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 240.dp),
                    ) {
                        items(names.sorted(), key = { it }) { name ->
                            Text(
                                text = name,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            // ── 动作行（FR-022 三动作分派 + N-WP-003 主行动作）─────────
            if (preview?.isSuccess == true) {
                ActionRow(
                    kind = kind,
                    canSetWallpaper = preview?.getOrNull()?.let { data ->
                        data.bitmap != null || data.kindCounts.any { (entryKind, count) ->
                            entryKind == PkgmContract.EntryKind.IMAGE && count > 0
                        }
                    } ?: false,
                    wallpaperBusy = wallpaperBusy,
                    onBrowse = {
                        when (kind) {
                            MpkgContainerKind.PKGM, MpkgContainerKind.PKGV -> scope.launch {
                                val opened = withContext(Dispatchers.IO) {
                                    decoder.open(context, uri)
                                }
                                opened.fold(
                                    onSuccess = { browserPackage = it },
                                    onFailure = { onFeedback(it.toHumanMessage()) },
                                )
                            }
                            else -> if (zipEntries == null) {
                                scope.launch {
                                    val names = withContext(Dispatchers.IO) {
                                        zipEntryNamesAt(context, uri)
                                    }
                                    if (names.isEmpty()) {
                                        onFeedback("包内容读不出来")
                                    } else {
                                        zipEntries = names
                                    }
                                }
                            } else {
                                zipEntries = null
                            }
                        }
                    },
                    onImportZipScene = exitOnImport,
                    onSetWallpaper = exitOnWallpaper,
                    onShowInFiles = {
                        // ACTION_VIEW 兜底（best-effort：授予读权限，失败人话）。
                        runCatching {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, uri)
                                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
                            )
                        }.onFailure { onFeedback("文件管理器打不开") }
                    },
                    onFeedback = onFeedback,
                )
            }

            // ── 边界声明（FR-024，固定两行口径；N-WP-003 修订）─────────
            Text(
                text = "手机端不运行桌面互动脚本",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (kind == MpkgContainerKind.PKGM) {
                Text(
                    text = "图片可设为壁纸，互动效果不运行",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

// ── 缩略图 + 摘要平面 ───────────────────────────────────────────────

@Composable
private fun PreviewBody(
    data: MpkgPreviewSource.Preview,
    kind: MpkgContainerKind,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 缩略图：位图 → Image；无图 → 徽标占位（不显示假图，FR-020）。
        val bitmap = data.bitmap
        if (bitmap != null) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = "预览图",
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
                    text = data.containerLabel ?: "壁纸包",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // 摘要卡（FR-021：容器版本 / 条目数 / 数据字节 / 分类计数 / 摘要）。
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.medium)
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            SummaryLine("容器", data.containerLabel ?: "未知")
            data.entryCount?.let { SummaryLine("条目", "$it 项") }
            data.totalDataBytes?.let { SummaryLine("数据", humanBytes(it)) }
            data.sceneMediaFile?.let { SummaryLine("主媒体", it) }
            data.mediaCount?.let { SummaryLine("媒体条目", "$it 项") }
            data.projectTitle?.let { SummaryLine("标题", it) }
            data.projectType?.let { SummaryLine("类型", it) }
            data.projectDescription?.let { SummaryLine("描述", it) }
            if (kind in setOf(MpkgContainerKind.PKGM, MpkgContainerKind.PKGV) &&
                data.kindCounts.isNotEmpty()
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    data.kindCounts.forEach { (entryKind, count) ->
                        Badge(text = "${kindLabel(entryKind)} $count")
                    }
                }
            }
        }
    }
}

@Composable
private fun SummaryLine(label: String, value: String) {
    Text(
        text = "$label $value",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun Badge(text: String) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.secondaryContainer)
            .padding(horizontal = 8.dp, vertical = 2.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
        )
    }
}

// ── 动作行（N-WP-003：移动端壁纸 App 形态 —— 全宽主行动作优先）────────

@Composable
private fun ActionRow(
    kind: MpkgContainerKind,
    canSetWallpaper: Boolean,
    wallpaperBusy: Boolean,
    onBrowse: () -> Unit,
    onImportZipScene: () -> Unit,
    onSetWallpaper: () -> Unit,
    onShowInFiles: () -> Unit,
    onFeedback: (String) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // ── 主行动作（全宽 52dp，与 WallpaperImageSheet 同形）──────────
        when (kind) {
            // PKGM（N-WP-003）：有图片条目 → 提取包内最大图片设为应用内
            // 壁纸（静态外观背景链路，液态玻璃采样源内渲染）；无图片 →
            // 如实置灰 + 人话（非死点击，D-5 诚实边界不放松）。
            MpkgContainerKind.PKGM -> {
                Button(
                    onClick = if (canSetWallpaper) {
                        onSetWallpaper
                    } else {
                        { onFeedback("包内没有可用图片，无法设为壁纸") }
                    },
                    enabled = canSetWallpaper && !wallpaperBusy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                    shape = MaterialTheme.shapes.large,
                ) {
                    Text(
                        text = if (wallpaperBusy) "正在提取" else "设为壁纸",
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                OutlinedButton(
                    onClick = onImportZipScene,
                    enabled = !wallpaperBusy,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("导入为动态背景")
                }
            }
            // ZIP 场景包：导入转交既有 importAsset 链（用户显式点按）。
            else -> Button(
                onClick = onImportZipScene,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = MaterialTheme.shapes.large,
            ) {
                Text(
                    text = "导入为动态壁纸",
                    style = MaterialTheme.typography.titleMedium,
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onBrowse) {
                Text("浏览包内容")
            }
            TextButton(onClick = onShowInFiles) {
                Text("在文件管理器显示")
            }
        }
        if (kind == MpkgContainerKind.PKGM || kind == MpkgContainerKind.PKGV) {
            Text(
                text = if (canSetWallpaper) "可提取图片或视频，脚本不运行" else "包内没有现成图片",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
