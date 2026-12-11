# N-VIZ-001 · 设备健康时间线与本地遥测

> 深渊工具 Abyss Tools · 软件规格说明书（新增能力）  
> 状态：**已实现（v0.12 M3）** ｜ 优先级：**P1** ｜ 里程碑：**M3** ｜ 承载形态：**BUILT_IN** ｜ 基线：**v0.11.55 / versionCode 155** ｜ 编制日期：**2026-12-08**

| 项 | 值 |
| --- | --- |
| 规格编号 | `N-VIZ-001` |
| 所属域 | 新增能力 |
| 承载形态 | BUILT_IN（落位 `:feature:battery`（模块数 37 已超方案上限 34，不新建模块）+ 独立工具页 `TelemetryScreen` + `ToolCatalog.ID_TELEMETRY` 路由） |
| 当前状态 | 已实现（v0.12 M3）：DC-018 契约 + JSONL 时序库（坏行跳过 + 7 天滚动清理）+ WorkManager 周期采样（默认关，androidx.work 2.12.0）+ 聚合内核（纯 Kotlin）+ Compose 自绘趋势 + 三态真实界面 + 脱敏导出已落地 |
| 优先级 / 里程碑 | P1 / M3 |
| 标签 | 本地遥测 · 时间线 · 数据可视化 · 隐私最小化 |
| 关联规格 | `FEAT-017`（流量审计 netstats，`dumpsys netstats` 采集口径同源）、`N-BAT-001`（电池与性能，宿主模块）、`N-ENG-005`（崩溃与性能可观测性，边界已划清）、`DC-018`（abyss-telemetry-v1，已落盘）、`SEC-009`（隐私与数据最小化） |
| 建议落盘路径 | `docs/abyss-specs/05-新增能力/N-VIZ-001-设备健康时间线与本地遥测.md` |

---

## 1. 目标与范围

把散落在 `N-BAT-001`（耗电排行 / 内存）、`FEAT-017`（`dumpsys netstats`）、`DiagnosticsLog`（诊断中心）里的一次性读数，收敛成**纯本地、可回溯、可导出**的时间线；对标幻.实验室数据可视化与游龙工具性能控温展示。

范围外：崩溃 / 性能埋点上报归 `N-ENG-005`，本规格只做**用户可见的设备健康**，两者共用 `DiagnosticsLog` 但不合并；数据一律不出端。

## 2. 现状锚点

- `feature/battery/`、`feature/netaudit/`；
- `core/common/diagnostics/DiagnosticsLog.kt`、`DiagnosticBundle.kt`、`DiagnosticExporter.kt`；
- `core/update/UpdateTracer.kt`；
- `docs/ARCHITECTURE.md` v0.9.0「引力场」纯数学对象（`GravityBatteryMath` 等零 Android 依赖可单测）。

> 研究口径：本规格基于 abyss-tool 组织仓库克隆研究（v0.11.39 / versionCode 113 快照）与《深渊工具 · 新功能 Spec 方案》§5.5；对标对象为闭源系统工具的功能级对标，不引用其内部实现说法。

## 3. 功能需求

| 编号 | 需求描述（原子、可验证） |
|---|---|
| FR-001 | 本地时序库（建议 `filesDir/telemetry/`，纯 JVM 数据模型 + JSONL 追加写），采样项：电量 / 充电态 / 温度 / 内存 / 存储 / 按应用流量 / 前台应用类别。 |
| FR-002 | 采集走 WorkManager 周期任务，遵守 Android 16 配额；**不新建 FGS、不注册 BOOT_COMPLETED 自启**；采样失败写 `getStopReason()`。 |
| FR-003 | 时间线 UI：24h / 7d 两档，趋势图用 Compose 自绘（沿用 `GravityBatteryMath` 同款纯 Kotlin 计算对象，零 Android 依赖可单测）。 |
| FR-004 | 全部数据**不出端**；导出需用户显式操作，导出包不含设备标识符与账号，走 `DiagnosticExporter` 既有口径。 |
| FR-005 | 提供「清理本设备遥测」入口，删除后不可恢复并二次确认；遥测默认保留 7 天，超期自动滚动清理。 |
| FR-006 | 远端数据一律 `UiState` 三态：空数据 / 读取中 / 错误各有真实界面，禁止展示占位假数据。 |

> 纪律：每条 FR 必须至少被一条 AC 或一个自动化用例覆盖；下表 AC 为关键验收条件，完整覆盖关系由 `QA-008 需求追溯矩阵` 与 spec-lint 登记校验。需求变更需同步更新本文件与对应的测试夹具（`src/test/resources` 为通道契约镜像）。

## 4. 契约与接口

契约草案（`DC-018 abyss-telemetry-v1`，随实现落盘并登记）：`{schema, sampledAt, battery{pct,charging,tempDeciC}, memory{availMb,totalMb}, storage{...}, netByApp[{pkg,rxBytes,txBytes}]}`；样本文件 `telemetry-YYYYMMDD.jsonl`，单行一 JSON，坏行跳过并记诊断，不整文件丢弃。

接口边界沿用：本地 JSONL 不新增网络出口（不进 `FetchHostPolicy`）；聚合 / 滚动清理 / 导出脱敏为纯 JVM 可单测对象；`UiState` 三态统一出口。

## 5. 失败语义与边界

- 温度 / 内存节点不可读 → 该字段 `null` 且 UI 显示「不可用」，不得填 0；
- 磁盘写满 → 停止采样并 `UiState.Error`；
- 导出失败不删除本地数据；
- 坏 JSON 行跳过并记诊断，不影响其他记录渲染。

## 6. 验收标准

| 编号 | 验收条件 |
|---|---|
| AC-001 | 纯 JVM 单测覆盖时间线聚合（跨午夜、缺样本、乱序）。 |
| AC-002 | 全链路零网络调用（静态断言 `HttpTransport` 未被引用）。 |
| AC-003 | Android 16 配额耗尽后不产生重试风暴。 |
| AC-004 | 7 天滚动清理后目录内无过期文件。 |
| AC-005 | 导出包经 `DiagnosticBundleTest` 同款校验不含敏感字段。 |

> 验收方法：纯 JVM 单测（`./gradlew test`）/ CI 门禁脚本 / 真机回归清单（Android 15 与 16 各一台）/ 通道清单校验，按单元性质择一或组合。

## 7. 依赖与风险

**依赖**

- `N-BAT-001`、`FEAT-017`、`DiagnosticsLog` / `DiagnosticExporter` 既有口径。

**风险**

- 与 `N-ENG-005`（崩溃与性能可观测性）边界漂移 → 本规格钉死「用户可见的设备健康」范围，不做崩溃 / 性能埋点上报。

## 8. 变更记录

| 版本 | 日期 | 说明 |
|---|---|---|
| 0.1 | 2026-12-07 | 按《深渊工具 · 新功能 Spec 方案》§5.5 创建（规划态）。 |
| 0.2 | 2026-12-08 | v0.12 M3 落地：状态转「已实现」——落位 `:feature:battery`（不新建模块，独立工具页 + ToolCatalog 路由）；`TelemetryModels.kt`（DC-018 契约 + JSONL 时序库 + 滚动清理 + 脱敏导出）/ `TelemetryTimelineMath.kt`（纯 Kotlin 聚合内核）/ `TelemetryWorker.kt`（WorkManager 2.12.0 官方口径：唯一周期任务 + KEEP 幂等 + 30min 区间，默认关）/ `TelemetryScreen.kt`（三态真实界面 + Canvas 自绘趋势 + 7 天清理二次确认 + SAF 导出）/ app 壳 `DeviceTelemetrySampler` 装配（BatteryManager / MemoryInfo / StatFs / UsageStats / netstats 全降级口径）/ 12 例单测 + 夹具镜像已交付；AC-001/004/005 单测覆盖，AC-002 双重保证（模块依赖图 + `policy_contract_test.py` 静态断言），AC-003 由 WorkManager 默认退避策略承担（无自造重试）。 |
