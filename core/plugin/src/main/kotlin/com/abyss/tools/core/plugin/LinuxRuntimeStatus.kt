package com.abyss.tools.core.plugin

import com.abyss.tools.core.common.SemVer
import com.abyss.tools.plugin.api.PluginContract

/**
 * 插件经 `ILinuxRuntime.getRuntimeInfo()` 回传的首帧快照（纯 JVM 模型）。
 *
 * Android 层把 `RuntimeInfoData` 翻译成本模型后再交给 [LinuxRuntimeStatusReducer]，
 * 这样状态归约不依赖 Binder / Parcelable，可以纯 JVM 单测。字符串取值均为插件侧
 * 枚举 id（`ShizukuAuthState` / 自检结论），未识别的值一律按未知处理（fail-closed）。
 */
data class LinuxRuntimeSnapshot(
    val pluginVersion: String = "",
    val hostApi: Int = 0,
    val domains: List<String> = emptyList(),
    val assetsReady: Boolean = false,
    val shizukuState: String = "",
    val probeSummary: String = "",
    val engineVersions: Map<String, String> = emptyMap(),
)

/** Linux 运行环境对外呈现的阶段（插件中心状态卡 / 终端后端选择共用）。 */
enum class LinuxRuntimePhase {
    /** Linux 插件未安装。 */
    NOT_INSTALLED,
    /** 已安装但连不上（插件进程未起、绑定失败、Binder 死亡）。 */
    NOT_RUNNING,
    /** 已连接但资产 / 授权 / 自检未通过。 */
    NOT_READY,
    /** 自检被平台拦截，需要到 Linux 插件内处理。 */
    DEGRADED,
    /** 可以建立会话。 */
    READY,
}

/**
 * Linux 运行环境状态（由 [LinuxRuntimeStatusReducer] 归约得到，字段只读）。
 *
 * 纪律：只有 [phase] 为 [LinuxRuntimePhase.READY] 才允许建立会话；其余阶段必须
 * 同时给出 [reason]（人话原因）与 [remedy]（引导动作），绝不显示半可用。
 * [ptySupported] 表示当前宿主类型是否支持交互式终端（Shizuku 宿主不支持 PTY）。
 */
data class LinuxRuntimeStatus(
    val phase: LinuxRuntimePhase,
    val installedVersion: SemVer? = null,
    val pluginVersion: String = "",
    val hostApi: Int = 0,
    val hostType: String = "",
    val ptySupported: Boolean = false,
    val assetsReady: Boolean = false,
    val shizukuState: String = "",
    val probeSummary: String = "",
    val domains: List<String> = emptyList(),
    val engineVersions: Map<String, String> = emptyMap(),
    val reason: String = "",
    val remedy: LinuxRuntimeRemedy = LinuxRuntimeRemedy.NONE,
) {
    val isReady: Boolean get() = phase == LinuxRuntimePhase.READY
}

/**
 * 状态归约器：把「安装账本 + 插件首帧快照 + 连接失败原因」归约成一个 [LinuxRuntimeStatus]。
 *
 * 判定顺序与插件自身的宿主选择一致：应用沙箱优先，沙箱被拦才退到 Shizuku。
 * 插件的自检结论在首次建立会话时才生成，格式为 `LEVEL:hostId:code`
 * （LEVEL 取 SANDBOX / SHELL / BLOCKED，未自检时为 `NOT_RUN`），因此：
 *  - 未自检（NOT_RUN）不等于不可用：放行建立会话，由插件在会话内完成自检，
 *    失败时回传类型化错误码，宿主据此回填状态；
 *  - Shizuku 宿主下授权状态决定能否继续使用，沙箱宿主不依赖 Shizuku。
 */
object LinuxRuntimeStatusReducer {

    const val PROBE_NOT_RUN: String = "NOT_RUN"
    const val PROBE_LEVEL_SANDBOX: String = "SANDBOX"
    const val PROBE_LEVEL_SHELL: String = "SHELL"
    const val PROBE_LEVEL_BLOCKED: String = "BLOCKED"
    const val HOST_ID_APP_SANDBOX: String = "app_sandbox"
    const val HOST_ID_UID_2000: String = "uid2000"
    const val PROBE_CODE_OK: String = "OK"
    const val PROBE_CODE_SHIZUKU_NOT_RUNNING: String = "E_SHIZUKU_NOT_RUNNING"
    const val PROBE_CODE_SHIZUKU_NOT_GRANTED: String = "E_SHIZUKU_NOT_GRANTED"

    const val HOST_TYPE_APP_SANDBOX: String = "应用沙箱宿主"
    const val HOST_TYPE_SHIZUKU: String = "Shizuku 宿主（uid 2000）"
    const val HOST_TYPE_UNKNOWN: String = "未知（自检未完成）"

    /** 自检结论三段式的解析结果；形态不符返回 null（按未自检处理）。 */
    data class ProbeReading(val level: String, val hostId: String, val code: String)

    fun parseProbe(probeSummary: String): ProbeReading? {
        if (probeSummary.isBlank() || probeSummary == PROBE_NOT_RUN) return null
        val parts = probeSummary.split(':')
        if (parts.size < 3) return null
        return ProbeReading(
            level = parts[0],
            hostId = parts[1],
            code = parts.subList(2, parts.size).joinToString(":"),
        )
    }

    /**
     * 宿主类型由自检结论里的宿主标识推断（插件没有独立的宿主类型字段）：
     * `app_sandbox` = 应用沙箱内可用；`uid2000` = 经 Shizuku shell 上下文可用。
     */
    fun hostTypeOf(probeSummary: String): String {
        val hostId = parseProbe(probeSummary)?.hostId
        return when (hostId) {
            HOST_ID_APP_SANDBOX -> HOST_TYPE_APP_SANDBOX
            HOST_ID_UID_2000 -> HOST_TYPE_SHIZUKU
            else -> HOST_TYPE_UNKNOWN
        }
    }

    /** Shizuku 授权状态的展示文案（插件侧 ShizukuAuthState id）。 */
    fun shizukuLabel(shizukuState: String): String = when (shizukuState) {
        "GRANTED" -> "已授权"
        "NOT_INSTALLED" -> "未安装"
        "NOT_RUNNING" -> "未运行"
        "NOT_GRANTED" -> "未授权"
        "REVOKED" -> "授权被撤销"
        "STALE" -> "授权已失效"
        else -> "未知"
    }

    fun reduce(
        installed: SemVer?,
        snapshot: LinuxRuntimeSnapshot?,
        reachFailure: String? = null,
        hostApiVersion: Int = PluginContract.HOST_API_VERSION,
    ): LinuxRuntimeStatus {
        val base = LinuxRuntimeStatus(phase = LinuxRuntimePhase.NOT_INSTALLED)
        val installedVersion = installed
            ?: return base.copy(reason = "未安装 Linux 运行环境插件", remedy = LinuxRuntimeRemedy.INSTALL)
        if (snapshot == null) {
            return base.copy(
                phase = LinuxRuntimePhase.NOT_RUNNING,
                installedVersion = installedVersion,
                reason = reachFailure ?: "Linux 运行环境未响应（插件未运行或连接已断开）",
                remedy = LinuxRuntimeRemedy.RETRY,
            )
        }
        val hostType = hostTypeOf(snapshot.probeSummary)
        val described = base.copy(
            phase = LinuxRuntimePhase.NOT_READY,
            installedVersion = installedVersion,
            pluginVersion = snapshot.pluginVersion,
            hostApi = snapshot.hostApi,
            hostType = hostType,
            ptySupported = hostType == HOST_TYPE_APP_SANDBOX,
            assetsReady = snapshot.assetsReady,
            shizukuState = snapshot.shizukuState,
            probeSummary = snapshot.probeSummary,
            domains = snapshot.domains,
            engineVersions = snapshot.engineVersions,
        )
        // 插件要求的宿主 API 高于本主壳：不是「稍后重试」能解决的，引导升级主壳
        if (snapshot.hostApi > hostApiVersion) {
            return described.copy(
                reason = "Linux 插件需要更新的主壳（HOST_API ${snapshot.hostApi}）",
                remedy = LinuxRuntimeRemedy.UPGRADE_HOST,
            )
        }
        if (!snapshot.assetsReady) {
            return described.copy(
                reason = "运行环境组件尚未安装完成（引擎或根文件系统缺失）",
                remedy = LinuxRuntimeRemedy.OPEN_PLUGIN,
            )
        }
        val probe = parseProbe(snapshot.probeSummary)
        if (probe == null) {
            return described.copy(
                phase = LinuxRuntimePhase.READY,
                ptySupported = true,
                reason = "环境自检将在首次建立会话时执行",
                remedy = LinuxRuntimeRemedy.NONE,
            )
        }
        if (hostType == HOST_TYPE_SHIZUKU) {
            when (snapshot.shizukuState) {
                "GRANTED" -> Unit
                "NOT_INSTALLED", "NOT_RUNNING" -> {
                    return described.copy(
                        ptySupported = false,
                        reason = "应用沙箱内无法运行 Linux 会话，且 Shizuku 未安装或未运行",
                        remedy = LinuxRuntimeRemedy.START_SHIZUKU,
                    )
                }
                else -> {
                    return described.copy(
                        ptySupported = false,
                        reason = "当前由 Shizuku 宿主运行，请为 Linux 运行环境重新授权",
                        remedy = LinuxRuntimeRemedy.AUTHORIZE_SHIZUKU,
                    )
                }
            }
        }
        if (probe.code == PROBE_CODE_OK &&
            (probe.level == PROBE_LEVEL_SANDBOX || probe.level == PROBE_LEVEL_SHELL)
        ) {
            val readyReason = if (hostType == HOST_TYPE_SHIZUKU) {
                "Linux 运行环境已就绪（Shizuku 宿主，不支持交互终端）"
            } else {
                "Linux 运行环境已就绪（应用沙箱）"
            }
            return described.copy(phase = LinuxRuntimePhase.READY, reason = readyReason, remedy = LinuxRuntimeRemedy.NONE)
        }
        if (probe.code == PROBE_CODE_SHIZUKU_NOT_RUNNING) {
            return described.copy(
                reason = "应用沙箱内无法运行 Linux 会话，且 Shizuku 未运行",
                remedy = LinuxRuntimeRemedy.START_SHIZUKU,
            )
        }
        if (probe.code == PROBE_CODE_SHIZUKU_NOT_GRANTED) {
            return described.copy(
                reason = "应用沙箱内无法运行 Linux 会话：请为 Linux 插件授予 Shizuku 权限",
                remedy = LinuxRuntimeRemedy.AUTHORIZE_SHIZUKU,
            )
        }
        if (probe.level == PROBE_LEVEL_BLOCKED) {
            return described.copy(
                phase = LinuxRuntimePhase.DEGRADED,
                reason = "应用沙箱内无法运行 Linux 会话（${probe.code}），请在 Linux 插件内查看自检结果",
                remedy = LinuxRuntimeRemedy.OPEN_PLUGIN,
            )
        }
        return described.copy(
            reason = "环境自检结果未识别（${snapshot.probeSummary}）",
            remedy = LinuxRuntimeRemedy.RETRY,
        )
    }
}
