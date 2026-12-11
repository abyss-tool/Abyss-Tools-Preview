# N-ACC-001 · 无障碍能力降级与代点替代

> 深渊工具 Abyss Tools · 软件规格说明书（新增能力）  
> 状态：**已实现（v0.12 批次 · 合规重构收口）** ｜ 优先级：**P0** ｜ 里程碑：**M2** ｜ 承载形态：**重构（不新增能力）** ｜ 基线：**v0.11.39 / versionCode 113** ｜ 编制日期：**2026-12-07**

| 项 | 值 |
| --- | --- |
| 规格编号 | `N-ACC-001` |
| 所属域 | 新增能力 |
| 承载形态 | 重构（不新增能力；`app/.../privilege` + `core:common` + 静态门禁） |
| 当前状态 | 已实现（v0.12 批次）：`AbyssAccessibilityService` 移除 `tap()` / `dispatchGesture`、配置移除 `canPerformGestures`，服务收窄为前台包名只读快照；`UsageStatsForegroundSensor` 承接前台感知；`ToolMode` 增 `deprecated` 字段并渲染「已降级」徽章；`verified_action_guard.py` V4 红线（自测 20 例）；`ToolCatalogTest` 增 2 例降级契约 |
| 优先级 / 里程碑 | P0 / M2 |
| 标签 | 无障碍合规 · 代点下线 · UsageStats · 静态红线 |
| 关联规格 | `N-POL-001`（代点替代路径，成对交付）、`N-ICON-001`（前台包名感知消费方）、`ARC-011`（权限能力与档位模型）、`FEAT-039` / `FEAT-040`（功能级门禁 / 占位工具处置）、`QA-006`（安全回归用例集）、`SEC-011` |
| 建议落盘路径 | `docs/abyss-specs/05-新增能力/N-ACC-001-无障碍能力降级与代点替代.md` |

---

## 1. 目标与范围

清算合规债务：保留 `N-ICON-001` medium 模式所需的前台包名感知，移除「自动化代点」对无障碍的依赖，把 `Capability.ACCESSIBILITY` 从「执行能力」降级为「兼容期只读残留」，并给出彻底下线路径（Play 无障碍政策：非无障碍用途不得用 AccessibilityService 自主发起 / 规划 / 执行操作）。

## 2. 现状锚点

v0.12 批次已落地（主仓实测）：

- `app/src/main/kotlin/com/abyss/tools/privilege/AbyssAccessibilityService.kt`：已移除 `tap()` / `dispatchGesture`；`app/src/main/res/xml/accessibility_service_config.xml` 移除 `canPerformGestures`，保持 `isAccessibilityTool="false"` 如实声明；服务收窄为前台包名只读快照（`typeWindowStateChanged` + `flagDefault`，不申请 `canRetrieveWindowContent`），可被用户随时关闭；
- `app/.../privilege/UsageStatsForegroundSensor.kt`（新增后随 N-ICON-002 转拉取式）：近窗前台包名只读接口（`latestForeground`，遥测消费），未授权无数据 → null（不猜）；
- `core/common/.../ToolCatalog.kt`：`ToolMode` 新增 `deprecated` 字段（默认 false，向后兼容既有 28 条 `ToolDef` 构造）；`ID_TASK_BLUEPRINT` 自动确认与 `ID_AUTOMATION` 代点均标记已降级（`ID_AUTOMATION` 整页 required 降为 SH 单门槛），文案统一「已降级：请改用系统控制中心的权限策略模板」；
- `ToolModesCard` 渲染「已降级」徽章（非 ✓/✗）；`anyModeUsable` 裁决排除 deprecated 模式（导航与横幅同口径，避免「可点进去全是停用」）；
- `tools/verified_action_guard.py` V4 红线：新代码出现 `dispatchGesture` / `performAction` / `isAccessibilityTool=true` 即 CI 失败（自测 20 例，接入 local_gate [9/14]）；
- `ToolCatalogTest` 增 2 例降级契约；
- 设置页图标卡改用使用情况访问引导：未授权停摆提示 + 系统授权页直达。

## 3. 功能需求

| 编号 | 需求描述（原子、可验证） |
|---|---|
| FR-001 | `ToolCatalog` 中「代点 / 自动确认」模式改为 `DEPRECATED` 展示 + 一键跳转 `N-POL-001` 策略模板，不再作为可用执行路径。 |
| FR-002 | 前台包名感知迁移到 `UsageStatsManager`（需用户授予使用情况访问权限，未授权时无数据即 null，不推断不猜）。**N-ICON-002（2026-12-10）后续**：场景化自动切换整体下线，传感器转拉取式仅存遥测职责。 |
| FR-003 | `AbyssAccessibilityService` 保留但收窄：移除 `tap()` 与 `canPerformGestures`，配置改为 `flagDefault` + 仅 `typeWindowStateChanged`；服务可被用户随时关闭。 |
| FR-004 | 蓝图引擎中依赖代点的步骤类型标记为 `unsupported`，执行到该步返回 `EffectState.Blocked` 并提示替代方案，禁止静默跳过。 |
| FR-005 | `verified_action_guard.py` 增加静态红线：新代码出现 `dispatchGesture` / `performAction` / `isAccessibilityTool=true` 即 CI 失败。 |
| FR-006 | 升级 `QA-006` 安全回归用例集：覆盖「未授权 UsageStats」「服务被系统关闭」「蓝图遇到 unsupported 步骤」三条路径。 |
| FR-007 | 文档同步：`AGENTS.md`、`SECURITY.md`、`ARC-011`、`FEAT-039/040` Spec 中「代点」表述统一改为「已降级」。 |

> 纪律：每条 FR 必须至少被一条 AC 或一个自动化用例覆盖；下表 AC 为关键验收条件，完整覆盖关系由 `QA-008 需求追溯矩阵` 与 spec-lint 登记校验。需求变更需同步更新本文件与对应的测试夹具（`src/test/resources` 为通道契约镜像）。

## 4. 契约与接口

- 无新增远端契约；`ToolAccess.modes` 新增 `deprecated: Boolean` 字段（默认 false，纯 JVM 数据类，向后兼容既有 28 条 `ToolDef` 构造）；
- 前台感知出口：`UsageStatsForegroundSensor`（近窗包名只读，遥测消费），未来消费方统一从该出口取值，不再读无障碍执行能力（原 `IconAutoSwitch` 消费方随 N-ICON-002 场景化下线删除）；
- `verified_action_guard.py` V4 红线纳入 local_gate [9/14] 与 CI（src/main Kotlin + `res/xml` 双扫描）。

## 5. 失败语义与边界

- `UsageStatsManager` 无数据 ≠ 无前台应用，不得据此推断；
- 无障碍服务被关闭不导致崩溃或功能「假可用」；
- `unsupported` 步骤必须显式失败，绝不 `continueOnFailure` 静默吞掉。

## 6. 验收标准

| 编号 | 验收条件 |
|---|---|
| AC-001 | 全仓 `dispatchGesture` 调用点为 0（静态扫描，`verified_action_guard.py` V4）。 |
| AC-002 | `isAccessibilityTool` 保持 `false` 且 `canPerformGestures` 移除。 |
| AC-003 | 关闭无障碍服务后 `N-ICON-001` 不崩溃、权限档位正确降档。 |
| AC-004 | 含代点步骤的蓝图执行返回 `Blocked` 且诊断中心可查。 |
| AC-005 | `spec_lint` / `landmark_check` / `verified_action_guard` 全绿。 |

> 验收方法：纯 JVM 单测（`./gradlew test`）/ CI 门禁脚本 / 真机回归清单（Android 15 与 16 各一台）/ 通道清单校验，按单元性质择一或组合。

## 7. 依赖与风险

**依赖**

- `N-ICON-001` 已落地，迁移不改其纯判定 `IconDisguisePolicy`（后随 N-ICON-002 场景化下线整体删除，判定件历史行为见 N-ICON-001 变更记录 1.2）；
- `N-POL-001`（替代路径，成对交付）。

**风险**

- 部分 OEM 的 `UsageStatsManager` 可用性差异 → 保留「无数据即停摆」的诚实降级，不回退无障碍。

## 8. 变更记录

| 版本 | 日期 | 说明 |
|---|---|---|
| 0.1 | 2026-12-07 | 按《深渊工具 · 新功能 Spec 方案》§5.3 创建并同步登记 v0.12 批次实现事实：代点 / 自动确认已降级（`deprecated` 徽章 + `anyModeUsable` 排除），无障碍收窄为只读快照（`isAccessibilityTool=false` / `canPerformGestures` 移除），前台感知迁移 `UsageStatsForegroundSensor`，`verified_action_guard.py` V4 红线（自测 20 例）接入 local_gate 与 CI。 |
