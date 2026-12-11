package com.abyss.tools.feature.settings

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.FilterChip
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.abyss.tools.core.common.RenderSafeMode
import com.abyss.tools.core.common.diagnostics.DiagnosticExporter
import com.abyss.tools.core.common.diagnostics.DiagnosticsLog
import com.abyss.tools.core.designsystem.component.AbyssFloatingToolbar
import com.abyss.tools.core.designsystem.component.AbyssIcons
import com.abyss.tools.core.designsystem.component.ChipTone
import com.abyss.tools.core.designsystem.component.EmptyState
import com.abyss.tools.core.designsystem.component.LabeledStatusChip
import com.abyss.tools.core.designsystem.component.LoadingState
import com.abyss.tools.core.designsystem.component.SectionHeader
import androidx.compose.material3.TextButton
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 诊断中心（U3 收口，M3E 改版 §5「诊断中心」行 / §6 未尽项）：DiagnosticsLog
 * 的首个真实渲染页 —— 此前诊断事件只有 DiagnosticExporter 门面与测试消费，
 * 用户侧零可见（DashboardScreen 注释「诊断筛选器是未有能力」即指此处）。
 *
 * 结构（方案 §5 诊断中心行）：
 *  - 时间线 ListItem 三行：时间 + 级别（Badge 通道）+ 类别 / 主题 subject /
 *    详情 message —— 四元组按本仓真实数据面映射（DiagnosticsLog.Event 没有
 *    退出码字段，「读回结果 / 生效范围」在 EFFECT_VERIFY 事件的 message 内，
 *    原样渲染不编造）；
 *  - 级别筛选（FilterChip 单选：全部 / 信息 / 警告 / 错误）；
 *  - 错误计数总览（errorCounts，人话一行）；
 *  - 导出：FloatingToolbar（复制 / 导出并分享）+ Snackbar 反馈 —— 经
 *    FileProvider 分享纯文本日志（零外传原则：只写本地缓存，分享由用户显式发起）。
 */
private const val FILE_PROVIDER_AUTHORITY = "com.abyss.tools.fileprovider"

/** 级别筛选档位。 */
private enum class DiagLevelFilter(val label: String) {
    ALL("全部"),
    INFO("信息"),
    WARN("警告"),
    ERROR("错误"),
}

@Composable
fun DiagnosticsSectionPage() {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val timeFormat = remember { SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault()) }

    var filter by remember { mutableStateOf(DiagLevelFilter.ALL) }
    // 进页快照：诊断日志是环形缓冲（内存 200 条），快照避免滚动中行数抖动
    var events by remember { mutableStateOf<List<DiagnosticsLog.Event>?>(null) }
    var errorCounts by remember { mutableStateOf<Map<DiagnosticsLog.Kind, Int>>(emptyMap()) }

    LaunchedEffect(Unit) {
        events = DiagnosticExporter.recent(200)
        errorCounts = DiagnosticExporter.errorCounts()
    }

    fun copyRecent() {
        val text = (events ?: emptyList()).joinToString("\n") { event ->
            "${timeFormat.format(Date(event.timestampMs))} [${event.level}] " +
                "[${event.kind.label}] ${event.subject} :: ${event.message}"
        }
        clipboard.setText(AnnotatedString(text.ifEmpty { "（诊断日志为空）" }))
        scope.launch { snackbar.showSnackbar("已复制最近 ${events?.size ?: 0} 条诊断日志") }
    }

    fun exportAndShare() {
        scope.launch {
            runCatching {
                val dir = File(context.cacheDir, "diag/share").apply { mkdirs() }
                val file = DiagnosticExporter.exportToDir(dir)
                    ?: error("导出失败（日志源未绑定或写入失败）")
                val uri = FileProvider.getUriForFile(context, FILE_PROVIDER_AUTHORITY, file)
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(send, "分享诊断日志"))
                file.name
            }.fold(
                onSuccess = { name -> snackbar.showSnackbar("已导出 $name") },
                onFailure = { e ->
                    snackbar.showSnackbar(
                        "导出失败：${e.message ?: "FileProvider 未配置（authority=$FILE_PROVIDER_AUTHORITY）"}",
                    )
                },
            )
        }
    }

    val current = events
    val filtered = current?.filter { event ->
        when (filter) {
            DiagLevelFilter.ALL -> true
            DiagLevelFilter.INFO -> event.level == DiagnosticsLog.Level.INFO
            DiagLevelFilter.WARN -> event.level == DiagnosticsLog.Level.WARN
            DiagLevelFilter.ERROR -> event.level == DiagnosticsLog.Level.ERROR
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .padding(bottom = 120.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SectionHeader(title = "诊断时间线")

            // 错误计数总览（人话一行；零错误不渲染 —— 不喊空话）
            if (errorCounts.isNotEmpty()) {
                val total = errorCounts.values.sum()
                val top = errorCounts.entries.sortedByDescending { it.value }.take(3)
                Text(
                    text = "共 $total 条错误：" +
                        top.joinToString("、") { "${it.key.label} ${it.value}" } +
                        if (errorCounts.size > 3) " 等 ${errorCounts.size} 类" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // 级别筛选（FilterChip 单选；三通道之一「文字」常驻 —— 筛选不靠颜色表意）
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DiagLevelFilter.entries.forEach { level ->
                    FilterChip(
                        selected = filter == level,
                        onClick = { filter = level },
                        label = { Text(level.label) },
                    )
                }
            }

            when {
                current == null -> LoadingState(message = "正在读取诊断日志…")
                filtered!!.isEmpty() -> EmptyState(
                    title = if (current.isEmpty()) "暂无诊断事件" else "该级别暂无事件",
                    message = "更新检查 / 补丁 / 插件 / Shizuku 通道 / 生效态断言等" +
                        "关键路径的异常会自动落在这里（仅本机，环形缓冲 200 条）",
                )
                else -> filtered.asReversed().forEach { event ->
                    DiagnosticsEventRow(
                        event = event,
                        timeText = timeFormat.format(Date(event.timestampMs)),
                    )
                }
            }

            Spacer(Modifier.size(4.dp))

            // CORE-006 FR-002（v0.11.81 恢复）：安全模式手动解除入口 ——
            // 断路器降级保主壳可用，解除权归用户；重置全零，下次启动生效。
            RenderSafeModeSection(
                onFeedback = { message -> scope.launch { snackbar.showSnackbar(message) } },
            )

            Text(
                text = "导出仅写本地缓存，分享由你显式发起",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // U3 收口（M3E 改版 §5 导出行）：FloatingToolbar（64dp / IconButton 48dp
        // 触控）—— 复制走剪贴板，导出走 FileProvider 分享；Snackbar 反馈结果。
        AbyssFloatingToolbar(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 16.dp),
        ) {
            IconButton(onClick = { copyRecent() }) {
                Icon(
                    imageVector = AbyssIcons.icon("copy"),
                    contentDescription = "复制最近诊断日志",
                )
            }
            IconButton(onClick = { exportAndShare() }) {
                Icon(
                    // 图标归口 AbyssIcons（feature/settings 只依赖 icons-core，
                    // 直引 Icons.Rounded.Save 是编译隐患）；语义走归口映射。
                    imageVector = AbyssIcons.icon("save"),
                    contentDescription = "导出并分享诊断日志",
                )
            }
        }

        // Snackbar 在工具栏上方弹出（不遮挡操作目标）
        SnackbarHost(
            hostState = snackbar,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 96.dp),
        )
    }
}

/** 时间线单行（ListItem 三行 + 级别徽章 —— 方案 §5「三行 + Badge」）。 */
@Composable
private fun DiagnosticsEventRow(event: DiagnosticsLog.Event, timeText: String) {
    ListItem(
        overlineContent = {
            Text(text = "$timeText · ${event.kind.label}")
        },
        headlineContent = {
            Text(
                text = event.subject,
                fontWeight = FontWeight.SemiBold,
            )
        },
        supportingContent = {
            Text(text = event.message)
        },
        trailingContent = {
            // 级别徽章（Badge 通道；文字常驻 —— 色彩不单独表意）
            LabeledStatusChip(
                text = when (event.level) {
                    DiagnosticsLog.Level.INFO -> "信息"
                    DiagnosticsLog.Level.WARN -> "警告"
                    DiagnosticsLog.Level.ERROR -> "错误"
                },
                tone = when (event.level) {
                    DiagnosticsLog.Level.INFO -> ChipTone.INFO
                    DiagnosticsLog.Level.WARN -> ChipTone.WARN
                    DiagnosticsLog.Level.ERROR -> ChipTone.ERROR
                },
            )
        },
    )
}

/**
 * CORE-006 FR-002（v0.11.81 恢复接线）· 渲染安全模式状态与手动解除。
 *
 * 跨会话闪退循环断路器的诊断页落点：当前档位人话化（FULL 全效果 /
 * NO_LENS 已停折射 / FROSTED 安全模式降级中）+ 连崩计数如实展示 +
 * 「重置」全零下次启动生效。读侧 fail-open（状态文件损坏 = 正常档），
 * 写侧 reset 幂等 —— 本组件自身不得成为新崩溃源（与断路器同纪律）。
 */
@Composable
private fun RenderSafeModeSection(onFeedback: (String) -> Unit) {
    val context = LocalContext.current
    var decision by remember {
        mutableStateOf(
            RenderSafeMode.currentDecision(File(context.filesDir, RenderSafeMode.FILE_NAME)),
        )
    }

    ListItem(
        overlineContent = { Text(text = "崩溃防护") },
        headlineContent = { Text(text = "渲染安全模式", fontWeight = FontWeight.SemiBold) },
        supportingContent = {
            Text(
                text = when (decision.glassMode) {
                    RenderSafeMode.GlassMode.FULL ->
                        "当前全效果渲染，未检测到闪退循环（连崩计数已自愈或为零）"
                    RenderSafeMode.GlassMode.NO_LENS ->
                        // keep-text: 断路器降级状态反馈（错误类）——用户必须知道为何被降级与如何自愈
                        "检测到近期异常终止，本会话已停 AGSL 折射（lens）保稳定；" +
                            "正常使用后自动恢复"
                    RenderSafeMode.GlassMode.FROSTED ->
                        // keep-text: 安全模式降级状态反馈（错误类）——用户必须知道为何被降级与如何恢复
                        "检测到连续异常退出，已降级渲染保主壳可用；" +
                            "正常使用一段时间可自动恢复，或立即重置"
                },
            )
        },
        trailingContent = {
            TextButton(
                onClick = {
                    RenderSafeMode.reset(File(context.filesDir, RenderSafeMode.FILE_NAME))
                    decision = RenderSafeMode.currentDecision(
                        File(context.filesDir, RenderSafeMode.FILE_NAME),
                    )
                    onFeedback("已重置渲染安全模式，下次启动恢复全效果")
                },
            ) { Text("重置") }
        },
    )
}
