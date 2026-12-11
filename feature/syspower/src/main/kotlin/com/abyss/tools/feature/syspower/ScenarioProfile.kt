package com.abyss.tools.feature.syspower

import android.content.Context
import com.abyss.tools.core.common.SemVer
import com.abyss.tools.core.shell.ActionRunner
import com.abyss.tools.core.shell.ActionError
import com.abyss.tools.core.shell.EffectScope
import com.abyss.tools.core.shell.EffectState
import com.abyss.tools.core.shell.RollbackRegistry
import com.abyss.tools.core.shell.SessionActor
import com.abyss.tools.core.shell.SessionDeclaration
import com.abyss.tools.core.shell.SessionLogHub
import com.abyss.tools.core.shell.ShellGateway
import com.abyss.tools.core.shell.VerifiedAction
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * 场景化性能引擎（N-SCN-001 / FEAT-045，P1 · M3 / DC-017 `abyss-scenario-v1`）。
 *
 * 把性能页签的零散开关升级为「多套配置档 + 改前本地预览 + 逐字段读回断言」。
 *
 * 纪律（spec FR 表逐条对应）：
 *  - FR-001 字段分层 `display` / `scheduler` / `overlay` 三组互不干扰
 *    （[ScenarioProfile] 数据模型即分层本体；三内置档见 [ScenarioTemplates]）；
 *  - FR-002 预览只渲染差异与 EffectScope：[ScenarioPlanner.preview] 纯函数
 *    **零 gateway 调用**（AC-001 由「预览不收网关参数」结构性保证）；
 *  - FR-003 逐字段 [VerifiedAction]：[ScenarioEngine.apply] 读当前真值 →
 *    差异才下发 → 读回断言 → 不一致自动回滚（Reverted）；`overlay` 组
 *    本轮无消费方（红线：不新增 FGS）→ 显式 [EffectState.ProfileOnly]，
 *    绝不显示为成功；
 *  - FR-005 触发器字段随契约登记，自动套用默认关闭（UI 开关持久化），
 *    接线随 N-BP-002 触发器总线落地（spec §变更记录）；
 *  - FR-006 导出/导入走摘要自校验信封（[ScenarioCodec]），档位字段全部
 *    枚举/数值（无自由文本执行位），校验层拒收含 shell 元字符的标题；
 *  - FR-007 命令复用 [SysControlCommands] 既有门禁（requireSafeToken /
 *    取值域封顶），本文件零 Android 依赖可单测。
 *
 * 模块落点说明：方案建议新建 `:feature:scenario`，但仓库模块数已达 37
 * （方案上限 34），沿用 M2 先例（N-POL-001 挂 syspower）落位本模块，
 * 独立工具页 + ToolCatalog 路由满足 DoD（见 PR 描述）。
 */

// ── DC-017 数据模型（字段分层三组，互不干扰）──────────────────────────

@Serializable
data class ScenarioDisplay(
    /** "auto" = 回系统默认（删除覆写键）；否则为 30-240 的整数字符串。 */
    val refreshRate: String = "auto",
    /** null = 本档不触碰 DPI；120-640。 */
    val dpi: Int? = null,
)

@Serializable
data class ScenarioScheduler(
    /** "default" = 删除覆写回系统默认；否则为 16-128 的整数字符串。 */
    val deviceConfigCache: String = "default",
)

@Serializable
data class ScenarioOverlay(
    val enabled: Boolean = false,
)

@Serializable
data class ScenarioTrigger(
    val type: String,
    val value: String,
    val cooldownSec: Int = 60,
)

@Serializable
data class ScenarioEffect(
    val invalidatedBy: List<String> = listOf("REBOOT", "ROM_REWRITE", "REAUTHORIZE"),
    val needsGuard: Boolean = false,
)

@Serializable
data class ScenarioProfile(
    val schema: String = "abyss-scenario-v1",
    val id: String,
    val version: String,
    val title: String = "",
    val display: ScenarioDisplay = ScenarioDisplay(),
    val scheduler: ScenarioScheduler = ScenarioScheduler(),
    val overlay: ScenarioOverlay = ScenarioOverlay(),
    val triggers: List<ScenarioTrigger> = emptyList(),
    val effectScope: ScenarioEffect = ScenarioEffect(),
)

object ScenarioParsers {
    /** 严格 JSON（对齐 PolicyParsers / UpdateParsers）：坏档直接失败，绝不猜。 */
    private val json = Json {
        ignoreUnknownKeys = true
    }

    fun parseProfile(raw: String): ScenarioProfile = json.decodeFromString(raw)

    fun parseProfileList(raw: String): List<ScenarioProfile> =
        json.decodeFromString(ListSerializer(ScenarioProfile.serializer()), raw)
}

/** 档位校验（null = 合规，否则人话拒收理由）。 */
object ScenarioValidation {

    private val ID_PATTERN = Regex("^[a-z0-9][a-z0-9-]{0,63}$")
    private val KNOWN_TRIGGERS = setOf("FOREGROUND_PACKAGE", "TIME", "BATTERY_LEVEL", "CHARGING")
    private val SHELL_METACHARS = Regex("""[;&|`$"'\\<>]""")

    fun validate(t: ScenarioProfile): String? {
        if (t.schema != "abyss-scenario-v1") return "schema 非法：${t.schema}（期望 abyss-scenario-v1）"
        if (!ID_PATTERN.matches(t.id)) return "id 形态非法（仅小写字母/数字/中划线）：${t.id}"
        if (SemVer.parse(t.version) == null) return "version 非法 SemVer：${t.version}"
        if (t.title.length > 24) return "title 超长（≤24 字符）：${t.title.length}"
        if (SHELL_METACHARS.containsMatchIn(t.title)) return "title 含命令元字符（档位禁携带可执行内容）：${t.title}"
        // display 组
        if (!isValidRefreshToken(t.display.refreshRate)) {
            return "refreshRate 非法（auto 或 ${PerformanceCommands.REFRESH_MIN_HZ}-${PerformanceCommands.REFRESH_MAX_HZ}）：${t.display.refreshRate}"
        }
        val dpi = t.display.dpi
        if (dpi != null && dpi !in 120..640) return "dpi 超出取值域 120-640：$dpi"
        // scheduler 组
        if (!isValidCacheToken(t.scheduler.deviceConfigCache)) {
            return "deviceConfigCache 非法（default 或 ${DeviceConfigCommands.CACHED_MIN}-${DeviceConfigCommands.CACHED_MAX}）：${t.scheduler.deviceConfigCache}"
        }
        // overlay 组：enabled 允许 true —— 但应用时显式 ProfileOnly（无消费方）
        // triggers：契约登记（自动套用默认关闭，接线随 N-BP-002）
        t.triggers.forEach { trig ->
            if (trig.type !in KNOWN_TRIGGERS) return "触发器类型非法：${trig.type}"
            if (trig.value.isBlank()) return "触发器 value 为空：${trig.type}"
            if (trig.cooldownSec < 0) return "触发器 cooldownSec 为负：${trig.cooldownSec}"
        }
        if (t.effectScope.invalidatedBy.isEmpty()) return "effectScope.invalidatedBy 不能为空（声称永不失效 = 撒谎）"
        return null
    }

    fun isValidRefreshToken(token: String): Boolean =
        token == "auto" || (token.toIntOrNull()?.let { it in PerformanceCommands.REFRESH_MIN_HZ..PerformanceCommands.REFRESH_MAX_HZ } == true)

    fun isValidCacheToken(token: String): Boolean =
        token == "default" || (token.toIntOrNull()?.let { it in DeviceConfigCommands.CACHED_MIN..DeviceConfigCommands.CACHED_MAX } == true)
}

// ── 预览规划器（FR-002 / AC-001：纯函数，零 gateway）──────────────────

/** 一个档位字段的稳定标识（应用报告 / 徽章渲染按此定位）。 */
enum class ScenarioField(val group: String, val label: String) {
    REFRESH_RATE("display", "刷新率"),
    DPI("display", "DPI"),
    CACHE_PROCESSES("scheduler", "后台缓存进程"),
    OVERLAY("overlay", "浮层效果"),
}

/** 预览行：目标值 + 将执行的命令 + 诚实边界（AC-001：预览即此层，不下发）。 */
data class ScenarioPreviewRow(
    val field: ScenarioField,
    /** 目标值人话（如「自适应（回系统默认）」「120Hz」「16 个」）。 */
    val targetLabel: String,
    /** 该字段将下发的命令（预览与执行共用 [ScenarioCommands] 单一事实源）。 */
    val commandPreview: String,
    val honestLabel: String,
)

object ScenarioPlanner {

    data class Preview(
        val rows: List<ScenarioPreviewRow>,
        /** ProfileOnly 字段（有目标无消费方，UI 必须显式标出）。 */
        val profileOnlyRows: List<ScenarioPreviewRow>,
        val needsGuard: Boolean,
        val invalidatedBy: List<String>,
        val triggerNote: String?,
    )

    /** 纯函数：只读档位字段渲染预览，零 gateway / 零副作用。 */
    fun preview(profile: ScenarioProfile): Preview {
        val rows = mutableListOf<ScenarioPreviewRow>()
        val profileOnly = mutableListOf<ScenarioPreviewRow>()

        rows += ScenarioPreviewRow(
            field = ScenarioField.REFRESH_RATE,
            targetLabel = refreshLabel(profile.display.refreshRate),
            commandPreview = ScenarioCommands.setRefresh(profile.display.refreshRate),
            honestLabel = "settings 官方键，重启保持，ROM 可能回写",
        )
        profile.display.dpi?.let { dpi ->
            rows += ScenarioPreviewRow(
                field = ScenarioField.DPI,
                targetLabel = "${dpi}dpi",
                commandPreview = ScenarioCommands.setDpi(dpi),
                honestLabel = "wm density 覆写，重启失效需重下",
            )
        }
        rows += ScenarioPreviewRow(
            field = ScenarioField.CACHE_PROCESSES,
            targetLabel = cacheLabel(profile.scheduler.deviceConfigCache),
            commandPreview = ScenarioCommands.setCache(profile.scheduler.deviceConfigCache),
            honestLabel = "device_config 键，Google 同步可能回写",
        )
        if (profile.overlay.enabled) {
            profileOnly += ScenarioPreviewRow(
                field = ScenarioField.OVERLAY,
                targetLabel = "声明开启浮层效果",
                commandPreview = "（不产生任何命令）",
                honestLabel = "仅生成档位档案，浮层服务不随档位启动（红线：不新增 FGS）",
            )
        }
        return Preview(
            rows = rows,
            profileOnlyRows = profileOnly,
            needsGuard = profile.effectScope.needsGuard,
            invalidatedBy = profile.effectScope.invalidatedBy,
            triggerNote = profile.triggers.takeIf { it.isNotEmpty() }?.let {
                "登记 ${it.size} 条触发器（自动套用默认关闭，接线随 N-BP-002）"
            },
        )
    }

    fun refreshLabel(token: String): String =
        if (token == "auto") "自适应（回系统默认）" else "${token}Hz"

    fun cacheLabel(token: String): String =
        if (token == "default") "系统默认" else "${token} 个"
}

/** 字段 ↔ 命令映射（预览与执行共用的单一事实源；全部复用 SysControlCommands 门禁）。 */
object ScenarioCommands {

    fun setRefresh(token: String): String =
        if (token == "auto") PerformanceCommands.resetRefreshRates()
        else PerformanceCommands.setRefreshRates(token.toInt())

    fun readRefresh(): String = PerformanceCommands.readPeakRefreshRate()

    fun setDpi(dpi: Int): String = DisplayCommands.setDensity(dpi)

    fun readDpi(): String = DisplayCommands.readDensity()

    fun setCache(token: String): String =
        if (token == "default") DeviceConfigCommands.resetMaxCachedProcesses()
        else DeviceConfigCommands.setMaxCachedProcesses(token.toInt())

    fun readCache(): String = DeviceConfigCommands.readMaxCachedProcesses()
}

// ── 应用引擎（FR-003：逐字段 VerifiedAction，读回断言 + 自动回滚）──────

/**
 * 一次档位应用的逐字段终态报告 —— 每个字段独立判定（spec 失败语义：
 * OEM 不支持某字段只 Blocked 该项，不整档回滚也不整档假成功）。
 */
data class ScenarioApplyReport(
    val profileId: String,
    val profileTitle: String,
    val outcomes: List<FieldOutcome>,
    val appliedAtMs: Long,
) {
    data class FieldOutcome(
        val field: ScenarioField,
        val state: EffectState<String>,
        /** 已是目标态（无需下发，读回即验证）。 */
        val alreadyOk: Boolean,
    )

    /** summary 行（UI「已生效 X / Y」口径：ProfileOnly 不计入成功）。 */
    fun appliedCount(): Int = outcomes.count {
        it.state is EffectState.Applied<*> && !it.alreadyOk
    }
}

object ScenarioEngine {

    private const val CODE_READ_FAILED = "E_SCN_READ"

    /**
     * 应用一个档位：读当前真值 → 差异字段逐条 VerifiedAction 下发 →
     * 读回断言不一致自动回滚（Reverted，AC-003）；`overlay.enabled=true`
     * → 显式 ProfileOnly（FR-003：仅生成档案，无消费方，不得显示为成功）。
     *
     * 读当前值失败 → 该字段 Blocked，其余字段独立继续（绝不猜）。
     */
    suspend fun apply(
        profile: ScenarioProfile,
        gateway: ShellGateway,
        runner: ActionRunner = ActionRunner(),
        clock: () -> Long = System::currentTimeMillis,
    ): ScenarioApplyReport {
        val outcomes = mutableListOf<ScenarioApplyReport.FieldOutcome>()
        outcomes += applyRefresh(profile, gateway, runner, clock)
        profile.display.dpi?.let { dpi ->
            outcomes += applyDpi(profile.id, dpi, gateway, runner, clock)
        }
        outcomes += applyCache(profile, gateway, runner, clock)
        if (profile.overlay.enabled) {
            outcomes += ScenarioApplyReport.FieldOutcome(
                field = ScenarioField.OVERLAY,
                state = EffectState.ProfileOnly(
                    note = "浮层效果仅写入档位档案，无服务启动（不新增前台服务红线）",
                    scope = overlayScope(),
                ),
                alreadyOk = false,
            )
        }
        return ScenarioApplyReport(
            profileId = profile.id,
            profileTitle = profile.title.ifBlank { profile.id },
            outcomes = outcomes,
            appliedAtMs = clock(),
        )
    }

    private suspend fun applyRefresh(
        profile: ScenarioProfile,
        gateway: ShellGateway,
        runner: ActionRunner,
        clock: () -> Long,
    ): ScenarioApplyReport.FieldOutcome {
        val scope = refreshScope()
        val target = profile.display.refreshRate
        val raw = gateway.exec(ScenarioCommands.readRefresh()).getOrNull()?.stdout?.trim()
            ?: return readBlocked(ScenarioField.REFRESH_RATE, scope)
        val currentIsTarget = matchesRefresh(raw, target)
        if (currentIsTarget) {
            return ScenarioApplyReport.FieldOutcome(
                field = ScenarioField.REFRESH_RATE,
                state = EffectState.Applied(value = raw, verifiedAtMs = clock(), scope = scope),
                alreadyOk = true,
            )
        }
        // priorToken：撤销时恢复到的应用前真值（auto = 回系统默认）
        val priorHz = raw.toFloatOrNull()
        val priorToken = if (priorHz != null && priorHz >= PerformanceCommands.REFRESH_MIN_HZ) {
            priorHz.toInt().toString()
        } else {
            "auto"
        }
        val action = refreshAction(profile.id, target, priorToken, gateway, scope)
        return ScenarioApplyReport.FieldOutcome(
            field = ScenarioField.REFRESH_RATE,
            state = runner.run(action),
            alreadyOk = false,
        )
    }

    private suspend fun applyDpi(
        profileId: String,
        dpi: Int,
        gateway: ShellGateway,
        runner: ActionRunner,
        clock: () -> Long,
    ): ScenarioApplyReport.FieldOutcome {
        val scope = dpiScope()
        val raw = gateway.exec(ScenarioCommands.readDpi()).getOrNull()?.stdout
            ?: return readBlocked(ScenarioField.DPI, scope)
        val current = DisplayCommands.parseDensity(raw)
            ?: return readBlocked(ScenarioField.DPI, scope) // 输出不可解析 = 未知，绝不盲下发
        if (current == dpi) {
            return ScenarioApplyReport.FieldOutcome(
                field = ScenarioField.DPI,
                state = EffectState.Applied(value = dpi.toString(), verifiedAtMs = clock(), scope = scope),
                alreadyOk = true,
            )
        }
        val action = dpiAction(profileId, dpi, current, gateway, scope)
        return ScenarioApplyReport.FieldOutcome(
            field = ScenarioField.DPI,
            state = runner.run(action),
            alreadyOk = false,
        )
    }

    private suspend fun applyCache(
        profile: ScenarioProfile,
        gateway: ShellGateway,
        runner: ActionRunner,
        clock: () -> Long,
    ): ScenarioApplyReport.FieldOutcome {
        val scope = cacheScope()
        val target = profile.scheduler.deviceConfigCache
        val raw = gateway.exec(ScenarioCommands.readCache()).getOrNull()?.stdout?.trim()
            ?: return readBlocked(ScenarioField.CACHE_PROCESSES, scope)
        if (matchesCache(raw, target)) {
            return ScenarioApplyReport.FieldOutcome(
                field = ScenarioField.CACHE_PROCESSES,
                state = EffectState.Applied(value = raw, verifiedAtMs = clock(), scope = scope),
                alreadyOk = true,
            )
        }
        val priorToken = raw.toIntOrNull()?.toString() ?: "default"
        val action = cacheAction(profile.id, target, priorToken, gateway, scope)
        return ScenarioApplyReport.FieldOutcome(
            field = ScenarioField.CACHE_PROCESSES,
            state = runner.run(action),
            alreadyOk = false,
        )
    }

    // ── 读回一致性口径（verify 的单一事实源，绝不猜）────────────────

    /** settings 键删除后 `settings get` 回显字面量 "null"。 */
    private const val SETTINGS_NULL = "null"

    fun matchesRefresh(raw: String, target: String): Boolean =
        if (target == "auto") {
            raw == SETTINGS_NULL || raw.isBlank()
        } else {
            raw.toFloatOrNull() == target.toFloat()
        }

    fun matchesCache(raw: String, target: String): Boolean =
        if (target == "default") {
            raw == SETTINGS_NULL || raw.isBlank()
        } else {
            raw.toIntOrNull() == target.toInt()
        }

    // ── VerifiedAction 工厂（verify = 读回原始输出，expect = 目标判定）──

    private fun refreshAction(
        profileId: String,
        target: String,
        priorToken: String,
        gateway: ShellGateway,
        scope: EffectScope,
    ): VerifiedAction<String> {
        val action = VerifiedAction(
            id = "syspower.scenario.$profileId.refresh",
            scope = scope,
            apply = {
                val result = gateway.exec(ScenarioCommands.setRefresh(target)).getOrThrow()
                if (!result.isSuccess) {
                    throw IllegalStateException("刷新率命令被拒（exit ${result.exitCode}）：${result.stderr.take(120)}")
                }
            },
            verify = { gateway.exec(ScenarioCommands.readRefresh()).getOrNull()?.stdout?.trim() },
            rollback = {
                val result = gateway.exec(ScenarioCommands.setRefresh(priorToken)).getOrThrow()
                if (!result.isSuccess) {
                    throw IllegalStateException("刷新率回滚被拒（exit ${result.exitCode}）")
                }
            },
            expect = { raw -> matchesRefresh(raw, target) },
        )
        val rollbackRef = "syspower.scenario.$profileId.refresh"
        SessionLogHub.declare(
            action.id,
            SessionDeclaration(
                toolId = "syspower",
                actor = SessionActor.USER,
                reversible = true,
                rollbackRef = rollbackRef,
            ),
        )
        RollbackRegistry.register(rollbackRef) {
            VerifiedAction(
                id = "$rollbackRef.undo",
                scope = refreshScope(),
                apply = {
                    val result = gateway.exec(ScenarioCommands.setRefresh(priorToken)).getOrThrow()
                    if (!result.isSuccess) throw IllegalStateException("撤销命令被拒（exit ${result.exitCode}）")
                },
                verify = { gateway.exec(ScenarioCommands.readRefresh()).getOrNull()?.stdout?.trim() },
                rollback = { Unit },
                expect = { raw -> matchesRefresh(raw, priorToken) },
            )
        }
        return action
    }

    private fun dpiAction(
        profileId: String,
        dpi: Int,
        priorDpi: Int,
        gateway: ShellGateway,
        scope: EffectScope,
    ): VerifiedAction<String> {
        val action = VerifiedAction(
            id = "syspower.scenario.$profileId.dpi",
            scope = scope,
            apply = {
                val result = gateway.exec(ScenarioCommands.setDpi(dpi)).getOrThrow()
                if (!result.isSuccess) {
                    throw IllegalStateException("DPI 命令被拒（exit ${result.exitCode}）：${result.stderr.take(120)}")
                }
            },
            verify = { gateway.exec(ScenarioCommands.readDpi()).getOrNull()?.stdout },
            rollback = {
                val result = gateway.exec(DisplayCommands.setDensity(priorDpi)).getOrThrow()
                if (!result.isSuccess) throw IllegalStateException("DPI 回滚被拒（exit ${result.exitCode}）")
            },
            expect = { raw -> DisplayCommands.parseDensity(raw) == dpi },
        )
        val rollbackRef = "syspower.scenario.$profileId.dpi"
        SessionLogHub.declare(
            action.id,
            SessionDeclaration(toolId = "syspower", reversible = true, rollbackRef = rollbackRef),
        )
        RollbackRegistry.register(rollbackRef) {
            VerifiedAction(
                id = "$rollbackRef.undo",
                scope = dpiScope(),
                apply = {
                    val result = gateway.exec(DisplayCommands.setDensity(priorDpi)).getOrThrow()
                    if (!result.isSuccess) throw IllegalStateException("撤销命令被拒（exit ${result.exitCode}）")
                },
                verify = { gateway.exec(ScenarioCommands.readDpi()).getOrNull()?.stdout },
                rollback = { Unit },
                expect = { raw -> DisplayCommands.parseDensity(raw) == priorDpi },
            )
        }
        return action
    }

    private fun cacheAction(
        profileId: String,
        target: String,
        priorToken: String,
        gateway: ShellGateway,
        scope: EffectScope,
    ): VerifiedAction<String> {
        val action = VerifiedAction(
            id = "syspower.scenario.$profileId.cache",
            scope = scope,
            apply = {
                val result = gateway.exec(ScenarioCommands.setCache(target)).getOrThrow()
                if (!result.isSuccess) {
                    throw IllegalStateException("缓存进程命令被拒（exit ${result.exitCode}）：${result.stderr.take(120)}")
                }
            },
            verify = { gateway.exec(ScenarioCommands.readCache()).getOrNull()?.stdout?.trim() },
            rollback = {
                val result = gateway.exec(ScenarioCommands.setCache(priorToken)).getOrThrow()
                if (!result.isSuccess) throw IllegalStateException("缓存进程回滚被拒（exit ${result.exitCode}）")
            },
            expect = { raw -> matchesCache(raw, target) },
        )
        val rollbackRef = "syspower.scenario.$profileId.cache"
        SessionLogHub.declare(
            action.id,
            SessionDeclaration(toolId = "syspower", reversible = true, rollbackRef = rollbackRef),
        )
        RollbackRegistry.register(rollbackRef) {
            VerifiedAction(
                id = "$rollbackRef.undo",
                scope = cacheScope(),
                apply = {
                    val result = gateway.exec(ScenarioCommands.setCache(priorToken)).getOrThrow()
                    if (!result.isSuccess) throw IllegalStateException("撤销命令被拒（exit ${result.exitCode}）")
                },
                verify = { gateway.exec(ScenarioCommands.readCache()).getOrNull()?.stdout?.trim() },
                rollback = { Unit },
                expect = { raw -> matchesCache(raw, priorToken) },
            )
        }
        return action
    }

    private fun readBlocked(field: ScenarioField, scope: EffectScope): ScenarioApplyReport.FieldOutcome =
        ScenarioApplyReport.FieldOutcome(
            field = field,
            state = EffectState.Blocked(
                ActionError(
                    code = CODE_READ_FAILED,
                    humanMessage = "读取当前值失败（Shizuku 未就绪或系统拒绝），该字段不下发",
                ),
                scope,
            ),
            alreadyOk = false,
        )

    // ── EffectScope（诚实声明：谁看得见 / 何时失效 / 是否需守护）────────

    private fun refreshScope() = EffectScope(
        target = "系统刷新率（全局）",
        visibleTo = "系统界面与全部应用",
        invalidatedBy = setOf("重启", "ROM 回写", "系统调度接管"),
        needsGuard = false,
        honestLabel = "settings 官方键，读回断言一致才算生效",
    )

    private fun dpiScope() = EffectScope(
        target = "屏幕密度覆写（全局）",
        visibleTo = "系统界面与全部应用",
        invalidatedBy = setOf("重启", "ROM 回写"),
        needsGuard = false,
        honestLabel = "wm density 覆写，撤销可还原",
    )

    private fun cacheScope() = EffectScope(
        target = "后台缓存进程上限（全局）",
        visibleTo = "系统与后台应用",
        invalidatedBy = setOf("Google 同步回写", "重启"),
        needsGuard = false,
        honestLabel = "device_config 键，delete 回系统默认",
    )

    private fun overlayScope() = EffectScope(
        target = "档位档案文件（仅本应用）",
        visibleTo = "无人（无消费方）",
        invalidatedBy = setOf("重新导入", "应用卸载"),
        needsGuard = false,
        honestLabel = "仅档案：浮层服务不随档位启动",
    )
}

// ── 内置档位（FR-001：日常 / 平衡 / 省电，只读不可改）──────────────────

object ScenarioTemplates {

    val BUILT_INS: List<ScenarioProfile> = listOf(daily(), balanced(), powerSaver())

    fun daily(): ScenarioProfile = ScenarioProfile(
        id = "daily",
        version = "1.0.0",
        title = "日常",
        display = ScenarioDisplay(refreshRate = "auto", dpi = null),
        scheduler = ScenarioScheduler(deviceConfigCache = "default"),
        overlay = ScenarioOverlay(enabled = false),
        effectScope = ScenarioEffect(invalidatedBy = listOf("REBOOT", "ROM_REWRITE", "REAUTHORIZE")),
    )

    fun balanced(): ScenarioProfile = ScenarioProfile(
        id = "balanced",
        version = "1.0.0",
        title = "平衡",
        display = ScenarioDisplay(refreshRate = "120", dpi = null),
        scheduler = ScenarioScheduler(deviceConfigCache = "default"),
        overlay = ScenarioOverlay(enabled = false),
        effectScope = ScenarioEffect(invalidatedBy = listOf("REBOOT", "ROM_REWRITE", "REAUTHORIZE")),
    )

    fun powerSaver(): ScenarioProfile = ScenarioProfile(
        id = "power-saver",
        version = "1.0.0",
        title = "省电",
        display = ScenarioDisplay(refreshRate = "60", dpi = null),
        scheduler = ScenarioScheduler(deviceConfigCache = "16"),
        overlay = ScenarioOverlay(enabled = false),
        effectScope = ScenarioEffect(invalidatedBy = listOf("REBOOT", "ROM_REWRITE", "REAUTHORIZE")),
    )
}

// ── 用户自定义档位持久化（BlueprintStore 同构：filesDir + 原子写）──────

/**
 * 自定义档位存储（`filesDir/scenario/profiles.json`，构造只依赖 java.io.File
 * —— 纯 JVM，TemporaryFolder 可单测）。写入走「tmp → 原子改名」，半截 JSON
 * 永不落盘；读档坏 JSON → fail-closed 返回失败并保留旧档，绝不猜。
 */
class ScenarioStore(private val dir: File) {

    private val json = Json { ignoreUnknownKeys = true }
    private val file: File get() = File(dir, PROFILES_FILE)

    fun load(): Result<List<ScenarioProfile>> = runCatching {
        if (!file.exists()) return@runCatching emptyList()
        ScenarioParsers.parseProfileList(file.readText())
    }

    fun save(profiles: List<ScenarioProfile>): Result<Unit> = runCatching {
        dir.mkdirs()
        val content = json.encodeToString(ListSerializer(ScenarioProfile.serializer()), profiles)
        val tmp = File(dir, "$PROFILES_FILE.tmp")
        try {
            tmp.writeText(content)
            if (!tmp.renameTo(file)) {
                throw IOException("原子改名失败：$PROFILES_FILE")
            }
        } finally {
            if (tmp.exists()) tmp.delete()
        }
    }

    /** upsert（同 id 覆盖）+ 校验拒收非法档位。 */
    fun upsert(profile: ScenarioProfile): Result<List<ScenarioProfile>> {
        ScenarioValidation.validate(profile)?.let { return Result.failure(IllegalArgumentException(it)) }
        return load().mapCatching { current ->
            val next = current.filterNot { it.id == profile.id } + profile
            save(next).getOrThrow()
            next
        }
    }

    fun delete(profileId: String): Result<List<ScenarioProfile>> =
        load().mapCatching { current ->
            val next = current.filterNot { it.id == profileId }
            save(next).getOrThrow()
            next
        }

    companion object {
        private const val PROFILES_FILE = "profiles.json"
        const val DIRECTORY = "scenario"

        fun create(context: Context): ScenarioStore =
            ScenarioStore(File(context.filesDir, DIRECTORY))
    }
}

// ── 导出 / 导入信封（FR-006：摘要自校验，档位禁携带可执行内容）──────────

/**
 * 导出信封：`{schema, generatedAtMs, contentSha256, profile}`。
 * 导入时重算 profile 段摘要比对 —— 一字节被改即拒收（fail-closed）。
 * 往返字节一致（除 generatedAtMs，AC-004）由 kotlinx-serialization
 * 稳定字段序保证（同一数据类编码两次输出相同字节）。
 */
object ScenarioCodec {

    const val EXPORT_SCHEMA = "abyss-scenario-export-v1"

    @Serializable
    data class ExportEnvelope(
        val schema: String = EXPORT_SCHEMA,
        val generatedAtMs: Long,
        val contentSha256: String,
        val profile: ScenarioProfile,
    )

    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = false
    }

    fun export(profile: ScenarioProfile, clock: () -> Long = System::currentTimeMillis): String {
        val profileJson = json.encodeToString(ScenarioProfile.serializer(), profile)
        val envelope = ExportEnvelope(
            generatedAtMs = clock(),
            contentSha256 = sha256Hex(profileJson),
            profile = profile,
        )
        return json.encodeToString(ExportEnvelope.serializer(), envelope)
    }

    /** 导入：schema / 摘要 / 档位校验三重把关，任一不符即拒收。 */
    fun import(raw: String): Result<ScenarioProfile> = runCatching {
        val envelope = json.decodeFromString(ExportEnvelope.serializer(), raw)
        if (envelope.schema != EXPORT_SCHEMA) {
            throw IllegalArgumentException("导出信封 schema 非法：${envelope.schema}")
        }
        val profileJson = json.encodeToString(ScenarioProfile.serializer(), envelope.profile)
        val digest = sha256Hex(profileJson)
        if (digest != envelope.contentSha256) {
            throw IllegalArgumentException("摘要不符（内容被改动或截断），拒收")
        }
        ScenarioValidation.validate(envelope.profile)?.let {
            throw IllegalArgumentException(it)
        }
        envelope.profile
    }

    fun sha256Hex(content: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(content.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}

// ── 温控读取（FR-004：不可读 → null 显式「不可用」，绝不填 0）──────────

/**
 * 温度数值解析（纯函数）：BatteryManager 电量温度为 0.1℃ 单位整数，
 * 热区节点为 0.001℃ 单位整数。解析失败 / 越界 → null（绝不猜）。
 */
object ThermalReading {

    /** BatteryManager.EXTRA_TEMPERATURE（deci-℃）→ ℃；越界（>150℃）视为坏值。 */
    fun fromBatteryDeciC(deciC: Int): Double? {
        val c = deciC / 10.0
        return if (c in -40.0..150.0) c else null
    }

    /** 热区节点 temp 文件（/sys/class/thermal 下，milli-℃ 单位）；坏行 → null。 */
    fun fromZoneMilliC(raw: String): Double? {
        val milli = raw.trim().toIntOrNull() ?: return null
        val c = milli / 1000.0
        return if (c in -40.0..150.0) c else null
    }
}
