# N-BG-005 · .mpkg 解包与轻量互动壁纸引擎

> 深渊工具 Abyss Tools · 软件规格说明书（新增能力 · 已实现待真机回归）  
> 状态：**已实现 · 待真机回归（v0.2 · 口径已确认）** ｜ 优先级：**P1** ｜ 里程碑：**M1** ｜ 承载形态：**主壳内置（`feature:interactive`）** ｜ 基线：**v0.11.39 / versionCode 113** ｜ 编制日期：**2026-12-07**

| 项 | 值 |
| --- | --- |
| 规格编号 | `N-BG-005` |
| 所属域 | 新增能力 |
| 承载形态 | 主壳内置（`feature:interactive`，第 34 个模块） |
| 当前状态 | 已实现 · 待真机回归 |
| 优先级 / 里程碑 | P1 / M1 |
| 组织与基线 | 2026-12-07 克隆 `github.com/abyss-tool/Abyss-Tools` 实测；v0.11.39 / versionCode 113 |
| 关联规格 | `N-BG-001`、`N-BG-002`、`N-BG-003`、`DC-014`、`ADR-014`、`ADR-015`、`FEAT-012`（铁律与视差口径）、`UPD-008`（原子写）、`SEC-009`、`QA-007` |
| 标签 | .mpkg · 本地解包 · 轻量互动 · 视差 · 解压炸弹防护 · 零第三方依赖 |

---

## 1. 目标与范围

把用户确认的「要 `.mpkg` / 互动壁纸」落成可编译、可验收的规格：主壳内提供 `.mpkg` **本地解包**能力与**轻量互动层**（`feature:interactive`，第 34 个 Gradle 模块），作为 `N-BG-003` 播放链路的上游资产来源。

**能力边界（必须先看，避免过度承诺）**：`.mpkg` 是桌面端专有封装，Android 伴侣 App 不直接运行桌面场景；「高性能」质量档会丢失互动。因此本规格交付的是：

- **做**：本地把 `.mpkg` 解开为媒体 + `scene.json`，登记进 DC-014 同一份清单；提供 `TOUCH` / `GYRO` / `TIME_OF_DAY` / `POWER_STATE` 四类**轻量互动**；不引第三方运行时。
- **不做**：不执行 `.mpkg` 内脚本 / 粒子系统 / 网页层；不联网 Workshop；不提供 PC 端对等互动；不做 AUDIO 音频可视化（不申请 `RECORD_AUDIO`）。完整脚本级互动运行时属后续另案（需单开 ADR + 许可证 / SBOM 审查，`ADR-015` D-9）。

---

## 2. 现状锚点（v0.11.39 实测）

| 锚点 | 实测结论 |
| --- | --- |
| `feature/wallpaper/.../WallpaperScene.kt` | `PARALLAX_FACTOR = 0.08f` 视差口径，互动层复用同一数值 |
| `feature/wallpaper/.../AbyssWallpaperService.kt` | 30fps / 不可见必停铁律，互动帧循环沿用 |
| `core/common/.../background/MpkgContract.kt` | 纯 JVM 解包契约（本规格新增；条目白名单 / 炸弹防护 / scene 解析） |
| `feature/interactive/.../MpkgExtractor.kt` | 平台 `ZipFile` 解包（本规格新增） |
| `feature/interactive/.../GyroInteractionSource.kt` / `TouchParallax.kt` | 传感器与触点互动（本规格新增） |
| `feature/settings/.../DynamicBackgroundCard.kt` | 导入入口（zip 魔数探测走解包链）+ 能力声明文案 |

---

## 3. 契约与接口

### 3.1 纯 JVM 侧（`:core:common`）

```kotlin
object MpkgContract {
    const val MAX_ENTRIES = 64; MAX_UNPACKED_BYTES = 64MiB; MAX_RATIO = 64
    const val SCENE_SCHEMA = "abyss-scene-v1"; SCENE_FILE = "scene.json"
    val MEDIA_EXTENSIONS = setOf(jpg/jpeg/png/webp/heif/gif/mp4/webm)
    fun inspect(entries: List<ZipEntryInfo>): Result<MpkgManifest>   // 前置全量校验
    fun parseScene(json: String): Result<SceneDescriptor>            // fail-closed
}
object InteractionMath {
    fun parallaxOffset(tiltX, tiltY, factor): Offset2D
    fun clampOffset(offset, maxAbs = 0.2f): Offset2D
    fun normalizeTilt(radians: Float): Float    // NaN/∞ → 0
}
```

### 3.2 Android 侧（`:feature:interactive`）

```kotlin
class MpkgExtractor(repo: BackgroundRepository) {
    fun extract(context, uri): Result<MpkgAsset>              // 解包（IO 阻塞）
    fun register(asset: MpkgAsset, gate): Result<BackgroundAsset>  // 一次原子写回填清单
}
class GyroInteractionSource(context) {
    fun start(): Result<Unit>; fun close()                     // close 幂等注销监听
    var tiltX / tiltY: Float   // Compose state，[-1, 1] 归一化
}
fun Modifier.touchParallax(enabled, onParallax): Modifier     // 空白区拖动 → 视差增量
```

### 3.3 与 DC-014 的衔接

解包媒体逐条登记进 `assets[]`（`kind = MPKG_MEDIA` / `source = LOCAL_MPKG`），`package` 元数据（format / sourceSha256 / dir / entryCount / unpackedBytes / maxRatio / sceneFile）与 `interaction` 配置**一次原子写**回填 —— 不另立第二份清单（DC-014 FR-013）。`LOCAL_MPKG` 仍属「本地」，零出站请求。

---

## 4. 解包流程与安全（顺序即规格）

```
SAF 选中 .mpkg（zip 魔数 PK\x03\x04 探测）
  → 复制到 backgrounds/.incoming/<uuid>.tmp（不直接解到目标目录）
  → 压缩包本体 ≤32MiB 前置上限
  → MpkgContract.inspect：条目数 ≤64、单条压缩比 ≤64:1、解压总量 ≤64MiB、
     路径穿越 / 绝对路径拒绝、扩展名白名单（媒体 + scene.json）
  → 脚本 / so / dex / html 条目 = 非白名单 → 整包拒绝（fail-closed，
     不做「丢弃后继续」—— 出现可执行条目即来源不明）
  → 逐条解压到 backgrounds/packages/<sha256>/
  → scene.json → MpkgContract.parseScene（未知 schema / 枚举 / 越界视差拒绝）
  → 媒体尺寸探测（BitmapFactory bounds / MediaMetadataRetriever）
  → 资产 + package 元数据 + 互动配置一次原子写（UPD-008 备份 → 应用 → 回滚）
  → 删除 .incoming 临时文件；Snackbar 回执（成功列出场景）
```

**红线**：任何条目不得被执行、不得被当作脚本 / so / dex / html 加载；`scene.json` 只允许描述媒体引用 / 循环 / 视差系数 / 时间规则，不允许携带可执行表达式。解包失败一律 `E_BG_MPKG_INVALID` / `E_BG_MPKG_BOMB` 并清理半份产物，清单 `revision` 不递增。

---

## 5. 轻量互动语义

| 事件 | 来源 | 行为 | 权限 | 默认 |
| --- | --- | --- | --- | --- |
| `TOUCH` | 根 Box `pointerInput`（`detectDragGestures`） | 空白区拖动驱动背景视差偏移（增量累积，夹取 ±0.2）；子内容消费的事件不扰动 | 无 | 开 |
| `GYRO` | `SensorManager` 加速度计 | 倾斜驱动视差；`close()` 幂等注销监听；Compose state 扇出 | 无新增；**用户显式开关** | 关 |
| `TIME_OF_DAY` | 系统时钟（纯 JVM 数学） | 按 `TimeRule` 切换场景媒体（`PlaylistMath`） | 无 | 开 |
| `POWER_STATE` | `PowerManager`（经 `BackgroundEnv`） | 省电 / 低电量 → 播放与采样冻结（`N-BG-003` FR-010） | 无 | 开 |
| `AUDIO` | — | **明确不做**，避免 `RECORD_AUDIO` 与隐私争议 | — | — |

**与质量档互斥**：`PERFORMANCE` 档下互动自动降级（视差关停）并给人话提示，依据「高性能档丢失互动效果」；`HIGH` / `BALANCED` 提供完整互动。互动帧循环沿用 FEAT-012 铁律：≤30fps、不可见即停、传感器与位图缓存即释放。

**与玻璃采样解耦**：互动只改变**可见播放面**（graphicsLayer 平移）；互动事件**不得**触发 `LayerBackdrop` 重录（否则回到 RenderThread 崩溃史，FR-011）。

---

## 6. 功能需求（FR）

| 编号 | 需求描述 | 实现锚点 |
| --- | --- | --- |
| FR-001 | `.mpkg` 经 SAF 导入并本地解包；解包前必须走 `MpkgContract.inspect` 全量校验 | `MpkgExtractor.extract` |
| FR-002 | 解压炸弹防护：条目数 ≤64、总量 ≤64MiB、单条压缩比 ≤64:1、压缩包本体 ≤32MiB、路径穿越 / 绝对路径拒绝 | `MpkgContract.inspect` |
| FR-003 | 解包产物仅保留白名单媒体 + `scene.json`；脚本 / so / dex / html 条目**整包拒绝**（非白名单即拒收，不加载不执行） | `MpkgContract` |
| FR-004 | `scene.json` 只描述媒体引用 / 循环 / 视差系数 / 时间规则；未知 schema / 枚举 / 坏数值拒绝，不猜版本 | `MpkgContract.parseScene` |
| FR-005 | 解包媒体逐条走 DC-014 的 SHA-256 / mime 探测 / 尺寸探测，登记进同一份清单，不另立资产库 | `MpkgExtractor.register` |
| FR-006 | `source` 新增 `LOCAL_MPKG`（仍属本地）；禁止 `REMOTE` / URL 字段，零出站请求 | DC-014 FR-008 |
| FR-007 | `TOUCH` / `TIME_OF_DAY` / `POWER_STATE` 默认可用；`GYRO` 必须用户显式开关，`close()` 幂等注销监听 | `TouchParallax` / `GyroInteractionSource` |
| FR-008 | `AUDIO` 明确不做，不申请 `RECORD_AUDIO`；播放全程静音 | 全局 |
| FR-009 | `PERFORMANCE` 档互动降级并明示；`HIGH` / `BALANCED` 完整四类 | 交互层 |
| FR-010 | 互动帧循环 ≤30fps、不可见即停、退后台释放传感器与位图缓存 | `BackgroundWiring` / `AnimatedBackgroundLayer` |
| FR-011 | 互动只作用于可见播放面，**不得**触发 `LayerBackdrop` 重录 | `AbyssRoot` graphicsLayer |
| FR-012 | 解包 / 场景解析 / 传感器注册失败分类回执并回落 poster 静帧；`runCatching` 兜底，不留半份资产 | `MpkgExtractor` |
| FR-013 | `InteractionMath` / `MpkgContract` 纯 JVM 可单测；`WallpaperSceneTest` 与 FEAT-012 / FEAT-044 回归零改动通过 | `./gradlew test` |
| FR-014 | 不引入第三方解包 / 媒体 / 渲染 / 传感器库；平台 `ZipFile` / `SensorManager`；R6 工具链整组不动 | 全局红线 |
| FR-015 | 设置卡与导入回执含「手机端不运行桌面互动脚本」声明，不冒充对等互动 | `DynamicBackgroundCard` |

---

## 7. 失败语义与边界

- 全部失败 **fail-closed**：`E_BG_MPKG_INVALID` / `E_BG_MPKG_BOMB` / `E_BG_SCENE_BAD_SCHEMA` / `E_BG_INTERACTION_DENIED` / `E_BG_DECODE_FAILED`，Snackbar 人话错误与修复动作（如「壁纸包打不开，请先在电脑导出视频或图片」）。
- 解包中途失败 → 删除 `packages/<sha>/` 临时产物、删除 `.incoming`、`revision` 不递增；不产生「导入成功但没画面」假态（ARC-007）。
- 传感器不可用 / GYRO 关闭 → 仅关该类互动，其余照常，不整体禁用背景。
- 日志不落文件路径 / URI / 场景名原文（`SEC-009`）。

---

## 8. 验收标准（AC）

| 编号 | 验收条件 | 方法 |
| --- | --- | --- |
| AC-001 | 合法 `.mpkg`（1 png + 1 mp4 + scene.json）导入解包成功，清单新增 `LOCAL_MPKG` 资产可播放 | 真机 + 夹具 |
| AC-002 | 炸弹夹具（65 条目 / 65MiB 膨胀 / 1024:1 压缩比 / 零压缩炸弹条目 / `../` 路径 / 内含 `.js` `.so` `.dex`）全部被拒且无文件落盘 | `MpkgContractTest`（JVM） |
| AC-003 | 坏 `scene.json` 夹具族（未知 schema / 越界视差 / 路径穿越 / AUDIO 互动）全部 `Result.failure` 且错误码对应 | `MpkgContractTest` |
| AC-004 | 解包媒体哈希与 DC-014 清单一致；`revision` 单调；临时文件清理 | 真机 |
| AC-005 | `TOUCH` / `GYRO` / `TIME_OF_DAY` / `POWER_STATE` 四类各有可观察响应；GYRO 关闭后监听已注销 | 真机 + Profiler |
| AC-006 | `PERFORMANCE` 档互动降级提示出现；`HIGH` / `BALANCED` 完整 | 真机 |
| AC-007 | 互动持续 10 分钟：重录 ≤1 次/秒（1FPS 档）、`GlassProbe.readAll()` 无异常、无 RenderThread 累积 | QA-007 |
| AC-008 | 无 `RECORD_AUDIO` 等新增权限；无出站请求；日志不含路径 / URI / 场景名 | 安全回归 QA-006 |
| AC-009 | `WallpaperSceneTest` 与 FEAT-012 / FEAT-044 回归全绿；`feature/wallpaper/`、`core/appearance/` 无 diff；无新增第三方依赖 | CI |
| AC-010 | `local_gate.sh --jvm` 全绿；`QA-008` 登记 FR↔AC | CI |

---

## 9. 依赖与风险

**依赖**：`N-BG-001`、`N-BG-002`、`N-BG-003`、`DC-014`、`ADR-015`（D-6/D-8/D-9）、`FEAT-012`（铁律 / 视差口径）、`UPD-008`、`SEC-009`、`QA-007`。

**风险**：
- **能力落差**：桌面互动无法原样复刻，用户可能认为「互动没做」→ 设置卡显式声明边界（FR-015）。
- 解压炸弹 / 恶意包 → 前置全量校验 + 平台 `ZipFile` 边界读取 + 私有目录隔离。
- 陀螺仪常驻耗电 → 默认关、不可见即 `close()`、POWER_STATE 降频。
- 互动误触发玻璃重录 → FR-011 graphicsLayer 隔离 + QA-007 剖面。
- 后续完整脚本级互动运行时必触 R6 → 单开 ADR + 许可证 / SBOM 审查，不在本规格搭车。

---

## 10. 变更记录

| 版本 | 日期 | 说明 |
| --- | --- | --- |
| 0.1 | 2026-12-07 | 依据口径「要 `.mpkg` / 互动壁纸」建立：平台 zip 本地解包、炸弹防护、四类轻量互动、质量档互斥、与采样解耦。 |
| 0.2 | 2026-12-07 | 落库适配 v0.11.39：ADR 编号顺延；脚本条目从「丢弃后继续」收紧为**整包拒绝**（fail-closed 语义强化）；压缩包本体 ≤32MiB 前置上限；实现锚点回填。 |
