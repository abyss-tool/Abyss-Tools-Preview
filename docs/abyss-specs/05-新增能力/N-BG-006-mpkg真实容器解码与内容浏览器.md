# N-BG-006 · `.mpkg` 真实容器（PKGM）解码与内容浏览器

> 深渊工具 Abyss Tools · 软件规格说明书（新增能力 · 已实现待真机回归）  
> 状态：**已实现 · 待真机回归（v0.1）** ｜ 优先级：**P1** ｜ 里程碑：**M2** ｜ 承载形态：**主壳内置（`:core:common` + `:feature:background` + `:feature:settings`）** ｜ 基线：**v0.11.48 / versionCode 122** ｜ 编制日期：**2026-12-07**

| 项 | 值 |
| --- | --- |
| 规格编号 | `N-BG-006` |
| 所属域 | 新增能力 |
| 承载形态 | 主壳内置（内核 `:core:common` 纯 JVM；解码器 `:feature:background`；浏览器 UI `:feature:settings`） |
| 当前状态 | 已实现 · 待真机回归 |
| 优先级 / 里程碑 | P1 / M2 |
| 组织与基线 | 2026-12-07 官方仓 main（`dee02bb` / v0.11.48）实测；真实样本 `3422426571.mpkg`（9,495,134 字节 · 63 条目 · Wallpaper Engine 导出）逐字节逆向 |
| 关联规格 | `N-BG-001`（动态背景设置卡）、`N-BG-005`（`.mpkg` 解包与轻量互动，**本规格是其格式盲区的补集**）、`DC-014`（错误码族复用）、`ADR-015`（D-6 本地解包边界）、`FEAT-005`（Snackbar 回执）、`QA-008` |
| 标签 | .mpkg · PKGM 容器 · Wallpaper Engine · 只读浏览 · 零第三方依赖 · fail-closed |

---

## 1. 目标与范围

### 1.1 问题本质（v0.11.48 实测）

`N-BG-005` 把 `.mpkg` 当作 **ZIP 形态**处理（`PK\x03\x04` 魔数探测 + 平台 `ZipFile` 解包，白名单只收媒体 + 自家 `abyss-scene-v1` 的 `scene.json`）。但 **Wallpaper Engine 真实导出包不是 ZIP**，而是 `PKGM` 前缀的**明文偏移容器**（见 §2 逆向结论）：

- 真实包在导入链第一步 `ZipFile(tmp)` 即抛 `ZipException` → `E_BG_MPKG_INVALID`（「壁纸包打不开」）整包拒收；
- 真实包内是 `project.json` / `scene.json`（WE 场景格式）/ GLSL 着色器 / `.tex` 纹理 / `.mdl` 模型 / `.otf` 字体 / `preview.gif`，与 `N-BG-005` 的媒体白名单完全不相交。

用户需求即：**把真实 `.mpkg` 解开让人看**——「内置在动态背景模块里能让我浏览这个文件」。本规格交付**只读内容浏览器**，不与 `N-BG-005` 播放链争地盘（让位原则：官方 ZIP 解包链零改动）。

### 1.2 范围内（M2）

- 纯 JVM 解码内核 `PkgmContract`（`core:common`）：PKGM 容器结构解析 + fail-closed 校验 + 条目分类 + `project.json` 摘要 + JSON 重排（prettyPrint）。
- Android 解码器 `PkgmPackageDecoder`（`feature:background`）：SAF URI → 头部探读 → 契约解码；条目级随机访问（不整包读内存）。
- 浏览器 UI `PkgmBrowserSheet`（`feature:settings`，挂在 `DynamicBackgroundCard`）：概览卡（版本 / 条目数 / 总字节）+ `project.json` 摘要 + 条目列表（分类徽标 + 人类可读大小）+ 条目详情（JSON / 着色器文本 / GIF 首帧 / 二进制元信息）。
- 错误码复用 `DC-014` §5 既有族（零契约改动）；全部失败 fail-closed + Snackbar 人话。

### 1.3 范围外（明确不做，防口径膨胀）

- **不播放**真实 PKGM 包（场景渲染属桌面引擎；`N-BG-005` FR-015 边界声明继续有效）。
- **不执行 / 不渲染**包内脚本、着色器、粒子、网页层；不联网 Workshop（`ADR-015` D-6/D-9）。
- **不改动** `N-BG-005` ZIP 导入链与 `DC-014` 资产清单（浏览器只读，不登记资产、不落盘解包）。
- `.tex` / `.mdl` 等专有二进制**只展示元信息**（魔数 / 尺寸摘要），不做像素级解码（那需要逆向 WE 纹理压缩格式，另案）。
- 不引入第三方解包 / 渲染库；不新增 Gradle 模块；SDK 整组不动（R3 / R6）。

---

## 2. 容器格式（真实样本逐字节逆向结论）

对 `3422426571.mpkg`（9,495,134 字节）实测，格式如下（多字节整数一律小端）：

```
偏移 0x00  u32  magicLen        = 8（魔数块字节长度）
偏移 0x04  4B   magic           = "PKGM"
偏移 0x08  4B   version         = "0019"（ASCII 数字）
偏移 0x0C  u32  entryCount      = 63
偏移 0x10  ── 条目表 × entryCount ──
            u32  pathLen        ≤ 260
            pathLen B path      UTF-8（含中文文件名，如「光环」「六野」「图层 1」）
            u32  dataOffset     相对数据区起点
            u32  dataSize
条目表结束  ── 数据区（明文，不压缩）──
            条目数据按 dataOffset/dataSize 定位；实测 63 条偏移链
            0 → 1777 → 2239 → … → 9,491,984 连续无缝，条目表尾 + 总数据
            = 文件大小（9,495,134）精确闭合。
```

样本内容画像：`project.json`（画师 / 描述 / 类型元数据）、`scene.json`（WE 场景）、`effects/*/effect.json` × 7、`materials/*.json` + `.tex` 纹理（含中文命名）、`shaders/**/*.frag|.vert` × 18、`models/*.json|.mdl`、`fonts/*.otf` × 2、`particles/presets/*.json` × 2、`preview.gif`（`GIF89a`）。纹理魔数 `TEXV0005`、模型魔数 `MDLV0021`。

**解码器不依赖偏移链连续性**（那是打包器的顺序习惯而非格式承诺）：只强制每条 `dataOffset + dataSize ≤ 数据区大小`（fail-closed）。

---

## 3. 契约与接口

### 3.1 纯 JVM 侧（`:core:common` · `PkgmContract`）

```kotlin
object PkgmContract {
    const val MAGIC = "PKGM"
    const val MAX_ENTRIES = 2048            // 条目数上限（防炸弹）
    const val MAX_PATH_BYTES = 260          // 单路径字节上限
    const val MAX_PACKAGE_BYTES = 256 MiB   // 浏览只读不解压，上限放宽于 N-BG-005
    const val HEAD_PROBE_BYTES = 2 MiB      // Android 侧头部探读建议值（表极限 ~570KB）

    enum class EntryKind { JSON, SHADER, IMAGE, TEXTURE, MODEL, FONT, TEXT, BINARY }

    data class PkgmEntry(path, dataOffset, dataSize, kind)
    data class PkgmManifest(version, dataRegionStart, entries, totalDataBytes)
    data class PkgmProjectSummary(title, type, description)   // description 截断至 120 字

    fun decode(headBytes: ByteArray, fileSize: Long): Result<PkgmManifest>   // fail-closed
    fun classify(path: String): EntryKind                                   // 按扩展名
    fun projectSummary(projectJson: String): Result<PkgmProjectSummary>     // 未知键忽略
    fun prettyJson(raw: String): String                                    // 失败原文返回
}
```

校验顺序（§5 语义）：`fileSize ≤ 256MiB` → `magicLen ∈ [8, 64]` → 魔数 `PKGM` + 版本 4 位 ASCII 数字 → `entryCount ∈ [1, 2048]` → 逐条（`pathLen ≤ 260` / UTF-8 严格解码 / 穿越拒绝：`/` 开头、`..`、`\`、`\0` / `dataOffset + dataSize ≤ 数据区`）→ `dataRegionStart + totalData ≤ fileSize`。headBytes 不足以覆盖条目表 → 失败（不静默截断）。

### 3.2 Android 侧（`:feature:background` · `PkgmPackageDecoder`）

```kotlin
class PkgmPackageDecoder {
    data class OpenedPackage(manifest, source: Uri, fileSize: Long)
    fun open(context, uri): Result<OpenedPackage>          // AssetFileDescriptor 探读前 2MB
    fun readEntry(context, opened, entry): Result<ByteArray>   // 条目级随机访问（skip + 读 size）
    fun readText(context, opened, entry): Result<String>       // UTF-8
    fun decodeImage(context, opened, entry): Result<Bitmap>    // BitmapFactory（GIF 首帧）
}
```

条目读取按 `dataRegionStart + dataOffset` 定位、只读 `dataSize` 字节——**不整包进内存**（9.5MB 样本峰值即单条目上限，最大单条 2.7MB）。

### 3.3 UI 侧（`:feature:settings` · `PkgmBrowserSheet`）

`DynamicBackgroundCard` 新增「浏览包内容」入口（独立 SAF 选择器，MIME `application/octet-stream`）→ 解析成功即拉起浏览器；失败 Snackbar 人话（复用 `DC-014` 错误文案）。

---

## 4. 浏览语义（只读三平面）

| 条目分类 | 判定 | 详情视图 |
| --- | --- | --- |
| `JSON` | `.json` | prettyJson 重排文本，可选中复制 |
| `SHADER` | `.frag` / `.vert` / `.glsl` | 原文等宽文本 |
| `IMAGE` | `.gif` / `.jpg` / `.png` / `.webp` | BitmapFactory 解码位图（GIF 取首帧） |
| `TEXTURE` | `.tex` | 元信息卡：魔数（`TEXV0005` 等）+ 字节数 |
| `MODEL` | `.mdl` | 元信息卡：魔数 + 字节数 |
| `FONT` | `.otf` / `.ttf` | 元信息卡：魔数 + 字节数 |
| `TEXT` | `.txt` / `.md` / `.cfg` / `.ini` | 原文文本 |
| `BINARY` | 其余 | 元信息卡：字节数 + 头 8 字节 hex |

列表按路径字典序；每行左侧路径（小字省略）、右侧人类可读大小（B/KB/MB）。概览区：容器版本（如 `PKGM0019`）、条目数、总数据字节、分类计数。

---

## 5. 失败语义与安全（fail-closed）

- 全部失败即失败：坏魔数 / 坏版本 / 零条目 / 超条目上限 / 路径穿越 / 偏移越界 / head 探读不足 → `E_BG_MPKG_INVALID`（「壁纸包打不开」）；`fileSize > 256MiB` → `E_BG_MPKG_BOMB`（「壁纸包结构异常」）；错误 detail 经 `ContractException` 携带，不回显路径原文（`SEC-009` 日志纪律）。
- 浏览器**零落盘**：不解包到私有目录、不写 `DC-014` 清单、`revision` 不递增——关闭浏览器即无痕。
- 读取条目字节数以契约校验过的 `dataSize` 为准，`skip` 与 `read` 均验证实际字节数，不符即失败（不吞短读）。
- 不执行任何条目内容；不申请任何新权限（SAF 一次性读授权）。

---

## 6. 功能需求（FR）

| 编号 | 需求描述 | 实现锚点 |
|---|---|---|
| FR-001 | PKGM 容器解码内核纯 JVM 零 Android 依赖；结构按 §2（`magicLen` + `PKGM` + 版本 + `entryCount` + 条目表 + 明文数据区） | `PkgmContract.decode` |
| FR-002 | fail-closed 校验族全部生效：fileSize ≤256MiB / magicLen ∈[8,64] / 版本 4 位 ASCII 数字 / 条目数 ∈[1,2048] / pathLen ≤260 / 路径穿越与非法 UTF-8 拒绝 / `dataOffset+dataSize` 越界拒绝 / head 不足拒绝 | `PkgmContract.decode` |
| FR-003 | 条目分类八类（JSON/SHADER/IMAGE/TEXTURE/MODEL/FONT/TEXT/BINARY）按扩展名判定，纯函数可单测 | `PkgmContract.classify` |
| FR-004 | `project.json` 摘要提取：title / type / description（截断 120 字），未知键忽略、坏 JSON fail-closed | `PkgmContract.projectSummary` |
| FR-005 | JSON 浏览视图经 prettyJson 重排；重排失败原文返回（不因格式化失败阻断浏览） | `PkgmContract.prettyJson` |
| FR-006 | Android 解码器条目级随机访问：按 `dataRegionStart + dataOffset` 定位只读 `dataSize` 字节，短读 / 长读均失败；不整包进内存 | `PkgmPackageDecoder.readEntry` |
| FR-007 | 图片类条目（含 `preview.gif`）用平台 `BitmapFactory` 解码显示（GIF 首帧）；解码失败给人话不崩溃 | `PkgmPackageDecoder.decodeImage` |
| FR-008 | 浏览器零落盘：不写私有目录、不登记 `DC-014` 清单、不递增 `revision`；关闭即无痕 | `PkgmBrowserSheet` |
| FR-009 | 浏览器入口在 `DynamicBackgroundCard` 内，独立 SAF 选择器；失败 Snackbar 人话（复用 `DC-014` §5 文案） | `DynamicBackgroundCard` |
| FR-010 | 全部新文案 ≤18 字符（UI-001）；Text 全显式取色（N-UI-002 FR-003）；零硬编码 token（M3E §10）；零第三方依赖、零新模块 | 全局 |

---

## 7. 验收标准（AC）

| 编号 | 验收条件 | 方法 |
|---|---|---|
| AC-001 | 真实样本（63 条目 · 9.5MB · 中文件名）解析成功：版本 `0019`、条目 63、总数据 9,491,984、数据区起点 3,150 | `PkgmContractTest`（同构夹具） |
| AC-002 | 坏魔数（`PKGV` / 乱字节）/ 坏版本（`001A`）/ 零条目 / 超限条目 / 穿越路径（`../` / `/abs` / 反斜杠 / `\0`）/ 偏移越界 / head 截断 全部 `Result.failure` | `PkgmContractTest` |
| AC-003 | 八类分类矩阵逐条核对；`project.json` 摘要（含中文描述截断）；prettyJson 合法重排 / 坏输入原文返回 | `PkgmContractTest` |
| AC-004 | 条目随机访问：大样本条目（2.7MB 纹理）读取字节与偏移定位一致；短读失败 | 真机 + 解码器契约 |
| AC-005 | 浏览器可浏览：概览 + 摘要 + 列表滚动 + JSON/着色器文本 + GIF 首帧 + 二进制元信息；关闭后私有目录零新增文件 | 真机 |
| AC-006 | `N-BG-005` 既有测试与 ZIP 导入链零回归；`local_gate.sh --jvm` 全绿；无新增第三方依赖 | CI |

---

## 8. 依赖与风险

**依赖**：`N-BG-001`（设置卡挂载点）、`N-BG-005`（边界互补，本规格不碰其链路）、`DC-014`（错误码族复用）、`ADR-015`（D-6）、`SEC-009`（日志纪律）、`UI-001` / `N-UI-002`（文案与取色门禁）。

**风险**：
- **格式版本演进**（`0016` ~ `0019` 同构，未来版本可能变结构）→ 版本号只做展示不做行为分支；解码校验全维度 fail-closed，新版本结构变动即拒收并给人话，不猜格式。
- **超大包内存**（256MiB 上限内逐条目读取）→ 条目级随机访问，峰值 = 最大单条目；256MiB 上限独立于 `N-BG-005` 的 32MiB（解包落盘与只读浏览风险面不同）。
- **专有二进制不可读**（`.tex` / `.mdl` 像素级解码缺失）→ 元信息卡如实声明「二进制条目」，不冒充可渲染。
- 用户期待「浏览 = 可播放」→ FR-009 入口文案与 `N-BG-005` FR-015 边界声明共同管理预期。

---

## 9. 变更记录

| 版本 | 日期 | 说明 |
|---|---|---|
| 0.1 | 2026-12-07 | 依据真实样本 `3422426571.mpkg` 逐字节逆向建立：PKGM 容器解码内核 / Android 随机访问解码器 / 只读浏览器三平面；与 `N-BG-005` ZIP 链互不触碰（补集定位）；错误码复用 `DC-014` 既有族。 |
