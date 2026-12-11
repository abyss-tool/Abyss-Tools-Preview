# DC-016 · 权限策略模板契约（abyss-policy-v1）

> 深渊工具 Abyss Tools · 软件规格说明书（数据契约）  
> 状态：**已实现（v0.12）** ｜ 优先级：**P0** ｜ 里程碑：**M2** ｜ 承载形态：**签名资产包契约（新增）** ｜ 基线：**v0.11.39 / versionCode 113** ｜ 编制日期：**2026-12-07**

| 项 | 值 |
| --- | --- |
| 规格编号 | `DC-016` |
| 所属域 | 数据契约 |
| 承载形态 | 签名资产包契约（新增） |
| 当前状态 | 已实现（v0.12）：`abyss-policy-v1` 字段表 + 校验规则已随 `N-POL-001` 落地（`PolicyTemplate` / `PolicyValidation` 同源）；内置三模板 + 夹具镜像 `feature/syspower/src/test/resources/policy/policy-templates.json` + 11 例单测 + `policy_contract_test.py` 镜像校验 |
| 优先级 / 里程碑 | P0 / M2 |
| 标签 | 数据契约 · 策略模板 · 包名精确匹配 · effectScope |
| 关联规格 | `N-POL-001`（能力规格与消费方）、`N-SCR-001`（同一签名与摘要通道）、`DC-015`（同批新契约，校验同构）、`SEC-011`（规则 / 模板信任边界）、`DC-010`（夹具即通道契约镜像） |
| 建议落盘路径 | `docs/abyss-specs/07-数据契约/DC-016-abyss-policy-v1.md` |

---

## 1. 目标与范围

定义 `abyss-policy-v1` 权限策略模板的字段全表与校验规则：把「社交 / 支付 / 游戏」场景的最小权限集合做成可导入、可预览、可撤销的签名资产；导入 / 导出走 `N-SCR-001` 同一签名与摘要通道。

范围外：差异预览 / 下发 / 撤销语义见 `N-POL-001`；条件触发的运行时接线见 `N-BP-002`。

## 2. 现状锚点

- `feature/syspower/src/main/kotlin/.../PolicyTemplate.kt`：`PolicyTemplate` / `PolicyMatch` / `PolicyPerms` / `PolicyAppOp` / `PolicyAppOpsSpec` / `PolicyTrigger` / `PolicyEffectSpec` 模型 + `PolicyParsers`（kotlinx-serialization 严格解析）+ `PolicyValidation` 校验矩阵；
- 内置三模板（`PolicyTemplates.BUILT_INS`）：支付最小化 / 社交精简 / 游戏专注（只读，示例包名）；
- 夹具镜像：`feature/syspower/src/test/resources/policy/policy-templates.json`（`DC-010` 纪律），由 `tools/policy_contract_test.py`（local_gate [14/14]）与 11 例 `PolicyTemplateTest` 双侧校验。

## 3. 功能需求

| 编号 | 需求描述（原子、可验证） |
|---|---|
| FR-001 | 顶层字段全表：`schema`（必须等于 `abyss-policy-v1`，否则 fail-closed）/ `id`（小写字母 / 数字 / 中划线，1~64 位）/ `version`（SemVer）/ `title`（默认空，场景名）/ `match.packages[]`（目标应用包名，精确匹配）/ `runtimePermissions{grant[],revoke[]}` / `appOps.set[]{op,mode}` / `triggers[]{type,value,cooldownSec}` / `effectScope{invalidatedBy[],needsGuard}`。 |
| FR-002 | 包名精确匹配：`match.packages` 逐条过包名形态校验（Java 包名形态正则），禁止通配符全域；目标包不在已安装列表 → 规划时跳过并记日志（不猜）。 |
| FR-003 | 权限与 AppOps 枚举校验：权限名过形态正则；`appOps.op` 为大写下划线形态；`mode` 仅 `allow` / `ignore` / `default`；`grant` 与 `revoke` 出现同一权限 → 拒收（重叠冲突）。 |
| FR-004 | 触发器字段：`type` 仅 `FOREGROUND_PACKAGE` / `TIME` / `BATTERY_LEVEL` / `CHARGING`；`cooldownSec` 默认 60（M2 仅登记 schema，自动切换接线随 `N-BP-002` 扩展落地）。 |
| FR-005 | `effectScope.invalidatedBy` 必须非空（如 `REBOOT` / `ROM_REWRITE` / `REAUTHORIZE`），`needsGuard` 默认 false；`EffectScope` 标注「重启 / ROM 回写 / 重授权失效」。 |
| FR-006 | 导入校验：`minApp` 不满足 / SemVer 非法 / 签名不符 → 拒绝导入；内置三模板只读不可改（导入副本后可编辑）。 |
| FR-007 | 夹具镜像纪律：`feature/syspower/src/test/resources/policy/policy-templates.json` 为通道契约镜像（`DC-010`），由 `tools/policy_contract_test.py` 与 `PolicyTemplateTest`（11 例）双侧校验，契约变更需同步更新夹具。 |

> 纪律：每条 FR 必须至少被一条 AC 或一个自动化用例覆盖；下表 AC 为关键验收条件，完整覆盖关系由 `QA-008 需求追溯矩阵` 与 spec-lint 登记校验。需求变更需同步更新本文件与对应的测试夹具（`src/test/resources` 为通道契约镜像）。

## 4. 契约与接口

```json
{
  "schema": "abyss-policy-v1",
  "id": "payment-minimal",
  "version": "1.0.0",
  "match": { "packages": ["com.example.wallet"] },
  "runtimePermissions": { "grant": [], "revoke": ["android.permission.CAMERA", "android.permission.RECORD_AUDIO"] },
  "appOps": { "set": [{ "op": "CAMERA", "mode": "ignore" }] },
  "triggers": [{ "type": "FOREGROUND_PACKAGE", "value": "com.example.wallet", "cooldownSec": 60 }],
  "effectScope": { "invalidatedBy": ["REBOOT", "ROM_REWRITE", "REAUTHORIZE"], "needsGuard": false }
}
```

- 解析：`PolicyParsers.parseTemplate`（kotlinx-serialization 严格解析）；
- 校验：`PolicyValidation.validate`（返回 null = 合规，否则人话拒收理由）；
- 导入 / 导出通道与签名、摘要纪律同 `DC-015` / `N-SCR-001`。

## 5. 失败语义与边界

- `schema` 不符 / SemVer 非法 / 包名形态非法 / 权限或 AppOps 枚举非法 / grant-revoke 重叠 / `invalidatedBy` 为空 → 拒收并给人话错误（fail-closed，不猜测）；
- 触发器 `type` 非法枚举 → 拒收（schema 先行登记，运行时接线随后续批次）；
- 模板包名不在已安装列表 → 不拒收模板本身，规划时跳过该包并记日志（`N-POL-001` 失败语义）。

## 6. 验收标准

| 编号 | 验收条件 |
|---|---|
| AC-001 | 坏模板（非法枚举 / grant-revoke 重叠 / 通配符包名 / `invalidatedBy` 空）逐条拒收，理由人话可达（`PolicyTemplateTest` 覆盖）。 |
| AC-002 | 差异预览与实际下发指令逐条一致：`PolicyCommands.commandOf` 为预览与执行共用单一事实源（`N-POL-001` AC-001 的契约侧保证）。 |
| AC-003 | 夹具镜像 `policy/policy-templates.json` 经 `policy_contract_test.py` 与 11 例 `PolicyTemplateTest` 双侧校验通过。 |

> 验收方法：纯 JVM 单测（`./gradlew test`）/ CI 门禁脚本 / 真机回归清单（Android 15 与 16 各一台）/ 通道清单校验，按单元性质择一或组合。

## 7. 依赖与风险

**依赖**

- `SemVer`（版本门槛）、`N-SCR-001` 签名与摘要通道、`ShellGateway` 指令门禁（`SysControlCommands`）。

**风险**

- OEM `appops` 输出格式差异 → 模板字段本身不承载 OEM 差异，读回断言差异由 `N-POL-001` 失败语义（`Blocked`）兜底；
- 触发器 schema 先行而接线未至 → 字段登记避免后续破坏性变更，运行时行为以 `N-BP-002` 扩展为准。

## 8. 变更记录

| 版本 | 日期 | 说明 |
|---|---|---|
| 0.1 | 2026-12-07 | 按《深渊工具 · 新功能 Spec 方案》§7 / §5.2 创建并同步登记 v0.12 实现事实：字段表 + 校验规则 + 内置三模板 + 夹具镜像已落地（`PolicyTemplate.kt` / `policy-templates.json` / 11 例单测）。 |
