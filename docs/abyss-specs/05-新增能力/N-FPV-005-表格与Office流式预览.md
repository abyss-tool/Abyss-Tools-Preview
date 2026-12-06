# N-FPV-005 · 表格与 Office 流式预览

> 深渊工具 Abyss Tools · 软件规格说明书（新增能力）  
> 状态：**已实现（v0.11.30）** ｜ 优先级：**P1** ｜ 里程碑：**M2** ｜ 承载形态：**新增能力**

| 项 | 值 |
| --- | --- |
| 规格编号 | `N-FPV-005` |
| 所属域 | 新增能力 |
| 承载形态 | 新增能力（库模块 `:core:preview`） |
| 当前状态 | 已实现（v0.11.30 · ZIP + XML 流式解析，零 POI 依赖） |
| 优先级 / 里程碑 | P1 / M2 |
| 组织与基线 | abyss-tool 组织；v0.11.27 / versionCode 101 |
| 标签 | 预览 · 表格 · Office · PDF |

## 1. 设计原则

只做「看一眼内容」的只读结构化预览，不做排版还原：

- xlsx = ZIP + XML：只物化可见窗口（默认 200 行 × 26 列）；
- docx = ZIP + XML：标题 / 段落 / 表格 / 图片条目；
- pptx = ZIP + XML：按幻灯片序号输出文本；
- PDF = 系统 `PdfRenderer`：页位图 + 缩放 + 护眼，不引 Pdfium `.so`。

明确不做：公式重算（显示缓存值）、样式还原、条件格式、宏执行、
SmartArt / 图表矢量渲染、Office 写回。

## 2. 功能需求

| 编号 | 需求描述（原子、可验证） |
|---|---|
| FR-001 | xlsx 解析 workbook.xml 的 sheet 清单与 rels 映射，最多 5 个工作表。 |
| FR-002 | sharedStrings 上限 50 万条，超过即停止预载并标记截断。 |
| FR-003 | 单元格类型 `s` / `inlineStr` / `b` / `str` / `e` / 数值全部映射为字符串。 |
| FR-004 | 公式单元格同时给出缓存值与公式原文。 |
| FR-005 | CSV 支持引号转义、分隔符自动探测（, ; \t \|）、BOM、窗口分页。 |
| FR-006 | docx 只遍历 body 直接子节点，表格单元格内段落不重复输出。 |
| FR-007 | PDF 加密时落 `Degraded(Encrypted)`，不做密码破解。 |
| FR-008 | PDF 页位图上限 4096px/边，超出降采样而不是 OOM。 |

## 3. 验收判据

| 编号 | 判据 | 验证方式 |
|---|---|---|
| AC-001 | 共享字符串与公式单元格解析正确 | `OfficeParserTest#xlsx sheets shared strings and formulas` |
| AC-002 | docx 标题层级 / 段落 / 表格解析正确 | `OfficeParserTest#docx headings paragraphs tables` |
| AC-003 | pptx 幻灯片顺序与文本正确 | `OfficeParserTest#pptx slides` |
| AC-004 | CSV 引号 / 分隔符 / 窗口截断正确 | `CsvParserTest` |
| AC-005 | 加密 PDF 落 Encrypted 降级 | `PreviewParserTest#encrypted pdf degrades` |
