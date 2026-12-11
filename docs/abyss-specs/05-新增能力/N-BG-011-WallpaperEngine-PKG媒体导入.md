# N-BG-011 · Wallpaper Engine PKG 媒体导入（PKGM / PKGV + TEX）

> 深渊工具 Abyss Tools · 软件规格说明书（新增能力 · 已实现待真机回归）  
> 状态：**已实现 · 待真机回归** ｜ 优先级：**P1** ｜ 里程碑：**M2** ｜ 承载形态：**主壳内置** ｜ 基线：**v0.12.8 / versionCode 177**

| 项 | 值 |
| --- | --- |
| 规格编号 | `N-BG-011` |
| 所属域 | 新增能力 · 动态背景 |
| 承载形态 | 主壳内置（`:core:common` + `:feature:background` + `:feature:settings`） |
| 当前状态 | 已实现 · 待真机回归 |
| 优先级 / 里程碑 | P1 / M2 |
| 组织与基线 | `abyss-tool/Abyss-Tools` main `0635426`；开源实现参考 mpkg-convert / RePKG（均 MIT） |
| 关联规格 | `N-BG-006`、`N-BG-008`、`N-BG-009`、`N-WP-003`、`DC-014`、`N-BG-001~003` |
| 标签 | PKGM · PKGV · TEX · DXT · ETC2 · LZ4 · 媒体导入 · 零第三方运行时 |

## 1. 目标与范围

用户在 `.mpkg` / `scene.pkg` 中选择壁纸后，深渊工具应把其中**现成可播放的媒体**提取出来并登记为动态背景资产，而不是停留在只读浏览。

### 1.1 范围内

- 同时识别移动端 `PKGM####` 与桌面端 `PKGV####` 明文偏移容器（两者结构同构）。
- 从容器中提取：
  - 直接 `.mp4` / `.m4v` / `.webm` 条目；
  - 视频纹理（`.tex` 内嵌 MP4，支持原始与 LZ4 压缩 mip）；
  - 静态 TEX（RGBA8888 / RG88 / R8 / DXT1/3/5 / ETC2 / 内嵌 PNG/JPEG/GIF/WebP/BMP）；
  - 普通图片条目与 `preview.*` 兜底。
- 复用现有 `BackgroundRepository` / `SafBackgroundAssetGateway` / `AnimatedBackgroundLayer`，不新建播放引擎。
- 导入成功后按现有闸门快照决定 `LIVE` / `POSTER`，静态图与动态媒体互斥语义保持不变。

### 1.2 范围外（必须诚实声明）

- **不执行** SceneScript、着色器、粒子、模型、Puppet、Web 图层；它们不是当前 Android 媒体管线能等价渲染的内容。
- 不承诺把复杂场景压成一张完整壁纸；若包内没有现成视频/静态主图，导入会明确失败或仅使用 preview 兜底。
- 不引入 WebView/WebGL 场景运行时；该能力需另立 ADR、许可证/SBOM 审查与真机性能验证。
- 不支持的专有格式（例如暂未覆盖的 TEX 变体、非 Android 可解码的编码）按候选失败继续尝试下一项，最终给出人话回执，不伪造成功。
- 不联网 Workshop；不执行包内脚本；不申请新权限。

## 2. 现状锚点

| 锚点 | v0.12.8 实测 |
| --- | --- |
| `PkgmContract` | 只接受 `PKGM`，`PKGV` 被当作坏魔数；`.tex` 不做像素解码 |
| `PkgmImportRouter` | PKGM 产出 `PkgmBrowse`，`mutatesBackground=false`，只读浏览 |
| `MpkgPreviewSource` | 设为壁纸只挑 `EntryKind.IMAGE`，忽略 TEX / 视频纹理 |
| `BackgroundContract` | 全部资产 20MiB 上限；4K 视频与场景视频纹理无法登记 |
| 播放链 | 已有 IMAGE / ANIMATED_IMAGE / VIDEO 播放与 poster 抽取，可直接承接提取结果 |

## 3. 格式契约

### 3.1 PKG 容器

沿用 `PkgmContract` 的 fail-closed 校验，仅把魔数白名单从 `PKGM` 扩展为 `PKGM` / `PKGV`：

```text
u32 magicLen（8）
"PKGM" / "PKGV"
4 位 ASCII 版本
u32 entryCount
entryCount × { u32 pathLen, path, u32 dataOffset, u32 dataSize }
明文数据区
```

- `PkgmManifest` 增加 `magic`（完整 8 字节）与 `container`（`PKGM` / `PKGV`）。
- 版本号只展示、不做行为分支；路径穿越、重复路径、非法 UTF-8、偏移越界继续拒绝。
- `PKGM` 走移动端 TEX 布局，`PKGV` 走桌面端 TEX 布局。

### 3.2 TEX

新增纯 JVM `WallpaperTexDecoder`，支持：

- `TEXV0005` + `TEXI0001` + `TEXB0001~0004`
- `TEXV0004` 旧容器
- 视频纹理 descriptor：仅暴露 `payloadOffset` / `payloadSize` / `isLz4`，由 Android 侧流式复制或解压，避免整段进内存
- 静态纹理 → RGBA 或内嵌编码图片
- DXT1/3/5、ETC2_RGBA8、RGBA8888、RG88、R8、LZ4 block

TEX 格式知识来自 MIT 许可的 mpkg-convert；DXT 解压继续沿用 RePKG MIT 血统。

### 3.3 候选排序

`PkgmMediaPlanner` 输出确定性 fallback 顺序：

1. 视频（直接 MP4/WebM + 视频 TEX，按解码尺寸与路径惩罚排序）
2. 静态 TEX（按像素面积 × 格式质量 × 画质路径惩罚排序）
3. 普通图片（按字节大小与路径惩罚排序，包含 preview 兜底）

mask / effect / UI / preview / 图标等路径被强惩罚，避免把遮罩或预览图当主图。某个候选解码失败时继续尝试下一项。

## 4. 导入链

```text
SAF URI
  → MpkgImportRouter Stage 0/1/2（现有校验）
  → ImportRoute.PkgmPackage
  → 导入入口：PkgmMediaImporter
       → 流式提取候选到 .incoming/
       → SourceResolver.snapshotOf（SHA-256）
       → SafBackgroundAssetGateway.import(source=LOCAL_MPKG)
       → importGate（真实闸门快照）
       → register（同一 DC-014 清单）
  → 浏览入口：PkgmBrowserSheet（零落盘、零清单写入）
```

### 4.1 大小与安全边界

| 项 | 限制 |
| --- | --- |
| 容器 | ≤256MiB，条目 ≤2048，路径 ≤260B |
| 包内视频 | ≤256MiB；4K / 60fps 以内 |
| TEX 图片条目 | ≤64MiB |
| 普通图片 | ≤32MiB |
| RGBA 解码 | ≤64MiB |
| 像素数 | ≤16,777,216（4096²） |

- 直接 SAF 媒体仍保持既有 20MiB / 1080×2400 / 30fps 上限。
- `LOCAL_MPKG` 资产在 `BackgroundContract` 中使用独立 256MiB 上限；清单 schema 版本不变。
- 临时文件只落在应用私有 `.incoming/`；失败清理，不产生半份清单。

## 5. 功能需求

| 编号 | 需求描述 | 实现锚点 |
| --- | --- | --- |
| FR-001 | `PkgmContract` 同时接受 PKGM / PKGV，manifest 暴露完整 magic 与容器族 | `PkgmContract.decode` |
| FR-002 | 魔数决策表新增 PKGV 一级签名；Stage-2 仍复用同一结构校验 | `BackgroundFileSignature` / `MpkgImportRouter` |
| FR-003 | 纯 JVM TEX 头解析支持 TEXV0004/0005、TEXB0001~0004、视频 descriptor | `WallpaperTexDecoder` |
| FR-004 | 支持 RGBA8888 / RG88 / R8 / DXT1/3/5 / ETC2 / 内嵌图片 / LZ4 | `WallpaperTexDecoder` |
| FR-005 | 视频纹理与直接视频必须流式提取，禁止整段读入内存 | `PkgmPackageDecoder.copyRangeTo` / `openRangeStream` |
| FR-006 | 候选排序优先视频，静态图使用面积/格式/路径质量分并支持逐项 fallback | `PkgmMediaPlanner` |
| FR-007 | 导入结果登记为现有 IMAGE / ANIMATED_IMAGE / VIDEO 资产，复用现有播放链 | `PkgmMediaImporter` |
| FR-008 | `ImportRoute.PkgmPackage` 导入分支变更背景；浏览分支仍零状态变更 | `MpkgImportRouter` / `DynamicBackgroundCard` |
| FR-009 | 包内视频与 4K 媒体使用独立上限；直接 SAF 限额不变 | `BackgroundContract` / `SafBackgroundAssetGateway` |
| FR-010 | 扫描预览与主卡都提供导入动态背景显式动作；能力声明不得声称运行脚本 | `MpkgPreviewSheet` / `DynamicBackgroundCard` |
| FR-011 | 不新增 Gradle 依赖、不新增权限、不联网、不执行包内脚本 | 全局 |
| FR-012 | 失败全部人话化并清理临时文件；候选失败继续尝试下一项 | `PkgmMediaImporter` |

## 6. 验收标准

| 编号 | 验收条件 | 方法 |
| --- | --- | --- |
| AC-001 | PKGM / PKGV 同构容器均解码成功，magic / container / version 正确 | `PkgmContractTest` |
| AC-002 | PKGV 一级签名独立命中，PKGX / 裸 MPKG 仍拒绝 | `BackgroundFileSignatureTest` / `MpkgSignatureRouteTest` |
| AC-003 | RGBA、DXT1、ETC2、TEXV0004、LZ4、内嵌 PNG、视频 descriptor 全部单测通过 | `WallpaperTexDecoderTest` |
| AC-004 | 视频优先、主图压过 preview/UI/mask、plain image 兜底 | `PkgmMediaPlannerTest` |
| AC-005 | `LOCAL_MPKG` 25MiB 资产通过、直接 SAF 25MiB 仍拒绝 | `BackgroundContractTest` |
| AC-006 | 导入与浏览共用路由器；浏览不改清单，导入登记 VIDEO/IMAGE | CI 单测 + 真机 |
| AC-007 | 失败候选不阻断后续候选；最终失败无半份文件 / 无 revision 递增 | 代码走查 + 真机 |
| AC-008 | 无新增依赖 / 权限 / 第三方运行时；MIT 声明齐全 | `git diff` + 许可证文件 |
| AC-009 | `bash tools/local_gate.sh --jvm` 与 GitHub Actions 全绿 | CI |

## 7. 许可与来源

- mpkg-convert（MIT）：TEX/容器与图片排序算法来源；保留版权与许可声明。
- RePKG（MIT）：DXT 解压与格式对照 oracle；保留版权与许可声明。
- 未复制 GPL 项目代码（`unmpkg` / `lianpkg` 等）。
- 详见 `docs/THIRD_PARTY_NOTICES.md`。

## 8. 真机待验

- OEM Provider 的 `InputStream.skip` 行为与 `.incoming/` 大文件落盘。
- ETC2 CPU 解码在低端机的耗时与内存峰值。
- 4K / 60fps 视频导入后 `MediaMetadataRetriever` 的抽帧表现。
- 含中文路径、重复候选、受损 TEX 的真实样本族。

## 9. 变更记录

| 版本 | 日期 | 说明 |
| --- | --- | --- |
| 0.1 | 2026-12-10 | 建立并实现 PKGM/PKGV + TEX 媒体导入；场景脚本运行时明确不在本规格范围 |
