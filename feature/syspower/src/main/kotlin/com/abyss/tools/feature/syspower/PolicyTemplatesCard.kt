package com.abyss.tools.feature.syspower

import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import com.abyss.tools.core.designsystem.component.LabeledStatusChip
import com.abyss.tools.core.designsystem.component.SectionHeader
import com.abyss.tools.core.shell.ActionRunner
import com.abyss.tools.core.shell.EffectState
import com.abyss.tools.core.shell.ShellGateway
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 权限策略模板卡（N-POL-001 UI 落点：SysControlScreen 授权 tab）。
 *
 * 交互范式（对标游龙工具「改前预览」，FR-003）：模板行 → 差异预览
 * （只读，零下发）→ 用户确认 → 逐条 VerifiedAction 下发（读回断言 +
 * 撤销接线）。未授权 Shizuku 时如实停摆（预览也依赖读回通道）。
 * 触发器自动切换（FR-005/006）随 N-BP-002 扩展落地（spec §变更记录）。
 */
@Composable
internal fun PolicyTemplatesCard(
    gateway: ShellGateway,
    authorized: Boolean,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val runner = remember { ActionRunner() }
    var busy by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<String?>(null) }
    var previewFor by remember { mutableStateOf<PolicyTemplate?>(null) }
    var previewPlan by remember { mutableStateOf<PolicyPlanner.Plan?>(null) }
    var applySummary by remember { mutableStateOf<String?>(null) }

    /** 打开差异预览：读当前真值 → plan（只读，零下发）。 */
    fun openPreview(template: PolicyTemplate) {
        if (busy || !authorized) return
        busy = true
        feedback = null
        applySummary = null
        scope.launch {
            val installed = withContext(Dispatchers.IO) { installedPackageNames(context) }
            // 逐包逐项只读查询（IO 侧真实通道；失败 → null 未知，不猜）
            val permStates = mutableMapOf<Pair<String, String>, Boolean?>()
            val opStates = mutableMapOf<Pair<String, String>, String?>()
            val targets = template.match.packages.filter { it in installed }
            withContext(Dispatchers.IO) {
                targets.forEach { pkg ->
                    (template.runtimePermissions.grant + template.runtimePermissions.revoke)
                        .forEach { perm ->
                            permStates[pkg to perm] =
                                gateway.exec(RuntimePermCommands.check(pkg, perm)).getOrNull()
                                    ?.let { RuntimePermCommands.parseGranted(it.stdout) }
                        }
                    template.appOps.set.forEach { spec ->
                        opStates[pkg to spec.op] =
                            gateway.exec(AppOpsCommands.query(pkg, spec.op)).getOrNull()
                                ?.let { AppOpsCommands.parseMode(it.stdout) }
                    }
                }
            }
            val plan = PolicyPlanner.plan(
                template,
                installedPackages = installed,
                grantedPerms = { pkg, perm -> permStates[pkg to perm] },
                appOpMode = { pkg, op -> opStates[pkg to op] },
            )
            previewPlan = plan
            previewFor = template
            busy = false
        }
    }

    /** 确认下发：逐条 VerifiedAction（declare + 注册撤销 → run）。 */
    fun applyPlan(plan: PolicyPlanner.Plan) {
        if (busy || plan.operations.isEmpty()) return
        busy = true
        feedback = null
        scope.launch {
            var applied = 0
            for (op in plan.operations) {
                val action = PolicyVerifiedActions.declareUndoable(op, gateway)
                when (val state = runner.run(action)) {
                    is EffectState.Applied<*> -> applied++
                    is EffectState.Blocked -> {
                        feedback = "第 ${applied + 1} 条被拦截：${state.error.humanMessage}"
                    }
                    is EffectState.Reverted -> {
                        feedback = "第 ${applied + 1} 条未生效（已自动回滚）：${state.reason}"
                    }
                    is EffectState.ProfileOnly -> {
                        feedback = "第 ${applied + 1} 条仅档案态（${state.note}）"
                    }
                }
                if (feedback != null) break // 首条失败即停（已生效条目可逐条撤销，诚实部分成功）
            }
            applySummary = "已生效 $applied / ${plan.operations.size} 条（可到设置 · 会话逐条撤销）"
            busy = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "权限策略模板",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            if (!authorized) {
                LabeledStatusChip(text = "需 Shizuku", tone = ChipTone.NEUTRAL)
            }
        }
        Spacer(Modifier.size(4.dp))
        Text(
            text = "场景化最小权限集，改前预览逐条确认，生效后可撤销",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        feedback?.let { msg ->
            Spacer(Modifier.size(6.dp))
            Text(
                text = msg,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
        applySummary?.let { msg ->
            Spacer(Modifier.size(6.dp))
            Text(
                text = msg,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.size(8.dp))
        if (busy) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                Text(
                    text = "读取当前权限态…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        PolicyTemplates.BUILT_INS.forEach { template ->
            Spacer(Modifier.size(8.dp))
            HorizontalDivider()
            Spacer(Modifier.size(8.dp))
            PolicyTemplateRow(
                template = template,
                enabled = authorized && !busy,
                onOpen = { openPreview(template) },
            )
        }
    }

    // ── 差异预览对话框（只读；确认后才下发）──────────────────────────
    previewFor?.let { template ->
        val plan = previewPlan
        if (plan != null) {
            AlertDialog(
                onDismissRequest = { previewFor = null },
                title = { Text(text = "差异预览 · ${template.title}") },
                text = {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 420.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (plan.operations.isEmpty()) {
                            Text(
                                text = "当前已是目标态（或目标包未安装），无需下发",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        plan.operations.forEach { op ->
                            Column {
                                Text(
                                    text = op.label,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = PolicyCommands.commandOf(op),
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        plan.skippedUnknown.forEach { note ->
                            Text(
                                text = "跳过：$note",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        plan.skippedPackages.forEach { pkg ->
                            Text(
                                text = "跳过：$pkg 未安装",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            text = "每条都经读回断言（pm check-permission / appops get），不一致自动回滚",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                confirmButton = {
                    if (plan.operations.isNotEmpty()) {
                        Button(enabled = !busy, onClick = {
                            previewFor = null
                            applyPlan(plan)
                        }) { Text("确认下发") }
                    }
                },
                dismissButton = {
                    TextButton(onClick = { previewFor = null }) { Text("取消") }
                },
            )
        }
    }
}

@Composable
private fun PolicyTemplateRow(
    template: PolicyTemplate,
    enabled: Boolean,
    onOpen: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(enabled = enabled, onClick = onOpen)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = template.title.ifBlank { template.id },
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = template.match.packages.joinToString(" / "),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TextButton(enabled = enabled, onClick = onOpen) { Text("差异预览") }
    }
}

/** 已安装包名集合（QUERY_ALL_PACKAGES 已声明；读取失败 → 空集，不猜）。 */
private fun installedPackageNames(context: Context): Set<String> = runCatching {
    context.packageManager.getInstalledPackages(0).mapNotNull { it.packageName }.toSet()
}.getOrDefault(emptySet())
