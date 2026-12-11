# N-EXP-002 · 统一会话日志与撤销中心

> 深渊工具 Abyss Tools · 软件规格说明书（新增能力）  
> 状态：**实现中（v0.12 · M2 首批：内核 + 全局入账 + 会话分区 + 撤销中心已落地）** ｜ 优先级：**P1** ｜ 里程碑：**M2** ｜ 承载形态：**新增能力** ｜ 基线：**v0.9.5 / versionCode 28** ｜ 编制日期：**2026-11-21**

| 项 | 值 |
| --- | --- |
| 规格编号 | `N-EXP-002` |
| 所属域 | 新增能力 |
| 承载形态 | 新增能力 |
| 当前状态 | 实现中（v0.12 · M2 首批：内核 + 全局入账 + 会话分区 + 撤销中心已落地；旧会话日志迁移合并与本地加密存储尚未完成，逐步收敛） |
| 优先级 / 里程碑 | P1 / M2 |
| 组织与基线 | abyss-tool 组织 19 仓库克隆研究；v0.9.5 / versionCode 28 |
| 标签 | 会话日志 · 撤销 |

## 1. 目标与范围

把分散在 SysPower / ShizukuKit / AppMgr / 隐私面板的会话日志统一为一份可查询、可撤销的动作账本。

## 2. 现状锚点

M2 首批已落地（v0.12 主仓实测）：

- `core/shell/.../SessionLog.kt`：`SessionEvent` / `SessionOutcome` / `SessionActor` + 手写 JSONL 编解码（坏行跳过）+ 只增不改 + `purge` 留痕 + `declare` 富元数据一次性消费；全局挂点 `SessionLogHub`、全局撤销注册表 `RollbackRegistry`、撤销中心 `UndoCenter`（撤销再走 verify 读回断言，引用过期 / 不可撤销 / 事件缺失均拒绝并给人话）同文件落位；
- `ActionRunner` 终态经 `SessionLogHub` 自动入账（FR-002 全局达成）；`ServiceRegistry` 装配 `filesDir/session/session-log.jsonl` 并桥接 `PluginBroker` 审计（`AuditEvent`）；
- `feature:settings` 新增「会话」分区：倒序事件流 + 终态徽章 + 逐条撤销 + 清空双确认；
- 13 例 `SessionLogTest`；AC-001 五类高危以单测覆盖（`pm grant` / `pm revoke` / `appops set` / `appops 复位` / 撤销链读回，见 `PolicyTemplateTest` 与 `SessionLogTest`）。

尚未完成（逐步收敛，不虚标）：

- 伪装四件套以外的旧会话日志（syspower 内存 `SessionJournal` / appmgr / sandbox）迁移合并；
- 本地加密存储（`N-EXP-005` 口径，当前进程内 + 文件权限最小化）。

> 历史锚点：初版基于 abyss-tool 组织 19 仓库克隆研究创建（SysControlScreen / ShizukuKitScreen 分散会话日志），对齐 v0.9.5 基线。

## 3. 功能需求

| 编号 | 需求描述（原子、可验证） |
|---|---|
| FR-001 | 动作记录含时间、来源模块、目标包名、命令模板 id（不存自由文本原命令）、结果。 |
| FR-002 | 可逆动作提供统一撤销入口，不可逆动作明确标注。 |
| FR-003 | 日志容量上限与轮转策略统一，导出前脱敏。 |
| FR-004 | 各模块不得再各自维护互不相通的历史实现。 |

> 纪律：每条 FR 必须至少被一条 AC 或一个自动化用例覆盖；下表 AC 为关键验收条件，完整覆盖关系由 `QA-008 需求追溯矩阵` 与 spec-lint 登记校验。需求变更需同步更新本文件与对应的测试夹具（`src/test/resources` 为通道契约镜像）。

## 4. 契约与接口

本单元为规划新增，具体接口在实现评审时定稿；与既有系统的边界必须沿用：

- `PluginContract.HOST_API_VERSION = 1`（只增不减）与 `PluginManifest` schema。
- `AbyssChannels` 渠道常量 + `ChannelPolicy` / `FetchHostPolicy` 运行时白名单。
- `SemVer` 版本比较、`UiState` 三态、`Result.toUiState()` 统一出口。
- 资产一律 SHA-256 校验 + 备份 → 应用 → 失败回滚（`abyss-patch-v1` 纪律）。
- 纯 JVM 可测边界：指令编排 / 解析 / 排程数学 / 防护逻辑零 Android 依赖。

## 5. 失败语义与边界

- 坏数据 / 非法版本 / 路径穿越 / 签名不符一律 fail-closed 拒绝并给人话错误，不猜测、不静默降级。
- 远端数据统一走 `UiState`（Loading / Error / Data），加载中禁止展示假数据。

## 6. 验收标准

| 编号 | 验收条件 |
|---|---|
| AC-001 | 在 AppMgr 冻结应用后可从统一日志中心一键解冻。 |

> 验收方法：纯 JVM 单测（`./gradlew test`）/ CI 门禁脚本 / 真机回归清单（Android 15 与 16 各一台）/ 通道清单校验，按单元性质择一或组合。

## 7. 依赖与风险

**依赖**

- FEAT-006
- FEAT-019

**风险**

- 无新增外部依赖；行为变更需回归既有单测。

## 8. 变更记录

| 版本 | 日期 | 说明 |
|---|---|---|
| 0.1 | 2026-11-21 | 基于 abyss-tool 组织 19 仓库克隆研究创建；对齐 v0.9.5 基线。 |
| 0.2 | 2026-12-07 | 状态更新：实现中（v0.12 · M2 首批）——SessionLog / SessionLogHub / RollbackRegistry / UndoCenter 内核、ActionRunner 终态全局入账、设置页「会话」分区、13 例 SessionLogTest 已落地；AC-001 五类高危以单测覆盖；旧会话日志迁移合并与本地加密存储登记为收敛项。 |

