package com.abyss.tools.feature.downloader

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.abyss.tools.core.designsystem.component.AbyssCard
import com.abyss.tools.core.designsystem.component.AbyssIcons
import com.abyss.tools.core.designsystem.component.AbyssWavyProgress
import com.abyss.tools.core.designsystem.component.ChipTone
import com.abyss.tools.core.designsystem.component.EmptyState
import com.abyss.tools.core.designsystem.component.SectionHeader
import com.abyss.tools.core.designsystem.component.StatusChip
import com.abyss.tools.feature.downloader.engine.DownloadPhase
import com.abyss.tools.feature.downloader.engine.TaskSnapshot
import com.abyss.tools.feature.downloader.engine.VerifyState
import java.io.File
import java.util.Locale

/**
 * N-DL-001 FR-013 —— 多线程下载器任务页。
 *
 * 三段式：新建任务卡（URL + 可选镜像 + 可选文件名）→ 任务列表（状态
 * 徽标 / 波浪进度 / 行内动作）→ 空态（`ARC-007` 三态纪律的 Data 面）。
 * UI 只消费快照流（§5 契约），不触碰引擎内部；引擎动作全部同步入口
 * （协程在引擎侧自持），页面零直接挂起调用。
 */
@Composable
fun DownloaderScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val repo = remember { DownloaderRepository.get(context) }
    val snapshots by repo.snapshots.collectAsState()

    var url by remember { mutableStateOf("") }
    var mirrorsText by remember { mutableStateOf("") }
    var fileName by remember { mutableStateOf("") }
    var urlError by remember { mutableStateOf<String?>(null) }
    var showMirrors by remember { mutableStateOf(false) }

    fun startTask() {
        val trimmed = url.trim()
        if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) {
            urlError = "地址须以http或https开头"
            return
        }
        urlError = null
        val mirrors = mirrorsText.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val created = runCatching {
            repo.submit(trimmed, mirrors, fileName.trim().takeIf { it.isNotEmpty() })
        }
        created.onSuccess {
            DownloaderService.start(context)
            url = ""
            mirrorsText = ""
            fileName = ""
            showMirrors = false
        }
        created.onFailure { e ->
            Toast.makeText(context, e.message ?: "新建任务失败", Toast.LENGTH_SHORT).show()
        }
    }

    Column(
        // N-WP-006 · 页面透明化补漏：N-WP-003 0.3 批次漏改的最后一处页面
        // 级不透明底色 —— 背景平面（静态壁纸 / 应用内壁纸 / 动态背景）
        // 本应从页面下透出，此页却自涂 background 全遮。删底色后与其它
        // 页同口径：无背景平面时根 Box 基础色兜底，视觉零变化；背景平面
        // 激活时壁纸从页面下透出。
        modifier = Modifier.fillMaxSize(),
    ) {
        DownloaderHeader(title = "多线程下载器", onBack = onBack)

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "add-task") {
                AbyssCard {
                    OutlinedTextField(
                        value = url,
                        onValueChange = { url = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("下载地址", color = MaterialTheme.colorScheme.onSurfaceVariant) },
                        isError = urlError != null,
                        supportingText = urlError?.let { msg ->
                            { Text(msg, color = MaterialTheme.colorScheme.error) }
                        },
                        singleLine = true,
                    )
                    if (showMirrors) {
                        OutlinedTextField(
                            value = mirrorsText,
                            onValueChange = { mirrorsText = it },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp),
                            label = { Text("镜像地址（每行一个）", color = MaterialTheme.colorScheme.onSurfaceVariant) },
                        )
                    }
                    OutlinedTextField(
                        value = fileName,
                        onValueChange = { fileName = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp),
                        label = { Text("文件名（可选）", color = MaterialTheme.colorScheme.onSurfaceVariant) },
                        singleLine = true,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        TextButton(onClick = { showMirrors = !showMirrors }) {
                            Text(
                                if (showMirrors) "收起镜像" else "添加镜像",
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        TextButton(onClick = { startTask() }) {
                            Text("开始下载", color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }

            item(key = "list-header") {
                Column {
                    HorizontalDivider()
                    SectionHeader(
                        title = "任务列表",
                        trailing = {
                            StatusChip(
                                text = "${snapshots.size}",
                                tone = ChipTone.NEUTRAL,
                            )
                        },
                    )
                }
            }

            if (snapshots.isEmpty()) {
                item(key = "empty") {
                    EmptyState(
                        title = "暂无下载任务",
                        message = "粘贴直链地址开始多线程下载",
                    )
                }
            } else {
                items(snapshots, key = { it.taskId }) { snapshot ->
                    TaskCard(
                        snapshot = snapshot,
                        onPause = {
                            runCatching { repo.pause(snapshot.taskId) }
                                .onFailure { toast(context, it.message) }
                        },
                        onResume = {
                            runCatching { repo.resume(snapshot.taskId) }
                                .onSuccess { DownloaderService.start(context) }
                                .onFailure { toast(context, it.message) }
                        },
                        onCancel = {
                            runCatching { repo.cancel(snapshot.taskId) }
                                .onFailure { toast(context, it.message) }
                        },
                        onDelete = {
                            runCatching { repo.delete(snapshot.taskId) }
                                .onFailure { toast(context, it.message) }
                        },
                        onOpen = { openFile(context, repo.completedFile(snapshot.taskId)) },
                        onShare = { shareFile(context, repo.completedFile(snapshot.taskId)) },
                    )
                }
            }
        }
    }
}

private fun toast(context: Context, message: String?) {
    Toast.makeText(context, message ?: "操作失败", Toast.LENGTH_SHORT).show()
}

@Composable
private fun DownloaderHeader(title: String, onBack: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "返回",
            )
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun TaskCard(
    snapshot: TaskSnapshot,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
    onOpen: () -> Unit,
    onShare: () -> Unit,
) {
    AbyssCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = snapshot.fileName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = hostOf(snapshot),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            StatusChip(
                text = phaseLabel(snapshot.state),
                tone = phaseTone(snapshot.state),
            )
        }

        if (snapshot.state.isActive) {
            AbyssWavyProgress(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp),
                progress = {
                    if (snapshot.totalBytes > 0) {
                        (snapshot.receivedBytes.toFloat() / snapshot.totalBytes).coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                },
            )
        }

        Text(
            text = progressLine(snapshot),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp),
            maxLines = 1,
        )

        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (!snapshot.rangesSupported) {
                StatusChip(text = "单连接", tone = ChipTone.WARN)
            }
            when (snapshot.verifyState) {
                VerifyState.UNVERIFIED -> StatusChip(text = "未校验", tone = ChipTone.NEUTRAL)
                VerifyState.SELF_CONSISTENT, VerifyState.STRONG ->
                    StatusChip(text = "已校验", tone = ChipTone.OK)
                else -> Unit
            }
            if (snapshot.degraded) {
                StatusChip(text = "重下中", tone = ChipTone.WARN)
            }
        }

        snapshot.error?.let { err ->
            Text(
                text = err,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(top = 4.dp),
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            when {
                snapshot.state.isActive -> {
                    ActionButton(label = "暂停", iconKey = "pause", onClick = onPause)
                    ActionButton(label = "取消", iconKey = "stop", onClick = onCancel)
                }
                snapshot.state == DownloadPhase.PAUSED || snapshot.state == DownloadPhase.CANCELED -> {
                    ActionButton(label = "继续", iconKey = "play", onClick = onResume)
                    ActionButton(label = "删除", iconKey = "delete", onClick = onDelete)
                }
                snapshot.state == DownloadPhase.FAILED -> {
                    ActionButton(label = "删除", iconKey = "delete", onClick = onDelete)
                }
                snapshot.state == DownloadPhase.COMPLETED -> {
                    ActionButton(label = "打开", iconKey = "open", onClick = onOpen)
                    ActionButton(label = "分享", iconKey = "send", onClick = onShare)
                    ActionButton(label = "删除", iconKey = "delete", onClick = onDelete)
                }
            }
        }
    }
}

@Composable
private fun ActionButton(label: String, iconKey: String, onClick: () -> Unit) {
    TextButton(onClick = onClick) {
        Icon(
            imageVector = AbyssIcons.icon(iconKey),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
        )
        Text(
            text = label,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 4.dp),
        )
    }
}

// ── 纯展示辅助（无 Compose 依赖，文案全部 <18 字符）──────────────────

private fun phaseLabel(phase: DownloadPhase): String = when (phase) {
    DownloadPhase.QUEUED -> "排队中"
    DownloadPhase.PROBING -> "探测中"
    DownloadPhase.DOWNLOADING -> "下载中"
    DownloadPhase.VERIFYING -> "校验中"
    DownloadPhase.COMPLETED -> "已完成"
    DownloadPhase.FAILED -> "失败"
    DownloadPhase.PAUSED -> "已暂停"
    DownloadPhase.CANCELED -> "已取消"
}

private fun phaseTone(phase: DownloadPhase): ChipTone = when (phase) {
    DownloadPhase.QUEUED, DownloadPhase.PAUSED, DownloadPhase.CANCELED -> ChipTone.NEUTRAL
    DownloadPhase.PROBING, DownloadPhase.DOWNLOADING, DownloadPhase.VERIFYING -> ChipTone.INFO
    DownloadPhase.COMPLETED -> ChipTone.OK
    DownloadPhase.FAILED -> ChipTone.ERROR
}

private fun hostOf(snapshot: TaskSnapshot): String =
    snapshot.sources.firstOrNull()?.url?.let { raw ->
        raw.removePrefix("https://").removePrefix("http://").substringBefore('/')
    }?.takeIf { it.isNotEmpty() } ?: ""

private fun progressLine(snapshot: TaskSnapshot): String {
    val got = formatBytes(snapshot.receivedBytes)
    val total = formatBytes(snapshot.totalBytes)
    val speed = if (snapshot.speedBps > 0) " · ${formatBytes(snapshot.speedBps)}/s" else ""
    return "$got / $total$speed"
}

private fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024) return String.format(Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024) return String.format(Locale.US, "%.1f MB", mb)
    return String.format(Locale.US, "%.2f GB", mb / 1024.0)
}

// ── 成品交付（FileProvider 分享 / 打开，FR-016）───────────────────────

private const val FILE_PROVIDER_AUTHORITY = "com.abyss.tools.fileprovider"

private fun providerUri(context: Context, file: File?): Uri? =
    file?.takeIf { it.exists() }?.let {
        FileProvider.getUriForFile(context, FILE_PROVIDER_AUTHORITY, it)
    }

private fun openFile(context: Context, file: File?) {
    val uri = providerUri(context, file) ?: return
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, mimeOf(file))
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    runCatching { context.startActivity(intent) }
        .onFailure { toast(context, "没有应用能打开此文件") }
}

private fun shareFile(context: Context, file: File?) {
    val uri = providerUri(context, file) ?: return
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = mimeOf(file)
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    runCatching { context.startActivity(Intent.createChooser(intent, "分享文件")) }
        .onFailure { toast(context, "分享失败") }
}

private fun mimeOf(file: File?): String {
    val name = file?.name?.lowercase(Locale.US) ?: return "application/octet-stream"
    return when {
        name.endsWith(".zip") || name.endsWith(".mpkg") -> "application/zip"
        name.endsWith(".apk") -> "application/vnd.android.package-archive"
        name.endsWith(".png") -> "image/png"
        name.endsWith(".jpg") || name.endsWith(".jpeg") -> "image/jpeg"
        name.endsWith(".gif") -> "image/gif"
        name.endsWith(".webp") -> "image/webp"
        name.endsWith(".mp4") -> "video/mp4"
        name.endsWith(".mp3") -> "audio/mpeg"
        name.endsWith(".pdf") -> "application/pdf"
        name.endsWith(".txt") || name.endsWith(".json") || name.endsWith(".md") -> "text/plain"
        else -> "application/octet-stream"
    }
}
