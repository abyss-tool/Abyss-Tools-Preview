# N-FPV-007 · 阅读壳、阅读偏好与媒体沙箱

> 深渊工具 Abyss Tools · 软件规格说明书（新增能力）  
> 状态：**已实现（v0.11.28）** ｜ 优先级：**P1** ｜ 里程碑：**M2** ｜ 承载形态：**新增能力**

| 项 | 值 |
| --- | --- |
| 规格编号 | `N-FPV-007` |
| 所属域 | 新增能力 |
| 承载形态 | 新增能力（库模块 `:core:preview`） |
| 当前状态 | 已实现（v0.11.28 · 玻璃壳 / 偏好 / HTML 五重锁 / 媒体 / SVG） |
| 优先级 / 里程碑 | P1 / M2 |
| 组织与基线 | abyss-tool 组织；v0.11.27 / versionCode 101 |
| 标签 | 预览 · UI · 偏好 · 沙箱 |

## 1. 页面骨架

自上而下五区：玻璃顶栏（返回 / 文件名 / 类型徽标 / 降级标记 / 查找 / 目录 / 偏好）
→ 内容区 → 玻璃底栏（查找 / 目录 / 偏好 / 文件大小）。查找、目录、偏好以浮层
（`ModalBottomSheet` / 顶部搜索条）呈现，系统返回先关浮层再退路由。

## 2. 阅读偏好

按「格式族」分别记忆，存储在 `abyss_preview` SharedPreferences：

| 项 | 取值 |
|---|---|
| 主题 | 跟随系统 / 亮色 / 深色 / 护眼 |
| 字号 | 5 档（13 / 15 / 16 / 18 / 21sp），作用于正文字阶 |
| 行距 | 3 档（22 / 26 / 30sp） |
| 页边距 | 3 档（8 / 16 / 28dp） |
| 代码 | 自动换行、行号开关 |
| PDF | 单页 / 连续 / 双页、护眼强度 0–100、夜间反色（与护眼互斥） |

## 3. HTML 五重锁

1. `settings.blockNetworkLoads = true`；
2. `settings.javaScriptEnabled = false`；
3. `shouldInterceptRequest` 对非 `data:` 返回空响应；
4. `shouldOverrideUrlLoading` 恒返回 true；
5. `allowFileAccess` / `allowContentAccess` / 跨源访问全关。

加载只用 `loadDataWithBaseURL(null, html, "text/html", "utf-8", null)`。

## 4. 媒体与矢量

- 媒体：系统 `MediaPlayer` 通道（`VideoView`），只接受本地 Uri，离屏释放；
- SVG：解析为几何场景后由 Compose Canvas 绘制，不用 WebView；
- 图片：`BitmapFactory` + `inSampleSize` 降采样，宽×高 > 64MP 拒绝解码。

## 5. 验收判据

| 编号 | 判据 | 验证方式 |
|---|---|---|
| AC-001 | 偏好修改后立即生效并持久化 | 代码审阅 + `ReaderPreferences` 单测 |
| AC-002 | HTML 外链请求计数为 0 | `HtmlSandbox` 五重锁代码审阅 |
| AC-003 | SVG 含 DOCTYPE 被拒 | `SvgParserTest#svg doctype is rejected` |
| AC-004 | 图片解码前做尺寸探测 | `ImageLoader` 代码审阅 |
| AC-005 | 大屏目录栏与浮层目录共用同一份 `TocEntry` | 代码审阅（`PreviewHost.TocRail`） |
| AC-006 | 分享导出的文本与 `exportText` 一致 | 代码审阅 + 手测 |
