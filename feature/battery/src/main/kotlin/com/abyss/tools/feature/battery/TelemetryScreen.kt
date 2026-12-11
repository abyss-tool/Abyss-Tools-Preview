package com.abyss.tools.feature.battery

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.abyss.tools.core.designsystem.component.ChipTone
import com.abyss.tools.core.designsystem.component.LabeledStatusChip
import com.abyss.tools.core.designsystem.component.SectionHeader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 设备健康时间线页（N-VIZ-001 UI 落点，DC-018 `abyss-telemetry-v1`）。
 *
 * 纪律（spec FR 逐条对应）：
 *  - FR-002 采样开关**默认关**（冷启动零作业），开启经二次确认；
 *  - FR-003 24h / 7d 两档 + Compose 自绘趋势（聚合走
 *    [TelemetryTimelineMath] 纯 Kotlin 对象，零 Android 依赖可单测）；
 *  - FR-005「清理本设备遥测」二次确认入口 + 7 天滚动清理自动执行；
 *  - FR-006 三态真实界面：读取中 / 空数据 / 错误各有实界面，禁占位假数据
 *    （温度 / 内存不可读 → null →「不可用」，绝不填 0）。
 *
 * 隐私边界：数据只进 filesDir/telemetry/，零网络（AC-002 结构性保证）；
 * 导出需用户显式选目标文件（SAF），内容不含设备标识符（AC-005）。
 */
@Composable
fun TelemetryScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { TelemetryStore.create(context.filesDir) }

    var sampling by remember { mutableStateOf(TelemetryPrefs.isEnabled(context)) }
    var confirmEnable by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    var window by remember { mutableStateOf(TelemetryTimelineMath.Window.H24) }
    var timeline by remember { mutableStateOf<TimelineUiState>(TimelineUiState.Loading)
    }
    var feedback by remember { mutableStateOf<String?>(null) }

    fun reload() {
        timeline = TimelineUiState.Loading
        scope.launch {
            val state = withContext(Dispatchers.IO) {
                runCatching {
                    val now = System.currentTimeMillis()
                    val windowMs = window.hours * 3_600_000L
                    val samples = store.loadRange(now - windowMs, now)
                    TimelineUiState.Data(
                        samples = samples,
                        fromMs = now - windowMs,
                        toMs = now,
                        badLines = store.badLines,
                        writeError = store.lastWriteError,
                    )
                }.fold(
                    onSuccess = { it },
                    onFailure = { TimelineUiState.Error(it.message ?: it.javaClass.simpleName) },
                )
            }
            timeline = state
        }
    }

    LaunchedEffect(window, sampling) {
        reload()
        while (true) { // 打开页面期间的本地刷新（零网络）
            delay(30_000)
            reload()
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        val payload = TelemetryExport.build(store.loadAll())
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(payload.toByteArray(Charsets.UTF_8))
                        } ?: throw IllegalStateException("导出流不可用")
                    }.isSuccess
                }
                feedback = if (ok) "已导出（不含设备标识）" else "导出失败（未写入）"
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
    ) {
        TelemetryHeader(onBack = onBack)
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                SamplingCard(
                    enabled = sampling,
                    onToggle = { next ->
                        if (next) confirmEnable = true else {
                            TelemetryScheduler.disable(context)
                            TelemetryPrefs.setEnabled(context, false)
                            sampling = false
                            feedback = "已停止周期采样（本地数据保留）"
                        }
                    },
                )
            }
            item {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    TelemetryTimelineMath.Window.entries.forEachIndexed { index, w ->
                        SegmentedButton(
                            selected = window == w,
                            onClick = { window = w },
                            shape = SegmentedButtonDefaults.itemShape(index = index, count = 2),
                        ) { Text(w.label) }
                    }
                }
            }

            when (val state = timeline) {
                is TimelineUiState.Loading -> item {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(vertical = 24.dp),
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Text(
                            text = "读取本地样本…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                is TimelineUiState.Error -> item { ErrorCard(message = state.message) }
                is TimelineUiState.Data -> {
                    if (state.samples.isEmpty()) {
                        item { EmptyCard() }
                    } else {
                        item {
                            SummaryStrip(state = state)
                        }
                        item { SectionHeader(title = "电量趋势") }
                        item {
                            TrendChart(
                                buckets = TelemetryTimelineMath.batteryPctSeries(
                                    state.samples, state.fromMs, state.toMs, BUCKETS,
                                ),
                                domainMin = 0.0,
                                domainMax = 100.0,
                                unitLabel = "%",
                                contentDesc = "电量趋势图",
                            )
                        }
                        item { SectionHeader(title = "电池温度") }
                        item {
                            val series = TelemetryTimelineMath.batteryTempSeries(
                                state.samples, state.fromMs, state.toMs, BUCKETS,
                            )
                            val values = series.mapNotNull { it.value }
                            if (values.isEmpty()) {
                                UnavailableRow(label = "温度样本不可读")
                            } else {
                                TrendChart(
                                    buckets = series,
                                    domainMin = (values.min() - 2).coerceAtLeast(0.0),
                                    domainMax = values.max() + 2,
                                    unitLabel = "℃",
                                    contentDesc = "电池温度趋势图",
                                )
                            }
                        }
                        item { SectionHeader(title = "可用内存") }
                        item {
                            val series = TelemetryTimelineMath.memoryAvailSeries(
                                state.samples, state.fromMs, state.toMs, BUCKETS,
                            )
                            val values = series.mapNotNull { it.value }
                            if (values.isEmpty()) {
                                UnavailableRow(label = "内存样本不可读")
                            } else {
                                TrendChart(
                                    buckets = series,
                                    domainMin = 0.0,
                                    domainMax = values.max() * 1.1,
                                    unitLabel = "MB",
                                    contentDesc = "可用内存趋势图",
                                )
                            }
                        }
                        item { SectionHeader(title = "流量 Top（区间累计）") }
                        TelemetryTimelineMath.netTotals(state.samples, state.fromMs, state.toMs).let { totals ->
                            if (totals.isEmpty()) {
                                item {
                                    Text(
                                        text = "无流量样本（采集降级或未授权 Shizuku）",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            } else {
                                totals.forEach { net ->
                                    item { NetRow(net = net) }
                                }
                            }
                        }
                    }
                }
            }

            item { HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp)) }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { confirmClear = true }) { Text("清理本设备遥测") }
                    TextButton(onClick = { exportLauncher.launch("abyss-telemetry.json") }) {
                        Text("导出（脱敏）")
                    }
                    TextButton(onClick = { reload() }) { Text("刷新") }
                }
            }
            feedback?.let { msg ->
                item {
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }

    if (confirmEnable) {
        AlertDialog(
            onDismissRequest = { confirmEnable = false },
            title = { Text("开启本地采样？", color = MaterialTheme.colorScheme.onSurface) },
            text = {
                Text(
                    text = "每 30 分钟记一条，仅存本机 7 天，零上传",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    TelemetryScheduler.enable(context)
                    TelemetryPrefs.setEnabled(context, true)
                    sampling = true
                    confirmEnable = false
                    feedback = "已开启（首个样本在下一个周期）"
                }) { Text("确认开启") }
            },
            dismissButton = {
                TextButton(onClick = { confirmEnable = false }) { Text("取消") }
            },
        )
    }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("清理本设备遥测？", color = MaterialTheme.colorScheme.onSurface) },
            text = {
                Text(
                    text = "删除全部本地样本，不可恢复",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    scope.launch {
                        val deleted = withContext(Dispatchers.IO) { store.clearAll() }
                        deleted.fold(
                            onSuccess = { n ->
                                feedback = "已清理 $n 个文件"
                                reload()
                            },
                            onFailure = { feedback = "清理失败：${it.message}" },
                        )
                    }
                }) { Text("确认清理") }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("取消") }
            },
        )
    }
}

private const val BUCKETS = 48

/** 三态（FR-006）：Loading / Error / Data（Data 内空样本走空态卡）。 */
private sealed interface TimelineUiState {
    data object Loading : TimelineUiState
    data class Error(val message: String) : TimelineUiState
    data class Data(
        val samples: List<TelemetrySample>,
        val fromMs: Long,
        val toMs: Long,
        val badLines: Int,
        val writeError: String?,
    ) : TimelineUiState
}

// ── 页头（同族页面同构）───────────────────────────────────────────────

@Composable
private fun TelemetryHeader(onBack: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) {
            Icon(imageVector = Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
        }
        Text(
            text = "设备健康时间线",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
    }
}

// ── 采样开关卡（默认关 + 隐私边界声明）─────────────────────────────────

@Composable
private fun SamplingCard(enabled: Boolean, onToggle: (Boolean) -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = "本地遥测采样",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "WorkManager 周期任务 · 零网络 · 默认 7 天",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = enabled, onCheckedChange = onToggle)
        }
    }
}

@Composable
private fun EmptyCard() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "暂无样本",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.size(4.dp))
        Text(
            text = "开启采样后等待首个周期（30 分钟）",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ErrorCard(message: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f))
            .padding(16.dp),
    ) {
        Text(
            text = "读取失败",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onErrorContainer,
        )
        Spacer(Modifier.size(4.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onErrorContainer,
        )
    }
}

@Composable
private fun SummaryStrip(state: TimelineUiState.Data) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LabeledStatusChip(text = "${state.samples.size} 样本", tone = ChipTone.NEUTRAL)
        TelemetryTimelineMath.chargingRatio(state.samples, state.fromMs, state.toMs)?.let { ratio ->
            LabeledStatusChip(
                text = "充电 ${"%.0f".format(ratio * 100)}%",
                tone = ChipTone.NEUTRAL,
            )
        }
        Spacer(Modifier.weight(1f))
        if (state.badLines > 0) {
            Text(
                text = "跳过坏行 ${state.badLines}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    state.writeError?.let { err ->
        Spacer(Modifier.size(4.dp))
        Text(
            text = "写入异常，采样已停：$err",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.error,
        )
    }
}

@Composable
private fun UnavailableRow(label: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        LabeledStatusChip(text = "不可用", tone = ChipTone.WARN)
    }
}

// ── 趋势图（Compose 自绘：断点显式留白，绝不把缺样本画成 0）────────────

@Composable
private fun TrendChart(
    buckets: List<TelemetryTimelineMath.Bucket>,
    domainMin: Double,
    domainMax: Double,
    unitLabel: String,
    contentDesc: String,
) {
    val lineColor = MaterialTheme.colorScheme.primary
    val fillColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
    Column {
        Row(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = "${"%.0f".format(domainMax)}$unitLabel",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = "${"%.0f".format(domainMin)}$unitLabel",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(96.dp)
                .semantics { this.contentDescription = contentDesc },
        ) {
            val stepX = if (buckets.size > 1) size.width / (buckets.size - 1) else size.width
            val span = (domainMax - domainMin).takeIf { it > 0 } ?: 1.0
            fun yOf(value: Double): Float =
                (size.height * (1f - ((value - domainMin) / span)).toFloat()).coerceIn(0f, size.height)

            // 参考网格（三条水平线）
            listOf(0.0f, 0.5f, 1.0f).forEach { frac ->
                drawLine(
                    color = gridColor,
                    start = androidx.compose.ui.geometry.Offset(0f, size.height * frac),
                    end = androidx.compose.ui.geometry.Offset(size.width, size.height * frac),
                    strokeWidth = 1.dp.toPx(),
                )
            }
            // 折线段：相邻桶均非 null 才连线（缺样本 → 显式留白）
            var index = 0
            while (index < buckets.size) {
                if (buckets[index].value == null) {
                    index++
                    continue
                }
                var end = index
                while (end + 1 < buckets.size && buckets[end + 1].value != null) end++
                if (end > index) {
                    val fill = Path()
                    val line = Path()
                    for (i in index..end) {
                        val x = stepX * i
                        val y = yOf(buckets[i].value!!)
                        if (i == index) {
                            fill.moveTo(x, size.height)
                            fill.lineTo(x, y)
                            line.moveTo(x, y)
                        } else {
                            fill.lineTo(x, y)
                            line.lineTo(x, y)
                        }
                    }
                    fill.lineTo(stepX * end, size.height)
                    fill.close()
                    drawPath(fill, fillColor)
                    drawPath(line, lineColor, style = Stroke(width = 2.dp.toPx()))
                }
                index = end + 1
            }
        }
    }
}

// ── 流量行 ────────────────────────────────────────────────────────────

@Composable
private fun NetRow(net: TelemetryTimelineMath.NetTotal) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = net.pkg,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = "↓ ${formatBytes(net.rxBytes)} · ↑ ${formatBytes(net.txBytes)}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

internal fun formatBytes(bytes: Long): String = when {
    bytes >= 1L shl 30 -> "%.1fGB".format(bytes.toDouble() / (1L shl 30))
    bytes >= 1L shl 20 -> "%.1fMB".format(bytes.toDouble() / (1L shl 20))
    bytes >= 1L shl 10 -> "%.0fKB".format(bytes.toDouble() / (1L shl 10))
    else -> "${bytes}B"
}
