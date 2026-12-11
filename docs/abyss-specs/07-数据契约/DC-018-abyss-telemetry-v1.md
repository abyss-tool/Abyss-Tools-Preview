# DC-018 · 本地遥测样本契约（abyss-telemetry-v1）

> 深渊工具 Abyss Tools · 软件规格说明书（数据契约）  
> 状态：**已实现（v0.12 M3）** ｜ 优先级：**P1** ｜ 里程碑：**M3** ｜ 承载形态：**本地时序数据契约（新增）** ｜ 基线：**v0.11.55 / versionCode 155** ｜ 编制日期：**2026-12-08**

| 项 | 值 |
| --- | --- |
| 规格编号 | `DC-018` |
| 所属域 | 数据契约 |
| 承载形态 | 本地时序数据契约（新增） |
| 当前状态 | 已实现（v0.12 M3）：`abyss-telemetry-v1` 字段表 + JSONL 编解码 + 滚动清理已随 `N-VIZ-001` 落地（`TelemetryModels` / `TelemetryStore` / `TelemetryTimelineMath` 同源）；导出载荷 `abyss-telemetry-export-v1`（脱敏）+ 夹具镜像 `feature/battery/src/test/resources/telemetry/telemetry-samples.jsonl` + 12 例单测 + `policy_contract_test.py` 镜像校验 |
| 优先级 / 里程碑 | P1 / M3 |
| 标签 | 数据契约 · JSONL · 本地遥测 · 零网络 · 隐私最小化 |
| 关联规格 | `N-VIZ-001`（能力规格与消费方）、`DC-016` / `DC-017`（同批校验同构先例）、`SEC-009`（隐私与数据最小化）、`DC-010`（夹具即通道契约镜像） |
| 建议落盘路径 | `docs/abyss-specs/07-数据契约/DC-018-abyss-telemetry-v1.md` |

---

## 1. 目标与范围

定义 `abyss-telemetry-v1` 设备健康样本的字段全表、存储形态与清理规则：把散落的一次性读数收敛成纯本地、可回溯、可导出的时间线（`filesDir/telemetry/`，JSONL 追加写，零网络出口）。

范围外：采样调度 / UI 三态 / 导出交互见 `N-VIZ-001`；崩溃与性能埋点归 `N-ENG-005`（不合并）。

## 2. 现状锚点

- `feature/battery/src/main/kotlin/.../TelemetryModels.kt`：`TelemetrySample` / `TelemetryBattery` / `TelemetryMemory` / `TelemetryStorage` / `TelemetryNetEntry` 模型 + `TelemetryParsers`（kotlinx-serialization 严格解析，坏行跳过）+ `TelemetryStore`（JSONL 追加 + 7 天滚动清理 + 全清）+ `TelemetryExport`（脱敏导出载荷）；
- `TelemetryTimelineMath.kt`：聚合内核（24h / 7d 窗口、缺样本 null 桶、字段降级不计入）；
- 夹具镜像：`feature/battery/src/test/resources/telemetry/telemetry-samples.jsonl`（`DC-010` 纪律，含 1 条坏行），由 `tools/policy_contract_test.py`（local_gate [14/15]）与 12 例 `TelemetryTest` 双侧校验。

## 3. 功能需求

| 编号 | 需求描述（原子、可验证） |
|---|---|
| FR-001 | 样本字段全表：`schema`（必须等于 `abyss-telemetry-v1`，否则按坏行跳过）/ `sampledAt`（epoch ms）/ `battery{pct,charging,tempDeciC}` / `memory{availMb,totalMb}` / `storage{availBytes,totalBytes}` / `netByApp[]{pkg,rxBytes,txBytes}` / `foregroundCategory`；**不可读字段一律 null，绝不填 0**。 |
| FR-002 | 存储形态：`filesDir/telemetry/telemetry-YYYYMMDD.jsonl`（本地时区日切分），单行一 JSON（kotlinx-serialization 紧凑编码）；追加写；坏行解码失败 → 跳过并计数（`badLines`），不整文件丢弃。 |
| FR-003 | 区间读取：`loadRange(fromMs, toMs)` 返回窗口内样本并按 `sampledAt` 排序（乱序入档防御）；区间外样本不进结果。 |
| FR-004 | 滚动清理：默认保留 7 天（`RETENTION_DAYS`），每次写入后自动执行（AC-004：清理后目录内无过期文件）；`clearAll` 全清（删除后不可恢复，UI 二次确认把关）。 |
| FR-005 | 写失败语义：磁盘写满 → `append` 返回 failure + `lastWriteError` 置值（Worker 停止周期采样，UI Error 态）。 |
| FR-006 | 导出载荷 `abyss-telemetry-export-v1`：`{schema, generatedAtMs, retentionDays, sampleCount, samples[]}`；**不含设备标识符 / 账号 / 安装 ID**（`TelemetryExport.FORBIDDEN_KEYS` 断言口径）。 |
| FR-007 | 零网络边界：本契约全部实现不引用 `HttpTransport` / okhttp（`feature:battery` 模块依赖图结构性保证 + `policy_contract_test.py` 静态断言）。 |
| FR-008 | 夹具镜像纪律：`telemetry/telemetry-samples.jsonl` 为通道契约镜像（`DC-010`，含 1 条坏行验证跳过口径），由 `tools/policy_contract_test.py` 与 `TelemetryTest`（12 例）双侧校验，契约变更需同步更新夹具。 |

> 纪律：每条 FR 必须至少被一条 AC 或一个自动化用例覆盖；下表 AC 为关键验收条件，完整覆盖关系由 `QA-008 需求追溯矩阵` 与 spec-lint 登记校验。需求变更需同步更新本文件与对应的测试夹具（`src/test/resources` 为通道契约镜像）。

## 4. 契约与接口

```json
{
  "schema": "abyss-telemetry-v1",
  "sampledAt": 1796421600000,
  "battery": { "pct": 88, "charging": false, "tempDeciC": 310 },
  "memory": { "availMb": 2048, "totalMb": 8192 },
  "storage": { "availBytes": 107374182400, "totalBytes": 256045267968 },
  "netByApp": [{ "pkg": "com.example.chat", "rxBytes": 1048576, "txBytes": 524288 }],
  "foregroundCategory": "social"
}
```

- 解析：`TelemetryParsers.decodeLine`（坏行 / schema 漂移 → null，绝不猜）；
- 聚合：`TelemetryTimelineMath`（纯 Kotlin，缺样本桶 null 不填 0）；
- 导出：`TelemetryExport.build`（同 clock 字节一致，往返可复现）。

## 5. 失败语义与边界

- 温度 / 内存 / 存储 / 前台类别不可读 → 字段 null，UI「不可用」，绝不填 0；
- 坏 JSON 行 → 跳过 + 计数 + 诊断，不影响其他记录渲染；
- 磁盘写满 → 停止采样（取消周期任务）+ `UiState.Error`；
- 导出失败不删除本地数据。

## 6. 验收标准

| 编号 | 验收条件 |
|---|---|
| AC-001 | 坏行（非法 JSON / schema 漂移）解码返回 null 不抛；夹具恰 1 条坏行被跳过（`TelemetryTest` 覆盖）。 |
| AC-002 | 导出载荷零敏感字段 + 样本计数一致 + 同 clock 字节一致（`TelemetryTest` 覆盖）。 |
| AC-003 | 夹具镜像 `telemetry/telemetry-samples.jsonl` 经 `policy_contract_test.py` 与 12 例 `TelemetryTest` 双侧校验通过。 |

> 验收方法：纯 JVM 单测（`./gradlew test`）/ CI 门禁脚本 / 真机回归清单（Android 15 与 16 各一台）/ 通道清单校验，按单元性质择一或组合。

## 7. 依赖与风险

**依赖**

- kotlinx-serialization（严格解析）、`filesDir` 应用私有目录（0700 权限最小化由文件系统承担）。

**风险**

- 与 `N-ENG-005` 边界漂移 → 本契约钉死「用户可见的设备健康」范围，不做崩溃 / 性能埋点上报；
- `netByApp` 依赖 `dumpsys netstats` 输出形态（OEM 差异）→ 尽力而为解析，失败降级空列表（不猜）。

## 8. 变更记录

| 版本 | 日期 | 说明 |
|---|---|---|
| 0.1 | 2026-12-08 | 按《深渊工具 · 新功能 Spec 方案》§5.5 契约草案创建并同步登记 v0.12 M3 实现事实：字段表 + JSONL 编解码 + 滚动清理 + 脱敏导出 + 夹具镜像已落地（`TelemetryModels.kt` / `telemetry-samples.jsonl` / 12 例单测）。 |
