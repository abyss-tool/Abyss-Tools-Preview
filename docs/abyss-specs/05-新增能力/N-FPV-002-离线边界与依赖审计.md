# N-FPV-002 · 离线边界与依赖审计

> 深渊工具 Abyss Tools · 软件规格说明书（新增能力）  
> 状态：**已实现（v0.11.30）** ｜ 优先级：**P0** ｜ 里程碑：**M2** ｜ 承载形态：**新增能力**

| 项 | 值 |
| --- | --- |
| 规格编号 | `N-FPV-002` |
| 所属域 | 新增能力 |
| 承载形态 | 新增能力（库模块 `:core:preview`） |
| 当前状态 | 已实现（v0.11.30 · 零网络权限 / 零网络依赖 / 门禁三连） |
| 优先级 / 里程碑 | P0 / M2 |
| 组织与基线 | abyss-tool 组织；v0.11.27 / versionCode 101 |
| 标签 | 预览 · 离线 · 供应链 |

## 1. 离线不是「默认不联网」，而是「物理上不存在联网代码路径」

四条可验判据：

1. **权限层**：`core/preview/src/main/AndroidManifest.xml` 为空清单，
   不申请 `INTERNET` / `ACCESS_NETWORK_STATE` / 存储权限。
2. **依赖层**：模块依赖图只有 Compose / coroutines / designsystem，
   无 OkHttp / Retrofit / Coil 网络层 / 任何远程字体或 grammar 下载器。
3. **内容层**：HTML 走唯一 WebView 路径，`blockNetworkLoads = true` +
   `shouldInterceptRequest` 全拦截 + `loadDataWithBaseURL(null, …)`。
4. **审计层**：`tools/preview_gate.py` 扫描源码与依赖，命中网络 API 即 CI 红。

## 2. 功能需求

| 编号 | 需求描述（原子、可验证） |
|---|---|
| FR-001 | 模块清单不得声明任何网络权限。 |
| FR-002 | 依赖中不得出现 `okhttp` / `retrofit` / `jsoup` / `coil` / `picasso` 等联网或远程图片库。 |
| FR-003 | 源码中不得出现 `HttpURLConnection` / `java.net.URL` / `WebView.loadUrl(` 调用。 |
| FR-004 | HTML 渲染必须同时满足五重锁（见 N-FPV-007）。 |
| FR-005 | 所有第三方依赖必须进 `THIRD-PARTY-NOTICES`（当前为 0 个新增依赖）。 |

## 3. 审计实现

`tools/preview_gate.py` 三段检查：

| 检查 | 判据 | 失败处置 |
|---|---|---|
| `--offline-audit` | 源码与 build 脚本命中禁用 API / 依赖坐标 | exit 1 |
| `--pure-jvm` | `contract` / `route` / `parser` 三包 import `android.*` | exit 1 |
| `--registry` | `preview-renderers.json` 与代码 key 一一对应、priority 为整数 | exit 1 |

## 4. 验收判据

| 编号 | 判据 | 验证方式 |
|---|---|---|
| AC-001 | `AndroidManifest.xml` 不含 `INTERNET` | `preview_gate.py --offline-audit` |
| AC-002 | `./gradlew :core:preview:assembleDebug` 无网络依赖解析失败 | CI `preview` job |
| AC-003 | HTML 页含外链图片 / 脚本 / 链接时网络请求计数为 0 | 代码审阅 + `HtmlSandbox` 五重锁 |
| AC-004 | 契约 / 路由 / 解析三包零 `android.*` import | `preview_gate.py --pure-jvm` |
