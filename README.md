<div align="center">

<img src="core/designsystem/src/main/res/drawable/ic_launcher_foreground.png" width="128" alt="深渊工具 Abyss Tools" />

# 深渊工具 · Abyss Tools

**🕳 面向极客的 Android 系统级超级工具箱**

液态玻璃 M3 · 大内置化（只剩三个引擎级插件）· 隐私与管控四面板 · 组件银河四桌面组件 · 补丁热更新 · Android 15 / 16 适配

<sub>*A system-level geek toolbox for Android — liquid glass M3 · mass built-in-ization · patch-based hot updates.*</sub>

<br/>

[![CI](https://github.com/abyss-tool/Abyss-Tools/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/abyss-tool/Abyss-Tools/actions/workflows/ci.yml)
[![Release](https://img.shields.io/github/v/release/abyss-tool/Abyss-Tools-Release?label=release&color=7EC8FF&logo=android&logoColor=white)](https://github.com/abyss-tool/Abyss-Tools-Release/releases)
[![License](https://img.shields.io/badge/license-UGRL--1.0-9B8CFF)](#-许可与免责声明)
![Platform](https://img.shields.io/badge/Android-8.0%2B%20%C2%B7%20API%2026%E2%80%9328-3DDC84?logo=android&logoColor=white)
![targetSdk](https://img.shields.io/badge/targetSdk-28%20%28ADR--003%29-FF7043)

![Kotlin](https://img.shields.io/badge/Kotlin-2.3.21-7F52FF?logo=kotlin&logoColor=white)
![AGP](https://img.shields.io/badge/AGP-9.1.1-3DDC84?logo=android&logoColor=white)
![Compose](https://img.shields.io/badge/Compose%20BOM-2026.12.00-4285F4?logo=jetpackcompose&logoColor=white)
![Gradle](https://img.shields.io/badge/Gradle-9.3.1-02303A?logo=gradle&logoColor=white)
![JDK](https://img.shields.io/badge/JDK-17-orange?logo=openjdk&logoColor=white)

<sub>

[🕳 它是什么](#-它是什么) ·
[✨ 能力全景](#-能力全景) ·
[🧭 界面框架](#-主界面框架) ·
[🧱 模块地图](#-模块地图) ·
[🕸 组织仓库矩阵](#-组织仓库矩阵) ·
[🚀 构建与门禁](#-构建与本地门禁) ·
[📦 发布通道](#-发布与更新通道) ·
[🗺 路线图](#-路线图) ·
[🤝 参与贡献](#-参与贡献)

</sub>

</div>

---

## 🕳 它是什么

深渊工具是一个 **「主壳轻、能力重」** 的 Android 超级工具箱框架：把系统级的执行、伪装、隔离、审计能力做成**可断言、可回滚的真实功能页**，而不是一堆入口卡片。

它只承认一条分界线（ADR-001）：


> 当前版本 **v0.12.23 / versionCode 192**（`AppInfo.kt` 单一事实源，CORE-002 门禁校验 README 与之一致）：v0.10.x M1 里程碑收官（通道签名 / 三插件切片 / 诊断中心）→ 官方 v0.10.19-0.10.24（图标伪装收口 N-ICON-001 / 任务蓝图调用链 N-BP-001 / 终端 VT/ANSI 渲染内核 N-TERM-001，#52-#54）→ **v0.11.0 产品级深化**：系统控制中心性能页签（刷新率 / device_config 缓存进程 / 性能预设）· 电量伪装充电源控制 + 守护 STICKY 恢复与连续核验 · 伪装开机自动恢复（FEAT-027 FR-001）· Shizuku 网关 exec 选项化 + 并发闸门（SHL-003），见 [SPEC-INDEX](docs/abyss-specs/SPEC-INDEX.md) 与 `docs/abyss-specs/深渊工具_整体增强方案.md`。**v0.12.0（N-WP-008 M0）**：系统壁纸桥 wallpaper-bridge-v1 —— T0 FLAG_SHOW_WALLPAPER 透传（桌面壁纸原样透入应用背景，含动态壁纸实时帧，零权限零像素）+ T1 语义色常驻（scrim / 状态行），`bridge_enabled` 默认关，降级链全通（探针失败自动落 T1 + 既有链）。

**设计取舍**（成文纪律，不是口号）：

| 决策 | 理由 | 规格 |
| --- | --- | --- |
| 手动 DI（`ServiceRegistry`），不引 Hilt / KSP | 框架期先问「能不能用接口隔离」，把依赖图握在自己手里 | ARC-003 / ADR-004 |
| `core/*` 与 `plugin-sdk` 保持**纯 JVM** | 更新引擎、插件框架、版本比较全部可单测，CI 零 Android 依赖 | ARC-008 / ADR-006 |
| 远端数据一律 `UiState` 三态 | 禁止「加载中显示假数据」，网络出口统一 `Result → toUiState()` | ARC-007 |
| 数据契约 **fail-closed** | 坏 JSON / 坏版本号 / 路径穿越 / 签名不符一律拒绝，绝不静默降级成「成功」 | ADR-007 / DC-001…DC-012 |
| 运行时 URL **一律白名单** | 拉取域走 `FetchHostPolicy`、插件索引走 `ChannelPolicy`，拉到什么不认什么 | SEC-002 / PLG-004 |
| `targetSdk` 钉 **28** | ≥29 落入 SELinux `untrusted_app_29+` 域，终端 / 脚本执行内核即不可用（Termux 同款取舍；经 Releases 侧载，不受商店政策约束） | ADR-003 / SEC-007 |

## ✨ 能力全景

28 个工具 · 10 个分类（`ToolCatalog` 是导航页唯一数据底座）：

| 分类 | 工具 | 职责 | 形态 |
| --- | --- | --- | :--: |
| **系统工具** | 应用管理器 | 冻结 / 隐藏 / 提取 APK / 强停 | 内置 |
| | 系统控制中心 | 显示 / 电源 / 授权总管 / 隐私与管控（v0.11 五页签） | 内置 |
| | Shizuku 工具箱 | `appops` · `settings` · `dumpsys` 指令面板 | 内置 |
| | 电池与性能 | 耗电排行 / 后台收编 / 内存信息 | 内置 |
| | 设备管理器 | 官方 DPM 通道，零 Shizuku 依赖 | 内置 |
| | 深渊护盾 | 锁机自救 / 病毒应急处置 / 音量键快捷触发 / 自保护 | 内置 |
| | Provider 探测 | Shizuku 变体与信号阈值页 | 内置 |
| | 深渊守护 🦠 | 安装事件拦截 · ClamAV 级特征引擎 · 全盘扫描处置 | **插件** |
| **终端与脚本** | 内置终端 | Shizuku `adb shell` 真实执行 + VT/ANSI 渲染内核 | 内置 |
| | 脚本实验室 | Shell + Python 编辑 → 执行 + 脚本库 | 内置 |
| | 任务蓝图 | JSON 步骤链引擎 + 双模式调度（间隔循环 / 每日定时） | 内置 |
| **沙箱与多开** | 隔离空间 | 多用户引擎，免 Root 双开 | 内置 |
| | 应用双开 | `pm install --user` 隔离安装 | 内置 |
| **伪装与隐私** | 电量伪装 | 充放电状态与电量值保持（防 ROM 回写） | 内置 |
| | 定位伪装 | 静止 / 微漂移 / 步行 / 骑行 / 驾车轨迹自然化 | 内置 |
| | 信号伪装 | 状态栏 5G/4G + 信号格 + Wi-Fi 图标覆盖层 | 内置 |
| | 机型伪装 | L1 设备名 / L2 标准档案 / L3 深度全字段 + 档案库 | 内置 |
| | 隐私守卫 | `FLAG_SECURE` 防截屏 + appops 时序监控 | 内置 |
| **媒体工具** | 媒体实验室 | `MediaMuxer` 无重编码处理 | 内置 |
| | 二维码工坊 | ZXing 生成 / 相册解析 / 网页转码 | 内置 |
| **自动化** | 自动化编排 | 任务蓝图 JSON 调度入口 | 内置 |
| **桌面美化** | 组件工坊 | 组件银河四成员（黑洞时钟 / 引力电池 / 星轨日历 / 深渊引力仪） | 内置 |
| | 灵动岛与悬浮球 | WindowManager 悬浮件 + 真实电量 | 内置 |
| | 动态壁纸 | WallpaperService 液态玻璃光斑引擎 | 内置 |
| **网络守护** | 流量审计 | `dumpsys netstats` 应用维度画像 | 内置 |
| **数据与备份** | 备份迁移 | APK 库 + zip 导出 + 防护恢复 | 内置 |
| **开发与构建** | 应用构建器 🏗 | 手机端 APK 构建：三路径编排 / 产物签名与安装闭环 | **插件** |
| | Linux 运行环境 🐧 | PRoot 用户态 + QEMU 完整系统双执行域，`linux-runtime-v1` | **插件** |

> M3 全面落地：十五级字阶 + 形状阶梯 + 动态取色（Material You，Android 12+）+ SearchBar / TimePicker / PullToRefresh / InputChip / Tooltip / SegmentedButton / ModalBottomSheet / ListItem / Badge 组件体系真实应用；底栏为**液态玻璃**（blur + lens 真实折射背后内容，`core:designsystem` 的 `glass` 包归口）。

## 🧭 主界面框架

```
┌────────────────────────────────────────────┐
│  首启新手引导（v0.8.5 七步）                  │  免责声明 → 认识 Shizuku（变体） →
│  完成前不进主界面                             │  启动授权 → 安装未知应用 → 可选权限 → 功能导览
├────────────────────────────────────────────┤
│  仪表盘 Dashboard                           │  状态总览 · 补丁更新卡（液态玻璃）
│  ────────────────────────────────────────  │
│  功能 Features（工具分类目录）                │  引擎级插件由「插件」独立 tab 承载
│    ┌ 系统工具 / 终端与脚本 / 沙箱与多开       │
│    ├ 伪装与隐私（四件套已内置） / 媒体 / 自动化│
│    └ 桌面美化 / 网络守护 / 数据与备份        │
│  ────────────────────────────────────────  │
│  插件 Plugins（独立 tab）                    │  插件中心 ──→ 具体插件详情 ──→ 安装 APK 流水线
│  ────────────────────────────────────────  │
│  设置 Settings                               │  分区导航：权限 / 界面（图标五选一·指示器·玻璃）/ 更新 / 关于
│                                             │
│        ╭────────────────────────────╮       │
│        │  🌊 液态玻璃 Dark 底栏      │       │  blur + lens 真实折射背后内容
│        │  仪表盘 · 功能 · 插件 · 设置 │       │  （Kyant0/AndroidLiquidGlass）
│        ╰────────────────────────────╯       │
└────────────────────────────────────────────┘
```

## 🧱 模块地图

34 个 Gradle 模块（`settings.gradle.kts` 单一登记处）：

| 模块 | 职责 |
| --- | :-- |
| `:app` | 主壳：玻璃底栏四 tab（仪表盘 / 功能 / 插件 / 设置）、返回栈、手动 DI（ServiceRegistry） |
| `:vendor:backdrop` | 液态玻璃底层（[Kyant0/AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass) vendored，Apache-2.0 + 参考仓热修） |
| `:core:designsystem` | M3 深渊色板 + 液态玻璃组件系统（GlassSurface / 玻璃底栏 / 通用组件） |
| `:core:common` | 纯 Kotlin：SemVer / 工具目录 / 渠道常量 / UiState / 崩溃防护 / 背景契约与策略（DC-014 · 双平面裁决数学） |
| `:core:appearance` | 外观背景层（ARC-013：静态图自定义背景 + 静态预模糊，纯 JVM 内核 + Android 薄实现） |
| `:core:update` | 补丁更新引擎：`version.json` 客户端 + `abyss-patch-v1` 数据补丁（备份 / 回滚） |
| `:core:plugin` | 插件框架：中心索引 / 安装器 / 插件补丁通道 / 会话授权 |
| `:core:shell` | Shizuku 执行层：`adb shell` 网关 + 指令编排（可单测） |
| `:core:preview` | 文件预览库（N-FPV-001~008）：离线只读预览内核，任何 Uri 都能打开一个页面（21 种解析器 / 四级降级链 / 零网络权限） |
| `:plugin-sdk:plugin-api` | 插件契约（宿主 ↔ 插件共享 ABI，含 ABI 快照门禁） |
| `:feature:appmgr` · `shizukukit` · `syspower` · `battery` · `guard` | 系统工具族：应用管理器 / Shizuku 工具箱 / 系统控制中心 / 电池与性能 / 深渊护盾 |
| `:feature:terminal` · `scriptlab` · `blueprint` | 终端与脚本族：内置终端（VT/ANSI 内核）/ 脚本实验室 / 任务蓝图 |
| `:feature:sandbox` | 沙箱族：隔离空间（多用户双开） |
| `:feature:disguise` · `privacyguard` | 伪装与隐私族：四件套 + 隐私守卫 |
| `:feature:media` · `qrcraft` | 媒体族：媒体实验室 / 二维码工坊 |
| `:feature:widgets` · `island` · `wallpaper` | 桌面族：组件工坊 / 灵动岛 / 动态壁纸 |
| `:feature:background` · `interactive` | 动态背景族（N-BG-001~005 / 011）：双平面动态背景（播放 / 采样解耦 / 系统壁纸桥）+ `.mpkg` 解包与轻量互动 + PKGM/PKGV 容器与 TEX 图片/视频媒体导入 |
| `:feature:netaudit` · `backup` | 网络与数据族：流量审计 / 备份迁移 |
| `:feature:dashboard` · `navhub` · `plugins` · `onboarding` · `settings` | 框架族：仪表盘 / 分类导航 / 插件中心 / 新手引导 / 设置 |

详见 [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)。

Linux 运行时能力中介（会话与授权、终端后端选择、ShizuPosed 环境检测）见 [docs/LINUX_RUNTIME_HOST.md](docs/LINUX_RUNTIME_HOST.md)。

## 🕸 组织仓库矩阵

深渊工具不是单仓项目，而是 **「一仓开发 · 一仓发布 · 一仓聚合 · 多仓引擎」** 的组织级生态。三者之间的契约全部落成可校验文件，而非口头约定。

```mermaid
flowchart TB
    DEV["<b>Abyss-Tools</b><br/>开发仓 · 源码 + CI 门禁<br/>（本仓库）"]
    REL["<b>Abyss-Tools-Release</b><br/>发布仓 · version / patches / changelog"]
    HUB["<b>Abyss-Plugins</b><br/>插件中心 · plugins.json"]
    APP["<b>abyss-plugin-app-builder</b><br/>应用构建器（旗舰）"]
    VIR["<b>abyss-plugin-virus-guard</b><br/>深渊守护 · 病毒拦截"]
    LIN["<b>abyss-plugin-linux</b><br/>Linux 运行环境（唯一引擎持有方）"]
    PRE["<b>Abyss-Tools-Preview</b><br/>孵化仓 · core/preview 预览内核"]
    ARC["<b>14 个归档仓</b><br/>只读 · 大内置化 / 收编"]

    DEV -->|"tag v* → release.yml<br/>发布者指纹硬校验"| REL
    DEV -->|"plugin-sdk ABI 快照<br/>HOST_API v1 / v2"| HUB
    HUB -->|"plugins.json 索引聚合"| APP
    HUB --> VIR
    HUB --> LIN
    APP -->|"depends linux-runtime-v1<br/>（经宿主 PluginBroker 中介）"| LIN
    REL -->|"客户端固定读取点<br/>version.json + APK 资产"| DEV
    DEV -.->|"同构工程独立演进"| PRE
    DEV -.->|"内置化迁移后归档"| ARC
```

### 核心仓（3）

| 仓库 | 角色 | 关键契约 |
| --- | --- | --- |
| [**Abyss-Tools**](https://github.com/abyss-tool/Abyss-Tools) | 开发仓：源码 + CI 门禁 + 全部内置工具实现（**本仓库**） | `AppInfo.kt`（版本唯一事实源）· `.github/workflows/ci.yml` · `tools/` 门禁族 |
| [**Abyss-Tools-Release**](https://github.com/abyss-tool/Abyss-Tools-Release) | 发布仓：Release 资产 + 客户端检查更新的**固定读取点** | `version.json` · `patches.json` · `changelog.json` |
| [**Abyss-Plugins**](https://github.com/abyss-tool/Abyss-Plugins) | 插件中心：App「插件」tab 的**唯一索引数据源** | `plugins.json`（`abyss-plugin-index-v1`）· 每日 `sync-index.yml` 聚合 |

### 引擎级插件仓（3）

只有「自带完整引擎」的能力才留在插件位（v0.8.0 分界收紧）：

| 插件仓 | 分类 | 能力 | 宿主 / 依赖 |
| --- | --- | --- | --- |
| [**abyss-plugin-app-builder**](https://github.com/abyss-tool/abyss-plugin-app-builder) | 开发与构建 | 手机端 APK 构建：静态预检 + 三路径编排（Anpyra / aapt2 固定壳 / 标准 Gradle）+ 产物签名安装闭环 | `HOST_API v2`；`depends abyss-plugin-linux` `linux-runtime-v1 >=0.2.0 <1.0.0`（非可选） |
| [**abyss-plugin-virus-guard**](https://github.com/abyss-tool/abyss-plugin-virus-guard) | 系统工具 | 安装事件拦截 · ClamAV 级本地特征库 · VirusTotal 云查询 · 全盘扫描处置 | `HOST_API v1`；**独立 Shizuku 授权**（安装监听与静默处置） |
| [**abyss-plugin-linux**](https://github.com/abyss-tool/abyss-plugin-linux) | 运行时底座 | PRoot 用户态 + QEMU 完整系统双执行域，统一 `RuntimeSession`；唯一持有 rootfs / 镜像 / 引擎 / Shizuku 授权 | `HOST_API v2`；对外提供 `linux-runtime-v1`；资产走 `abyss-asset-v1` 大资产通道 |

### 孵化仓（1）

| 仓库 | 说明 |
| --- | --- |
| [**Abyss-Tools-Preview**](https://github.com/abyss-tool/Abyss-Tools-Preview) | `:core:preview` 离线只读预览内核（markdown / json / csv / office / pdf / svg / apk 解析与渲染 + `PreviewScreen`）与 `tools/preview_gate.py`；与主仓同构工程独立演进，**尚未并入本仓模块地图**，故不计入上表 34 模块 |

### 归档仓（14，只读保留）

<details>
<summary><b>展开：14 个归档插件仓与去向</b>（点开查看）</summary>

| 归档仓 | 归档节点 | 去向 |
| --- | --- | --- |
| `abyss-plugin-app-manager` | v0.2 内置化 | → `:feature:appmgr` 应用管理器 |
| `abyss-plugin-shizuku-kit` | v0.2 | → `:feature:shizukukit` Shizuku 工具箱 |
| `abyss-plugin-automation` | v0.2 | → `:feature:blueprint` 自动化编排 |
| `abyss-plugin-island` | v0.2 | → `:feature:island` 灵动岛与悬浮球 |
| `abyss-plugin-wallpaper` | v0.2 | → `:feature:wallpaper` 动态壁纸 |
| `abyss-plugin-qr-craft` | v0.2 | → `:feature:qrcraft` 二维码工坊 |
| `abyss-plugin-disguise` | v0.3 伪装内置化 | → `:feature:disguise` 伪装四件套 |
| `abyss-plugin-terminal` | v0.8.0 大内置化 | → `:feature:terminal` 内置终端 |
| `abyss-plugin-python-lab` | v0.8.0 | → `:feature:scriptlab` 脚本实验室 |
| `abyss-plugin-sandbox` | v0.8.0 | → `:feature:sandbox` 隔离空间 |
| `abyss-plugin-media-lab` | v0.8.0 | → `:feature:media` 媒体实验室 |
| `abyss-plugin-network-guard` | v0.8.0 | → `:feature:netaudit` 流量审计 |
| `abyss-plugin-backup` | v0.8.0 | → `:feature:backup` 备份迁移 |
| `abyss-plugin-virtual-machine` | ADR-100 Linux 插件解耦 | → 收编为 `abyss-plugin-linux` 的 QEMU 执行域（`N-VM-*` / `DC-012` 由 `LIN-002` / `DC-102` 承接） |

</details>

> **纪律**：归档仓一律 `archived=true` 且索引移除，治理台账见 [HUB-014](docs/abyss-specs/04-插件生态/HUB-014-14个归档插件仓治理.md)；`tools/audit_archived_repos.py` 在 CI 里逐仓核对「GitHub archived 状态 ↔ 台账 ↔ 索引快照」，漂移即红（N-ENG-009）。

### 数据在仓库之间怎么流

| 方向 | 载体 | 校验 |
| --- | --- | --- |
| 开发仓 → 发布仓 | `tools/publish_release.py`（`RELEASE_TOKEN`） | 发布前 apksigner 指纹 == 发布者常量；`versionCode` 单调门禁 + 写后自检回读 |
| 发布仓 → 客户端 | `version.json` / `patches.json` / `changelog.json` + APK 资产 | SHA-256 强制校验 + 四域白名单 + 同签名门禁 |
| 插件仓 → 插件中心 | `plugin.json`（v2：provides / depends / capabilities） | `validate_plugin.py` 三处一致性门禁 |
| 插件中心 → 客户端 | `plugins.json` | `abyss-plugin-index-v1` schema + 运行时 `ChannelPolicy` 白名单兑底 |
| 插件仓 → 插件 | `abyss-patch-v1` 数据补丁（`patches/index.json`） | zip 三重防护 + 备份 / 回滚 |

## 🚀 构建与本地门禁

**合并判决的唯一事实源是 GitHub Actions**；同时提供同源本地门禁，杜绝「CI 绿本地红」（N-ENG-001）：

```bash
git clone https://github.com/abyss-tool/Abyss-Tools.git
cd Abyss-Tools
bash tools/local_gate.sh          # 全量：assembleDebug + assembleRelease + test + 全部 Python 门禁
bash tools/local_gate.sh --jvm    # 轻量：仅 Python 门禁（无需 JDK / Android SDK）
bash tools/local_gate.sh --gradle # 仅 Gradle 构建与单测
```

环境要求（**版本钉死，整组联动，勿单独升降**）：JDK 17 + Android SDK（compileSdk 37）+ Gradle 9.3.1 wrapper（自动拉取）+ Python 3.10+（仅 stdlib）。签名材料可选（`ABYSS_KEYSTORE_FILE` 等环境变量或 `local.properties`）—— 缺失时 release 自动降级为未签名产物，编译门禁照常。

**CI 门禁清单**（[.github/workflows/ci.yml](.github/workflows/ci.yml)）：

| 任务 | 内容 |
| --- | --- |
| `build` | `assembleDebug` + `assembleRelease`（签名材料经 secrets 注入，指纹恒定 + apksigner 实测校验 —— CI 绿即代表可发布）→ `test`（纯 JVM 单测）→ 双 APK artifact |
| `pr-lint` | PR 标题 Conventional Commits（`type(scope): 中文描述`） |
| `pr-guard` | PR diff 红线扫描：R1 死点击族 / R2 渠道 URL 白名单 / R3 SDK 整组 / R4 玻璃 API 归口 / R5 语言目录 / R6 工具链覆盖式回退 |
| `manifests` | `tools/local_gate.sh --jvm`（与本地同一入口）+ 归档仓漂移审计 |

**`--jvm` 的十四步 Python 门禁**（v0.12 M2 批次扩至 14 步）：

| # | 脚本 | 守什么 |
| :-: | --- | --- |
| 1 | `validate_manifests.py` | 通道夹具 schema + 版本单一事实源 |
| 2 | `validate_appinfo.py` | `AppInfo` ↔ `build.gradle.kts` ↔ README 版本一致（CORE-002） |
| 3 | `spec_lint.py` | 规格登记完整性：索引 ↔ 文件双向无孤儿（N-ENG-008） |
| 4 | `ui_text_budget.py` | UI 文案预算（UI-001） |
| 5 | `validate_release_notes.py` | 发布说明质量门禁，逐文件（N-ENG-010） |
| 6 | `lang_budget.py` / `validate_shell_templates.py` / `validate_lua.py` | 语言预算 + 目录白名单 + Shell 占位符 + Lua 策略包（N-LANG-001/003/004） |
| 7 | 门禁自测基线 | 循环所有实现 `--self-test` 的门禁：坏输入必须被拒（区分「规则修好」与「规则失灵」） |
| 8 | `landmark_check.py` | 地标完整性：已合入的功能入口必须仍在代码里（N-ENG-011，合并静默回退守卫） |
| 9 | `verified_action_guard.py` | 生效态断言：`VerifiedAction` 必须带 verify / rollback，禁假动作 / 静默吞错 / Composable 直调 Shizuku（SHL-009）+ 无障碍滥用红线（N-ACC-001 V4） |
| 10 | `ui_token_lint.py` | 业务页硬编码 token（颜色 / 形状 / 动效一律走主题 token） |
| 11 | `ui_state_matrix.py` | 四态控件四通道完备性（颜色 / 图标 / 形状 / 文案） |
| 12 | `ui_contrast_lint.py` | 已适配功能域 Text 显式取色（ARC-013 §7.2） |
| 13 | `dcl_guard.py` | DexClassLoader/PathClassLoader 构造点五类坏写法红线（N-DCL-001，归口 / 校验 / 内部存储） |
| 14 | `policy_contract_test.py` | 新契约夹具校验 + 坏输入自测（DC-015 / DC-016 / DC-017 / DC-018，N-SCR-001 / N-POL-001 / N-SCN-001 / N-VIZ-001）+ 遥测零网络静态断言（N-VIZ-001 AC-002） |

## 📦 发布与更新通道

```
tag v* ──→ release.yml ──→ assembleRelease（secrets 注入签名材料）
                              │  ↓ 发布前强制门禁：apksigner 指纹 == PublisherSignatures 常量
                              ▼ tools/publish_release.py（RELEASE_TOKEN）
              Abyss-Tools-Release：GitHub Release + APK 资产
              version.json / patches.json / changelog.json 同步滚动
              （versionCode 单调门禁 + 写后自检回读）
                              │
                              ▼ 客户端（安装包内的「检查补丁更新」）
              发现新版本 → 下载 → SHA-256 强制校验 → 域白名单 → PackageInstaller 安装
```

- **升版纪律**：版本号只住在 `core/common/.../AppInfo.kt`（v0.6.0 起单一事实源，`build.gradle.kts` 经推导），提交后打 `v*` tag 推送即发布；发布要点写在 `docs/release-notes/v<版本>.md`（一行一条）。
- **签名信任链**：v0.6.0 起 keystore / 口令**出库**（经 GitHub Actions secrets `ABYSS_KEYSTORE_B64` 等注入；历史入库副本视为公开的取舍与轮换路径见 [docs/SECURITY.md](docs/SECURITY.md)）；宿主自更新在「同签名门禁」之上额外硬校验发布者指纹常量。
- **secret 清单**：`ABYSS_KEYSTORE_B64` / `ABYSS_KEYSTORE_PASSWORD` / `ABYSS_KEY_ALIAS` / `ABYSS_KEY_PASSWORD`（签名）+ `RELEASE_TOKEN`（发布仓写入，建议 fine-grained PAT 只授目标仓 Contents 写权限）。
- **插件侧同构**：每个 `abyss-plugin-*` 仓的 `patch-release.yml` 发布 `abyss-patch-v1` 数据补丁；`Abyss-Plugins` 的 `sync-index.yml` 每日 / 手动聚合 `plugins.json`（运行时另有 `ChannelPolicy` 白名单兑底）。

## 🗺 路线图

对齐总体 SRS §6（完整判据见 `docs/abyss-specs/09-路线图与风险/`）：

| 阶段 | 主题 | 关键落地 | 状态 |
| --- | --- | :-- | :--: |
| v0.1.0 | 框架成型 | 三 tab 主界面（v0.9.13 起四 tab）/ 分类导航 / 插件框架 / 补丁更新引擎 | ✅ |
| v0.2.0 | 内置化重构 | 七个轻量工具并入主壳 / 构建器登记插件中心 / 插件 Shizuku 独立授权契约 | ✅ |
| v0.3.0 | 伪装四件套 + 新手引导 | 电量（dumpsys）/ 定位（Fake GPS 通道）/ 信号（svc · cmd connectivity）/ 机型（档案库） | ✅ |
| v0.4.0 | 内置七工具真实功能页 | 应用管理器 / Shizuku 工具箱 / 任务蓝图 / 自动化 / 灵动岛 / 动态壁纸 / 二维码工坊 + Android 15/16 适配矩阵 | ✅ |
| v0.5.0 | 伪装全面深化 | 机型三级程度 + 档案库 26 款 / 电量持续守护 / 定位轨迹与漂移三档 | ✅ |
| v0.6.0 | 信号伪装 + 信任链 P0 | 状态栏覆盖层 / 签名出库 / 发布者指纹硬校验 / 更新链 fail-closed | ✅ |
| v0.8.1 | 大内置化 + M3 进化 | 六重型插件内置化（终端 / 脚本 / 隔离 / 媒体 / 流量 / 备份）/ 系统控制中心 / 组件工坊 | ✅ |
| v0.9.0 | 组件银河 + 隐私与管控 | 四桌面组件家族 / 隐私四面板 / 任务蓝图双模式调度 / M3 组件落地 | ✅ |
| v0.10.0 | M1 信任链收官 | 通道清单 detached 签名 / 三插件首个切片 / 诊断中心 / 本地可复现门禁 / 归档仓漂移治理 | ✅ |
| v0.10.24 | Phase 1b 前半 | 伪终端渲染内核（VT/ANSI 单元格矩阵，N-TERM-001） | ✅ |
| v0.11.x | 产品级深化 | 系统控制中心性能页签 / 电量伪装电源控制 + STICKY 恢复 / 伪装开机自恢复 / Shizuku exec 选项化 | ✅ |
| v0.12 新能力批次 | Spec 方案（M2 ✅ → M3 ✅） | M2：签名脚本仓库 / 权限策略模板 / 无障碍代点下线 / 会话撤销中心；M3：场景化性能引擎（N-SCN-001 · 差异预览 + 逐字段读回断言）/ 设备健康时间线与本地遥测（N-VIZ-001 · WorkManager 默认关 + 零网络）；M3/M4 衔接：存量 FGS 类型化评估（N-CMP-002 §8） | ✅ |
| Phase 1b | 终端深化（后半） | 本地 bootstrap + PTY 进程管理（N-TERM-002） | ⬜ |
| Phase 2 | 任务系统与插件内核 | 任务蓝图调用链（N-BP-001 ✅ v0.10.22）+ DexClassLoader 插件加载（N-PLG-001 ⬜，前置安全门禁 N-DCL-001 已落地） | 🟡 |
| Phase 3 | 硬核功能接入 | 沙箱 Hook 层（机型档案消费方）/ Python 完整引擎（N-PY-001） | ⬜ |
| Phase 4 | 完善与结项 | Web 控制台（N-WEB-001 ⬜）/ 图标伪装（N-ICON-001 ✅ v0.10.23，无障碍依赖已于 v0.12 迁移 UsageStats）/ 阶段收口与文档归拢 | 🟡 |

## 🤝 参与贡献

欢迎在 fork 上提交改动。开始前请先读两份必读件：

- [AGENTS.md](AGENTS.md) —— 工程纪律（模块纪律 / 数据契约 / 提交纪律 / 工具链整组 / 仓库矩阵）
- [CONTRIBUTING.md](CONTRIBUTING.md) —— 提交步骤 / 本地门禁 / fork 上的 CI 语义 / 冲突处理

外部贡献通道的建档复盘见 [docs/EXTERNAL-CONTRIBUTION-RETRO.md](docs/EXTERNAL-CONTRIBUTION-RETRO.md)。

实践要点：

1. **改前先跑门禁**：`bash tools/local_gate.sh --jvm` 拿到与 CI 同源的结果。
2. **提交信息**用 Conventional Commits + 中文描述：`feat(core:update): 补丁引擎 …`；PR 标题同样受 `pr-lint` 约束。
3. **有意删除功能**必须同时改 `tools/landmarks.txt` —— 否则 N-ENG-011 地标门禁会红，那通常意味着某个基于旧 `main` 的分支把功能盖回去了。
4. **插件侧改动**：先改插件仓（含其 CI 校验），再同步插件中心索引。

## ⚖️ 许可与免责声明

本软件为受限许可（**UGRL v1.0**）软件：仅供个人学习与安全研究，**禁止再分发与商业使用**。内置系统级能力（Shell 执行 / 沙箱虚拟化 / 设备伪装），滥用可能违反你所在司法辖区的法律，风险由使用者独自承担。完整条款见 [LICENSE](LICENSE)，App 内亦内置同款声明（规格依据 `SRS-007` / `SEC-009`）。

---

<div align="center">
<sub>🕳 <b>Abyss Tools</b> · 深渊工具 —— 主壳轻，能力重；契约先于功能，门禁先于合并。</sub>
</div>