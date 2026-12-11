# N-POL-001 · 权限策略模板与条件自动切换

> 深渊工具 Abyss Tools · 软件规格说明书（新增能力）  
> 状态：**实现中（v0.12 · M2-B 首批已落地）** ｜ 优先级：**P0** ｜ 里程碑：**M2（M2-B）** ｜ 承载形态：**BUILT_IN** ｜ 基线：**v0.11.39 / versionCode 113** ｜ 编制日期：**2026-12-07**

| 项 | 值 |
| --- | --- |
| 规格编号 | `N-POL-001` |
| 所属域 | 新增能力 |
| 承载形态 | BUILT_IN（`:feature:syspower` + `:feature:blueprint`） |
| 当前状态 | 实现中（v0.12 · M2-B 首批已落地）：`abyss-policy-v1` 契约 + 校验矩阵 + 差异预览 + 逐条读回断言 + 撤销接线 + 内置三模板 + 11 例单测 + 夹具镜像；FR-005 / FR-006 条件触发自动切换接线待 `N-BP-002` 触发器总线扩展与 `UsageStatsForegroundSensor` 稳定后落地（无新增 FGS）；AC-003 Android 16 配额场景真机回归待 `N-ENG-002` |
| 优先级 / 里程碑 | P0 / M2（M2-B） |
| 标签 | 权限策略 · AppOps · VerifiedAction · 差异预览 · 撤销 |
| 关联规格 | `DC-016`（abyss-policy-v1 契约）、`N-ACC-001`（代点替代路径，成对交付）、`N-BP-002`（触发器总线）、`FEAT-020`（授权总管）、`SHL-009`（VerifiedAction 生效态断言）、`N-EXP-002`（撤销与入账）、`SEC-011` |
| 建议落盘路径 | `docs/abyss-specs/05-新增能力/N-POL-001-权限策略模板与条件自动切换.md` |

---

## 1. 目标与范围

把「社交 / 支付 / 游戏」等场景的最小权限集合做成可导入、可预览、可定时切换、可一键回滚的策略模板；对标幻.实验室权限模板与自动化规则，同时作为 `N-ACC-001` 替代「无障碍代点」的正当路径（`appops` + `pm grant/revoke` 官方通道，非无障碍）。

## 2. 现状锚点

M2-B 首批已落地（v0.12 主仓实测）：

- `feature/syspower/src/main/kotlin/.../PolicyTemplate.kt`：`abyss-policy-v1` 契约 + `PolicyValidation` 校验矩阵（包名精确匹配 / 权限与 AppOps 枚举 / grant-revoke 重叠拒绝）+ `PolicyPlanner` 差异预览规划器（只产出「与现状不同」的操作，未知真值跳过并记 `skippedUnknown`，绝不猜）+ `PolicyCommands` 操作 ↔ 命令单一事实源（预览与执行共用，AC-001 形态保证）+ `PolicyVerifiedActions` 读回断言工厂（apply → `pm check-permission` / `appops get` 读回 → 不一致 `rollback`）+ `declareUndoable` 撤销接线（`SessionLogHub.declare` 富元数据 + `RollbackRegistry` 逆动作注册）；
- 内置三模板（`PolicyTemplates.BUILT_INS`）：支付最小化 / 社交精简 / 游戏专注，目标包名为示例（只读不可改，导入副本后可编辑）；
- `PolicyTemplatesCard`（授权 tab）：差异预览对话框只读 → 确认下发 → 逐条断言 + 部分成功诚实上报；
- 夹具 `feature/syspower/src/test/resources/policy/policy-templates.json` + 11 例 `PolicyTemplateTest` + `tools/policy_contract_test.py` 镜像校验（local_gate [14/14]）；
- AC-001 五类高危以单测覆盖（`pm grant` / `pm revoke` / `appops set` / `appops 复位` / 撤销链读回，见 `PolicyTemplateTest` 与 `SessionLogTest`）。

尚未完成（如实登记，不虚标）：

- FR-005 / FR-006 条件触发自动切换：schema 已支持 `FOREGROUND_PACKAGE / TIME / BATTERY_LEVEL / CHARGING + cooldownSec`，接线随 `N-BP-002` 触发器总线扩展与 `UsageStatsForegroundSensor` 稳定后落地，不新增 FGS、不新增 BOOT_COMPLETED 拉起；
- AC-003 Android 16 配额场景真机回归待 `N-ENG-002`。

## 3. 功能需求

| 编号 | 需求描述（原子、可验证） |
|---|---|
| FR-001 | `abyss-policy-v1` 模板：场景名 + 目标应用匹配（包名精确匹配，禁止通配符全域）+ 允许 / 拒绝的运行时权限与 AppOps 列表。 |
| FR-002 | 模板导入 / 导出走 `N-SCR-001` 同一签名与摘要通道；内置 3 个官方模板（社交 / 支付 / 游戏），只读不可改。 |
| FR-003 | 切换前生成「差异预览」：逐条列出将 `grant/revoke` 的权限与将改的 AppOps，用户确认后才下发。 |
| FR-004 | 每个 `grant/revoke` / `appops` 动作封装为 `VerifiedAction`（apply → 读回 `dumpsys package` / `appops get` → 不一致 `rollback`），`EffectScope` 标注「重启 / ROM 回写 / 重授权失效」。 |
| FR-005 | 条件触发复用 `N-BP-002` 触发器总线（时间 / 前台包名 / 电量 / 网络 / 充电状态等），冷却与并发闸门继承 `SHL-003`。 |
| FR-006 | 所有定时切换走 WorkManager / JobScheduler，遵守 Android 16 配额；**禁止新建 FGS 与 BOOT_COMPLETED 拉起**；失败原因经 `WorkInfo.getStopReason()` 写入诊断中心。 |
| FR-007 | 每次切换产出可撤销记录（`N-EXP-002`），支持「恢复上一策略」，恢复同样走 `VerifiedAction`。 |
| FR-008 | 前台包名感知优先用 `UsageStatsManager`；**不得**为此新增或依赖 `AccessibilityService`。 |

> 纪律：每条 FR 必须至少被一条 AC 或一个自动化用例覆盖；下表 AC 为关键验收条件，完整覆盖关系由 `QA-008 需求追溯矩阵` 与 spec-lint 登记校验。需求变更需同步更新本文件与对应的测试夹具（`src/test/resources` 为通道契约镜像）。

## 4. 契约与接口

契约：`DC-016 abyss-policy-v1`（字段全表与校验规则见该规格）。模板示例：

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

接口边界：

- 预览与执行共用 `PolicyCommands.commandOf` 单一事实源（AC-001 形态保证）；
- 下发统一经 `ShellGateway` + `SysControlCommands` 既有门禁（`requireSafeToken` / `shellQuote`）；
- 撤销经 `N-EXP-002` `UndoCenter` 读回断言编排（`declareUndoable` 接线）；
- 解析 / 校验 / 规划 / 命令映射全部纯 JVM 可单测（kotlinx-serialization 严格解析），OEM 差异夹具按 `netstats` 解析器同款纪律内置。

## 5. 失败语义与边界

- 模板包名不在已安装列表 → 跳过并记日志（不猜）；
- `minApp` 不满足 / SemVer 非法 / 签名不符 → 拒绝导入；
- 读回断言两次不一致 → `EffectState.Reverted` 并提示「系统未接受，已回滚」；
- 无 Shizuku 权限 → `Blocked` 并给出授权引导；
- OEM 上 `appops` 输出格式差异导致解析失败 → 记为 `Blocked`，不降级成「当作成功」；
- 当前真值未知（null）→ 该项跳过并记入 `skippedUnknown`，绝不猜。

## 6. 验收标准

| 编号 | 验收条件 |
|---|---|
| AC-001 | 差异预览与实际下发指令逐条一致（纯 JVM 单测：预览与执行共用 `commandOf`）。 |
| AC-002 | 模拟读回不一致必触发 `rollback` 且 UI 显示 `Reverted`。 |
| AC-003 | 触发器在 Android 16 配额耗尽后不重试风暴、写 `getStopReason()`（真机回归，待 `N-ENG-002`）。 |
| AC-004 | 「恢复上一策略」后权限状态与切换前快照逐项相等。 |
| AC-005 | 全链路零 `AccessibilityService` 调用（静态门禁断言）。 |

> 验收方法：纯 JVM 单测（`./gradlew test`）/ CI 门禁脚本 / 真机回归清单（Android 15 与 16 各一台）/ 通道清单校验，按单元性质择一或组合。

## 7. 依赖与风险

**依赖**

- `N-BP-002`（FR-005 条件触发接线待其扩展）、`FEAT-020`、`SHL-009`、`N-EXP-002`（FR-007 撤销）、`N-ACC-001`（成对交付）。

**风险**

- OEM `dumpsys package` 输出差异 → 解析器必须像 `netstats` 解析器一样纯 JVM 可单测并内置多 ROM 夹具；
- 条件触发自动切换尚未接线 → schema 先行登记（`triggers` 字段已入契约），避免后续破坏性变更。

## 8. 变更记录

| 版本 | 日期 | 说明 |
|---|---|---|
| 0.1 | 2026-12-07 | 按《深渊工具 · 新功能 Spec 方案》§5.2 创建并同步登记 v0.12 M2-B 首批实现事实：契约 / 内置三模板 / 差异预览 / 逐条断言 / 撤销接线已落地；FR-005 / FR-006 条件触发接线待 `N-BP-002` 扩展与 `UsageStatsForegroundSensor` 稳定，AC-003 真机回归待 `N-ENG-002`。 |
