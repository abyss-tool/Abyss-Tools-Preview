# N-BG-009 · `.mpkg` 全机扫描与扫描件预览

> 深渊工具 Abyss Tools · 软件规格说明书（缺陷修复 + 新增能力 · Spec 方案）
> 状态：**已实现 · 待真机回归** ｜ 优先级：**P0** ｜ 里程碑：**M2** ｜ 承载形态：**主壳内置（`:core:common` / `:feature:background` / `:feature:settings` / `:app`，零新增 Gradle 模块）** ｜ 基线：**v0.11.54 / versionCode 128（开发仓 main 快照，含已合并 N-BG-008 统一识别与双形态路由）** ｜ 编制日期：**2026-12-08**

| 项 | 值 |
| --- | --- |
| 规格编号 | `N-BG-009`（初稿为 `N-BG-008`；落库前 `N-BG-008` 已被「统一识别与双形态路由修复」认领合并，本规格按发现层（扫描/预览/关联）拆号续编，见变更记录 0.3） |
| 所属域 | 05-新增能力（动态背景族 · 缺陷修复 + 扫描/预览新增） |
| 当前状态 | 已实现 · 待真机回归（代码已落库：扫描内核 A+B / abyss-mpkg-scan-v1 索引 / 扫描页四态 / 双形态零落盘预览 / ACTION_VIEW 关联 + 魔数闸门；识别层直接复用已合并 `N-BG-008` 扩展决策表，未新增并列识别层；通道 C 仅纯 JVM 解析器默认关；真机矩阵按 §9.2 待排期回归） |
| 优先级 / 里程碑 | P0 / M2（识别修复 P0 可提前到 M1 热修；扫描与预览 M2） |
| 组织与基线 | `github.com/abyss-tool/Abyss-Tools` main 快照（git 通道 I/O 错误，改由 codeload zip 获取全量源码）；`AppInfo.kt` = `0.11.53 / 127`；`SPEC-INDEX.md` 登记 292 份、`05-新增能力/` 89 份；`N-BG-001~007` 均已落库 |
| 关联规格 | `N-BG-008`（统一识别与双形态路由 —— 本规格全部识别判定复用其扩展决策表与 `MpkgImportRouter`，零第二套判定）、`N-BG-001`（导入总规格）、`N-BG-005`（ZIP 形态解包）、`N-BG-006`（PKGM 真实容器只读浏览器）、`N-BG-007`（导入识别与显示缺陷修复）、`DC-014`（abyss-background-v1 / 15 错误码）、`ADR-015`（D-6 本地解包边界）、`FEAT-005` / `FEAT-044`（设置页挂载点）、`ARC-007`（UiState 三态）、`ARC-008`（纯 JVM 边界）、`ARC-011`（能力档位）、`SEC-003`（Shizuku 注入防护）、`SEC-009`（数据最小化）、`SEC-011`（可执行内容边界）、`N-UI-001` / `N-UI-002`（文案与显式取色）、`N-ENG-008` / `N-ENG-011`（Spec 与地标门禁）、`QA-003` / `QA-004` / `QA-006` / `QA-007` / `QA-008`、`RM-006`（DoD） |
| 标签 | .mpkg · PKGM0019 · SAF `*/*` · ACTION_VIEW 关联 · 内容魔数 · MediaStore.Files · OpenDocumentTree · 全机扫描 · 扫描件预览 · preview.gif · 零落盘 · fail-closed |

---

## 0. 结论先行

- **一句话**：用户手上的 `3422426571.mpkg`（Download 目录、9.50 MB、系统显示通用图标）正是 `N-BG-006 §2` 逐字节逆向的真实样本（9,495,134 字节 · 63 条目 · Wallpaper Engine 导出 · `PKGM0019` 明文偏移容器）。它不是 ZIP，而仓库的**导入识别链只认 ZIP**、**浏览入口又用窄 MIME 过滤**，两者叠加造成「选不中 + 认不出」；本规格用**统一识别层 + 三通道全机扫描 + 扫描件零落盘预览**一次性闭环。
- **关键数字**：仓库现有 `.mpkg` 判定入口 2 个且互不连通（`importAsset` / `browsePkg`）；`browsePkg.launch` 仅放行 `application/octet-stream` + `application/zip`；`BackgroundFileSignature` 魔数表 9 类媒体 + 3 个 ZIP 标记，**PKGM 头零命中**；`AndroidManifest.xml` 中 `.mpkg` 的 `ACTION_VIEW` / `pathPattern` 声明 **0 处**；全仓 `MediaStore.Files` / `OpenDocumentTree` 扫描 `.mpkg` 的实现 **0 处**；`local_gate.sh` 现为 **15 步**；`tools/spec_lint.py` 编号正则天然支持 `N-BG-009`。
- **最重要的限定**：系统文件管理器把 `.mpkg` 显示成通用图标，是 Android 没有统一 `.mpkg` MIME 映射所致；本规格**不改系统 MIME 表、不 Root、不改第三方文件管理器**，只做到「深渊工具能关联打开、能选择、能识别、能扫描、能预览」。PKGM 真实容器**依旧不能直接设为动态壁纸**（`N-BG-006 §1.3` / `ADR-015` D-6 边界不放松），预览必须如实标注。

---

## 1. 问题定义

### 1.1 用户症状（四项，必须一次性闭环）

| 症状 | 用户可观察表现 | 出现路径 |
| --- | --- | --- |
| **S1 · 无法选择** | 在系统文件选择器里点 `.mpkg` 选不中/不可选；从文件管理器点文件没有「用深渊工具打开」 | 设置 → 外观 → 动态背景 → 浏览包内容；系统文件管理器 → Download |
| **S2 · 无法识别** | 选中后回执「认不出这个文件」；`3422426571.mpkg` 导入链报「壁纸包打不开」；用户不知道该按「导入」还是「浏览」 | 动态背景卡两个入口任一走错 |
| **S3 · 找不到包** | 手机里散落多个 `.mpkg`（下载目录、QQ/微信接收目录、SD 卡、网盘落地目录），只能靠文件管理器逐个翻，App 内无「手机里有哪些包」的视图 | 全仓无扫描能力 |
| **S4 · 盲开成本** | 即便能打开只读浏览器，也必须先选文件再看内容；9.5 MB / 63 条目的包要逐个点开才知道是不是想要的 | `PkgmBrowserSheet` 只有单包浏览，无列表级预览 |

### 1.2 复现基线（真机回归必须覆盖）

1. 真实样本 `3422426571.mpkg`（9,495,134 B · `PKGM0019` · 63 条目 · 含 `preview.gif` / `project.json` / 中文命名纹理），放在 `Download/`、QQ/微信接收目录、SD 卡根目录、网盘落地目录各一份。
2. 官方 ZIP 形态包：`scene.json` 在根 / 在 `scenes/` 子目录 / 主媒体为 MP4 / GIF / PNG 各一份。
3. 负样本：普通 zip、APK（PK 开头）、空文件、`PK\x05\x06` 空包、把 `.mpkg` 改名成 `.zip` / 无扩展名、把 `.txt` 改名成 `.mpkg`、`application/vnd.apple.installer+xml` 声明、超大包（>256 MiB）、路径穿越条目包。
4. 宿主环境：Android 15 / 16 各一台 × 原生文件管理器 + 至少 1 个 OEM 文件管理器 × Shizuku 授权/未授权 × 省电模式 × Mono 模式 × URI 授权撤销 × 杀进程冷启 × 外部 `ACTION_VIEW` 冷启。

### 1.3 术语（本规格口径）

| 术语 | 定义 |
| --- | --- |
| **PKGM 包** | Wallpaper Engine 导出的 `.mpkg` 真实容器：`u32 magicLen` + `PKGM` + 4 位版本 + `entryCount` + 条目表 + 明文数据区（`N-BG-006 §2`）。可读、可浏览、不播放。 |
| **ZIP 场景包** | `N-BG-005` 受理的 `.mpkg`：ZIP 本地头 + 包内唯一路径安全 `scene.json` + 白名单媒体。可解包、可设为动态背景。 |
| **扫描件** | 一次全机扫描得到的一个 `.mpkg` 候选条目（含元数据与可读状态），界面载体为 `MpkgScanScreen`。 |
| **预览** | 扫描件列表内/点击后的轻量只读呈现（缩略图 + 摘要 + 动作），**不等于** `PkgmBrowserSheet` 的完整条目浏览器，也不等于导入播放。 |
| **通道 A / B / C** | A = MediaStore 快速索引；B = SAF 目录树递归；C = Shizuku 只读 `find`（可选增强）。 |

### 1.4 范围与红线

- **范围内**：外部 `ACTION_VIEW` 关联、App 内 SAF 选择器 MIME 统一、统一识别层（PKGM / ZIP 场景 / 媒体 / 拒绝）、导入链对 PKGM 的准确回执、全机扫描内核与索引缓存、扫描件界面、扫描件预览、门禁/文档/测试。
- **范围外（明确不做）**：
  1. 不修改系统 MIME 映射 / 不改第三方文件管理器 / 不申请 `MANAGE_EXTERNAL_STORAGE`「所有文件访问」；
  2. 不执行、不渲染 PKGM 包内脚本、GLSL、粒子、网页层；不联网 Workshop（`ADR-015` D-6 / `SEC-011`）；
  3. 不改 `N-BG-005` 的 ZIP 解包链、不改 `N-BG-006` 的 `PkgmContract` / `PkgmPackageDecoder` / `PkgmBrowserSheet` 既有语义；`DC-014` 资产清单字段与 15 个错误码**零变更**；
  4. 不新增 Gradle 模块、不引入第三方解包/图片/扫描库、不动工具链整组、不升 `targetSdk 28`、不改 `vendor:backdrop` / `core:appearance` / `feature:wallpaper`；
  5. 不新增常驻 FGS、不注册 `BOOT_COMPLETED`、不新增后台周期任务（扫描一律用户发起的前台协程，可取消）；
  6. 不改 `AppInfo.kt` 单一事实源；版本随下一个 `v*` tag 走。
- **合规边界**：扫描只读 `/sdcard`（含 `Download` 与各 App 公共目录）与用户显式授权的目录树；不读取 `/data/data`、不读取其他应用私有目录、不上传任何文件名/摘要、缓存不出端。

---

## 2. 现状锚点（v0.11.53 源码静态实测）

| 锚点 | 实测结论 |
| --- | --- |
| `feature/settings/.../DynamicBackgroundCard.kt:93-123` | `importMedia = OpenDocument()`，两处调用均 `launch(arrayOf("*/*"))`（`N-BG-007` FR-001 已修），并 `takePersistableUriPermission` best-effort |
| `.../DynamicBackgroundCard.kt:126-139, 251` | `browsePkg = OpenDocument()`，但 `browsePkg.launch(arrayOf("application/octet-stream", "application/zip"))` —— **窄 MIME 硬过滤，S1 直接来源** |
| `.../DynamicBackgroundCard.kt:467-523` | `importAsset` = `SourceResolver.resolve` → `BackgroundFileSignature.sniff` → `MPKG` 走 `MpkgExtractor`（`ZipFile`）/`MEDIA` 走媒体网关/`REJECTED` 抛人话；**没有 PKGM 分支** |
| `core/common/.../background/BackgroundFileSignature.kt:72-100` | `sniff()` 仲裁：媒体魔数 → ZIP 家族（`PK\x03\x04` + `zipHasScene` 才判 `MPKG`）→ 扩展名二次候选（`EXT_CANDIDATES` 无 `mpkg`）→ `rejected("认不出这个文件")` |
| `core/common/.../background/PkgmContract.kt:76-141` | `decode()` 要求 `u32 magicLen ∈ [8,64]`、`PKGM`、版本 4 位 ASCII 数字、`entryCount ∈ [1,2048]`、条目表与数据区闭合；真实样本头为 `08 00 00 00 50 4B 47 4D 30 30 31 39 ...` |
| `core/common/.../background/PkgmContract.kt:146-158` | `classify()` 八类；`IMAGE` 包含 `preview.gif` |
| `feature/background/.../PkgmPackageDecoder.kt:35-110` | `open()` 探读 `HEAD_PROBE_BYTES`(2 MiB) 后 `PkgmContract.decode`；`readEntry()` 条目级随机访问；`decodeImage()` 平台 `BitmapFactory`（GIF 首帧）；零落盘 |
| `feature/settings/.../PkgmBrowserSheet.kt:61-103` | `ModalBottomSheet` 三平面（概览 / 条目列表 / 详情）；`project.json` 摘要卡；**无列表级缩略图、无多包视图** |
| `feature/background/.../SourceResolver.kt:30-129` | URI 只读一次 → `backgrounds/.incoming/<uuid>.tmp`，产出 `head(32B) / DISPLAY_NAME / declaredMime / size / sha256`；`zipHasScene()` 只枚举条目名；`MAX_INCOMING_BYTES = 32 MiB` |
| `core/common/.../background/BackgroundModels.kt:156-171` | 15 个 `BackgroundErrorCode` 人话文案；`toHumanMessage()`（`BackgroundErrors.kt`）统一回执 |
| `app/src/main/AndroidManifest.xml` | 仅 `RestoreAliasActivity` 有 `ACTION_VIEW`（`abyss://restore`）；`MainActivity` `exported=false`；**无任何 `.mpkg` / `application/octet-stream` 的 VIEW filter** |
| `settings.gradle.kts:55-92` | 31 个模块；`:feature:background` / `:feature:interactive` / `:feature:settings` / `:app` 齐备，无需新增模块 |
| `tools/local_gate.sh:20-31, 89-194` | 15 步门禁：`validate_manifests` / `validate_appinfo` / `spec_lint` / `ui_text_budget` / `validate_release_notes` / 语言门禁 / 门禁自测 / `landmark_check` / `verified_action_guard` / `ui_token_lint` / `ui_state_matrix` / `ui_contrast_lint` / `dcl_guard` … |
| `tools/spec_lint.py:33-36, 77-91` | `SPEC_ID_RE` 含 `N-[A-Z]+`（`N-BG-009` 天然合法）；头部必须含 `\| 规格编号 \|` / `\| 当前状态 \|` / `\| 优先级 / 里程碑 \|`；文件名编号须在正文以反引号登记 |
| `docs/abyss-specs/SPEC-INDEX.md` | 登记 292 份，`05-新增能力` 89 份；`N-BG-007` 状态「已实现 · 待真机回归」 |

> **证据链闭合**：截图中 `3422426571.mpkg` 与 `N-BG-006 §1.1/§2` 的样本字节数、条目数、格式完全对应。系统显示通用图标 = 无 `.mpkg` MIME 映射；`browsePkg` 窄过滤 = 选不中；`BackgroundFileSignature` 无 PKGM 行 = 认不出。三者不是三个 bug，是**「真实容器格式」与「只按 ZIP 建的识别链」之间的格式盲区**。

---

## 3. 根因分析（RCA）

> 证据等级：**A = 代码静态可确定**；**B = 依赖 OEM/Provider 运行时行为**；**C = 设计级矛盾**。

| ID | 链路 | 机理 | 症状 | 等级 |
| --- | --- | --- | --- | --- |
| R-01 | 选择（App 内） | `OpenDocument` 的 MIME 数组是系统选择器的硬过滤条件。`browsePkg` 只放行 `octet-stream` / `application/zip`；OEM Provider 对 `.mpkg` 常返回 `null`、`application/vnd.apple.installer+xml`、`application/mpkg` 或干脆不暴露 MIME → 文档不可见/不可选。主导入口虽已 `*/*`，但「浏览包内容」这条真实容器唯一可用入口没修 | S1 | A |
| R-02 | 选择（系统层） | Manifest 无 `.mpkg` 的 `ACTION_VIEW`/`pathPattern`/mimeType 声明，`MainActivity` 非导出 → 文件管理器里点 `.mpkg` 无法关联到深渊工具；用户只能先开 App 再回头找文件 | S1 | A |
| R-03 | 识别 | 真实 PKGM 头 `08 00 00 00 + "PKGM" + "0019"`：`matchMedia()` 9 类全不命中；`isZipLocalHeader()` 要求 `head[0]=='P' && head[1]=='K'`，此处是 `0x08 0x00` → 不命中；`EXT_CANDIDATES` 无 `mpkg` → `sniff()` 落到 `REJECTED("认不出这个文件")`。若误入 `MpkgExtractor`，`ZipFile(tmp)` 抛 `ZipException` → `E_BG_MPKG_INVALID`「壁纸包打不开」 | S2 | A |
| R-04 | 分派 | 同一扩展名承载两种互不兼容的容器：ZIP 场景包走导入链、PKGM 包走浏览器链，但 UI 把两者做成两个并列按钮且无格式提示；用户不知道该点哪个，任一走错即失败 | S2 | C |
| R-05 | 回执 | 15 个人话错误码里没有「容器类型」分类；PKGM 走导入链失败只给「认不出这个文件」，不提示「这是真实容器包，请到扫描页浏览」，用户无法自助 | S2 | A |
| R-06 | 输入线索 | `OpenableColumns.DISPLAY_NAME` 在部分 Provider 为 `document:42` / `msf:…`（无扩展名）或查询失败为 `null`；`declaredMime` 按 `N-BG-007` D-1 永不单独放行 → `.mpkg` 的判定 100% 依赖魔数，而魔数表缺 PKGM（与 R-03 叠加） | S2 | B |
| R-07 | 能力缺口 | 全仓 `MediaStore.Files` / `ACTION_OPEN_DOCUMENT_TREE` / `find` 三类扫描均不存在（关键词命中只在 Backup 写入、Guard APK 扫描）；App 内没有任何「本机有哪些 `.mpkg`」的视图 | S3 | A |
| R-08 | 预览缺口 | `PkgmBrowserSheet` 必须先选文件再打开；`preview.gif` 只在单包浏览器里逐条点开才可见；没有列表级缩略图 / `project.json` 摘要 / 容器版本徽标 → 多包场景逐个盲开成本高 | S4 | A |

**根因总览**：S1/S2 来自「入口过滤 + Manifest 无关联 + 魔数表缺 PKGM + 双容器双入口无仲裁」；S3/S4 来自「只有单文件选择器、没有发现层与列表级呈现」。修复不能只改一个 launcher：必须把「识别」收敛成一层，再在识别层之上补「发现（扫描）」与「呈现（预览）」。

---

## 4. 设计目标与总体架构

### 4.1 目标

| 编号 | 目标 |
| --- | --- |
| G-1 | 任何来源、任何声明 MIME、任何扩展名（含无后缀）的 `.mpkg` 都能被**选中**；系统文件管理器点 `.mpkg` 能直接关联到深渊工具 |
| G-2 | 两种容器（PKGM / ZIP 场景）与媒体、非法文件在**一处**被内容魔数判定，PKGM 得到准确、人话、可行动的回执而不是「认不出」 |
| G-3 | 一次「扫描本机」即可看到手机里可读的 `.mpkg` 清单，覆盖公共存储与用户授权目录，不申请全盘权限、不常驻后台 |
| G-4 | 扫描件界面每条目都有**零落盘预览**（缩略图 + 摘要 + 动作），不打开完整浏览器也能判断是不是想要的包 |
| G-5 | `N-BG-005` / `N-BG-006` / `N-BG-007` 既有链零回归；DC-014 清单零写入；玻璃/渲染/发布链零改动 |
| G-6 | 契约、单测、真机矩阵、门禁、地标、追溯矩阵、发布说明同步，CI 为唯一合并事实源 |

### 4.2 分层设计（一图）

```
① 入口（三处统一）
   ├─ App 内：importMedia / browsePkg / 扫描页「打开其他文件」→ OpenDocument("*/*")
   ├─ 系统：ACTION_VIEW（宽 MIME 注册 + 魔数闸门）→ MpkgOpenActivity → 预览
   └─ 扫描：MediaStore(A) / 目录树(B) / Shizuku find(C，可选)
        ↓ 统一搬运：SourceResolver 一次性快照（head 32B / DISPLAY_NAME / size / sha256）
② 识别层（新增 · :core:common 纯 JVM）
   MpkgRecognizer.recognize() → PKGM | ZIP_SCENE | MEDIA | REJECTED
   （并列委托 BackgroundFileSignature，不改其决策表；N-BG-007 零回归）
        ↓
③ 发现层（新增 · :feature:background）
   MpkgScanner（三通道 / 去重 fingerprint / 增量索引 / 可取消 / UiState 三态）
   abyss-mpkg-scan-v1 本地索引（filesDir，非 DC-014 清单，7 天 TTL）
        ↓
④ 呈现层（新增 · :feature:settings）
   MpkgScanScreen（四态控件 / 列表 / 筛选排序 / 人话错误）
   MpkgPreviewSheet（缩略图 + 摘要 + 三动作，零落盘）
        ↓
⑤ 复用既有消费链（零改动）
   PKGM      → PkgmPackageDecoder → PkgmBrowserSheet（只读浏览，不导入）
   ZIP_SCENE → MpkgExtractor / SafBackgroundAssetGateway（N-BG-005/007 导入链）
   MEDIA     → SafBackgroundAssetGateway（N-BG-007 媒体链）
```

### 4.3 关键决策（写进本规格即生效）

| 决策 | 内容 | 理由 |
| --- | --- | --- |
| D-1 | **新增并列识别层 `MpkgRecognizer`（`:core:common` 纯 JVM），不改 `BackgroundFileSignature`**；四态 `PKGM / ZIP_SCENE / MEDIA / REJECTED`，内容魔数为唯一权威 | R-03/R-04/R-06 一次收敛；既有 20+ 组魔数单测、`N-BG-007` 决策表零回归（改动面最小） |
| D-2 | 所有 App 内文件入口统一 `OpenDocument.launch(arrayOf("*/*"))`；`ACTION_VIEW` 用「窄 scheme + 宽 MIME + 应用层魔数闸门」注册 | 「能不能选」交系统，「是不是包」交应用（fail-closed）；R-01/R-02 同时闭环 |
| D-3 | 扫描 = **A（MediaStore 快速索引）+ B（SAF 目录树，默认、可持久授权）+ C（Shizuku 只读 find，可选、默认关）**；拒绝 `MANAGE_EXTERNAL_STORAGE`、拒绝 FGS/自启 | 覆盖公共存储 + SD 卡 + 用户授权目录，又不越 `SEC-009` 最小权限；R-07 |
| D-4 | 扫描结果是**独立本地索引 `abyss-mpkg-scan-v1`**，不是 DC-014 资产清单：不写 `revision`、不落盘解包、不登记资产；缓存只存最小字段、7 天 TTL、可一键清理、`allowBackup=false`、不进诊断导出 | 与「浏览零落盘」纪律一致，避免把扫描变成隐式导入；R-08 / `SEC-009` |
| D-5 | 预览**双形态分派且零落盘**：PKGM 取 `preview.gif`/首个 IMAGE 条目首帧 + `project.json` 摘要；ZIP 场景取 `scene.mediaFile` 首帧；PKGM 的「设为壁纸」动作置灰并如实标注 | `N-BG-006 §1.3` / `ADR-015` D-6 边界不放松，不制造「浏览 = 可播放」误解 |
| D-6 | 零新增 Gradle 模块、零第三方依赖、零工具链/targetSdk 改动；纯 JVM 判定与索引模型在 `:core:common`，Android 搬运/解码在 `:feature:background`，UI 在 `:feature:settings`，外部入口 Activity 在 `:app`；手动 DI 经 `ServiceRegistry` | `AGENTS.md` 模块纪律 5 / `ARC-008` / `ADR-004` |
| D-7 | 扫描页 / 预览页 / 外部打开三条路径共用 `UiState` 三态 + 四态控件（Loading / Empty / Error / Data）、`toHumanMessage()`、Text 显式取色、零硬编码 token、UI 文案中文 ≤18 字 | `ARC-007` / `N-UI-001` / `N-UI-002` / 15 步门禁 |
| D-8 | PKGM 只判头不执行、不渲染；ZIP 解包链、`PkgmContract` / `PkgmPackageDecoder` / `PkgmBrowserSheet`、DC-014、vendor、appearance、wallpaper 全部零改动 | 纵深防御 + 回滚零成本 |

---

## 5. 详细设计

### 5.1 统一识别层（`:core:common`，新增 `MpkgSignature.kt` / `MpkgRecognizer.kt`）

```kotlin
/** PKGM 头部快速分类（只做分类，不代替 PkgmContract.decode 全量校验）。 */
object MpkgSignature {
    const val MAGIC = "PKGM"
    const val MAGIC_LEN_MIN = 8          // 与 PkgmContract.decode 同口径
    const val MAGIC_LEN_MAX = 64
    const val PROBE_BYTES = 32           // SourceResolver.HEAD_BYTES 同值

    /** true = 疑似 PKGM；false = 不命中（绝不代表「不是包」）。 */
    fun isPkgmHead(head: ByteArray): Boolean
    fun pkgmVersion(head: ByteArray): String?   // 如 "0019"，仅展示
}

enum class MpkgKind { PKGM, ZIP_SCENE, MEDIA, REJECTED }
data class MpkgRecognition(
    val kind: MpkgKind,
    val containerLabel: String?,   // "PKGM0019" / "ZIP 场景包"，UI 徽标
    val mime: String?,             // 媒体归一值或展示线索
    val reason: String?,           // REJECTED 人话分类，≤18 字
    val needsFullDecode: Boolean,  // 头不足/版本超长 → 预览阶段走 2MiB 全量 decode
)

object MpkgRecognizer {
    fun recognize(
        head: ByteArray,
        displayName: String?,
        declaredMime: String?,
        zipHasScene: Boolean,       // Android 侧只枚举条目名
    ): MpkgRecognition
}
```

**判定顺序（数值即规格）**：

1. `head.isEmpty()` → `REJECTED("认不出这个文件")`；
2. `MpkgSignature.isPkgmHead(head)` → **`PKGM`**，带 `containerLabel = "PKGM" + version`（`declaredMime` 仅记录，不参与放行）；
3. 否则委托 `BackgroundFileSignature.sniff(head, displayName, declaredMime, zipHasScene)`：
   - `MEDIA` → `MEDIA`（沿用 7 项白名单 MIME / kind / ext）；
   - `MPKG` → `ZIP_SCENE`（`containerLabel = "ZIP 场景包"`）；
   - `REJECTED` → 原样透传人话分类，并补一条 `detail` 到诊断日志（脱敏）；
4. `isPkgmHead` 命中但 `magicLen > 28`（32 字节头不足以覆盖 `4 + magicLen + 4` 的 entryCount 域）→ 返回 `PKGM + needsFullDecode=true`，扫描列表标「待校验」，预览时由 `PkgmContract.decode` 定夺，不猜格式。

**PKGM 头判定伪代码**（与 `PkgmContract.decode:81-93` 对齐）：

```text
L = u32_le(head[0..3])                       // 8 ≤ L ≤ 64
head[4..7] == "PKGM"                          // ASCII
verLen = L - 4                                // 真实样本 = 4 → "0019"
head[8 .. 8+verLen) 全为 '0'..'9'
若 4 + L + 4 ≤ head.size：entryCount = u32_le(head[4+L .. 4+L+3]) ∈ [1,2048]
否则 needsFullDecode = true（不读不足的字节、不静默截断）
```

> **纵深防御**：扫描阶段只用 32 字节做分类；预览/浏览阶段仍由 `PkgmPackageDecoder.open` → `PkgmContract.decode` 全维度 fail-closed（包体 ≤256 MiB、路径穿越、偏移越界、UTF-8 严格解码）。分类成功 ≠ 契约通过。

### 5.2 「无法选择」修复（三入口 + 系统关联）

**5.2.1 App 内统一选择器**

| 入口 | 现状 | 改后 |
| --- | --- | --- |
| `importMedia`（导入动态壁纸） | `arrayOf("*/*")` | 保持（零改动） |
| `browsePkg`（浏览包内容） | `arrayOf("application/octet-stream","application/zip")` | **`arrayOf("*/*")`** |
| 扫描页「打开其他文件」（新增） | — | `arrayOf("*/*")` |

- 三个入口回调统一先 `SourceResolver.resolve` → `MpkgRecognizer.recognize`，再按四态分派；`takePersistableUriPermission` 保持 best-effort，后续不回读 URI（R-13 纪律）。
- 「导入动态壁纸」遇到 `PKGM` 时**不再**回执「认不出这个文件」，改为 `IllegalStateException("这是真实容器包，请到扫描页浏览")` 并在 Snackbar 附「去扫描」动作；`ZIP_SCENE` 走 `MpkgExtractor`，`MEDIA` 走媒体网关，`REJECTED` 走原人话分类。
- 对 OEM 选择器连 `*/*` 都不返回 `.mpkg` 的极端场景：扫描页的 **通道 B（目录树授权）** 是兜底——用户授权一次目录，之后所有 `.mpkg` 都在 App 内可列可选；不依赖系统选择器的 MIME 过滤。

**5.2.2 系统关联（`:app`，新增 `MpkgOpenActivity`）**

```xml
<!-- app/src/main/AndroidManifest.xml 新增（示意，落库时按 AGENTS 显式 exported 纪律复核） -->
<activity
    android:name=".MpkgOpenActivity"
    android:exported="true"
    android:excludeFromRecents="true"
    android:noHistory="true"
    android:theme="@style/Theme.Abyss">
    <intent-filter>
        <action android:name="android.intent.action.VIEW" />
        <category android:name="android.intent.category.DEFAULT" />
        <category android:name="android.intent.category.BROWSABLE" />
        <data android:scheme="content" />
        <data android:scheme="file" />
        <!-- 宽 MIME：覆盖 octet-stream / zip / vnd.apple.installer+xml / null 兜底 -->
        <data android:mimeType="*/*" />
    </intent-filter>
    <intent-filter>
        <action android:name="android.intent.action.VIEW" />
        <category android:name="android.intent.category.DEFAULT" />
        <data android:scheme="file" />
        <data android:host="*" />
        <data android:pathPattern=".*\\.mpkg" />
        <data android:pathPattern=".*\\.MPKG" />
    </intent-filter>
</activity>
```

- **宽注册的代价与闸门（必须写进 AC）**：`*/*` 会让深渊工具出现在部分「打开方式」列表里。`MpkgOpenActivity` 第一件事就是读 `intent.data` 前 32 字节跑 `MpkgSignature` / `MpkgRecognizer`；非 `PKGM` / `ZIP_SCENE` 立即 `finish()` + 人话 Toast「不是壁纸包」，**不进主界面、不申请授权、不写任何文件**。
- 授权传递：外部 `content://` Uri 带临时读授权；若需转交 `MainActivity` 打开完整浏览器，必须 `Intent.setClipData` + `FLAG_GRANT_READ_URI_PERMISSION`，否则一律在 `MpkgOpenActivity` 内直接完成轻量预览（推荐：独立薄壳 `setContent { MpkgPreviewSheet }`，不进主返回栈，避免 grant 丢失）。
- 「取消关联」：设置页提供开关，经 `PackageManager.setComponentEnabledSetting` 显式启停该 Activity（默认开）；开关状态写 `AppearanceSettings` 同级偏好，不新增远端契约。
- `MainActivity` 仍 `exported=false`；`RestoreAliasActivity` 深链零改动。`file://` 分支仅为兼容旧文件管理器，接收侧不对外分享 Uri，不触发 `FileUriExposedException`。

### 5.3 全机扫描内核（`:feature:background`，新增 `MpkgScanner.kt` + `MpkgScanStore.kt`）

**5.3.1 三通道**

| 通道 | 实现 | 权限 | 覆盖 | 默认 |
| --- | --- | --- | --- | --- |
| **A · MediaStore 快速索引** | `MediaStore.Files` 查询 `DISPLAY_NAME LIKE '%.mpkg'`（大小写不敏感），投影 `_ID / DISPLAY_NAME / SIZE / DATE_MODIFIED / MIME_TYPE / RELATIVE_PATH`；逐条 `ContentResolver.openInputStream` 只读前 32 字节分类 | READ_EXTERNAL_STORAGE 运行时可选授权（`N-WP-001` 0.4 修订：API 29+ scoped storage 下无此权限的查询只返回本应用贡献的行、静默空 —— 原注「无新增权限」为设计期认知盲区）；读失败标 `NEED_AUTH` 不崩 | `Download` / 公共媒体库已收录文件 | 开 |
| **B · SAF 目录树递归** | `ACTION_OPEN_DOCUMENT_TREE` → `DocumentsContract.buildChildDocumentsUriUsingTree` 递归遍历；`takePersistableUriPermission` 持久化；按 `DocumentsContract.Document.COLUMN_DISPLAY_NAME` 后缀 + 头 32 字节双条件入列 | 用户显式授权目录，免存储权限 | 用户选定目录 / SD 卡 / 网盘 Provider 挂载目录 | 开（需用户选一次根目录） |
| **C · Shizuku 只读发现（可选增强，P2）** | 固定命令模板 `find /sdcard -type f -iname '*.mpkg'` + `stat`/`head -c 12`，输出经纯 JVM `MpkgFindOutputParser` 解析；**不接受用户输入路径**、经 `ShizukuCommands.requireSafeToken` / `shellQuote`；只把结果作为「路径线索」标 `NEED_AUTH`，用户点开时再经 A/B 反查 content Uri 或引导重新授权目录 | `ARC-011` 档位需 Shizuku 已授权 | 未被 MediaStore 收录的公共目录 | **关**（设置页显式开启 + 二次说明） |

> 不申请 `MANAGE_EXTERNAL_STORAGE`；不申请全域 `READ_EXTERNAL_STORAGE`（清单保持 `WRITE_EXTERNAL_STORAGE maxSdkVersion=28` 原状）；API 26–28 设备在通道 A 失败时由通道 B 兜底。通道 C 只读、不写、不解析任意命令输出为指令（`SEC-003`）。

**5.3.2 扫描状态机与护栏**

```kotlin
enum class ScanPhase { IDLE, SCANNING, DATA, ERROR }
data class ScanProgress(val scanned: Int, val candidates: Int, val channel: ScanChannel, val currentDirHint: String?)
data class ScanResult(val items: List<MpkgScanItem>, val truncated: Boolean, val channels: Set<ScanChannel>)

class MpkgScanner(
    private val recognizer: MpkgRecognizer,
    private val store: MpkgScanStore,
) {
    /** 用户发起、前台协程、可取消；返回 UiState<ScanResult> 三态（ARC-007）。 */
    suspend fun scan(context: Context, request: ScanRequest): Flow<UiState<ScanResult>>
    fun cancel()
}
```

| 护栏 | 值（规格） |
| --- | --- |
| 单文件分类读上限 | 32 字节（`SourceResolver.HEAD_BYTES`） |
| 预览阶段头部探读上限 | `PkgmContract.HEAD_PROBE_BYTES` = 2 MiB，`MAX_PACKAGE_BYTES` = 256 MiB |
| 并发探读 | ≤4（`Dispatchers.IO` 限流信号量） |
| 结果上限 | 2000 条，超出 `truncated=true` 并给人话提示「结果较多，已显示前 2000 个」 |
| 目录递归深度 / 单目录条目 | ≤16 层 / ≤5000，超限跳过并记录诊断（不猜、不静默吞） |
| 取消 | `cancel()` → `CancellationException` → 保留上一轮 `Data`，不显示半份列表 |
| 生命周期 | 纯用户发起的前台协程；**零 FGS、零 WorkManager 周期任务、零 BOOT_COMPLETED** |
| 失败语义 | 单条读失败 → 该条 `NEED_AUTH`（不整批失败）；整通道失败 → 其他通道结果照常展示 + 人话通道提示；全部失败 → `UiState.Error` |

**5.3.3 去重、排序与增量缓存**

- `fingerprint = sha256(前 32 字节 + sizeBytes)`（不整包哈希，避免 9.5 MB × N 的 IO）；`contentUri` 与 `fingerprint` 双键去重，跨通道命中合并 `sourceChannels`。
- 默认排序：`lastModifiedMs` 倒序；支持「按名称 / 按大小 / 按容器类型」与筛选（全部 / PKGM / ZIP 场景 / 需重新授权）。
- 缓存命中：`(uri, size, lastModifiedMs)` 三元组未变 → 直接复用上轮 `container / version / entryCount / projectTitle`，跳过 IO；变化则只重探 32 字节。
- 授权失效：`NEED_AUTH` 条目**保留**并置灰，不删除、不假装可用；重新授权目录或重新选择文件后原位复活。

### 5.4 数据契约（新增本地索引 `abyss-mpkg-scan-v1`，独立文件，非 DC-014）

落点：`filesDir/mpkg_scan/index.json`（`allowBackup=false` 已由 Manifest 全局保证；文件权限仅本 App）。

```json
{
  "schema": "abyss-mpkg-scan-v1",
  "generatedAt": 1765123200000,
  "ttlDays": 7,
  "items": [
    {
      "uri": "content://media/external/file/12345",
      "displayName": "3422426571.mpkg",
      "sizeBytes": 9495134,
      "lastModifiedMs": 1765000000000,
      "fingerprint": "<64 hex>",
      "container": "PKGM",
      "containerLabel": "PKGM0019",
      "version": "0019",
      "entryCount": 63,
      "previewPath": "preview.gif",
      "projectTitle": "<project.json title，可空>",
      "sourceChannels": ["MEDIASTORE", "TREE"],
      "readable": true,
      "verdict": "VALID",
      "needsFullDecode": false
    }
  ]
}
```

| 字段纪律 | 说明 |
| --- | --- |
| `uri` | 只存 `content://` 稳定引用；**不落绝对路径原文、不落 SAF 文档 id 到 DC-014 清单**（`N-BG-007` R-16 口径）；仅用于复开，不进 UI 全文展示 |
| 不存的内容 | 包内条目正文、bitmap、`project.json` 全文、设备标识符、账号、任何出端字段 |
| 生命周期 | 7 天 TTL；设置页「清理扫描缓存」二次确认后删除；过期条目冷启自动剔除；导出/诊断包**不含**本索引 |
| 与 DC-014 的关系 | 索引是**发现层缓存**，不写 `BackgroundRepository`、不递增 `revision`、不登记资产；扫描/预览全程零清单写入 |
| 校验 | 读取时 schema/字段类型 fail-closed；坏行跳过并记诊断，不整文件丢弃（同 `N-VIZ-001` 口径） |

### 5.5 扫描件界面（`:feature:settings`，新增 `MpkgScanScreen.kt`）

- 入口：设置 → 外观 → 动态背景卡新增按钮「扫描本机壁纸包」（≤18 字），经自维护返回栈 push 到扫描页；`ServiceRegistry` 注入 `MpkgScanner` / `MpkgScanStore`（手动 DI，零 Hilt）。
- 四态控件（`ui_state_matrix` 门禁）：
  - **Loading**：进度「已扫 N 个 · 找到 M 个」+ 当前通道徽标 + 「停止扫描」；
  - **Empty**：「没找到壁纸包」+「重新选择扫描目录」（引导通道 B）+「打开其他文件」；
  - **Error**：人话原因（如「目录授权已失效」）+ 重试/去授权；
  - **Data**：`LazyColumn` 列表 + 顶部筛选/排序 SegmentedButton + 全量重扫按钮。
- 每条扫描件卡片：缩略图（见 §5.6，加载中显示格式徽标占位，**不显示假图**）、显示名（单行省略）、容器徽标（`PKGM0019` / `ZIP 场景包` / `需重新授权`）、大小、`entryCount`、修改时间、`projectTitle`、来源通道徽标；点击展开预览面板。
- 全部 `Text` 显式取色、零硬编码 token（`ui_token_lint` / `ui_contrast_lint`）；文案中文、≤18 字、无英文错误码（`ui_text_budget`）；玻璃组件只经 `core:designsystem/glass`。
- 建议新增文案（落库时同步 `tools/ui_text_budget.py` 预算）：`扫描本机壁纸包` / `本机扫描` / `没找到壁纸包` / `目录授权已失效` / `结果较多，已显示前 2000 个` / `这是真实容器包，请到扫描页浏览` / `不是壁纸包` / `仅供浏览，不能直接设为壁纸` / `清理扫描缓存`。

### 5.6 扫描件预览（`:feature:settings`，新增 `MpkgPreviewSheet.kt`）

`ModalBottomSheet`（复用 `PkgmBrowserSheet` 的 M3 组件体系与显式取色），三平面：

| 平面 | PKGM | ZIP 场景包 |
| --- | --- | --- |
| **缩略图** | `manifest.entries` 中 `preview.gif` 优先、否则首个 `IMAGE` 条目 → `PkgmPackageDecoder.decodeImage()`（GIF 首帧）；无图则格式徽标占位 | 按 `MpkgContract.parseScene` 的 `scene.mediaFile` → 复用 `PosterExtractor` 同款首帧路径（只读 zip 内该条，不整包解压落盘）；静态/GIF/视频三态归一 |
| **摘要** | 容器版本 `PKGM<version>`、条目数、总数据字节、分类计数徽标、`project.json` 的 `title/type/description`（120 字截断，`PkgmContract.projectSummary`） | `scene.json` 的 `schema / mediaFile / loop / interaction.kinds`、`zip` 条目数、白名单媒体计数 |
| **动作** | ①「浏览包内容」→ 复用 `PkgmBrowserSheet`（完整只读浏览器）；②「设为壁纸」**置灰 + 如实标注「仅供浏览，不能直接设为壁纸」**；③「在系统文件管理器中显示」→ `ACTION_VIEW` 兜底 | ①「浏览包内容」→ ZIP 条目只读列表（复用 `SourceResolver.zipHasScene` 同款只枚举语义）；②「导入为动态壁纸」→ 转交 `N-BG-005/007` 既有 `importAsset` 链（用户显式点按，非自动）；③「在系统文件管理器中显示」 |

- **零落盘**：预览不写私有目录、不写 DC-014 清单、不递增 `revision`；`PkgmPackageDecoder` 每次独立开描述符，关闭 sheet 即无痕（`N-BG-006` FR-008）。
- **位图缓存**：仅进程内 LRU（≤8 张，采样到 ≤512×512，`BitmapFactory.Options.inSampleSize`），不落盘；离开扫描页清空；解码失败 → 占位 + 人话「预览读不出来」，不崩、不阻塞其他条目。
- **状态**：`UiState` 三态（加载摘要/失败/就绪）；大包（`>256 MiB`）明确拒并回执「壁纸包结构异常」，不尝试分配 ByteArray。
- **边界声明**：预览页固定一行「手机端不运行桌面互动脚本」（`N-BG-005` FR-015），PKGM 另加「真实容器仅供浏览」，与完整浏览器口径一致，避免「预览 = 可播放」误解。
- **外部 `MpkgOpenActivity` 复用同一 `MpkgPreviewSheet`**：从文件管理器点 `.mpkg` → 魔数闸门 → 直接展开预览，形成「系统点文件也能预览」的闭环。

### 5.7 失败语义与错误映射（零契约改动）

| 场景 | 行为 |
| --- | --- |
| 非 mpkg 文件经 `ACTION_VIEW` 进入 | 立即 finish + 「不是壁纸包」；零授权、零落盘、零主界面跳转 |
| PKGM 走导入链 | 人话「这是真实容器包，请到扫描页浏览」+ 去扫描动作；不进 `ZipFile`、不报「壁纸包打不开」 |
| 头部疑似 PKGM 但契约解码失败 | 「壁纸包打不开」/「壁纸包结构异常」（复用 `E_BG_MPKG_INVALID` / `E_BG_MPKG_BOMB`）；列表条目标「待校验」，不假成功 |
| 单条 URI 读失败 / 授权撤销 | 条目 `NEED_AUTH` 置灰 + 「目录授权已失效」；整批不失败 |
| 扫描取消 / 页面销毁 | 保留上轮 `Data`，清理协程与位图缓存；无半份列表、无临时文件 |
| 预览解码失败 | 占位 + 人话；不写缓存、不影响列表 |
| 缓存损坏 | schema 校验失败即整份丢弃并重扫（fail-closed），坏行不进 UI |
| 全局纪律 | 全部失败经 `Throwable.toHumanMessage()`，UI 不出现 `E_BG_*` / 英文堆栈；`detail` 只进脱敏诊断日志（`N-BG-007` §5.6） |

---

## 6. 模块与接线清单（落库级）

| 类型 | 文件 / 位置 | 内容 |
| --- | --- | --- |
| 新增（纯 JVM） | `core/common/.../background/MpkgSignature.kt` | PKGM 头快速分类 + 版本提取 |
| 新增（纯 JVM） | `core/common/.../background/MpkgRecognizer.kt` | 四态识别 + `MpkgKind` / `MpkgRecognition` |
| 新增（纯 JVM） | `core/common/.../background/MpkgScanModels.kt` | `MpkgScanItem` / `ScanRequest` / `ScanChannel` / `abyss-mpkg-scan-v1` 序列化模型 |
| 新增（纯 JVM，通道 C） | `core/common/.../background/MpkgFindOutputParser.kt` | `find`/`stat` 输出解析（可单测、不执行） |
| 新增（Android） | `feature/background/.../MpkgScanner.kt` | 三通道扫描、去重、取消、进度 Flow |
| 新增（Android） | `feature/background/.../MpkgScanStore.kt` | `filesDir` 索引读写 / TTL / 清理 / schema 校验 |
| 新增（Android） | `feature/background/.../MpkgPreviewSource.kt` | 双形态缩略图与摘要供给（复用 `PkgmPackageDecoder` / `PosterExtractor`） |
| 新增（UI） | `feature/settings/.../MpkgScanScreen.kt` | 扫描件界面（四态 + 列表 + 筛选排序） |
| 新增（UI） | `feature/settings/.../MpkgPreviewSheet.kt` | 预览面板（缩略图 / 摘要 / 三动作） |
| 新增（入口） | `app/.../MpkgOpenActivity.kt` + `AndroidManifest.xml` | 外部 `ACTION_VIEW` 关联 + 魔数闸门 + 可启停组件 |
| 改动（极小） | `feature/settings/.../DynamicBackgroundCard.kt` | `browsePkg.launch` 改 `*/*`；新增「扫描本机壁纸包」按钮；PKGM 回执分支 |
| 改动（极小） | `feature/settings/.../SettingsScreen.kt` / `app/.../ui/AbyssRoot.kt` | 扫描页路由（自维护返回栈）+ 外部打开 uri 注入 |
| 改动（极小） | `app/.../AbyssApplication.kt` | `ServiceRegistry` 手动 DI 注册 `MpkgScanner` / `MpkgScanStore` |
| 零改动 | `BackgroundFileSignature` / `MpkgContract` / `MpkgExtractor` / `PkgmContract` / `PkgmPackageDecoder` / `PkgmBrowserSheet` / `SourceResolver` / `BackgroundRepository` / DC-014 / vendor / appearance / wallpaper / AppInfo / 工具链 | D-1/D-8：并列新增，不改既有链 |

> **不新增 `ToolCatalog` 条目**：扫描是动态背景卡的子流程（不是第 29 个独立工具页），避免牵动 `FEAT-039` 27 条权限矩阵与插件分界；如产品后续要求独立工具页，另开 `FEAT-046` 单案。

---

## 7. 功能需求（FR）

| 编号 | 需求描述（原子、可验证） | 实现锚点 | RC |
| --- | --- | --- | --- |
| **A · 选择与关联** | | | |
| FR-001 | `browsePkg` 与扫描页「打开其他文件」统一 `OpenDocument.launch(arrayOf("*/*"))`；`importMedia` 保持 `*/*` | `DynamicBackgroundCard` / `MpkgScanScreen` | R-01 |
| FR-002 | Manifest 注册 `MpkgOpenActivity`：`content`/`file` scheme + `mimeType="*/*"` + `.mpkg` pathPattern；`MainActivity` 保持非导出 | `AndroidManifest.xml` | R-02 |
| FR-003 | 外部 VIEW 入口第一步跑 32 字节魔数闸门；非 `PKGM`/`ZIP_SCENE` 立即 finish +「不是壁纸包」，零落盘零授权 | `MpkgOpenActivity` | R-02 |
| FR-004 | 外部 `content://` 临时授权不得丢失：不转交其他 Activity 时在本 Activity 内完成预览；转交必须 `ClipData` + `FLAG_GRANT_READ_URI_PERMISSION` | `MpkgOpenActivity` | R-02 |
| FR-005 | 提供「取消关联」开关（`setComponentEnabledSetting` 显式启停），默认开；设置页可见 | `SettingsScreen` | R-02 |
| **B · 统一识别** | | | |
| FR-006 | 新增 `MpkgSignature.isPkgmHead`：与 `PkgmContract.decode` 同口径（`u32 magicLen ∈[8,64]` / `PKGM` / 版本 ASCII 数字 / entryCount 域），32 字节内不足时 `needsFullDecode` 不猜 | `MpkgSignature` | R-03 |
| FR-007 | `MpkgRecognizer.recognize` 四态 `PKGM / ZIP_SCENE / MEDIA / REJECTED`；魔数唯一权威，扩展名与声明 MIME 仅展示线索 | `MpkgRecognizer` | R-03 / R-06 |
| FR-008 | `BackgroundFileSignature` 决策表、`MpkgContract`、`PkgmContract` **零改动**；`sniff` 以委托方式复用，既有单测全绿 | 全局 | R-03 / D-1 |
| FR-009 | 导入链接到 `PKGM` 回执「这是真实容器包，请到扫描页浏览」+ 去扫描动作；不进 `ZipFile` 解包链 | `DynamicBackgroundCard.importAsset` | R-04 / R-05 |
| FR-010 | 扫描、预览、导入、外部打开四条路径共用同一 `MpkgRecognizer`，禁止第二套判定 | 全局 | R-04 |
| **C · 全机扫描** | | | |
| FR-011 | 通道 A：MediaStore.Files 按 `DISPLAY_NAME LIKE '%.mpkg'` 索引，逐条只读 32 字节分类；读失败标 `NEED_AUTH`。**0.4 修订（`N-WP-001`）**：前置 `mediaStoreChannelVisible` 闸门 —— API ≥ 29 需 READ_EXTERNAL_STORAGE 运行时授权（`MpkgScanScreen` 请求，用户可拒；拒绝时通道 A 跳过、通道 B 照常，FR-014 红线不变） | `MpkgScanner` | R-07 |
| FR-012 | 通道 B：`ACTION_OPEN_DOCUMENT_TREE` 递归 + 持久授权；递归深度 ≤16、单目录 ≤5000，超限跳过并记诊断 | `MpkgScanner` | R-07 |
| FR-013 | 通道 C（可选、默认关）：固定命令模板 + `SEC-003` 令牌/引号纪律 + 纯 JVM 输出解析；结果仅作 `NEED_AUTH` 线索，不绕过系统权限 | `MpkgScanner` / `MpkgFindOutputParser` | R-07 |
| FR-014 | 不申请 `MANAGE_EXTERNAL_STORAGE`、不新增 FGS / 后台周期任务 / `BOOT_COMPLETED`；扫描仅用户发起的前台协程且可取消 | 全局 | R-07 / D-3 |
| FR-015 | 去重 `fingerprint = sha256(head32 + size)` + `uri` 双键；跨通道合并；结果上限 2000 并给人话截断提示 | `MpkgScanner` | R-07 |
| FR-016 | 增量缓存命中 `(uri,size,lastModified)` 不变即复用；7 天 TTL、一键清理、坏索引 fail-closed 重扫 | `MpkgScanStore` | R-07 |
| FR-017 | `abyss-mpkg-scan-v1` 独立本地索引：不写 `BackgroundRepository`、不递增 `revision`、不登记 DC-014 资产、不进诊断导出 | `MpkgScanStore` | D-4 |
| **D · 扫描件界面与预览** | | | |
| FR-018 | `MpkgScanScreen` 四态控件（Loading / Empty / Error / Data）+ 进度 + 停止 + 筛选排序；空态与错误态均为真实状态，禁止占位假数据 | `MpkgScanScreen` | R-07 / D-7 |
| FR-019 | 每条扫描件显示容器徽标、大小、条目数、修改时间、来源通道、`NEED_AUTH` 置灰 | `MpkgScanScreen` | S4 |
| FR-020 | `MpkgPreviewSheet` 双形态缩略图：PKGM 取 `preview.gif`/首个 IMAGE 首帧；ZIP 场景取 `scene.mediaFile` 首帧；无图用徽标占位 | `MpkgPreviewSource` | R-08 |
| FR-021 | 预览摘要含容器版本/条目数/总数据字节/分类计数/`project.json` 摘要（120 字截断） | `MpkgPreviewSheet` | R-08 |
| FR-022 | 预览三动作分派：浏览包内容（复用浏览器）/ 导入（仅 ZIP 场景，用户显式）/ 在系统文件管理器中显示；PKGM「设为壁纸」置灰 +「仅供浏览，不能直接设为壁纸」 | `MpkgPreviewSheet` | R-08 / D-5 |
| FR-023 | 预览零落盘、不写清单；位图仅进程内 LRU（≤8 张 / ≤512×512），离开页面清空 | `MpkgPreviewSource` | D-5 |
| FR-024 | 预览/边界声明固定「手机端不运行桌面互动脚本」；PKGM 额外标注真实容器边界 | `MpkgPreviewSheet` | `N-BG-005` FR-015 |
| FR-025 | `MpkgOpenActivity` 复用同一 `MpkgPreviewSheet`，实现「系统点文件即预览」 | `MpkgOpenActivity` | S1 / S4 |
| **E · 工程纪律** | | | |
| FR-026 | 纯 JVM 单测覆盖四态识别矩阵、PKGM 头边界、去重、缓存序列化、find 输出解析、`NEED_AUTH` 状态机；坏夹具全部被拒 | `core/common/src/test` | 全程 |
| FR-027 | 全部新文案 ≤18 字中文、无英文码；Text 显式取色、零硬编码 token；玻璃仅经 `core:designsystem/glass` | UI 全局 | 15 步门禁 |
| FR-028 | 零新增 Gradle 模块 / 第三方依赖 / targetSdk 与工具链改动；`AppInfo.kt` 不动 | 全局 | D-6 |
| FR-029 | `SPEC-INDEX`（292→293、05 域 89→90）、`tools/landmarks.txt`（≥5 条新地标）、`tools/ui_text_budget.py`、`QA-008` 追溯矩阵、`docs/release-notes/v<版本>.md` 同步 | 文档门禁 | `N-ENG-008/011` |
| FR-030 | `bash tools/local_gate.sh --jvm`（15 步）全绿；CI 为唯一合并事实源；发布说明由 auto-release 一行一条生成 | CI | `N-ENG-001/010` |

---

## 8. 验收标准（AC）

| 编号 | 验收条件 | 方法 |
| --- | --- | --- |
| AC-001 | 真实样本 `3422426571.mpkg`（9.5 MB / `PKGM0019` / 63 条目）经 4 种来源（系统文件 / 下载 / 网盘 Provider / QQ 接收目录）、4 种声明 MIME（`null` / `octet-stream` / `zip` / `vnd.apple.installer+xml`）、无后缀与错后缀，全部能选中并判为 `PKGM` | 真机矩阵 + JVM 决策表 |
| AC-002 | 从系统文件管理器点 `.mpkg`，「用深渊工具打开」可见并直接进预览；点 `.txt`/`.apk` 经同一入口被魔数闸门拒绝且不进主界面 | 真机 + 静态审查 |
| AC-003 | `browsePkg` / 扫描页「打开其他文件」均为 `*/*`；取消关联开关关闭后系统打开方式里不再出现深渊工具 | 真机 + `git diff` |
| AC-004 | PKGM 走「导入动态壁纸」回执「这是真实容器包，请到扫描页浏览」，不再出现「认不出这个文件」「壁纸包打不开」；无 `ZipFile` 调用 | 真机 + 单测断言 |
| AC-005 | `MpkgRecognizer` 四态矩阵 ≥30 组：9 类媒体 × 名称/MIME 交叉、ZIP+scene、ZIP 无 scene、普通 zip/APK、PKGM 正常/坏魔数/坏版本/头不足、空文件、错后缀 | `MpkgRecognizerTest` |
| AC-006 | `N-BG-005` / `N-BG-006` / `N-BG-007` 既有单测全绿（`BackgroundFileSignatureTest` / `MpkgContractTest` / `PkgmContractTest` / `BackgroundContractTest` …）；`git diff` 确认上述契约文件零改动 | `./gradlew test` + diff |
| AC-007 | 一次扫描能列出 `Download` / 授权目录 / SD 卡中的全部 `.mpkg`；MediaStore 未收录但用户授权目录内的包由通道 B 发现；通道 C 关闭时零 shell 调用 | 真机 × 3 通道 |
| AC-008 | 不申请 `MANAGE_EXTERNAL_STORAGE`、无新增 `uses-permission` 全盘读、无新增 FGS / receiver / 后台作业；扫描中杀进程冷启无残留任务 | Manifest diff + 真机 |
| AC-009 | 扫描 2000+ 候选时 `truncated=true` + 人话提示；取消保留上轮 Data；单条 `NEED_AUTH` 不导致整批失败；重新授权后原位复活 | 真机 + 状态机单测 |
| AC-010 | 去重：同一文件经 A/B 双通道只出现 1 条且 `sourceChannels` 合并；增量复扫对未变文件零 32 字节重读（IO 计数断言） | 单测 + 真机 |
| AC-011 | 索引文件只含 `abyss-mpkg-scan-v1` 最小字段；7 天过期清理、一键清理后文件不存在；诊断导出包不含索引内容 | 文件检查 + 导出校验 |
| AC-012 | 扫描件界面四态齐全：无结果/授权失效/扫描中/有结果各有真实界面，无占位假图假数据；`ui_state_matrix` 全绿 | 真机 + 门禁 |
| AC-013 | 每条扫描件在 1 秒内显示缩略图（`preview.gif` 首帧）或格式徽标占位；摘要含 `PKGM0019` / 63 条目 / `project.json` 标题 | 真机录屏逐帧 |
| AC-014 | PKGM 预览「设为壁纸」置灰且标注「仅供浏览，不能直接设为壁纸」；ZIP 场景预览「导入」可用且复用既有 `importAsset` 链 | 真机 + 调用链断言 |
| AC-015 | 预览全程零落盘：关闭后私有目录零新增、`BackgroundRepository` revision 不变、DC-014 清单字节一致 | 文件检查 + 清单 diff |
| AC-016 | 坏包（坏魔数/坏版本/路径穿越/偏移越界/>256 MiB/双 scene/UTF-8 坏路径）全部人话拒绝，不崩、不写缓存、不假成功 | `PkgmContractTest` 扩展 + 真机 |
| AC-017 | UI 全链路无 `E_BG_*` 英文码 / 英文堆栈；全部新文案 ≤18 字；Text 显式取色、零硬编码 token；玻璃 API 归口不变 | 15 步门禁 + UI 审查 |
| AC-018 | `spec_lint` 无孤儿且头部三字段齐；`landmark_check` 命中新地标；`ui_text_budget` 预算同步；`validate_release_notes --markdown` 通过；`bash tools/local_gate.sh --jvm` 15/15 全绿 | CI（唯一合并事实源） |
| AC-019 | Android 15 / 16 真机：`QA-003` 回归清单 + 本规格 4 类样本 × 4 来源 × URI 撤销 × 省电 × Mono × 冷启 × 外部 VIEW 全部通过；10 分钟扫描剖面无 ANR、无内存持续增长 | 真机 + `QA-007` 剖面 |
| AC-020 | 关闭动态背景总开关 / 关闭取消关联 / 清理缓存后，界面与基线一致；`N-BG-005` ZIP 导入、`N-BG-006` 浏览器、`FEAT-012` 光斑壁纸行为零 diff | 真机对照 + `git diff` |

---

## 9. 测试计划

### 9.1 纯 JVM 单测（`:core:common`，新增夹具）

| 用例族 | 输入 | 期望 |
| --- | --- | --- |
| PKGM 头判定 | 真实样本头 32 B、`magicLen=8/12/64/65/7`、版本 `0019/001A/00`、entryCount `0/1/2048/2049`、头截断 4/8/12/16 B | 与 `PkgmContract.decode` 判定一致；不足标 `needsFullDecode`；坏值不误判 |
| 四态识别矩阵 | 9 类媒体头 × 声明 MIME/名称交叉（≥30 组）+ ZIP+scene / ZIP 无 scene / PKGM / 空文件 / 错后缀 `.mpkg` | `PKGM / ZIP_SCENE / MEDIA / REJECTED` 精确；魔数权威、MIME 不单独放行 |
| 去重与增量 | 同 uri 同 fingerprint 跨通道、`size/mtime` 变化、坏索引 JSON、过期 TTL | 合并/重探/丢弃重扫语义正确；无重复项 |
| `find` 输出解析 | 含空格/中文/换行路径、缺列、超长行、注入样字符串（仅作数据，不执行） | 纯解析正确；不产生任何命令拼接 |
| 人话映射 | 15 错误码 + `IllegalStateException` + 裸 IO + 未知异常 | 全中文 ≤18 字、无英文码（复用 `BackgroundErrorsTest` 口径） |

### 9.2 真机回归矩阵

| 维度 | 取值 |
| --- | --- |
| 系统 | Android 15 / 16 各一台；≥1 台 OEM 文件管理器（SAF 声明 MIME 异常） |
| 样本 | 真实 PKGM 样本、ZIP 场景包 ×4、普通 zip / APK / 空包 / 改名包 / 无后缀 / 超大包 / 坏契约包 |
| 位置 | `Download`、QQ/微信接收目录、SD 卡、网盘落地目录、用户授权目录树 |
| 入口 | App 内 `*/*`、系统 `ACTION_VIEW` 冷启、目录树授权、通道 C 开/关、URI 授权撤销 |
| 状态 | 省电 / 低内存 / Mono / 杀进程冷启 / 扫描中取消 / 预览中旋转屏幕 |
| 剖面 | 2000 候选扫描耗时与峰值内存、10 分钟无 ANR、位图 LRU 上限、玻璃重录 ≤4 次/秒不受影响（`QA-007`） |

### 9.3 回归红线

- `N-BG-005` ZIP 导入链、`N-BG-006` 只读浏览器、`N-BG-007` 魔数/首帧/双平面修复全部零回归；
- `DC-014` 清单在扫描/预览/外部打开三条路径下 `revision` 与文件字节不变；
- 全仓 `com.kyant.backdrop` import 归口不变、无新增第三方依赖坐标、Gradle 模块数不变。

---

## 10. 门禁与落库清单（方案稿交付后执行）

| # | 动作 | 落点 / 判据 |
| --- | --- | --- |
| 1 | 本方案落库为正式规格 | `docs/abyss-specs/05-新增能力/N-BG-009-mpkg全机扫描识别修复与扫描件预览.md`；头部保留 `\| 规格编号 \|` / `\| 当前状态 \|` / `\| 优先级 / 里程碑 \|`，正文反引号登记 `N-BG-009`（`spec_lint.py:77-91`） |
| 2 | 索引登记 | `SPEC-INDEX.md`：05 域 89→90、总数 292→293；新增一行 `\| N-BG-009 \| .mpkg 选择识别修复、全机扫描与扫描件预览 \| 设计中 · 待评审 \| P0 \| M2 \|`；计数说明追加 1 份来源 |
| 3 | 地标登记 | `tools/landmarks.txt` ≥5 条：`object MpkgRecognizer` / `class MpkgScanner` / `fun MpkgScanScreen(` / `fun MpkgPreviewSheet(` / `class MpkgOpenActivity`（挑函数签名，不挑文案） |
| 4 | UI 门禁 | `tools/ui_text_budget.py` 登记 §5.5 新文案；`ui_token_lint` / `ui_state_matrix` / `ui_contrast_lint` 三门禁对扫描页与预览页全绿 |
| 5 | 追溯矩阵 | `QA-008` 补 FR-001~FR-030 ↔ AC-001~AC-020 ↔ 单测/真机用例映射（本规格 §11 可直接搬） |
| 6 | 发布说明 | `docs/release-notes/v<版本>.md` 一行一条，`validate_release_notes.py --markdown` 通过；`AppInfo.kt` 不动 |
| 7 | 本地门禁 | `bash tools/local_gate.sh --jvm`（15 步）全绿；`./gradlew test` 全绿；`git diff --stat` 确认零改动文件清单 |
| 8 | CI | `.github/workflows/ci.yml` 不改流程；合并判决以 GitHub Actions 为准（`AGENTS.md` 提交纪律） |
| 9 | 文档同步 | `AGENTS.md` 无需改；`docs/ARCHITECTURE.md` 模块地图补一句扫描/预览落点；`FEAT-044` 状态补「扫描入口」；`N-BG-007` 关联规格补 `N-BG-009` |
| 10 | 风险前提 | `N-BG-007` 仍「待真机回归」：PR-1 的识别修复须与 `N-BG-007` 真机结果交叉验证后才合并（依赖风险，见 §13） |

---

## 11. 里程碑与 WBS（可直接拆单）

| PR | 内容 | FR | 进入判据 | 退出判据（DoD，`RM-006`） |
| --- | --- | --- | --- | --- |
| **PR-1 · 识别与选择修复（P0，可提前 M1 热修）** | `MpkgSignature` / `MpkgRecognizer` + 三入口 `*/*` + PKGM 回执 + `MpkgOpenActivity` 魔数闸门 | FR-001~010、026~028 | 基线 main 快照 + 真实样本可复现 | AC-001~006、017；既有链零 diff；单测 ≥30 组全绿 |
| **PR-2 · 扫描内核与索引** | `MpkgScanner` A/B（C 留接口默认关）+ `MpkgScanStore` + 索引契约 + 去重/增量/取消 | FR-011~017、026 | PR-1 合入 | AC-007~011；2000 条剖面；索引隐私检查 |
| **PR-3 · 扫描件界面与预览** | `MpkgScanScreen` + `MpkgPreviewSheet` + `MpkgPreviewSource` + 外部入口复用预览 | FR-018~025、027 | PR-2 合入 | AC-012~016、020；四态门禁；缩略图 1 秒内可见 |
| **PR-4 · 门禁、文档与真机回归** | §10 全量清单 + Android 15/16 真机矩阵 + 通道 C（可选） | FR-029~030 | PR-3 合入 | AC-018~020；`local_gate.sh --jvm` 15/15；发布说明过门禁 |

**依赖图**：`N-BG-007`（真机回归）→ PR-1 → PR-2 → PR-3 → PR-4；`N-BG-006`（只读解码/浏览器）与 `N-BG-005`（ZIP 解包）为**被复用方，零改动**；通道 C 依赖 `ARC-011` Shizuku 档位，可延后到 PR-4 之后单独开关。

---

## 12. 需求追溯矩阵（FR ↔ AC ↔ 测试）

| FR 组 | AC | 测试载体 |
| --- | --- | --- |
| FR-001~005（选择/关联） | AC-001~003、AC-020 | 真机 4 来源 × 4 MIME 矩阵 + Manifest diff + `MpkgOpenActivity` 闸门单测 |
| FR-006~010（统一识别） | AC-004~006 | `MpkgSignatureTest` / `MpkgRecognizerTest`（≥30 组）+ 既有契约单测零回归 |
| FR-011~017（扫描/索引） | AC-007~011、AC-020 | `MpkgScannerTest` / `MpkgScanStoreTest` / `MpkgFindOutputParserTest` + 2000 条真机剖面 |
| FR-018~025（界面/预览） | AC-012~016、AC-017 | `ui_state_matrix` / `ui_token_lint` / `ui_contrast_lint` + 真机录屏 + 清单 revision diff |
| FR-026~030（工程纪律） | AC-006、AC-017~019 | `./gradlew test` + `local_gate.sh --jvm` 15 步 + `QA-003/006/007` 真机清单 |

---

## 13. 风险登记册与回滚

| 风险 | 影响 | 缓解 / 回滚 |
| --- | --- | --- |
| **OEM SAF 过滤差异**：部分 Provider 对 `*/*` 仍不列未知扩展名 | S1 残留 | 通道 B 目录树授权兜底（不依赖选择器 MIME）；外部 VIEW 入口兜底；真机矩阵覆盖 ≥1 OEM |
| **MediaStore 权限差异**：Android 11+ 非本应用创建的 Files Uri 读取抛 `SecurityException` | 通道 A 结果偏少 | 单条失败标 `NEED_AUTH` 不整批失败；B 为主通道；**不**用 `MANAGE_EXTERNAL_STORAGE` 换覆盖率 |
| **PKGM 版本演进**：`0016~0019` 同构，未来 `magicLen`/版本位可能变化 | 误判或漏判 | 快速探读只分类、不代替全量 decode；`magicLen>28` 标 `needsFullDecode`；版本号只展示不做行为分支（`N-BG-006 §8` 同款） |
| **宽 MIME 注册的 UX 副作用**：深渊工具出现在部分「打开方式」列表 | 用户困惑 | 魔数闸门立即 finish + 人话；「取消关联」开关；默认不请求设为默认打开 |
| **缓存 Uri 隐私**：`content://` 含 document id | 合规 | 仅本 App 私有目录、`allowBackup=false`、7 天 TTL、一键清理、不进诊断导出、不落 DC-014 清单（`N-BG-007` R-16 口径） |
| **大包 OOM**：256 MiB 上限内逐条目读、位图解码 | ANR / OOM | 扫描只读 32 B；预览条目级随机访问 + `inSampleSize` + 进程内 LRU ≤8；超 256 MiB 直接拒 |
| **Shizuku 通道 C**：变体差异 / 注入面 | 安全 | 默认关、固定命令模板、`requireSafeToken`/`shellQuote`、只读公共存储、输出纯解析不执行（`SEC-003`） |
| **`N-BG-007` 尚未真机回归** | PR-1 与识别修复交叉影响 | PR-1 合并前先跑 `N-BG-007` 真机矩阵；两者共用 `SourceResolver`，本规格零改动该文件 |
| **回滚** | — | 关闭「扫描」入口 + 关闭「取消关联」开关即回到基线；识别层为并列新增，删除不影响 `BackgroundFileSignature` / 导入链；索引文件删除即无痕 |

---

## 14. 变更记录

| 版本 | 日期 | 说明 |
| --- | --- | --- |
| 0.3 | 2026-12-08 | 落库实现（feat/bg009-mpkg-scan）：`MpkgScanModels`（abyss-mpkg-scan-v1 契约 + 指纹去重 / 增量 / TTL）+ `MpkgFindOutputParser`（通道 C 纯 JVM，默认关）+ `MpkgScanner`（A MediaStore / B SAF 目录树双通道 + 有界 ZIP 读取器）+ `MpkgScanStore` + `MpkgPreviewSource`（双形态缩略图）+ `MpkgScanScreen`（四态）+ `MpkgPreviewSheet`（三平面）+ `MpkgOpenActivity`（ACTION_VIEW 宽 MIME + 闸门）+ 主卡扫描入口。**识别层适配**：`N-BG-008` 已先行合并（PKGM 进决策表 + `MpkgImportRouter` 单路由），本规格删除初稿的并列识别层（`MpkgRecognizer` / `MpkgSignature` 不落库），扫描 / 预览 / 闸门 / 导入全部复用其决策表（FR-010 零第二套判定语义不变）。编号 `N-BG-008` → `N-BG-009`。 |
| 0.4 | 2026-12-08 | 通道 A 权限语义修订（`N-WP-001`）：API 29+ 的 scoped storage 下，无 READ_EXTERNAL_STORAGE 的 MediaStore.Files 查询只返回本应用贡献的行（不抛异常、静默空）——「本机扫描恒空」缺陷根因。`MpkgScanner` 前置 `mediaStoreChannelVisible` 闸门（不可见跳过 + 诊断留痕），`MpkgScanScreen` 增运行时请求与空态诚实化，`app` manifest 增普通权限声明。FR-014 红线（不申请 MANAGE_EXTERNAL_STORAGE / 零 FGS / 零周期任务）不变。 |
| 0.2 | 2026-12-08 | 初稿基线核对：v0.11.53 / 127 快照静态审计。 |
| 0.1 | 2026-12-08 | 依据开发仓 main 快照（v0.11.53 / code 127）静态审计 + 用户截图样本 `3422426571.mpkg` 与 `N-BG-006 §2` 逆向结论建立：统一识别层 / 三入口选择与 ACTION_VIEW 关联 / 三通道全机扫描 / 扫描件零落盘预览；并列新增不改既有链；含 FR-001~030、AC-001~020、15 步门禁与 4 PR 拆单。状态「设计中 · 待评审」。 |

---

## 附录 A · 真实样本参数（用于夹具与真机回归）

| 项 | 值 |
| --- | --- |
| 文件名 / 位置 | `3422426571.mpkg` / `Download`（用户截图） |
| 大小 | 9,495,134 B（截图显示 9.50 MB） |
| 容器 | `PKGM` · 版本 `0019` · 63 条目 · 数据区起点 3,150 · 总数据 9,491,984 B |
| 头 16 字节（LE） | `08 00 00 00 50 4B 47 4D 30 30 31 39 3F 00 00 00`（`magicLen=8` / `PKGM` / `0019` / `entryCount=63`） |
| 关键条目 | `project.json`、`scene.json`、`preview.gif`（`GIF89a`）、`effects/*`、`materials/*.tex`（`TEXV0005`）、`shaders/**/*.frag|.vert` ×18、`models/*.mdl`（`MDLV0021`）、`fonts/*.otf`、中文命名纹理 |
| 期望识别 | `MpkgKind.PKGM` / `containerLabel=PKGM0019` / 缩略图 = `preview.gif` 首帧 / 「设为壁纸」置灰 |

## 附录 B · 与既有规格的边界速查

| 既有规格 | 本规格动作 |
| --- | --- |
| `N-BG-005` ZIP 解包 / `MpkgContract` | **零改动**；仅在识别层把其结果标为 `ZIP_SCENE`，预览只读首帧 |
| `N-BG-006` PKGM 解码 / 浏览器 | **零改动**；复用 `PkgmPackageDecoder` / `PkgmContract` / `PkgmBrowserSheet`，补列表级预览与发现层 |
| `N-BG-007` 导入识别修复 | **零改动** `BackgroundFileSignature` / `SourceResolver`；并列新增 `MpkgRecognizer`，补齐 PKGM 格式盲区 |
| `DC-014` 资产清单 / 15 错误码 | **零变更**；扫描索引是独立本地缓存，不写清单、不扩错误码 |
| `ADR-015` D-6 / `SEC-011` | 边界不放松：不执行、不渲染、不联网、不播放真实容器 |
| `ARC-007` / `N-UI-001/002` / 15 步门禁 | 全部新 UI 与状态按既有纪律落地 |
