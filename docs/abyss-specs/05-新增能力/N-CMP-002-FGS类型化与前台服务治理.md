# N-CMP-002 · FGS 类型化与前台服务治理

> 深渊工具 Abyss Tools · 软件规格说明书（新增能力）  
> 状态：**评估已交付（v0.12 M3/M4 衔接）· 实现待 M4（N-CMP-001 targetSdk 升级前置）** ｜ 优先级：**P2** ｜ 里程碑：**M4** ｜ 承载形态：**新增能力** ｜ 基线：**v0.11.55 / versionCode 155** ｜ 编制日期：**2026-12-08**

| 项 | 值 |
| --- | --- |
| 规格编号 | `N-CMP-002` |
| 所属域 | 新增能力 |
| 承载形态 | 新增能力 |
| 当前状态 | 评估已交付（v0.12 M3/M4 衔接）：§8 类型化评估报告覆盖 5 个 FGS（方案退出判据）；FR-001~004 的代码实现待 M4 与 N-CMP-001 targetSdk 升级整组联动（FR-004：未升 target 时保留现状，不提前引入不兼容代码） |
| 优先级 / 里程碑 | P2 / M4 |
| 组织与基线 | abyss-tool 主仓 v0.11.55；Android 14~16 官方 FGS 行为变更文档口径 |
| 标签 | FGS · foregroundServiceType · specialUse · targetSdk 前置 |
| 关联规格 | `N-CMP-001`（targetSdk 升级前置，未完成前不动实现）、`N-UPD-004`（同批兼容性排查）、`N-SCN-001` / `N-VIZ-001`（本轮新增能力均零新增 FGS） |
| 建议落盘路径 | `docs/abyss-specs/05-新增能力/N-CMP-002-FGS类型化与前台服务治理.md` |

## 1. 目标与范围

升 target 前补齐：悬浮球 / 信号覆盖层 specialUse、定位伪装 location 等 FGS 类型声明与权限说明。

## 2. 现状锚点（克隆研究实测）

- `Abyss-Tools/docs/ANDROID_COMPAT.md`
- `app/src/main/AndroidManifest.xml`（v0.11.55）：5 个前台服务（`LocationSpoofService` / `BatteryGuardService` / `SignalOverlayService` / `GuardTriggerService` / `GuardOverlayService`）+ 跨进程守卫 `GuardSentinelService`（`:shield`）+ JobScheduler 自愈 `GuardSentinelJob`，均**未声明 `foregroundServiceType`**（targetSdk 28 不触发 Android 14 强制）。

> 研究口径：2026-11-21 对 `github.com/abyss-tool` 组织下 19 个公开仓库（主仓 / 发布仓 / 插件中心 / 13 归档插件仓 / 3 引擎级插件仓）全量拉取，共 511 个文件；主仓 296 个文件、约 22 个 feature 模块。

## 3. 功能需求

| 编号 | 需求描述（原子、可验证） |
|---|---|
| FR-001 | 四处前台服务（悬浮球 / 定位伪装 / 电量守护 / 信号显示覆盖层）逐一登记 FGS 类型。 |
| FR-002 | specialUse 需提供符合政策的使用说明文案。 |
| FR-003 | 通知渠道、前台服务启动时机与可见性逐项回归。 |
| FR-004 | 未升 target 时保留现有无类型声明，不提前引入不兼容代码。 |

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
| AC-001 | targetSdk 34 变体上四个前台服务均可正常启动且通知可见。 |

> 验收方法：纯 JVM 单测（`./gradlew test`）/ CI 门禁脚本 / 真机回归清单（Android 15 与 16 各一台）/ 通道清单校验，按单元性质择一或组合。

## 7. 依赖与风险

**依赖**

- N-CMP-001

**风险**

- 无新增外部依赖；行为变更需回归既有单测。

## 8. FGS 类型化评估报告（v0.12 M3/M4 衔接交付）

> 口径：Android 14（API 34）起 targetSdk≥34 的应用启动 FGS 必须声明 `foregroundServiceType`；Android 15/16 收紧了启动校验与配额（`InvalidForegroundServiceTypeException` / 后台启动限制）。本报告按**官方 FGS 类型清单**逐服务映射，为 N-CMP-001 升级 target 时提供改造清单；**本轮不改代码**（FR-004：未升 target 时不提前引入不兼容声明）。

| # | 服务（manifest 实测） | 现职责 | 建议 `foregroundServiceType` | 需新增权限 | 启动方式改造 | 风险与合规说明 |
|---|---|---|---|---|---|---|
| 1 | `LocationSpoofService` | mock_location 测试源注入（定位伪装） | `location` | `FOREGROUND_SERVICE_LOCATION`（normal） | `startForeground(id, note, FOREGROUND_SERVICE_TYPE_LOCATION)`；需在「使用期间」语义下启动（Android 14 要求前台或配合`type=location`时机） | 官方类型直接匹配；升级后需同步复审 mock_location 授予链路（Shizuku/Dhizuku）
| 2 | `BatteryGuardService` | 周期重申 dumpsys battery 伪装值 | `specialUse` | `FOREGROUND_SERVICE_SPECIAL_USE`（normal） | `startForeground` + `PROPERTY_SPECIAL_USE_FGS_SUBTYPE` 属性声明子类型（battery-spoof-guard） | Play 审核需在声明表填用途说明；设备维护类工具属官方认可的 specialUse 场景外延，审核风险中
| 3 | `SignalOverlayService` | `TYPE_APPLICATION_OVERLAY` 信号覆盖层 | `specialUse` | `FOREGROUND_SERVICE_SPECIAL_USE` | 同上（subtype=signal-overlay-display）；Android 14 起悬浮窗 + FGS 双重校验：悬浮窗权限缺失时 `SecurityException` → 升级后需先探针后启动 | 覆盖层显示属无官方类型可归的持续可见型，官方建议 specialUse；审核说明需附截图
| 4 | `GuardTriggerService` | 音量键快捷触发 + 前台自保护 | `specialUse` | `FOREGROUND_SERVICE_SPECIAL_USE`（normal） | 同上（subtype=guard-trigger-protection） | 安全自保护工具；注意 Android 16 对「非交互后台启动 FGS」限制 → 触发链路需保前台或走 user-initiation |
| 5 | `GuardOverlayService` | `TYPE_APPLICATION_OVERLAY` 应急拦截面板 | `specialUse` | `FOREGROUND_SERVICE_SPECIAL_USE` | 同上（subtype=guard-overlay-panel） | 同 3；应急面板仅在锁机自救场景拉起，频次低
| 附 | `GuardSentinelService`（`:shield` 跨进程守卫） | 绑定主守护服务并回拉 | `specialUse`（与主守护同批） | 同上 | 升级 target 时与 2/4 同批整组改造（独立进程不豁免类型声明） | 极限自保护链路；若 Play 上架受限，可评估退役该环（守护主体已由 Job + Alarm 承担）
| 附 | `GuardSentinelJob`（JobScheduler） | 周期自愈（非 FGS） | ——（JobService 不需类型） | —— | 无需改造；Android 16 配额下 setPersisted 仍可用 | 配额耗尽时任务延后 → 兜底由 `GuardReviveReceiver`（AlarmManager）与 BOOT 接收器承担 |
| 6 | `DownloaderService`（N-DL-001，v0.11.x 新增） | 下载任务存活（用户发起型：任务活跃才在，全部终态自停） | `dataSync` | `FOREGROUND_SERVICE_DATA_SYNC`（normal） | `startForeground(id, note, FOREGROUND_SERVICE_TYPE_DATA_SYNC)`；仅 UI 前台动作拉起（后台零拉起点） | targetSdk 28 豁免期不声明类型；升 target 时随 5+2 存量服务整组改造（M4 / N-CMP-001 联动） |

**改造前置与顺序建议（M4 批次）：**

1. 前置：`N-CMP-001` 执行域迁移（targetSdk 28 → 34+）整组联动（`SDK_PINS` 整组升级 + 全量 CI + 真机回归）；
2. 同批：Manifest 逐服务声明 `foregroundServiceType` + 权限 + `PROPERTY_SPECIAL_USE_FGS_SUBTYPE`；代码侧 `startForeground` 三参重载同步；
3. 同批：复审 Android 16 行为变更清单（BOOT_COMPLETED FGS 禁止、SYSTEM_ALERT_WINDOW 后台启动收紧、FGS 后台作业配额）对 GuardBootReceiver / 守护链路的影响；
4. 验证：targetSdk 34 变体上 5 服务逐一启动 + 通知可见（AC-001）+ Android 15/16 真机回归；
5. 文档：`docs/ANDROID_COMPAT.md` 增补类型化映射表与 specialUse 声明文案模板。

**本轮（M3）兼容性排查结论：**

- 本轮新增能力（N-SCN-001 / N-VIZ-001）**零新增 FGS、零 BOOT 注册**（遥测走 WorkManager 用户开启后 enqueue，冷启动零作业）——不扩大本评估的改造面；
- 存量 5+2 服务的类型化改造统一押后到 M4 与 N-CMP-001 联动，避免「半套声明」在 targetSdk 28 下无收益反增审核暴露面。

## 9. 变更记录

| 版本 | 日期 | 说明 |
|---|---|---|
| 0.1 | 2026-11-21 | 基于 abyss-tool 组织 19 仓库克隆研究创建；对齐 v0.9.5 基线。 |
| 0.3 | 2026-12-08 | N-DL-001 落库：迁移清单追加 `DownloaderService`（第 6 行，用户发起型下载 FGS，建议 `dataSync`）；本轮 targetSdk 28 豁免期不声明类型，改造面维持「升 target 时整组联动」裁定。 |
| 0.2 | 2026-12-08 | v0.12 M3/M4 衔接：新增 §8 FGS 类型化评估报告（5 服务 + 2 附注逐项映射 / 权限 / 改造步骤 / 风险），满足方案 M3/M4 衔接退出判据（「5 个 FGS 有类型化改造方案，不要求本轮升 targetSdk」）；状态更新为「评估已交付 · 实现待 M4」。 |

