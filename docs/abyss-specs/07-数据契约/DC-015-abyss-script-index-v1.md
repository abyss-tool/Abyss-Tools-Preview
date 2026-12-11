# DC-015 · 签名脚本索引契约（abyss-script-index-v1）

> 深渊工具 Abyss Tools · 软件规格说明书（数据契约）  
> 状态：**已实现（v0.12 客户端 + 夹具）** ｜ 优先级：**P0** ｜ 里程碑：**M2** ｜ 承载形态：**签名清单契约（新增）** ｜ 基线：**v0.11.39 / versionCode 113** ｜ 编制日期：**2026-12-07**

| 项 | 值 |
| --- | --- |
| 规格编号 | `DC-015` |
| 所属域 | 数据契约 |
| 承载形态 | 签名清单契约（新增；独立发布仓 / 插件中心式清单 + `.minisig`） |
| 当前状态 | 已实现（v0.12 客户端 + 夹具）：契约字段表 + 校验规则已随 `N-SCR-001` 落地（`ScriptIndexModels` / `ScriptIndexPolicy` 同源）；夹具镜像 `core/update/src/test/resources/channel/script-index.json` + `policy_contract_test.py` 镜像校验；发布侧 `.minisig` 上线待发布仓 `scripts/` 通道 |
| 优先级 / 里程碑 | P0 / M2 |
| 标签 | 数据契约 · 签名清单 · SemVer · 白名单域 · 通道契约镜像 |
| 关联规格 | `N-SCR-001`（能力规格与消费方）、`SEC-011`（可执行内容信任边界）、`DC-010`（夹具即通道契约镜像）、`DC-001`（abyss-version-v1 先验签同款路径）、`SEC-005` |
| 建议落盘路径 | `docs/abyss-specs/07-数据契约/DC-015-abyss-script-index-v1.md` |

---

## 1. 目标与范围

定义 `abyss-script-index-v1` 签名脚本索引清单的字段全表与校验规则：为 `ScriptLab` 与未来规则类资产提供「先验签再解析、逐条校验、逐条拒收透出」的可信内容分发契约。载体为独立发布仓 / 插件中心式清单 + `.minisig` detached 签名。

范围外：脚本本体格式与沙盒预演语义见 `N-SCR-001`；补丁升级纪律复用 `DC-007`（`abyss-patch-v1`）。

## 2. 现状锚点

- `core/update/src/main/kotlin/.../ScriptIndexModels.kt`：`ScriptIndexManifest` / `ScriptIndexItem` / `RejectedScriptEntry` 模型 + `ScriptParsers`（kotlinx-serialization 严格解析，`ignoreUnknownKeys` 前向兼容）+ `ScriptIndexPolicy` 条目校验（SemVer / 白名单域 / 64 位摘要 / 能力面 `SHIZUKU_SHELL` / 64MB 上限）；
- 夹具镜像：`core/update/src/test/resources/channel/script-index.json`（`DC-010` 纪律），由 `tools/policy_contract_test.py` 与 `core:update` 单测（14 例）双侧校验；
- 渠道常量：`AbyssChannels.SCRIPT_INDEX_JSON`；
- 发布侧：发布仓 `scripts/index.json` + `.minisig` 尚未发布（待 `RELEASE_SIGNING_KEY`），客户端先行 + 夹具镜像。

## 3. 功能需求

| 编号 | 需求描述（原子、可验证） |
|---|---|
| FR-001 | 顶层字段全表：`schema`（必须等于 `abyss-script-index-v1`，否则 fail-closed）/ `generatedAt`（RFC 3339 UTC 字符串，可空）/ `items[]`；未知顶层字段忽略不拒绝（前向兼容）。 |
| FR-002 | 条目字段全表：`id`（小写字母 / 数字 / 中划线，1~64 位）/ `version`（SemVer）/ `minApp`（SemVer，客户端门槛）/ `kind`（`shell` / `python`）/ `summary`（默认空）/ `riskLevel`（`low` / `medium` / `high`，默认 `medium`）/ `capabilities[]`（非空，唯一合法值 `SHIZUKU_SHELL`）/ `author`（可空）/ `license`（默认 `UGRL-1.0`，非空）/ `url`（https 且落在 `FetchHostPolicy` 白名单域）/ `sizeBytes`（正数，≤ 64MB）/ `sha256`（64 位十六进制）。 |
| FR-003 | 校验规则与 `ScriptIndexPolicy` 同源：`version` / `minApp` 非 SemVer、`kind` / `riskLevel` 非法枚举、`capabilities` 为空或含未知声明、`url` 非 https 或不在白名单、`sizeBytes` 非正或超 64MB、`sha256` 缺失或非 64 位十六进制、`license` 缺失 → 该条目拒收并给出人话理由。 |
| FR-004 | 条目逐条校验、逐条拒收透出：坏条目以 `RejectedScriptEntry{id, reason}` 透出到 UI，不拖垮其余条目，也不静默丢弃；`id` 自身非法时用「未知」占位。 |
| FR-005 | 先验签再解析：清单字节流经 `.minisig` detached 签名验证（`ChannelSignatureVerifier.TRUSTED_KEYS` 信任锚）之后才进入解析器；缺签名 / 验签失败整页 `UiState.Error`。 |
| FR-006 | `minApp` 门槛：`minAppSatisfied` 以 SemVer 比较裁决，解析失败即视为不满足（fail-closed）。 |
| FR-007 | 夹具镜像纪律：`core/update/src/test/resources/channel/script-index.json` 为通道契约镜像（`DC-010`），由 `tools/policy_contract_test.py`（local_gate [14/14]）与模块单测双侧校验，契约变更需同步更新夹具。 |

> 纪律：每条 FR 必须至少被一条 AC 或一个自动化用例覆盖；下表 AC 为关键验收条件，完整覆盖关系由 `QA-008 需求追溯矩阵` 与 spec-lint 登记校验。需求变更需同步更新本文件与对应的测试夹具（`src/test/resources` 为通道契约镜像）。

## 4. 契约与接口

```json
{
  "schema": "abyss-script-index-v1",
  "generatedAt": "2026-12-07T00:00:00Z",
  "items": [
    {
      "id": "clean-cache-lite",
      "version": "1.0.0",
      "minApp": "0.11.39",
      "kind": "shell",
      "summary": "清理本应用可访问的缓存目录",
      "riskLevel": "low",
      "capabilities": ["SHIZUKU_SHELL"],
      "url": "https://raw.githubusercontent.com/abyss-tool/.../clean-cache-lite.zip",
      "sizeBytes": 4096,
      "sha256": "<64 hex>",
      "license": "UGRL-1.0"
    }
  ]
}
```

- 解析：`ScriptParsers.parseIndex`（kotlinx-serialization 严格 JSON，`ignoreUnknownKeys = true`）；
- 校验：`ScriptIndexPolicy.validateEntry`（返回 null = 合规，否则人话拒收理由）；URL 白名单经 `FetchHostPolicy` 原地校验；
- 发布侧：清单 + `.minisig` 随发布仓 `scripts/` 通道上线（待 `RELEASE_SIGNING_KEY`）。

## 5. 失败语义与边界

- 坏 JSON（整体不合法）→ 解析直接失败，绝不猜（对齐 `UpdateParsers` 严格模式）；
- 坏条目 → 逐条拒收并透出（见 FR-004），不静默丢弃；
- 缺签名 / 验签失败 → 通道层 fail-closed，整页 `UiState.Error`；
- `riskLevel=high` 条目默认不展示执行按钮（`N-SCR-001` 失败语义）；
- 脚本不是「已安装插件」，条目不得声明 `shizuku.ownAuth`。

## 6. 验收标准

| 编号 | 验收条件 |
|---|---|
| AC-001 | 坏签名夹具走「先验签」路径返回 `UiState.Error`（对齐 `UpdateChecker` 同款路径）。 |
| AC-002 | 非法条目（非 SemVer / 非白名单域 / 坏摘要 / 超限体积 / 未知能力面）逐条拒收，`RejectedScriptEntry` 理由人话可达。 |
| AC-003 | `schema` 非 `abyss-script-index-v1` 的清单 fail-closed 拒绝。 |
| AC-004 | 夹具镜像 `channel/script-index.json` 经 `policy_contract_test.py` 与 `core:update` 单测（14 例）双侧校验通过。 |

> 验收方法：纯 JVM 单测（`./gradlew test`）/ CI 门禁脚本 / 真机回归清单（Android 15 与 16 各一台）/ 通道清单校验，按单元性质择一或组合。

## 7. 依赖与风险

**依赖**

- `ChannelSignatureVerifier.TRUSTED_KEYS` / `SignedHttpTransport`（先验签路径）、`FetchHostPolicy`（域白名单）、`SemVer`。

**风险**

- 发布仓 `scripts/index.json` 未上线期间契约仅靠夹具镜像回归 → 通道上线后首批真实清单须过同一套校验，无第二套口径；
- 能力面枚举当前唯一（`SHIZUKU_SHELL`）→ 未来扩展（如 python 执行域）需同步 `KNOWN_CAPABILITIES` 与本字段表。

## 8. 变更记录

| 版本 | 日期 | 说明 |
|---|---|---|
| 0.1 | 2026-12-07 | 按《深渊工具 · 新功能 Spec 方案》§7 / §5.1 创建并同步登记 v0.12 实现事实：客户端契约 + 校验规则 + 夹具镜像已落地，发布侧 `.minisig` 待发布仓 `scripts/` 通道上线。 |
