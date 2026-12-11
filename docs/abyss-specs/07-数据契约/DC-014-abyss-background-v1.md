# DC-014 · abyss-background-v1

> 深渊工具 Abyss Tools · 软件规格说明书（数据契约 · 已实现待真机回归）  
> 状态：**已实现 · 待真机回归（v0.2 · 口径已确认）** ｜ 优先级：**P1** ｜ 里程碑：**M1** ｜ 承载形态：**JSON schema（本地资产清单）** ｜ 基线：**v0.11.39 / versionCode 113** ｜ 编制日期：**2026-12-07**

| 项 | 值 |
| --- | --- |
| 规格编号 | `DC-014` |
| 所属域 | 数据契约 |
| 承载形态 | JSON schema（应用私有目录内的本地资产清单） |
| 当前状态 | 已实现 · 待真机回归 |
| 优先级 / 里程碑 | P1 / M1 |
| 组织与基线 | 2026-12-07 克隆 `github.com/abyss-tool/Abyss-Tools` 实测；v0.11.39 / versionCode 113 |
| 关联规格 | `N-BG-001`、`N-BG-002`、`N-BG-003`、`N-BG-005`、`ADR-014`、`ADR-015`、`ADR-007`（fail-closed）、`DC-010`（夹具即契约镜像）、`DC-013`（abyss-appearance-prefs-v1，静态侧互斥共存）、`SEC-009`、`UPD-008`、`QA-002` |
| 标签 | 自定义背景 · schema · fail-closed · SHA-256 · playback · samplePolicy · interaction · package |

---

## 1. 目标与范围

定义「自定义动态背景」资产的**唯一本地数据契约** `abyss-background-v1`：一份清单（`backgrounds/background_manifest.json`）描述当前生效背景、资产库、裁剪 / 适配、采样策略、玻璃自适应、质量档与播放列表。

对齐 `N-BG-001`：契约的可解析 / 可校验部分全部落在 `:core:common` 的**纯 JVM** 代码（`BackgroundContract.parse/encode/validate`），Android 侧只负责 URI → 私有文件 → 契约的搬运。JSON 沿用仓内既有解析方式（kotlinx.serialization，与 core:update 同款版本目录坐标，非新增依赖）。

**与 DC-013（abyss-appearance-prefs-v1）的分界**：DC-013 管静态图背景偏好（SettingsRepository 直管）；本契约管**动态媒体**背景（GIF / 视频 / `.mpkg` 解包媒体）。两套互斥共存（动态生效 → 静态让位，偏好保留互不覆盖）。

**范围外**：网络下发格式、系统壁纸系统侧数据、`.mpkg` 内部结构校验（`MpkgContract` 承担，本契约只收解包后的媒体条目）、`version.json` / `patches.json` 通道（本能力纯本地、零出站请求）。

---

## 2. 现状锚点（v0.11.39 实测）

- `core/common/src/main/kotlin/.../background/BackgroundContract.kt`：本契约唯一实现（parse / encode / validate / validateFileRef / validateDigest）。
- `core/update/.../UpdateModels.kt`：kotlinx.serialization 纯 JVM 先例（本契约同构）。
- `feature/background/.../BackgroundRepository.kt`：清单原子写（写临时 → 校验 → 备份 → 替换 → 回滚，UPD-008 语义）。
- `core/common/src/test/resources/background_manifest.json` + 坏夹具族 ×4：夹具即契约镜像（DC-010）。
- 编号说明：`DC-013` 已被 v0.11.x 的外观偏好契约（abyss-appearance-prefs-v1）占用，本契约顺延为 `DC-014`。

---

## 3. 功能需求（FR）

| 编号 | 需求描述（原子、可验证） |
| --- | --- |
| FR-001 | `schema` 必须精确等于 `"abyss-background-v1"`；缺失 / 未知值一律 `E_BG_BAD_SCHEMA` 拒绝，不做版本猜测。 |
| FR-002 | 每个资产条目必须同时具备 `id` / `kind` / `source` / `file` / `mime` / `sha256` / `width` / `height` / `sizeBytes` / `importedAt`；`file` 只允许 `backgrounds/` 前缀相对路径 + 白名单扩展名；绝对路径、`../`、反斜杠、非白名单扩展名一律 `E_BG_PATH_TRAVERSAL` 拒绝。 |
| FR-003 | `sha256` 为 64 位小写十六进制，且 `id == sha256`（单一事实源，不用自增序号 / UUID）。 |
| FR-004 | 枚举字段（`kind` / `source` / `playback.mode` / `samplePolicy` / `render.fit` / `render.quality` / `render.glassProfile` / `playlist.mode` / `interaction.kinds[]` / `package.format`）只认白名单字符串；未知值 `E_BG_UNKNOWN_ENUM` 拒绝，不静默回落。 |
| FR-005 | 数值字段范围：`render.scrim` 0–0.55、`render.parallaxFactor` 0–0.2、`playlist.intervalMin ≥ 1`、`assets ≤ 24`、`sizeBytes ≤ 20MiB`、`package.entryCount ≤ 64` / `unpackedBytes ≤ 64MiB` / `maxRatio ≤ 64`；越界 `E_BG_RANGE` 拒绝（不静默 clamp 成「成功」）。 |
| FR-006 | `activeId` 必须指向 `assets` 中存在的 `id`；null = 关闭（回落系统主题纯色 / 静态链路）。 |
| FR-007 | 清单写入原子语义：写临时 → 校验刚写入字节 → 备份旧清单 → 替换 → 失败回滚（UPD-008 同款）；任何一步失败不产生半份清单。 |
| FR-008 | `source` 只认 `LOCAL_SAF` / `BUILTIN_POSTER` / `LOCAL_MPKG`；禁止 `REMOTE` / 任意 URL 字段（零出站请求，`SEC-009`）。 |
| FR-009 | `uriRef` 只存 SAF 持久化授权的不透明引用标识（截断），不存可还原的完整外部路径。 |
| FR-010 | `playback.mode = LIVE` 必须伴随全 true 的 `playbackGate`（apiOk / decodeOk / powerOk / visible / userOptIn）；缺一即 `E_BG_PLAYBACK_GATE_DENIED` 拒绝 —— **不得静默改写成 POSTER 冒充已播放**；运行期降级由 `BackgroundPolicy` 现算，不回写清单。 |
| FR-011 | `playback` 必填 `mode`（LIVE / POSTER）与 `fps`（15 / 24 / 30，由 quality 派生）；`muted = true` 为常量，写 `false` 拒绝。 |
| FR-012 | `interaction` 只允许 `TOUCH` / `GYRO` / `TIME_OF_DAY` / `POWER_STATE`；出现 `AUDIO` 或音频权限相关字段 `E_BG_INTERACTION_DENIED` 拒绝。 |
| FR-013 | `package` 记录 `format = "MPKG" / "NONE"` / `sourceSha256` / `dir` / `entryCount` / `unpackedBytes` / `maxRatio` / `sceneFile`；`sceneFile` 同受 FR-002 路径校验；解包媒体逐条登记进 `assets[]`，不另立第二份清单。 |
| FR-014 | `samplePolicy` 只认 `SAMPLE_1FPS` / `SAMPLE_4FPS` / `SAMPLE_PAUSED`；`SAMPLE_4FPS` 需 `playbackGate` 全 true，否则拒绝。 |

---

## 4. 契约与接口

### 4.1 JSON 示例（好夹具基线，与 `src/test/resources/background_manifest.json` 一致）

```json
{
  "schema": "abyss-background-v1",
  "revision": 3,
  "enabled": true,
  "activeId": "b7f3c2a1…64位小写sha256",
  "assets": [{
    "id": "b7f3c2a1…", "kind": "VIDEO", "source": "LOCAL_SAF",
    "uriRef": "saf:doc-7f31",
    "file": "backgrounds/b7f3c2a1….mp4",
    "posterFile": "backgrounds/b7f3c2a1….webp",
    "mime": "video/mp4", "sha256": "b7f3c2a1…",
    "width": 1080, "height": 1920, "sizeBytes": 1843200,
    "durationMs": 8000, "importedAt": "2026-12-07T02:41:00+08:00"
  }],
  "render": { "fit": "CENTER_CROP", "cropLeft": 0.0, "cropTop": 0.08,
    "cropRight": 1.0, "cropBottom": 0.92, "parallaxFactor": 0.08,
    "scrim": 0.18, "quality": "BALANCED", "glassProfile": "AUTO" },
  "playback": { "mode": "LIVE", "fps": 24, "muted": true, "loop": true },
  "samplePolicy": "SAMPLE_1FPS",
  "playbackGate": { "apiOk": true, "decodeOk": true, "powerOk": true,
    "visible": true, "userOptIn": true },
  "playlist": { "enabled": true, "mode": "INTERVAL",
    "ids": ["b7f3c2a1…"], "intervalMin": 60, "byTimeOfDay": [] },
  "interaction": { "enabled": true, "kinds": ["TOUCH", "TIME_OF_DAY", "POWER_STATE"],
    "gyroUserOptIn": false },
  "package": { "format": "NONE", "sourceSha256": null, "dir": null,
    "entryCount": 0, "unpackedBytes": 0, "maxRatio": 0, "sceneFile": null },
  "systemWallpaper": { "appliedAt": null, "flags": ["SYSTEM", "LOCK"], "lastResult": null }
}
```

### 4.2 字段表（摘要；完整域见 `BackgroundContract.kt`）

| 路径 | 类型 / 取值 | 默认 | 说明 |
| --- | --- | --- | --- |
| `schema` | `"abyss-background-v1"` | — | FR-001 |
| `revision` | 非负整数，单调 | `1` | 每次写入 +1；回退不得倒退 |
| `enabled` | bool | `false` | 总开关；关闭即回滚（静态 / 纯色） |
| `activeId` | string \| null | `null` | FR-006 |
| `assets[]` | ≤ 24 条 | `[]` | FR-005 |
| `assets[].kind` | `IMAGE` / `ANIMATED_IMAGE` / `VIDEO` / `MPKG_MEDIA` | — | FR-004 |
| `assets[].source` | `LOCAL_SAF` / `BUILTIN_POSTER` / `LOCAL_MPKG` | — | FR-008（禁 REMOTE） |
| `assets[].file` / `posterFile` | `backgrounds/<…>.<白名单扩展>` | — | FR-002 |
| `assets[].mime` | 白名单 7 mime | — | 解码探测为准 |
| `assets[].sha256` | 64 位小写 hex = `id` | — | FR-003 |
| `render.scrim` | 0–0.55 | `0` | FR-005 |
| `render.parallaxFactor` | 0–0.2 | `0.08` | 与 WallpaperScene.PARALLAX_FACTOR 同口径 |
| `render.quality` | `HIGH` / `BALANCED` / `PERFORMANCE` | `BALANCED` | §4.3 |
| `playback.*` | mode / fps / muted / loop | `LIVE` / 24 / true / true | FR-010 / FR-011 |
| `samplePolicy`（顶层） | 三档 | `SAMPLE_1FPS` | 与 playback.mode 独立 |
| `playbackGate` | 五项 bool | 全 true | 写入时刻快照（FR-010） |
| `playlist.*` | enabled / mode / ids / intervalMin / byTimeOfDay | 开 / INTERVAL / [] / 60 / [] | M1（ADR-015 D-7） |
| `interaction.*` | enabled / kinds[] / gyroUserOptIn | 开 / 三类 / **false** | FR-012（GYRO 显式开关） |
| `package.*` | MPKG 解包元数据 | 空对象 | FR-013 |
| `systemWallpaper.*` | 最近一次通道 B 结果 | — | 仅本地审计回显 |

### 4.3 Quality 上限（数值即规格）

| 档 | 静态长边 | 帧率上限 |
| --- | --- | --- |
| `HIGH` | 1440 | 30 |
| `BALANCED` | 1080 | 24 |
| `PERFORMANCE` | 720 | 15 |

### 4.4 Kotlin 契约接口（`:core:common` 纯 JVM）

```kotlin
object BackgroundContract {
    fun parse(raw: String): Result<BackgroundSpec>            // 失败带错误码
    fun encode(spec: BackgroundSpec): String                 // 稳定字段顺序
    fun validate(spec: BackgroundSpec): Result<BackgroundSpec>
    fun validateFileRef(ref: String): Boolean                // 路径穿越 / 扩展名白名单
    fun validateDigest(hex: String): Boolean                 // 64 位小写 hex
}
```

---

## 5. 失败语义与边界（15 个错误码）

| 错误码 | 触发 | 人话回执（≤18 字，UI-001） |
| --- | --- | --- |
| `E_BG_BAD_SCHEMA` | schema 缺失 / 未知 | 背景配置版本不认识 |
| `E_BG_UNKNOWN_ENUM` | 任一枚举未知 | 背景设置有未知项 |
| `E_BG_BAD_DIGEST` | sha256 格式错 / id 不一致 | 壁纸校验未通过 |
| `E_BG_PATH_TRAVERSAL` | 路径穿越 / 非白名单扩展 | 壁纸路径不合法 |
| `E_BG_RANGE` | 数值越界 / 超上限 | 壁纸超出限制 |
| `E_BG_UNSUPPORTED_MIME` | mime 不在白名单 | 这个格式不支持 |
| `E_BG_MPKG_INVALID` | 包结构非法 / 缺 scene.json | 壁纸包打不开 |
| `E_BG_MPKG_BOMB` | 条目 / 总量 / 压缩比超阈 | 壁纸包结构异常 |
| `E_BG_SCENE_BAD_SCHEMA` | scene.json 坏值 | 场景描述不认识 |
| `E_BG_INTERACTION_DENIED` | GYRO 未开 / 传感器不可用 / 出现 AUDIO | 这类互动没开启 |
| `E_BG_URI_REVOKED` | 授权失效 / 私有文件丢失 | 原文件不可用 |
| `E_BG_DECODE_FAILED` | 抽帧 / 解码失败 | 壁纸读不出来 |
| `E_BG_PLAYBACK_GATE_DENIED` | LIVE 但闸门不全 true | 当前状态不支持播放 |
| `E_BG_WALLPAPER_NOT_ALLOWED` | `isSetWallpaperAllowed() = false` | 系统不允许换壁纸 |
| `E_BG_LOW_MEMORY` | `onTrimMemory` 命中 | 内存紧张已转静帧 |

- 所有错误 **fail-closed**：统一回落 `enabled = false` 等价态（静态 / 纯色），保留上一次有效清单副本不覆盖。
- 契约层自身 IO 一律 `runCatching` 兜底，绝不裸抛给用户（数据 fail-closed / 进程 fail-open）。
- 不产生任何出站请求；不写 URI 全路径进日志。

---

## 6. 验收标准（AC）

| 编号 | 验收条件 |
| --- | --- |
| AC-001 | `BackgroundContractTest` + `MpkgContractTest` 覆盖 15 个错误码；每个坏夹具被 parse / inspect 拒绝且返回对应错误码。 |
| AC-002 | `parse(encode(spec)) == spec` 往返一致；encode 字段顺序稳定，夹具可逐字比对。 |
| AC-003 | `validateFileRef` 对 `../`、绝对路径、反斜杠、非白名单扩展名（.js/.dex/.so/.html）全部 false；`.mpkg` 媒体与 sceneFile 同受校验。 |
| AC-004 | `activeId` 指向不存在资产拒绝；`assets ≤ 24` 越界拒绝；revision 不倒退。 |
| AC-005 | 原子写故障注入三种场景（临时写失败 / 备份失败 / 替换失败）磁盘上不存在半份清单，旧清单可回滚（`BackgroundRepository.writeAtomic`）。 |
| AC-006 | `playback.mode = LIVE` 缺任一闸门即 `E_BG_PLAYBACK_GATE_DENIED`，不静默改写 POSTER；`samplePolicy` 与播放模式互不绑定。 |
| AC-007 | `src/test/resources/background_manifest.json`（好）+ 坏夹具族 ×4（bad_schema / bad_enum / bad_path / bad_gate）入仓；`local_gate.sh --jvm` 全绿。 |
| AC-008 | `SPEC-INDEX.md` 登记 `DC-014` 且 `07-数据契约/` 计数 13 → 14；`QA-008` 登记 FR↔AC。 |
| AC-009 | 好夹具含 playback / samplePolicy / playbackGate / interaction / package 五组字段；坏夹具族覆盖 MPKG_BOMB / SCENE_BAD_SCHEMA / INTERACTION_DENIED / PLAYBACK_GATE_DENIED 四类。 |
| AC-010 | `package` 解包媒体逐条进 `assets[]` 且与 SAF 直导媒体共用同一 poster / Quality / Playlist 链路；不存在第二份资产清单。 |

---

## 7. 依赖与风险

**依赖**：`N-BG-001`、`ADR-014`、`ADR-015`、`ADR-007`、`DC-010`、`UPD-008`、`SEC-009`；kotlinx.serialization（仓内既有坐标）。

**风险**：
- 字段一旦冻结，后续新增必须 `revision` 递增 + 新夹具同步，否则往返夹具红。
- 24 条 / 20MiB 上限是保守值；真机回归有压力优先下调 Quality 而非放宽上限。
- 闸门快照（playbackGate）是写入时刻态，运行期环境变化不回写 —— 契约侧只保「写入时刻一致性」，运行期裁决归 `BackgroundPolicy`（防回写伪造闸门，违反 D-5「不静默」纪律）。

---

## 8. 变更记录

| 版本 | 日期 | 说明 |
| --- | --- | --- |
| 0.1 | 2026-12-07 | 基于 v0.11.35 克隆实测建立 `abyss-background-v1` 草案（编号 DC-013）。 |
| 0.2 | 2026-12-07 | 口径修订：samplePolicy 三档移顶层、新增 playback / playbackGate / interaction / package 字段、LOCAL_MPKG / MPKG_MEDIA、播放列表默认开启前移 M1；错误码 12 → 15。 |
| 0.3 | 2026-12-07 | 落库适配 v0.11.39：DC-013 已被外观偏好契约占用 → 本契约顺延 **DC-014**；与 DC-013 改为互斥共存分界条款；闸门口径补充「写入时刻快照、运行期现算不回写」；实现与夹具锚点回填。 |
