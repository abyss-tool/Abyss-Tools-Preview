package com.abyss.tools.core.update

import com.abyss.tools.core.common.SemVer
import java.io.IOException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 签名脚本索引契约（N-SCR-001，P0 · M2 / DC-015 `abyss-script-index-v1`）。
 *
 * 为 ScriptLab 与未来的规则类资产提供「可发现、可验签、可预演、可回滚」的
 * 可信内容通道。分发纪律（对标 LibChecker 规则库分离 + Play DCL 缓解措施）：
 *  - **先验签再解析**（FR-001）：清单字节流经 [SignedHttpTransport.getSigned]
 *    （.minisig detached 签名，`ChannelSignatureVerifier.TRUSTED_KEYS` 信任锚）
 *    之后才进入本解析器 —— 坏签名在通道层已经 fail-closed；
 *  - **条目逐条校验**（FR-002）：id / SemVer / 摘要 / 域白名单，坏条目带人话
 *    理由拒绝并透出（不静默丢弃，也不猜成合法态）；
 *  - **可执行内容 = DCL 同等等级**（SEC-011）：sha256 必填、URL 必须落在
 *    [FetchHostPolicy] 白名单内、体积必须有界 —— 缺一即拒收该条目。
 *
 * 工程纪律：纯 JVM（kotlinx-serialization 严格模式），测试夹具
 * `src/test/resources/channel/script-index.json` 即通道契约镜像（DC-010），
 * 由 tools/policy_contract_test.py 与本模块单测双侧校验。
 */

/** 脚本资产种类（kind 字段合法值；执行域只有 shell 通道 —— python 走探测降级）。 */
enum class ScriptKind(val label: String) {
    SHELL("Shell"),
    PYTHON("Python"),
}

/** 风险档位（riskLevel 字段合法值；high 默认不展示执行按钮，FR 失败语义）。 */
enum class ScriptRiskLevel(val label: String) {
    LOW("低"),
    MEDIUM("中"),
    HIGH("高"),
}

@Serializable
data class ScriptIndexItem(
    val id: String,
    val version: String,
    val minApp: String,
    val kind: String,
    val summary: String = "",
    val riskLevel: String = "medium",
    val capabilities: List<String> = emptyList(),
    val author: String? = null,
    val license: String = "UGRL-1.0",
    val url: String,
    val sizeBytes: Long = 0,
    val sha256: String,
)

@Serializable
data class ScriptIndexManifest(
    val schema: String = "abyss-script-index-v1",
    val generatedAt: String? = null,
    val items: List<ScriptIndexItem> = emptyList(),
)

/** 被拒条目（id 可能自身非法 —— 非法时用「未知」占位，理由必须人话）。 */
@Serializable
data class RejectedScriptEntry(
    val id: String,
    val reason: String,
)

/** 解析产物：合法条目 + 拒收清单（UI 如实渲染拒收行，不静默吞掉）。 */
data class ScriptIndex(
    val generatedAt: String?,
    val items: List<ScriptIndexItem>,
    val rejected: List<RejectedScriptEntry>,
)

object ScriptParsers {

    /** 严格 JSON（对齐 UpdateParsers）：坏清单直接失败，绝不猜。 */
    private val json = Json {
        ignoreUnknownKeys = true
    }

    fun parseIndex(raw: String): ScriptIndexManifest = json.decodeFromString(raw)
}

/**
 * 条目级校验（FR-002，ChannelPolicy.validateEntry 同构）：
 * null = 合规；否则人话拒收理由。URL 白名单经 [FetchHostPolicy] 原地校验。
 */
object ScriptIndexPolicy {

    private val ID_PATTERN = Regex("^[a-z0-9][a-z0-9-]{0,63}$")
    private val SHA256_PATTERN = Regex("^[0-9a-fA-F]{64}$")
    private val KINDS = ScriptKind.entries.map { it.name.lowercase() }.toSet()
    private val RISKS = ScriptRiskLevel.entries.map { it.name.lowercase() }.toSet()

    /** 脚本执行域能力面（唯一声明值：SHIZUKU_SHELL —— 与 ToolCatalog 口径一致）。 */
    val KNOWN_CAPABILITIES: Set<String> = setOf("SHIZUKU_SHELL")

    /** 索引级体积上限（64MB —— 与 abyss-patch-v1 的 zip 总量上限对齐）。 */
    const val MAX_ASSET_BYTES: Long = 64L * 1024 * 1024

    fun validateEntry(item: ScriptIndexItem): String? {
        if (item.id.isBlank()) return "id 缺失"
        if (!ID_PATTERN.matches(item.id)) return "id 形态非法（仅小写字母/数字/中划线，1..64 位）：${item.id}"
        if (SemVer.parse(item.version) == null) return "version 非法 SemVer：${item.version}"
        if (SemVer.parse(item.minApp) == null) return "minApp 非法 SemVer：${item.minApp}"
        if (item.kind.lowercase() !in KINDS) return "kind 非法（仅 shell / python）：${item.kind}"
        if (item.riskLevel.lowercase() !in RISKS) return "riskLevel 非法（仅 low / medium / high）：${item.riskLevel}"
        if (item.capabilities.isEmpty()) return "capabilities 为空（脚本必须显式声明能力面）"
        val unknownCaps = item.capabilities.filter { it !in KNOWN_CAPABILITIES }
        if (unknownCaps.isNotEmpty()) return "未知能力声明：${unknownCaps.joinToString("、")}"
        if (item.url.isBlank()) return "url 缺失"
        if (!item.url.startsWith("https://")) return "url 必须为 https：${item.url}"
        try {
            FetchHostPolicy.check(item.url)
        } catch (e: IOException) {
            return "拉取域不在白名单：${item.url}（${e.message}）"
        }
        if (item.sizeBytes <= 0) return "sizeBytes 必须为正数：${item.sizeBytes}"
        if (item.sizeBytes > MAX_ASSET_BYTES) return "sizeBytes 超上限（64MB）：${item.sizeBytes}"
        if (!SHA256_PATTERN.matches(item.sha256)) return "sha256 缺失或非 64 位十六进制"
        if (item.license.isBlank()) return "license 缺失"
        return null
    }

    /** 条目是否满足当前宿主版本（minApp 门槛，fail-closed：解析失败即不满足）。 */
    fun minAppSatisfied(item: ScriptIndexItem, appVersion: SemVer): Boolean {
        val min = SemVer.parse(item.minApp) ?: return false
        return appVersion >= min
    }
}
