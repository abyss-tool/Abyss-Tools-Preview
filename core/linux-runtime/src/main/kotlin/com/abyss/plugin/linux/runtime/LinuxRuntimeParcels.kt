package com.abyss.plugin.linux.runtime

import android.os.Parcelable
import kotlinx.parcelize.Parcelize

/**
 * Linux 运行时契约的 Parcelable 数据类（宿主侧契约副本）。
 *
 * 逐字镜像 abyss-plugin-linux `app/.../runtime/ParcelableContracts.kt` 中的数据类
 * 声明：类名、包名、字段名 / 类型 / 顺序都必须一致 —— 跨进程时 Binder 按类名找
 * CREATOR，Parcelize 按主构造函数顺序读写，任何一处不一致都会让数据错位或崩溃。
 * 插件侧契约升级时必须同步本文件（单一事实源在插件仓，这里是只读镜像）。
 *
 * 纪律：字段一律使用 parcelable 安全类型（String / Int / Long / Boolean /
 * List<String> / Map<String,String> / 嵌套数据类），枚举经 id 字符串往返。
 */

@Parcelize
data class MountSpecData(
    val source: String,
    val targetRelative: String,
    val readOnly: Boolean,
) : Parcelable

@Parcelize
data class SessionSpecData(
    val preferredDomain: String,
    val allowDomainFallback: Boolean,
    val rootfsId: String?,
    val imageId: String?,
    val workspaceSizeMb: Int,
    val env: Map<String, String>,
    val mounts: List<MountSpecData>,
    val maxCpuPercent: Int,
    val maxMemoryMb: Int,
    val execTimeoutSec: Int,
    val maxOutputBytes: Long,
    val maxConcurrentExec: Int,
    val requestedFeatures: List<String>,
    val clientTag: String,
) : Parcelable

@Parcelize
data class SessionGrantData(
    val callerPackage: String,
    val callerSignerSha256: String,
    val capability: String,
    val sessionId: String,
    val nonce: String,
    val issuedAtEpochMs: Long,
    val expiryEpochMs: Long,
    val hostSignature: String,
) : Parcelable

@Parcelize
data class DiagnosticData(
    val code: String,
    val domain: String?,
    val hint: String,
    val romHint: String,
    val recoverable: Boolean,
    val suggestedAction: String,
) : Parcelable

@Parcelize
data class DomainInfoData(
    val id: String,
    val kernel: String,
    val coldStartMs: Int,
    val features: List<String>,
    val assets: List<String>,
) : Parcelable

@Parcelize
data class RuntimeInfoData(
    val pluginVersion: String,
    val hostApi: Int,
    val capability: String,
    val domains: List<DomainInfoData>,
    val assetsReady: Boolean,
    val shizukuState: String,
    val probeSummary: String,
    val engineVersions: Map<String, String>,
) : Parcelable

@Parcelize
data class RuntimeSessionData(
    val id: String,
    val domain: String,
    val state: String,
    val spec: SessionSpecData?,
    val createdAt: Long,
    val refCount: Int,
    val grantedFeatures: List<String>,
    val diagnostic: DiagnosticData?,
) : Parcelable

@Parcelize
data class ExecCommandData(
    val argv: List<String>,
    val cwd: String,
    val env: Map<String, String>,
    val timeoutSec: Int,
    val stage: String,
    val workdirRelative: String,
) : Parcelable

@Parcelize
data class ExecResultData(
    val exitCode: Int,
    val truncated: Boolean,
    val stdoutDigest: String,
    val stderrSummary: String,
    val durationMs: Long,
    val stage: String,
    val signal: String?,
) : Parcelable

@Parcelize
data class PtyHandleData(
    val ptyId: String,
    val cols: Int,
    val rows: Int,
    val fd: Int,
) : Parcelable
