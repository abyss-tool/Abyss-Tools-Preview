# N-FPV-001 · 文件预览核心与契约

> 深渊工具 Abyss Tools · 软件规格说明书（新增能力）  
> 状态：**已实现（v0.11.30）** ｜ 优先级：**P1** ｜ 里程碑：**M2** ｜ 承载形态：**新增能力**

| 项 | 值 |
| --- | --- |
| 规格编号 | `N-FPV-001` |
| 所属域 | 新增能力 |
| 承载形态 | 新增能力（库模块 `:core:preview`） |
| 当前状态 | 已实现（v0.11.30 · 契约 / 路由 / 解析 / UI 四层落地，纯 JVM 单测 60+ 例） |
| 优先级 / 里程碑 | P1 / M2 |
| 组织与基线 | abyss-tool 组织；v0.11.27 / versionCode 101 |
| 标签 | 预览 · 离线 · 契约 |

## 1. 目标与范围

在完全离线的设备上，对任意 SAF Uri 指向的文件给出可用、精致、不泄密的只读预览。
「任何文件」的务实定义：任何 Uri 都能打开一个页面且不崩、不卡、不泄露；已知格式
给结构化精渲，未知格式给元信息 + hex dump + SHA-256 兜底。

## 2. 模块落点

| 模块 | 角色 |
| --- | --- |
| `:core:preview` | 预览库（契约 / 路由 / 解析 / 渲染 / UI 五层） |
| `:app` | 仅依赖契约与入口页，不反向依赖 |
| `:core:designsystem` | 玻璃壳与 M3 组件（preview → designsystem，单向） |

不做 `:feature:preview`：预览要被备份迁移、APK 安装器、二维码工坊共同复用，
做成 feature 会迫使复用方反向依赖 feature，破坏分层。

## 3. 功能需求

| 编号 | 需求描述（原子、可验证） |
|---|---|
| FR-001 | 契约层只依赖 Kotlin 标准库，`PreviewRequest` 以 Uri 字符串而非 `android.net.Uri` 表达。 |
| FR-002 | 解析器 SPI 以 `FormatParser`（key / priority / supports / parse）注册，`ParserRegistry` 按 priority 降序 + key 字典序确定性裁决。 |
| FR-003 | 三级路由：魔数（100）→ MIME（50）→ 扩展名（20）→ 内容启发式（10），冲突记录可读原因。 |
| FR-004 | 四级降级链固定：精渲 → 浅渲染 → 纯文本抽取 → Binary 兜底，每级携带 `DegradeReason`。 |
| FR-005 | 解析全程受 `PreviewOptions` 预算约束（大小 / 超时 / 条目 / 深度 / 节点 / 解压比）。 |
| FR-006 | UI 只消费 `PreviewUiState` 快照，解析层不持有 Android UI 对象。 |

## 4. 契约与接口

```kotlin
data class PreviewRequest(
    val uri: String,
    val displayName: String?,
    val mimeType: String?,
    val hint: PreviewHint,
    val options: PreviewOptions,
)

interface FormatParser {
    val key: String
    val priority: Int
    fun supports(signal: FormatSignal): Match
    suspend fun parse(source: Source, request: PreviewRequest): PreviewResult
}
```

`Source` 是只读抽象（`open()` / `readAt()` / `localFile()`），Android 实现
`ContentResolverSource` 只申请读权限，压缩包 / 字体 / PDF 的本地副本写入
`cacheDir/preview/tmp` 并随机命名。

## 5. 验收判据

| 编号 | 判据 | 验证方式 |
|---|---|---|
| AC-001 | 三级路由对 200 个构造样本的裁决与金标一致 | `PreviewRouterTest` / `ParserRegistryTest` |
| AC-002 | 加密 PDF / 截断 zip / 无权限 Uri 各落对应 `DegradeReason` | `PreviewParserTest` |
| AC-003 | 超过 `maxBytes` 时直接 `Failed(TooLarge)`，不读文件 | `PreviewParserTest#oversized file fails closed` |
| AC-004 | 未知格式落 Binary 页且 SHA-256 与 `Sha256.of` 一致 | `HashAndDumpTest` / `PreviewParserTest` |
| AC-005 | 契约层零 `android.*` import | `tools/preview_gate.py --pure-jvm` |
