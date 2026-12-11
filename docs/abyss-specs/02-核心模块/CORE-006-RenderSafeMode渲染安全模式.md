# CORE-006 · RenderSafeMode 渲染安全模式

> 深渊工具 Abyss Tools · 软件规格说明书（核心）  
> 状态：**基线已实现** ｜ 优先级：**P1** ｜ 里程碑：**M0** ｜ 承载形态：**纯 JVM** ｜ 基线：**v0.9.5 / versionCode 28** ｜ 编制日期：**2026-11-21**

| 项 | 值 |
| --- | --- |
| 规格编号 | `CORE-006` |
| 所属域 | 核心 |
| 承载形态 | 纯 JVM |
| 当前状态 | 基线已实现 |
| 优先级 / 里程碑 | P1 / M0 |
| 组织与基线 | abyss-tool 组织 19 仓库克隆研究；v0.9.5 / versionCode 28 |
| 标签 | 降级 · 稳定性 |

## 1. 目标与范围

OEM RenderEffect / AGSL 差异导致渲染异常时进入安全模式，效果级 runCatching 单项降级，进程存活优先。

## 2. 现状锚点（克隆研究实测）

- `Abyss-Tools/core/common/src/main/kotlin/com/abyss/tools/core/common/RenderSafeMode.kt`
- `Abyss-Tools/core/common/src/test/kotlin/com/abyss/tools/core/common/RenderSafeModeTest.kt`

> 研究口径：2026-11-21 对 `github.com/abyss-tool` 组织下 19 个公开仓库（主仓 / 发布仓 / 插件中心 / 13 归档插件仓 / 3 引擎级插件仓）全量拉取，共 511 个文件；主仓 296 个文件、约 22 个 feature 模块。

## 3. 功能需求

| 编号 | 需求描述（原子、可验证） |
|---|---|
| FR-001 | 效果失败只降级该效果，不整体禁用玻璃系统（除非连续失败达阈值）。 |
| FR-002 | 安全模式状态持久化，重启后保持，用户可在设置页手动解除。 |
| FR-003 | 进入/退出安全模式必须给 UI 人话提示。 |
| FR-004 | 禁止以 try/catch 吞掉崩溃而不记录原因。 |

> 纪律：每条 FR 必须至少被一条 AC 或一个自动化用例覆盖；下表 AC 为关键验收条件，完整覆盖关系由 `QA-008 需求追溯矩阵` 与 spec-lint 登记校验。需求变更需同步更新本文件与对应的测试夹具（`src/test/resources` 为通道契约镜像）。

## 4. 契约与接口

沿用宿主既有契约（`PluginContract.HOST_API_VERSION = 1`、`SemVer`、`UiState` 三态），本单元不新增跨模块接口。

## 5. 失败语义与边界

- 坏数据 / 非法版本 / 路径穿越 / 签名不符一律 fail-closed 拒绝并给人话错误，不猜测、不静默降级。
- 远端数据统一走 `UiState`（Loading / Error / Data），加载中禁止展示假数据。

## 6. 验收标准

| 编号 | 验收条件 |
|---|---|
| AC-001 | RenderSafeModeTest 覆盖阈值触发、持久化与手动解除。 |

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
| 0.2 | 2026-12-09 | v0.11.81 恢复跨会话断路器接线：v0.9.6 曾以「单会话 runCatching 降级」为由切断 MainActivity 接线（`glassEnabled` 硬编码 true，onColdStart/markStable/markCleanExit 零调用方，本规格与 SPEC-INDEX 未同步 —— 窗口期 v0.9.6~v0.11.80 期间跨会话闪退循环无止血防线）。恢复内容：进程门闩区分冷启动/温重建；`Decision.glassMode` 三档映射（FROSTED→glassEnabled=false / NO_LENS→lensEnabled=false / FULL→全开）；engage 人话 Toast（FR-003 补齐）；诊断页「重置渲染安全模式」入口（FR-002 手动解除补齐，此前设置页入口随接线一起消失）。单会话内 runCatching 单项降级保持不变，两者互补。 |
| 0.3 | 2026-12-10 | **降级可见性收口（用户实测反馈：FROSTED 档下玻璃调校页滑杆全部"无效"，用户不知道是被断路器冻结）**：`SettingsScreen` 玻璃强度卡顶部新增 `GlassSafeModeBanner` —— NO_LENS 档提示"折射/色散调校暂不生效，正常使用后自动恢复"，FROSTED 档提示"玻璃效果整体降级，本页调校暂不生效，正常使用一段时间自动恢复或到 设置→诊断 立即重置"。只读启动档位快照（`currentDecision`，不重复计数）；读取失败 fail-open（横幅不显示，不阻设置页可用）；纯展示无 onClick（pr_guard R1 合规）、取色全走 colorScheme 语义角色（ui_contrast_lint 合规）。 |

