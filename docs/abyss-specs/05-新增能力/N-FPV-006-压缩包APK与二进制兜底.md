# N-FPV-006 · 压缩包、APK 与二进制兜底

> 深渊工具 Abyss Tools · 软件规格说明书（新增能力）  
> 状态：**已实现（v0.11.30）** ｜ 优先级：**P1** ｜ 里程碑：**M2** ｜ 承载形态：**新增能力**

| 项 | 值 |
| --- | --- |
| 规格编号 | `N-FPV-006` |
| 所属域 | 新增能力 |
| 承载形态 | 新增能力（库模块 `:core:preview`） |
| 当前状态 | 已实现（v0.11.30 · 目录 / 二次预览 / AXML / 签名摘要 / hex 兜底） |
| 优先级 / 里程碑 | P1 / M2 |
| 组织与基线 | abyss-tool 组织；v0.11.27 / versionCode 101 |
| 标签 | 预览 · 压缩包 · APK · 二进制 |

## 1. 压缩包

- `ArchiveInspector` 只列目录，不解压；条目名做路径穿越 / 绝对路径 / 层级校验。
- 点击条目由宿主解到私有临时文件（单条目 ≤ 32MB），复用同一套解析器嵌套预览。
- tar / tar.gz：`TarInspector` 纯流式巡检（512 字节头逐个读、数据块 skip），
  支持 ustar / GNU 长名 / pax 跳过；防线上限与 zip 同源。
- `7z` / `rar` 只做魔数识别 + 元信息 + 外部打开（无纯 Kotlin 实现，不引入 `.so`）。

## 2. APK

只读三样东西：二进制 AndroidManifest.xml（AXML）、META-INF 签名块、条目目录。

| 字段 | 来源 |
|---|---|
| package / versionName / versionCode | manifest 属性 |
| minSdk / targetSdk | `<uses-sdk>` |
| label / icon | `<application>`（label 取字面值，`@string` 引用回退包名） |
| permissions | `<uses-permission>` |
| certs | `META-INF/*.RSA` / `*.DSA` / `*.EC`，`CertificateFactory` 解析 |

预览只呈现事实，不校验信任链、不下「可信」结论。

## 2.5 EPUB

EPUB = ZIP + container.xml → OPF。只读三样：书名 / 作者（dc:title / dc:creator）、
spine 章节顺序（manifest id ↔ href）、toc.ncx 章节名。章节正文（xhtml）由
压缩包嵌套预览按需打开（复用 HTML 沙箱），本模块不整包解压。

## 3. 二进制兜底

Binary 页内容：文件名 / 大小 / 魔数 / MIME 推测 / SHA-256（流式）/ 前 4KB hex dump
（16 字节一行 + ASCII 侧栏）/「用其他应用打开」。

## 4. 功能需求

| 编号 | 需求描述（原子、可验证） |
|---|---|
| FR-001 | 条目名（zip 与 tar）含 `..` / 绝对路径 / 反斜杠 / 超 32 层即拒绝。 |
| FR-002 | tar 条目含符号链接（typeflag '2'）直接拒绝。 |
| FR-003 | 解压比 > 100:1、条目 > 10000、总量 > 512MB 即拒绝。 |
| FR-004 | 嵌套预览深度上限 3 层，总预算共享。 |
| FR-005 | AXML 解析失败时落 `Corrupt`，不崩溃。 |
| FR-006 | hex 只渲染一页（256 行），不整读文件。 |
| FR-007 | SHA-256 分块计算，可取消。 |
| FR-008 | tar 数据块流式跳过，绝不物化解压内容。 |

## 5. 验收判据

| 编号 | 判据 | 验证方式 |
|---|---|---|
| AC-001 | 路径穿越 / 绝对路径 / 深层条目被拒 | `ArchiveLimitsTest` |
| AC-002 | zip bomb 解压比触发拒绝 | `ArchiveLimitsTest#bomb ratio trips` |
| AC-003 | 条目数超限触发拒绝 | `ArchiveLimitsTest#entry count limit trips` |
| AC-004 | tar / tar.gz 条目、目录标记、符号链接拒绝 | `TarInspectorTest` |
| AC-005 | SHA-256 与标准向量一致 | `HashAndDumpTest#sha256 known vector` |
| AC-006 | hex 行 16 字节、偏移递增 | `HashAndDumpTest#hex rows are 16 bytes per line` |
