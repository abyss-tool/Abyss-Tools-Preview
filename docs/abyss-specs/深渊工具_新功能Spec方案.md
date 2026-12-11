# 深渊工具 · 新功能 Spec 方案

> **基线**：仓库快照 `v0.11.39 / versionCode 113`（`Abyss-Tools-Release/version.json`，`publishedAt 2026-12-06T19:24:18Z`）；编制日期 2026-12-07。
> **研究口径**：① 已克隆并逐文件核对 `github.com/abyss-tool` 组织下的主开发仓、发布仓、插件中心与三个引擎级插件仓；② 对标「幻.实验室」「游龙工具」及 GitHub 上 Android 生态的知名开源项目；③ Android 开发者官网与 Google Play 政策原文；④ 结合仓库既有 269 份规格、`ADR` 决策与 12 步本地门禁，为深渊工具**增加新功能**并给出可直接拆单的 Spec。
> **一句话结论**：这个项目的框架、信任链与工程纪律已经成熟，真正值得加的不是第 29 个工具页，而是**一层「场景化能力」+ 一次「合规债务清算」**；本方案给出 8 份新规格，其中 3 份建议立刻启动。

---

## 0. 结论先行

- **判断**：`Abyss-Tools` 现有 31 个 Gradle 模块、28 条 `ToolDef`、269 份已登记规格、12 步本地门禁、Ed25519 清单验签 + 同签名 + 发布者指纹三层信任链，`SHL-009` 生效态断言层已经把「命令下发成功 ≠ 系统接受」写进类型系统。继续横向堆功能页的边际收益很低；缺口集中在三处：**场景化/配置化的能力编排**、**可信的内容分发（脚本与规则）**、**与 Android 官方政策相冲突的历史能力（无障碍代点）**。
- **建议优先启动的 3 项**：
  1. `N-SCR-001` 签名脚本/规则仓库与沙盒预演 —— 复用已落地的 `.minisig` + `abyss-patch-v1` + `ScriptLab`，投入小、感知强，且直接对标幻.实验室的云端脚本库；
  2. `N-POL-001` 权限策略模板与条件自动切换 —— 复用 `N-BP-002` 触发器总线 + `FEAT-020` 授权总管 + `VerifiedAction` 回滚，同时把「代点」从无障碍迁走；
  3. `N-VIZ-001` 设备健康时间线与本地遥测 —— 纯本地、零授权、零外传，补齐幻.实验室/游龙工具都有的数据可视化短板。
- **关键数字**：组织 21 个公开仓库（本次成功浅克隆 6 个，`Abyss-Tools-Preview` 因 I/O 错误未取到，GitHub REST API 触发匿名限流）；主仓 31 模块；三个引擎级插件仓已分别有 **26 / 36 / 58 个 Kotlin 文件**（`app-builder` / `virus-guard` / `linux`），不再是「零实现骨架」；`AndroidManifest.xml` 中 **5 个前台服务 + 2 个开机广播接收器，`foregroundServiceType` 出现 0 次**；`tools/local_gate.sh` 实际 `echo` 为 **12 步**，文件头注释仍写 `[1/9]…[9/9]`。
- **最重要的限定**：幻.实验室与游龙工具是**闭源国产系统工具**，公开资料来自百科、下载站与教程页，本次为**功能对标而非源码级参考**；凡涉及它们内部实现的说法一律不写入 FR。Android 官规中「非无障碍用途不得用 AccessibilityService 自主发起/规划/执行操作」「远程动态代码加载多违反 Play 政策」是硬红线，必须落到验收条件，而不是写进「注意事项」。

---

## 1. 研究口径与证据边界

### 1.1 克隆与核对范围

| 仓库 | 角色 | 结果 | 主要核对内容 |
| --- | --- | --- | --- |
| `Abyss-Tools` | 开发主仓 | ✅ 浅克隆成功（832 文件） | `README.md` / `AGENTS.md` / `settings.gradle.kts` / `docs/` / `core/` / `feature/` / `tools/` / `app/src/main/AndroidManifest.xml` |
| `Abyss-Tools-Release` | 发布仓 | ✅ 成功（15 文件） | `version.json` / `patches.json` / `changelog.json` / `HOT_UPDATE.md` / `validate-manifests.yml` |
| `Abyss-Plugins` | 插件中心 | ✅ 成功（12 文件） | `plugins.json`（`abyss-plugin-index-v1`，`hubVersion 0.4.0`） |
| `abyss-plugin-app-builder` | 引擎级插件 | ✅ 成功（56 文件 / 26 个 `.kt`） | `plugin.json v2` 的 `depends linux-runtime-v1` |
| `abyss-plugin-virus-guard` | 引擎级插件 | ✅ 成功（63 文件 / 36 个 `.kt`） | `shizuku.ownAuth` 独立授权声明 |
| `abyss-plugin-linux` | 运行时底座 | ✅ 成功（115 文件 / 58 个 `.kt`） | `provides linux-runtime-v1` / 双执行域 |
| `Abyss-Tools-Preview` | 孵化仓 `:core:preview` | ❌ 两次克隆均 `cannot pread pack file: Input/output error` | 仅依据主仓 README 与 `SPEC-INDEX` 描述，标注为「未实测」 |
| 组织仓库列表 API | `api.github.com/orgs/abyss-tool/repos` | ⚠️ 匿名限流（`API rate limit exceeded`） | 以用户提供的组织页快照（21 仓库）+ 主仓 README「组织仓库矩阵」交叉核对 |

> 组织页不是可 `git clone` 的 Git 仓库，因此「克隆 https://github.com/abyss-tool」按「克隆该组织下的仓库」执行；本报告所有「现状锚点」均来自上述已克隆文件，不来自推测。

### 1.2 对标资料可信度分级

| 来源 | 类型 | 可信度 | 用法 |
| --- | --- | --- | --- |
| 幻.实验室（包名 `com.itos.shellbox`，厂商 Itos初号机） | 百科/下载站/教程页 | 中低，且**非开源** | 只提取「产品具备哪些用户可见能力」，不推断实现、不引用为代码参考 |
| 游龙工具 / 游龙工具箱 | 百科/下载站/Shizuku 配对教程 | 中低，且**非开源** | 同上；其 Shizuku 激活流程可与官方 Shizuku 资料互证 |
| Shizuku / Termux / App Manager / LibChecker / nowinandroid / Tasker / MacroDroid | GitHub 开源或官方示例 | 高（公开特性） | 提炼可迁移的工程模式：per-app 授权、可撤销操作、规则库与 APK 分离、触发器总线 |
| Android Developers 中文站、Google Play 帮助中心 | 官方一手 | 极高 | 作为 FR/AC 的硬约束来源 |
| GitHub Actions Android CI/CD 实践文章 | 二手工程文章 | 中 | 只用于与仓库已落地流水线做对照，不作为改造依据 |

> 用户把幻.实验室、游龙工具称作「GitHub 顶级项目」；公开检索未发现与之对应的开源仓库，二者均为闭源分发。本报告据此补入真正的 GitHub 开源标杆，并把闭源工具降级为「功能对标」。凡本报告标注 **[推断]** 的结论，落代码前必须以官方页面或真机复测复核。

### 1.3 已取到的 Android 官方一手资料

- `developer.android.google.cn/topic/architecture` 应用架构指南；`.../topic/architecture/recommendations` 架构建议（明确数据层、UDF、AAC ViewModel、单 Activity + Navigation 3、Compose、ViewModel 不持有生命周期引用）。
- `developer.android.google.cn/privacy-and-security/risks/dynamic-code-loading` 动态代码加载（中/英）：远程 DCL 多违反 Google Play 政策；缓解为「避免 DCL / 可信来源（内部存储或分区存储）/ 加载前完整性校验且哈希安全保存」。
- Google Play 帮助「使用 AccessibilityService API」「敏感信息访问权限和 API」「恶意软件（后门程序）」：无障碍工具须以辅助残障人士为主要用途；自动化、清理、监控、密码管理、启动器不算无障碍工具；不得用 Accessibility API 自主发起、规划和执行操作或规避平台安全控制；动态加载代码执行有害操作按后门程序处理。
- `.../develop/background-work/services/fgs/changes` 前台服务变更：Android 16 起 FGS 启动的后台作业受运行时配额、`BOOT_COMPLETED` FGS 不再允许启动某些 FGS、`SYSTEM_ALERT_WINDOW` 应用仅在有可见叠加窗口或满足豁免时才能从后台启动 FGS；Android 14（targetSdk 34+）必须声明 FGS 类型与权限。
- Android 16「行为变更：所有应用」：JobScheduler 配额优化（活跃待机桶开始强制配额；前台启动转后台仍受配额；与 FGS 同时执行也受配额），建议 `JobScheduler#getPendingJobReasonsHistory` / `WorkInfo.getStopReason()`。
- `.../guide/playcore/feature-delivery` 与「有关按需分发的用户体验最佳做法」：安装时/按需/条件分发；>150MB 模块下载前需征得用户同意并先说明价值；下载安装应在后台进行；模块可卸载。
- Google Play In-app updates：flexible 流程（后台下载 + 状态监控 + 用户决定安装）。
- 核心应用质量指南：组件显式 `android:exported`、显式 Intent、自定义权限 `signature` 保护级、网络流量 SSL。

---

## 2. 仓库现状快照（v0.11.39）

| 维度 | 实测值 | 证据路径 |
| --- | --- | --- |
| 版本 | `0.11.39` / `versionCode 113` / `tag v0.11.39` | `Abyss-Tools-Release/version.json`；`core/common/.../AppInfo.kt` 为单一事实源 |
| 工具链 | Kotlin 2.3.21 / AGP 9.1.1 / Gradle 9.3.1 / Compose BOM 2026.12.00 / JDK 17 / compileSdk 37 / minSdk 26 / **targetSdk 28** | `README.md` 徽章；`AGENTS.md`；`settings.gradle.kts` JDK 前置检查 |
| 形态 | ADR-001 三分法：25 个 `BUILT_IN` + 3 个 `PLUGIN` + 框架轻壳；31 个 Gradle 模块 | `settings.gradle.kts` 逐条 `include()`；`core/common/.../ToolCatalog.kt` |
| 导航 | 四 tab（仪表盘/功能/插件/设置）+ 自维护可序列化返回栈（ADR-005），不引 navigation-compose | `docs/ARCHITECTURE.md`；`FEAT-034` |
| 权限模型 | `ARC-011` 能力集合 + 偏序判定 + 五档派生；`ToolAccess.required` / `modes` 功能级门禁（`FEAT-039`） | `ToolCatalog.kt`（10 分类 / 28 条 `ToolDef`） |
| 执行层 | `ShellGateway` → `ShizukuShell`（uid 2000 shell）；`ShizukuCommands.requireSafeToken` + `shellQuote`；1MB 流上限 / 30s 看门狗 | `core/shell/*`；`docs/SECURITY.md` |
| 生效态断言 | `VerifiedAction(apply/verify/rollback)` + `EffectScope` + `EffectState`（Applied / Reverted / Blocked / ProfileOnly）+ `ActionRunner` | `core/shell/VerifiedAction.kt`、`ActionRunner.kt`、`EffectStateStore.kt`；静态门禁 `tools/verified_action_guard.py` |
| 更新链 | `SignedHttpTransport` 先验 `.minisig` 再解析；`MirrorRouter` 镜像只做通路；SHA-256 强制 + 域白名单 + 同签名 + `PublisherSignatures.PINNED_SHA256` | `core/update/*`；`docs/UPDATE_CHANNEL.md`；`docs/SECURITY.md` |
| 数据补丁 | `abyss-patch-v1`：路径穿越 / zip 炸弹 / 根白名单三重门 + 备份 → 应用 → 失败回滚 | `core/update/PatchEngine.kt`；`docs/UPDATE_CHANNEL.md` |
| 插件框架 | `HOST_API v2`、`PluginBroker` / `CapabilityBinder` / `DependencyResolver` / `SessionGrantIssuer`（`GRANT_TTL_MAX_SEC=300`）、`ChannelPolicy` | `core/plugin/*`；`docs/PLUGIN_SDK.md`；`plugin-sdk/plugin-api/PluginContract.kt` |
| 发布链 | 双仓 `auto-release.yml`；`versionCode` 单调门禁 + 写后回读自验；secrets 最小权限矩阵 | `README.md`；`docs/SECURITY.md`；`Abyss-Tools-Release/HOT_UPDATE.md` |
| 门禁 | `tools/local_gate.sh` 实际 12 步：`validate_manifests` / `validate_appinfo` / `spec_lint` / `ui_text_budget` / `validate_release_notes` / 语言门禁 / 门禁自测 / `landmark_check` / `verified_action_guard` / `ui_token_lint` / `ui_state_matrix` / `ui_contrast_lint` | `tools/local_gate.sh` |
| 规格体系 | `docs/abyss-specs/` 11 个域 + `SPEC-INDEX.md` 登记 269 份；`spec_lint.py` 编号正则 `(?:SRS|ARC|CORE|UPD|PLG|SHL|SDK|INS|FEAT|HUB|N-[A-Z]+|SEC|DC|QA|ADR|LIN|APP|ENG|PLAN|SRV|RM)-\d{3}` | `tools/spec_lint.py`；`SPEC-INDEX.md` |

**必须继承的纪律**（写进每一份新 Spec 的「目标与范围」）：fail-closed（ADR-007）、`UiState` 三态（ARC-007）、`core:*` 纯 JVM（ADR-006）、手动 DI（ADR-004）、运行时 URL 白名单（`FetchHostPolicy` / `ChannelPolicy`）、版本比较只用 `SemVer`、玻璃 API 只经 `core:designsystem/glass`、UI 文案中文、Conventional Commits + 中文描述、所有系统写入走 `VerifiedAction`。

---

## 3. Gap 分析

### 3.1 已实现 / 仍规划中（以 `SPEC-INDEX.md` 2026-12-06 状态为准）

- **已实现**：`FEAT-001~044`（系统控制中心五页签与性能页签、伪装四件套、组件银河四桌面组件、隐私与管控四面板、深渊护盾、Provider 探测、Mono 主题 `ARC-012` / 个性化背景 `ARC-013`）、`N-TERM-001`、`N-BP-001/002`、`N-DO-001`、`N-ICON-001`、`N-BAT-001`、`N-PRV-001`、`N-VIR-001/002/003/006`、`N-APP-001/002/003`、`N-SEC-001/002`、`N-UPD-003`、`N-ENG-001/008/009/010/011`、`N-EXP-003/006`、`N-UI-001`、`SHL-006~009`。
- **仍规划中**：`N-TERM-002`（本地 PTY/bootstrap）、`N-PY-001`、`N-PLG-001/002/003`、`N-SBX-001`、`N-WEB-001`、`N-CODE-001`、`N-NET-001`、`N-MEDIA-001`、`N-TIME-001`、`N-UPD-001/002`、`N-SEC-003`、`N-CMP-001/002/003`、`N-ENG-002~007`、`N-EXP-001/002/004/005`、`N-LANG-003~007`、`N-APP-004~009`、`N-VIR-004/005`、`N-VM-001~005`。
- **本方案的定位**：不重复上述 Phase 1b–4 的拆单，而是在其之上补「对标后新增的能力层」；与 `N-EXP-002`、`N-PLG-001`、`N-CMP-002` 等既有编号是**接续/落地**关系，不是另起一套。

### 3.2 文档漂移（落代码前必须先修，否则 Spec 会对不上现实）

| # | 漂移 | 实测 | 建议处置 |
| --- | --- | --- | --- |
| D-1 | 发布仓 `HOT_UPDATE.md` 第 72 行仍写 `N-UPD-001 vcdiff`「⏳ 规划、未实现、本手册不虚标」 | 主仓 `core/update/VcdiffDecoder.kt` / `VcdiffPatchApplier.kt` 及 `VcdiffDecoderTest` / `VcdiffPatchApplierTest` 均存在；`Abyss-Tools-Release/patches.json` 的 `patches: []`、`latestTag v0.11.39` | 定性为**「内核已有、端到端通道未接通」**；补一份 `N-UPD-001` 收口 Spec（生成差分包 → 基 APK 摘要校验 → 合成 → 目标 APK 摘要复校 → 失败回退整包），并同步 `HOT_UPDATE.md` 对齐状态表 |
| D-2 | `SPEC-INDEX` 的 `HUB-011/012/013` 写「仅骨架，无实现代码」 | 三个插件仓 26 / 36 / 58 个 `.kt`；`plugins.json` 中 `app-builder` 已有真实 `apk.url/sizeBytes/sha256`（v0.2.0 产物），`plugin.json` 版本已到 0.3.0 / 0.4.0 | 标注「**待逐仓复核**」，禁止在新 Spec 中沿用「零实现」表述；由 `tools/audit_archived_repos.py` 同款思路补一次插件仓实现度盘点 |
| D-3 | `tools/local_gate.sh` 文件头注释为 `[1/9]…[9/9]`，README 也写「九步 Python 门禁」 | 实际 `echo` 为 `[1/12]…[12/12]`，新增 `ui_token_lint` / `ui_state_matrix` / `ui_contrast_lint` | 修注释与 README，避免贡献者按 9 步自查漏跑 3 步 |
| D-4 | `README.md` 路线图把 `N-BP-001`、`N-ICON-001`、`N-DO-001` 列在 Phase 2/4「⬜」 | `SPEC-INDEX` 已标「提前落地」 | 路线图勾选状态与 `SPEC-INDEX` 单一事实源对齐 |

### 3.3 合规债务（最高优先级的非功能性缺口）

`ToolCatalog.kt` 中 `ID_TASK_BLUEPRINT` 的「自动确认」与 `ID_AUTOMATION` 的「代点」模式依赖 `Capability.ACCESSIBILITY`；`app/src/main/kotlin/com/abyss/tools/privilege/AbyssAccessibilityService.kt` 已实现 `dispatchGesture` 手势代点与前台包名感知，`res/xml/accessibility_service_config.xml` 显式 `android:isAccessibilityTool="false"` 且声明「不读屏、不取窗口内容」。**如实声明值得肯定，但用途本身与 Google Play 政策冲突**：官方明确「自动化工具不属于无障碍工具」「Accessibility API 并非为自主发起、规划和执行操作而设计，应用也不得请求使用该 API 实现这些用途」。仓库经 GitHub Releases 侧载、不受商店下架约束，但：① 未来若分发渠道变化即成阻断项；② 新版平台对非无障碍用途的无障碍服务持续收紧 **[推断，待以官方页面复核]**；③ `dispatchGesture` 的「返回 true 仅代表系统接受手势，不代表已完成」与 `SHL-009` 的生效态断言语义相冲突。→ 由 `N-ACC-001` 承接降级。

### 3.4 平台适配债务

`AndroidManifest.xml` 有 5 个前台服务（`LocationSpoofService` / `BatteryGuardService` / `SignalOverlayService` / `GuardTriggerService` / `GuardOverlayService`）+ `GuardSentinelService`（`:shield` 独立进程）+ `GuardBootReceiver`（`BOOT_COMPLETED` / `LOCKED_BOOT_COMPLETED` / `MY_PACKAGE_REPLACED`）+ `DisguiseBootReceiver`，**`foregroundServiceType` 出现 0 次**。当前 `targetSdk 28` 不触发 Android 14 的类型强制，但 Android 16 的 FGS 后台作业配额、`BOOT_COMPLETED` FGS 限制、`SYSTEM_ALERT_WINDOW` 后台启动 FGS 收紧对所有应用生效。→ 新功能一律不得再加常驻 FGS 与开机自启 FGS；存量由 `N-CMP-002` 统一治理。

---

## 4. 对标研究与官规约束矩阵

### 4.1 幻.实验室（功能对标，非源码）

公开资料可归纳的用户可见能力：Shizuku 授权突破权限限制、针对 MIUI / OriginOS 的场景化性能调控（CPU 频率 / GPU 渲染优先级 / 内存分配）、日常/平衡/游戏场景模式、**权限模板与自动化规则**（社交、支付类应用预设最小权限，按时间/位置等条件切换）、**脚本本地导入 + 云端脚本库**（搜索、下载、上传、脚本沙盒）、ADB 调试与日志抓取、系统配置文件备份恢复、通知关键词过滤与会议模式自动静音、设备参数与耗电趋势可视化、局域网多设备协同、**静默安装与批量迁移**。

→ 与深渊工具重合：`Shizuku 工具箱`、`系统控制中心性能页签`、`任务蓝图/触发器总线`、`脚本实验室`、`备份迁移`。**不重合且值得补**：可信脚本/规则仓库、权限策略模板、设备健康时间线、多设备协同。

### 4.2 游龙工具（功能对标，非源码）

公开资料：免 Root，需先单独激活 Shizuku 服务并在授权列表加入本应用（Android 11+ 可无线调试自启动）；智能内存回收、WiFi 增强调校；手游辅助以**分层式参数面板**（画面渲染 / 性能调度 / 悬浮控件相互独立）、**多套配置档**、**修改后本地预览**、**性能控温**、自动识别已装游戏并套用模板为卖点。

→ 值得迁移的是**交互范式**（配置档 + 分层面板 + 改前预览 + 可回退），不是「游戏参数修改」本身；后者涉及修改第三方应用运行状态，本方案明确不做。

### 4.3 GitHub 开源标杆（可迁移的工程模式）

| 项目 | 可迁移点 | 落到本方案 |
| --- | --- | --- |
| Shizuku (RikkaApps) | per-app 授权、Binder 层 UID 校验、UserService、`getUid()` 能力探测；本质是「ADB shell 能力子集」而非 root | `N-ACC-001`、`N-POL-001` 的能力探测与降级链 |
| Termux | 自包含 bootstrap / PTY 执行域；`targetSdk 28` 的同一工程判断（W^X） | 佐证 `ADR-003` 不升 target；`N-DCL-001` 的执行域隔离 |
| App Manager | 全命令执行 + APK 提取 + 权限管理 + **每一步可撤销** | `N-EXP-002` 撤销中心、`N-POL-001` 回滚 |
| LibChecker | **规则库与 APK 分离分发**、社区规则数据、快照对比 | `N-SCR-001` 签名规则仓库、`DC-014` |
| nowinandroid | 分层 / UDF / 模块化 / 可测试基线 | 见 §4.5 第 1 条：保留仓库 ADR，吸收分层与 UDF 纪律 |
| Tasker / MacroDroid | 触发器 + 条件 + 动作链 + 运行日志 | `N-POL-001` 直接复用已落地的 `N-BP-002` 触发器总线 |

### 4.4 迁移矩阵

| 对标能力 | 是否迁移 | 理由 |
| --- | --- | --- |
| 场景配置档 / 分层参数面板 / 改前本地预览 / 温控可视化 | ✅ | 纯 UI + 已存在的 `settings`/`device_config` 指令面，风险可控 |
| 云端脚本库 / 在线规则库 | ✅ 但加固 | 必须 `.minisig` 验签 + 静态扫描 + 沙盒预演 + 用户显式导入 + 默认关闭自动执行 |
| 权限模板与条件自动切换 | ✅ | 复用 `FEAT-020` + `N-BP-002` + `VerifiedAction`，且可替代无障碍代点 |
| 设备健康可视化 | ✅ | 纯本地、零外传，符合 `SEC-009` 数据最小化 |
| 局域网多设备协同 | ⚠️ 延后 M4 | 攻击面最大；需配对码 + mTLS + 默认关闭 + 只读优先 + 全量审计 |
| 通知关键词过滤 / 自动静音 | ❌ 本轮不做 | 需 `NotificationListenerService` 或无障碍读通知，隐私与政策风险高，收益低于成本 |
| 静默安装 / 批量卸载（无用户确认） | ❌ 不做 | 与 `SEC-010` 高危动作确认、`PackageInstaller` 用户确认页转发纪律冲突；改为「批量队列 + 逐项确认 + 可撤销」 |
| 游戏辅助参数修改 / 改第三方应用运行态 | ❌ 不做 | 越界，且不属于系统工具定位 |
| 绕过系统限制的 Hook / 无障碍滥用 / 远程任意代码 | ❌ 明确禁止 | 官方政策与 `ADR-007` fail-closed 红线 |

### 4.5 安卓官规 → 新 Spec 的 FR/AC 落点

| # | 官方约束 | 落点 |
| --- | --- | --- |
| 1 | 架构建议：明确数据层、UDF、AAC ViewModel、单 Activity + Navigation 3、Compose、ViewModel 不持有 Context | 全部新 Spec 的「目标与范围」：保留 `ADR-005` 自维护返回栈与 `ADR-004` 手动 DI（侧载 + 31 模块 + 已序列化返回栈，替换成本高于收益），但新增模块一律 `UiState` 三态、界面层不持有 `Context`、业务逻辑下沉纯 JVM 模块；不引 Navigation 3 / Hilt |
| 2 | 动态代码加载：远程 DCL 多违反 Play 政策；代码存内部存储/分区存储；加载前完整性校验且哈希安全保存 | `N-SCR-001`（脚本按 DCL 同等等级）、`N-DCL-001`（`N-PLG-001` 前置加固）、`SEC-011` |
| 3 | 无障碍服务政策：自动化/清理/监控不算无障碍工具；不得自主发起/规划/执行操作 | `N-ACC-001`、`N-POL-001`；`ToolCatalog.kt` 的 `ACCESSIBILITY` 能力降级 |
| 4 | Android 16 JobScheduler 配额 / FGS 后台启动限制 / BOOT_COMPLETED FGS / SYSTEM_ALERT_WINDOW 收紧；Android 14 FGS 类型化 | 全部新 Spec「失败语义」：定时走 WorkManager + 用户发起的数据传输作业，禁止新增常驻 FGS 与开机自启 FGS；`N-CMP-002` 治理存量 5 个 FGS |
| 5 | Shizuku = uid 2000 shell 非 root；能力随版本/OEM 变化；`getUid()` / `checkPermission` 探测；UserService 才有 `java.io.File` 视图 | 所有涉及写入的 Spec：`探测 → 下发 → 读回断言（VerifiedAction）→ 降级 → 人话错误`；`EffectScope` 显式标注失效条件 |
| 6 | Play Feature Delivery：按需/安装时/条件分发、>150MB 先说明价值、后台下载、可卸载模块 | `N-SCR-001` 规则包 UX；**不引入 App Bundle**（侧载单 APK），只迁移 UX 纪律 |
| 7 | In-App Update flexible：后台下载 + 状态监控 + 用户决定安装 | `N-SCR-001` 下载交互；不引入 Play Core |
| 8 | CI/CD：JDK 17、Gradle 缓存、tag 触发、keystore base64 secrets、apksigner 指纹校验、versionCode 单调、required status check | 与仓库 `auto-release.yml` / `ci.yml` 已落地部分一致；本方案**不改发布链**，只扩展门禁脚本与单测 |
| 9 | 核心应用质量：组件显式 `exported`、显式 Intent、`signature` 保护级、SSL | `N-MULTI-001` 的局域网服务发现与跨设备 Intent |

---

## 5. 新功能 Spec 组合（8 份）

### 5.0 总览

| 建议编号 | 名称 | 优先级 | 里程碑 | 承载形态 | 模块落点 | 依赖 |
| --- | --- | --- | --- | --- | --- | --- |
| `FEAT-045` / `N-SCN-001` | 场景化性能引擎与配置档 | P1 | M3 | `BUILT_IN` | 建议新建 `:feature:scenario`（纯 JVM 决策内核 + Compose 页） | `FEAT-019` 性能页签、`SHL-009` |
| `N-SCR-001` | 签名脚本/规则仓库与沙盒预演 | **P0** | M2 | 数据资产 + `BUILT_IN` | `:feature:scriptlab` + `:core:update` + `:core:common` | `.minisig`、`abyss-patch-v1`、`ChannelPolicy` |
| `N-POL-001` | 权限策略模板与条件自动切换 | **P0** | M2 | `BUILT_IN` | `:feature:syspower` + `:feature:blueprint` | `FEAT-020`、`N-BP-002`、`VerifiedAction` |
| `N-VIZ-001` | 设备健康时间线与本地遥测 | P1 | M3 | `BUILT_IN` | 建议新建 `:feature:telemetry` | `FEAT-017`、`N-BAT-001`、`DiagnosticsLog` |
| `N-EXP-002` | 统一会话日志与撤销中心（**既有编号落地**） | P1 | M2 | `BUILT_IN` | `:core:shell` + `:core:plugin` + `:feature:settings` | `ActionRunner`、`PluginBroker.AuditEvent`、各 feature 会话日志 |
| `N-MULTI-001` | 局域网多设备协同 | P2 | M4 | `BUILT_IN`（默认关闭） | 建议新建 `:feature:mesh` | `N-EXP-002`、`SEC-011` |
| `N-ACC-001` | 无障碍能力降级与「代点」替代 | **P0** | M2 | 重构（不新增能力） | `app/.../AbyssAccessibilityService.kt`、`ToolCatalog.kt`、`AbyssRoot` | `N-POL-001`、`N-ICON-001` |
| `N-DCL-001` | 插件按需加载的 DCL 安全加固 | P1 | M3 | 框架加固 | `:core:plugin` + `plugin-sdk` | `N-PLG-001`、`SEC-005`、`DC-014` |

> **编号纪律**：`tools/spec_lint.py` 的 `SPEC_ID_RE` 已含 `N-[A-Z]+`，因此 `N-SCN` / `N-SCR` / `N-POL` / `N-VIZ` / `N-MULTI` / `N-ACC` / `N-DCL` **天然可被正则识别，无需修改正则**；需要做的是：在 `SPEC-INDEX.md` 登记编号 + 落盘对应 `.md`（索引↔文件双向无孤儿）、在 `tools/landmarks.txt` 补功能入口、`tools/ui_text_budget.py` 补新 UI 文案预算。新建模块必须同步 `settings.gradle.kts`、`ToolCatalog`、`AbyssRoot` 路由与 `QA-008` 追溯矩阵。`N-EXP-002` 直接沿用既有编号，不新建。

---

### 5.1 `N-SCR-001` 签名脚本/规则仓库与沙盒预演

**目标与范围**：为 `ScriptLab` 与未来的规则类资产提供「可发现、可验签、可预演、可回滚」的可信内容通道；对标幻.实验室云端脚本库与 LibChecker 规则库分离分发。**不做**远程脚本自动执行、**不做**任意代码加载、**不做**用户上传内容的公开托管。

**现状锚点**：`core/common/.../ToolCatalog.kt`（`ID_SCRIPT_LAB`）、`feature/scriptlab/`、`core/update/SignedHttpTransport.kt`、`core/update/PatchEngine.kt`、`core/common/security/ChannelSignatureVerifier.kt`、`core/plugin/ChannelPolicy.kt`、`Abyss-Tools-Release/HOT_UPDATE.md`、`tools/minisign_py.py`。

**功能需求表**

| FR | 描述 |
| --- | --- |
| FR-001 | 新增 `abyss-script-index-v1` 索引清单，随 `.minisig` 发布；客户端先验签再解析，缺签名/验签失败整页 `UiState.Error` |
| FR-002 | 每条脚本/规则含 `id / version(SemVer) / minApp / sha256 / sizeBytes / capabilities[] / author / license / riskLevel`；索引条目逐条过 `ChannelPolicy` 域白名单 |
| FR-003 | 下载落 **应用内部存储** `filesDir/scripts/<id>/`，禁止外部存储；下载后 SHA-256 与索引比对，不符删除并报错 |
| FR-004 | 导入前静态扫描：禁止 `su`、禁止访问 `/data/data/<其他包>`、禁止 `pm install` 未确认、禁止网络外传原始输出；扫描不通过仅可「只读查看」 |
| FR-005 | 沙盒预演：在 `ScriptLab` 内以**只读**方式展示将执行的命令序列与 `EffectScope` 预估，用户显式点「运行」才经 `ShellGateway` 执行 |
| FR-006 | 脚本资产走 `abyss-patch-v1` 数据补丁升级：备份 → 应用 → 失败回滚；支持一键卸载并清目录 |
| FR-007 | 默认关闭「自动检查脚本更新」，开启需二次确认；>150MB 资产包下载前说明价值并征得同意（对齐 Play Feature Delivery UX） |
| FR-008 | 所有脚本执行写入 `N-EXP-002` 会话日志，含 `id / version / sha256 / 结果 / 耗时` |

**契约与接口**（`DC-014 abyss-script-index-v1`）

```json
{
  "schema": "abyss-script-index-v1",
  "generatedAt": "2026-12-07T00:00:00Z",
  "items": [
    {
      "id": "clean-cache-lite",
      "version": "1.0.0",
      "minApp": "0.11.39",
      "kind": "shell",
      "summary": "清理本应用可访问的缓存目录",
      "riskLevel": "low",
      "capabilities": ["SHIZUKU_SHELL"],
      "url": "https://raw.githubusercontent.com/abyss-tool/.../clean-cache-lite.zip",
      "sizeBytes": 4096,
      "sha256": "<64 hex>",
      "license": "UGRL-1.0"
    }
  ]
}
```

**失败语义与边界**：无签名 / 签名不匹配 / JSON 不合法 / `version` 非 SemVer / URL 不在白名单 / 摘要缺失 / 静态扫描命中红线 / 落盘路径穿越 → 一律 fail-closed 并给人话错误；脚本不是「已安装插件」，不得声明 `shizuku.ownAuth`；`riskLevel=high` 条目默认不展示执行按钮。

**验收标准**：AC-001 用坏签名夹具验证 `UpdateChecker` 同款「先验签」路径返回 Error；AC-002 篡改 zip 一字节必拒且文件零落盘；AC-003 静态扫描 6 类红线各 1 例全拒；AC-004 预演态不产生任何 `gateway.exec` 调用（单测断言）；AC-005 补丁应用中断后目录回滚到备份；AC-006 卸载后 `filesDir/scripts/<id>` 不存在。

**依赖与风险**：依赖 `RELEASE_SIGNING_KEY` 与 `ChannelSignatureVerifier.TRUSTED_KEYS` 现有信任锚；风险是「脚本 = 可执行内容」被当作普通数据放松校验 → 由 FR-003/004 与 `SEC-011` 兜底。

**变更记录**：v1（2026-12-07）新建。

---

### 5.2 `N-POL-001` 权限策略模板与条件自动切换

**目标与范围**：把「社交/支付/游戏」等场景的最小权限集合做成可导入、可预览、可定时切换、可一键回滚的策略模板；对标幻.实验室权限模板与自动化规则，同时作为 `N-ACC-001` 替代「无障碍代点」的正当路径。

**现状锚点**：`feature/syspower/`（`FEAT-020` 授权总管：`appops` allow/ignore/default + `pm grant/revoke`）、`feature/blueprint/`（`N-BP-002` 触发器总线 7 类事件 + 阈值/包名/冷却）、`core/shell/VerifiedAction.kt`、`core/shell/ActionRunner.kt`、`core/common/.../PrivilegeModels.kt`、`docs/ARCHITECTURE.md` 隐私与管控四面板。

**功能需求表**

| FR | 描述 |
| --- | --- |
| FR-001 | `abyss-policy-v1` 模板：场景名 + 目标应用匹配（包名精确匹配，禁止通配符全域）+ 允许/拒绝的运行时权限与 AppOps 列表 |
| FR-002 | 模板导入/导出走 `N-SCR-001` 同一签名与摘要通道；内置 3 个官方模板（社交 / 支付 / 游戏），只读不可改 |
| FR-003 | 切换前生成「差异预览」：逐条列出将 `grant/revoke` 的权限与将改的 AppOps，用户确认后才下发 |
| FR-004 | 每个 `grant/revoke`/`appops` 动作封装为 `VerifiedAction`（apply → 读回 `dumpsys package` / `appops get` → 不一致 `rollback`），`EffectScope` 标注「重启/ROM 回写/重授权失效」 |
| FR-005 | 条件触发复用 `N-BP-002` 触发器总线（时间 / 前台包名 / 电量 / 网络 / 充电状态等），冷却与并发闸门继承 `SHL-003` |
| FR-006 | 所有定时切换走 WorkManager/JobScheduler，遵守 Android 16 配额；**禁止新建 FGS 与 BOOT_COMPLETED 拉起**；失败原因经 `WorkInfo.getStopReason()` 写入诊断中心 |
| FR-007 | 每次切换产出可撤销记录（`N-EXP-002`），支持「恢复上一策略」，恢复同样走 `VerifiedAction` |
| FR-008 | 前台包名感知优先用 `UsageStatsManager`；**不得**为此新增或依赖 `AccessibilityService` |

**契约与接口**（`DC-015 abyss-policy-v1`）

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

**失败语义与边界**：模板包名不在已安装列表 → 跳过并记日志（不猜）；`minApp` 不满足 / SemVer 非法 / 签名不符 → 拒绝导入；读回断言两次不一致 → `EffectState.Reverted` 并提示「系统未接受，已回滚」；无 Shizuku 权限 → `Blocked` 并给出授权引导；OEM 上 `appops` 输出格式差异导致解析失败 → 记为 `Blocked`，不降级成「当作成功」。

**验收标准**：AC-001 差异预览与实际下发指令逐条一致（纯 JVM 单测）；AC-002 模拟读回不一致必触发 `rollback` 且 UI 显示 `Reverted`；AC-003 触发器在 Android 16 配额耗尽后不重试风暴、写 `getStopReason()`；AC-004 「恢复上一策略」后权限状态与切换前快照逐项相等；AC-005 全链路零 `AccessibilityService` 调用（静态门禁断言）。

**依赖与风险**：依赖 `N-BP-002`、`FEAT-020`、`SHL-009`；风险是 OEM `dumpsys package` 输出差异 → 解析器必须像 `netstats` 解析器一样纯 JVM 可单测并内置多 ROM 夹具。

**变更记录**：v1（2026-12-07）新建；与 `N-ACC-001` 成对交付。

---

### 5.3 `N-ACC-001` 无障碍能力降级与「代点」替代

**目标与范围**：清算 §3.3 合规债务：保留 `N-ICON-001` medium 模式所需的前台包名感知，移除「自动化代点」对无障碍的依赖，把 `Capability.ACCESSIBILITY` 从「执行能力」降级为「兼容期只读残留」，并给出彻底下线路线。

**现状锚点**：`app/src/main/kotlin/com/abyss/tools/privilege/AbyssAccessibilityService.kt`（`tap()` / `dispatchGesture` / `lastForegroundPackage`）、`app/src/main/res/xml/accessibility_service_config.xml`（`isAccessibilityTool="false"`、`canPerformGestures="true"`）、`core/common/.../ToolCatalog.kt`（`ID_TASK_BLUEPRINT` 自动确认、`ID_AUTOMATION` 代点）、`app/src/main/AndroidManifest.xml`（`.privilege.AbyssAccessibilityService` 声明）、`core/common/.../PrivilegeModels.kt`。

**功能需求表**

| FR | 描述 |
| --- | --- |
| FR-001 | `ToolCatalog` 中「代点 / 自动确认」模式改为 `DEPRECATED` 展示 + 一键跳转 `N-POL-001` 策略模板，不再作为可用执行路径 |
| FR-002 | 前台包名感知迁移到 `UsageStatsManager`（需用户授予使用情况访问权限，未授权时无数据即 null 不推断；`IconAutoSwitch` 消费方随 N-ICON-002 场景化下线删除，传感器转遥测拉取式） |
| FR-003 | `AbyssAccessibilityService` 保留但收窄：移除 `tap()` 与 `canPerformGestures`，配置改为 `flagDefault` + 仅 `typeWindowStateChanged`；服务可被用户随时关闭 |
| FR-004 | 蓝图引擎中依赖代点的步骤类型标记为 `unsupported`，执行到该步返回 `EffectState.Blocked` 并提示替代方案，禁止静默跳过 |
| FR-005 | `verified_action_guard.py` 增加静态红线：新代码出现 `dispatchGesture` / `performAction` / `isAccessibilityTool=true` 即 CI 失败 |
| FR-006 | 升级 `QA-006` 安全回归用例集：覆盖「未授权 UsageStats」「服务被系统关闭」「蓝图遇到 unsupported 步骤」三条路径 |
| FR-007 | 文档同步：`AGENTS.md`、`SECURITY.md`、`ARC-011`、`FEAT-039/040`  Spec 中「代点」表述统一改为「已降级」 |

**契约与接口**：无新增远端契约；`ToolAccess.modes` 新增 `deprecated: Boolean` 字段（默认 false，纯 JVM 数据类，向后兼容既有 28 条 `ToolDef` 构造）。

**失败语义与边界**：`UsageStatsManager` 无数据 ≠ 无前台应用，不得据此推断；无障碍服务被关闭不导致崩溃或功能「假可用」；`unsupported` 步骤必须显式失败，绝不 `continueOnFailure` 静默吞掉。

**验收标准**：AC-001 全仓 `dispatchGesture` 调用点为 0（静态扫描）；AC-002 `isAccessibilityTool` 保持 `false` 且 `canPerformGestures` 移除；AC-003 关闭无障碍服务后 `N-ICON-001` 不崩溃、权限档位正确降档；AC-004 含代点步骤的蓝图执行返回 `Blocked` 且诊断中心可查；AC-005 `spec_lint` / `landmark_check` / `verified_action_guard` 全绿。

**依赖与风险**：`N-ICON-001` 已落地，迁移不改其纯判定 `IconDisguisePolicy`（后随 N-ICON-002 场景化下线整体删除）；风险是部分 OEM 的 `UsageStatsManager` 可用性差异 → 保留「无数据即 null」的诚实降级，不回退无障碍。

**变更记录**：v1（2026-12-07）新建；属于合规重构，优先级 P0。

---

### 5.4 `FEAT-045` / `N-SCN-001` 场景化性能引擎与配置档

**目标与范围**：把 `FEAT-019` 系统控制中心「性能页签」的零散开关升级为**多套配置档 + 分层参数面板 + 改前本地预览 + 温控可视化 + 场景自动套用**；对标游龙工具交互范式与幻.实验室场景模式。**不修改第三方游戏/应用的运行参数**，不做超频承诺。

**现状锚点**：`feature/syspower/`（v0.11.0 性能页签：刷新率 / `device_config` 缓存进程 / 性能预设）、`core/shell/ShizukuCommands.kt`、`core/shell/VerifiedAction.kt`、`core/common/.../ToolCatalog.kt`、`feature/battery/`、`docs/ARCHITECTURE.md`。

**功能需求表**

| FR | 描述 |
| --- | --- |
| FR-001 | `abyss-scenario-v1` 配置档：至少 3 套内置（日常 / 平衡 / 省电）+ 用户自定义；档位字段分层为 `display` / `scheduler` / `overlay` 三组，互不干扰 |
| FR-002 | 修改前「本地预览」只渲染差异与 `EffectScope`（谁看得见 / 何时失效 / 是否需守护），**不实际下发** |
| FR-003 | 应用时逐字段封装 `VerifiedAction`，读回值不一致 → `Reverted`；`ProfileOnly`（仅生成档案无消费方）必须显式标出，不得显示为成功 |
| FR-004 | 温控可视化只读系统温度节点与 `BatteryManager`，不可读时显示「不可用」而非 0 或假数据（`UiState.Error`） |
| FR-005 | 场景自动套用复用 `N-BP-002` 触发器（前台应用类别 / 充电状态 / 电量阈值），**默认关闭**，开启需二次确认 |
| FR-006 | 每个档位可导出/导入，走 `N-SCR-001` 签名与摘要通道；禁止档位携带可执行脚本 |
| FR-007 | 所有下发经 `requireSafeToken` / `shellQuote`；不新增 FGS；连续核验走 Android 16 配额友好的 WorkManager |

**契约与接口**（`DC-016 abyss-scenario-v1`）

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

**失败语义与边界**：OEM 不支持某字段 → 该项 `Blocked` 且其余项独立判定，不整档回滚也不整档假成功；温度节点不可读 → 明确 `Error`；`needsGuard=true` 的档位必须提示「需要前台守护，当前系统版本可能不保活」，不得静默常驻 FGS。

**验收标准**：AC-001 预览态零 `gateway.exec` 调用；AC-002 三个内置档位各字段读回断言覆盖率 100%；AC-003 模拟 ROM 回写后 UI 显示失效而非「已生效」；AC-004 档位导入导出往返字节一致（除 `generatedAt`）；AC-005 默认关闭自动套用，冷启动不产生任何后台作业。

**依赖与风险**：依赖 `FEAT-019`、`N-BP-002`、`SHL-009`；风险是「性能预设」在不同 ROM 上语义漂移 → 每个字段必须自带能力探测与 `honestLabel`。

**变更记录**：v1（2026-12-07）新建；`settings.gradle.kts` 建议新建 `:feature:scenario`，`ToolCatalog` 新增 `ID_SCENARIO_ENGINE`（`BUILT_IN`）。

---

### 5.5 `N-VIZ-001` 设备健康时间线与本地遥测

**目标与范围**：把散落在 `N-BAT-001`（耗电排行 / 内存）、`FEAT-017`（`dumpsys netstats`）、`DiagnosticsLog`（诊断中心）里的一次性读数，收敛成**纯本地、可回溯、可导出**的时间线；对标幻.实验室数据可视化与游龙工具性能控温展示。

**现状锚点**：`feature/battery/`、`feature/netaudit/`、`core/common/diagnostics/DiagnosticsLog.kt`、`DiagnosticBundle.kt`、`DiagnosticExporter.kt`、`core/update/UpdateTracer.kt`、`docs/ARCHITECTURE.md` v0.9.0「引力场」纯数学对象（`GravityBatteryMath` 等零 Android 依赖可单测）。

**功能需求表**

| FR | 描述 |
| --- | --- |
| FR-001 | 本地时序库（建议 `filesDir/telemetry/`，纯 JVM 数据模型 + JSONL 追加写），采样项：电量/充电态/温度/内存/存储/按应用流量/前台应用类别 |
| FR-002 | 采集走 WorkManager 周期任务，遵守 Android 16 配额；**不新建 FGS、不注册 BOOT_COMPLETED 自启**；采样失败写 `getStopReason()` |
| FR-003 | 时间线 UI：24h / 7d 两档，趋势图用 Compose 自绘（沿用 `GravityBatteryMath` 同款纯 Kotlin 计算对象，零 Android 依赖可单测） |
| FR-004 | 全部数据**不出端**；导出需用户显式操作，导出包不含设备标识符与账号，走 `DiagnosticExporter` 既有口径 |
| FR-005 | 提供「清理本设备遥测」入口，删除后不可恢复并二次确认；遥测默认保留 7 天，超期自动滚动清理 |
| FR-006 | 远端数据一律 `UiState` 三态：空数据 / 读取中 / 错误各有真实界面，禁止展示占位假数据 |

**契约与接口**（`DC-017 abyss-telemetry-v1`）：`{schema, sampledAt, battery{pct,charging,tempDeciC}, memory{availMb,totalMb}, storage{...}, netByApp[{pkg,rxBytes,txBytes}]}`；样本文件 `telemetry-YYYYMMDD.jsonl`，单行一 JSON，坏行跳过并记诊断，不整文件丢弃。

**失败语义与边界**：温度/内存节点不可读 → 该字段 `null` 且 UI 显示「不可用」，不得填 0；磁盘写满 → 停止采样并 `UiState.Error`；导出失败不删除本地数据。

**验收标准**：AC-001 纯 JVM 单测覆盖时间线聚合（跨午夜、缺样本、乱序）；AC-002 全链路零网络调用（静态断言 `HttpTransport` 未被引用）；AC-003 Android 16 配额耗尽后不产生重试风暴；AC-004 7 天滚动清理后目录内无过期文件；AC-005 导出包经 `DiagnosticBundleTest` 同款校验不含敏感字段。

**依赖与风险**：与 `N-ENG-005`（崩溃与性能可观测性）边界需划清：本 Spec 只做**用户可见的设备健康**，不做崩溃/性能埋点上报；两者共用 `DiagnosticsLog` 但不合并。

**变更记录**：v1（2026-12-07）新建。

---

### 5.6 `N-EXP-002` 统一会话日志与撤销中心（既有编号落地）

**目标与范围**：落实 `SPEC-INDEX` 中已登记但「规划中」的 `N-EXP-002`：把 `AppMgr` / `SysPower` / `ShizukuKit` / `Disguise` / `PluginBroker` 各自的历史，收敛成一条带 `EffectState` 的会话日志，并支持「撤销最近一次可撤销动作」。

**现状锚点**：`core/shell/ActionRunner.kt`、`EffectStateStore.kt`、`core/plugin/PluginBroker.kt`（`AuditEvent` / `Binding` 裁决）、`SessionGrantIssuer.kt`、`core/common/diagnostics/DiagnosticsLog.kt`、`feature/*/` 各页会话日志、`SEC-010` 高危动作确认/审计/撤销。

**功能需求表**

| FR | 描述 |
| --- | --- |
| FR-001 | 统一 `SessionEvent{id, actionId, toolId, atMs, effectState, scope, actor, reversible, rollbackRef}`，`reversible=false` 的动作不展示撤销按钮 |
| FR-002 | 所有 `VerifiedAction` 执行结果自动写入；`PluginBroker` 的 `AuditEvent`（含 `SessionGrant` 发放/代际失效）接入同一日志 |
| FR-003 | 撤销中心按时间倒序，撤销动作本身也是一条 `SessionEvent`，且必须再次走 `VerifiedAction.verify` 读回断言 |
| FR-004 | 高危动作（`pm grant/revoke`、卸载、伪装写入、插件安装）撤销前二次确认，文案中文并说明影响范围 |
| FR-005 | 日志本地加密存储（复用 `N-EXP-005` 规划中的备份加密口径，本轮先做进程内 + 文件权限最小化），导出走 `DiagnosticExporter` |
| FR-006 | 日志只增不改；清理需显式操作并写一条 `PURGE` 记录 |

**契约与接口**：复用 `EffectState` / `EffectScope` 类型，不新增远端契约；`SessionEvent` 落在 `:core:shell` 纯 JVM 模块，供全部 feature 依赖。

**失败语义与边界**：撤销失败 → `Blocked` 且保留原状态，绝不「假装已撤销」；`rollbackRef` 缺失/过期 → 撤销按钮置灰并说明原因；日志写失败不阻断主动作，但主动作必须在 UI 标注「本次操作未记入会话日志」。

**验收标准**：AC-001 5 类高危动作各 1 例可撤销并读回一致；AC-002 不可撤销动作无撤销入口；AC-003 日志篡改（坏 JSON 行）不影响其他记录渲染；AC-004 `SessionGrant` 过期后撤销返回明确原因；AC-005 `verified_action_guard.py` 确认所有新动作均带 `verify` + `rollback`。

**依赖与风险**：是 `N-POL-001` / `N-MULTI-001` / `N-DCL-001` 的共同前置，建议 M2 先落。

**变更记录**：v1（2026-12-07）按既有编号 `N-EXP-002` 补规格，需同步 `SPEC-INDEX` 状态为「设计中 → 实现中」。

---

### 5.7 `N-MULTI-001` 局域网多设备协同

**目标与范围**：对标幻.实验室「同一局域网内多设备授权连接、远程应用管理/文件传输/批量命令」；**默认关闭、只读优先、最小能力集、全程审计**，M4 才启动。

**现状锚点**：`core/common/security/ChannelSignatureVerifier.kt`（Ed25519 已有实现）、`core/plugin/SessionGrantIssuer.kt`（TTL=300 的令牌与代际失效可借鉴）、`N-EXP-002` 审计、`AbyssChannels.kt` / `FetchHostPolicy`（白名单纪律）、`app/src/main/AndroidManifest.xml`（显式 `exported` 基线）。

**功能需求表**

| FR | 描述 |
| --- | --- |
| FR-001 | 配对：扫码/配对码 + 双向确认，设备身份用 Ed25519 密钥对，公钥指纹需用户在两端目视比对；未配对设备一律拒绝 |
| FR-002 | 传输全链路 TLS（对齐核心应用质量指南「所有网络流量通过 SSL」），服务仅绑定局域网地址，不暴露公网、不穿透 NAT |
| FR-003 | 能力集默认**只读**（设备信息 / 应用列表 / 诊断摘要）；「远程执行」需逐次授权、逐次审计、TTL ≤ 300s 令牌 |
| FR-004 | 所有跨设备 Intent 显式、组件 `android:exported=false` + `signature` 级自定义权限；载荷校验后才使用 |
| FR-005 | 默认关闭；开启时展示风险说明；关机/重启/网络切换后不自动恢复连接 |
| FR-006 | 每条远端动作写 `N-EXP-002` 会话日志，含对端指纹、能力、令牌 id、结果 |

**契约与接口**（`DC-018 abyss-mesh-v1`）：`{schema, peerId, pubKeyFingerprint, capabilities[], grantTtlSec, tlsPinnedCertSha256}`；消息体带 `nonce + issuedAt + signature`，重放与过期直接拒。

**失败语义与边界**：证书指纹不符 / 签名校验失败 / nonce 重放 / 令牌过期 / 对端请求未授权能力 → fail-closed 断链并记审计，绝不降级为明文或「先执行再补授权」。

**验收标准**：AC-001 未配对设备连接被拒且零数据外发；AC-002 重放消息被拒；AC-003 远程执行默认不可用，逐次授权后仅生效一次；AC-004 全链路抓包无明文；AC-005 关闭开关后无任何监听端口。

**依赖与风险**：攻击面最大，必须等 `N-EXP-002` 与 `N-ACC-001` 落地后再启动；风险为局域网中间人 → 由双向指纹比对 + 证书固定 + nonce 兜底。

**变更记录**：v1（2026-12-07）新建，P2/M4。

---

### 5.8 `N-DCL-001` 插件按需加载的 DCL 安全加固

**目标与范围**：为既有规划项 `N-PLG-001`（DexClassLoader 进程内插件加载）补**安全前置规格**；把 Android 官方 DCL 缓解措施变成可验收门禁，避免「先加载后补安全」。

**现状锚点**：`plugin-sdk/plugin-api/PluginContract.kt`（`HOST_API_VERSION=2`）、`PluginManifest.kt`、`PluginAbiSnapshotTest.kt`、`core/plugin/ChannelPolicy.kt`、`core/plugin/PluginInstaller.kt`、`core/plugin/PluginBroker.kt`、`docs/PLUGIN_SDK.md`「v0.2 预告（宿主桥）」、`docs/SECURITY.md` 插件链路、`tools/spec_lint.py`。

**功能需求表**

| FR | 描述 |
| --- | --- |
| FR-001 | 只加载**同签名**且经 `ChannelPolicy` 白名单校验的插件；禁止从 URL 直接加载远程 dex/jar |
| FR-002 | 插件代码落 `filesDir/plugins/<id>/`（应用内部存储），禁止外部存储/共享目录；canonical 路径断言防穿越 |
| FR-003 | 加载前用 SHA-256 校验文件完整性，期望哈希与清单一起验签并安全保存（内部存储），不符即删除并拒绝加载 |
| FR-004 | 加载前校验 `minHost` / ABI 快照 / 能力声明；`minHost=2` 插件在 v1 宿主 fail-closed 并提示升级 |
| FR-005 | 插件运行于受限 `ClassLoader` 父委托 + 能力白名单（`PluginBroker` 四重校验 + `SessionGrant`），不得直接拿 `Context` 或宿主 `ServiceRegistry` |
| FR-006 | 提供「卸载并清目录」，卸载后类不可再被引用；加载失败不残留半初始化状态 |
| FR-007 | 新增静态门禁 `dcl_guard.py`：扫描 `DexClassLoader` / `PathClassLoader` 构造点，缺签名校验/摘要校验/内部存储断言即 CI 失败 |
| FR-008 | 文档明确：侧载分发不等于可以放松 DCL；若未来上架 Play，远程加载代码将直接触发政策风险 |

**契约与接口**：扩展 `plugin.json v2` 增加可选 `codeAsset{sha256,sizeBytes,abiSnapshot}`，v1 解析器天然兼容（可选字段）；`SEC-011` 登记信任边界。

**失败语义与边界**：缺签名 / 摘要不符 / 路径穿越 / ABI 不匹配 / `minHost` 不满足 / 能力未绑定 → 拒绝加载并给出人话错误；绝不「加载后运行看看」。

**验收标准**：AC-001 篡改 dex 一字节即拒且零类加载；AC-002 外部存储路径构造被 canonical 断言拒绝；AC-003 `minHost` 不满足时提示升级宿主而非崩溃；AC-004 卸载后反射查找插件类返回 `ClassNotFound`；AC-005 `dcl_guard.py` 对 5 类坏写法各 1 例全部拦截。

**依赖与风险**：是 `N-PLG-001/002/003` 的硬前置；与 `N-SCR-001` 共享「可执行内容同等安全等级」原则，但脚本与 dex 分属不同通道，不得互相绕过。

**变更记录**：v1（2026-12-07）新建。

---

## 6. 架构与模块改动清单

| 改动面 | 具体动作 | 纪律校验 |
| --- | --- | --- |
| `settings.gradle.kts` | 建议新增 `:feature:scenario`、`:feature:telemetry`、`:feature:mesh`（M4）；每新增一个模块必须同步 `ARC-002` 模块地图与 `README` 模块数 | 31 → 34 以内，依赖方向保持单向无环 |
| `core:common` | `ToolCatalog` 新增 `ID_SCENARIO_ENGINE` / `ID_TELEMETRY` / `ID_MESH`（`BUILT_IN`），`ToolAccess.modes` 增 `deprecated` 字段；`Capability` 不新增，仅降级 `ACCESSIBILITY` 语义 | `ToolCatalogTest` 补条目；`FEAT-039` 权限矩阵 CSV 同步 |
| `core:shell` | `SessionEvent` / 撤销编排落入纯 JVM；`verified_action_guard.py` 增无障碍红线 | `SHL-009` 静态门禁全绿 |
| `core:update` | 复用 `SignedHttpTransport` / `PatchEngine` 服务 `N-SCR-001`；**不改** `auto-release.yml` 与 `version.json` schema | `DC-001` 保持 v1 不动，新契约另起 `DC-014~018` |
| `core:plugin` | `PluginBroker.AuditEvent` 接入统一日志；`DCL` 校验前置到 `PluginInstaller` | `PLG-004` 白名单不变 |
| `app` | `AbyssRoot` 增 3 条路由；`ServiceRegistry` 手动装配新仓库接口；`AndroidManifest` **不新增任何 `<service>` / `<receiver>`** | `ADR-004` / `ADR-005`；`landmarks.txt` 补入口 |
| UI | 全部新页走 `core:designsystem` 的 `glass` 包与 M3/Mono 双档；`UiState` 三态；文案中文并过 `ui_text_budget` / `ui_token_lint` / `ui_contrast_lint` | `ARC-007` / `ARC-012` / `ARC-013` |

**明确不引入**：Hilt/KSP/kapt、navigation-compose、App Bundle / Play Feature Delivery SDK、Play Core In-App Update、AccessibilityService 新能力、任何新常驻 FGS、任何第三方遥测 SDK。

---

## 7. 新增数据契约汇总

| 编号 | schema | 载体 | 验签 | 校验要点 |
| --- | --- | --- | --- | --- |
| `DC-014` | `abyss-script-index-v1` | 独立发布仓/插件中心式清单 + `.minisig` | ✅ 先验签再解析 | SemVer / 白名单 URL / sha256 / sizeBytes / 静态扫描结果 |
| `DC-015` | `abyss-policy-v1` | 签名资产包 | ✅ | 包名精确匹配 / 权限与 AppOps 枚举 / `effectScope.invalidatedBy` 非空 |
| `DC-016` | `abyss-scenario-v1` | 签名资产包 | ✅ | 三组分层字段 / 不含可执行脚本 / 能力探测结果 |
| `DC-017` | `abyss-telemetry-v1` | 本地 JSONL，不出端 | ❌（无远端） | 坏行跳过、字段 `null` 语义、7 天滚动 |
| `DC-018` | `abyss-mesh-v1` | 端到端消息 | ✅ 每消息签名 | 指纹固定 / nonce / TTL / TLS 证书固定 |
| `SEC-011` | 可执行内容信任边界登记 | 规格文档 + 静态门禁 | — | 脚本、规则、dex 一律「签名 + 摘要 + 内部存储 + 显式用户动作」 |

统一纪律：所有新 schema 版本从 `v1` 起；坏 JSON / 坏版本号 / 路径穿越 / 签名不符 → 拒绝并给人话错误（ADR-007）；测试夹具即通道契约镜像（`DC-010`），放在 `src/test/resources/channel/` 并由 `validate_manifests.py` 校验。

---

## 8. 安全与合规矩阵

| 风险面 | 约束来源 | 本方案对策 | 验收归属 |
| --- | --- | --- | --- |
| 远程/本地动态代码加载 | Android Developers DCL 页 + Play 恶意软件政策 | 内部存储 + SHA-256 + 同签名 + 静态扫描 + 禁止远程 dex/自动执行脚本 | `N-SCR-001` `N-DCL-001` |
| 无障碍 API 非无障碍用途 | Play 无障碍服务政策 / 敏感信息访问权限和 API | 移除 `dispatchGesture`、迁 `UsageStatsManager`、`isAccessibilityTool` 保持 false、静态红线 | `N-ACC-001` |
| Shizuku 权限边界 | Shizuku 官方模型 / 官方与二手技术资料 | `getUid()` 探测 → `VerifiedAction` 读回 → ROM 差异 `Blocked` → 人话错误；不宣称 root | 全部写入型 Spec |
| Android 16 后台与 FGS | 行为变更：所有应用 / FGS 变更页 | WorkManager + 配额感知 + 无新增 FGS / 无 BOOT_COMPLETED 自启；存量 5 FGS 交 `N-CMP-002` | `N-POL-001` `N-VIZ-001` |
| 隐私与数据最小化 | `SEC-009` / 核心应用质量指南 | 遥测纯本地、默认 7 天、导出不含标识符；云查询/协同默认关闭 | `N-VIZ-001` `N-MULTI-001` |
| 高危动作 | `SEC-010` | 二次确认 + 会话日志 + 可撤销 + 撤销也读回断言 | `N-EXP-002` |
| 清单与资产信任 | `N-SEC-001` / `ADR-008` | 新清单全部 `.minisig`；镜像只做通路；摘要缺失即拒 | `N-SCR-001` |
| 组件导出与跨进程 | 核心应用质量指南 | 显式 `exported=false`、显式 Intent、`signature` 级权限、SSL | `N-MULTI-001` |

---

## 9. 门禁与 CI 扩展

1. `tools/spec_lint.py`：**无需改正则**（`N-[A-Z]+` 已覆盖新编号）；需把 `FEAT-045`、`N-SCN-001`、`N-SCR-001`、`N-POL-001`、`N-VIZ-001`、`N-MULTI-001`、`N-ACC-001`、`N-DCL-001`、`DC-014~018`、`SEC-011` 登记进 `SPEC-INDEX.md` 并落盘对应 `.md`。
2. `tools/local_gate.sh`：修正文件头 `[1/9]…[9/9]` 注释为 `[1/12]…[12/12]`（D-3）；新增两个脚本并接入 13/14 步：`dcl_guard.py`（DCL 构造点红线）、`policy_contract_test.py`（新契约夹具的坏输入自测）。
3. `tools/verified_action_guard.py`：增加 `dispatchGesture` / `performAction` / `isAccessibilityTool=true` / `verify = { true }` 四类静态红线（后两类已有，前两类新增）。
4. `tools/landmarks.txt`：补 3 个新功能入口与「代点已降级」标记，防合并静默回退（N-ENG-011）。
5. `tools/ui_text_budget.py` / `ui_token_lint.py` / `ui_state_matrix.py` / `ui_contrast_lint.py`：新页文案、token、四态、显式取色全部纳入预算。
6. 测试：新增纯 JVM 单测覆盖 `DC-014~018` 解析与坏输入、`EffectState` 回滚、时间线聚合、`DCL` 校验；`N-ENG-002`（仪器化/Compose UI 测试）建议与 M2 同步启动，覆盖预览态零执行、三态渲染、撤销确认弹层。
7. **发布链不动**：`auto-release.yml` / `release.yml` / `publish_release.py` / `minisign_py.py` 不改；新增清单复用既有签名密钥与 `TRUSTED_KEYS`，密钥轮换仍走 `SECURITY.md` 双公钥过渡流程。

---

## 10. 分期路线图与版本建议

| 阶段 | 交付 | 建议版本 | 退出判据 |
| --- | --- | --- | --- |
| **M2-A 地基与合规**（先做） | D-1~D-4 文档漂移修正；`N-ACC-001`；`N-EXP-002`；`N-SCR-001` | v0.12.x | 全仓 `dispatchGesture` = 0；脚本索引验签生效；撤销中心 5 类高危动作可回滚；`local_gate` 14 步全绿 |
| **M2-B 策略层** | `N-POL-001`（依赖 M2-A） | v0.12.x / v0.13 | 差异预览 100% 一致；Android 16 配额场景无重试风暴；零无障碍调用 |
| **M3 场景与可视化** | `FEAT-045`/`N-SCN-001`、`N-VIZ-001`、`N-DCL-001` | v0.13 / v1.0 | 预览态零执行；遥测零网络；DCL 5 类坏写法全拦截；34 模块以内 |
| **M3/M4 衔接** | `N-UPD-001` 端到端接通（修 D-1）、`N-CMP-002` 存量 FGS 类型化评估 | v1.0 | `patches.json` 出现首条真实链；5 个 FGS 有类型化改造方案（不要求本轮升 targetSdk） |
| **M4 可选** | `N-MULTI-001`（默认关闭） | v1.1+ | 双向指纹比对、重放拒止、关闭后零监听端口 |

与既有 `README` Phase 1b–4 的关系：本方案**不抢占** `N-TERM-002` / `N-PY-001` / `N-SBX-001` / `N-WEB-001` 的排期；`N-DCL-001` 是 `N-PLG-001` 的前置，`N-CMP-002` 是升 targetSdk 的前置，两者只加约束不改终点。

---

## 11. 完成定义（DoD）、风险登记册与不做清单

### 11.1 DoD（每份 Spec 合入需六项证据）

1. `SPEC-INDEX.md` 已登记编号且 `spec_lint.py` 索引↔文件双向无孤儿；
2. `settings.gradle.kts` / `ToolCatalog` / `AbyssRoot` / `landmarks.txt` 四处同步，无「文档先打勾」；
3. 纯 JVM 单测 + 坏输入自测全绿，`local_gate.sh` 全步通过（CI 为唯一合并判决）；
4. 所有系统写入带 `VerifiedAction` 的 `verify` / `rollback`，`EffectScope.invalidatedBy` 非空；
5. 新增远端契约有 `.minisig` 夹具与 `ChannelPolicy` 白名单用例；
6. `QA-008` 需求追溯矩阵登记 FR ↔ AC ↔ 代码路径 ↔ 测试用例。

### 11.2 风险登记册

| 风险 | 影响 | 缓解 | 归属 |
| --- | --- | --- | --- |
| 脚本/规则被当作普通数据放松校验 | 远程代码执行 | 按 DCL 同等等级：签名 + 摘要 + 内部存储 + 静态扫描 + 显式运行 | `N-SCR-001` `SEC-011` |
| OEM `dumpsys package` / `appops` 输出差异 | 读回断言误判 | 纯 JVM 解析器 + 多 ROM 夹具；解析失败记 `Blocked` 不猜 | `N-POL-001` |
| Android 16 配额导致定时策略不触发 | 功能「看似生效实则没跑」 | `getStopReason()` 写诊断中心 + UI 明示上次执行时间与原因 | `N-POL-001` `N-VIZ-001` |
| 无障碍迁移后 `N-ICON-001` medium 模式失效 | 已落地功能回退 | `UsageStatsManager` 无数据即优雅停摆，`landmark_check` 守入口 | `N-ACC-001` |
| 新模块膨胀破坏 31 模块纪律 | 依赖图失控 | 上限 34 模块；新决策内核必须纯 JVM 且不反向依赖 feature | §6 |
| 局域网协同被中间人利用 | 设备被远程执行 | 双向指纹 + TLS 固定 + nonce + 逐次授权 + 默认关闭 | `N-MULTI-001` |
| 文档漂移继续累积 | Spec 与现实脱节 | D-1~D-4 一次性修正 + `validate_release_notes` / `spec_lint` 常态守 | §3.2 |

### 11.3 明确不做清单

- 不升 `targetSdk`（`ADR-003` W^X 红线）；
- 不引 Hilt / KSP / kapt、不引 navigation-compose（`ADR-004` / `ADR-005`）；
- 不引入 App Bundle / Play Feature Delivery SDK / Play Core（侧载单 APK）；
- 不复活 14 个归档插件仓（`SRS-004` / `HUB-014`）；
- 不轮换发布签名（`ADR-009`，会让存量用户卸载重装并打断补丁链）；
- **不用 AccessibilityService 做自动化 / 代点 / 读屏 / 自主执行**（Play 政策红线）；
- **不做无签名、无摘要、无用户显式动作的远程可执行内容加载**；
- 不引第三方遥测 / 崩溃上报 SDK；不做出端数据；
- 不照搬游戏辅助改第三方应用运行参数、不做无用户确认的静默安装；
- 不新增常驻 FGS、不新增 `BOOT_COMPLETED` 自启动链（Android 16 行为变更）；
- 不改双仓发布链与 `version.json` v1 schema（新契约另起 `DC-014~018`）。

---

## 12. 附录：证据索引

### 12.1 仓库内（本次克隆实测，均为相对 `/data/workspace/abyss-src/` 的路径）

```
Abyss-Tools/README.md                                   # 版本/形态/模块地图/路线图/发布链
Abyss-Tools/AGENTS.md                                   # 工程纪律
Abyss-Tools/settings.gradle.kts                         # 31 模块登记 + JDK 前置检查
Abyss-Tools/docs/ARCHITECTURE.md                        # 分层、依赖方向、功能通道、导航
Abyss-Tools/docs/PLUGIN_SDK.md                          # HOST_API v2 / plugin.json v2 / 补丁通道
Abyss-Tools/docs/UPDATE_CHANNEL.md                      # version/patches/changelog + .minisig + abyss-patch-v1
Abyss-Tools/docs/SECURITY.md                            # 三层信任链、secrets 矩阵、Shizuku 命令面
Abyss-Tools/docs/ANDROID_COMPAT.md                      # targetSdk 28 / 15-16 适配矩阵
Abyss-Tools/docs/abyss-specs/SPEC-INDEX.md              # 269 份规格与编号体系
Abyss-Tools/docs/abyss-specs/深渊工具_整体增强方案.md    # 2026-11-21 v0.9.5 历史快照（非现状）
Abyss-Tools/core/common/src/main/kotlin/.../ToolCatalog.kt
Abyss-Tools/core/shell/src/main/kotlin/.../VerifiedAction.kt
Abyss-Tools/core/update/src/main/kotlin/.../VcdiffDecoder.kt, VcdiffPatchApplier.kt
Abyss-Tools/core/plugin/src/main/kotlin/.../PluginBroker.kt, SessionGrantIssuer.kt, ChannelPolicy.kt
Abyss-Tools/app/src/main/AndroidManifest.xml            # 5 个 FGS、2 个 BOOT receiver、0 个 foregroundServiceType
Abyss-Tools/app/src/main/res/xml/accessibility_service_config.xml
Abyss-Tools/app/src/main/kotlin/.../AbyssAccessibilityService.kt
Abyss-Tools/tools/local_gate.sh                         # 注释 9 步 / 实际 12 步
Abyss-Tools/tools/spec_lint.py                          # SPEC_ID_RE 含 N-[A-Z]+
Abyss-Tools-Release/version.json                        # v0.11.39 / 113
Abyss-Tools-Release/patches.json                        # latestTag v0.11.39, patches: []
Abyss-Tools-Release/HOT_UPDATE.md                       # vcdiff 状态表（D-1 漂移）
Abyss-Plugins/plugins.json                              # app-builder 真实 APK 资产
abyss-plugin-{app-builder,virus-guard,linux}/plugin.json
```

### 12.2 外部一手（Android 官方 / Google Play 政策）

- Android Developers《应用架构指南》《有关 Android 架构的建议》：`developer.android.google.cn/topic/architecture` 、`.../recommendations`
- Android Developers《动态代码加载》（中/英）：`developer.android.google.cn/privacy-and-security/risks/dynamic-code-loading`
- Google Play 帮助《使用 AccessibilityService API》《敏感信息访问权限和 API》《恶意软件（后门程序）》
- Android Developers《前台服务的变更》《针对从后台启动前台服务的限制》《行为变更：所有应用（Android 16）》
- Android Developers《Play Feature Delivery》《配置按需分发》《有关按需分发的用户体验最佳做法》《In-app updates》《支持应用内更新》
- Android Developers《核心应用质量指南》

### 12.3 外部对标（二手 / 功能级）

- 幻.实验室：百度/七匣子/脚本之家/游戏宝/非凡天空等公开介绍页（包名 `com.itos.shellbox`）——**闭源，非源码级**
- 游龙工具 / 游龙工具箱：百度百科、游侠网 Shizuku 配对教程等——**闭源，非源码级**
- GitHub 开源标杆：RikkaApps/Shizuku、Termux、MuntashirAkon/App Manager、LibChecker、android/nowinandroid、Tasker/MacroDroid（公开特性）
- 工程实践：GitHub Actions Android CI/CD 签名发布相关文章、Shizuku 权限边界技术资料

### 12.4 标注为「推断 / 未实测」的项

- `Abyss-Tools-Preview` 孵化仓内容（克隆 I/O 失败，仅据主仓 README）；
- 组织 21 个仓库的完整清单（REST API 匿名限流，依据用户提供的组织页快照 + README 矩阵）；
- 三个插件仓「实现度」的定性（已数 `.kt` 文件，但未逐文件审代码，故统一表述为「较骨架描述明显推进，待逐仓复核」）；
- 新版平台对非无障碍用途 AccessibilityService 的进一步收紧（**[推断]**，本报告的政策依据以已取到的 Play 帮助原文为准）；
- 幻.实验室/游龙工具内部实现细节（一律未采信）。

---

*本方案基于 2026-12-06 仓库快照与当日可取得的公开资料；代码变更后请以仓库实际状态为准，并同步更新 `SPEC-INDEX.md`、对应 Spec 与 `QA-008` 追溯矩阵。*
