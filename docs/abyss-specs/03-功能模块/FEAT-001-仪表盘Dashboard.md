# FEAT-001 · 仪表盘 Dashboard

> 深渊工具 Abyss Tools · 软件规格说明书（功能）  
> 状态：**基线已实现** ｜ 优先级：**P1** ｜ 里程碑：**M0** ｜ 承载形态：**主壳内置** ｜ 基线：**v0.9.5 / versionCode 28** ｜ 编制日期：**2026-11-21**

| 项 | 值 |
| --- | --- |
| 规格编号 | `FEAT-001` |
| 所属域 | 功能 |
| 承载形态 | 主壳内置 |
| 当前状态 | 基线已实现 + v0.10.2 修订 |
| 优先级 / 里程碑 | P1 / M0 |
| 组织与基线 | abyss-tool 组织 19 仓库克隆研究；v0.9.5 / versionCode 28 |
| 标签 | Dashboard · 更新入口 |

## 1. 目标与范围

四 tab 首页（v0.9.13 FEAT-034 起，插件为独立 tab）：状态总览 + 补丁更新卡（液态玻璃）+ 内置/插件工具统计；仪表盘插件入口 `selectTab(2)` 直达顶层插件 tab（不再 push 二级同名页）。

## 2. 现状锚点（克隆研究实测）

- `Abyss-Tools/feature/dashboard/src/main/kotlin/com/abyss/tools/feature/dashboard/DashboardScreen.kt`

> 研究口径：2026-11-21 对 `github.com/abyss-tool` 组织下 19 个公开仓库（主仓 / 发布仓 / 插件中心 / 13 归档插件仓 / 3 引擎级插件仓）全量拉取，共 511 个文件；主仓 296 个文件、约 22 个 feature 模块。

## 3. 功能需求

> **N-UI-003 标注（2026-12-09）**：统计卡（FR-001 的仪表盘消费点）、插件生态入口与框架路线图已下线（首屏四段式：标题 / 权限管理 / 版本更新 / 快捷工具）；`ToolCatalog.builtInCount` 等数据能力保留（他处可用），插件入口统一底部「插件」tab，仪表盘不再发起 `fetchIndex()` 首页网络请求。

| 编号 | 需求描述（原子、可验证） |
|---|---|
| FR-001 | 展示 ToolCatalog.pluginDrivenCount 与 builtInCount 统计。 |
| FR-002 | 补丁更新卡直连 UpdateChecker / UpdateManager，展示 UpToDate / Available / Failed 三态。 |
| FR-003 | Shizuku 不可用状态需在仪表盘显著位置提示并给出引导。 |
| FR-004 | 远端状态一律 UiState 三态，加载中不展示假数据。 |

> 纪律：每条 FR 必须至少被一条 AC 或一个自动化用例覆盖；下表 AC 为关键验收条件，完整覆盖关系由 `QA-008 需求追溯矩阵` 与 spec-lint 登记校验。需求变更需同步更新本文件与对应的测试夹具（`src/test/resources` 为通道契约镜像）。

## 4. 契约与接口

沿用宿主既有契约（`PluginContract.HOST_API_VERSION = 1`、`SemVer`、`UiState` 三态），本单元不新增跨模块接口。

## 5. 失败语义与边界

- 坏数据 / 非法版本 / 路径穿越 / 签名不符一律 fail-closed 拒绝并给人话错误，不猜测、不静默降级。
- 远端数据统一走 `UiState`（Loading / Error / Data），加载中禁止展示假数据。

## 6. 验收标准

| 编号 | 验收条件 |
|---|---|
| AC-001 | 无网络时更新卡展示 Error + 重试，不显示「已是最新」。 |

> 验收方法：纯 JVM 单测（`./gradlew test`）/ CI 门禁脚本 / 真机回归清单（Android 15 与 16 各一台）/ 通道清单校验，按单元性质择一或组合。

## 7. 依赖与风险

**依赖**

- `core:common`（SemVer / UiState / 渠道常量）

**风险**

- 无新增外部依赖；行为变更需回归既有单测。

## 8. 变更记录

| 版本 | 日期 | 说明 |
|---|---|---|
| 0.1 | 2026-11-21 | 基于 abyss-tool 组织 19 仓库克隆研究创建；对齐 v0.9.5 基线。 |
| 0.2 | 2026-11-28 | v0.10.2 修订：状态行由两枚 8dp 圆点升级为档位徽章 + 小问号 + 五枚可交互能力片 + 环境提示（详见 `FEAT-038`）；快捷工具改走 `QUICK_TOOL_IDS` 单一数据源与 `GatedToolCard`（`FEAT-039`）；旧 `shizukuUi` / `installPermGranted` 参数保留默认值。 |

