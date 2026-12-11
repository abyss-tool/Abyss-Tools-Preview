# N-SRCH-001 · 功能页工具搜索

> 深渊工具 Abyss Tools · 软件规格说明书（新增能力 · Spec 方案）
> 状态：**已实现 · 待真机回归** ｜ 优先级：**P2** ｜ 里程碑：**M2** ｜ 承载形态：**主壳内置（`core:common` 搜索内核 + `feature:navhub` 页面接线，零新模块零新权限）** ｜ 基线：**v0.11.72 / versionCode 146（开发仓 main 快照）** ｜ 编制日期：**2026-12-09**

| 项 | 值 |
| --- | --- |
| 规格编号 | `N-SRCH-001` |
| 所属域 | 05-新增能力（功能页 · 导航目录） |
| 当前状态 | 已实现 · 待真机回归（搜索内核 / 页面接线 / 单测已落地；真机矩阵按 §7 待排期回归） |
| 优先级 / 里程碑 | P2 / M2 |
| 组织与基线 | `github.com/abyss-tool/Abyss-Tools` main 快照 `462fd3c`；`SPEC-INDEX.md` 登记 303 份（含本规格） |
| 上游诉求 | 用户指令：「给深渊工具增加一个搜索功能，能在里边搜索功能」—— 功能目录已达 30+ 工具 / 10 分类，逐分类滚动找工具的成本随目录膨胀线性上升 |
| 关联规格 | `ARC-010`（工具目录单一数据源）、`ARC-008`（纯 JVM 边界 · 搜索内核落 `core:common` 可单测）、`FEAT-039`（GatedToolCard 门禁语义复用）、`N-UI-001` / `N-UI-002`（文案预算 / 显式取色）、`N-ENG-008` / `N-ENG-011`（Spec 与地标门禁）、`UI-001`（功能文案精简） |
| 标签 | 就地过滤 · 目录单一事实源 · 零新权限 · 纯 JVM 内核 |

---

## 0. 结论先行

- **一句话**：功能页（第二 tab）页头新增常驻搜索框，输入关键词即把「分类目录视图」切换为「扁平结果视图」，结果行复用既有 [GatedToolCard]（门禁 / 状态语义与分类视图完全同源）；清空关键词即回分类视图。
- **承载裁定**：搜索逻辑（关键词归一 + contains 匹配 + 目录序保持）收敛在 `core:common` 的 `ToolCatalog.search()`（纯 JVM 可单测，`feature:navhub` 零业务判断）；UI 只做视图切换，不引入第二数据源。
- **诚实边界**：本规格是**本地目录过滤**，不是全文检索 —— 匹配面 = 工具 id / 标题 / 插件 id / 分类 id / 分类标题；不做拼音、不做模糊音、不做搜索历史持久化（目录体量 30+，就地过滤即所得，无跨会话诉求）。

## 1. 问题定义

| # | 诉求 |
| --- | --- |
| U1 | 工具目录 30+ 条、10 个分类，逐屏滚动定位单个工具慢；输入「终端」应直达内置终端 |
| U2 | 用户记得工具的英文 id / 插件 id（如 `abyss-plugin-linux`）但记不住中文标题 |
| U3 | 搜索结果与分类视图行为一致：门禁锁定行仍显示「需 Shizuku」、点击仍走路由裁决 |

### 非目标（范围外）

1. 不做应用管理器式的 M3 SearchBar 展开视图（那是「建议区 + 历史」形态，应用搜索需要；目录搜索是就地过滤，常驻输入框更直接）；
2. 不做拼音 / 模糊匹配、不做搜索历史落盘；
3. 不做全应用内全局搜索（设置项 / 脚本内容不进本规格；将来自有 `N-EXP-004` DeepLink 生态位）。

## 2. 方案

### 2.1 搜索内核（`core:common/ToolCatalog.kt`）

```kotlin
fun search(rawQuery: String): List<ToolDef>
```

- 归一：`trim().lowercase()`（Kotlin 无 locale 重载，Unicode 不变大小写，土耳其语陷阱免疫）；
- 空白关键词 = 浏览态，返回全量目录（与分类视图同一数据源，无第二事实源）；
- 匹配面五元：`id / title / pluginId / category.id / category.title`（`listOfNotNull` 拼接后小写 contains）；
- 结果保持目录注册序 —— 目录按分类手工编排，序即语义，不按相关性重排。

### 2.2 页面接线（`feature:navhub/NavHubScreen.kt`）

- 页头常驻 `ToolSearchField`（M3 `OutlinedTextField`：单行、Search 引导图标、非空时 Close 清空钮、`MaterialTheme.shapes.large`）；placeholder / 图标色由字段按焦点态供给（`ui_contrast_lint` 托管容器）；
- 查询态 `rememberSaveable` —— 切 tab 不丢关键词；
- 非空关键词 → LazyColumn 切换为「搜索结果」节（`SectionHeader` + 计数 `StatusChip`）+ 结果行 `GatedToolCard`（复用 FEAT-039 门禁语义）+ 空态一句（`EmptyState`）；
- 清空 → 原分类视图（v0.7.6 错峰入场编排零改动）。

## 3. 验收标准（AC）

| # | 验收 | 通道 |
| --- | --- | --- |
| AC-001 | 空白关键词下页面与改造前完全一致（分类视图零回归） | 人工 + 代码审阅 |
| AC-002 | 「终端」命中内置终端 / 脚本实验室 / 任务蓝图（分类标题「终端与脚本」同为其一命中面） | 单测 `ToolSearchTest` |
| AC-003 | `APP-MANAGER` / `abyss-plugin-linux` 大小写不敏感命中 | 单测 |
| AC-004 | 结果保持目录注册序（跨分类命中不重排） | 单测（`sortedBy indexOf` 断言） |
| AC-005 | 无命中显示空态一句（「没有匹配的工具 / 换个关键词试试」），不显示假数据 | 人工 |
| AC-006 | 搜索结果行门禁语义与分类视图同源（锁定行仍显示需授权短文案，点击仍进路由裁决） | 代码审阅（同组件复用） |
| AC-007 | 切 tab 返回后关键词与结果保持 | 人工（rememberSaveable） |

## 4. 权限与安全

零新权限、零网络、零落盘 —— 纯本地内存过滤，无隐私面增量。

## 5. 测试

- 单测：`core/common/src/test/.../ToolSearchTest.kt`（11 用例：空白态 / 中文标题 / 英文 id / 插件 id / 大小写 / 首尾空白 / 分类命中 / 无命中 / 注册序 / 子集防御）；
- 门禁：`ui_text_budget`（新增文案全部短句无长标点）/ `ui_contrast_lint`（Text 全部位于托管容器）/ `ui_token_lint`（零硬编码 token）/ `spec_lint` / `landmark_check`。

## 6. 地标（N-ENG-011）

- `core/common/.../ToolCatalog.kt :: fun search(` —— 搜索内核入口；
- `feature/navhub/.../NavHubScreen.kt :: ToolSearchField(` —— 页面搜索框入口。

## 7. 遗留与后续

- 真机回归待排期（AC-005 / AC-007 人工通道）；
- 拼音首字母检索（如「zm」→「桌面美化」）列为 P3 意向，不承诺；
- 若目录膨胀到 100+（插件生态重启），再评估搜索历史 / 建议区形态。

## 8. 变更历史

| 日期 | 版本 | 说明 |
| --- | --- | --- |
| 2026-12-09 | v1 | 初版（实现 + 规格 + 地标 + 单测同 PR） |
