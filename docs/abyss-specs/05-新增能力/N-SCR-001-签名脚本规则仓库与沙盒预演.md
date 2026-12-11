# N-SCR-001 · 签名脚本/规则仓库与沙盒预演

> 深渊工具 Abyss Tools · 软件规格说明书（新增能力）  
> 状态：**已实现（v0.12 批次 · 客户端与夹具先行，发布仓通道待签名上线）** ｜ 优先级：**P0** ｜ 里程碑：**M2** ｜ 承载形态：**数据资产 + BUILT_IN** ｜ 基线：**v0.11.39 / versionCode 113** ｜ 编制日期：**2026-12-07**

| 项 | 值 |
| --- | --- |
| 规格编号 | `N-SCR-001` |
| 所属域 | 新增能力 |
| 承载形态 | 数据资产 + BUILT_IN（`:feature:scriptlab` + `:core:update` + `:core:common`） |
| 当前状态 | 已实现（v0.12 批次）：索引契约 + 条目校验 + 六类红线扫描 + 摘要前置资产仓 + 先验签仓库 + ScriptLab 仓库卡与沙盒预演 + 14 例单测 + 夹具镜像均已落地；发布仓 `scripts/index.json` 尚未发布（待 `RELEASE_SIGNING_KEY` 签名），客户端先行 + 夹具镜像，通道上线后即通 |
| 优先级 / 里程碑 | P0 / M2 |
| 标签 | 签名脚本 · 沙盒预演 · fail-closed · 通道契约镜像 |
| 关联规格 | `DC-015`（abyss-script-index-v1 契约）、`N-EXP-002`（运行入会话日志）、`SEC-011`（可执行内容信任边界）、`FEAT-014`（ScriptLab 载体）、`DC-010`（夹具即通道契约镜像）、`DC-007`（abyss-patch-v1 补丁纪律）、`SEC-005` |
| 建议落盘路径 | `docs/abyss-specs/05-新增能力/N-SCR-001-签名脚本规则仓库与沙盒预演.md` |

---

## 1. 目标与范围

为 `ScriptLab` 与未来的规则类资产提供「可发现、可验签、可预演、可回滚」的可信内容通道；对标幻.实验室云端脚本库与 LibChecker 规则库分离分发。

范围外（明确不做）：远程脚本自动执行、任意代码加载、用户上传内容的公开托管。

## 2. 现状锚点

v0.12 批次已落地（主仓实测）：

- `core/update/src/main/kotlin/.../ScriptIndexModels.kt`：`abyss-script-index-v1` 契约模型 + `ScriptIndexPolicy` 条目校验（SemVer / 白名单域 / 64 位摘要 / 能力面 `SHIZUKU_SHELL` / 64MB 上限）+ 坏条目人话拒收并透出（`RejectedScriptEntry`，不静默丢弃）；
- `core/update/.../ScriptScanner.kt`：六类红线 S1~S6 静态扫描（`su` / 跨包数据访问 / 未确认 `pm install` / 原始输出外传等）；
- `core/update/.../ScriptAssetStore.kt`：摘要前置零落盘 + canonical 路径断言 + `abyss-patch-v1` 补丁应用（备份 → 应用 → 失败回滚）+ 卸载清目录；
- `core/update/.../ScriptRepository.kt`：先验签再解析（`SignedHttpTransport.getSigned` 同款 `.minisig` 路径）、逐条拒收透出、默认不自动拉取；
- `core/common/.../AbyssChannels.kt` 新增 `SCRIPT_INDEX_JSON` 渠道常量；
- `feature/scriptlab/`：签名脚本仓库卡 + 沙盒预演对话框（`ScriptRepoShared.buildPreview` 纯函数零网关，AC-004 形态保证）+ 下载 / 卸载 / 导入；脚本运行入统一会话日志（FR-008）；
- 夹具 `core/update/src/test/resources/channel/script-index.json` + 14 例单测 + `tools/policy_contract_test.py` 镜像校验（local_gate [14/14]）。

尚未接通（如实登记，不虚标）：

- 真实通道资产：发布仓 `scripts/index.json` 尚未发布，需 `RELEASE_SIGNING_KEY` 签名；当前客户端先行 + 夹具镜像，通道上线后即通。

## 3. 功能需求

| 编号 | 需求描述（原子、可验证） |
|---|---|
| FR-001 | 新增 `abyss-script-index-v1` 索引清单，随 `.minisig` 发布；客户端先验签再解析，缺签名 / 验签失败整页 `UiState.Error`。 |
| FR-002 | 每条脚本 / 规则含 `id / version(SemVer) / minApp / sha256 / sizeBytes / capabilities[] / author / license / riskLevel`；索引条目逐条过 `ChannelPolicy` 域白名单。 |
| FR-003 | 下载落**应用内部存储** `filesDir/scripts/<id>/`，禁止外部存储；下载后 SHA-256 与索引比对，不符删除并报错。 |
| FR-004 | 导入前静态扫描：禁止 `su`、禁止访问 `/data/data/<其他包>`、禁止 `pm install` 未确认、禁止网络外传原始输出；扫描不通过仅可「只读查看」。 |
| FR-005 | 沙盒预演：在 `ScriptLab` 内以**只读**方式展示将执行的命令序列与 `EffectScope` 预估，用户显式点「运行」才经 `ShellGateway` 执行。 |
| FR-006 | 脚本资产走 `abyss-patch-v1` 数据补丁升级：备份 → 应用 → 失败回滚；支持一键卸载并清目录。 |
| FR-007 | 默认关闭「自动检查脚本更新」，开启需二次确认；>150MB 资产包下载前说明价值并征得同意（对齐 Play Feature Delivery UX）。 |
| FR-008 | 所有脚本执行写入 `N-EXP-002` 会话日志，含 `id / version / sha256 / 结果 / 耗时`。 |

> 纪律：每条 FR 必须至少被一条 AC 或一个自动化用例覆盖；下表 AC 为关键验收条件，完整覆盖关系由 `QA-008 需求追溯矩阵` 与 spec-lint 登记校验。需求变更需同步更新本文件与对应的测试夹具（`src/test/resources` 为通道契约镜像）。

## 4. 契约与接口

契约：`DC-015 abyss-script-index-v1`（字段全表与校验规则见该规格）。索引示例：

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

接口边界：

- 拉取走 `AbyssChannels.SCRIPT_INDEX_JSON` + `SignedHttpTransport.getSigned`（`.minisig` detached 签名，信任锚 `ChannelSignatureVerifier.TRUSTED_KEYS`）；
- 解析 / 校验 / 扫描 / 资产仓全部纯 JVM 可单测（kotlinx-serialization 严格解析 + `ignoreUnknownKeys` 前向兼容）；
- 预演 `buildPreview` 为纯函数（零 `ShellGateway` 依赖）；执行统一经 `ShellGateway` 既有 `requireSafeToken` / `shellQuote` 门禁；
- 补丁升级复用 `DC-007`（`abyss-patch-v1`）纪律，不改 `version.json` / `patches.json` 既有 schema。

## 5. 失败语义与边界

- 无签名 / 签名不匹配 / JSON 不合法 / `version` 非 SemVer / URL 不在白名单 / 摘要缺失 / 静态扫描命中红线 / 落盘路径穿越 → 一律 fail-closed 并给人话错误；
- 坏条目逐条拒收并透出（`RejectedScriptEntry`），不拖垮整页其余条目，也不静默丢弃；
- 脚本不是「已安装插件」，不得声明 `shizuku.ownAuth`；`riskLevel=high` 条目默认不展示执行按钮；
- 发布仓通道未上线期间仓库卡为空态（`UiState` 三态），不展示假数据、不虚标「已发布」。

## 6. 验收标准

| 编号 | 验收条件 |
|---|---|
| AC-001 | 用坏签名夹具验证 `UpdateChecker` 同款「先验签」路径返回 `UiState.Error`。 |
| AC-002 | 篡改 zip 一字节必拒且文件零落盘（摘要前置校验）。 |
| AC-003 | 静态扫描六类红线（S1~S6）各 1 例全拒。 |
| AC-004 | 预演态不产生任何 `gateway.exec` 调用（`buildPreview` 纯函数，单测断言）。 |
| AC-005 | 补丁应用中断后目录回滚到备份。 |
| AC-006 | 卸载后 `filesDir/scripts/<id>` 不存在。 |

> 验收方法：纯 JVM 单测（`./gradlew test`）/ CI 门禁脚本 / 真机回归清单（Android 15 与 16 各一台）/ 通道清单校验，按单元性质择一或组合。

## 7. 依赖与风险

**依赖**

- `RELEASE_SIGNING_KEY` 与 `ChannelSignatureVerifier.TRUSTED_KEYS` 既有信任锚；
- `N-EXP-002` 统一会话日志（FR-008 入账）；
- `DC-007`（`abyss-patch-v1`）与 `DC-015` 契约、`DC-010` 夹具镜像纪律。

**风险**

- 「脚本 = 可执行内容」被当作普通数据放松校验 → 由 FR-003 / FR-004 与 `SEC-011` 兜底；
- 发布仓 `scripts/index.json` 未上线期间用户侧无真实资产 → 夹具镜像保证契约与校验可回归，登记为通道缺口而非功能缺口，通道上线后即通。

## 8. 变更记录

| 版本 | 日期 | 说明 |
|---|---|---|
| 0.1 | 2026-12-07 | 按《深渊工具 · 新功能 Spec 方案》§5.1 创建并同步登记 v0.12 批次实现事实：客户端与夹具先行（ScriptIndexModels / ScriptScanner / ScriptAssetStore / ScriptRepository + ScriptLab 仓库卡与沙盒预演 + 14 例单测），发布仓 `scripts/index.json` 待 `RELEASE_SIGNING_KEY` 签名上线。 |
