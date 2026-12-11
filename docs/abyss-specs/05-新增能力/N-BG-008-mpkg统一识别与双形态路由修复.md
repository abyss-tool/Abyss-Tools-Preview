# N-BG-008 · `.mpkg` 统一识别与双形态路由修复（PKGM / ZIP / 媒体）

> 深渊工具 Abyss Tools · 软件规格说明书（缺陷修复 · Spec 方案）
> 状态：**已实现 · 待真机回归（实现随本 PR 落库，JVM 单测与门禁全绿；真机矩阵按 §8.2 复验后关闭）** ｜ 优先级：**P0** ｜ 里程碑：**M1** ｜ 承载形态：**主壳内置（`:core:common` / `:feature:background` / `:feature:interactive` / `:feature:settings` / `:app`）** ｜ 基线：**v0.11.53 / versionCode 127 / commit `3244007`** ｜ 编制日期：**2026-12-08**

| 项 | 值 |
| --- | --- |
| 规格编号 | `N-BG-008` |
| 所属域 | 05-新增能力（缺陷修复族） |
| 承载形态 | 主壳内置；不新增 Gradle 模块、不新增第三方依赖、不动 `AppInfo.kt` 与工具链整组 |
| 当前状态 | 已实现 · 待真机回归（识别内核 / 路由器 / 双入口收敛 / 文档门禁已落库；真机矩阵 AC-001/007/010/011 待排期，如实标注） |
| 优先级 / 里程碑 | P0 / M1 |
| 组织与基线 | 2026-12-08 克隆 `github.com/abyss-tool/Abyss-Tools` main（959 文件，`3244007` / 2026-12-07 / v0.11.53 / code 127）逐行静态审计；组织页为 `https://github.com/abyss-tool`（组织主页不可直接 `git clone`，实际克隆对象为组织下开发仓与发布仓） |
| 关联规格 | `N-BG-001`（导入总规格）、`N-BG-003`（播放链）、`N-BG-005`（ZIP 形态 `.mpkg` 解包）、`N-BG-006`（PKGM 真实容器只读浏览器）、`N-BG-007`（魔数识别 / 首帧 / 双平面修复）、`DC-014`（abyss-background-v1，15 错误码）、`ADR-015`（D-6 本地解包边界 / D-9 脚本运行时另案）、`SEC-009`（日志脱敏）、`UI-001`（文案 ≤18 字）、`ARC-008`（纯 JVM 模块边界）、`N-ENG-001`（本地门禁）、`N-ENG-008`（Spec 驱动 / 编号唯一）、`QA-008`（追溯矩阵） |
| 标签 | .mpkg · PKGM 容器 · Wallpaper Engine · 双形态识别 · 两阶段校验 · 内容路由 · 零落盘 · fail-closed · 零契约变更 |

本规格编号 `N-BG-008`。建议落库路径：`docs/abyss-specs/05-新增能力/N-BG-008-mpkg统一识别与双形态路由修复.md`；落库时必须同步 §10 的索引、地标、追溯矩阵与门禁登记，否则 `spec_lint.py` 会报孤儿规格。

---

## 1. 问题定义

### 1.1 用户症状

| 症状 | 用户可观察表现 | 出现路径 |
| --- | --- | --- |
| **S1 · 主入口认不出** | 从「设置 → 外观 → 动态背景 → 导入动态壁纸」选中桌面 Wallpaper Engine 导出的真实 `.mpkg`，回执「认不出这个文件」，文件不落盘、清单 `revision` 不变 | `DynamicBackgroundCard.importAsset` |
| **S2 · 同名包两种命运** | 自制的 ZIP 形态 `.mpkg`（`PK\x03\x04` + `abyss-scene-v1` 的 `scene.json`）能解包并应用；真实导出包必然失败，用户无法理解差异 | `N-BG-005` 链 vs `N-BG-006` 链 |
| **S3 · 能力藏在另一个按钮** | 只有点「浏览包内容」并再选一次文件，才能看到真实包内容；该入口还有自己的 MIME 过滤，OEM Provider 报非 `octet-stream` / `application/zip` 时连选都选不中 | `DynamicBackgroundCard.browsePkg` |
| **S4 · 预期落差** | 即便浏览器打开，用户仍期待「能设为壁纸/能播放」；现有能力边界是只读浏览，无任何 UI 声明 | 能力边界管理 |

### 1.2 问题的本质（先统一口径）

本仓的 `.mpkg` **不是一种格式，而是两种互不相交的容器**，历史上被分在两条互不触碰的链路里：

| 形态 | 事实来源 | 头部特征 | 现有链路 | 能力 |
| --- | --- | --- | --- | --- |
| **A · ZIP 场景包** | `N-BG-005` / `MpkgContract` | `50 4B 03 04`，包内唯一且路径安全的 `scene.json`（schema `abyss-scene-v1`）+ 白名单媒体 | `MpkgExtractor` 解包 → 登记 `DC-014` | 可播放、可轻量互动 |
| **B · PKGM 明文偏移容器** | `N-BG-006` / `PkgmContract`，真实样本 `3422426571.mpkg`（9,495,134 字节 / 63 条目 / 数据区起点 3,150） | `u32 magicLen=8`（`08 00 00 00`）→ `PKGM` → 4 位 ASCII 版本（`0019`）→ `u32 entryCount` → 条目表 → 明文数据区 | `PkgmPackageDecoder` + `PkgmBrowserSheet`（独立按钮） | **只读浏览，不播放、不落盘、不登记** |

`N-BG-007` 把导入链收敛成「内容魔数为唯一权威」的 `BackgroundFileSignature`，但决策表只覆盖 9 类媒体魔数 + ZIP 本地头/尾标，**没有 PKGM 分支**；`N-BG-006` 又明确「零改动 `N-BG-005` 链」「不播放」，把 PKGM 浏览器挂在独立入口。二者叠加的结果就是：**B 形态从主导入链进入时，在分类器第一步就被判 `REJECTED`**——这就是「深渊工具认不出 mpkg 文件」的全部根因。

### 1.3 同名异义排除表（防口径膨胀）

外部生态里 `.mpkg` / `MPKG` 至少还有四类同名物，本规格**一律不受理**，只做防误判说明：

| 形态 | 结构 | 本仓处置 |
| --- | --- | --- |
| macOS meta-package `.mpkg` | 目录型 Bundle（`Distribution.dist` / `Packages/` / `Info.plist`）或 flat xar | Android 侧不受理；无本仓魔数 → `REJECTED` |
| MOTO Linux 手机 `.mpkg` | 历史 Linux 手机软件包（RPM/LZMA 变体） | 不受理，无魔数登记 |
| OpenMini `.mpkg` | 标准 ZIP + 根级 `manifest.json` / `hashes.json` / `index.html` | 走 ZIP 分支 → 无 `scene.json` → 「这是压缩包，不是壁纸包」 |
| Mojo 预编译包 | 4 字节 ASCII `MPKG`（`4D 50 4B 47`），扩展名 `.mojoc` | **防误判重点**：本仓 PKGM 判定必须带 `u32 magicLen` 前缀，裸 `MPKG` 四字节不命中 |
| 普通 ZIP / APK / docx | `PK\x03\x04` 但无唯一安全 `scene.json` | 沿用 `N-BG-007` D-2 精确拒绝 |

> 外部生态的 Wallpaper Engine 导出包还见过 `PKGM0014` 版本字符串（开源解包工具 `unmpkg` / `MPKG-to-MP4` 的头部描述），与本仓实测 `0019` 同构、仅版本字段不同。**版本号只做展示与诊断，绝不作为行为分支或放行依据**（沿用 `N-BG-006` §8 风险口径）。

### 1.4 范围与红线

- **范围内**：一级签名决策表、两阶段结构校验、统一路由、两个 SAF 入口行为收敛、PKGM 零落盘通道、人话回执与能力声明、单测/真机/门禁/文档同步。
- **范围外（明确不做）**：不播放 PKGM 包内场景/着色器/粒子/网页层；不把 PKGM 条目登记进 `DC-014` 清单；不改 `MpkgContract` / `MpkgExtractor` 的 ZIP 解包语义；不执行任何包内脚本；不联网 Workshop；不改 `feature/wallpaper/*`、`core/appearance/*`、`vendor/backdrop/*`；不新增 Gradle 模块、第三方依赖；不改 `AppInfo.kt`、工具链、SDK 档位；不改 `DC-014` schema 与 15 个错误码族；不实现 macOS / MOTO / OpenMini / Mojo 形态。
- **交付边界**：本轮为**方案交付 + 静态审计**，代码块为实现骨架，落库以 GitHub Actions 绿灯为唯一合并依据；真机表现按 §8.2 矩阵复验后关闭。

---

## 2. 现状锚点（v0.11.53 / `3244007` 逐行实测）

| 锚点 | 实测结论 |
| --- | --- |
| `core/common/.../background/BackgroundFileSignature.kt` | `SourceKind = MEDIA / MPKG / REJECTED`；魔数表 9 类媒体（JPEG/PNG/WEBP/动 WEBP/GIF/HEIF/MP4/WEBM）+ `PK\x03\x04` / `PK\x05\x06` / `PK\x07\x08`；`EXT_CANDIDATES` 10 个媒体扩展名，**无 `mpkg`**；`sniff()` 末段魔数不命中即 `REJECTED("认不出这个文件")`；`HEAD_BYTES` 消费方只给 32 字节 |
| `feature/background/.../SourceResolver.kt` | `HEAD_BYTES = 32`、`MAX_INCOMING_BYTES = 32MiB`；`resolve()` 把整个 URI 流式复制到 `.incoming/<uuid>.tmp` 并算 SHA-256；`zipHasScene()` 用 `ZipFile` 只枚举条目名；`DISPLAY_NAME` / `getType` 仅作线索 |
| `feature/settings/.../DynamicBackgroundCard.kt` | `importMedia.launch(arrayOf("*/*"))`；`importAsset()` 中 `zipHead` 只判 `head[0]=='P' && head[1]=='K'`，`zipHasScene = zipHead && SourceResolver.zipHasScene(file)`；`when (signature.kind)` 三分派（MPKG → `MpkgExtractor`、MEDIA → 网关、REJECTED → 人话）；成功文案 `MPKG → "壁纸包已解包"`；成功后无条件执行静态背景让位 |
| `feature/settings/.../DynamicBackgroundCard.kt` | `browsePkg.launch(arrayOf("application/octet-stream", "application/zip"))` 独立选择器 → `PkgmPackageDecoder.open(context, uri)` → `PkgmBrowserSheet`；与导入链零共享识别逻辑 |
| `core/common/.../background/PkgmContract.kt` | `MAGIC="PKGM"`；`MAX_ENTRIES=2048` / `MAX_PATH_BYTES=260` / `MAX_PACKAGE_BYTES=256MiB` / `HEAD_PROBE_BYTES=2MiB`；`decode(headBytes, fileSize)` 全维度 fail-closed（magicLen ∈[8,64]、版本 4 位 ASCII 数字、条目数、路径穿越、严格 UTF-8、偏移越界、数据区闭合） |
| `feature/background/.../PkgmPackageDecoder.kt` | `open()` 用 `openAssetFileDescriptor(uri,"r")` 探读 `min(2MiB, fileSize)` 并交给契约；`readEntry()` 按 `dataRegionStart + dataOffset` 逐条随机访问、短读失败；零落盘 |
| `feature/settings/.../PkgmBrowserSheet.kt` | 三平面只读浏览器（概览 / 条目列表 / JSON·文本·图片·二进制元信息）；不写清单、不递增 `revision` |
| `core/common/.../background/MpkgContract.kt` | ZIP 链白名单：媒体 8 扩展名 + `scene.json`；`MAX_ENTRIES=64` / `MAX_UNPACKED_BYTES=64MiB` / `MAX_RATIO=64`；`SCENE_SCHEMA="abyss-scene-v1"` |
| `feature/interactive/.../MpkgExtractor.kt` | `extract(snapshot)` → `ZipFile` → `inspect` → 落盘 `packages/<sha>/` → scene 解析 → 主媒体魔数判定 → `kind` 归一 → `register()` 一次原子写 |
| `core/common/.../background/BackgroundErrors.kt` / `BackgroundModels.kt` | `Throwable.toHumanMessage()`；`BackgroundErrorCode` 15 码，含 `E_BG_MPKG_INVALID("壁纸包打不开")` / `E_BG_MPKG_BOMB("壁纸包结构异常")` / `E_BG_UNSUPPORTED_MIME("这个格式不支持")` |
| `docs/abyss-specs/SPEC-INDEX.md` | 已登记 292 份规格；`05-新增能力/` 89 份；`N-BG-001`~`007` 全部「已实现 · 待真机回归」；`N-BG-008` 编号空闲 |
| `tools/local_gate.sh` | 15 步 Python 门禁；`spec_lint.py` 要求索引登记 + 头部三字段（规格编号 / 当前状态 / 优先级 / 里程碑）+ 正文反引号登记编号；`landmark_check.py`、`ui_text_budget.py`、`pr_guard.py` 同链 |
| `docs/abyss-specs/05-新增能力/N-BG-007...md` | §3 R-01~R-17、§13 WBS、§16 交付边界：明确「不改 `PkgmPackageDecoder` / `PkgmBrowserSheet`（N-BG-006）」—— 本规格是对该边界的**补集**，不是对 N-BG-007 的推翻 |

---

## 3. 根因分析（RCA）

> 编号从 R-18 起，接续 `N-BG-007` 的 R-01~R-17，避免追溯矩阵冲突。证据等级：**A = 代码静态可确定**；**B = 依赖 OEM / Provider 行为**；**C = 设计级矛盾**。

| ID | 链路 | 代码位置 | 机理 | 症状 | 等级 |
| --- | --- | --- | --- | --- | --- |
| **R-18** | 分类器 | `BackgroundFileSignature.sniff` | PKGM 头部前 4 字节是 `08 00 00 00`（`magicLen`），第 5~8 字节才是 `PKGM`；决策表无 PKGM 分支 → `matchMedia` 不命中、`isZipLocalHeader` 不命中、`isZipEndMarker` 不命中 → 落 `REJECTED("认不出这个文件")` | S1 / S2 | A |
| **R-19** | 扩展名线索 | `EXT_CANDIDATES` / `extCandidateOf` | `.mpkg` 不在媒体扩展名候选表；SAF `DISPLAY_NAME` 又常缺后缀或为 `document:42`；即使拿到 `xxx.mpkg` 也只会被当「未知魔数 + 非媒体扩展名」拒绝 | S1 | A |
| **R-20** | 能力割裂 | `DynamicBackgroundCard` 两处 launcher | `N-BG-006` 把 PKGM 浏览器做成**独立 SAF 选择器**，`N-BG-005/007` 导入链完全不知道 PKGM 存在；用户从主入口选真实包必然失败，且没有「可以改点另一个按钮」的提示 | S1 / S3 | C |
| **R-21** | 探读深度 | `SourceResolver.HEAD_BYTES=32` vs `PkgmContract.HEAD_PROBE_BYTES=2MiB` | 32 字节只够识别 `magicLen + PKGM + 版本 + entryCount`，**不足以覆盖条目表**；若把 32 字节命中直接当合法包，就会把「认得出」变成「打不开」甚至误放行坏包 | S1 | A |
| **R-22** | 体积门 / IO 通道 | `MAX_INCOMING_BYTES=32MiB` vs `MAX_PACKAGE_BYTES=256MiB` | 导入链无条件整包复制到私有临时区；>32MiB 的真实 WE 壁纸包先吃 `E_BG_RANGE`，且「零落盘浏览」纪律被整包复制破坏。两条链的体积口径从未对齐 | S1 / S3 | A / C |
| **R-23** | 入口过滤 | `browsePkg.launch(arrayOf("application/octet-stream","application/zip"))` | 与 `N-BG-007` FR-001「`*/*`，能不能用交应用层判定」纪律相反；OEM 把 `.mpkg` 报成 `application/vnd.*` / `null` 时系统选择器直接拦掉 | S3 | A / B |
| **R-24** | URI 打开次数 | `SourceResolver.resolve` + `PkgmPackageDecoder.open` | 若把 PKGM 硬塞进现有链：先整包复制一次 URI，再 `openAssetFileDescriptor` 一次；授权撤销 / Photo Picker 来源下第二次打开可能失败（`E_BG_URI_REVOKED`），且违反 R-13「URI 只读一次」的收敛方向 | S1（偶发） | B |
| **R-25** | 回执语义 | `importSuccessText` / `onSuccess` | `MPKG → "壁纸包已解包"` 对 PKGM 不成立（只读浏览、零清单写入）；成功后还会执行「静态背景让位」，把一次纯浏览变成状态变更 | S4 | A |
| **R-26** | 同名异义冲突 | `MpkgContract.isSceneEntryName` vs WE `scene.json` | 两个形态都叫 `scene.json`，但 ZIP 链要求 `abyss-scene-v1` schema + 白名单媒体，PKGM 内是 WE 场景 JSON / `.tex` / `.mdl` / 着色器；按文件名把 PKGM 塞进 ZIP 解包链必然 `E_BG_MPKG_INVALID` 或「非白名单条目」 | S2 | A |
| **R-27** | 防误判 | 裸 `MPKG` 四字节 | 外部存在以 ASCII `MPKG` 为魔数的预编译包；若一级签名只判「含 PKGM 子串」或裸 4 字节，会误放行非壁纸包 | 安全 | A |

**根因总览**：不是「少加一个扩展名」，而是**识别 → 结构校验 → 路由 → 回执**四段在 B 形态上整体缺位。只把 `.mpkg` 加进 `EXT_CANDIDATES` 会把 PKGM 误判成媒体（更糟）；只把 PKGM 塞进 `MpkgExtractor` 会踩 R-26。正确解法是**双形态一等公民 + 两阶段校验 + 单路由器分派**。

---

## 4. 目标、原则与关键决策

| 编号 | 目标 |
| --- | --- |
| G-1 | 真实 PKGM `.mpkg` 从**任一 SAF 入口**都能被认出，并自动进入正确的处理链；非法/损坏包给人话、可行动回执 |
| G-2 | ZIP 场景包、9 类媒体、普通 ZIP / APK 的既有判定**零回归**（`N-BG-007` 全部 FR/AC 继续成立） |
| G-3 | PKGM 通道零落盘、零清单写入、不执行条目内容；≤256MiB 包不再被 32MiB 前置门误杀 |
| G-4 | 用户能一眼分清「已解包并可播放」与「仅可浏览」，不再出现「认不出」与「打开即以为能设壁纸」的预期落差 |
| G-5 | `DC-014` schema、15 错误码、`AppInfo.kt`、Gradle 模块图、第三方依赖坐标零变更 |
| G-6 | 索引 / 地标 / 追溯矩阵 / 门禁同步，CI 为唯一合并事实源 |

| 决策 | 内容 | 理由 |
| --- | --- | --- |
| **D-1** | 双形态一等公民：内部以 `MpkgContainerKind { ZIP_SCENE, PKGM, NONE }` 表达；对外 `SourceKind` 保留既有 `MPKG`（语义收敛为 ZIP 形态）并**新增** `MPKG_PKGM` | 不破坏 `N-BG-007` 既有单测与调用点；两形态语义不再靠「哪个按钮」区分 |
| **D-2** | 两阶段识别：Stage-1 用 ≤32 字节做**签名路由**（只判 `magicLen + PKGM`，输出候选 + `needsStructuralProbe=true`）；Stage-2 用 ≤2MiB 头部跑 `PkgmContract.decode` 全维度校验，**通过才叫合法包** | 解 R-18 / R-21 / R-27；一级命中不等于放行 |
| **D-3** | 双 IO 通道：媒体 / ZIP 继续走整包复制通道（≤32MiB，改由 `SourceResolver.resolveFrom(afd, …)` 复用 Stage 0 描述符，`resolve()` 既有语义保留作降级）；PKGM 走**零落盘 URI 直读**通道（同一 `AssetFileDescriptor` 局部读 32B + 2MiB，不复制整包，256MiB 上限由契约管） | 解 R-22 / R-24；两条链的体积口径各归其位，正常路径 URI 只打开一次 |
| **D-4** | 单路由器 `MpkgImportRouter`（`:feature:background`）统一收口两个 SAF 入口；`importMedia` 与 `browsePkg` 都改 `*/*`，共享 `handleRoute()`；浏览入口只受理 `MPKG_PKGM`（其余人话提示「请用导入入口」） | 解 R-20 / R-23；消掉两套识别逻辑，保留按钮仅作可发现性 |
| **D-5** | 能力边界不扩张：PKGM = 只读浏览，不播放、不登记 `DC-014`、不改 `spec.enabled` / `activeId` / `revision`、不执行脚本；ZIP 链与 `N-BG-006` 浏览器本体零改动 | 承接 `ADR-015` D-6 / D-9、`N-BG-006` §1.3 |
| **D-6** | 延续 `N-BG-007` D-1「内容魔数为唯一权威」；`.mpkg` 扩展名只作**容器提示**：魔数不命中且名字像 `.mpkg` → 回执「文件类型不匹配」（比「认不出」更可行动），**绝不因此放行** | 解 R-19；不放宽 fail-closed |
| **D-7** | 错误码族保持 15 个不变；新增的是内部 `SignatureResult` 字段与人话 reason 分类；UI 全程 `toHumanMessage()`，无 `E_BG_*` 英文码 | `DC-014` 零契约变更 |
| **D-8** | 纯 JVM 判定归 `:core:common`；Android 侧协调归 `:feature:background`；UI 归 `:feature:settings`；零新模块 / 零第三方依赖 / 零 SDK 档位变更 | `AGENTS.md` 模块纪律 5、`ARC-008` |

---

## 5. 详细设计

### 5.1 统一数据模型（`:core:common` 纯 JVM，可单测）

```kotlin
/** 容器形态（本规格新增；ZIP_SCENE = N-BG-005，PKGM = N-BG-006）。 */
enum class MpkgContainerKind { NONE, ZIP_SCENE, PKGM }

object BackgroundFileSignature {
    enum class SourceKind { MEDIA, MPKG, MPKG_PKGM, REJECTED }   // MPKG 保留既有语义

    data class SignatureResult(
        val kind: SourceKind,
        val mime: String?,
        val assetKind: String?,
        val ext: String?,
        val reason: String?,
        val extCandidate: Boolean = false,
        // ── 本规格新增（内部模型，不进 DC-014 清单）──
        val container: MpkgContainerKind = MpkgContainerKind.NONE,
        val needsStructuralProbe: Boolean = false,  // PKGM 一级命中恒 true
        val containerVersion: String? = null,       // 仅展示 / 脱敏诊断，不做行为分支
    )

    fun isPkgmHeader(head: ByteArray): Boolean       // 一级签名，见 §5.2
    fun sniff(head, displayName, declaredMime, zipHasScene): SignatureResult
    fun zipHasSceneJson(entryNames: List<String>): Boolean   // 零改动
}
```

兼容约束：`MPKG` 仍代表 ZIP 形态，`BackgroundFileSignatureTest` 中 `ZIP 加唯一 scene 判定为 MPKG（D-2）` 等断言**不得改动**；`MPKG_PKGM` 是新增分支；`container` 对 `MPKG` 恒为 `ZIP_SCENE`、对 `MPKG_PKGM` 恒为 `PKGM`、对 `MEDIA`/`REJECTED` 恒为 `NONE`。

### 5.2 PKGM 一级签名（数值即规格）

多字节整数一律小端；`head` 只需 `SourceResolver.HEAD_BYTES = 32` 即可判定：

```
偏移 0x00  u32  magicLen        （与 PkgmContract 同源：8 ≤ magicLen ≤ 64；样本 = 8）
偏移 0x04  4B   magic           = "PKGM"（ASCII 50 4B 47 4D）
偏移 0x08  nB   version         = magicLen - 4 字节 ASCII 数字（样本 "0019"，4 位）
偏移 0x0C  u32  entryCount      （仅要求字节存在，数值合法性交给 Stage-2）
```

`isPkgmHeader(head)` 判定顺序（全部满足才命中，任一不满足即不命中）：

1. `head.size >= 4` 且 `u32(head,0) ∈ [8, 64]`；
2. `head.size >= 4 + magicLen + 4`（能读到 `entryCount` 字段）；
3. `asciiEq(head, 4, "PKGM")`；
4. 版本区 `head[8 .. 4+magicLen)` 全为 ASCII 数字（长度合法性由 Stage-2 复核）。

命中后返回：

```kotlin
SignatureResult(
    kind = SourceKind.MPKG_PKGM,
    mime = null, assetKind = null, ext = null, reason = null,
    extCandidate = false,
    container = MpkgContainerKind.PKGM,
    needsStructuralProbe = true,
    containerVersion = ascii(head, 8, minOf(4, magicLen - 4)),  // 如 "0019"
)
```

**仲裁顺序**（延续 `N-BG-007` D-1，新增第 ② 步）：

1. `head` 为空 → `REJECTED("认不出这个文件")`；
2. 命中媒体魔数 → `MEDIA`（9 类决策表零改动）；
3. 命中 `isPkgmHeader` → `MPKG_PKGM` 候选（**先于 ZIP 家族**，二者头字节不重叠）；
4. `PK\x03\x04` + `zipHasScene` → `MPKG`（`container = ZIP_SCENE`）；`PK\x05\x06` / `PK\x07\x08` 或普通 ZIP → `REJECTED("这是压缩包，不是壁纸包")`；
5. 魔数不命中 → `displayName` 媒体扩展名二次候选（`extCandidate=true`，须解码探测确认）；若名字以 `.mpkg` 结尾（大小写不敏感）→ `REJECTED("文件类型不匹配")`；
6. 其余 → `REJECTED("认不出这个文件")`；`declaredMime` 永不单独放行。

> **防误判 R-27**：裸 ASCII `MPKG`（`4D 50 4B 47`）无 `u32 magicLen` 前缀，第 1 步即不命中；`PKGM` 必须位于偏移 4 且带长度前缀。

### 5.3 两阶段校验与统一路由（`:feature:background` 新增 `MpkgImportRouter.kt`）

```kotlin
sealed interface ImportRoute {
    /** 是否改变动态背景状态（决定是否执行静态让位与成功文案口径）。 */
    val mutatesBackground: Boolean

    data class Media(val snapshot: SourceSnapshot,
                     val signature: SignatureResult) : ImportRoute { override val mutatesBackground = true }

    data class ZipScene(val snapshot: SourceSnapshot,
                        val signature: SignatureResult) : ImportRoute { override val mutatesBackground = true }

    /** N-BG-006 只读浏览：零落盘、零清单写入。 */
    data class PkgmBrowse(val opened: PkgmPackageDecoder.OpenedPackage) : ImportRoute {
        override val mutatesBackground = false
    }

    data class Rejected(val human: String) : ImportRoute { override val mutatesBackground = false }
}

object MpkgImportRouter {
    fun resolve(context: Context, uri: Uri, repo: BackgroundRepository): Result<ImportRoute>
}
```

**Stage 0 · 局部探测（URI 只打开一次）**

1. `context.contentResolver.openAssetFileDescriptor(uri, "r")` → `afd`；`fileSize = afd.length`（若返回 `AssetFileDescriptor.UNKNOWN_LENGTH`，改查 `OpenableColumns.SIZE` 交叉取得，仍未知即 `E_BG_URI_REVOKED` 人话）；`DISPLAY_NAME` / `getType` 仅作线索（取不到不阻断）；
2. `afd.createInputStream()` 读前 `HEAD_BYTES = 32` 字节 → `head32`（短读按实际长度，空文件走拒绝）；
3. 取持久化授权仍 best-effort（Photo Picker 无此语义不阻塞）；
4. **该 `afd` 贯穿三个分支**：媒体 / ZIP 分支交给 `resolveFrom(afd, …)` 完成整包复制，PKGM 分支继续 Stage 2 局部探读；正常路径下 URI 只打开一次，整份字节只搬运一次（`N-BG-007` FR-002 口径不退化）。

**Stage 1 · 签名路由**

`BackgroundFileSignature.sniff(head32, displayName, declaredMime, zipHasScene = false)`：

| 结果 | 动作 |
| --- | --- |
| `MEDIA` | 复用 Stage 0 的 `afd` → `SourceResolver.resolveFrom(afd, …)`（整包复制一次）→ `ImportRoute.Media`；后续 `SafBackgroundAssetGateway.import/register` 零改动 |
| `MPKG`（ZIP 形态） | 复用同一 `afd` → `SourceResolver.resolveFrom(afd, …)` → `SourceResolver.zipHasScene(file)` 复核一次 → `ImportRoute.ZipScene`；后续 `MpkgExtractor.extract/register` 零改动 |
| `MPKG_PKGM` | 进入 Stage 2（**不调用任何 `resolve*()`，不复制整包**） |
| `REJECTED` | 关闭 `afd` → `ImportRoute.Rejected(signature.reason ?: "这个格式不支持")` |

> ZIP 形态之所以先给 `zipHasScene=false` 再复核，是因为 Stage 0 只有 32 字节、无法枚举 ZIP 条目；复核沿用 `N-BG-007` FR-004 口径，不改变判定结论。
> 若 Provider 的同一 `afd` 无法再次 `createInputStream()`（B 级风险），媒体 / ZIP 分支降级为关闭 fd 后调用既有 `SourceResolver.resolve()`（第二次打开，仅此一条降级路径），PKGM 分支降级见 Stage 2 第 4 步；两条降级都不重复搬运整份字节。

**Stage 2 · PKGM 结构校验（同一 `afd`，fail-closed）**

1. `head2 = minOf(PkgmContract.HEAD_PROBE_BYTES(2MiB), fileSize)`；再次 `afd.createInputStream()` 读取该长度（**同一描述符、局部读、不整包进内存**）；`read < head2` → `E_BG_URI_REVOKED` 人话；
2. `PkgmContract.decode(head2, fileSize)` → `Result<PkgmManifest>`；失败按 `ContractException.code` 映射 `E_BG_MPKG_INVALID` / `E_BG_MPKG_BOMB` / `E_BG_PATH_TRAVERSAL` 人话，**绝不降级成「认得出但打不开」**；
3. 成功 → `PkgmPackageDecoder.OpenedPackage(manifest, uri, fileSize)` → `ImportRoute.PkgmBrowse`；
4. 若 Provider 不支持同一 `afd` 二次 `createInputStream()`（B 级风险）→ 降级：关闭 fd，由 `PkgmPackageDecoder.open(context, uri)` 独立打开一次完成 2MiB 探读（**最多两次局部打开，仍不复制整包**）；两次都失败 → `E_BG_URI_REVOKED` 人话。

**Stage 3 · UI 分派（`DynamicBackgroundCard.handleRoute`）**

| Route | 动作 | 静态让位 | Snackbar |
| --- | --- | --- | --- |
| `Media` / `ZipScene` | 沿用 `N-BG-007` 的网关 / 解包器 + 真实闸门快照 | 执行 | 既有文案（`MPKG` → 「壁纸包已解包」） |
| `PkgmBrowse` | `browserPackage = opened` → `PkgmBrowserSheet` | **跳过**（`mutatesBackground=false`） | 「已打开包内容」 |
| `Rejected` | 不改任何状态 | 跳过 | `toHumanMessage()` 人话 |

`finally` 清场：媒体 / ZIP 沿用 `snapshot.file.delete()`；PKGM 通道无临时文件，`afd` 必须 `use{}` 关闭；失败时 `.incoming/` 无半份产物、清单 `revision` 不变。

### 5.4 `SourceResolver` 改造（最小增量）

| 项 | 决策 |
| --- | --- |
| `resolve()` | **零改动**（既有公开入口保留，含 32MiB 前置门、流式 SHA-256、`DISPLAY_NAME`、`zipHasScene`；作为 Provider 降级路径与既有调用点） |
| 新增 `resolveFrom(afd, …)` | 与 `resolve()` 同一份复制 / 校验实现，只把字节源换成 Stage 0 已打开的 `AssetFileDescriptor`（从 `afd.createInputStream()` 起读）；保证正常路径 URI 只打开一次、整份字节只搬运一次 |
| 新增 `probe(context, uri): Result<ProbeSnapshot>` | 只开一次 `AssetFileDescriptor`，返回 `head32 / fileSize / displayName / declaredMime / afd`；供 `MpkgImportRouter` Stage 0 使用 |
| 新增 `readHead(afd, n)` | 局部读取工具，短读不吞错；`n` 上限 `PkgmContract.HEAD_PROBE_BYTES` |
| `MAX_INCOMING_BYTES = 32MiB` | 保持不变，**仅约束整包复制通道**；PKGM 的 256MiB 上限由 `PkgmContract` 独立承担，两处常量必须在注释里互相指向，杜绝后续误「对齐」 |

### 5.5 `PkgmPackageDecoder` 改造（兼容优先）

- 保留 `open(context, uri)` 公开签名（`browsePkg` 降级路径与 `N-BG-006` 单测继续可用）；内部抽出 `decodeHead(headBytes, fileSize, uri): Result<OpenedPackage>`，让 `MpkgImportRouter` 的 Stage 2 复用同一套校验与错误映射，**杜绝两套 decode 口径漂移**。
- 新增 `openFromDescriptor(uri, afd, head2, fileSize)`（可选，若 Stage 2 直接复用 `decodeHead` 则不必新增）。
- `OpenedPackage` 字段零变更；`readEntry` / `readText` / `decodeImage` 零改动（浏览器逐条 `openInputStream(uri)`，授权撤销 → `E_BG_URI_REVOKED` 人话）。
- `PkgmContract` / `PkgmBrowserSheet` **零改动**（承接 `N-BG-007` §11「不动」清单）。

### 5.6 `DynamicBackgroundCard` / UI 改造

1. `importMedia` 与 `browsePkg` 统一 `launch(arrayOf("*/*"))`；两者回调共用 `handleRoute()`。
2. 删除 `importAsset()` 内 `zipHead` 手判 `'P''K'` 与「浏览入口独立解码」两条分叉，改为 `MpkgImportRouter.resolve()` 单入口；`importAsset()` 可保留为薄封装（减少 diff）。
3. `browsePkg` 语义收敛：只受理 `MPKG_PKGM`；若路由返回 `Media` / `ZipScene` → 回执「请用导入入口」（≤18 字），不改状态；`Rejected` 照常人话。
4. `onSuccess` 分支按 `route.mutatesBackground` 决定是否执行「静态背景让位」；`importBusy` 在所有分支复位。
5. 能力声明追加一条「桌面包仅可浏览」（7 字），与既有「玻璃取低频帧」「玻璃取底栏区域画面」「手机端不运行桌面互动脚本」并列；`Text` 全显式取色（`N-UI-002` FR-003）、零硬编码 token。
6. 全部失败 `toHumanMessage()`；诊断日志只记脱敏 `container / version / reason / code`，不记 URI 路径、文档 id、条目原文（`SEC-009`）。

### 5.7 UI 文案表（UI-001：≤18 字、中文、无英文码）

| 场景 | 文案 | 来源 |
| --- | --- | --- |
| PKGM 浏览成功 | 已打开包内容 | 本规格新增 |
| ZIP 解包成功 | 壁纸包已解包 | 既有 |
| 媒体导入成功 | 动图已应用 / 视频已应用 / 背景已应用 | 既有 |
| 魔数不命中但名字像 `.mpkg` | 文件类型不匹配 | 既有 `REASON_MISMATCH` 复用 |
| 普通 ZIP / APK | 这是压缩包，不是壁纸包 | 既有 `REASON_PLAIN_ZIP` |
| 未知魔数 | 认不出这个文件 | 既有 `REASON_UNKNOWN` |
| 浏览入口选到非 PKGM | 请用导入入口 | 本规格新增 |
| PKGM 结构校验失败 | 壁纸包打不开 / 壁纸包结构异常 | `E_BG_MPKG_INVALID` / `E_BG_MPKG_BOMB` 既有 |
| 能力边界 | 桌面包仅可浏览 | 本规格新增 |

### 5.8 安全与失败语义（fail-closed 矩阵）

| 场景 | 行为 |
| --- | --- |
| 一级命中 PKGM、Stage-2 结构非法 | 不进浏览器；`E_BG_MPKG_INVALID` / `E_BG_MPKG_BOMB` 人话；零落盘、零清单写入 |
| `magicLen` 越界 / 版本非 4 位数字 / 条目数 0 或 >2048 / 路径穿越 / 非法 UTF-8 / 偏移越界 / head 探读不足 | 全部沿用 `PkgmContract.decode` 既有拒绝族，**不因「先认出来」放宽任一维** |
| `fileSize > 256MiB` | `E_BG_MPKG_BOMB`「壁纸包结构异常」；不读 2MiB 之外的字节 |
| 32MiB < fileSize ≤ 256MiB 的 PKGM | 正常浏览（零落盘通道不经 32MiB 前置门） |
| 短读 / 授权撤销 / Provider 不支持二次流 | `E_BG_URI_REVOKED`「原文件不可用」；不重试整包复制 |
| 裸 `MPKG` 魔数 / 普通 ZIP / APK / docx | 不命中或精确拒绝；不进任何解包链 |
| PKGM 内脚本 / 着色器 / `.tex` / `.mdl` / 网页层 | 只展示元信息或原文，不执行、不渲染、不落盘 |
| ZIP 形态包的脚本 / so / dex / html 条目 | 沿用 `MpkgContract.inspect` 直接整包拒绝（零改动） |
| 清单 / 隐私 | PKGM 通道不写 `DC-014`、不递增 `revision`、不落 SAF 文档 id；`uriRef` 既有 `"saf:imported"` 口径不变 |

### 5.9 数据契约影响（`DC-014`）

| 项 | 决策 |
| --- | --- |
| `BackgroundSpec` / `BackgroundAsset` / `PackageConfig` 字段 | **零变更** |
| `BackgroundErrorCode`（15 码） | **零变更**；本规格只复用既有码与人话分类 |
| `KIND_WHITELIST` / `MIME_WHITELIST` / `EXT_WHITELIST` | **零变更**；`MPKG_MEDIA` 旧清单兼容读取保持 |
| `SignatureResult` 新增字段 | 内部判定模型，不序列化、不进清单、不进发布通道 |
| `playbackGate` / `samplePolicy` / `mode` | PKGM 浏览路径完全不触碰；媒体 / ZIP 路径沿用 `N-BG-007` §5.5 真实快照 |
| 测试夹具 | `background_manifest*.json` 全部保持；新增 PKGM 头部字节夹具放 `core/common/src/test/kotlin`（同 `PkgmContractTest.Builder` 风格），不改资源夹具 schema |
| 发布通道 | `version.json` / `patches.json` / `changelog.json` 零改动；本能力纯本地、零出站请求 |

---

## 6. 功能需求（FR）

| 编号 | 需求描述（原子、可验证） | 实现锚点 | RC |
| --- | --- | --- | --- |
| FR-001 | `SourceKind` 新增 `MPKG_PKGM`，`MPKG` 既有语义与全部既有单测断言保持不变 | `BackgroundFileSignature` | R-18 / D-1 |
| FR-002 | `SignatureResult` 新增 `container` / `needsStructuralProbe` / `containerVersion`，纯 JVM、默认值保证二进制兼容 | `BackgroundFileSignature` | D-1 |
| FR-003 | 实现 `isPkgmHeader`：小端 `magicLen ∈[8,64]` + 偏移 4 `PKGM` + 版本区 ASCII 数字 + 头部长度覆盖 `entryCount`；裸 `MPKG` 四字节必须不命中 | `BackgroundFileSignature` | R-18 / R-27 |
| FR-004 | 仲裁顺序按 §5.2 六步；PKGM 判定先于 ZIP 家族；`declaredMime` 永不单独放行 | `BackgroundFileSignature.sniff` | R-18 / D-6 |
| FR-005 | `.mpkg` 扩展名（大小写不敏感）只作容器提示：魔数不命中 → `REJECTED("文件类型不匹配")`，不得进 `EXT_CANDIDATES`、不得放行 | `BackgroundFileSignature` | R-19 |
| FR-006 | ZIP 形态判定保持 `PK\x03\x04` + 唯一安全 `scene.json`；`container = ZIP_SCENE`；普通 ZIP / APK / 空包 / 分卷精确拒绝 | `BackgroundFileSignature` / `SourceResolver` | R-26 / G-2 |
| FR-007 | `SourceResolver.probe()` 一次 `AssetFileDescriptor` 产出 `ProbeSnapshot`；新增 `resolveFrom(afd, …)` 复用同一描述符整包搬运；`resolve()` 既有语义零改动（仅作降级） | `SourceResolver` | R-24 / D-3 |
| FR-008 | `MpkgImportRouter.resolve()` 实现 Stage 0~2；正常路径三个分支共用同一 `afd`、URI 只打开一次；PKGM 分支**不调用**任何 `resolve*()`、不整包复制、不受 32MiB 前置门约束 | `MpkgImportRouter` | R-22 / R-24 |
| FR-009 | Stage 2 必须在同一 `afd` 局部读 ≤2MiB 头部并跑 `PkgmContract.decode`；结构校验通过才产出 `PkgmBrowse`；失败按既有错误码人话 | `MpkgImportRouter` / `PkgmContract` | R-21 / D-2 |
| FR-010 | Provider 不支持二次 `createInputStream` 时降级为 `PkgmPackageDecoder.open()` 一次独立局部打开；最多两次局部打开，仍不复制整包 | `MpkgImportRouter` | R-24 |
| FR-011 | `PkgmPackageDecoder` 抽出 `decodeHead()` 复用同一校验与错误映射；`open()` 签名、三平面读取、`PkgmContract` / `PkgmBrowserSheet` 零改动 | `PkgmPackageDecoder` | D-5 |
| FR-012 | 两个 SAF 入口统一 `*/*` 并共用 `handleRoute()`；浏览入口只受理 `MPKG_PKGM`，其余回执「请用导入入口」 | `DynamicBackgroundCard` | R-20 / R-23 / D-4 |
| FR-013 | `ImportRoute.mutatesBackground` 决定是否执行静态让位；PKGM 浏览不改 `enabled` / `activeId` / `revision`、不写清单 | `DynamicBackgroundCard` | R-25 / D-5 |
| FR-014 | 成功 / 失败文案按 §5.7；全部失败走 `toHumanMessage()`，UI 无 `E_BG_*`、无英文堆栈 | `DynamicBackgroundCard` / `BackgroundErrors` | R-25 / D-7 |
| FR-015 | 新增能力声明「桌面包仅可浏览」；`Text` 显式取色、零硬编码 token、文案 ≤18 字 | `DynamicBackgroundCard` | G-4 / UI-001 |
| FR-016 | PKGM 通道零落盘：失败后 `.incoming/` 无半份产物、`packages/<sha>/` 无新增、`afd` 必关闭；诊断日志脱敏 | 全局 | §5.8 / SEC-009 |
| FR-017 | 媒体 9 类魔数决策表、扩展名二次候选、闸门快照、相位机、旧清单 `MPKG_MEDIA` 兼容、底栏采样面等行为零回归 | 全局 | G-2 |
| FR-018 | `DC-014` schema / 15 错误码 / `AppInfo.kt` / Gradle 模块图 / 第三方依赖 / SDK 档位 / `vendor:backdrop` 零改动 | 全局 | G-5 / D-8 |
| FR-019 | 纯 JVM 单测覆盖 PKGM 一级签名决策表、两阶段拒绝族、路由分派、容器提示、防误判；坏输入必须被拒 | `core/common/src/test` | §8.1 |
| FR-020 | 规格索引 / 地标 / 追溯矩阵 / 发布说明同步；`spec_lint` 无孤儿、`landmark_check` 命中新地标 | §10 | G-6 |
| FR-021 | PKGM `containerVersion` 只用于展示与脱敏诊断，不得作为解码分支、白名单或放行条件（含 `0014` / `0019` 等外部版本） | `BackgroundFileSignature` | §1.3 / R-27 |
| FR-022 | 「导入动态壁纸」与「浏览包内容」在 PKGM 文件上给出**同一**成功结果（都拉起只读浏览器），不因入口不同产生不同判定 | `DynamicBackgroundCard` | S3 / D-4 |

---

## 7. 验收标准（AC）

| 编号 | 验收条件 | 方法 |
| --- | --- | --- |
| AC-001 | 真实样本 `3422426571.mpkg`（63 条目 / 9,495,134 字节 / `0019`）从主导入入口选中即拉起浏览器：版本 `PKGM0019`、条目 63、数据区起点 3,150 | 真机 + 同构夹具 |
| AC-002 | 外部 `PKGM0014` 同构包同样可浏览；版本号只展示、不分支 | 夹具 |
| AC-003 | 32 字节命中但 Stage-2 坏魔数 / 坏版本 / 零条目 / 超 2048 条目 / 穿越路径 / 偏移越界 / head 截断 / >256MiB 全部 `Result.failure` + 人话，零落盘 | JVM |
| AC-004 | 裸 `MPKG`（Mojo 型）/ `PKGV` / 乱字节 / 普通 ZIP / APK / docx / 空 ZIP / 分卷 ZIP 全部精确拒绝，且不进入任何解包链 | JVM + 真机 |
| AC-005 | 名为 `xxx.mpkg` 但内容非 PKGM 非 ZIP → 「文件类型不匹配」；无扩展名 / 大写 `.MPKG` / 声明 MIME 为 `octet-stream` / `image/*` / `null` 的真实包仍可识别 | 真机矩阵 |
| AC-006 | ZIP 场景包（根 / 子目录 scene、主媒体 MP4 / GIF / PNG）解包、`kind` 归一、poster / LIVE 行为与 `N-BG-007` AC-003/004/013 完全一致 | 真机 + 既有单测 |
| AC-007 | 9 类媒体 × 4 种 SAF 来源（系统文件 / 下载 / 相册 / 网盘 Provider）全部导入成功，错配文件人话拒绝 | 真机 |
| AC-008 | 两个入口对同一 PKGM 文件结果一致；浏览入口选到媒体 / ZIP 包回执「请用导入入口」且状态零变更 | 真机 |
| AC-009 | PKGM 浏览前后：清单 `revision` 不变、`enabled` / `activeId` 不变、私有目录零新增文件、关闭浏览器即无痕 | 真机 + 文件检查 |
| AC-010 | 40MiB 真实 PKGM 包（>32MiB、≤256MiB）可浏览，不再被 `E_BG_RANGE` 拦掉；峰值内存 ≤2MiB 头部 + 单条目 | 真机 / 大样本夹具 |
| AC-011 | URI 授权撤销 / Photo Picker 来源下：Stage-2 失败为人话「原文件不可用」，不出现半份临时文件、不重试整包复制 | 真机 |
| AC-012 | UI 无任何 `E_BG_*` 英文码；成功文案区分「已打开包内容」与「壁纸包已解包」；能力声明四条可见 | UI 审查 |
| AC-013 | `BackgroundFileSignatureTest` 既有 12 例零改动全绿；新增 PKGM 决策表 / 拒绝族 / 防误判用例全绿；`PkgmContractTest` 18 例零回退 | `./gradlew test` |
| AC-014 | `MpkgImportRouter` 路由矩阵单测（MEDIA / ZIP_SCENE / PKGM / REJECTED × 头部 × 名称 × 声明 MIME）全绿 | JVM |
| AC-015 | `bash tools/local_gate.sh --jvm` 15 步全绿；`spec_lint` 无孤儿、`landmark_check` 命中、`ui_text_budget` / `ui_token_lint` / `ui_state_matrix` / `ui_contrast_lint` / `pr_guard` R1–R6 无违约 | CI |
| AC-016 | `SPEC-INDEX.md` 登记 `N-BG-008`（292 → 293；`05-新增能力/` 89 → 90）、`tools/landmarks.txt` 新地标、`QA-008` FR↔AC 追溯齐 | 文档门禁 |
| AC-017 | `git diff` 红线扫描：`DC-014` / `AppInfo.kt` / `settings.gradle.kts` / `vendor/backdrop` / `feature/wallpaper` / `core/appearance` / `PkgmContract.kt` / `PkgmBrowserSheet.kt` 零改动；无新增第三方依赖坐标 | 静态扫描 |
| AC-018 | 关闭动态背景总开关 → 界面与基线一致；回滚单 PR 后 PKGM 通道消失且既有链无残留状态 | 真机 + revert 演练 |

---

## 8. 测试计划

### 8.1 纯 JVM 单测（`:core:common` 为主）

| 用例族 | 输入 | 期望 |
| --- | --- | --- |
| PKGM 一级签名决策表 | `08 00 00 00 + PKGM + 0016/0019/0014 + entryCount`、`magicLen=9..64`、大写 `.MPKG` 名称、`declaredMime` 六种错配 | 全部 `MPKG_PKGM` + `needsStructuralProbe=true` + `containerVersion` 正确；魔数权威 |
| 拒绝族 | 坏 `magicLen`（0/4/7/65/超大）、坏魔数 `PKGV`、版本含字母、head 只有 8/12/16 字节、空文件、裸 `MPKG` 四字节、普通 ZIP / APK / EOCD / 分卷头 | `REJECTED` / 精确 reason；裸 `MPKG` 不得命中 |
| 容器提示族 | `notes.mpkg` / `WALLPAPER.MPKG` / 无扩展名 / `document:42` / `scene.mpkg` 内容是 PNG | `.mpkg` 名字 + 未知魔数 → 「文件类型不匹配」；内容是 PNG → 仍按 PNG 媒体归一 |
| 两阶段校验族 | 同构 Builder（`PkgmContractTest` 风格）构造合法包与全部坏包；`head2` 截断到 1KB | 合法包产出 manifest（版本/条目数/数据区起点）；坏包全部 `Result.failure` 且错误码正确 |
| 路由矩阵 | `MpkgImportRouter` 的纯函数部分：4 类 route × 头部 × 名称 × MIME × fileSize（含 40MiB、300MiB、URI 短读） | 分派精确；PKGM 不触发整包复制；`mutatesBackground` 正确 |
| 兼容回归 | `BackgroundFileSignatureTest` 12 例、`AssetNormalizerTest`、`GateSnapshotTest`、`RenderPhaseTest`、`BackgroundErrorsTest`、`MpkgContractTest`、`PkgmContractTest` | 全绿、零改动断言 |
| 错误映射 | 15 码 + `IllegalStateException` + 裸 IO + 未知异常 | 全部人话、≤18 字、无英文码 |

> 夹具纪律：PKGM 头部字节用同构 Builder 生成（`u32(8)` + `PKGM` + 版本 + `entryCount` + 条目表 + 明文数据区），与 `PkgmContractTest` 共用构造口径；**不引入真实二进制样本进仓库**，避免体积与许可问题。

### 8.2 真机回归矩阵（Android 15 / 16 各一台）

| 维度 | 取值 |
| --- | --- |
| 文件 | 真实 PKGM（`0019` / `0014`、9.5MB / 40MB）、ZIP 场景包 × 4、9 类媒体、普通 ZIP、APK、无扩展名、错扩展名、>256MiB、损坏 PKGM、裸 `MPKG` 文件 |
| 来源 | 系统文件、下载、相册、第三方网盘 Provider、Photo Picker |
| 入口 | 「导入动态壁纸」/「浏览包内容」各跑一遍；取消选择；重复导入同 sha256 |
| 状态 | 首次导入、更换、播放列表轮换、省电、低内存、退后台、锁屏、Mono、杀进程冷启、关闭总开关再开、URI 授权撤销 |
| 观察 | 首帧时间、切 tab 是否闪现、浏览器三平面是否可滚动/可看 JSON/GIF、Snackbar 文案、清单 `revision`、私有目录残留、峰值内存、玻璃重录 ≤4 次/秒 |
| 回归护栏 | `QA-007` 十分钟剖面、`WallpaperSceneTest` / FEAT-012 光斑链路、`core:appearance` 静态互斥、`N-BG-006` 浏览器零回退 |

---

## 9. 逐文件改动清单（落库执行表）

| # | 文件 | 动作 | 关键点 | FR |
| --- | --- | --- | --- | --- |
| 1 | `core/common/.../background/BackgroundFileSignature.kt` | 改 | `SourceKind` 增 `MPKG_PKGM`、`SignatureResult` 三字段、`isPkgmHeader`、仲裁顺序、容器提示、`container` 赋值 | FR-001~006 / 021 |
| 2 | `core/common/.../background/MpkgContainerKind.kt` | 新增（纯 JVM） | 新枚举；亦可并入 #1 同文件，落库以 `landmark_check` 口径择一 | FR-001 |
| 3 | `feature/background/.../SourceResolver.kt` | 改 | 新增 `probe()` / `readHead()` / `ProbeSnapshot` / `resolveFrom(afd, …)`；`resolve()` 既有语义零改动（降级路径）；常量注释互指 32MiB / 256MiB | FR-007 / 008 |
| 4 | `feature/background/.../MpkgImportRouter.kt` | 新增 | `ImportRoute` 密封接口 + Stage 0~2 + 降级打开 + fail-closed 错误映射 | FR-008~010 / 016 |
| 5 | `feature/background/.../PkgmPackageDecoder.kt` | 改（最小） | 抽出 `decodeHead()` 复用；`open()` / `readEntry` / `OpenedPackage` 语义零变更 | FR-011 |
| 6 | `feature/settings/.../DynamicBackgroundCard.kt` | 改 | 两入口 `*/*`、共用 `handleRoute()`、删 `zipHead` 手判与独立解码、`mutatesBackground` 分支、文案与第 4 条能力声明 | FR-012~015 / 022 |
| 7 | `feature/interactive/.../MpkgExtractor.kt` | **零改动** | 承接 `N-BG-007` §11 不动清单；ZIP 链回归基线 | G-2 |
| 8 | `core/common/.../background/MpkgContract.kt` / `PkgmContract.kt` | **零改动** | 两个契约各自语义保持；Stage-2 只调用不改写 | D-5 |
| 9 | `feature/settings/.../PkgmBrowserSheet.kt` | **零改动** | 三平面只读浏览器原样复用 | D-5 |
| 10 | `core/common/src/test/.../BackgroundFileSignatureTest.kt` | 改（追加） | 既有 12 例零改动；追加 PKGM 决策表 / 拒绝族 / 容器提示 / 防误判 | FR-019 / AC-013 |
| 11 | `core/common/src/test/.../MpkgSignatureRouteTest.kt` | 新增（纯 JVM） | 两阶段校验与路由矩阵（可测部分） | FR-019 / AC-014 |
| 12 | `feature/background/src/test/.../MpkgImportRouterTest.kt` | 新增（若需 Android 侧夹具） | 降级打开 / 短读 / 授权失败语义（Robolectric 不引入，优先纯函数抽离） | AC-011 |
| 13 | `docs/abyss-specs/SPEC-INDEX.md` | 改 | 292 → 293；`05-新增能力/` 89 → 90；登记 `N-BG-008`（P0 / M1 / Spec 方案） | FR-020 / AC-016 |
| 14 | `tools/landmarks.txt` | 改 | 新增 `object MpkgImportRouter`、`fun isPkgmHeader(`、`enum class MpkgContainerKind`、`fun probe(` 等地标 | FR-020 |
| 15 | `docs/abyss-specs/08-测试与验收/QA-008-需求追溯矩阵.md` | 改 | FR-001…FR-022 ↔ AC-001…AC-018 登记；变更记录追加 0.14 | FR-020 |
| 16 | `docs/release-notes/v<版本>.md` | 自动 | auto-release + `gen_release_note.py` 按提交历史生成（一行一条） | §10 |

**不动**：`DC-014` 契约与夹具 schema、`AppInfo.kt`、`settings.gradle.kts`、各 `build.gradle.kts`、`.github/workflows/*`、`tools/local_gate.sh`、`feature/wallpaper/*`、`core/appearance/*`、`vendor/backdrop/*`、`BackgroundRepository.kt`、`BackgroundPolicy.kt`、`BackgroundWiring.kt`、`PosterExtractor.kt`、`AnimatedBackgroundLayer.kt`、`BackdropSnapshotBridge.kt`、`AbyssRoot.kt`。

---

## 10. 门禁、文档与发布

- **落库前置**：本文件落 `docs/abyss-specs/05-新增能力/` 时，头部三字段（规格编号 / 当前状态 / 优先级 / 里程碑）与正文反引号登记编号必须齐备，`spec_lint.py` 才不报孤儿；同步改 `SPEC-INDEX.md` 计数与 `tools/landmarks.txt`、`QA-008`。
- **本地门禁**：`bash tools/local_gate.sh --jvm`（15 步：`validate_manifests` / `validate_appinfo` / `spec_lint` / `ui_text_budget` / `validate_release_notes` / 语言门禁 / 门禁自测 / `landmark_check` / `verified_action_guard` / `ui_token_lint` / `ui_state_matrix` / `ui_contrast_lint` / `dcl_guard` / `policy_contract_test` / `validate_patch_channel`），全量需 JDK 17 + Android SDK。
- **CI**：`assembleDebug` + `assembleRelease` + `test` + `local_gate.sh --jvm`；合并判决唯一事实源是 GitHub Actions；`pr_guard` R1–R6 与 PR 描述关联 `N-BG-008`。
- **提交纪律**：Conventional commits + 中文描述，建议 `fix(background): N-BG-008 .mpkg 双形态统一识别与路由`；完成一部分即小步提交。
- **版本**：`AppInfo.kt` 不动；随下一个 `v*` tag 走发布链（发布仓 `Abyss-Tools-Release` 的 `version.json` / `patches.json` / `changelog.json` 由 CI 自动发布，本能力零出站请求、零通道改动）。

---

## 11. WBS / PR 拆分与回滚

| 阶段 | 交付 | DoD |
| --- | --- | --- |
| **P0 · 识别内核** | #1 #2 #10 #11 + §8.1 决策表 / 拒绝族 / 防误判 | FR-001~006 / 021；既有 12 例零改动全绿；AC-003/004/005/013 的 JVM 部分通过 |
| **P1 · 路由与 UI** | #3 #4 #5 #6 #12 + §8.1 路由矩阵 | FR-007~016 / 022；AC-001/002/008/009/010/011/012 真机通过 |
| **P2 · 回归收口** | #13 #14 #15 #16 + 全量门禁 + 真机矩阵 + `QA-007` 剖面 | AC-006/007/014/015/016/017/018 全绿；`git diff` 红线扫描通过 |

> **交付形态**：建议单 PR 收口（`fix(background)`），整体可 revert；三阶段边界体现在文件分组与测试族划分上。

**回滚**：功能级 → 关闭动态背景总开关回纯色 / 静态链路；代码级 → 单 PR revert，识别层与渲染层无跨模块新接口，回滚不残留半成品清单；数据级 → `DC-014` 字段零变更，`parse()` 仍通过，`.incoming/` 与 `packages/<sha>/` 由 fail-closed 清理保证无残留。

---

## 12. 风险登记

| 风险 | 概率 | 影响 | 缓解 |
| --- | --- | --- | --- |
| PKGM 版本演进（`0014` / `0019` / 未来结构变动） | 中 | 新版本被拒 | 版本号只展示不分支；全维度 fail-closed；拒收给人话，不猜格式（沿用 `N-BG-006` §8） |
| OEM Provider 的 `AssetFileDescriptor` 不支持二次 `createInputStream` 或 `length` 返回 `UNKNOWN_LENGTH` | 中 | 三分支局部读 / 整包搬运失败 | 正常路径由 `resolveFrom(afd, …)` 复用同一描述符；PKGM 走 FR-010 降级独立局部打开；媒体 / ZIP 降级为既有 `resolve()` 二次打开（不重复搬运整份字节）；`length` 未知时查 `OpenableColumns.SIZE` 交叉取得，仍失败即 `E_BG_URI_REVOKED` 人话；AC-011 覆盖 |
| >32MiB 包在部分 Provider 上局部读被限速 / 授权短命 | 中 | 浏览器逐条读取失败 | 零落盘通道 + 一次性读授权 best-effort；条目级读取失败可见人话，不静默空白 |
| 用户把「已打开包内容」理解成「已设为壁纸」 | 高 | 预期落差 | 新增「桌面包仅可浏览」声明；成功文案与 ZIP 解包文案区分；`mutatesBackground=false` 保证状态零变更 |
| 一级签名把裸 `MPKG` / 伪 `PKGM` 误放行 | 低 | 安全 | `magicLen` 前缀 + 偏移 4 魔数 + Stage-2 全维度校验双闸门；AC-004 防误判夹具 |
| 把 PKGM 误塞进 ZIP 解包链（R-26） | 中 | 整包报「壁纸包打不开」 | `ImportRoute` 强类型分派，`MpkgExtractor` 零改动；代码评审红线 |
| 新增 UI 文案触发 `ui_text_budget` / `ui_token_lint` | 中 | 合并受阻 | §5.7 文案全部 ≤18 字；`Text` 显式取色；先跑 `--jvm` |
| 新 .md / 新 Kotlin 文件触发 `spec_lint` 孤儿 / 地标缺失 | 中 | 合并受阻 | §10 一次性同步索引、地标、追溯矩阵 |
| `N-BG-007` 识别链或渲染链回归 | 中 | 存量用户无画面 | AC-006/007 + 既有单测零改动全绿 + `QA-007` 剖面 |

---

## 13. 开放问题（需维护者 / 用户确认，不阻塞本规格落地）

1. **PKGM 内 `preview.gif` 是否提取为 poster 并登记成 `DC-014` 资产**：本规格明确**不做**（会突破「零清单写入 / 不播放」边界）。若要做，需单开规格 + ADR，评估封面版权、静态帧语义与旧清单兼容。
2. **是否支持 PKGM 包内视频/图片直接播放**：涉及 WE 场景渲染、着色器 / 脚本运行时，属 `ADR-015` D-9 另案（许可证 / SBOM / 攻击面审查），不在本规格。
3. **是否放宽 ZIP 解包链 32MiB 前置门**：本规格保持 32MiB 不变；若真实自制包普遍超限，另开规格评估 64MiB 解压总量与炸弹防护口径。
4. **macOS / MOTO / OpenMini / Mojo 同名格式**：确认长期不受理，仅在文档保留排除表。
5. **「浏览包内容」按钮是否长期保留**：本规格按 D-4 保留为可发现性入口；若 UI 想收敛成单按钮，可在本 PR 后另开 `N-UI-*` 简化，不影响识别层。

---

## 14. 交付边界声明

本规格为**修复方案 + 静态审计结论**：全部现状锚点与 RCA 基于 2026-12-08 克隆的 `Abyss-Tools` main（`3244007` / v0.11.53 / code 127 / 959 文件）逐行核对；代码块为可落地的实现骨架，落库以编译与 GitHub Actions 绿灯为准；真机表现（尤其 OEM `AssetFileDescriptor` 行为、>32MiB 大包局部读、授权撤销）需按 §8.2 矩阵复验后关闭。v0.1（编制轮）仅交付规格、未改动仓库任何实现代码、索引或门禁；v0.2（实现轮）按 §9 清单落库（识别内核 / 路由器 / 双入口收敛 / 单测 / 文档门禁同步），红线文件（`MpkgContract` / `PkgmContract` / `MpkgExtractor` / `PkgmBrowserSheet` / `DC-014` / `AppInfo.kt` / Gradle 模块图）零改动。组织下 `Abyss-Tools-Preview` 仓在编制环境多次克隆均报 pack I/O 错误，但本规格所需的识别 / 解码 / UI 代码全部位于开发仓且已完整审计，不影响结论。

## 15. 变更记录

| 版本 | 日期 | 说明 |
| --- | --- | --- |
| 0.1 | 2026-12-08 | 基于 v0.11.53 / `3244007` 克隆审计建立：`N-BG-005`（ZIP）与 `N-BG-006`（PKGM）双形态现状盘点；R-18~R-27 十条根因；8 项 ADR 级决策；22 条 FR / 18 条 AC / 16 项改动清单 / WBS / 风险 / 开放问题。状态：Spec 方案 · 待实现。 |
| 0.2 | 2026-12-08 | 实现落库：`MpkgContainerKind` + `BackgroundFileSignature` 增 `MPKG_PKGM` 分支与容器提示；`SourceResolver` 增 `probe` / `readHead` / `resolveFrom`；新增 `MpkgImportRouter`（Stage 0~2 + 降级）；`PkgmPackageDecoder` 抽出 `decodeHead`；`DynamicBackgroundCard` 双入口收敛 `*/*` + `mutatesBackground` + 第 4 条能力声明；单测三套（`BackgroundFileSignatureTest` 追加 + `MpkgSignatureRouteTest` + `MpkgImportRouterTest`）；索引 / 地标 / 追溯矩阵同步。状态：已实现 · 待真机回归。 |
