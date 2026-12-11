# N-SCN-001 · 场景化性能引擎与配置档（FEAT-045）

> 深渊工具 Abyss Tools · 软件规格说明书（新增能力）  
> 状态：**已实现（v0.12 M3）** ｜ 优先级：**P1** ｜ 里程碑：**M3** ｜ 承载形态：**BUILT_IN** ｜ 基线：**v0.11.55 / versionCode 155** ｜ 编制日期：**2026-12-08**

| 项 | 值 |
| --- | --- |
| 规格编号 | `N-SCN-001` |
| 所属域 | 新增能力 |
| 承载形态 | BUILT_IN（落位 `:feature:syspower`（模块数 37 已超方案上限 34，沿用 M2 先例不新建模块）+ 独立工具页 `ScenarioScreen` + `ToolCatalog.ID_SCENARIO_ENGINE` 路由） |
| 当前状态 | 已实现（v0.12 M3）：DC-017 契约 + 内置三档 + 纯函数差异预览（零 gateway）+ 逐字段 VerifiedAction 读回断言 + ProfileOnly 显式标注 + 温控只读 + 档位导入导出（摘要自校验）已落地；触发器自动套用接线待 N-BP-002 |
| 优先级 / 里程碑 | P1 / M3 |
| 标签 | 场景化 · 配置档 · 差异预览 · 温控可视化 |
| 关联规格 | `FEAT-045`（功能域对应编号）、`FEAT-019`（性能页签载体，命令层共用 `SysControlCommands` 单一事实源）、`N-BP-002`（触发器总线，待接线）、`SHL-009`（VerifiedAction 生效态断言）、`N-SCR-001`（导出摘要通道同构）、`DC-017`（abyss-scenario-v1，已落盘） |
| 建议落盘路径 | `docs/abyss-specs/05-新增能力/N-SCN-001-场景化性能引擎与配置档.md` |

---

## 1. 目标与范围

把 `FEAT-019` 系统控制中心「性能页签」的零散开关升级为**多套配置档 + 分层参数面板 + 改前本地预览 + 温控可视化 + 场景自动套用**；对标游龙工具交互范式与幻.实验室场景模式。

范围外：**不修改第三方游戏 / 应用的运行参数**，不做超频承诺。

## 2. 现状锚点

- `feature/syspower/`（v0.11.0 性能页签：刷新率 / `device_config` 缓存进程 / 性能预设）；
- `core/shell/ShizukuCommands.kt`、`core/shell/VerifiedAction.kt`；
- `core/common/.../ToolCatalog.kt`、`feature/battery/`、`docs/ARCHITECTURE.md`。

> 研究口径：本规格基于 abyss-tool 组织仓库克隆研究（v0.11.39 / versionCode 113 快照）与《深渊工具 · 新功能 Spec 方案》§5.4；对标对象为闭源系统工具的功能级对标，不引用其内部实现说法。

## 3. 功能需求

| 编号 | 需求描述（原子、可验证） |
|---|---|
| FR-001 | `abyss-scenario-v1` 配置档：至少 3 套内置（日常 / 平衡 / 省电）+ 用户自定义；档位字段分层为 `display` / `scheduler` / `overlay` 三组，互不干扰。 |
| FR-002 | 修改前「本地预览」只渲染差异与 `EffectScope`（谁看得见 / 何时失效 / 是否需守护），**不实际下发**。 |
| FR-003 | 应用时逐字段封装 `VerifiedAction`，读回值不一致 → `Reverted`；`ProfileOnly`（仅生成档案无消费方）必须显式标出，不得显示为成功。 |
| FR-004 | 温控可视化只读系统温度节点与 `BatteryManager`，不可读时显示「不可用」而非 0 或假数据（`UiState.Error`）。 |
| FR-005 | 场景自动套用复用 `N-BP-002` 触发器（前台应用类别 / 充电状态 / 电量阈值），**默认关闭**，开启需二次确认。 |
| FR-006 | 每个档位可导出 / 导入，走 `N-SCR-001` 签名与摘要通道；禁止档位携带可执行脚本。 |
| FR-007 | 所有下发经 `requireSafeToken` / `shellQuote`；不新增 FGS；连续核验走 Android 16 配额友好的 WorkManager。 |

> 纪律：每条 FR 必须至少被一条 AC 或一个自动化用例覆盖；下表 AC 为关键验收条件，完整覆盖关系由 `QA-008 需求追溯矩阵` 与 spec-lint 登记校验。需求变更需同步更新本文件与对应的测试夹具（`src/test/resources` 为通道契约镜像）。

## 4. 契约与接口

契约草案（`DC-017 abyss-scenario-v1`，随实现落盘并登记）：

```json
{
  "schema": "abyss-scenario-v1",
  "id": "balanced",
  "version": "1.0.0",
  "display": { "refreshRate": "auto", "dpi": null },
  "scheduler": { "deviceConfigCache": "default" },
  "overlay": { "enabled": false },
  "triggers": [],
  "effectScope": { "invalidatedBy": ["REBOOT", "ROM_REWRITE", "REAUTHORIZE"], "needsGuard": false }
}
```

接口边界沿用：`AbyssChannels` 渠道常量 + `ChannelPolicy` 白名单、`SemVer` 版本比较、`UiState` 三态、SHA-256 资产校验 + 备份 → 应用 → 失败回滚；纯 JVM 决策内核（档位规划 / 差异计算 / 字段能力探测）零 Android 依赖可单测。

## 5. 失败语义与边界

- OEM 不支持某字段 → 该项 `Blocked` 且其余项独立判定，不整档回滚也不整档假成功；
- 温度节点不可读 → 明确 `Error`；
- `needsGuard=true` 的档位必须提示「需要前台守护，当前系统版本可能不保活」，不得静默常驻 FGS。

## 6. 验收标准

| 编号 | 验收条件 |
|---|---|
| AC-001 | 预览态零 `gateway.exec` 调用。 |
| AC-002 | 三个内置档位各字段读回断言覆盖率 100%。 |
| AC-003 | 模拟 ROM 回写后 UI 显示失效而非「已生效」。 |
| AC-004 | 档位导入导出往返字节一致（除 `generatedAt`）。 |
| AC-005 | 默认关闭自动套用，冷启动不产生任何后台作业。 |

> 验收方法：纯 JVM 单测（`./gradlew test`）/ CI 门禁脚本 / 真机回归清单（Android 15 与 16 各一台）/ 通道清单校验，按单元性质择一或组合。

## 7. 依赖与风险

**依赖**

- `FEAT-019`（性能页签载体）、`N-BP-002`（场景自动套用触发）、`SHL-009`。

**风险**

- 「性能预设」在不同 ROM 上语义漂移 → 每个字段必须自带能力探测与 `honestLabel`。

## 8. 变更记录

| 版本 | 日期 | 说明 |
|---|---|---|
| 0.1 | 2026-12-07 | 按《深渊工具 · 新功能 Spec 方案》§5.4 创建（规划态）；编号沿用 `N-SCN-001`，功能域对应编号 `FEAT-045` 于标题括注与关联规格行登记。 |
| 0.2 | 2026-12-08 | v0.12 M3 落地：状态转「已实现」——落位 `:feature:syspower`（模块数 37 超方案上限 34，不新建模块，独立工具页 + ToolCatalog 路由满足 DoD）；`ScenarioProfile.kt`（DC-017 契约 + 校验矩阵 + 预览规划器 + 逐字段 VerifiedAction 引擎 + 导出信封 + 存储原子写）/ `ScenarioScreen.kt`（温控只读 + 差异预览 + 四态徽章 + 自动套用默认关 + SAF 导入导出）/ 15 例单测 + 夹具镜像已交付；AC-001/002/003/004/005 全覆盖；FR-005 触发器接线待 N-BP-002（schema 已登记，开关默认关 + 二次确认）。 |
