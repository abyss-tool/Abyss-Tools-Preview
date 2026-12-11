package com.abyss.tools.feature.syspower

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.abyss.tools.core.designsystem.component.ChipTone
import com.abyss.tools.core.designsystem.component.EffectBadge
import com.abyss.tools.core.designsystem.component.EffectBadgeTone
import com.abyss.tools.core.designsystem.component.LabeledStatusChip
import com.abyss.tools.core.designsystem.component.SectionHeader
import com.abyss.tools.core.shell.ActionRunner
import com.abyss.tools.core.shell.EffectState
import com.abyss.tools.core.shell.ShellGateway
import com.abyss.tools.core.shell.ShizukuStatus
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 场景性能引擎页（N-SCN-001 UI 落点，DC-017 `abyss-scenario-v1`）。
 *
 * 交互范式（对标游龙「改前预览」）：
 *  - 档位行 → [ScenarioPlanner.preview] **纯函数预览**（零 gateway，AC-001）
 *    → 确认 → [ScenarioEngine.apply] 逐字段 VerifiedAction（读回断言 +
 *    自动回滚 + ProfileOnly 显式标出）；
 *  - 温控只读卡：BatteryManager + 热区节点，不可读 →「不可用」（FR-004），
 *    绝不显示 0 或假数据；
 *  - 场景自动套用：默认关闭 + 开启二次确认（FR-005，接线随 N-BP-002）；
 *  - 档位导入/导出：SAF + [ScenarioCodec] 摘要自校验信封（FR-006）。
 */
@Composable
fun ScenarioScreen(
    shizukuStatus: ShizukuStatus,
    gateway: ShellGateway,
    onRequestShizukuPermission: () -> Unit,
    onOpenShizuku: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val runner = remember { ActionRunner() }
    val store = remember { ScenarioStore.create(context) }
    val authorized = (shizukuStatus as? ShizukuStatus.Running)?.authorized == true

    var busy by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<String?>(null) }
    var previewProfile by remember { mutableStateOf<ScenarioProfile?>(null) }
    var previewData by remember { mutableStateOf<ScenarioPlanner.Preview?>(null) }
    var report by remember { mutableStateOf<ScenarioApplyReport?>(null) }
    var customProfiles by remember { mutableStateOf<List<ScenarioProfile>>(emptyList()) }
    var autoApply by remember { mutableStateOf(false) }
    var confirmAuto by remember { mutableStateOf(false) }
    var exportTarget by remember { mutableStateOf<ScenarioProfile?>(null) }
    var batteryTemp by remember { mutableStateOf<Double?>(null) }
    var zoneTemp by remember { mutableStateOf<Double?>(null) }

    LaunchedEffect(Unit) {
        customProfiles = store.load().getOrDefault(emptyList())
        autoApply = scenarioAutoApplyEnabled(context)
        while (true) {
            batteryTemp = withContext(Dispatchers.IO) { readBatteryTempC(context) }
            zoneTemp = withContext(Dispatchers.IO) { readHottestZoneTempC() }
            delay(5000)
        }
    }

    // ── SAF 导出（CreateDocument，用户显式选目标）────────────────────
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        val profile = exportTarget
        if (uri != null && profile != null) {
            scope.launch {
                val content = ScenarioCodec.export(profile)
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(content.toByteArray(Charsets.UTF_8))
                        } ?: throw IllegalStateException("导出流不可用")
                    }.isSuccess
                }
                feedback = if (ok) "已导出 ${profile.title.ifBlank { profile.id }}" else "导出失败（未写入）"
            }
        }
        exportTarget = null
    }

    // ── SAF 导入（OpenDocument + 摘要自校验，坏文件拒收）──────────────
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val imported = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            input.readBytes().toString(Charsets.UTF_8)
                        } ?: throw IllegalStateException("导入流不可用")
                    }.mapCatching { raw -> ScenarioCodec.import(raw).getOrThrow() }
                }
                imported.fold(
                    onSuccess = { profile ->
                        store.upsert(profile).fold(
                            onSuccess = { next ->
                                customProfiles = next
                                feedback = "已导入 ${profile.title.ifBlank { profile.id }}"
                            },
                            onFailure = { feedback = "导入失败：${it.message ?: "存储写入失败"}" },
                        )
                    },
                    onFailure = { feedback = "导入失败：${it.message ?: "文件不可读"}" },
                )
            }
        }
    }

    fun openPreview(profile: ScenarioProfile) {
        if (busy) return
        previewData = ScenarioPlanner.preview(profile) // 纯函数：零 gateway（AC-001）
        previewProfile = profile
    }

    fun applyProfile(profile: ScenarioProfile) {
        if (busy || !authorized) return
        busy = true
        feedback = null
        scope.launch {
            report = ScenarioEngine.apply(profile, gateway, runner)
            customProfiles = store.load().getOrDefault(customProfiles)
            busy = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
    ) {
        ScenarioHeader(onBack = onBack)
        ScenarioStatusStrip(authorized = authorized, busy = busy)
        ShizukuGateCard(
            shizukuStatus = shizukuStatus,
            onRequestPermission = onRequestShizukuPermission,
            onOpenShizuku = onOpenShizuku,
        )
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { SectionHeader(title = "温控（只读）") }
            item { ThermalCard(batteryTemp = batteryTemp, zoneTemp = zoneTemp) }

            item { SectionHeader(title = "配置档") }
            item { ScenarioIntroCard() }
            ScenarioTemplates.BUILT_INS.forEach { profile ->
                item {
                    ProfileRow(
                        profile = profile,
                        enabled = !busy,
                        onPreview = { openPreview(profile) },
                        onExport = {
                            exportTarget = profile
                            exportLauncher.launch("abyss-scenario-${profile.id}.json")
                        },
                    )
                }
            }
            if (customProfiles.isNotEmpty()) {
                item { HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp)) }
                customProfiles.forEach { profile ->
                    item {
                        ProfileRow(
                            profile = profile,
                            enabled = !busy,
                            onPreview = { openPreview(profile) },
                            onExport = {
                                exportTarget = profile
                                exportLauncher.launch("abyss-scenario-${profile.id}.json")
                            },
                            onDelete = {
                                scope.launch {
                                    store.delete(profile.id).fold(
                                        onSuccess = { next -> customProfiles = next },
                                        onFailure = { feedback = "删除失败：${it.message}" },
                                    )
                                }
                            },
                        )
                    }
                }
            }
            item {
                TextButton(enabled = !busy, onClick = {
                    importLauncher.launch(arrayOf("application/json", "application/octet-stream", "text/plain"))
                }) { Text("导入档位文件") }
            }

            report?.let { r ->
                item { SectionHeader(title = "上次应用 · ${r.profileTitle}") }
                item { ReportCard(report = r) }
            }

            item { SectionHeader(title = "自动套用") }
            item {
                AutoApplyCard(
                    enabled = autoApply,
                    onToggle = { next ->
                        if (next) confirmAuto = true else {
                            setScenarioAutoApply(context, false)
                            autoApply = false
                        }
                    },
                )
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

    // ── 差异预览对话框（纯函数数据，确认后才走 gateway）──────────────
    previewProfile?.let { profile ->
        previewData?.let { preview ->
            PreviewDialog(
                profile = profile,
                preview = preview,
                authorized = authorized,
                busy = busy,
                onConfirm = {
                    previewProfile = null
                    previewData = null
                    applyProfile(profile)
                },
                onDismiss = {
                    previewProfile = null
                    previewData = null
                },
            )
        }
    }

    // ── 自动套用开启二次确认（FR-005）─────────────────────────────
    if (confirmAuto) {
        AlertDialog(
            onDismissRequest = { confirmAuto = false },
            title = { Text("开启自动套用？", color = MaterialTheme.colorScheme.onSurface) },
            text = {
                Text(
                    text = "触发器接线随 N-BP-002 落地，当前先记忆开关",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    setScenarioAutoApply(context, true)
                    autoApply = true
                    confirmAuto = false
                }) { Text("确认开启") }
            },
            dismissButton = {
                TextButton(onClick = { confirmAuto = false }) { Text("取消") }
            },
        )
    }
}

// ── 页头 / 状态条（SysControlHeader 同构）─────────────────────────────

@Composable
private fun ScenarioHeader(onBack: () -> Unit) {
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
            text = "场景性能引擎",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun ScenarioStatusStrip(authorized: Boolean, busy: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LabeledStatusChip(
            text = if (authorized) "已授权" else "未授权",
            tone = if (authorized) ChipTone.OK else ChipTone.NEUTRAL,
        )
        Spacer(Modifier.weight(1f))
        if (busy) {
            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
            Spacer(Modifier.size(6.dp))
        }
        Text(
            text = if (busy) "执行中" else "预览零下发",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

// ── 温控只读卡（FR-004：不可读 →「不可用」，绝不显示 0）───────────────

@Composable
private fun ThermalCard(batteryTemp: Double?, zoneTemp: Double?) {
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "电池温度",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            batteryTemp?.let { t ->
                LabeledStatusChip(text = "℃ ${"%.1f".format(t)}", tone = ChipTone.NEUTRAL)
            } ?: LabeledStatusChip(text = "不可用", tone = ChipTone.WARN)
        }
        Spacer(Modifier.size(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "系统热区最高",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            zoneTemp?.let { t ->
                Text(
                    text = "℃ ${"%.1f".format(t)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } ?: Text(
                text = "不可用（节点无权限）",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.size(4.dp))
        Text(
            text = "只读 BatteryManager 与热区节点，不写温控",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ScenarioIntroCard() {
    SectionCard {
        Text(
            text = "display / scheduler / overlay 三组分层，互不干扰",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.size(4.dp))
        Text(
            text = "预览只看差异与生效范围，确认后才逐字段下发",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

// ── 档位行 ────────────────────────────────────────────────────────────

@Composable
private fun ProfileRow(
    profile: ScenarioProfile,
    enabled: Boolean,
    onPreview: () -> Unit,
    onExport: () -> Unit,
    onDelete: (() -> Unit)? = null,
) {
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = profile.title.ifBlank { profile.id },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = profileSummary(profile),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (profile.effectScope.needsGuard) {
                    Text(
                        text = "需前台守护，当前系统可能不保活",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
            TextButton(enabled = enabled, onClick = onPreview) { Text("差异预览") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(enabled = enabled, onClick = onExport) { Text("导出") }
            if (onDelete != null) {
                TextButton(enabled = enabled, onClick = onDelete) { Text("删除") }
            }
        }
    }
}

private fun profileSummary(profile: ScenarioProfile): String {
    val refresh = ScenarioPlanner.refreshLabel(profile.display.refreshRate)
    val cache = ScenarioPlanner.cacheLabel(profile.scheduler.deviceConfigCache)
    val dpi = profile.display.dpi?.let { "${it}dpi" } ?: "DPI 不动"
    return "刷新 $refresh · $dpi · 缓存进程 $cache"
}

// ── 差异预览对话框（纯函数数据，确认后才走 gateway）────────────────────

@Composable
private fun PreviewDialog(
    profile: ScenarioProfile,
    preview: ScenarioPlanner.Preview,
    authorized: Boolean,
    busy: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = "差异预览 · ${profile.title.ifBlank { profile.id }}", color = MaterialTheme.colorScheme.onSurface) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                preview.rows.forEach { row ->
                    Column {
                        Text(
                            text = "${row.field.label} → ${row.targetLabel}",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = row.commandPreview,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = row.honestLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                preview.profileOnlyRows.forEach { row ->
                    Column {
                        Text(
                            text = "${row.field.label} → ${row.targetLabel}",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = row.honestLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                preview.triggerNote?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (preview.needsGuard) {
                    Text(
                        text = "需要前台守护，当前系统版本可能不保活",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Text(
                    text = "失效条件：${preview.invalidatedBy.joinToString(" / ")}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "每字段读回断言，不一致自动回滚",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            if (authorized) {
                Button(enabled = !busy, onClick = onConfirm) { Text("确认下发") }
            } else {
                TextButton(onClick = onDismiss) { Text("未授权，仅可预览") }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

// ── 应用结果卡（AC-003：回滚显式「已回滚」，绝不显示为成功）────────────

@Composable
private fun ReportCard(report: ScenarioApplyReport) {
    SectionCard {
        Text(
            text = "已生效 ${report.appliedCount()} / ${report.outcomes.size} 字段",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.size(8.dp))
        report.outcomes.forEach { outcome ->
            Column(Modifier.padding(vertical = 4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = outcome.field.label,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    EffectBadge(tone = outcome.state.badgeTone(), honestLabel = outcome.state.honestNote())
                }
                if (outcome.alreadyOk) {
                    Text(
                        text = "已是目标态，本次未下发",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
        }
    }
}

private fun EffectState<*>.badgeTone(): EffectBadgeTone = when (this) {
    is EffectState.Applied<*> -> EffectBadgeTone.APPLIED
    is EffectState.Reverted -> EffectBadgeTone.REVERTED
    is EffectState.Blocked -> EffectBadgeTone.BLOCKED
    is EffectState.ProfileOnly -> EffectBadgeTone.PROFILE_ONLY
}

private fun EffectState<*>.honestNote(): String = when (this) {
    is EffectState.Applied<*> -> scope.honestLabel
    is EffectState.Reverted -> reason
    is EffectState.Blocked -> error.humanMessage
    is EffectState.ProfileOnly -> note
}

// ── 自动套用卡（FR-005：默认关 + 二次确认）────────────────────────────

@Composable
private fun AutoApplyCard(
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = "场景自动套用",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "触发器总线接线随 N-BP-002，当前仅记忆开关",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = enabled, onCheckedChange = onToggle)
        }
    }
}

// ── Android 侧薄壳（温度读取 / 开关持久化）────────────────────────────

/** BatteryManager 粘性广播读取电池温度（0.1℃ 单位 → ℃；读不到 → null）。 */
private fun readBatteryTempC(context: Context): Double? {
    val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return null
    val deciC = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
    if (deciC == Int.MIN_VALUE) return null
    return ThermalReading.fromBatteryDeciC(deciC)
}

/** 系统热区最高温（仅世界可读节点；全部不可读 → null 显式「不可用」）。 */
private fun readHottestZoneTempC(): Double? {
    var hottest: Double? = null
    for (i in 0 until 12) {
        val raw = runCatching { File("/sys/class/thermal/thermal_zone$i/temp").readText() }.getOrNull() ?: continue
        val temp = ThermalReading.fromZoneMilliC(raw) ?: continue
        if (hottest == null || temp > hottest) hottest = temp
    }
    return hottest
}

private const val SCENARIO_PREFS = "scenario"
private const val KEY_AUTO_APPLY = "auto_apply"

internal fun scenarioAutoApplyEnabled(context: Context): Boolean =
    context.getSharedPreferences(SCENARIO_PREFS, Context.MODE_PRIVATE)
        .getBoolean(KEY_AUTO_APPLY, false)

internal fun setScenarioAutoApply(context: Context, enabled: Boolean) {
    context.getSharedPreferences(SCENARIO_PREFS, Context.MODE_PRIVATE)
        .edit().putBoolean(KEY_AUTO_APPLY, enabled).apply()
}
