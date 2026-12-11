package com.abyss.tools.feature.settings

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.abyss.tools.core.common.background.PkgmContract
import com.abyss.tools.feature.background.PkgmPackageDecoder
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * N-BG-006 §3.3 · PKGM 真实容器只读浏览器（ModalBottomSheet 三平面）。
 *
 *  - 概览平面：容器版本 / 条目数 / 数据字节 + `project.json` 摘要卡；
 *  - 列表平面：路径字典序 LazyColumn，分类徽标 + 人类可读大小；
 *  - 详情平面：JSON prettyJson 重排 / 着色器等宽原文 / 图片位图 /
 *    二进制元信息（魔数 + 字节数）。
 *
 * 零落盘（FR-008）：条目经 [PkgmPackageDecoder] 随机访问读取，
 * 关闭即无痕；不执行任何条目内容（fail-closed 浏览）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PkgmBrowserSheet(
    opened: PkgmPackageDecoder.OpenedPackage,
    decoder: PkgmPackageDecoder,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var selected by remember { mutableStateOf<PkgmContract.PkgmEntry?>(null) }
    var summary by remember { mutableStateOf<PkgmContract.PkgmProjectSummary?>(null) }

    // project.json 摘要（FR-004）：缺失 / 失败静默隐藏摘要卡（非错误态）。
    LaunchedEffect(Unit) {
        opened.manifest.entries.firstOrNull { it.path == "project.json" }?.let { entry ->
            withContext(Dispatchers.IO) { decoder.readText(context, opened, entry) }
                .getOrNull()
                ?.let { PkgmContract.projectSummary(it).getOrNull() }
                ?.let { summary = it }
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (selected == null) {
                PkgmOverview(opened, summary)
                PkgmEntryList(
                    entries = opened.manifest.entries,
                    onOpen = { selected = it },
                )
            } else {
                PkgmEntryDetail(
                    entry = selected!!,
                    decoder = decoder,
                    opened = opened,
                    onBack = { selected = null },
                )
            }
        }
    }
}

// ── 概览平面 ───────────────────────────────────────────────────────

@Composable
private fun PkgmOverview(
    opened: PkgmPackageDecoder.OpenedPackage,
    summary: PkgmContract.PkgmProjectSummary?,
) {
    val m = opened.manifest
    // 元信息三行（条目数 / 数据字节；关闭走遮罩 / 拖拽把手，不设死点击）。
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = "包内容",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = "版本 PKGM${m.version}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = "条目 ${m.entries.size} 项",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = "数据 ${humanBytes(m.totalDataBytes)}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }

    // 分类计数（八类徽标行；零计数类不占位）。
    val counts = PkgmContract.EntryKind.entries.map { kind ->
        kind to m.entries.count { it.kind == kind }
    }.filter { it.second > 0 }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        counts.forEach { (kind, n) ->
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.secondaryContainer)
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            ) {
                Text(
                    text = "${kindLabel(kind)} $n",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
        }
    }

    // project.json 摘要卡（缺失时整卡隐藏）。
    if (summary != null) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.medium)
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = "项目信息",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (summary.title.isNotBlank()) {
                Text(
                    text = summary.title,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (summary.type.isNotBlank()) {
                Text(
                    text = "类型 ${summary.type}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (summary.description.isNotBlank()) {
                Text(
                    text = summary.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

// ── 列表平面 ───────────────────────────────────────────────────────

@Composable
private fun PkgmEntryList(
    entries: List<PkgmContract.PkgmEntry>,
    onOpen: (PkgmContract.PkgmEntry) -> Unit,
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 420.dp),
    ) {
        items(entries.sortedBy { it.path }, key = { it.path }) { entry ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.small)
                    .clickable { onOpen(entry) }
                    .padding(horizontal = 4.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 44.dp, height = 20.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.secondaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = kindLabel(entry.kind),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
                Text(
                    text = entry.path,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp),
                )
                Text(
                    text = humanBytes(entry.dataSize),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

// ── 详情平面 ───────────────────────────────────────────────────────

@Composable
private fun PkgmEntryDetail(
    entry: PkgmContract.PkgmEntry,
    decoder: PkgmPackageDecoder,
    opened: PkgmPackageDecoder.OpenedPackage,
    onBack: () -> Unit,
) {
    val context = LocalContext.current

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(onClick = onBack) { Text("返回", color = MaterialTheme.colorScheme.primary) }
        Text(
            text = entry.path.substringAfterLast('/'),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }

    // 内容态（IO 后台读取 → 按分类渲染三平面）。
    val content by produceState<Result<ByteArray>?>(initialValue = null, entry.path) {
        value = withContext(Dispatchers.IO) { decoder.readEntry(context, opened, entry) }
    }

    when (val result = content) {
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
            onSuccess = { bytes -> EntryBody(entry, bytes) },
            onFailure = {
                Text(
                    text = it.message ?: "内容读取失败",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            },
        )
    }
}

@Composable
private fun EntryBody(entry: PkgmContract.PkgmEntry, bytes: ByteArray) {
    when (entry.kind) {
        PkgmContract.EntryKind.JSON -> TextBody(
            text = PkgmContract.prettyJson(bytes.toString(Charsets.UTF_8)),
        )
        PkgmContract.EntryKind.SHADER,
        PkgmContract.EntryKind.TEXT,
        -> TextBody(text = bytes.toString(Charsets.UTF_8))
        PkgmContract.EntryKind.IMAGE -> ImageBody(bytes)
        else -> BinaryBody(entry, bytes)
    }
}

@Composable
private fun TextBody(text: String) {
    SelectionContainer {
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 420.dp)
                .verticalScroll(rememberScrollState()),
        )
    }
}

@Composable
private fun ImageBody(bytes: ByteArray) {
    val bitmap = remember(bytes) {
        android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    }
    if (bitmap == null) {
        Text(
            text = "图片解码失败",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
        )
    } else {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = "预览图",
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 360.dp)
                .clip(MaterialTheme.shapes.medium),
        )
    }
}

/** 二进制元信息卡（魔数 + 字节数 + 头 8 字节 hex；不冒充可渲染）。 */
@Composable
private fun BinaryBody(entry: PkgmContract.PkgmEntry, bytes: ByteArray) {
    val head = bytes.take(8)
    val hex = head.joinToString(" ") { String.format(Locale.ROOT, "%02X", it) }
    val magic = head.takeWhile { it.toInt() in 0x20..0x7E }
        .toByteArray()
        .toString(Charsets.US_ASCII)
        .takeIf { it.length >= 4 }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = "二进制条目",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        if (magic != null) {
            Text(
                text = "魔数 $magic",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            text = "大小 ${humanBytes(bytes.size.toLong())}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "前8字节 $hex",
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

// ── 工具 ───────────────────────────────────────────────────────────

internal fun kindLabel(kind: PkgmContract.EntryKind): String = when (kind) {
    PkgmContract.EntryKind.JSON -> "JSON"
    PkgmContract.EntryKind.SHADER -> "着色器"
    PkgmContract.EntryKind.IMAGE -> "图片"
    PkgmContract.EntryKind.VIDEO -> "视频"
    PkgmContract.EntryKind.TEXTURE -> "纹理"
    PkgmContract.EntryKind.MODEL -> "模型"
    PkgmContract.EntryKind.FONT -> "字体"
    PkgmContract.EntryKind.TEXT -> "文本"
    PkgmContract.EntryKind.BINARY -> "二进制"
}

internal fun humanBytes(bytes: Long): String = when {
    bytes >= 1024L * 1024 -> String.format(Locale.ROOT, "%.1fMB", bytes / 1048576.0)
    bytes >= 1024 -> String.format(Locale.ROOT, "%.1fKB", bytes / 1024.0)
    else -> "${bytes}B"
}
