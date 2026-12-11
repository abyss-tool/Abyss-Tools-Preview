package com.abyss.tools.feature.scriptlab

import com.abyss.tools.core.shell.EffectScope
import com.abyss.tools.core.update.ScriptIndexItem
import com.abyss.tools.core.update.ScriptRiskLevel
import com.abyss.tools.core.update.ScriptScanner

/**
 * 签名脚本仓库的纯逻辑层（N-SCR-001 FR-005，对齐 ScriptLabShared 纪律：
 * 零 UI 框架依赖、JVM 可单测；Compose 侧只消费数据形态）。
 *
 * **沙盒预演**（AC-004 的形态保证）：[buildPreview] 是纯函数 —— 不持有
 * 也不接受 [com.abyss.tools.core.shell.ShellGateway]，预演态在类型层面
 * 就不可能产生任何 `gateway.exec` 调用；真正执行必须回到
 * [buildRunCommand]（用户显式点「运行」）。
 */

/** 预演产物：将执行的命令序列 + 扫描裁决 + 生效范围预估（全部只读）。 */
data class ScriptRepoPreview(
    val item: ScriptIndexItem,
    /** 将经 printf 管道送进解释器的命令序列（原样展示，绝不执行）。 */
    val commandLines: List<String>,
    /** 静态扫描裁决（FR-004：命中红线仅可只读查看）。 */
    val scanViolations: List<ScriptScanner.Violation>,
    /** 生效范围预估（EffectScope 语义字符串，UI 原样渲染）。 */
    val effectScope: EffectScope,
) {
    /** 可导入执行判定：扫描通过 + 非高危（FR 失败语义：high 不展示执行按钮）。 */
    val importable: Boolean
        get() = scanViolations.isEmpty() && item.riskLevel.lowercase() != "high"
}

/** riskLevel 字符串 → 档位枚举（解析层兜底：非法值按 medium 处理）。 */
fun riskLevelOf(item: ScriptIndexItem): ScriptRiskLevel =
    ScriptRiskLevel.entries.firstOrNull { it.name.lowercase() == item.riskLevel.lowercase() }
        ?: ScriptRiskLevel.MEDIUM

/**
 * 构造沙盒预演（纯函数，零网关 / 零 IO）：
 *  - 命令序列 = 脚本体逐行（执行时经 [buildRunCommand] 的 printf 单引号
 *    管道，预演只做同源展示）；
 *  - [selfPackage] 豁免 S2 自身目录（与 core:update 扫描器同口径）。
 */
fun buildPreview(
    item: ScriptIndexItem,
    body: String,
    selfPackage: String = "com.abyss.tools",
): ScriptRepoPreview {
    val commandLines = body.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
    return ScriptRepoPreview(
        item = item,
        commandLines = commandLines,
        scanViolations = ScriptScanner.scan(body, selfPackage),
        effectScope = EffectScope(
            target = "系统全局（uid 2000 shell 上下文执行的命令面）",
            visibleTo = "随具体命令而定（预演不执行，无法替系统回答）",
            invalidatedBy = setOf("脚本自身退出", "重启"),
            needsGuard = false,
            honestLabel = "沙盒预演：仅展示将执行的命令序列与扫描裁决，未下发任何命令",
        ),
    )
}

/** 预演对话文案（UI 直消费；短句纪律 —— 长解释走 EffectScope 字段）。 */
fun ScriptRiskLevel.chipLabel(): String = label

/** 字节量人话化（与设置页同款口径，仓库行体积列）。 */
fun humanizeAssetSize(bytes: Long): String = when {
    bytes >= 1024L * 1024 -> "%.1f MB".format(bytes / 1024f / 1024f)
    bytes >= 1024L -> "%.0f KB".format(bytes / 1024f)
    else -> "$bytes B"
}
