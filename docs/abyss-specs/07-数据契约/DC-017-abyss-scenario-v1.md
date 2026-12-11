# DC-017 · 场景配置档契约（abyss-scenario-v1）

> 深渊工具 Abyss Tools · 软件规格说明书（数据契约）  
> 状态：**已实现（v0.12 M3）** ｜ 优先级：**P1** ｜ 里程碑：**M3** ｜ 承载形态：**本地档位契约（新增）** ｜ 基线：**v0.11.55 / versionCode 155** ｜ 编制日期：**2026-12-08**

| 项 | 值 |
| --- | --- |
| 规格编号 | `DC-017` |
| 所属域 | 数据契约 |
| 承载形态 | 本地档位契约（新增） |
| 当前状态 | 已实现（v0.12 M3）：`abyss-scenario-v1` 字段表 + 校验规则已随 `N-SCN-001` 落地（`ScenarioProfile` / `ScenarioValidation` 同源）；内置三档（日常 / 平衡 / 省电）+ 导出信封（`abyss-scenario-export-v1` 摘要自校验）+ 夹具镜像 `feature/syspower/src/test/resources/scenario/scenario-profiles.json` + 15 例单测 + `policy_contract_test.py` 镜像校验 |
| 优先级 / 里程碑 | P1 / M3 |
| 标签 | 数据契约 · 场景配置档 · 三组分层 · 差异预览 |
| 关联规格 | `N-SCN-001`（能力规格与消费方）、`DC-016`（同批校验同构先例）、`SHL-009`（VerifiedAction 读回断言）、`DC-010`（夹具即通道契约镜像） |
| 建议落盘路径 | `docs/abyss-specs/07-数据契约/DC-017-abyss-scenario-v1.md` |

---

## 1. 目标与范围

定义 `abyss-scenario-v1` 场景配置档的字段全表与校验规则：把性能页签的零散开关升级为「多套档位 + 改前本地预览 + 逐字段读回断言」的可导入资产；档位字段分层为 `display` / `scheduler` / `overlay` 三组，互不干扰。

范围外：差异预览渲染 / 下发执行 / 撤销语义见 `N-SCN-001`；场景自动套用的运行时接线见 `N-BP-002`。

## 2. 现状锚点

- `feature/syspower/src/main/kotlin/.../ScenarioProfile.kt`：`ScenarioProfile` / `ScenarioDisplay` / `ScenarioScheduler` / `ScenarioOverlay` / `ScenarioTrigger` / `ScenarioEffect` 模型 + `ScenarioParsers`（kotlinx-serialization 严格解析）+ `ScenarioValidation` 校验矩阵 + `ScenarioEngine`（逐字段 VerifiedAction 应用引擎）+ `ScenarioCodec`（导出信封）；
- 内置三档（`ScenarioTemplates.BUILT_INS`）：日常（全默认）/ 平衡（120Hz）/ 省电（60Hz + 缓存进程 16）；
- 夹具镜像：`feature/syspower/src/test/resources/scenario/scenario-profiles.json`（`DC-010` 纪律），由 `tools/policy_contract_test.py`（local_gate [14/15]）与 15 例 `ScenarioProfileTest` 双侧校验。

## 3. 功能需求

| 编号 | 需求描述（原子、可验证） |
|---|---|
| FR-001 | 顶层字段全表：`schema`（必须等于 `abyss-scenario-v1`，否则 fail-closed）/ `id`（小写字母 / 数字 / 中划线，1~64 位）/ `version`（SemVer）/ `title`（≤24 字符，禁 shell 元字符）/ `display{refreshRate,dpi}` / `scheduler{deviceConfigCache}` / `overlay{enabled}` / `triggers[]{type,value,cooldownSec}` / `effectScope{invalidatedBy[],needsGuard}`。 |
| FR-002 | `display` 组：`refreshRate` 为 `auto` 或 30-240 整数字符串（`auto` = 删除覆写回系统默认）；`dpi` 为 null（本档不触碰）或 120-640。 |
| FR-003 | `scheduler` 组：`deviceConfigCache` 为 `default`（删除覆写）或 16-128 整数字符串（`DeviceConfigCommands.CACHED_MIN/MAX` 取值域，封顶防极端值）。 |
| FR-004 | `overlay` 组：`enabled` 允许 true —— 但应用时显式 `ProfileOnly`（仅生成档案，浮层服务不随档位启动，红线：不新增 FGS）。 |
| FR-005 | 触发器字段：`type` 仅 `FOREGROUND_PACKAGE` / `TIME` / `BATTERY_LEVEL` / `CHARGING`；`cooldownSec` 默认 60（M3 仅登记 schema，自动套用接线随 `N-BP-002` 扩展落地，默认关闭）。 |
| FR-006 | `effectScope.invalidatedBy` 必须非空（如 `REBOOT` / `ROM_REWRITE` / `REAUTHORIZE`），`needsGuard` 默认 false；`needsGuard=true` 的档位 UI 必须提示「需要前台守护，当前系统版本可能不保活」。 |
| FR-007 | 导出信封 `abyss-scenario-export-v1`：`{schema, generatedAtMs, contentSha256, profile}`，摘要为 profile 段 JSON 的 SHA-256；导入重算比对，一字节不符即拒收（fail-closed）；档位字段全为枚举 / 数值 / 限长标题，禁携带可执行内容。 |
| FR-008 | 夹具镜像纪律：`feature/syspower/src/test/resources/scenario/scenario-profiles.json` 为通道契约镜像（`DC-010`），由 `tools/policy_contract_test.py` 与 `ScenarioProfileTest`（15 例）双侧校验，契约变更需同步更新夹具。 |

> 纪律：每条 FR 必须至少被一条 AC 或一个自动化用例覆盖；下表 AC 为关键验收条件，完整覆盖关系由 `QA-008 需求追溯矩阵` 与 spec-lint 登记校验。需求变更需同步更新本文件与对应的测试夹具（`src/test/resources` 为通道契约镜像）。

## 4. 契约与接口

```json
{
  "schema": "abyss-scenario-v1",
  "id": "balanced",
  "version": "1.0.0",
  "title": "平衡",
  "display": { "refreshRate": "120", "dpi": null },
  "scheduler": { "deviceConfigCache": "default" },
  "overlay": { "enabled": false },
  "triggers": [],
  "effectScope": { "invalidatedBy": ["REBOOT", "ROM_REWRITE", "REAUTHORIZE"], "needsGuard": false }
}
```

- 解析：`ScenarioParsers.parseProfile`（kotlinx-serialization 严格解析）；
- 校验：`ScenarioValidation.validate`（返回 null = 合规，否则人话拒收理由）；
- 导出 / 导入：`ScenarioCodec.export` / `ScenarioCodec.import`（摘要自校验信封，往返字节一致除 `generatedAtMs`）；
- 指令边界：全部经 `SysControlCommands` 既有门禁（`PerformanceCommands` / `DisplayCommands` / `DeviceConfigCommands`，取值域封顶 + `requireSafeToken`）。

## 5. 失败语义与边界

- `schema` 不符 / SemVer 非法 / `id` 形态非法 / `refreshRate` / `dpi` / `deviceConfigCache` 超域 / `title` 超长或含元字符 / 触发器枚举非法 / `invalidatedBy` 为空 → 拒收并给人话错误（fail-closed，不猜测）；
- 导入信封摘要不符 → 拒收（内容被改动或截断）；
- 读当前值失败 / 输出不可解析 → 该字段 `Blocked`（不下发，绝不猜），其余字段独立判定。

## 6. 验收标准

| 编号 | 验收条件 |
|---|---|
| AC-001 | 坏档位（非法枚举 / 超域 / 元字符标题 / `invalidatedBy` 空）逐条拒收，理由人话可达（`ScenarioProfileTest` 覆盖）。 |
| AC-002 | 导出导入往返字节一致（除 `generatedAtMs`）+ 摘要篡改拒收（`ScenarioProfileTest` 覆盖）。 |
| AC-003 | 夹具镜像 `scenario/scenario-profiles.json` 经 `policy_contract_test.py` 与 15 例 `ScenarioProfileTest` 双侧校验通过。 |

> 验收方法：纯 JVM 单测（`./gradlew test`）/ CI 门禁脚本 / 真机回归清单（Android 15 与 16 各一台）/ 通道清单校验，按单元性质择一或组合。

## 7. 依赖与风险

**依赖**

- `SemVer`（版本门槛）、`SysControlCommands` 指令门禁（取值域）、`SHL-009`（VerifiedAction 读回断言）。

**风险**

- 「性能预设」在不同 ROM 上语义漂移 → 每字段自带取值域与 `honestLabel`，读回不一致由 `N-SCN-001` 失败语义（`Reverted` + 自动回滚）兜底；
- 触发器 schema 先行而接线未至 → 字段登记避免后续破坏性变更，运行时行为以 `N-BP-002` 扩展为准（默认关闭 + 开启二次确认）。

## 8. 变更记录

| 版本 | 日期 | 说明 |
|---|---|---|
| 0.1 | 2026-12-08 | 按《深渊工具 · 新功能 Spec 方案》§5.4 / 契约草案创建并同步登记 v0.12 M3 实现事实：字段表 + 校验规则 + 内置三档 + 导出信封 + 夹具镜像已落地（`ScenarioProfile.kt` / `scenario-profiles.json` / 15 例单测）。 |
