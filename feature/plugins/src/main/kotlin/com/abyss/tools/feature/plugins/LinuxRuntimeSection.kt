package com.abyss.tools.feature.plugins

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.abyss.tools.core.designsystem.component.ChipTone
import com.abyss.tools.core.designsystem.component.StatusChip
import com.abyss.tools.core.plugin.LinuxRuntimePhase
import com.abyss.tools.core.plugin.LinuxRuntimeRemedy
import com.abyss.tools.core.plugin.LinuxRuntimeStatus
import com.abyss.tools.core.plugin.LinuxRuntimeStatusReducer
import com.abyss.tools.core.shell.ShizuposedAction
import com.abyss.tools.core.shell.ShizuposedFacts
import com.abyss.tools.core.shell.ShizuposedPhase
import com.abyss.tools.core.shell.ShizuposedStatus

/**
 * 插件中心顶部的「Linux 运行环境」状态卡：阶段、版本、组件、宿主类型、Shizuku 状态、原因，
 * 并按归约出的引导动作给出按钮（去安装 / 打开 Linux 插件 / 去启动 Shizuku / 重试自检）。
 */
@Composable
internal fun LinuxRuntimeSectionCard(
    status: LinuxRuntimeStatus,
    onInstall: () -> Unit,
    onOpenPlugin: () -> Unit,
    onOpenShizuku: (() -> Unit)?,
    onRetry: () -> Unit,
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(text = "Linux 运行环境", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.height(6.dp))
            StatusChip(text = linuxPhaseLabel(status.phase), tone = linuxPhaseTone(status.phase))
            Spacer(Modifier.height(6.dp))
            Text(
                text = "已安装版本：${status.installedVersion ?: "未安装"}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (status.pluginVersion.isNotEmpty()) {
                Text(
                    text = "插件上报：${status.pluginVersion}（HOST_API ${status.hostApi}）",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "组件：${if (status.assetsReady) "已就绪" else "未就绪"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(text = "宿主类型：${status.hostType}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    text = "Shizuku：${LinuxRuntimeStatusReducer.shizukuLabel(status.shizukuState)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(text = "原因：${status.reason}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                when (status.remedy) {
                    LinuxRuntimeRemedy.INSTALL -> TextButton(onClick = onInstall) { Text("去安装") }
                    LinuxRuntimeRemedy.OPEN_PLUGIN -> TextButton(onClick = onOpenPlugin) { Text("打开 Linux 插件") }
                    LinuxRuntimeRemedy.AUTHORIZE_SHIZUKU -> TextButton(onClick = onOpenPlugin) { Text("去授权") }
                    LinuxRuntimeRemedy.UPGRADE_HOST -> TextButton(onClick = onOpenPlugin) { Text("查看 Linux 插件") }
                    LinuxRuntimeRemedy.START_SHIZUKU -> if (onOpenShizuku != null) {
                        TextButton(onClick = onOpenShizuku) { Text("去启动 Shizuku") }
                    }
                    LinuxRuntimeRemedy.RETRY, LinuxRuntimeRemedy.REOPEN_SESSION -> {
                        TextButton(onClick = onRetry) { Text("重试自检") }
                    }
                    LinuxRuntimeRemedy.NONE -> TextButton(onClick = onRetry) { Text("重新自检") }
                }
            }
        }
    }
}

/**
 * 插件中心的 ShizuPosed 状态卡：只做环境检测与跳转引导。
 * 主壳自身不含 Hook 功能，未声明为 Xposed 模块，因此永远不会被 ShizuPosed 激活。
 */
@Composable
internal fun ShizuposedSectionCard(
    status: ShizuposedStatus,
    onRefresh: () -> Unit,
    onOpenShizuku: (() -> Unit)?,
) {
    val context = LocalContext.current
    val (label, tone) = when (status.phase) {
        ShizuposedPhase.NOT_INSTALLED -> "ShizuPosed：未安装" to ChipTone.NEUTRAL
        ShizuposedPhase.UNSUPPORTED -> "ShizuPosed：本机系统版本不受支持" to ChipTone.WARN
        ShizuposedPhase.SHIZUKU_DOWN -> "ShizuPosed：已安装，等待 Shizuku 启动" to ChipTone.WARN
        ShizuposedPhase.MANAGER_READY -> "ShizuPosed：管理器可用" to ChipTone.INFO
        ShizuposedPhase.HOOKED -> "ShizuPosed：已在本进程生效" to ChipTone.OK
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(text = "ShizuPosed（Xposed 兼容框架）", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.height(6.dp))
            StatusChip(text = label, tone = tone)
            Spacer(Modifier.height(6.dp))
            Text(text = status.summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                text = "说明：主壳未声明为 Xposed 模块，不会被 ShizuPosed 激活，这里只做环境检测与跳转引导",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                when (status.action) {
                    ShizuposedAction.OPEN_PROJECT -> TextButton(
                        onClick = { context.launchPackageOrUrl(null, ShizuposedFacts.PROJECT_URL) },
                    ) { Text("查看项目说明") }
                    ShizuposedAction.OPEN_SHIZUKU -> if (onOpenShizuku != null) {
                        TextButton(onClick = onOpenShizuku) { Text("打开 Shizuku") }
                    }
                    ShizuposedAction.OPEN_MANAGER -> TextButton(
                        onClick = { context.launchPackageOrUrl(ShizuposedFacts.MANAGER_PACKAGE, null) },
                    ) { Text("打开 ShizuPosed") }
                    ShizuposedAction.NONE -> Unit
                }
                TextButton(onClick = onRefresh) { Text("重新检测") }
            }
        }
    }
}

private fun linuxPhaseLabel(phase: LinuxRuntimePhase): String = when (phase) {
    LinuxRuntimePhase.NOT_INSTALLED -> "未安装"
    LinuxRuntimePhase.NOT_RUNNING -> "未连接"
    LinuxRuntimePhase.NOT_READY -> "未就绪"
    LinuxRuntimePhase.DEGRADED -> "受平台限制"
    LinuxRuntimePhase.READY -> "已就绪"
}

private fun linuxPhaseTone(phase: LinuxRuntimePhase): ChipTone = when (phase) {
    LinuxRuntimePhase.READY -> ChipTone.OK
    LinuxRuntimePhase.DEGRADED, LinuxRuntimePhase.NOT_READY -> ChipTone.WARN
    else -> ChipTone.NEUTRAL
}

/** 打开指定包的启动入口，没有安装时退回打开项目主页。 */
private fun Context.launchPackageOrUrl(packageName: String?, url: String?) {
    val launch = packageName?.let { pkg ->
        runCatching { packageManager.getLaunchIntentForPackage(pkg) }.getOrNull()
    }
    val intent = launch
        ?: url?.let { Intent(Intent.ACTION_VIEW, Uri.parse(it)) }
        ?: return
    runCatching { startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}
