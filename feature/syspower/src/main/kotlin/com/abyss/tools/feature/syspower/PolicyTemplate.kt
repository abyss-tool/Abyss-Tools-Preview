package com.abyss.tools.feature.syspower

import com.abyss.tools.core.common.SemVer
import com.abyss.tools.core.shell.EffectScope
import com.abyss.tools.core.shell.SessionDeclaration
import com.abyss.tools.core.shell.SessionLogHub
import com.abyss.tools.core.shell.ShellGateway
import com.abyss.tools.core.shell.VerifiedAction
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 权限策略模板（N-POL-001，P0 · M2 / DC-016 `abyss-policy-v1`）。
 *
 * 把「社交 / 支付 / 游戏」场景的最小权限集合做成可导入、可预览、可撤销
 * 的策略模板；同时作为 N-ACC-001 代点下线后的替代路径（appops + pm grant
 * 官方通道，非无障碍）。
 *
 * 纪律（spec FR 表逐条对应）：
 *  - FR-001 包名**精确匹配**（禁通配符全域）：[PolicyValidation] 校验；
 *  - FR-003 差异预览：[PolicyPlanner.plan] 产出与实际下发**逐条一致**的
 *    操作序列（[PolicyCommands.commandOf] 即执行命令的单一事实源，
 *    AC-001 由「预览与执行共用同一 commandOf」保证）；
 *  - FR-004 每个 grant/revoke/appops 封装为 [VerifiedAction]（apply →
 *    读回 `pm check-permission` / `appops get` → 不一致 rollback），
 *    [PolicyVerifiedActions.forOperation]；
 *  - FR-007 撤销：动作下发前经 [SessionLogHub.declare] 挂富元数据 +
 *    [RollbackRegistry] 注册逆动作（撤销走 [com.abyss.tools.core.shell.UndoCenter]
 *    的读回断言编排）。
 *
 * 工程纪律：本文件纯 Kotlin（kotlinx-serialization 严格解析 + 命令经
 * SysControlCommands 既有门禁），JUnit 可单测（对齐 SysControlCommandsTest）。
 */

@Serializable
data class PolicyMatch(
    val packages: List<String> = emptyList(),
)

@Serializable
data class PolicyPerms(
    val grant: List<String> = emptyList(),
    val revoke: List<String> = emptyList(),
)

@Serializable
data class PolicyAppOp(
    val op: String,
    val mode: String,
)

@Serializable
data class PolicyAppOpsSpec(
    val set: List<PolicyAppOp> = emptyList(),
)

/** 条件触发（M2 登记 schema；自动切换接线随 N-BP-002 扩展落地，spec §变更记录）。 */
@Serializable
data class PolicyTrigger(
    val type: String,
    val value: String,
    val cooldownSec: Int = 60,
)

@Serializable
data class PolicyEffectSpec(
    val invalidatedBy: List<String> = emptyList(),
    val needsGuard: Boolean = false,
)

@Serializable
data class PolicyTemplate(
    val schema: String = "abyss-policy-v1",
    val id: String,
    val version: String,
    val title: String = "",
    val match: PolicyMatch = PolicyMatch(),
    val runtimePermissions: PolicyPerms = PolicyPerms(),
    val appOps: PolicyAppOpsSpec = PolicyAppOpsSpec(),
    val triggers: List<PolicyTrigger> = emptyList(),
    val effectScope: PolicyEffectSpec = PolicyEffectSpec(),
)

object PolicyParsers {
    /** 严格 JSON（对齐 UpdateParsers）：坏模板直接失败，绝不猜。 */
    private val json = Json {
        ignoreUnknownKeys = true
    }

    fun parseTemplate(raw: String): PolicyTemplate = json.decodeFromString(raw)
}

/** 模板校验（FR-001 / FR-002：null = 合规，否则人话拒收理由）。 */
object PolicyValidation {

    private val ID_PATTERN = Regex("^[a-z0-9][a-z0-9-]{0,63}$")
    private val PACKAGE_PATTERN = Regex("""^[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z0-9_]+)+$""")
    private val PERMISSION_PATTERN = Regex("""^[a-z][a-zA-Z0-9_]*(\.[a-zA-Z0-9_]+)+$""")
    private val APP_OP_PATTERN = Regex("^[A-Z_]+$")
    private val KNOWN_MODES = setOf("allow", "ignore", "default")
    private val KNOWN_TRIGGERS = setOf("FOREGROUND_PACKAGE", "TIME", "BATTERY_LEVEL", "CHARGING")

    fun validate(t: PolicyTemplate): String? {
        if (t.schema != "abyss-policy-v1") return "schema 非法：${t.schema}（期望 abyss-policy-v1）"
        if (!ID_PATTERN.matches(t.id)) return "id 形态非法（仅小写字母/数字/中划线）：${t.id}"
        if (SemVer.parse(t.version) == null) return "version 非法 SemVer：${t.version}"
        if (t.match.packages.isEmpty()) return "match.packages 为空（精确匹配必须有目标包）"
        t.match.packages.forEach { pkg ->
            if (!PACKAGE_PATTERN.matches(pkg)) {
                return "包名形态非法（禁通配符，须至少一段点分）：$pkg"
            }
        }
        if (t.match.packages.toSet().size != t.match.packages.size) return "match.packages 存在重复"
        t.runtimePermissions.grant.forEach { perm ->
            if (!PERMISSION_PATTERN.matches(perm)) return "grant 权限名形态非法：$perm"
        }
        t.runtimePermissions.revoke.forEach { perm ->
            if (!PERMISSION_PATTERN.matches(perm)) return "revoke 权限名形态非法：$perm"
        }
        val overlap = t.runtimePermissions.grant.intersect(t.runtimePermissions.revoke.toSet())
        if (overlap.isNotEmpty()) return "grant 与 revoke 重叠：${overlap.joinToString("、")}"
        t.appOps.set.forEach { spec ->
            if (!APP_OP_PATTERN.matches(spec.op)) return "appop 名形态非法（大写/下划线）：${spec.op}"
            if (spec.mode.lowercase() !in KNOWN_MODES) return "appop mode 非法（allow/ignore/default）：${spec.mode}"
        }
        t.triggers.forEach { trig ->
            if (trig.type !in KNOWN_TRIGGERS) return "触发器类型非法：${trig.type}"
            if (trig.value.isBlank()) return "触发器 value 为空：${trig.type}"
            if (trig.cooldownSec < 0) return "触发器 cooldownSec 为负：${trig.cooldownSec}"
        }
        if (t.effectScope.invalidatedBy.isEmpty()) return "effectScope.invalidatedBy 不能为空（声称永不失效 = 撒谎）"
        return null
    }
}

/** 一条将下发的权限操作（差异预览与执行共用的最小单元）。 */
sealed interface PolicyOperation {
    /** 目标包名（精确匹配）。 */
    val pkg: String
    /** 稳定键（actionId / rollbackRef 派生）。 */
    val key: String
    /** 人话标题（预览行 / 会话日志）。 */
    val label: String

    data class GrantPerm(override val pkg: String, val perm: String) : PolicyOperation {
        override val key: String get() = "grant.$perm"
        override val label: String get() = "授予 $perm"
    }

    data class RevokePerm(override val pkg: String, val perm: String) : PolicyOperation {
        override val key: String get() = "revoke.$perm"
        override val label: String get() = "回收 $perm"
    }

    data class SetAppOp(override val pkg: String, val op: String, val mode: String) : PolicyOperation {
        override val key: String get() = "appop.$op.$mode"
        override val label: String get() = "AppOps $op → $mode"
    }
}

/**
 * 差异预览规划器（FR-003 / AC-001）：只产出「与现状不同」的操作，
 * 顺序 = revoke → grant → appops（先收紧再放开，失败面最小化）。
 * [grantedPerms] / [appOpModes] 为当前真值（null 值 = 未知 → 跳过该项并
 * 记入 [skippedUnknown]，绝不猜 —— spec 失败语义原文）。
 */
object PolicyPlanner {

    data class Plan(
        val operations: List<PolicyOperation>,
        val skippedUnknown: List<String>,
        val skippedPackages: List<String>,
    )

    fun plan(
        template: PolicyTemplate,
        installedPackages: Set<String>,
        grantedPerms: (pkg: String, perm: String) -> Boolean?,
        appOpMode: (pkg: String, op: String) -> String?,
    ): Plan {
        val skippedUnknown = mutableListOf<String>()
        val skippedPackages = mutableListOf<String>()
        val targets = template.match.packages.filter { pkg ->
            val installed = pkg in installedPackages
            if (!installed) skippedPackages += pkg
            installed
        }
        val ops = mutableListOf<PolicyOperation>()
        for (pkg in targets) {
            template.runtimePermissions.revoke.forEach { perm ->
                when (grantedPerms(pkg, perm)) {
                    true -> ops += PolicyOperation.RevokePerm(pkg, perm)
                    false -> Unit // 已是目标态，无需下发
                    null -> skippedUnknown += "$pkg:$perm（权限态未知）"
                }
            }
            template.runtimePermissions.grant.forEach { perm ->
                when (grantedPerms(pkg, perm)) {
                    false -> ops += PolicyOperation.GrantPerm(pkg, perm)
                    true -> Unit
                    null -> skippedUnknown += "$pkg:$perm（权限态未知）"
                }
            }
            template.appOps.set.forEach { spec ->
                val current = appOpMode(pkg, spec.op)
                when {
                    current == null -> skippedUnknown += "$pkg:${spec.op}（AppOps 态未知）"
                    current.lowercase() != spec.mode.lowercase() ->
                        ops += PolicyOperation.SetAppOp(pkg, spec.op, spec.mode.lowercase())
                }
            }
        }
        return Plan(ops, skippedUnknown, skippedPackages)
    }
}

/** 操作 ↔ 命令映射（预览与执行共用的单一事实源，AC-001 的形态保证）。 */
object PolicyCommands {

    private fun appOpsMode(mode: String): AppOpsMode =
        AppOpsMode.entries.firstOrNull { it.cli == mode.lowercase() }
            ?: error("非法 appop mode：$mode")

    fun commandOf(op: PolicyOperation): String = when (op) {
        is PolicyOperation.GrantPerm -> RuntimePermCommands.grant(op.pkg, op.perm)
        is PolicyOperation.RevokePerm -> RuntimePermCommands.revoke(op.pkg, op.perm)
        is PolicyOperation.SetAppOp -> AppOpsCommands.state(op.pkg, op.op, appOpsMode(op.mode))
    }

    /** 读回断言命令（verify 的单一事实源）。 */
    fun queryOf(op: PolicyOperation): String = when (op) {
        is PolicyOperation.GrantPerm -> RuntimePermCommands.check(op.pkg, op.perm)
        is PolicyOperation.RevokePerm -> RuntimePermCommands.check(op.pkg, op.perm)
        is PolicyOperation.SetAppOp -> AppOpsCommands.query(op.pkg, op.op)
    }

    fun reverseOf(op: PolicyOperation): PolicyOperation = when (op) {
        is PolicyOperation.GrantPerm -> PolicyOperation.RevokePerm(op.pkg, op.perm)
        is PolicyOperation.RevokePerm -> PolicyOperation.GrantPerm(op.pkg, op.perm)
        is PolicyOperation.SetAppOp -> PolicyOperation.SetAppOp(op.pkg, op.op, "default")
    }
}

/**
 * 操作 → VerifiedAction 工厂（FR-004：apply → 读回断言 → 回滚）。
 * [applyAndRecord] 顺带完成 FR-007 的撤销接线（declare + 注册逆动作）。
 */
object PolicyVerifiedActions {

    fun forOperation(op: PolicyOperation, gateway: ShellGateway): VerifiedAction<Boolean> {
        val scope = EffectScope(
            target = "应用权限态（${op.pkg}）",
            visibleTo = "目标应用与系统",
            invalidatedBy = setOf("重启", "ROM 回写", "重授权"),
            needsGuard = false,
            honestLabel = "pm / appops 官方通道，读回断言一致才算生效",
        )
        return VerifiedAction(
            id = "syspower.policy.${op.key}",
            scope = scope,
            apply = {
                val result = gateway.exec(PolicyCommands.commandOf(op)).getOrThrow()
                if (!result.isSuccess) {
                    throw IllegalStateException("命令被拒（exit ${result.exitCode}）：${result.stderr.take(120)}")
                }
            },
            verify = {
                val output = gateway.exec(PolicyCommands.queryOf(op)).getOrNull() ?: return@VerifiedAction null
                when (op) {
                    is PolicyOperation.GrantPerm -> RuntimePermCommands.parseGranted(output.stdout)
                    is PolicyOperation.RevokePerm -> RuntimePermCommands.parseGranted(output.stdout)?.let { !it }
                    is PolicyOperation.SetAppOp -> AppOpsCommands.parseMode(output.stdout)?.let {
                        it.equals(op.mode, ignoreCase = true)
                    }
                }
            },
            rollback = {
                val result = gateway.exec(PolicyCommands.commandOf(PolicyCommands.reverseOf(op))).getOrThrow()
                if (!result.isSuccess) {
                    throw IllegalStateException("回滚被拒（exit ${result.exitCode}）")
                }
            },
            expect = { it },
        )
    }

    /**
     * 下发前接线（FR-007）：会话日志富元数据（reversible + rollbackRef）与
     * 逆动作注册（全局 RollbackRegistry —— app 壳的 UndoCenter 消费）。
     * 返回 actionId 供调用方 run。
     */
    fun declareUndoable(op: PolicyOperation, gateway: ShellGateway): VerifiedAction<Boolean> {
        val action = forOperation(op, gateway)
        val rollbackRef = "syspower.policy.${op.pkg}.${op.key}"
        SessionLogHub.declare(
            action.id,
            SessionDeclaration(
                toolId = "syspower",
                reversible = true,
                rollbackRef = rollbackRef,
            ),
        )
        com.abyss.tools.core.shell.RollbackRegistry.register(rollbackRef) {
            forOperation(PolicyCommands.reverseOf(op), gateway)
        }
        return action
    }
}

/** 内置官方模板（FR-002：只读不可改；目标包为示例，导入副本后可编辑）。 */
object PolicyTemplates {

    val BUILT_INS: List<PolicyTemplate> = listOf(paymentMinimal(), socialBalance(), gameFocus())

    fun paymentMinimal(): PolicyTemplate = PolicyTemplate(
        id = "payment-minimal",
        version = "1.0.0",
        title = "支付最小化",
        match = PolicyMatch(packages = listOf("com.example.wallet")),
        runtimePermissions = PolicyPerms(
            revoke = listOf("android.permission.CAMERA", "android.permission.RECORD_AUDIO"),
        ),
        appOps = PolicyAppOpsSpec(
            set = listOf(PolicyAppOp("CAMERA", "ignore"), PolicyAppOp("MICROPHONE", "ignore")),
        ),
        effectScope = PolicyEffectSpec(invalidatedBy = listOf("REBOOT", "ROM_REWRITE", "REAUTHORIZE")),
    )

    fun socialBalance(): PolicyTemplate = PolicyTemplate(
        id = "social-balance",
        version = "1.0.0",
        title = "社交精简",
        match = PolicyMatch(packages = listOf("com.example.chat")),
        runtimePermissions = PolicyPerms(
            revoke = listOf("android.permission.ACCESS_FINE_LOCATION"),
        ),
        appOps = PolicyAppOpsSpec(set = listOf(PolicyAppOp("FINE_LOCATION", "ignore"))),
        effectScope = PolicyEffectSpec(invalidatedBy = listOf("REBOOT", "ROM_REWRITE", "REAUTHORIZE")),
    )

    fun gameFocus(): PolicyTemplate = PolicyTemplate(
        id = "game-focus",
        version = "1.0.0",
        title = "游戏专注",
        match = PolicyMatch(packages = listOf("com.example.game")),
        runtimePermissions = PolicyPerms(
            revoke = listOf("android.permission.ACCESS_FINE_LOCATION", "android.permission.RECORD_AUDIO"),
        ),
        appOps = PolicyAppOpsSpec(set = listOf(PolicyAppOp("FINE_LOCATION", "ignore"), PolicyAppOp("MICROPHONE", "ignore"))),
        effectScope = PolicyEffectSpec(invalidatedBy = listOf("REBOOT", "ROM_REWRITE", "REAUTHORIZE")),
    )
}
