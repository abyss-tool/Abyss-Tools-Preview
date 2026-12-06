# N-FPV-008 · 安全限额、门禁与测试计划

> 深渊工具 Abyss Tools · 软件规格说明书（新增能力）  
> 状态：**已实现（v0.11.30）** ｜ 优先级：**P0** ｜ 里程碑：**M2** ｜ 承载形态：**新增能力**

| 项 | 值 |
| --- | --- |
| 规格编号 | `N-FPV-008` |
| 所属域 | 新增能力 |
| 承载形态 | 新增能力（库模块 `:core:preview` + 门禁） |
| 当前状态 | 已实现（v0.11.30 · 五道闸 + 8 个门禁项 + 纯 JVM 单测） |
| 优先级 / 里程碑 | P0 / M2 |
| 组织与基线 | abyss-tool 组织；v0.11.27 / versionCode 101 |
| 标签 | 预览 · 安全 · 门禁 · 测试 |

## 1. 五道闸

| 闸 | 默认值 | 失败处置 |
|---|---|---|
| 文件大小 | 64MB | `Failed(TooLarge)` |
| 解析超时 | 30s | 取消协程 → `Degraded(Timeout)` |
| 压缩包 | 10000 条目 / 512MB / 100:1 / 32 层 | `UnsafeArchive` |
| XML | 禁 DOCTYPE / ENTITY / 外部实体 | `UnsafeXml` |
| 树 | 64 层 / 20 万节点 | `TooLarge` |

## 2. 门禁接入

`tools/local_gate.sh --jvm` 新增第 9 步 `preview_gate.py`，与 CI `preview` job
同源（AGENTS.md 纪律：门禁注册表唯一事实源）。

| 检查项 | 判据 |
|---|---|
| `--offline-audit` | 无网络权限、无网络依赖、无 `loadUrl` / `HttpURLConnection` |
| `--pure-jvm` | contract / route / parser 三包零 `android.*` import |
| `--registry` | `preview-renderers.json` 与代码 key 一一对应、priority 为整数 |
| `--strings` | 用户可见文案全部进 `strings.xml`（Kotlin 字面量无 CJK） |
| `--self-test` | 坏输入夹具必须被拒（防门禁空跑） |

## 3. 纯 JVM 单测清单

`MagicTableTest` / `MimeNormalizerTest` / `ExtensionTableTest` / `PreviewRouterTest` /
`ParserRegistryTest` / `TextCodecTest` / `CsvParserTest` / `JsonParserTest` /
`XmlParserTest` / `YamlParserTest` / `MarkdownParserTest` / `CodeLexerTest` /
`PreviewParserTest` / `ArchiveLimitsTest` / `OfficeParserTest` / `HashAndDumpTest` /
`SvgParserTest`。

全部无 Robolectric、无设备、无网络。

## 4. 验收判据

| 编号 | 判据 | 验证方式 |
|---|---|---|
| AC-001 | `./gradlew :core:preview:testDebugUnitTest` 全绿 | CI `preview` job |
| AC-002 | XXE 样本被拒且不泄露 `/etc/passwd` | `XmlParserTest#doctype is rejected` |
| AC-003 | zip bomb / 穿越 / 超量被拒 | `ArchiveLimitsTest` |
| AC-004 | 门禁自测能拒绝坏输入 | `python3 tools/preview_gate.py --self-test` |
| AC-005 | 契约层零 Android 依赖 | `preview_gate.py --pure-jvm` |
