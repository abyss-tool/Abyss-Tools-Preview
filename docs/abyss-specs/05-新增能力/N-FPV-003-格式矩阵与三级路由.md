# N-FPV-003 · 格式矩阵与三级路由

> 深渊工具 Abyss Tools · 软件规格说明书（新增能力）  
> 状态：**已实现（v0.11.30）** ｜ 优先级：**P1** ｜ 里程碑：**M2** ｜ 承载形态：**新增能力**

| 项 | 值 |
| --- | --- |
| 规格编号 | `N-FPV-003` |
| 所属域 | 新增能力 |
| 承载形态 | 新增能力（库模块 `:core:preview`） |
| 当前状态 | 已实现（v0.11.30 · 21 个解析器 / 41 条魔数 / 28 种语言） |
| 优先级 / 里程碑 | P1 / M2 |
| 组织与基线 | abyss-tool 组织；v0.11.27 / versionCode 101 |
| 标签 | 预览 · 格式 · 路由 |

## 1. 格式矩阵

| 类别 | 格式 | 解析器 key | 深度 | 依赖 |
|---|---|---|---|---|
| 文本 | txt / log / 无扩展名文本 | `text` | 前 8MB、5000 行窗口 | 无 |
| 代码 | kt / java / c / cpp / py / js / ts / go / rs / swift / dart / sql / sh 等 28 种 | `code` | 逐行分词、窗口行渲染 | 无 |
| Markdown | md / markdown | `markdown` | 块级 + 行内 + TOC | 无 |
| 结构化 | json / xml / yml / yaml | `json` / `xml` / `yaml` | 懒树、64 层 / 20 万节点 | 无 |
| 表格 | csv / tsv / xlsx | `csv` / `xlsx` | 200 行 × 26 列窗口 | 无 |
| 文档 | docx / pptx / rtf / epub | `docx` / `pptx` / `rtf` / `epub` | docx 标题段落表格；pptx 幻灯片；rtf 控制字剥离纯文本；epub 书名作者章节清单 | 无 |
| PDF | pdf | `pdf` | 页渲染 + 缩放 + 护眼 | 系统 PdfRenderer |
| 图片 | png / jpg / gif / webp / bmp / ico / heic | `image` | 缩放 + 双击复位 | 系统 BitmapFactory |
| 矢量 | svg | `svg` | Canvas 绘制 | 无 |
| 媒体 | mp3 / wav / flac / ogg / mp4 / mkv / webm / avi | `media` | 本地播放 | 系统 MediaPlayer |
| 网页 | html / htm | `html` | 沙箱 WebView | 系统 WebView |
| 容器 | zip / jar / 7z / rar / tar / gz | `archive` | 目录 + 条目二次预览 | 无 |
| 安装包 | apk | `apk` | AXML + 签名证书 | 无 |
| 字体 | ttf / otf / ttc / woff / woff2 | `font` | 元信息 + 试排 | 系统 Typeface |
| 兜底 | 其它一切 | `binary` | 魔数 + SHA-256 + hex | 无 |

## 2. 三级路由

判定顺序固定：魔数（100）→ MIME（50）→ 扩展名（20）→ 内容启发式（10）。
同优先级按 key 字典序 tie-break，保证确定性。

| 证据 | 来源 | 优先级 |
|---|---|---|
| 魔数 | `MagicTable`（41 条，前 64 字节） | 100 |
| MIME | ContentResolver / 扩展名映射 | 50 |
| 扩展名 | `ExtensionTable` | 20 |
| 文本启发式 | `TextCodec.probe`（可打印比 ≥ 0.85） | 10 |

冲突不静默：`PreviewRouter.conflicts()` 返回人类可读原因（如 `magic=ZIP ext=.xlsx`）。

## 3. 功能需求

| 编号 | 需求描述（原子、可验证） |
|---|---|
| FR-001 | 41 条魔数签名覆盖图片 / 文档 / 容器 / 可执行 / 媒体 / 字体六类。 |
| FR-002 | OOXML / ODF / APK 的 MIME 别名归一化到内部族名。 |
| FR-003 | 扩展名缺失或伪造时，以魔数为准。 |
| FR-004 | 无法识别时落 `binary`，不得抛异常到主线程。 |
| FR-005 | 解析器 key 与 `preview-renderers.json` 登记一一对应。 |
| FR-006 | tar / tar.gz 纯流式解析：512 字节头逐个读、数据块 skip、符号链接拒绝。 |
| FR-007 | RTF 目标组（fonttbl / info / pict 等）整组丢弃，控制字剥离为纯文本。 |
| FR-008 | EPUB 解析 container.xml → OPF（书名 / 作者 / spine 章节顺序）→ toc.ncx 章节名。 |

## 4. 验收判据

| 编号 | 判据 | 验证方式 |
|---|---|---|
| AC-001 | PNG / JPEG / ZIP / PDF / DEX / WEBP 魔数正反例 | `MagicTableTest` |
| AC-002 | xlsx 优先于裸 zip，apk 优先于 zip | `PreviewRouterTest` |
| AC-003 | 魔数与扩展名冲突被记录 | `PreviewRouterTest#conflict is reported` |
| AC-004 | 未知扩展名的纯文本走 `text` | `PreviewParserTest#unknown text falls back to text` |
