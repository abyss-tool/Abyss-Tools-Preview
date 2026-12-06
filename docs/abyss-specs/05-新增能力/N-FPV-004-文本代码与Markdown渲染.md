# N-FPV-004 · 文本、代码与 Markdown 渲染

> 深渊工具 Abyss Tools · 软件规格说明书（新增能力）  
> 状态：**已实现（v0.11.30）** ｜ 优先级：**P1** ｜ 里程碑：**M2** ｜ 承载形态：**新增能力**

| 项 | 值 |
| --- | --- |
| 规格编号 | `N-FPV-004` |
| 所属域 | 新增能力 |
| 承载形态 | 新增能力（库模块 `:core:preview`） |
| 当前状态 | 已实现（v0.11.30 · 自研零依赖解析器，无 WebView / 无 assets grammar） |
| 优先级 / 里程碑 | P1 / M2 |
| 组织与基线 | abyss-tool 组织；v0.11.27 / versionCode 101 |
| 标签 | 预览 · 文本 · 代码 · Markdown |

## 1. 选型决策

规格书推荐 Markwon + Prism4j。实现期改为**自研零依赖解析器**，理由：

1. 两者都是可选升级路径，但会引入额外依赖与版本对齐成本；
2. 自研解析器满足同等约束（无 WebView、无网络、grammar 进 dex）；
3. 自研可以精确控制深度 / 节点 / 行数硬闸，避免第三方库整树物化导致 OOM；
4. 单测可直接覆盖边界（转义、围栏、表格、锚点）。

## 2. 功能需求

| 编号 | 需求描述（原子、可验证） |
|---|---|
| FR-001 | 编码探测顺序：BOM → 严格 UTF-8 → GB18030 → ISO-8859-1，只读前 64KB。 |
| FR-002 | 文本窗口：最多 5000 行 / 8MB，超出标记 `truncated` 并提示。 |
| FR-003 | 代码分词：关键字 / 类型 / 字符串 / 数字 / 注释 / 函数六类 token，逐行懒计算。 |
| FR-004 | 语言识别：扩展名 → 28 种语言关键字表；未覆盖语言走通用三色兜底。 |
| FR-005 | Markdown 支持 ATX / Setext 标题、围栏代码、有序/无序/任务列表、引用、分隔线、GFM 表格、链接、图片、行内代码、粗斜删。 |
| FR-006 | Markdown 生成 `TocEntry` 列表，标题可跳转。 |
| FR-007 | HTML 标签一律剥离，不渲染原始 HTML。 |
| FR-008 | 超过 2MB 的 Markdown / 代码降级为纯文本窗口（不整读）。 |

## 3. 渲染规格

| 场景 | 实现 |
|---|---|
| 行号 | 等宽、可关闭、选中态 tertiaryContainer |
| 自动换行 | 关闭时单行横向滚动，开启时软换行 |
| 代码主题 | 由 `colorScheme` 派生（primary / tertiary / secondary / error），换壁纸自动协调 |
| 查找 | 行级高亮 + 自动滚动到首个命中 |

## 4. 验收判据

| 编号 | 判据 | 验证方式 |
|---|---|---|
| AC-001 | BOM / UTF-16 / GB18030 探测正确 | `TextCodecTest` |
| AC-002 | Kotlin 关键字、字符串、注释分类正确 | `CodeLexerTest` |
| AC-003 | Markdown 标题 / 代码块 / 表格 / 任务列表解析正确 | `MarkdownParserTest` |
| AC-004 | 未知语言不崩溃且产出 token | `CodeLexerTest#unknown language falls back` |
| AC-005 | JSON 深度 80 层在 10 层闸门处被拒 | `JsonParserTest#depth limit trips` |
