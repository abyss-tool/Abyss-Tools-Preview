package com.abyss.tools.core.update

import com.abyss.tools.core.common.SemVer
import com.abyss.tools.core.common.diagnostics.DiagnosticsLog
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 签名脚本仓库客户端（N-SCR-001 FR-001 / FR-003）。
 *
 * 通道纪律（与 UpdateChecker / PluginRepository 同构）：
 *  1. **先验签再解析**（FR-001）：索引字节流经 [SignedHttpTransport.getSigned]
 *     （.minisig detached 签名，`ChannelSignatureVerifier.TRUSTED_KEYS` 信任锚）
 *     之后才进 [ScriptParsers]；缺签名 / 验签失败 → 人话 failure →
 *     UI 整页 `UiState.Error`（不渲染半截索引，AC-001）；
 *  2. **条目逐条校验**（FR-002）：坏条目带人话理由进 [ScriptIndex.rejected]
 *     （拒收行如实上屏，不静默吞）；
 *  3. **下载走原始字节通道 + 摘要前置**（FR-003）：二进制资产不重复
 *     minisign（SHA-256 与发布链分工一致）。
 *
 * 默认不自动检查（FR-007）—— [fetchIndex] 只由用户显式动作触发。
 * 构造注入两条通道函数（验签索引 / 原始字节），单测可整体替换。
 */
class ScriptRepository(
    private val fetchSignedIndex: suspend () -> String,
    private val fetchBytes: suspend (url: String) -> ByteArray,
) {

    constructor(signed: SignedHttpTransport, indexUrl: String) : this(
        fetchSignedIndex = { signed.getSigned(indexUrl) },
        fetchBytes = { url ->
            FetchHostPolicy.check(url)
            signed.delegateTransport().getBytes(url)
        },
    )

    /**
     * 拉取并解析索引（IO 调度；坏签名 / 坏 JSON → failure 人话）。
     * 拒收条目不构成整体失败 —— 合法条目照常返回（FR-002 逐条口径）。
     */
    suspend fun fetchIndex(appVersion: SemVer): Result<ScriptIndex> =
        withContext(Dispatchers.IO) {
            runCatching {
                val raw = fetchSignedIndex()
                val manifest = ScriptParsers.parseIndex(raw)
                if (manifest.schema != "abyss-script-index-v1") {
                    throw IOException("脚本索引 schema 非法：${manifest.schema}（期望 abyss-script-index-v1）")
                }
                val accepted = mutableListOf<ScriptIndexItem>()
                val rejected = mutableListOf<RejectedScriptEntry>()
                val seenIds = mutableSetOf<String>()
                for (item in manifest.items) {
                    val reason = ScriptIndexPolicy.validateEntry(item)
                    when {
                        reason != null -> {
                            DiagnosticsLog.warn(
                                DiagnosticsLog.Kind.GENERAL,
                                subject = "script-index:${item.id.ifBlank { "unknown" }}",
                                message = reason,
                            )
                            rejected += RejectedScriptEntry(item.id.ifBlank { "unknown" }, reason)
                        }
                        item.id in seenIds -> {
                            rejected += RejectedScriptEntry(item.id, "id 重复登记")
                        }
                        else -> {
                            seenIds += item.id
                            if (ScriptIndexPolicy.minAppSatisfied(item, appVersion)) {
                                accepted += item
                            } else {
                                rejected += RejectedScriptEntry(item.id, "minApp 未满足（需 ${item.minApp}）")
                            }
                        }
                    }
                }
                ScriptIndex(manifest.generatedAt, accepted, rejected)
            }
        }

    /**
     * 下载并安装一条脚本资产（FR-003：先摘要后落盘；FR-007：大资产由 UI
     * 在调用前给出「将下载 X」确认，本层不重复弹窗）。
     */
    suspend fun download(item: ScriptIndexItem, store: ScriptAssetStore): Result<File> =
        withContext(Dispatchers.IO) {
            runCatching {
                val bytes = fetchBytes(item.url)
                if (bytes.size.toLong() != item.sizeBytes) {
                    // 体积对不上 = 通道可疑；但摘要才是判据 → 交给 installAsset 裁决
                    DiagnosticsLog.warn(
                        DiagnosticsLog.Kind.NETWORK,
                        subject = "script-asset:${item.id}",
                        message = "体积与索引不符（索引 ${item.sizeBytes} / 实际 ${bytes.size}），以摘要校验为准",
                    )
                }
                store.installAsset(item, bytes).getOrThrow()
            }
        }
}
