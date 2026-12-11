# N-UPD-004 · 热补丁下载加速与分发链路优化

> 深渊工具 Abyss Tools · 软件规格说明书（新增能力 · 设计方案）
> 状态：**实验全量下线（v0.12.20 v3：五开关机制、AUTO 内置化、分片 / 竞速 / 批量验签 / 聚合直达 / 预热五实验链整体移除，下载回退 v0.11.49 基线；仅保留与速度实验无关的 0.4 P0 硬卡死根治与发布侧差分链，见变更记录 0.6）** ｜ 优先级：**P1** ｜ 里程碑：**收口** ｜ 承载形态：**新增能力** ｜ 基线：**main 源码快照 v0.11.46 / versionCode 120（2026-12-07 拉取，913 个文件）** ｜ 编制日期：**2026-12-07**

| 项 | 值 |
| --- | --- |
| 规格编号 | `N-UPD-004` |
| 所属域 | 新增能力（更新链 / 分发） |
| 承载形态 | 新增能力（发布侧工具 + core:update 纯 JVM + 设置页 + 门禁） |
| 当前状态 | 实验全量下线（v0.12.20 v3 裁决，见变更记录 0.6）：五实验链与 AUTO 内置化整体移除，下载回退 v0.11.49 基线行为；保留 0.4 P0 硬卡死根治（patchChain 全路径 + 一次合成到终态）与发布侧差分链（make_vcdiff / publish_release / validate_patch_channel 门禁）|
| 优先级 / 里程碑 | P1 / 收口（0.4 P0 根治为唯一保留交付面） |
| 组织与基线 | abyss-tool/Abyss-Tools main 源码快照；AppInfo v0.11.46 / versionCode 120；发布仓 Abyss-Tools-Release |
| 标签 | 热补丁 · 增量更新 · 下载加速 · 镜像调度 · 断点续传 · fail-closed |

> 章节说明：在仓库标准 8 章结构上扩展。§9 = FR（功能需求）、§10 = AC（验收标准）与 FR↔AC 覆盖矩阵、§11 = 依赖与风险、§12 = 变更记录，均保留；§2/§4/§5/§8 为「全面设计」专有章节。纪律沿用 `N-ENG-008`：每条 FR 至少被一条 AC 或一个自动化用例覆盖。

## 0. 摘要（先读这一段）

「热补丁下载过慢」不是一个单点 Bug，而是**四段串行等待 × 一条从未接通的增量链**：

1. 发布侧 `tools/publish_release.py` 每次发版把 `version.json.patch` 写成 `null`，`patches.json` 只滚动 `latestTag`，**从不生成 vcdiff 差分包**——客户端 100% 走约 14 MB 整包（`DC-001` 实测 `sizeBytes=14364525`，`ADR-011` FR-002 亦确认约 14MB）；
2. 一次「检查更新」串拉 `version.json` + `.minisig`、`patches.json` + `.minisig`（设置页再拉 `changelog.json` + `.minisig`），共 4–6 次串行 GET，且每次都经镜像链逐镜尝试；
3. 镜像目录全是大陆反代且缺省排序把 GitHub 直连殿底，热路径又不做自动探测——对非大陆用户（如韩国 Seoul）是系统性绕路；
4. 下载是单连接、无分片、切换镜像代价高、下载完成后再全盘二次哈希。

本方案按「**先减体积、再减往返、再提单连接吞吐、最后削掉用户等待感**」四层推进，全部改动保持既有信任锚（清单 detached 验签 / 资产 SHA-256 / 域白名单 / 发布者指纹 / fail-closed 回退整包）不变，并提供逐项可关闭的回滚开关。

## 1. 问题定义与量化口径

### 1.1 现象与范围

- 用户动作：设置 → 更新 →「检查补丁更新」→「下载并安装」；包含 App 自更新整包/增量、插件中心索引与插件数据补丁、`AgentRelease` 通道。
- 症状：点击后长时间无进度、进度条反复从 0 开始、跨版本升级流量与时间随版本差线性放大、海外/弱网环境更差。
- 范围：客户端 `core:update` / `core:common` / `core:plugin` / `feature:settings` / `feature:plugins` / `:app` 装配，以及开发仓发布工具与发布仓通道清单；**不改** `abyss-patch-v1` 数据补丁格式（`ADR-011` 分离决策）。

### 1.2 指标定义（SLO，全部本地埋点、零外传）

| 指标 | 定义 | 目标（Phase 0 采集基线后校准） |
| --- | --- | --- |
| `T_check` | 检查开始 → `UpdateCheckResult` 返回 | P50 ≤ 1.5 s，P95 ≤ 2.5 s（WiFi/4G） |
| `T_first_byte` | 点击下载 → 首次进度回调 | P95 ≤ 1.5 s |
| `R_eff` | `asset.sizeBytes / (DOWNLOAD_COMPLETED − DOWNLOAD_STARTED)` | 单连接被限速场景 ≥ 3× 基线；链路跑满时不劣化（允许 ±5%） |
| `D_ratio` | 相邻版本升级实际下载字节 / 整包 `sizeBytes` | ≤ 0.25；差分不划算时诚实回退整包并记原因 |
| `retry_count` / `mirror_switch` | 单会话重下次数 / 镜像切换次数 | 相比基线下降 ≥ 50%；切换不导致整包重下 |
| `verify_ms` | 下载结束 → 摘要校验完成 | ≤ 300 ms（14 MB 级，流式摘要后接近常数） |
| `fallback_rate` | 增量合成失败回退整包比例 | ≤ 5% |
| `success_rate` | 检查→安装成功 / 总会话 | ≥ 99%（不降低安全性换取） |

**诚实口径**：仓库内没有现网 P50/P95 数据，本方案不编造基线数值。Phase 0 先用 `UpdateTracer`（`N-UPD-003`）与本地仿真把上述指标跑出真实基线，再按基线锁定目标阈值；任何「加速」结论必须有前后同环境对比报告。

### 1.3 现状可确认的事实基线

| 事实 | 证据 |
| --- | --- |
| 整包约 14 MB，每次升级全量下载 | `DC-001` §1（`sizeBytes=14364525`）、`ADR-011` FR-002、`docs/abyss-specs/深渊工具_整体增强方案.md` §62 行 |
| 客户端 vcdiff 解码/合成内核与单测在仓，端到端通道未接通 | `N-UPD-001` v0.2 状态；`VcdiffDecoder.kt` / `VcdiffPatchApplier.kt` / `UpdateManager.downloadAndSynthesize` |
| `publish_release.py` 不产出差分包 | `tools/publish_release.py` L412 `"patch": None`、L422–436 只写 `schema/generatedAt/latestTag` |
| 每次 push main 自动发版（版本密集） | `.github/workflows/auto-release.yml` |
| 清单验签强制且逐份串行 | `SignedHttpTransport.getSigned`（L47–70 先清单后签名，两次顺序 `getBytes`） |
| 镜像目录 = 4 个大陆 PREFIX 反代 + 1 个 raw 域替换 + 直连兜底 | `MirrorCatalog.kt` L79–118、L131–137 |
| 下载热路径不自动探测 | `MirroredTransport.activeChain` 调 `orderedMirrors(url, lazyProbe = false)`；`MirrorSection` 手动「测速」才写 `probeCache`，且该分区默认收起 |
| 探测只测 TTFB | `MirrorLatencyProbe.probe` 用 `HEAD + Range: bytes=0-0` |
| 单连接下载、切换镜像代价高 | `OkHttpTransport.download` 单 GET；`MirroredTransport` 注释「换下一镜像从零重下」 |
| 校验为下载后全盘二次读 | `UpdateManager.downloadVerifiedApk` → `Digests.sha256(file)`；`VcdiffPatchApplier` 再哈希基/目标各一次 |
| 无闲时预热 | `SettingsRepository.checkOnLaunch` 默认 false；无预下载策略 |

## 2. 现状链路与根因分析

### 2.1 现状时序（一次 v0.11.46 → v0.11.47 升级）

```
SettingsScreen.checkUpdate
  └─ UpdateChecker.check
       ├─ SignedHttpTransport.getSigned(version.json)        [GET ①]
       │    └─ getBytes(version.json.minisig)                [GET ②]  ← 串行，非注释所称「并行」
       └─ resolvePatchChain → fetchPatches
            ├─ getSigned(patches.json)                       [GET ③]
            └─ getBytes(patches.json.minisig)                [GET ④]
  （每个 GET 经 MirroredTransport.tryEachMirror：按目录序逐镜尝试，
    单镜 connectTimeout 15s / readTimeout 60s，失败 2min 冷却）
SettingsScreen.downloadAndInstall
  └─ downloadVerifiedApk → MirroredTransport.download → OkHttpTransport.download
       （单连接 Range；.part 续传；成功后 renameTo）
  └─ Digests.sha256(整包)   ← 14MB 全盘二次读
  └─ PackageInstallerApkGateway.install（同签名 + 发布者指纹门禁）
发布侧：auto-release.yml → publish_release.py
  └─ version.json(patch=null) / patches.json(仅 latestTag) / changelog.json
  └─ 三件套 detached 签名 → 写后自检      ← 无差分包资产
```

### 2.2 根因登记表（R1–R9）

| 编号 | 根因 | 代码/文档锚点 | 影响 | 验证方法 |
| --- | --- | --- | --- | --- |
| R1 | **增量链未接通**：发布侧不生成 vcdiff 资产，`patches=[]`，`version.json.patch=null` | `publish_release.py` L412/L422–436；`N-UPD-001`；`ADR-011` | 下载体积 100%（最大项）：约 14 MB/次 | 发布仓 `patches.json` 实测 + 客户端 `UpdateChecker` 决策表 |
| R2 | **清单多次串行 RTT**：`getSigned` 串行拉清单与 `.minisig`；检查更新最多 4–6 次 GET；raw CDN 有分钟级缓存（`auto-release.yml` 注释实证），清单/签名缓存不同步会验签失败 | `SignedHttpTransport.kt` L42–80；`UpdateChecker.check` L66/L119–145；`auto-release.yml` L81–95 | `T_check` 被 RTT × 镜像失败等待放大 | FakeTransport 计数 + 计时用例 |
| R3 | **镜像地域错配 + 冷启不探测**：目录全是大陆反代，缺省序反代在前直连殿底；`activeChain(lazyProbe=false)` 且 `probeCache` 仅由手动测速填充 | `MirrorCatalog.kt` L79–137；`MirrorRouter.kt` L60–85/L206–210；`MirrorSection.kt` L83–113 | 非大陆用户首试 4 个绕路反代，每次可能挂 15 s | 三地域仿真（大陆/韩国/弱网） |
| R4 | **探测指标失真**：只测 TTFB，不测吞吐；下载完成后不回写实测结果 | `MirrorLatencyProbe.kt` L65–88；`UpdateTracer` 无 throughput 字段 | 「最快镜像」不等于「最快下载」 | 构造「低 TTFB / 低带宽」与「高 TTFB / 高带宽」两组夹具 |
| R5 | **镜像切换/续传语义含漂移**：注释称从零重下，实现仍对同一 `.part` 带 Range 发给新镜像；`UPD-009` FR-003 承诺的 ETag/Last-Modified 一致性在 `Resume.kt` 中不存在 | `MirroredTransport.kt` L155–160/L191–203；`Resume.kt` 全文；`UPD-009` FR-003 | 跨镜像拼接错位字节 → 整包 SHA-256 失败后全量重下 | 跨镜像 ETag 变更 / 416 / 部分内容夹具 |
| R6 | **单连接 + 后置全盘哈希**：无 Range 多段并发、无连接复用调优、无退避重试；下载后整包二次读，vcdiff 再多两次全文件哈希 | `HttpTransport.kt` L92–95/L135–195；`Digests.kt`；`VcdiffPatchApplier.kt` L50/L67 | 单连接被限速时吞吐上不去；`verify_ms` 随体积线性增长 | 限速 FakeTransport + 计时 |
| R7 | **零预热**：用户点击才开始全部流程，`checkOnLaunch` 默认关闭 | `SettingsScreen.kt` L1368–1455；`SettingsRepository` L400–408 | 用户体感 = 全链路耗时 | 会话耗时分解 |
| R8 | **跨版本链逐跳安装（0.4 已收口）**：旧链 BFS 只返回第一跳，装完再检查吃下一跳；auto-release 版本密集 | ~~`UpdateChecker.resolvePatchChain` L119–145~~ 0.4 改全链返回；`auto-release.yml` 多基座聚合腿 | ~~跨 N 版需 N 次「下载→合成→安装」~~ **0.4 收口：且旧链与装前期望门禁结构性冲突 —— 首跳中间产物（N-1 版）被拒且无整包回退，跨版本用户硬卡死（v0.11.89 → v0.11.91 实证）**；修复后单次下载 + 单次合成 + 单次安装（FR-012） | 3 跳链端到端仿真 + 全链合成 JVM 测试 |
| R9 | **通道单源**：`download.url` 只指向发布仓资产；双仓 APK 镜像未参与分发，无签名镜像目录可动态演进 | `publish_release.py` L370；`AbyssChannels.kt` | 主源故障时只能逐镜硬试 | 主源 5xx + 镜像资产可用性夹具 |

### 2.3 两处「文档 ↔ 实现」漂移（顺带收口）

- `SignedHttpTransport` KDoc 写「自动并行拉取同名 `.minisig`」，实现是严格串行；本方案 §5.3 把并行化做实并修正注释。
- `UPD-009` FR-003「远端资源变更（ETag 不符）时丢弃临时文件重新下载」在 `ResumePlanner` 中未实现；本方案 §5.6 以 `.part.meta` 补齐，并同步修订 `UPD-009` 状态。

## 3. 目标、非目标与不变量

### 3.1 目标

| 编号 | 目标 |
| --- | --- |
| G1 | 接通端到端 vcdiff 增量链（与 `N-UPD-001` 合并收口），相邻版本下载量 ≤ 整包 25% |
| G2 | 清单阶段从 4–6 次串行 RTT 降到 ≤ 2 轮并发 RTT，且不破坏原始字节验签 |
| G3 | 镜像按「实测吞吐 + 地域 + 健康度」择优，冷启动不再盲试大陆反代 |
| G4 | 条件式多段 Range 并发 + 内容身份续传 + 流式摘要，单连接受限时提速、链路跑满时不劣化 |
| G5 | WiFi 闲时预热与分阶段进度，「点击安装」时资产已在本地且已校验 |
| G6 | 全链路可观测 + 可复现性能门禁，任何加速都有前后对比证据 |

### 3.2 非目标

- 不改信任锚：不取消清单 detached 验签（N-SEC-001）、资产 SHA-256、域白名单（SEC-002）、发布者指纹、同签名门禁、zip bomb 防线。
- 不改 `abyss-patch-v1` 数据补丁格式与其信任层（ADR-011）；不做静默安装、不做 P2P、不做需登录/付费的第三方 CDN 强依赖。
- 不引入新的第三方运行时库（继续用现有 OkHttp + kotlinx.serialization + 纯 JVM 单测）。
- 不做精确定位：地域判定只用 Locale/时区 + 实测 RTT，不申请定位权限（SEC-009 数据最小化）。

### 3.3 硬约束（不变量）

| 约束 | 来源 |
| --- | --- |
| 坏数据 / 非法版本 / 路径穿越 / 签名不符一律 fail-closed 拒绝并给人话错误 | `ADR-007` / `ARC-007` |
| 清单先验签（原始字节）再解析；签名缺失 = 拒绝，无兼容后门 | `N-SEC-001` / `UPD-006` v0.2（B-04 字节保真修复） |
| 镜像只做通路不做信任源；一切资产仍强制 SHA-256 | `ADR-008` / `SEC-002` |
| 增量合成前校验基 APK 摘要、后校验目标 APK 摘要，失败回退整包 | `N-UPD-001` FR-002/003/004 |
| 纯 JVM 可测边界零 Android 依赖；CI 与本地同一门禁 | `ARC-008` / `N-ENG-001` |
| 版本单一事实源 `AppInfo.kt`；`versionCode` 严格单调 | `CORE-002` / `SRS-003` |
| 日志只落本地、导出由用户主动触发 | `N-EXP-003` / `SEC-009` |

## 4. 总体设计

### 4.1 分层视图

```
L0 发布侧    make_vcdiff.py(新) + publish_release.py(改) + 双仓差分包资产
             └ 体积门禁 / 基 APK 摘要门禁 / 三件套签名 / 写后自检
L1 通道契约  version.json / patches.json / changelog.json（可选字段，schema 不换）
             + mirrors.json + .minisig（abyss-mirror-index-v1，签名清单）
             + 测试夹具即契约镜像（DC-010）
L2 调度层    FastUpdateOrchestrator(新，纯 JVM)
             ├ 清单批量并发 + 验签
             ├ 镜像评分 MirrorHealthStore(新)
             ├ 聚合补丁优先 / 多跳链兜底 / 整包回退
             └ PrefetchScheduler(新，仅 WiFi、默认关)
L3 传输层    HttpTransport 扩展(默认实现向后兼容)
             ├ OkHttpTransport：连接池/HTTP2/超时分层/重试退避
             ├ MirroredTransport：竞速择优 + 分片级回退（不再整包重下）
             └ ChunkedDownloader(新)：条件式 2/4/8 段 Range
L4 校验安全  DigestOutputStream 流式摘要 + 分片 sha256[] + 合并后整包 SHA-256
             FetchHostPolicy / ChannelPolicy 白名单（新域必须 PR + ADR）
L5 体验层    分阶段进度（清单/下载/校验/合成/安装）/ 镜像与分片透明展示
             / UpdateFailureSheet 复用 / 逐项 feature flag
L6 可观测    UpdateTracer + UpdateEvent 扩展 / DiagnosticsLog / QA-007 基线
             / validate_patch_channel.py + bench_update.py 入 local_gate
```

### 4.2 目标时序（相邻版本升级、WiFi、增量可用）

```
checkUpdate ── 并发 ─┬─ version.json + .minisig ─┐
                     ├─ patches.json + .minisig ─┼→ 逐份验签（原始字节）→ 决策
                     └─ mirrors.json + .minisig ─┘   （changelog 按需懒拉）
        ↓ 命中 fromTag==current && toTag==latest 的聚合补丁
Prefetch（可选）→ 竞速探测 2–3 镜像（≤64KB Range，限时 1.5s）→ 选吞吐最优
        ↓ 条件不满足分片 → 单连接流式下载；满足 → 2/4/8 段并发
        ↓ 边下边算 SHA-256；分片先验 chunkSha256，合并后验整包 sha256
        ↓ base APK 摘要（带缓存）→ vcdiff 合成 → target sha256 复核
installVerified → PackageInstaller（同签名 + 发布者指纹）
任一环失败 → 丢弃 .part / 合成产物 → 回退整包 → 仍失败才报错（fail-closed）
```

### 4.3 设计原则

1. **先减体积再谈加速**：R1 不解决，其余优化只是在搬运 14 MB。
2. **通路扩展不等于信任扩展**：新镜像/新清单必须签名覆盖或白名单登记，摘要校验永远在最后一环（`ADR-008`）。
3. **条件触发，不做无脑并发**：单连接已跑满链路时多段并发反更慢（实测 0.72×），仅当单连接被限速且服务端确认 206 时才分片（业界实测单连接 1,234 KB/s → 16 段 7,759 KB/s，6.3×）[citation:3]。
4. **旧客户端零破坏**：契约只加可选字段、不换 schema，旧版 `ignoreUnknownKeys` 忽略；新客户端遇到旧清单自动回退到旧链。
5. **每一层可单独关闭**：`update.fast.batch / race / chunk / prefetch / delta` 五个开关，默认沿用旧链，灰度后再全量。

## 5. 详细设计

### 5.1 L0 发布侧：把增量链真正接通（R1 / R8）

**新增 `tools/make_vcdiff.py`**（Python stdlib + 可选 `zstandard`，不进 Android 运行时）：

```
输入：--base <上一已发布 APK>  --target <本次 release APK>  --out <patch.vcdiff.zst>
流程：
  1. 基 APK 来源 = 发布仓上一 tag 的 Release 资产；下载后校验其 sha256
     必须等于上一版 version.json.download.sha256，否则 fail-closed 跳过差分；
  2. 生成与客户端 VcdiffDecoder 兼容的差分包（候选：open-vcdiff / xdelta3
     VCDIFF 格式；压缩用 zstd，AOSP OTA 亦采用 bsdiff + ZSTD 缩减体积[citation:2]）；
  3. 本地自验：用纯 JVM 解码语义（或 Python 参考实现）合成 → 产物 sha256
     必须等于 target APK sha256；不一致即拒绝该差分包；
  4. 体积门禁：size(patch.zst) ≤ 0.25 × size(target.apk)，否则**不发补丁**
     （只发整包），并在发布日志写明 skip reason；
  5. 输出元数据：fromTag / toTag / sizeBytes / sha256 / baseSha256 /
     targetSha256 / compression / chunkSha256s（分片摘要，见 §5.5）。
```

**聚合补丁（解决 R8）**：对最近 N=8 个已发布 tag 各生成一条 `fromTag → latestTag` 的**直达**差分包（避免逐跳安装）；`patches.json` 保留逐跳链作兜底。N 与「每 tag 一条」的组合上限由 `validate_patch_channel.py` 门禁控制，防组合爆炸。

**改动 `tools/publish_release.py`**：

- 新增 `--patch-file` / `--base-apk` / `--patches-manifest` 参数；上传差分包资产到发布仓（与主仓镜像仓同款 `--mirror-to-repo` 语义）并回读 SHA-256 自验（复用 `verify_uploaded_asset` 纪律）；
- `version.json` 写入真实 `patch` 对象（不再 `null`），字段含 `baseSha256` / `targetSha256`（设置页 `SettingsScreen.kt` L1377 以 `baseSha256 != null` 为合成准入，缺失即整包）；
- `patches.json` 写入 `patches[]` 与 `aggregates[]`，`latestTag` 与 `version.json.tag` 严格一致（`DC-002` FR-001 / `N-UPD-001` FR-006）；
- 所有清单继续走 `put_manifest_signed`（detached 签名对象是最终字节），写后自检新增「补丁资产摘要 ↔ 清单摘要」一致性；
- 缺基 APK / 基摘要不符 / 自验失败 → **跳过补丁但整包发布照常**（不阻塞升级，符合 `N-UPD-001` FR-004）。

**工作流**：`auto-release.yml` / `release.yml` 在 `Assemble release APK` 与 `Publish` 之间插入「下载上一版 APK → 生成差分 → 体积门禁」步骤；差分失败只告警不红灯（整包仍可发）。

### 5.2 L1 契约演进：只加可选字段（DC-001 / DC-002 / DC-010）

`schema` 保持 `abyss-version-v1` / `abyss-patches-v1`（`UpdateParsers` 已 `ignoreUnknownKeys`）；新增字段全部可选，旧客户端忽略即走旧链。

```jsonc
// version.json（示例，新增字段以 + 标注）
{
  "schema": "abyss-version-v1",
  "versionName": "0.11.47", "versionCode": 121, "tag": "v0.11.47",
  "download": {
    "url": "https://github.com/abyss-tool/Abyss-Tools-Release/releases/download/v0.11.47/abyss-tools-v0.11.47.apk",
    "sizeBytes": 14380000,
    "sha256": "<64hex>",
    "+chunkSize": 2097152,              // 可选：分片大小；缺省 = 不分片
    "+chunkSha256s": ["<64hex>", "..."] // 可选：与 chunkSize 同时存在，受清单签名保护
  },
  "patch": {
    "fromTag": "v0.11.46", "toTag": "v0.11.47",
    "url": "https://github.com/.../abyss-v0.11.46-to-v0.11.47.vcdiff.zst",
    "sizeBytes": 1800000, "sha256": "<64hex>",
    "+baseSha256": "<64hex>",           // 必填（新链）：基 APK 摘要
    "+targetSha256": "<64hex>",         // 必填（新链）：目标 APK 摘要
    "+compression": "zstd",
    "+aggregateFrom": ["v0.11.44", "v0.11.45"]  // 可选：该包同时服务更早版本
  },
  "+mirrors": "https://raw.githubusercontent.com/abyss-tool/Abyss-Tools-Release/main/mirrors.json"
}
```

```jsonc
// mirrors.json（新增清单，abyss-mirror-index-v1，必须带 .minisig）
{
  "schema": "abyss-mirror-index-v1",
  "generatedAt": "2026-12-07T00:00:00Z",
  "ttlSeconds": 86400,
  "mirrors": [
    { "id": "direct", "region": "global", "priority": 100, "strategy": "DIRECT" },
    { "id": "ghfast", "region": "cn",     "priority": 40,  "strategy": "PREFIX",
      "prefix": "https://ghfast.top/" },
    { "id": "raw-gitmirror", "region": "global", "priority": 60,
      "strategy": "HOST_SWAP", "swapHost": "raw.gitmirror.com", "appliesTo": ["RAW"] }
  ]
}
```

**信任边界裁决（默认方案 A）**：`mirrors.json` 只用于**排序 / 上下线 / region 标签**，**不下发新下载域**。任何新增 host 必须走 PR 修改 `MirrorCatalog.MIRROR_HOSTS` + `FetchHostPolicy`（含 PREFIX 内嵌 URL 递归校验）与 `ChannelPolicy.ASSET_HOSTS` 同集合，并登记 `ADR-016`。方案 B（签名清单动态下发新域）留作未决问题 §12，未经 ADR 不得实施。清单验签失败 / TTL 过期 → 回退内置 `MirrorCatalog`（不阻断更新，fail-closed 于「通路」而非「资产」）。

**测试夹具同步**：`core/update/src/test/resources/channel/version-available-patch.json` / `patches-index.json` 增加新字段正向样例与坏输入样例（`DC-010` 夹具即契约镜像）；`tools/validate_manifests.py` 增加「chunkSize 与 chunkSha256s 成对、baseSha256/targetSha256 64 位 hex、patches 链无环」校验。

### 5.3 L2 清单批量并发与验签保真（R2）

`SignedHttpTransport` 新增：

```kotlin
suspend fun getSignedBatch(urls: List<String>): Map<String, String>
```

- 在 `Dispatchers.IO` 上并发拉 N 份清单与各自 `.minisig`（`async` + `awaitAll`），单份内部仍严格「原始字节 → 同名签名 → `ChannelSignatureVerifier` → 通过才 decode」；
- **禁止**用 `get()` 字符串往返（保留 `UPD-006` v0.2 / B-04 修复的字节保真不变量）；
- 任一清单签名缺失/不符 → 整批失败（fail-closed），错误归类沿用 `SIGNATURE_MISSING / SIGNATURE_VERIFICATION_FAILED`；
- 缓存一致性：清单与 `.minisig` 使用**同一缓存键策略**（版本号化 URL 或同时携带 `Cache-Control: no-cache` + 同步 `?ts`），杜绝「raw 命中新清单、CDN 命中旧签名」导致的伪验签失败（`auto-release.yml` 已有同类事故注释）；
- `UpdateChecker.check` 改为一次拿到 `version + patches`（+ 可选 mirrors），`changelog` 保持按需懒拉；`fetchPatches()` 不再发起第二轮通道请求。

### 5.4 L3 镜像健康度、竞速与地域（R3 / R4 / R9）

新增 `MirrorHealthStore`（本地持久化，零外传）：`mirrorId → { ttfbMs, throughputKbps, successRate, lastFailureAt, region, sampleCount }`。

评分（可单测的纯函数）：

```
score = 0.25·norm(ttfb) + 0.45·norm(throughput) + 0.20·successRate + 0.10·regionBonus
regionBonus：region 与本机粗判地域（Locale/时区，不取定位权限）一致 +1
```

- **冷启动竞速**：对评分 Top-2~3 候选并发发 `Range: bytes=0-65535` 小片探测（限时 1.5 s，总流量 ≤ 192 KB），以「首片有效 206/200 + 该片实测吞吐」择首；失败冷却（2 min）与直连兜底纪律不变（`UPD-007` FR-002/003）；
- **热路径闭环**：每次 `DOWNLOAD_COMPLETED` 回写实测 `R_eff` 到 `MirrorHealthStore`，供下次排序；`MirrorSection` 的「测速」保留为手动强刷入口，并展示吞吐而非仅 TTFB；
- **缺省序修正**：`MirrorCatalog.forAsset` 冷启动序改为「直连/global 优先，cn 反代仅在直连实测失败或用户显式选择时启用」；`MirroredTransport.activeChain` 不再强制 `lazyProbe=false`，改为「有新鲜健康分 → 直接用；无 → 竞速探测一次」；
- 用户在设置页手动锁定镜像的语义最高优先（`UPD-007` FR-003 不破坏）。

### 5.5 L3 条件式分片下载（R6，借鉴 AOSP / 社区实测）

`ChunkedDownloader`（纯 JVM 可测规划器 + OkHttp 执行器）：

```
触发条件（全部满足才分片）：
  sizeBytes ≥ 8 MiB
  ∧ 服务端支持 Range（探测返回 206）
  ∧ 单连接实测吞吐 < 阈值（初值 500 KB/s，Phase 0 标定）
  ∧ R_eff 未达到链路可用带宽（用竞速小片估计）
分片数：2 → 4 → 8 自适应（上限 8）；单连接跑满即停止扩片并回落单连接
```

- 每段独立 `.part.<i>` + `Range: bytes=start-end`；每段下载完成即验 `chunkSha256s[i]`（摘要来自已验签清单，因此分片也受信任链保护）；坏片只重下该片，不重下整包；
- 合并顺序固定、写入 `RandomAccessFile` 预分配文件，合并后**仍强制**整包 `sha256` 与 `sizeBytes` 双校验（`ADR-008` 不可省）；`MAX_DOWNLOAD_BYTES` / zip bomb 三重上限沿用 `UPD-005` FR-003；
- 并发上限、超时、退避（`200ms×2^n`，上限 3 次）全部配置化；`onProgress` 聚合各分片已下载字节，UI 进度单调不回退；
- 反例护栏：小资产（<8 MiB）或单连接已跑满时分片规划器必须返回 `SINGLE`（对应社区实测 0.72× 劣化场景）[citation:3]；此分支必须有单测，防止「为了并发而并发」。

### 5.6 L3 断点续传内容身份（R5，补齐 UPD-009 FR-003）

`.part.meta`（app 私有目录，与 `.part` 同目录同生命周期）：

```json
{
  "schema": "abyss-resume-v1",
  "assetSha256": "<64hex>", "sizeBytes": 14380000,
  "etag": "W/\"...\"", "lastModified": "...",
  "mirrorId": "direct", "chunkSize": 2097152,
  "completedChunks": [0,1,2], "chunkSha256s": ["<64hex>", "..."]
}
```

续传决策表（扩展 `ResumePlanner.plan`，保持纯 JVM 可单测）：

| 条件 | 决策 |
| --- | --- |
| 无 meta / meta 解析失败 / `assetSha256` 与本次清单不符 | RESTART（截断重下，人话提示「断点文件已失效」） |
| ETag 或 Last-Modified 与远端不一致 | RESTART（`UPD-009` FR-003 落地） |
| meta 一致 + 远端 206 + `Content-Range` 起点 == 已完成长度 | APPEND（允许跨镜像续传——验的是内容身份，不是镜像身份） |
| 远端 200（不支持 Range）/ 416 / 范围歧义 | RESTART（沿用现有「只认 206」纪律） |
| 分片模式：仅 `completedChunks` 之外的分片重下 | PARTIAL_RESUME |

成功后原子 `renameTo(dest)`、删除 `.part*` 与 `.meta`；校验失败按 `downloadVerifiedApk` 现有纪律删除坏文件与全部残留（`UPD-005` AC-001）。

### 5.7 L4 流式摘要与合成缓存（R6 后半）

- `OkHttpTransport.download` 用 `DigestOutputStream` 风格边写边 `MessageDigest.update`，下载结束即得到整包摘要；`UpdateManager.downloadVerifiedApk` 不再调用 `Digests.sha256(file)` 全盘二次读（保留 `Digests.verify` 作为对外 API 与单测基准）；
- vcdiff 基 APK 摘要按 `sourceDir + 文件大小 + 上次校验通过记录` 缓存（应用升级后缓存自然失效），避免每次合成重复哈希 14 MB；目标 APK 摘要仍由 `VcdiffPatchApplier` 强制校验，不缓存、不省略；
- 合成产物写入 `cacheDir/synthesized-<toTag>.apk`，失败即删除（`N-UPD-001` FR-003），回退整包链路保持 `SettingsScreen.kt` L1446–1449 现有语义。

### 5.8 L2 决策：聚合补丁优先，多跳链兜底（R8）

`UpdateChecker` 优先级：

1. `version.json.patch` 且 `fromTag == currentTag && toTag == latestTag` → 直达增量；
2. `patches.json.aggregates[]` 中命中 `fromTag == currentTag && toTag == latestTag` → 聚合直达增量；
3. 现有 BFS 多跳链（返回第一跳，保留 `NB-35` 修复：验路体 = 返回体、死路走兄弟边、访问集上限 64）；
4. 其余 → 整包；任何缺 `baseSha256` / `targetSha256` / 摘要格式非法的条目一律跳过并 fail-closed 回退整包。

### 5.9 L5 预热与进度呈现（R7）

- `PrefetchScheduler`：仅在「用户显式开启 + WiFi + 电量 > 30% + 非低电量模式」下，检查到新版本后静默执行「清单已验签 → 下载（含分片/续传）→ 完整校验」并把产物留在 `filesDir/updates` 缓存；**绝不自动安装**、不申请定位、不外传任何记录（沿用 `N-EXP-003` 零外传）。默认关闭，设置页提供开关与「仅 WiFi」细分；
- 用户点击安装时命中 `downloadVerifiedApk` 已有「同名 + SHA-256 通过则秒回」缓存，体感只剩合成/安装耗时；
- UI 进度从单一百分比改为五阶段文本 + 单调进度：清单 / 下载（显示镜像、分片数、实时 KB/s）/ 校验 / 增量合成 / 安装；失败沿用 `UpdateFailureSheet` 与 `UpdateFailureClassifier` 的人话建议（新增 `SLOW_LINK` / `CHUNK_VERIFY_FAILED` / `RESUME_STALE` 三类，见 §7）；
- 新增文案走 `ui_text_budget.py` 预算门禁，颜色/形状走 M3 token（`N-UI-002` / `ARC-013` 显式取色纪律）。

### 5.10 L6 回滚与开关

**v2（v0.12.17，变更记录 0.5）：五个 `update.fast.*` 实验开关（SharedPreferences）与设置页「更新加速」卡片全部删除，加速内置补丁更新流程** —— 装配侧恒注入 `UpdateFastFlags.AUTO`，每次更新自动检测最佳下载方案；旧键 `update_fast_*` 停读停写（残值无害）。回退通道收敛为代码级：装配侧 `AUTO` 改回 `LEGACY`（旧链行为，`LEGACY` 哨兵与旧链代码保留两个发布版本后按 ADR 纪律删除）。

v1 开关表（历史基线，仅供考古）：

| 开关（SharedPreferences，v2 已删除） | 关闭后行为（= LEGACY） |
| --- | --- |
| `update.fast.batch` | 回到逐份串行 `getSigned` |
| `update.fast.race` | 回到 `MirrorRouter` 目录序 + 手动测速缓存 |
| `update.fast.chunk` | 回到单连接 `OkHttpTransport.download` |
| `update.fast.delta` | 通道仍发布差分包，但客户端一律整包 |
| `update.fast.prefetch` | 关闭预热（默认即关） |

## 6. 安全与信任链（不变量逐条对照）

| 不变量 | 本方案如何保持 | 回归用例 |
| --- | --- | --- |
| 清单原始字节验签（N-SEC-001 / B-04） | 批量化只改并发度，验签对象仍是 `getBytes` 原始字节；清单+签名同缓存键 | 篡改 1 字节 / CRLF / BOM / 缺 `.minisig` 均拒绝 |
| 资产 SHA-256 强制、摘要缺失即拒（UPD-005 FR-001） | 分片摘要 + 合并后整包摘要双验；流式摘要不降低强度 | 坏片、错位合并、摘要缺失 |
| 镜像只做通路（ADR-008 / SEC-002） | 新域需 PR 白名单 + ADR；`mirrors.json` 默认只排序不下发域；重定向落点仍复检 | 302 到 evil.example.com / 镜像投毒 |
| vcdiff 双重摘要（N-UPD-001） | 基 APK 摘要缓存只缓存「已校验通过」结果；目标摘要每次实算 | 基 APK 被替换、合成产物被改 1 字节 |
| 补丁包防护（SEC-004） | zstd 解压纳入 `MAX_ENTRY_BYTES / MAX_TOTAL_BYTES` 同款上限；体积门禁挡超大差分 | zip/压缩炸弹、超额差分包 |
| 发布者指纹 / 同签名 / versionCode 单调 | 安装网关与 `publish_release.py` 预检完全不动 | 现有 QA-006 安全回归全量重跑 |
| 失败 fail-closed、不静默降级 | 竞速/分片/合成/预热任一失败 → 回退整包；整包也失败才报错；绝不放行未校验资产 | 全镜像失败、ETag 变更、416、无整包资产 |
| 隐私最小化（SEC-009） | 健康分/地域粗判/耗时全部本地；导出由用户主动触发；无新权限 | 诊断导出脱敏检查 |

## 7. 可观测、门禁与测试（QA-007 / N-ENG-001）

### 7.1 埋点扩展

`UpdateEvent.Phase` 新增：`MANIFEST_BATCH_FETCHED` / `MIRROR_RACE_COMPLETED` / `CHUNK_COMPLETED` / `CHUNK_VERIFIED` / `PATCH_SYNTHESIZED` / `PREFETCH_COMPLETED` / `VERIFY_COMPLETED`；`extra` 新增：`throughputKbps` / `chunks` / `chunkIndex` / `mirrorRegion` / `patchRatio` / `verifyMs` / `resumeFrom` / `etagMatch` / `fallbackReason`。`UpdateTracer.summary()` 输出 `downloadBytes` / `wallMs` / `effectiveKbps` / `retryCount` / `mirrorSwitchCount`，供诊断中心与导出。

`UpdateFailureReason` 新增三类人话原因：`SLOW_LINK`（建议换网络/镜像）、`CHUNK_VERIFY_FAILED`（坏片自动重下）、`RESUME_STALE`（断点失效已重下），均 `recoverable=true`。

### 7.2 门禁

| 脚本 | 职责 | 落点 |
| --- | --- | --- |
| `tools/validate_patch_channel.py`（新） | patches 链完整性：`fromTag/toTag` 成链、`baseSha256/targetSha256` 合法、`latestTag == version.json.tag`、差分包体积比 ≤0.25、聚合窗口 ≤N、`chunkSize ↔ chunkSha256s` 成对、无环；带 `--self-test` 坏输入夹具 | `local_gate.sh` [15/15]（自动纳入 [7/14] 自测基线） |
| `tools/bench_update.py`（新） | FakeTransport 网络仿真：限速单连接、断流、镜像投毒、ETag 变更、416、篡改 1 字节、分片失败、跨 3 版本链；输出 `T_check / R_eff / D_ratio / fallback_rate` 前后对比报告（QA-007 基线） | CI `manifests` job 产物 + 本地可复现 |
| `tools/validate_manifests.py`（改） | 新契约字段夹具校验（DC-010） | [1/15] |
| `tools/spec_lint.py` | 本文登记 `N-UPD-004` 后编号唯一 / 无孤儿 / 头字段齐全 | [3/15] |
| `tools/landmark_check.py` | 旧链入口保留期地标登记 | [8/15] |

`local_gate.sh` 步骤数由 14 → 15，文件头注释、`ci.yml` manifests 注释同步更新（N-ENG-001「CI 同源」纪律：两处注释与脚本必须逐条对齐）。

### 7.3 测试矩阵（纯 JVM 为主，真机收口）

| 组 | 用例（≥ 24 例） | 覆盖 |
| --- | --- | --- |
| 清单并发 | 批量 3 份全通过 / 任一签名失败整批拒 / 字节保真（CRLF+BOM+0xFF）/ 清单与签名缓存错配拒绝 | FR-01/02、AC-01/02 |
| 契约 | 新字段可选解析 / 坏 hex / chunk 不成对 / 链有环 / latestTag 漂移 / 旧清单零破坏 | FR-03/04/05、AC-03 |
| 镜像评分 | 低 TTFB 低吞吐 vs 高 TTFB 高吞吐 / 冷却 / 直连兜底 / 手动锁定优先 / 地域加分 | FR-06、AC-04 |
| 分片规划 | <8 MiB 返回 SINGLE / 跑满不分片 / 206 才分片 / 2→4→8 自适应 / 上限 8 / 坏片只重下 | FR-07/08、AC-05/06 |
| 续传 | 首次 / APPEND / ETag 变更 RESTART / 200 回全量 / 416 / meta 损坏 / 跨镜像内容身份一致 | FR-09、AC-07 |
| 摘要 | 流式摘要 == `Digests.sha256` / 坏片摘要 / 合并后整包不符删除 / 基摘要缓存失效 | FR-10、AC-08 |
| 差分链 | 直达聚合优先 / 多跳 BFS 兜底 / 缺 baseSha256 回退整包 / 合成失败回退整包 / 体积门禁跳过 | FR-11/12、AC-09/10 |
| 安全 | 302 外域 / 镜像投毒 / 无 `.minisig` / zip bomb / 发布者指纹门禁回归 | FR-13、AC-11 |
| 回滚 | 五个开关逐个关闭后行为 == 旧链 / 全镜像失败人话提示 | FR-14、AC-12 |

**真机回归**（QA-003 Android 15 / 16 各一台）：大陆 / 韩国 / 弱网（200 KB/s + 丢包）三场景 × WiFi/移动数据；相邻版本、跨 3 版本、安装取消后重试（缓存命中）、飞行模式中断后续传、切换镜像中途断流。

## 8. 实施计划（WBS）与改动清单

| 阶段 | 交付 | 退出判据（DoD） | 风险 |
| --- | --- | --- | --- |
| **P0 基线** | 埋点扩展 + `bench_update.py` + 三地域基线报告 | 拿到真实 `T_check / R_eff / D_ratio` 基线，目标阈值锁定 | 极低（不改功能） |
| **P1 热修**（M2 前可提前） | 清单批量并发 + 验签保真修正注释、缺省镜像序修正 + 竞速、`.part.meta` 内容身份、流式摘要、健康分回写、两处文档漂移收口 | 单连接下载量不变但 `T_check` 与失败重下次数显著下降；旧链可一键回退 | 低（无契约变更） |
| **P2 差分链**（与 `N-UPD-001` 合并收口，M2） | `make_vcdiff.py` + `publish_release.py` + 工作流 + 聚合补丁 + `validate_patch_channel.py` + 客户端优先直达 | 发布仓出现真实差分包；相邻版本 `D_ratio ≤ 0.25`；合成失败自动整包 | 中（基 APK 字节一致性，见 §11） |
| **P3 分片与镜像目录**（M3） | `ChunkedDownloader` + `mirrors.json` 签名清单 + `ADR-016` + 白名单评审 | 单连接限速场景 `R_eff ≥ 3×`；链路跑满不劣化；新域零放行 | 中高（信任面，需评审） |
| **P4 体验与基线**（M3） | 预热开关、分阶段进度、QA-007 性能基线入 CI、真机回归报告 | SLO 全项达标 + 前后对比报告可复现 | 低 |

### 8.1 文件改动清单（精确到路径）

**新增**

```
tools/make_vcdiff.py                    # 差分包生成 + 自验 + 体积门禁
tools/validate_patch_channel.py        # 差分链/契约门禁（含 --self-test）
tools/bench_update.py                  # FakeTransport 性能基线
core/update/.../FastDownloadPlanner.kt # 分片/竞速决策（纯 JVM）
core/update/.../ChunkedDownloader.kt   # 多段 Range 执行 + 合并
core/update/.../MirrorHealthStore.kt   # 健康分本地持久化
core/update/.../ResumeMeta.kt          # .part.meta 模型与决策表扩展
core/update/.../MirrorIndexModels.kt   # abyss-mirror-index-v1 解析
core/update/.../PrefetchScheduler.kt   # 预热编排（默认关）
core/update/src/test/.../*Test.kt       # §7.3 用例
docs/abyss-specs/10-架构决策记录/ADR-016-条件式分片与动态镜像目录.md
发布仓：mirrors.json + mirrors.json.minisig、patches/*.vcdiff.zst 资产
```

**修改**

```
core/update/.../HttpTransport.kt        # 接口扩展（带默认实现，向后兼容）
core/update/.../SignedHttpTransport.kt  # getSignedBatch + KDoc 修正
core/update/.../OkHttpTransport.kt      # 连接池/超时/重试/流式摘要
core/update/.../MirroredTransport.kt    # 竞速 + 分片级回退
core/update/.../MirrorRouter.kt / MirrorLatencyProbe.kt  # 健康分/吞吐探测
core/update/.../Resume.kt / Digests.kt  # 内容身份、流式摘要工具
core/update/.../UpdateChecker.kt / UpdateManager.kt / UpdateModels.kt
core/update/.../UpdateTracer.kt / UpdateEvent.kt / UpdateFailureClassifier.kt
core/common/.../MirrorCatalog.kt / AbyssChannels.kt
core/plugin/.../ChannelPolicy.kt        # 白名单同集合（仅当 ADR 批准新域）
app/.../AbyssApplication.kt             # 装配新组件与开关
feature/settings/.../SettingsScreen.kt / SettingsRepository.kt / UpdateFailureSheet.kt
feature/plugins/.../MirrorSection.kt    # 展示吞吐 + 地域标签
tools/publish_release.py / validate_manifests.py / local_gate.sh / landmarks.txt
.github/workflows/auto-release.yml / release.yml / ci.yml
docs/UPDATE_CHANNEL.md、docs/abyss-specs/{DC-001,DC-002,UPD-005,UPD-006,UPD-007,UPD-009,N-UPD-001,QA-007,SPEC-INDEX}
docs/release-notes/v<版本>.md（每个发布批次一行一条，N-ENG-010 门禁）
```

### 8.2 跨仓协作

发布仓 `Abyss-Tools-Release`：`HOT_UPDATE.md` 增补 vcdiff 状态表与 mirrors.json 契约；三件套 + 新清单均由主仓 `publish_release.py` 经 `RELEASE_TOKEN`（最小权限，N-SEC-002）写入并原子签名；差分包资产双仓留存复用现有 `--mirror-to-repo` 通道。插件仓群 `abyss-plugin-*` 的数据补丁链不受影响（`ADR-011`），但其 `patches/index.json` 清单验签与镜像链同步受益于 P1。

## 9. 功能需求（FR）

| 编号 | 需求描述（原子、可验证） |
| --- | --- |
| FR-001 | 发布流水线必须产出与客户端 `VcdiffDecoder` 兼容的差分包，或按体积门禁诚实跳过；禁止写出无资产可用的补丁条目。 |
| FR-002 | `version.json.patch` 与 `patches.json[]` 的 `baseSha256` / `targetSha256` 必填且为 64 位 hex；缺失条目客户端跳过合成回退整包。 |
| FR-003 | 新增契约字段全部可选且不换 `schema`；旧客户端解析新清单、新客户端解析旧清单均不得失败。 |
| FR-004 | `mirrors.json` 必须带 detached 签名，验签失败/过期回退内置目录；默认不下发新下载域。 |
| FR-005 | 新增下载域必须同时登记 `FetchHostPolicy` 与 `ChannelPolicy` 白名单并经 `ADR-016`；运行时不得动态放行未登记 host。 |
| FR-006 | 一次检查更新的清单 GET 轮次 ≤ 2（并发批），且每份清单仍先验签后解析；签名失败整批 fail-closed。 |
| FR-007 | 镜像排序必须同时使用 TTFB、实测吞吐、成功率与地域粗判；下载完成后回写实测吞吐。 |
| FR-008 | 分片仅在「≥8 MiB + 206 + 单连接实测低于阈值 + 链路未跑满」时启用，分片数 ≤ 8；否则返回 SINGLE。 |
| FR-009 | 每段分片先验 `chunkSha256s[i]`，合并后仍强制整包 `sha256` 与 `sizeBytes` 校验；任一不符丢弃全部临时文件。 |
| FR-010 | `.part.meta` 记录内容身份；ETag / Last-Modified / assetSha256 任一不符即 RESTART；只认 206 才 APPEND。 |
| FR-011 | 摘要在下载流中增量计算；`verify_ms` 不得随资产体积线性增长（14MB 级 ≤ 300ms）。 |
| FR-012 | 决策优先级：直达增量 > 聚合直达 > BFS 多跳 > 整包；跨 N 版升级不得产生 N 次安装。 |
| FR-013 | 合成前校验基 APK 摘要、后校验目标 APK 摘要；任一失败删除产物并自动回退整包，不阻塞升级。 |
| FR-014 | 差分包压缩解压受 zip bomb 三重上限；`size(patch) > 0.25 × size(apk)` 时不得发布补丁。 |
| FR-015 | 预热默认关闭，仅 WiFi + 电量条件满足且用户显式开启时执行；绝不自动安装、不外传数据、不申请新权限。 |
| FR-016 | 五个 `update.fast.*` 开关任一关闭后，行为与旧链一致；旧链入口保留至少两个发布版本。 |
| FR-017 | `UpdateTracer` 输出 §1.2 全部指标；诊断导出默认脱敏、零外传。 |
| FR-018 | `validate_patch_channel.py` 与 `bench_update.py` 纳入 `local_gate.sh`，CI 与本地同一入口；门禁脚本自带 `--self-test`。 |
| FR-019 | 所有失败归类到 `UpdateFailureReason` 并给出人话建议；禁止静默吞错与假进度。 |
| FR-020 | 全部新逻辑保持 `core:update` 纯 JVM 可测边界，零 Android 依赖；不引入新第三方运行时库。 |

> 纪律：每条 FR 必须至少被一条 AC 或一个自动化用例覆盖；完整覆盖关系由 `QA-008 需求追溯矩阵` 与 spec-lint 登记校验。需求变更需同步更新本文件与对应的测试夹具（`src/test/resources` 为通道契约镜像）。

## 10. 验收标准（AC）与 FR↔AC 覆盖

| 编号 | 验收条件 | 覆盖 FR |
| --- | --- | --- |
| AC-001 | 发布仓出现一条真实差分包资产；`version.json.patch` 与 `patches.json` 字段一致且写后自检（含资产回读 SHA-256）通过。 | FR-001/002 |
| AC-002 | 篡改清单 1 字节 / 缺 `.minisig` / CRLF 归一化三种夹具均被拒；批量模式下无一份未验签清单被解析。 | FR-006/003 |
| AC-003 | 旧版清单（无新字段）在新客户端走旧链成功；新版清单在旧客户端解析成功（夹具双向兼容用例）。 | FR-003/004 |
| AC-004 | 「低 TTFB 低吞吐」镜像在评分中落后于「高 TTFB 高吞吐」；冷启动竞速首片 ≤ 1.5 s 完成选路；手动锁定优先。 | FR-007 |
| AC-005 | 7 MiB 资产 / 单连接跑满 / 服务端 200 三种场景规划器均返回 SINGLE；限速 + 206 场景返回 2/4/8 段且上限 8。 | FR-008 |
| AC-006 | 坏片只重下该片；合并后整包摘要不符时丢弃全部 `.part*` 与 `.meta`，无任何半截 APK 进入安装器。 | FR-009 |
| AC-007 | ETag 变更 / meta 损坏 / 416 / 回全量 200 四种夹具均 RESTART；内容身份一致时跨镜像 APPEND 成功。 | FR-010 |
| AC-008 | 流式摘要结果与 `Digests.sha256(file)` 逐字节一致；14 MB 夹具 `verify_ms ≤ 300 ms`（仿真口径）。 | FR-011 |
| AC-009 | v0.11.44 → v0.11.47 跨 3 版仿真只发生 1 次下载 + 1 次合成 + 1 次安装；无聚合包时 BFS 多跳结果正确。 | FR-012 |
| AC-010 | 基 APK 替换 / 合成产物篡改 / 缺 `baseSha256` 三种场景均回退整包并给出人话提示；升级不阻塞。 | FR-013/002/019 |
| AC-011 | 302 到外域、镜像投毒、超大差分包、压缩炸弹、未登记新域全部被拒；QA-006 安全回归全绿。 | FR-004/005/014 |
| AC-012 | 五个开关逐个关闭后，会话事件序列与旧链基线一致；`landmark_check` 地标通过。 | FR-016 |
| AC-013 | `bench_update.py` 产出前后对比报告：`T_check` P95、`R_eff`、`D_ratio`、`fallback_rate`、`verify_ms` 全项达标或有书面偏差说明。 | FR-017/018 |
| AC-014 | 预热关闭时不产生任何后台下载；开启且条件不满足时不下载；开启且条件满足时只下载不安装。 | FR-015 |
| AC-015 | `bash tools/local_gate.sh --jvm` 与 `./gradlew test` 全绿；`core:update` 新代码零 Android 依赖（ARC-008 静态检查）。 | FR-018/020 |

> 验收方法：纯 JVM 单测（`./gradlew test`）/ CI 门禁脚本 / 真机回归清单（Android 15 与 16 各一台）/ 通道清单校验 / `bench_update.py` 仿真基线，按单元性质择一或组合。

## 11. 依赖、风险与回滚

**依赖**：`N-UPD-001`（vcdiff 内核，本方案负责端到端接通）、`N-UPD-003`（可观测）、`N-SEC-001/002`（签名与 PAT）、`N-ENG-001/008/010/011`（门禁、Spec、发布说明、地标）、`DC-001/002/010`、`UPD-005/006/007/009`、`QA-007`、`ADR-008/011`、`SEC-002/004/009`；新增 `ADR-016`（条件式分片与动态镜像目录的信任边界裁决）。

| 风险 | 概率 | 处置 |
| --- | --- | --- |
| 基 APK 字节不一致（同源码重构建可能不同，`publish_release.py` NB-24 / `auto-release.yml` 已实证） | 中 | 基 APK 只取**已发布资产**且摘要必须等于上一版 `download.sha256`；不符即跳过差分、整包照发；绝不现场重建基包。 |
| 分片过多反而变慢 / GitHub 对并发 Range 限流 | 中 | 条件触发 + 自适应上限 8 + 单连接跑满分片器返回 SINGLE；退避与熔断；`bench_update.py` 前后对比做守门。 |
| 动态镜像清单被劫持 / 新域扩大攻击面 | 低 | 默认方案 A（只排序不下发域）；清单 detached 验签；新域必须 PR + 双白名单 + ADR；重定向落点复检不变。 |
| raw CDN 清单/签名缓存错配导致伪验签失败 | 中 | 清单与签名同缓存键策略；必要时改版本号化 URL；发布侧继续用 Contents API 强一致读。 |
| 聚合补丁组合爆炸 / 发布耗时上升 | 中 | 窗口 N=8 + 体积门禁 + `validate_patch_channel.py` 限制；超限只发逐跳链。 |
| 预热引发流量/电量投诉 | 低 | 默认关闭 + 仅 WiFi + 电量门槛 + 单版本单次 + 用户可随时清空缓存。 |
| 旧客户端不识别新字段 | 低 | `ignoreUnknownKeys` + 可选字段 + 双向兼容夹具（AC-003）。 |
| 旧链被误删导致无法回滚 | 低 | 开关保留两个发布版本；`landmark_check.py` 登记旧链入口；删除需 ADR。 |

**回滚路径**：开关一键回到旧链 → 发布侧停止写 `patch`（`version.json.patch=null`）→ 发布仓回滚三件套到上一签名版本（`N-UPD-002` 回滚纪律，需显式 breaking 标记）→ 已下载但未安装的缓存由 `clearCache()` 清理；任何回滚都不允许让已升级用户静默降级。

## 12. 未决问题、变更记录

### 12.1 待评审决策

1. **VCDIFF 生成器选型**：`VcdiffDecoder` 支持的指令子集需先做兼容性摸底；候选 open-vcdiff / xdelta3 / bsdiff+zstd（AOSP OTA 采用 bsdiff + ZSTD 缩减体积[citation:2]）。选型的硬判据是「产物能被仓内 `VcdiffDecoderTest` 夹具解码」。
2. **是否允许签名清单动态下发新下载域**（方案 B）：涉及 `ADR-008` 信任面解释，需单独 ADR 与安全评审；本文默认否决。
3. **聚合窗口 N 与体积阈值 0.25**：由 P0 真实基线标定，标定前为设计初值。
4. **分片阈值（8 MiB / 500 KB/s）与最大段数 8**：同真实网络 A/B 后固化。
5. **与 `N-UPD-002` 灰度通道叠加**：beta 通道是否需要独立差分链与 `channel` 字段判定。
6. **预热默认策略**：是否对 WiFi + 充电场景默认开启（隐私与流量取舍）。

### 12.2 变更记录

| 版本 | 日期 | 说明 |
| --- | --- | --- |
| 0.1 | 2026-12-07 | 基于 main 源码快照（v0.11.46 / versionCode 120，913 文件）完成全面设计；状态「设计完成 · 待评审」，未改运行时代码。 |
| 0.2 | 2026-12-07 | P0–P4 单批实现：埋点扩展（7 Phase + 8 extra + summary 指标）；`getSignedBatch` 并发验签 + KDoc 漂移收口；`MirrorHealthStore` 健康分/竞速/回写 + 缺省序修正（race 开关内）；`ResumeMeta`（abyss-resume-v1 内容身份决策表）；`OkHttpTransport.downloadWithDigest` 流式摘要；`FastDownloadPlanner` + `ChunkedDownloader`（64KiB 探测 + 2/4/8 段 + 坏片只重下）；`MirrorIndexModels`（abyss-mirror-index-v1，方案 A 只排序不下发域）；`make_vcdiff.py`（xdelta3 同源 + 回读自验 + 体积门禁）+ `publish_release.py` 差分资产/聚合补丁 + 双工作流接线；`validate_patch_channel.py` 入 local_gate [15/15]；`bench_update.py` 仿真基线（CI 产物）；五个 `update.fast.*` 开关（默认全关 = 旧链，FR-016）；预热 `PrefetchScheduler`（默认关）。差分生成器选型落地为 xdelta3（`VcdiffDecoderTest` 夹具同源，未决问题 1 收口：zstd 弃用 —— 客户端解码器仅支持 xdelta3 LZMA 二级压缩）。 |
| 0.3 | 2026-12-07 | 发布侧热修：`publish_release.py` 聚合窗口**淘汰 toTag 漂移**的旧聚合（0.2 只按 fromTag 去重 —— v0.11.52 发布时 `aggregates[v0.11.50].toTag ≠ latestTag` 写后自检必炸，主仓镜像与 tag 被阻断；聚合直达语义 FR-012 下未随本版重建的窗口无真实差分资产，按 FR-001 一律淘汰）。v0.11.52 通道产物已完整落发布仓（APK/差分/三件套签名），主仓镜像由 v0.11.53 补齐。 |
| 0.4 | 2026-12-10 | **P0 硬卡死事故修复（用户实测反馈：v0.11.89 → v0.11.91 升级失败「APK 版本（164）与通道声明（165）不一致」）**。根因三叠：① 发布节奏（90→91 间隔 15 分钟）把用户落在 N-2 基座；② 旧链 BFS 只取首跳，合成 N-1 中间产物；③ 装前期望门禁（`InstallExpectation`）钉最新版 versionCode → 首跳必拒，且该失败无整包回退 —— 跨版本用户永久卡死。修复（三面）：**客户端** `resolvePatchChain` 改返回全链路径（`Available.patchChain`），`UpdateManager.downloadAndSynthesizeChain` 逐跳一次合成到终态（每跳双重摘要校验 + 终态与通道整包摘要复核 + 中间产物清理），设置页自更新流沿链合成；**兑底**：`InstallExpectationViolation` 类型化 —— 装前版本不一致自动回退整包下载，不再死胡同；**发布侧**：`auto-release.yml` delta 步为最近 3 个历史基座各生成 base→N 聚合差分（extras.list），`publish_release.py --extra-patch-list` 校验后上传并把聚合腿同时写进 `patches[]`（旧客户端 BFS 单跳逃生）与 `aggregates[]`（delta 聚合直达），写后自检新增本版条目 base/target 摘要齐全门禁（FR-002）。验证：UpdateCheckerTest 新增 5 例（全路径 / 聚合腿最短路 / 两跳真差分链式合成 / 中间跳篡改失败清理 / 空链旧清单拒绝）+ 通道契约夹具补聚合腿镜像。状态：已实施。 |
| 0.6 | 2026-12-11 | **v3 实验全量下线裁决（用户指令：「下载速度还没之前快，恢复之前的下载方式，实验性内容直接不要了」）**。五条加速实验链与 v2 AUTO 内置化**整体移除**：① batch（getSignedBatch 批量并发验签 + 逐份回退事件）删除，检查链回退逐份验签拉取；② race（MirrorHealthStore 健康分 / raceEnabled / localRegion / RemoteMirrorIndex 远端镜像目录消费）删除，择镜回退目录序 + probeCache 延迟升序 + 失败冷却（NB-1 探测修复保留）；③ chunk（ChunkedDownloader / FastDownloadPlanner / downloadRange / 清单 chunkSize·chunkSha256s 字段）删除，回退单连接 `.part` 断点续传；④ delta（aggregates 聚合直达消费与字段）删除，跨版本链回 BFS 全链（发布侧写入 patches[] 的聚合腿同构天然被 BFS 最短路消费，无需客户端专用逻辑）；⑤ prefetch（PrefetchScheduler / AbyssApplication 条件读取器 / 仪表盘与设置页 prefetchBest 接线）删除，回退用户显式点击才下载；⑥ 流式摘要（downloadWithDigest / RESUME_STALE / SLOW_LINK / CHUNK_VERIFY_FAILED 实验失败分类）删除，校验回退全盘 SHA-256。实验链九处地标显式下线；`AutoUpdateBuiltInTest` / `UpdateCheckerFastTest` 等实验单测删除；`bench_update.py` 与其 CI 仿真步骤下线。**保留（与速度实验无关）**：0.4 P0 硬卡死根治（patchChain 全路径 + downloadAndSynthesizeChain 一次合成到终态 + 期望违约回退闩，UpdateEngineTest 全链用例钉死）与发布侧差分链（make_vcdiff / publish_release 聚合腿 ——客户端 ignoreUnknownKeys 前向兼容停读）、validate_patch_channel 契约门禁。下载行为 = v0.11.49 基线（单连接断点续传 + 整包缓存命中秒回 + 跨版本链一次合成）。状态：已实施。 |
| 0.5 | 2026-12-11 | **v2 内置化（用户指令：「将更新加速等实验性功能内置到补丁更新里，每次更新自动检测最佳下载方案」）**。五个 `update.fast.*` 实验开关与设置页「更新加速（实验，默认关闭）」卡片全量删除（FR-016 就地修订）；加速链装配侧恒注入 `UpdateFastFlags.AUTO`（新哨兵，五链常开）：① batch 常开 + 传输层失败自动回退逐份验签拉取（验签失败不被兑底掩盖，fail-closed 不降）；② race 常开（`MirrorRouter.raceEnabled = { true }`，每次下载健康分自动择优）；③ chunk 入口仅保留体积门槛（≥ 8 MiB，不再要求清单声明 chunkSize —— 未声明时用默认分片大小，分片摘要为空 → 整包级 SHA-256 终局校验），是否真分片由 64 KiB 探测片实测吞吐自动裁决，选型结果落诊断事件 `autoScheme`（可观测）；④ delta 常开（聚合直达 = 下载量最小方案优先）；⑤ prefetch 内置（WiFi/电量门槛自动判定，Android 条件读取器进程级安装于 `AbyssApplication`；`PrefetchScheduler.prefetchBest` 方案自动检测：补丁链优先预热（`downloadPatch` 新增缓存命中秒回 + 坏缓存自愈）→ 无链才预热整包；设置页与仪表盘启动自动检查两路均接线）。单测新增 `AutoUpdateBuiltInTest`（AUTO 哨兵 / 批量回退 / 验签不放松 / 补丁缓存秒回 / 分片自动检测 / 预热方案检测六组）；`UPDATE_CHANNEL.md` 同步。状态：已实施。 |

---

## 附录 A · 现状证据索引（可复核）

| 结论 | 文件 |
| --- | --- |
| 差分链未接通（patch=null、patches 只滚 latestTag） | `tools/publish_release.py` L397–436；`N-UPD-001`；`DC-002`；`ADR-011` |
| 串行清单验签 | `core/update/.../SignedHttpTransport.kt` L42–80 |
| 镜像目录与缺省序 | `core/common/.../MirrorCatalog.kt` L79–137 |
| 热路径不探测 / 冷却 / 逐镜回退 | `core/update/.../MirrorRouter.kt` L60–110、L206–241 |
| 只测 TTFB | `core/update/.../MirrorLatencyProbe.kt` L65–88 |
| 单连接下载 / 后置校验 | `core/update/.../HttpTransport.kt` L92–195；`Digests.kt`；`UpdateManager.kt` L121–140 |
| 跨版本 BFS 第一跳 | `core/update/.../UpdateChecker.kt` L104–145 |
| 设置页增量优先与回退整包 | `feature/settings/.../SettingsScreen.kt` L1374–1455 |
| 装配点（一处注入全链路生效） | `app/.../AbyssApplication.kt` L162–174、L270–282 |
| 自动发版 / 双仓资产 | `.github/workflows/auto-release.yml`；`release.yml` |
| CI 与本地同源门禁 | `.github/workflows/ci.yml` L179–237；`tools/local_gate.sh` |
| 规格登记与格式门禁 | `docs/abyss-specs/SPEC-INDEX.md`；`tools/spec_lint.py` |

## 附录 B · 现状 vs 目标时序对照

```
现状：  [清单①][签名②][补丁索引③][索引签名④] → [单连接整包 14MB] → [全盘哈希] → 安装
目标：  [清单+签名+镜像目录 并发一轮] → [竞速选路] → [差分包 ~1-3MB / 条件分片]
        → [边下边算 + 分片摘要 + 整包摘要] → [合成+双摘要] → 安装
        任一失败：坏片重下 → 整包回退 → 人话报错（fail-closed）
```

## 附录 C · 参考

- AOSP《缩减 OTA 大小》：bsdiff 差分 + ZSTD 压缩减少 OTA 包体积 — https://source.android.google.cn/devices/tech/ota/reduce_size
- GitHub Release 下载加速实践：多段 Range 并发 + SHA-256 闭环校验；「单连接已跑满时 16 段反而 0.72×，单连接被限速时 6.3×」的实测结论 — https://github.com 社区项目 `github-release-download-acceleration`
- GitHub Release 多线路 / Range 透传 / 边缘缓存实践 — https://developer.aliyun.com/article/1767403
- 仓内：`docs/UPDATE_CHANNEL.md`、`docs/SECURITY.md`、`docs/abyss-specs/深渊工具_整体增强方案.md`、`SPEC-INDEX.md` 及 §11 所列全部规格。
