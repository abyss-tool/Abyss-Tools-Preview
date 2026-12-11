# N-UI-004 · 分页过渡壳（BottomNavigationView + ViewPager2 联动）

> 深渊工具 Abyss Tools · 软件规格说明书（架构过渡方案 · Spec 设计稿）  
> 状态：**已实现 · 灰度关闭（P1~P4 落库，PAGING_BRIDGE_V1 默认 false）· 待真机回归** ｜ 优先级：**P1** ｜ 里程碑：**M2→M3** ｜ 承载形态：**主壳内置（`:app` / `:core:common` / `:core:designsystem`，零新增 Gradle 模块）** ｜ 基线：**v0.11.83 / versionCode 157（开发仓 `main` 快照，2026-12-09 pushed）** ｜ 编制日期：**2026-12-10**

| 项 | 值 |
| --- | --- |
| 规格编号 | `N-UI-004` |
| 所属域 | 03-功能模块（导航壳 · 架构过渡） |
| 当前状态 | 已实现 · 灰度关闭（P1 骨架 #211/#213 + 本 PR P2~P4 桥接层；flag 默认 false，旧壳逐字保留；P5 真机灰度待排期） |
| 优先级 / 里程碑 | P1 / M2→M3 |
| 组织与基线 | `github.com/abyss-tool` 组织 21 个公开仓库全量克隆研究；主仓 `Abyss-Tools/main` 1087 blobs；`AppInfo.VERSION_NAME = 0.11.83` / `VERSION_CODE = 157` |
| 关联规格 | `ARC-004`（导航与返回栈）、`ADR-005`（自维护返回栈替代 navigation-compose）、`ADR-010`（v0.8.0 大内置化）、`ARC-005`（玻璃三层能力）、`ARC-006`（M3 / motionScheme）、`ARC-012`（Mono 零动效）、`ARC-013`（静态预模糊例外）、`FEAT-033`（液滴双样式）、`FEAT-034`（四 tab）、`N-UI-002`（M3 动效 token）、`N-UI-003`（首页与底栏交互改造，含 0.4 P0 裁决）、`N-CMP-003`（16KB 与 edge-to-edge）、`N-ENG-007`（大屏适配）、`N-EXP-004`（DeepLink）、`QA-007`（性能基线）、`QA-008`（追溯矩阵）、`CORE-002`（AppInfo 单一事实源）、`DC-020`（本套件新增动效 token 契约）、`ADR-018`（本套件新增决策记录） |
| 标签 | 过渡壳 · BottomNavigationView · ViewPager2 · Flat Paging · Elastic Overscroll · 双向联动 · 可回滚 · 终态回归 |

---

## 0. 结论先行

交付一套**可开关、可回滚、可退出**的「分页过渡壳」：在 `MainActivity` 内以 `PAGING_BRIDGE_V1` 灰度开关并列两套主壳，开关关闭时逐字走现有 Compose 自绘壳；开关开启时由 `BottomNavigationView`（BNV）+ `ViewPager2`（VP2）接管四 tab，页面内容仍由既有 feature 模块的 Composable 提供，**26 个 feature 模块零改动**。动效采用 **Flat Paging**（纯水平平移、无景深/无缩放/无 alpha 渐变）+ **顶部 Elastic Overscroll**（垂直顶部阻尼拉伸与弹簧回弹，横向首尾页边界弹性作为次级解读一并定义）。

**三条最重要的边界**

1. **过渡 ≠ 终态**：BNV/VP2 是 View 体系，与本仓「全 Compose + 自维护返回栈 + 液态玻璃底栏」的基线存在结构性张力；本方案把 View 层限定为**桥接适配层**，终态裁决为回归全 Compose（见 `ADR-018`），桥接层带退出判据与删除清单。
2. **业务零感知**：feature 模块、插件契约（`HOST_API_VERSION = 1`）、`AppInfo.kt`、发布仓三件套、`plugins.json` 一律不动；新增能力只落在 `:app` 与 `:core:common` 的纯 JVM token 层。
3. **动效不双写**：所有动效数值收敛到 `DC-020` 的 `PagingMotionTokens`（纯 JVM 单一事实源），View 层与 Compose 层共用；禁止在业务页自写 `tween(` / `spring(` / 硬编码毫秒（`ui_token_lint` T3a 红线）。

**六条冲突的裁决摘要**（详见 §3）

| # | 冲突 | 裁决 |
| --- | --- | --- |
| D1 | BNV 需要 MaterialComponents 主题，基线是平台主题 | 用 `ContextThemeWrapper` 局部注入，不动 `Theme.Abyss` 与冷启动窗口背景 |
| D2 | Flat Paging 与 `N-UI-003` R04「小幅过渡、无大幅滑屏」相反 | 两套壳由 flag 隔离，互不覆盖；旧壳逐字保留 |
| D3 | 四个 `ComposeView` 打断玻璃采样源与 `SaveableStateHolder` | 全局背景 composition 单点采样 + `BackdropBridge` 注入；tab 子栈独立命名空间，禁止同键并存 |
| D4 | 液滴/拖拽底栏与标准 BNV 不可共存 | 过渡态下线液滴与拖拽，启用 BNV 原生 active indicator；终态恢复 |
| D5 | 顶部弹性与 M3 `PullToRefreshBox` 抢 overscroll | `ElasticRefreshGate` 按页面契约裁决：0–48dp 弹性，超阈值且 `refreshable=true` 才交回刷新，否则纯回弹 |
| D6 | 新增 3 个 View 系依赖与「框架期不引新依赖」纪律 | 走「接口隔离优先」评估，版本统一入 `libs.versions.toml`，整组联动 CI 验证，不单独升降工具链 |

---

## 1. 范围、非目标与需求

### 1.1 范围内

- `MainActivity` 双壳派发、`PAGING_BRIDGE_V1` 灰度开关与一键回滚；
- `BottomNavigationView ↔ ViewPager2` 双向联动、防循环、状态保存恢复、返回键与深链；
- 四 tab 各自子栈（`AbyssBackStack` 实例）与 `stateKey()` 命名空间；
- Flat Paging 页面变换器、落点规则、降级矩阵；
- 顶部 Elastic Overscroll 的阻尼/回弹公式、View↔Compose 嵌套滚动互操作、手势仲裁；
- 过渡态玻璃降级档、Mono / 减少动效 / 安全模式 / 低内存降级；
- 依赖与主题接线、门禁同步、迁移 WBS、灰度与退出判据、验收清单。

### 1.2 非目标（硬边界）

- 不改 `core:common` 以外的纯 JVM 模块业务语义；不引 Hilt/KSP/kapt；不动 `ServiceRegistry` 装配；
- 不改 26 个 `:feature:*` 模块的 Composable 签名与业务逻辑；
- 不改 `Screen` sealed interface、`AbyssBackStack.serialize()/restore()` 的既有 token 语义；
- 不改 `AppInfo.kt`、`build.gradle.kts` 版本推导、`Abyss-Tools-Release`（`version.json` / `patches.json` / `changelog.json`）、`Abyss-Plugins`（`plugins.json`）、任何插件仓；
- 不动 Mono 档零动效裁决（`ARC-012`）、不动 `RenderSafeMode` 跨会话断路器（`CORE-006`）；
- 不在过渡态新增全局 AppBar、不重做信息架构、不改 `ToolCatalog` 分类数据；
- 中/宽屏（≥600dp）不启用 VP2 分页壳，沿用既有 `NavigationSuiteScaffold`（`N-UI-003` §1.2 同口径）；
- 本文件是**设计稿**，不代表实现已落库；`SPEC-INDEX.md` / `landmarks.txt` / `QA-008` 的同步登记列为实施 PR 的 DoD，不在设计稿阶段改动基线文件。

### 1.3 术语

| 术语 | 定义 |
| --- | --- |
| 过渡壳 | flag 开启时的 View 宿主 + BNV + VP2 + 每 tab `ComposeView` 的组合，带明确退出判据的中间态 |
| 旧壳 / 基线壳 | 现有 `AbyssRoot`（`AnimatedContent` + `AbyssGlassBottomBar` + 自维护返回栈） |
| 终态 | 过渡窗口结束后保留的目标架构，本方案裁定为回归全 Compose（见 `ADR-018`） |
| Flat Paging | 分页切换时所有页面处同一 z 层、仅作水平平移；无缩放、无 alpha 渐变、无景深、无旋转、无视差 |
| Elastic Overscroll | 滚动到顶部边界后继续拖拽产生的**阻尼位移 + 弹簧回弹**；本规格主指垂直顶部，次级指横向首尾页边界 |
| tab 子栈 | 每个顶层 tab 独立持有一个 `AbyssBackStack`，详情页只在本 tab 内 push/pop |
| 桥接层 | `:app` 内新增的 View 侧类（Adapter / Fragment / Layout / Controller），业务模块不依赖 |
| composition 拓扑 | 1 个全局背景 `ComposeView` + N 个 tab `ComposeView`（受 `offscreenPageLimit` 约束） |

### 1.4 功能需求（FR）

| 编号 | 需求描述（原子、可验证） |
| --- | --- |
| FR-001 | `PAGING_BRIDGE_V1` 默认关闭；关闭时 `MainActivity` 走旧壳，行为与 v0.11.83 逐字一致（含首启引导门 / 权限编排 / 安全模式）。 |
| FR-002 | 开启后仅窄屏（<600dp）且非详情页时启用过渡壳；宽屏 / 详情页自动回落旧壳分支，不出现双套导航并存。 |
| FR-003 | BNV 四 item 顺序与 `FEAT-034` 一致：`仪表盘 / 功能 / 插件 / 设置`，索引精确映射 0/1/2/3；非法索引 fail-closed 直接 return。 |
| FR-004 | BNV 点选 → VP2 `setCurrentItem`；VP2 页面选中/滚动 → BNV `selectedItemId` 与指示器；双向同步带 `syncing` 卫语句，禁止回调递归。 |
| FR-005 | 每个 tab 持有独立 `AbyssBackStack`，`stateKey()` 加 `tab:{index}:` 前缀；任意时刻同一 holder 内不得出现两个相同 key（对齐 `N-UI-003` 0.4 三重 runtime 契约裁决）。 |
| FR-006 | 返回键先出当前 tab 子栈，子栈见底后回 tab 0，再按系统默认语义退出；详情页不响应横滑（`isUserInputEnabled = false`）。 |
| FR-007 | 旋转 / 深浅色切换 / 进程重建后恢复 `currentTabIndex` 与四个子栈 token 列表；未知 token 整条丢弃（fail-closed），不猜测、不静默降级。 |
| FR-008 | 页面切换仅水平平移：`FlatPageTransformer` 显式锁定 `alpha = 1f` / `scaleX = scaleY = 1f` / `translationZ = 0f` / 无视差；禁止叠加第二个 transformer。 |
| FR-009 | `offscreenPageLimit = 1`；点按切页 smoothScroll 目标时长取 `DC-020.FLAT_SCROLL_DURATION_MS`，减少动效 / Mono 档走 `setCurrentItem(i, false)` 直切。 |
| FR-010 | 过渡态下线 `AbyssGlassBottomBar` 液滴、拖拽连续索引与 draw-phase 缩淡反馈；BNV 固定 `labelVisibilityMode = LABELED`、关闭选中位移动画、启用原生 active indicator。 |
| FR-011 | 顶部垂直弹性只在内容处于顶部且 `dy > 0` 时生效；位移按 `DC-020` 阻尼函数渐近上限，松手按弹簧参数回 0，底部边界不产生弹性。 |
| FR-012 | 弹性与 `PullToRefreshBox` 互斥由 `ElasticRefreshGate` 按 `PagerTabContract.refreshable` 裁决；未声明刷新的页面下拉只回弹，绝不触发网络请求。 |
| FR-013 | 横向首尾页边界弹性由自定义 `EdgeEffectFactory` 提供；`SDK_INT >= 31` 走 stretch 语义，26–30 走 `onPull` + translation 兜底，不得反射私有 API。 |
| FR-014 | 手势方向锁：`|dx| > |dy| * TOUCH_SLOP_RATIO` 才由 VP2 接管；声明 `claimsHorizontalGesture = true` 的页面（终端 VT / 代码编辑器 / 大输出）可 `requestDisallowInterceptTouchEvent`。 |
| FR-015 | RTL 下 tab 顺序、平移方向与 `PagerTabContract` 索引保持一致；`ViewPager2.layoutDirection` 随 locale。 |
| FR-016 | 全局背景/采样源只由一个 composition 产出，经 `BackdropBridge` 注入各 tab；过渡态玻璃按 `GlassProfile.PAGING_BRIDGE` 降级（静态 tint、无实时 lens/blur），不得出现每页一份 RenderEffect。 |
| FR-017 | BNV 经 `ContextThemeWrapper(Theme.Abyss.Paging)` inflate；`Theme.Abyss`（`android:Theme.Material.NoActionBar`）与冷启动 `windowBackground` 零改动。 |
| FR-018 | edge-to-edge：BNV 消费 `navigationBars()` + IME inset，页面内容 bottom padding = 栏高 + inset；`windowSoftInputMode = adjustResize` 保持不变。 |
| FR-019 | 新增依赖仅 `androidx.viewpager2` / `com.google.android.material` / `androidx.fragment-ktx` 三个坐标，版本统一登记 `libs.versions.toml`；弹簧回弹默认用 `ValueAnimator` + 闭式解，不引第 4 个依赖。 |
| FR-020 | 所有动效数值只从 `core:common` 的 `PagingMotionTokens` 读取；`DC-020` 契约字段、范围与单测覆盖一一对应。 |
| FR-021 | 系统「移除动画」/ `rememberReducedMotion()` / Mono 档 / `RenderSafeMode` 降级 / `ActivityManager.isLowRamDevice` 命中任一即关闭全部新增动效与弹性。 |
| FR-022 | TalkBack 播报「第 n 页，共 4 页 · {tab 名}」，可聚焦元素 ≥ 48dp；`ViewPager2` 设 `AccessibilityDelegate` 页面语义，BNV 保留 item 语义。 |
| FR-023 | 插件与 feature 页面只通过 `PagerTabContract.content()` 提供 Composable，不持有 / 不引用 BNV、VP2、Fragment 或桥接层类型。 |
| FR-024 | `ADR-018` 定义的退出判据满足后，删除桥接层与三个依赖的 PR 可在不改变任何 feature 模块调用点的前提下完成，且旧壳/终态共用同一套 `PagingMotionTokens`。 |

> 纪律：每条 FR 必须至少被一条 AC 或一个自动化用例覆盖；完整覆盖关系由 `QA-008 需求追溯矩阵` 与 `spec_lint.py` 登记校验。需求变更需同步更新本文件、对应的测试夹具与 `DC-020` 契约。

---

## 2. 现状锚点（克隆研究实测）

### 2.1 组织与仓库矩阵

| 事实 | 实测值 |
| --- | --- |
| 组织 | `github.com/abyss-tool`（页面标题 `Abyssal-Tool`），公开仓库 **21** 个 |
| 主仓 | `Abyss-Tools`，Kotlin，1087 个 blob，`main` 分支，`pushed_at = 2026-12-09T18:01:33Z` |
| 版本 | `AppInfo.VERSION_NAME = "0.11.83"` / `VERSION_CODE = 157` / `CHANNEL = stable` |
| 仓库族 | 发布仓 `Abyss-Tools-Release`、插件中心 `Abyss-Plugins`、预览模块 `Abyss-Tools-Preview`、3 个引擎级插件仓（app-builder / virus-guard / virtual-machine）、Linux 底座仓 `abyss-plugin-linux`、13 个归档轻量插件仓 |
| 组织成员 | 无公开成员；联系邮箱 `mjh4117222@gmail.com`（组织页展示） |

### 2.2 主壳实测（关键事实，均为源码逐行核对）

| 路径 | 实测事实 |
| --- | --- |
| `app/.../MainActivity.kt` | `ComponentActivity` + `enableEdgeToEdge()` + `setContent { AbyssTheme { … AbyssRoot(...) } }`；承载首启引导门、`FLAG_SECURE`、`RenderSafeMode` 冷启动断路器、`ShizukuStatus` / `PrivilegeSnapshot` 注入；**无 Fragment / 无 setContentView / 无 View 体系依赖** |
| `app/.../ui/AbyssRoot.kt` | `sealed interface Screen`（Dashboard / NavHub / Settings / PluginHub / PluginDetail / MpkgScan / Tool / SettingsSection / AppManagerDetail）；`AbyssBackStack` 用 `rememberSaveable + listSaver`，token 含 `tool!:` / `settings:` / `appmgr:` 前缀，`restore()` 未知 token fail-closed 丢弃 |
| 同上 | `selectTab(index)` 显式覆盖 0/1/2/3，非法索引直接 return；`showBottomBar = stack.size == 1`；`tabIndex` 详情页返回 `-1` |
| 同上 | `AnimatedContent` 转场：`NavAction.TAB` = `fadeIn + scaleIn(0.985→1) + slideInVertically(6dp)`，注释明确「**小幅让位，不做大幅滑屏**」；`PUSH/POP` 位移植 `it/8`、`it/12`；`reducedMotion` 命中 `EnterTransition.None` |
| 同上 | `SaveableStateHolder` 经 `Screen.stateKey()` 单一调用点；`N-UI-003` 0.4 裁决记录三重 runtime 契约（同键并存卫语句 / 组合期读 vs 应用期写 / autoKey 跨调用点），**双页预览已删除** |
| 同上 | `bottomItems` 四项；窄屏用 `AbyssGlassBottomBar`（`NavDragState` 上抛、draw-phase 缩淡跟随、去动量、停哪落哪）；≥600dp 用 `NavigationSuiteScaffold`，三处容器显式 `Color.Transparent` 保背景平面 |
| `core/designsystem/.../glass/AbyssGlassBottomBar.kt` | 自绘悬浮胶囊玻璃栏 + 液滴选中指示器；`NavGlyphSource`（LENS / SINGLE_FRONT）单一图标源；`AbyssIndicatorStyle.FROSTED / CLEAR` 双样式；`AbyssBottomBarHeight` / `BarBodyHeight = 72.dp` / `DropletHeight = 56.dp` |
| `app/src/main/res/values/themes.xml` | `Theme.Abyss` 父主题为 **`android:Theme.Material.NoActionBar`**（平台主题，非 MaterialComponents）；`windowBackground = @color/abyss_background` 防冷启动白闪 |

### 2.3 工程矩阵与门禁

| 项 | 实测值 |
| --- | --- |
| 工具链（`AGENTS.md`「勿单独升降」） | Kotlin 2.3.21 / AGP 9.1.1 / Gradle 9.3.1 / Compose BOM 2026.12.00 / JDK 17 / compileSdk 37 / minSdk 26 / **targetSdk 28**（终端引擎 SELinux 红线） |
| 依赖现状 | `libs.versions.toml` 无 `material` / `viewpager2` / `fragment` / `appcompat`；`settings.gradle.kts` 的 `google()` 仅放行 `androidx.*` / `com.android.*` / `com.google.*`（`com.google.android.material` 在放行范围内） |
| 依赖数 | `:app` 直接依赖 7 个 core/plugin-sdk + 26 个 `:feature:*` 模块（全仓共 35 个 Gradle 模块，含 `:app` / `:vendor:backdrop`） |
| 动效纪律 | `ARC-006` FR-006/007：一律 `MaterialTheme.motionScheme` 六 spec；`rememberReducedMotion()` 直切；`tools/ui_token_lint.py` 拦自写 `tween(` / `spring(` 与硬编码 token |
| 单色纪律 | `ARC-012` D-7/§6.5：Mono 档实底栏、无 blur / lens / 液滴、「不引入新动效」 |
| 门禁脚本 | `local_gate.sh --jvm`、`spec_lint.py`、`landmark_check.py` + `landmarks.txt`、`ui_token_lint.py`、`ui_text_budget.py`、`ui_state_matrix.py`、`ui_contrast_lint.py`、`pr_guard.py`、`validate_appinfo.py`、`dcl_guard.py` 等 |
| 兼容基线 | `N-CMP-003` 16KB + edge-to-edge；主仓无 `.so`，`useLegacyPackaging = false` |
| 性能基线 | `QA-007` 当前为「规划中 · 待实现」，本规格需补充分页专用指标（见 §13 性能 AC，数值为**待真机校准的建议阈值**，非实测） |

### 2.4 与用户诉求的直接张力

用户要求的 `BottomNavigationView + ViewPager2` 属于 **Material Components / View 体系**；本仓是 **纯 Compose + ComponentActivity + 自绘玻璃底栏 + 自维护返回栈**。因此本方案不是「把两个控件接上」即可，而是一份**带桥接层、带降级裁决、带退出判据的过渡架构规格**。所有冲突在 §3 显式裁决，不隐藏、不静默降级。

---

## 3. 冲突裁决（D1–D8）

| # | 冲突 | 裁决 | 备选（不采用） | 验证点 |
| --- | --- | --- | --- | --- |
| D1 | `BottomNavigationView` inflate 要求主题继承 `Theme.MaterialComponents` / `Theme.Material3`，基线是平台 `android:Theme.Material.NoActionBar` | 新增 `Theme.Abyss.Paging`（`Theme.Material3.DayNight.NoActionBar` 后代），**仅**用于 `ContextThemeWrapper` 包裹 BNV/VP2 的 inflate 上下文；`Theme.Abyss`、冷启动 `windowBackground`、Activity 主题零改动 | 全局换 Activity 主题：会让冷启动窗口背景、透明 Activity、图标伪装 alias 的视觉基线全量变化 | AC-001 / AC-021 |
| D2 | Flat Paging 整页水平平移 ↔ `N-UI-003` R04「小幅快速过渡、无大幅滑屏」 | 两套壳由 `PAGING_BRIDGE_V1` **编译期/运行期双隔离**：flag 关 = 旧壳逐字保留；flag 开 = 过渡壳行为（明确登记为过渡态行为变更，需产品确认） | 直接改 `AnimatedContent` 的 TAB spec：会破坏已实现的 v0.11.83 基线且无法一键回滚 | AC-002 / AC-011 |
| D3 | VP2 每页一个 `ComposeView` → `LayerBackdrop` 采样源、`SaveableStateHolder` 作用域被切成多份 | ① 全局背景/采样源由**一个** `AbyssBackdropHost` composition 产出，经 `BackdropBridge`（单例状态）注入各 tab 的 `LocalBackdropSourcePolicy`；② 每 tab 独立 holder，`stateKey()` 加 `tab:{i}:` 前缀，禁止跨页同键并存；③ 过渡态不做任何双页同键预览（沿用 `N-UI-003` 0.4 裁决） | 跨 composition 共享同一个 `SaveableStateHolder` 实例：autoKey 由组合位置复合键哈希生成，跨调用点不匹配，已由 Robolectric 三轮实证失败 | AC-013 / AC-014 / AC-022 |
| D4 | `AbyssGlassBottomBar` 液滴/拖拽/透镜与标准 BNV 二者只能有一个可见交互源 | 过渡态下线液滴、拖拽连续索引与 draw-phase 缩淡；BNV 固定 label、关闭选中位移动画、启用原生 active indicator；`GlassProfile.PAGING_BRIDGE` 玻璃降级（静态 tint、无实时 lens/blur）。终态回归 Compose 时恢复全部玻璃资产 | 在 BNV 之上再叠一层 Compose 玻璃栏：双份点击/双份无障碍语义、事件竞争，禁止 | AC-012 / AC-016 |
| D5 | 顶部弹性 ↔ M3 `PullToRefreshBox`（`ARC-006` 已落地）争抢 overscroll | `ElasticRefreshGate`：0–`ELASTIC_REFRESH_HANDOFF_DP` 为弹性形变；超过阈值且 `PagerTabContract.refreshable = true` 才交回刷新；否则纯回弹、**零网络请求**（fail-closed） | 所有页面统一弹性吃掉下拉：插件中心索引 / 更新检查将失去刷新入口 | AC-033 / AC-034 |
| D6 | 新增 3 个 View 系依赖 ↔ `AGENTS.md`「框架期不引新依赖、新依赖先问能否接口隔离」 | 先做接口隔离（`PagerTabContract` / `NavLinkController` 不暴露 View 类型），依赖仅落在 `:app`；版本统一登记 `libs.versions.toml` + `pr_guard` SDK_PINS 复核 + 全量 CI；弹簧回弹用 `ValueAnimator` 闭式解，不引 `dynamicanimation` | 引 `navigation-compose` 或自绘分页手势：前者违反 `ADR-005`，后者重复实现 VP2 已解决的 fling/snap/accessibility | AC-041 / AC-042 |
| D7 | `FragmentStateAdapter` 需要 `FragmentActivity`，基线是 `ComponentActivity` | `MainActivity` 改为继承 `androidx.fragment.app.FragmentActivity`（本身即 `ComponentActivity` 子类，`setContent` / `enableEdgeToEdge` / `OnBackPressedDispatcher` 全部保留）；**只改父类一行**，不新增 Activity、不动 Manifest alias | 新增 `PagingShellActivity`：双 Activity 复制引导门/权限编排/安全模式，`MpkgOpenActivity` 深链路径分裂 | AC-003 / AC-023 |
| D8 | VP2 原生 fling/snap ↔ `N-UI-003` R05「去动量、停哪落哪（0.4/1.6/2.5/3.0 → 0/2/3/3）」 | 过渡态**默认接受 VP2 原生 snap**（按速度与位移吸附相邻页），并在设置页标注行为差异；`PAGING_FLAT_SNAP_V1` 子开关提供「停哪落哪」自定义 fling 拦截（`findTargetSnapPosition` 基于 `round(continuousIndex)`，禁用动量外推），需真机 A/B 后定稿 | 强行反射替换 VP2 内部 `PagerSnapHelper`：私有字段、OEM 差异、升级即碎，禁止 | AC-031（开放问题 O-1） |

---

## 4. 总体架构

### 4.1 三阶段路线

```
起点 S0（v0.11.83，已实现）
  ComponentActivity + setContent + AbyssRoot
  AbyssBackStack（单栈）+ AnimatedContent 小幅过渡 + 液态玻璃底栏 + NavigationSuiteScaffold(≥600dp)
        │  PAGING_BRIDGE_V1 = true（灰度）
        ▼
过渡态 S1（本规格，可回滚）
  FragmentActivity + 双壳派发
  View 层：BNV + VP2 + ElasticOverScrollLayout + FlatPageTransformer
  桥接层：NavLinkController / AbyssPagerAdapter / ComposeTabFragment / BackdropBridge
  业务层：4 个 tab 子栈 + 26 个 feature Composable（零改动）
        │  退出判据满足（ADR-018 §5）或 90 天窗口到期强制评审
        ▼
终态 S2（裁决 T-A：回归全 Compose）
  HorizontalPager / 统一导航壳 + 玻璃资产恢复 + PagingMotionTokens 保留
  删除桥接层与 3 个 View 系依赖；feature 模块调用点仍零改动
```

> 「过渡」的定义由 `ADR-018` 固定：**过渡的价值是用真实设备拿到分页手势、帧率、状态恢复与玻璃降级的数据，再在 Compose 里一次性重写**，而不是把 View 体系长期化。若产品裁决改为「ViewPager2 长期化（T-B）」，只需替换 `ADR-018` 的终态条款，本规格 §5–§12 的组件契约与验收全部继续成立。

### 4.2 分层图

```mermaid
graph TB
  A[MainActivity : FragmentActivity<br/>enableEdgeToEdge / AbyssTheme / 引导门 / ServiceRegistry] --> B{PAGING_BRIDGE_V1<br/>且 compactWidth 且 非详情页}
  B -->|false| C[AbyssRoot 旧壳<br/>逐字保留 v0.11.83]
  B -->|true| D[PagingShellRoot View 树<br/>ContextThemeWrapper Theme.Abyss.Paging]
  D --> E[AbyssBackdropHost<br/>ComposeView 全局背景 + 采样源 单点]
  D --> F[ViewPager2<br/>offscreenPageLimit=1 / FlatPageTransformer / EdgeEffectFactory]
  D --> G[BottomNavigationView<br/>4 item / active indicator / inset]
  F --> H[ComposeTabFragment × 4<br/>ComposeView + nestedScrollInterop + 子栈]
  H --> I[PagerTabContract.content<br/>DashboardScreen / NavHubScreen / PluginHubScreen / SettingsScreen]
  E -. BackdropBridge 单例状态 .-> H
  J[NavLinkController<br/>选中态单一事实源] <--> F
  J <--> G
  K[PagingMotionTokens<br/>core:common 纯 JVM] -. token .-> F
  K -. token .-> H
  L[ElasticOverScrollLayout<br/>NestedScrollingParent3] --> F
```

### 4.3 模块与依赖方向

| 层 | 位置 | 允许依赖 | 禁止依赖 |
| --- | --- | --- | --- |
| token 层 | `:core:common`（纯 JVM） | Kotlin stdlib 仅 | Android / View / Compose |
| 桥接层 | `:app`（`ui/paging/`） | `:core:common` / `:core:designsystem` / AndroidX View 系 | 不得反向被 feature 依赖 |
| 业务层 | 26 个 `:feature:*` | 现有依赖不变 | 不得引用 `ui.paging.*`、BNV、VP2、Fragment |
| 插件层 | `plugin-sdk:plugin-api` / DCL 插件 | `HOST_APIv1` 契约 | 不得获得 BNV/VP2 句柄（`dcl_guard.py` 复核） |

新增依赖（3 个，全部 `:app` `implementation`）：

```toml
# gradle/libs.versions.toml（版本值由实现评审按 AGENTS.md「勿单独升降」整组评估后钉版）
androidx-viewpager2 = { group = "androidx.viewpager2", name = "viewpager2", version.ref = "viewpager2" }
androidx-fragment-ktx = { group = "androidx.fragment", name = "fragment-ktx", version.ref = "fragment" }
google-material = { group = "com.google.android.material", name = "material", version.ref = "material" }
```

> 硬约束：三个坐标必须同时通过 `settings.gradle.kts` 的 `google()` group 白名单、`pr_guard.py` 的 SDK_PINS 检查、AGP 9.1.1 / compileSdk 37 全量 CI；任一红灯即关闭 flag 回滚，不得单独升降 Kotlin/AGP/Compose BOM。

### 4.4 视图树与 composition 拓扑

```
DecorView
└─ PagingShellRoot (FrameLayout, fitsSystemWindows=false)
   ├─ AbyssBackdropHost (ComposeView, 全局唯一)
   │   └─ 背景平面：静态外观 / 应用内壁纸 / 动态背景 / layerBackdrop 采样源
   ├─ ElasticOverScrollLayout (NestedScrollingParent3)
   │   └─ ViewPager2 (MATCH_PARENT, 透明背景)
   │       └─ RecyclerView → ComposeTabFragment 的 itemView (unique id)
   │           └─ ComposeView (透明根) → nestedScrollInterop → 子栈内容
   └─ BottomNavigationView (ContextThemeWrapper, 悬浮/贴底由 BarInsetPolicy 决定)
```

- 每个 `ComposeTabFragment` 的 `ComposeView` **根布局不自涂不透明底色**（沿用 `N-WP-003` 防叠影裁决），保证背景平面从页面下透出；
- 过渡态最多同时 3 个活跃 composition（当前 + 左右各一，`offscreenPageLimit = 1`）+ 1 个全局背景 composition；
- `FragmentStateAdapter` 要求每个 itemView 唯一 id（`ViewCompat.generateViewId()`）；`ComposeView` 需显式注入 `ViewTreeLifecycleOwner` / `ViewTreeViewModelStoreOwner` / `ViewTreeSavedStateRegistryOwner`（Fragment 已实现三者，由 `fragment-ktx` 接线），此为 **AC-023 仪器化测试必测项**。

### 4.5 主题与玻璃降级

| 档 | 触发 | 玻璃行为 |
| --- | --- | --- |
| `FULL`（旧壳） | flag 关 | 现有 `AbyssGlassSurface` / 液滴 / lens 全部保留 |
| `PAGING_BRIDGE` | flag 开、非降级 | 静态 tint + 无实时 lens / 无实时 blur；采样由 `BackdropBridge` 单点提供，避免 3 个 composition 各起一份 RenderEffect |
| `SAFE` | `RenderSafeMode` 降级 / `GlassProbe` 失败 / 低内存 | 与 `CORE-006` 同口径：无玻璃、无弹性、无平移，纯直切 |
| `MONO` | `LocalMonoTheme = true` | `ARC-012` 零动效 + 实底栏；BNV 换中性色板，弹性关闭 |

> `GlassProfile.PAGING_BRIDGE` 只在 `:core:designsystem` 的 glass 包内新增一个档位枚举与映射，业务 UI 仍「一律经由 glass 包」（`AGENTS.md` 模块纪律 1），不得在 `:app` 直接调 `vendor:backdrop`。

---

## 5. 组件契约

### 5.1 核心接口（Kotlin 签名，实现评审可微调但语义不得变）

```kotlin
// :core:common —— 纯 JVM，零 Android 依赖（DC-020 定义全部常量）
enum class PagingShellMode { COMPOSE_LEGACY, VIEW_PAGING }
data class PagingNavState(
    val tabIndex: Int,                 // 0..3，非法值不得构造
    val detailDepth: Int,              // 当前 tab 子栈深度（1 = 顶层）
    val userInputEnabled: Boolean,     // 横滑总闸
    val motionEnabled: Boolean,        // 动效总闸（reducedMotion / Mono / SafeMode / LowRam）
)

// :app/ui/paging —— 桥接层内部，业务模块零引用
interface PagerTabContract {
    val index: Int
    val menuId: Int
    val label: String
    val rootScreen: Screen
    val claimsHorizontalGesture: Boolean  // 终端 / 代码编辑器 / 大输出 = true
    val refreshable: Boolean              // 插件中心 / 更新检查 = true
    fun content(): @Composable () -> Unit
}

class NavLinkController(
    private val pager: ViewPager2,
    private val bottomNav: BottomNavigationView,
    private val tabs: List<PagerTabContract>,
) {
    fun selectTab(index: Int, smooth: Boolean)       // BNV → VP2
    fun onPageSelected(position: Int)               // VP2 → BNV（带 syncing 卫语句）
    fun onPageScrolled(position: Int, offset: Float) // Flat Paging 视觉 / 指示器连续量
    fun setUserInputEnabled(enabled: Boolean)
    fun saveState(): Bundle                          // tabIndex + 4 份 token 列表
    fun restoreState(bundle: Bundle?)                // fail-closed
}

class AbyssPagerAdapter(
    activity: FragmentActivity,
    private val tabs: List<PagerTabContract>,
) : FragmentStateAdapter(activity)

class ComposeTabFragment : Fragment() {
    override fun onCreateView(...): View = ComposeView(requireContext()).apply {
        setContent { PagingTabContent(tabIndex = requireArguments().getInt(KEY_TAB)) }
    }
}
```

### 5.2 四 tab 映射（与 `FEAT-034` 逐字对齐）

| index | `rootScreen` | menuId | `claimsHorizontalGesture` | `refreshable` |
| --- | --- | --- | --- | --- |
| 0 | `Screen.Dashboard` | `R.id.tab_dashboard` | false | true（版本更新卡） |
| 1 | `Screen.NavHub` | `R.id.tab_features` | false | false |
| 2 | `Screen.PluginHub` | `R.id.tab_plugins` | false | true（索引拉取） |
| 3 | `Screen.Settings` | `R.id.tab_settings` | false | false |

> `Screen.Tool`（终端 / 脚本实验室 / 代码编辑器）是**详情页**，不是顶层 tab；进入时 `claimsHorizontalGesture = true`，由 `PagingTabContent` 在子栈深度 > 1 时关闭 VP2 横滑并 `requestDisallowInterceptTouchEvent(true)`。

### 5.3 子栈与 key 命名空间

- 每个 tab 一个 `AbyssBackStack` 实例，序列化复用既有 `serialize()` / `restore()` token（不改 token 语义）；
- `SaveableStateProvider` 的 key = `"tab:${tabIndex}:${screen.stateKey()}"`，例如 `"tab:2:pluginhub"` / `"tab:0:tool:terminal"`；
- **禁止**任何跨 tab 的同键并存、任何双页预览层（对齐 `N-UI-003` 0.4 的三重 runtime 契约裁决）；
- 状态保存双层归属必须单一：`AbyssBackStack` 栈只存 Activity `Bundle`，页面内 `rememberSaveable` 表单态只归 Fragment 的 `SavedStateRegistry`；两处不得同时序列化同一份栈数据。

### 5.4 业务与插件边界

- `PagerTabContract.content()` 是 feature 模块进入过渡壳的**唯一入口**，返回既有 Composable（如 `DashboardScreen(...)`），参数由 `ServiceRegistry` 与 `MainActivity` 注入，签名不变；
- 插件 UI 入口（`N-PLG-003` / `DexClassLoader`）只登记「内容工厂」，宿主把工厂包装成 `PagerTabContract`；插件不得获得 `ViewPager2` / `BottomNavigationView` / `FragmentManager` 句柄（`dcl_guard.py` 增加一条扫描规则）；
- 远端数据仍一律 `UiState` 三态，禁止「加载中显示假数据」。

### 5.5 玻璃采样桥

```
AbyssBackdropHost (单一 composition)
  └─ rememberAbyssBackdrop() → LayerBackdrop
        └─ BackdropBridge.publish(state)      // 单例 StateFlow，纯状态、零 View 引用
              └─ 每个 ComposeTabFragment：LocalBackdropSourcePolicy provide(bridge.collectAsState())
```

`BackdropBridge` 只发布采样描述（backdrop 引用 / 是否激活 / 降级档），不发布任何 View / Fragment 对象；`LocalMonoTheme` / `motionScheme` 仍由 `AbyssTheme` 在每个 composition 内独立提供，避免跨 composition 共享 `CompositionLocal` 实例。

---

## 6. BNV ↔ VP2 联动

### 6.1 双向绑定与防循环（状态机）

```
IDLE
 ├─ BNV OnItemSelectedListener（不同 index 才响应，返回 true）
 │    → syncing = true → selectTab() → VP2.setCurrentItem(i, smooth)
 ├─ VP2 OnPageChangeCallback.onPageSelected(position)
 │    → if (syncing) { syncing = false; 仅更新状态 } else 回写 BNV.selectedItemId
 ├─ onPageScrolled(position, positionOffset, positionOffsetPixels)
 │    → Flat Paging 视觉连续量（指示器 / 顶部弹性提示），只读不改栈
 └─ onPageScrollStateChanged(state)
      DRAGGING → 关闭顶部弹性、锁定 BNV ripple
      SETTLING → 保持 userInputEnabled，等待落点
      IDLE     → 提交 tabIndex、写埋点、恢复弹性
```

- `syncing` 是 `NavLinkController` 内的布尔卫语句，**唯一**防递归手段；禁止用「比较 selectedItemId 后 return」这类隐式判定；
- `setCurrentItem(i, false)` 用于 reducedMotion / Mono / 安全模式 / 深链直达；`true` 用于正常点按；
- BNV 的 `OnItemSelectedListener` 返回 `false` 会吞掉选中，必须返回 `true` 并在 `syncing` 分支内跳过 VP2 二次调用。

### 6.2 状态保存与恢复

```kotlin
// saveState() 写入 Activity Bundle（key 前缀 paging:，与既有 token 不冲突）
"paging:tab"        -> Int (0..3)
"paging:stacks:0"   -> ArrayList<String>  // AbyssBackStack.serialize()
"paging:stacks:1"   -> ArrayList<String>
"paging:stacks:2"   -> ArrayList<String>
"paging:stacks:3"   -> ArrayList<String>
"paging:input"      -> Boolean            // 横滑总闸快照
```

- restore 逐 tab 走 `AbyssBackStack.restore(tokens)`，未知 token 整条丢弃、空栈回该 tab 的 `rootScreen`（fail-closed）；
- `tabIndex` 越界 / 缺失 → `0`，不猜测；
- 进程重建后首帧按 `NavAction.TAB` 处理，**不播放推入动画**（沿用 `ADR-005` FR-003 与现有注释语义）。

### 6.3 返回键、预测性返回与深链

- `OnBackPressedDispatcher` 优先级：① 当前 tab 子栈 `canPop` → `pop()`；② 子栈见底且 `tabIndex != 0` → `selectTab(0, false)`；③ 否则交还系统默认（退出）；
- 详情页（`detailDepth > 1`）`isUserInputEnabled = false`，底栏保持可见但横滑禁用；「底栏仅在顶层显示」的旧壳语义在过渡态改为「顶层 tab 常显」（登记为过渡态行为差异）；
- `targetSdk 28` 下系统预测性返回按默认语义（`ADR-005` FR-003）；若后续 targetSdk 升级，需另行评估 `OnBackInvokedCallback` 与 `OnBackPressedDispatcher` 的优先级；
- `N-EXP-004` 深链 / 桌面快捷方式统一走 `NavLinkController.selectTab(index)` + `push(targetScreen)`，禁止直接操作 VP2。

### 6.4 `userInputEnabled` 开关矩阵

| 条件 | 横滑 | 弹性 | 平移 smooth |
| --- | --- | --- | --- |
| flag 关 / ≥600dp | 旧壳语义 | 旧壳语义 | 旧壳语义 |
| flag 开 + 顶层 + 正常 | ✅ | ✅ | ✅ |
| flag 开 + 详情页（子栈 > 1） | ❌ | ✅（仅当前页垂直） | ❌ |
| `reducedMotion` / Mono / SafeMode / LowRam | ❌ | ❌ | ❌（直切） |
| `claimsHorizontalGesture = true` 的页 | ❌（disallowIntercept） | ✅ | ❌ |

### 6.5 宽屏策略

`compactWidth = false`（≥600dp）时**不创建过渡壳**：直接走既有 `NavigationSuiteScaffold` 分支，避免 BNV 与 rail 双套导航并存；窗口在「窄 ↔ 中」之间切换时按 `NavLinkController.saveState()` 保存现场，重建后原位恢复（`N-ENG-007` FR-002 同口径）。

### 6.6 事件流

```mermaid
sequenceDiagram
  participant U as 用户
  participant B as BNV
  participant C as NavLinkController
  participant P as ViewPager2
  participant F as ComposeTabFragment
  U->>B: 点选「插件」
  B->>C: onItemSelected(2)
  C->>C: syncing = true
  C->>P: setCurrentItem(2, smooth = motionEnabled)
  P->>C: onPageScrolled(1→2, offset)
  C->>C: Flat Paging 连续量（只读）
  P->>C: onPageSelected(2)
  C->>C: syncing = false（跳过回写）
  C->>F: 子栈 2 激活 / 写埋点
  U->>P: 横向拖拽
  P->>C: onPageSelected(1)
  C->>B: selectedItemId = tab_features（syncing 卫语句置位）
```

---

## 7. Flat Paging 动效规范

### 7.1 定义与禁令

| 维度 | 规定 |
| --- | --- |
| 层级 | 所有页面同一 z 层，`translationZ = 0`、`elevation` 不随 position 变化 |
| 位移 | 仅 `translationX = -position * width`（VP2 默认语义，由 `FlatPageTransformer` 显式锁定） |
| 透明 / 缩放 | `alpha = 1f`、`scaleX = scaleY = 1f`，**全程恒定** |
| 视差 | `FLAT_PARALLAX = 0f`（默认禁用；如需开启须另立规格改 `DC-020`） |
| 旋转 / 景深 / 阴影 | 禁止；禁止 `DepthPageTransformer` / `ZoomOutPageTransformer` / 任何自定义 fade |
| transformer 数量 | `ViewPager2.setPageTransformer(FlatPageTransformer)` **有且仅有一个**；二次 set 视为违规（`ui_token_lint` + 代码走查） |

```kotlin
class FlatPageTransformer : ViewPager2.PageTransformer {
    override fun transformPage(page: View, position: Float) {
        page.translationX = -position * page.width   // RTL 见 §7.6
        page.alpha = 1f
        page.scaleX = 1f
        page.scaleY = 1f
        page.translationZ = 0f
        page.rotation = 0f
        page.rotationY = 0f
    }
}
```

### 7.2 滚动、缓存与落点

- `offscreenPageLimit = 1`（4 tab 下最多 3 个 Fragment 活跃）；设为 `OFFSCREEN_PAGE_LIMIT` 之外的值须经性能 AC 复核；
- 点按 smoothScroll 目标时长 `FLAT_SCROLL_DURATION_MS = 220ms`：VP2 不暴露 duration，实现层通过自定义 `LinearLayoutManager` 覆写 `calculateTimeForScrolling()` 达成；不得写死在业务代码里（读 `PagingMotionTokens`）；
- `RecyclerView.ItemAnimator` 设为 `null`（分页不需要 item 增删动画）；
- `setCurrentItem(i, smooth = motionEnabled)`；`motionEnabled = false` 时 `smooth = false`；
- 落点：默认 VP2 原生 snap（D8）；`PAGING_FLAT_SNAP_V1` 子开关走「停哪落哪」自定义 fling 拦截，`FLING_MOMENTUM_ENABLED = false`（与 `N-UI-003` R05 去动量一致），`round(continuousIndex)` 决定目标页。

### 7.3 BNV 指示器（扁平化的另一半）

| 项 | 过渡态取值 |
| --- | --- |
| `labelVisibilityMode` | `LABEL_VISIBILITY_LABELED`（四标签常显，避免选中时位移/显隐动画） |
| `itemHorizontalTranslationEnabled` | `false`（关闭 Material 默认选中位移） |
| `itemActiveIndicatorEnabled` | `true`（原生药丸指示器，`shapeAppearance` 走 `AbyssShapes`，圆角 ≤ 16dp） |
| `itemRippleColor` | 走主题 role，Mono 档换中性 |
| 液滴 / `AbyssLiquidMotion` / `NavDragState` | 过渡态**不实例化**，终态恢复 |

### 7.4 降级矩阵

| 触发 | 行为 |
| --- | --- |
| 系统「移除动画」/ `rememberReducedMotion()` | 全部直切；`FlatPageTransformer` 仍保留（位置正确性），弹性关闭 |
| Mono（`ARC-012`） | 零动效、实底 BNV、无弹性、无液滴、无 blur |
| `RenderSafeMode` / `GlassProbe` 失败 | `GlassProfile.SAFE` + 直切 |
| `ActivityManager.isLowRamDevice` | 关闭弹性与视差，`offscreenPageLimit` 降为默认值 |
| 详情页 / 宽屏 | 见 §6.4 / §6.5 |

### 7.5 与既有转场资产的关系

- 旧壳 `AnimatedContent` 的 `screenFadeSpec` / `tabScaleSpec` / `abyssQuickTransition` **零改动**；
- `transitionOverlayAlpha`（`N-WP-003/006` 防叠影）逻辑在过渡壳内不复用：VP2 是双页同屏，防叠影改由 `FlatPageTransformer` 的恒定 alpha + 页面根透明 + 全局背景单点采样保证；
- 禁止在过渡壳里同时触发 `AnimatedContent` 与 VP2 两套转场。

### 7.6 RTL

`ViewCompat.getLayoutDirection(pager) == LAYOUT_DIRECTION_RTL` 时：BNV menu 顺序按 locale 镜像，`FlatPageTransformer` 的位移取反，`onPageScrolled` 的 `position` 仍按 adapter 逻辑索引解释（不按视觉左右），`stateKey()` 命名空间不受影响（AC-036）。

---

## 8. 顶部 Elastic Overscroll 动效规范

### 8.1 语义拆解（用户表述存在两解，本规格全部覆盖）

| 解读 | 方向 | 触发位置 | 实现件 | 优先级 |
| --- | --- | --- | --- | --- |
| **A（主）** | 垂直 | 页面内容顶部，继续下拉 | `ElasticOverScrollLayout` + Compose `nestedScrollInterop` | P0 |
| **B（次）** | 水平 | 首/末 tab 继续横拖 | 自定义 `EdgeEffectFactory` 注入 VP2 内部 RecyclerView | P1 |

> 不新增全局 TopAppBar：现有每个 feature 页自带标题栏，新增全局 AppBar 会与 `SettingsSection` / `PluginDetail` 的页头冲突。A 的形变作用于**内容根**，可选对声明 `elasticHeader = true` 的页头做 ≤ `ELASTIC_TOPBAR_STRETCH_MAX_DP` 的 `scaleY` 拉伸。

### 8.2 阻尼函数与回弹（数值全部来自 `DC-020`）

```
rawDp      = 手指累计垂直位移（仅 dy > 0 且列表已到顶）
MAX        = PagingMotionTokens.ELASTIC_MAX_OFFSET_DP          // 96dp
R          = PagingMotionTokens.ELASTIC_RESISTANCE             // 2.0
offsetDp   = MAX * (1 - exp(-rawDp / (MAX * R)))              // 渐近 MAX，小位移斜率 1/R

松手：SpringForce(target = 0)
  stiffness     = ELASTIC_SPRING_STIFFNESS                    // 220
  dampingRatio  = ELASTIC_SPRING_DAMPING_RATIO               // 0.82
  结束判据      |offset| < ELASTIC_REST_THRESHOLD_DP          // 0.5dp
```

- 阻尼与弹簧数学放在 `core:common` 的纯 JVM 函数（`ElasticMath.offsetOf(rawDp)` / `ElasticMath.springStep(...)`），可单测；View 层 `ValueAnimator` 只做插值驱动，**不引 `dynamicanimation`**（D6）；
- 形变：`contentRoot.translationY = offsetPx`；`elasticHeader = true` 时页头 `scaleY = 1 + min(offsetPx, 24dp) / headerHeight`（`TransformOrigin.TopCenter`），不裁切文字；
- 底部边界、横向滚动中、详情页终端输出区**不产生**垂直弹性（避免与 `N-WP-*` 背景视差、`GyroInteractionSource` 混淆）。

### 8.3 View ↔ Compose 嵌套滚动互操作

```
ComposeView 根（每个 tab）
  Modifier.nestedScroll(rememberNestedScrollInteropConnection())
      ↑ 把 Compose 侧 overscroll 上抛给 View 父容器
ElasticOverScrollLayout : NestedScrollingParent3
  onNestedScroll / onNestedPreScroll / onNestedFling
      ↓ 只在「垂直 + 顶部 + dy>0」消费，其余原样交给 VP2 / 列表
```

- `rememberNestedScrollInteropConnection()` 只在**过渡壳的 tab 内容包装层**添加，不改 26 个 feature 页的 Modifier；
- `ElasticOverScrollLayout` 必须实现 `NestedScrollingParent3` 并正确分发 `consumed[1]` / `dxUnconsumed`，否则 VP2 的横向手势会被吞（AC-032）；
- 每个 `ComposeView` 的 `ViewTreeLifecycleOwner` 等注入见 §4.4；`ComposeView` 默认 `clipToPadding = false`，弹性位移不被裁切。

### 8.4 与 `PullToRefreshBox` 的互斥裁决（D5）

| `refreshable` | 下拉 0–48dp | 下拉 > 48dp | 松手 |
| --- | --- | --- | --- |
| `true` | 弹性形变（内容下移 + 页头拉伸） | `ElasticRefreshGate` 把 overscroll 交回 `PullToRefreshBox`，弹性位移冻结在 48dp | 刷新态结束后随刷新组件一起回弹到 0 |
| `false`（或未声明） | 弹性形变至 `MAX` | 继续弹性，不触发任何刷新 | 弹簧回 0，**零网络请求**（fail-closed） |

> 刷新入口必须可见：交回刷新时在页头显示 M3 `LoadingIndicator`（走 `core:designsystem` 封装，不直接引实验性 API），禁止「下拉了但没反应」。

### 8.5 横向边界弹性（解读 B）

```kotlin
class AbyssEdgeEffectFactory : RecyclerView.EdgeEffectFactory() {
    override fun createEdgeEffect(view: RecyclerView, direction: Int): EdgeEffect =
        AbyssEdgeEffect(view.context, view, direction)   // 自实现 onPull/onRelease/onAbsorb
}
```

- 首 tab 继续右拖 / 末 tab 继续左拖才生效；中间页横拖是正常分页，不产生边界弹性；
- `SDK_INT >= 31`：可用 `EdgeEffect.getDistance()/setDistance()` 的 stretch 语义（compileSdk 37 可编译，运行时按 SDK 判定）；26–30：`onPull(deltaDistance)` 累积后对内容根施加 ≤ `ELASTIC_HORIZONTAL_MAX_DP` 的 `translationX`，`onRelease` 弹簧归零；
- 禁止反射 `RecyclerView` 私有 `mLeftGlow/mRightGlow`；注入方式是给 VP2 内部 RecyclerView 设置 `edgeEffectFactory`（通过 `ViewPager2.getChildAt(0) as RecyclerView`，并做类型校验，取不到则 fail-closed 关闭 B 降级为纯分页）；
- 边界倾斜 ≤ `ELASTIC_EDGE_TILT_DEG`（N-ANIM-002 FR-006⑥ 起默认 0f —— 换页零晃动根治，机制保留），Mono / reducedMotion 下关闭。

### 8.6 手势仲裁矩阵

| 场景 | 判定 | 归属 |
| --- | --- | --- |
| `|dx| > |dy| * TOUCH_SLOP_RATIO` 且过 touchSlop | 横向 | VP2 分页 |
| `|dy| >= |dx|` | 垂直 | 列表 / 顶部弹性 / 刷新 |
| `claimsHorizontalGesture = true`（终端 VT、代码编辑器、Shizuku 大输出） | 子 view `requestDisallowInterceptTouchEvent(true)` | 页面自身横向滚动/文本选择 |
| 详情页（子栈 > 1） | `isUserInputEnabled = false` | 无横滑 |
| 弹性进行中 | `DRAGGING` 期间暂停 BNV ripple、暂停 `GyroInteractionSource` 视差 | 手势单一消费方 |
| 快速 fling（`FLING_MOMENTUM_ENABLED = false` 子开关） | 不做动量外推 | 按 `round(continuousIndex)` 落位 |

---

## 9. 动效 Token 契约（`DC-020`）

| 约束 | 内容 |
| --- | --- |
| 单一事实源 | `core:common` 的 `PagingMotionTokens`（纯 JVM `object`），字段/类型/范围/默认值见 `DC-020` |
| View 层 | `FlatPageTransformer` / `ElasticOverScrollLayout` / `AbyssEdgeEffect` / `NavLinkController` 一律读 token，禁止字面量毫秒、dp、系数 |
| Compose 层 | 旧壳继续 `MaterialTheme.motionScheme`；过渡壳里 `rememberReducedMotion()` / `LocalMonoTheme` 只作为**开关**，不作为第二套数值源 |
| 门禁 | `ui_token_lint.py` 对 `:app/ui/paging/**` 增加自写 `tween(` / `spring(` / `ValueAnimator.ofInt(数字)` 扫描；新增白名单行须带过期版本 |
| 版本 | `abyss-paging-motion-v1` 只增不减；字段语义变更须升 v2 并同步本规格、`DC-020`、`QA-008` |
| 单测 | `ElasticMathTest`（阻尼渐近 / 负值 / 极大值 / spring 收敛）+ `PagingMotionTokensTest`（范围与默认值）纯 JVM 可跑 |

---

## 10. 兼容性与无障碍

| 项 | 要求 |
| --- | --- |
| edge-to-edge | BNV `setOnApplyWindowInsetsListener` 消费 `navigationBars()` + `ime()`；页面内容 bottom padding = `AbyssBottomBarHeight` + inset；`windowSoftInputMode = adjustResize` 不变（`N-CMP-003`） |
| 16KB | 三个新依赖均为纯 Java/Kotlin AAR，无 `.so`；CI 仍需 `zipalign` / 16KB 检查复核，不得跳过 |
| RTL | 见 §7.6；`stateKey()` 与 Bundle key 不受 locale 影响 |
| 折叠屏 / 平板 | ≥600dp 不启用过渡壳（§6.5）；窗口切换保存现场，`N-ENG-007` FR-002/003 同口径 |
| TalkBack | `ViewPager2` `AccessibilityDelegate` 播报「第 n 页，共 4 页 · {tab 名}」；BNV item 保留 `contentDescription`；弹性位移不改变语义树顺序 |
| 大字 200% | BNV label 不截断（四标签短文案）；页头拉伸不裁切文字；触控区 ≥ 48dp |
| 对比度 | 过 `ui_contrast_lint.py`；Mono 档中性色板按 `ARC-012` §3.3 |
| 减少动效 | 双读：View 侧 `Settings.Global.ANIMATOR_DURATION_SCALE == 0f`，Compose 侧 `rememberReducedMotion()`；任一命中即 `motionEnabled = false` |
| 预测性返回 | targetSdk 28 默认语义；`OnBackPressedDispatcher` 与系统返回优先级见 §6.3，升级 targetSdk 时另立规格 |
| 安全与隐私 | `FLAG_SECURE` 在 `MainActivity` 首帧注入，过渡壳不新建 Window；插件句柄边界见 §5.4 |

---

## 11. 迁移、灰度、退出与回滚

| Phase | 内容 | 出口判据 | 回滚点 |
| --- | --- | --- | --- |
| P0 基线 | 克隆组织全仓；`bash tools/local_gate.sh --jvm` 绿；记录 v0.11.83 / 157 基线性能与截图 | 基线绿 + 性能快照 | — |
| P1 骨架 | 依赖三坐标 + `Theme.Abyss.Paging` + `MainActivity` 父类改 `FragmentActivity` + `PAGING_BRIDGE_V1`（默认关）；`PagingMotionTokens` / `DC-020` 单测 | flag 关时旧壳零回归（AC-001~003） | 删依赖即回退 |
| P2 联动 | `NavLinkController` / `AbyssPagerAdapter` / `ComposeTabFragment` / 四个子栈 / Bundle 恢复 / 返回键 / 深链 | AC-021~028 全绿 | flag 关 |
| P3 动效 | `FlatPageTransformer` + BNV 指示器 + `ElasticOverScrollLayout` + `EdgeEffectFactory` + `ElasticRefreshGate` | AC-011~020 / AC-031~036 全绿 | `motionEnabled = false` 或 flag 关 |
| P4 视觉与门禁 | `GlassProfile.PAGING_BRIDGE` / `BackdropBridge` / `landmarks.txt` / `SPEC-INDEX.md` / `QA-008` / `spec_lint` / `ui_token_lint` / `ui_text_budget` / `dcl_guard` 同步 | 全部门禁绿 | flag 关 |
| P5 灰度 | 内部 5% → 25% → 100%；每档观察崩溃 / ANR / 帧率 / 玻璃降级投诉，`N-ENG-005` 可观测性埋点 | 连续 2 个版本无 P0、无回滚 | 关 flag 即回旧壳，二进制不回滚 |
| P6 退出评审 | 对照 `ADR-018` §5 退出判据；满足则启动终态回归 PR（删除桥接层与 3 依赖），不满足则延长窗口或改判 T-B | 终态 PR 合入且 feature 调用点零改动 | 保留过渡壳 |

**退出判据（摘要，全文见 `ADR-018`）**：① 连续 2 个发布版本无 P0/无灰度回滚；② 分页手势与帧率达到 §13 性能 AC；③ `BackdropBridge` 玻璃恢复方案在真机验证通过；④ 三个新依赖的 SBOM / 16KB / 主题兼容无遗留；⑤ 90 天窗口到期强制评审（无论指标是否达标）。

**回滚纪律**：flag 默认关闭；关闭后 `MainActivity` 走旧壳分支，View 树不 inflate、三个依赖不参与运行期；已保存的 `paging:*` Bundle 数据不删除但不再读取，避免脏数据影响旧壳（fail-closed）。

---

## 12. 文件影响清单

**新增（`:app` / `:core:common` / `:core:designsystem` / docs）**

```
app/src/main/kotlin/com/abyss/tools/ui/paging/
  PagingShellMode.kt / PagerTabContract.kt / NavLinkController.kt
  AbyssPagerAdapter.kt / ComposeTabFragment.kt / PagingTabContent.kt
  FlatPageTransformer.kt / ElasticOverScrollLayout.kt / ElasticRefreshGate.kt
  AbyssEdgeEffectFactory.kt / BackdropBridge.kt / BarInsetPolicy.kt
app/src/main/res/layout/abyss_pager_shell.xml
app/src/main/res/menu/abyss_pager_tabs.xml
app/src/main/res/values/themes.xml            （仅追加 Theme.Abyss.Paging，不改 Theme.Abyss）
core/common/src/main/kotlin/com/abyss/tools/core/common/PagingMotionTokens.kt
core/common/src/main/kotlin/com/abyss/tools/core/common/ElasticMath.kt
core/common/src/test/kotlin/.../PagingMotionTokensTest.kt / ElasticMathTest.kt
core/designsystem/.../glass/GlassProfile.kt  （仅追加 PAGING_BRIDGE 档）
docs/abyss-specs/03-功能模块/N-UI-004-分页过渡壳BNV与ViewPager2联动.md   （本文件）
docs/abyss-specs/10-架构决策记录/ADR-018-分页过渡壳与终态回归.md
docs/abyss-specs/07-数据契约/DC-020-分页动效Token契约.md
```

**修改（实施 PR 同步，设计稿阶段不动）**

`gradle/libs.versions.toml`、`app/build.gradle.kts`、`settings.gradle.kts`（无新增模块）、`app/src/main/kotlin/com/abyss/tools/MainActivity.kt`、`tools/landmarks.txt`、`tools/ui_token_lint.py`（新增扫描路径）、`tools/dcl_guard.py`（插件句柄规则）、`tools/pr_guard.py`（SDK_PINS 复核）、`docs/abyss-specs/SPEC-INDEX.md`（总数 309 → 312）、`docs/abyss-specs/08-测试与验收/QA-008-需求追溯矩阵.md`、`ARC-004` / `ARC-006` / `ARC-012` / `FEAT-033` / `FEAT-034` / `N-UI-003` 的关联标注。

**不修改（硬边界）**

`AppInfo.kt`、`build.gradle.kts` 版本推导、`Abyss-Tools-Release` 三件套、`Abyss-Plugins/plugins.json`、13 个归档插件仓、3 个引擎级插件仓、`Screen` sealed interface、`AbyssBackStack.serialize()/restore()` token 语义、`AbyssGlassBottomBar` 组件签名、`AnimatedContent` 旧壳转场、`ToolCatalog`、`ServiceRegistry` 装配、Mono 档零动效裁决、`RenderSafeMode` 断路器。

---

## 13. 验收标准（AC）

**基线与隔离**

- AC-001 `PAGING_BRIDGE_V1 = false` 时，v0.11.83 旧壳全量回归（首启引导 / 权限编排 / 玻璃底栏 / 拖动落点 0.4→0、1.6→2、2.5→3、3.0→3 / Mono / reducedMotion）。
- AC-002 两套壳不并存：任意时刻只有一套导航容器参与命中测试。
- AC-003 `MainActivity` 仅父类改为 `FragmentActivity`，Manifest / activity-alias / 深链 Activity 零改动。
- AC-004 ≥600dp 与详情页自动回落旧壳分支，窗口切换不丢栈。

**联动与状态**

- AC-021 BNV 点选四格分别落 0/1/2/3；快速连点不产生回调递归。
- AC-022 VP2 横滑回写 BNV 选中态，`syncing` 卫语句单测覆盖。
- AC-023 旋转 / 进程重建后 `tabIndex` 与四个子栈 token 原位恢复；Fragment 重建不崩（仪器化测试）。
- AC-024 未知 token / 越界 tabIndex 一律丢弃并回 tab 0，不猜测。
- AC-025 返回键顺序：子栈出栈 → 回 tab 0 → 系统退出；详情页逐层出栈不退回桌面。
- AC-026 深链 / 快捷方式经 `NavLinkController`，不直接操作 VP2。
- AC-027 详情页 `isUserInputEnabled = false`，横滑无响应。
- AC-028 保存态单一归属：栈只在 Activity Bundle，表单态只在 Fragment registry，无双写。

**Flat Paging**

- AC-011 页面切换全程 `alpha = 1` / `scale = 1` / `translationZ = 0`，截图逐帧核对无缩放、无淡入淡出、无阴影变化。
- AC-012 过渡态无液滴、无拖拽缩淡；BNV 四标签常显且无选中位移。
- AC-013 只有一个 `PageTransformer`；`offscreenPageLimit = 1`。
- AC-014 reducedMotion / Mono / SafeMode / LowRam 命中即直切，不播放任何新增动效。
- AC-015 `PAGING_FLAT_SNAP_V1` 开启时 0.4 / 1.6 / 2.5 / 3.0 松手落 0 / 2 / 3 / 3（对齐 `N-UI-003` R05），快速甩动不越档。
- AC-016 RTL 下顺序、位移、命中区域一致。

**Elastic Overscroll**

- AC-031 顶部下拉位移随手指渐近 `MAX`，不超上限；松手弹簧回 0 且无残留抖动。
- AC-032 垂直/横向手势方向锁生效，`NestedScrollingParent3` 不吞 VP2 横滑。
- AC-033 `refreshable = false` 页面下拉零网络请求（抓包/埋点断言）。
- AC-034 `refreshable = true` 页面超 48dp 交回 `PullToRefreshBox`，刷新入口可见。
- AC-035 首/末页横向边界弹性在 API 26 / 30 / 31 / 35 / 36 真机分别验证，低版本走兜底且不反射私有 API。
- AC-036 终端 / 代码编辑器 / 大输出页 `claimsHorizontalGesture` 生效，文本选择与横向滚动不被 VP2 抢走。

**视觉与兼容**

- AC-041 `Theme.Abyss` 与冷启动 `windowBackground` 零改动；BNV 经 `ContextThemeWrapper` inflate 不抛主题异常。
- AC-042 三个依赖仅落在 `:app`，版本登记 `libs.versions.toml`，`pr_guard` / 16KB / 全量 CI 绿。
- AC-043 背景平面（静态 / 应用内壁纸 / 动态背景）在四个 tab 下均透出，玻璃采样单点、无每页 RenderEffect。
- AC-044 edge-to-edge + IME：BNV 不被导航栏/键盘遮挡，页面 bottom padding 正确。
- AC-045 TalkBack 播报「第 n 页，共 4 页 · {tab 名}」，触控区 ≥ 48dp，大字 200% 不截断。

**性能（建议阈值，待 `QA-007` 真机校准后定稿）**

- AC-051 tab 切换首帧 P95 ≤ 16.7ms（60Hz 设备）；拖动掉帧 ≤ 2 帧/秒。
- AC-052 冷启相对基线增量 ≤ 80ms；常驻内存增量 ≤ 24MB（3 composition + 1 背景 composition）。
- AC-053 玻璃降级档 GPU pass 不高于基线（无每页实时 blur）。

**工程**

- AC-061 `bash tools/local_gate.sh --jvm` 全绿；`spec_lint` / `landmark_check` / `ui_token_lint` / `ui_text_budget` / `ui_state_matrix` / `ui_contrast_lint` / `dcl_guard` / `pr_guard` / `validate_appinfo` 全绿。
- AC-062 `SPEC-INDEX.md` 登记 3 份新规格（309 → 312），`QA-008` 追溯矩阵补齐 FR↔AC 行。
- AC-063 `PagingMotionTokensTest` / `ElasticMathTest` 纯 JVM 单测覆盖空值 / 负值 / 极大值 / 边界 / 默认值。
- AC-064 插件仓与发布仓零改动；`AppInfo.kt` 与 `validate_appinfo.py` 零改动。
- AC-065 终态回归演练：在测试分支删除桥接层与三依赖后，26 个 feature 模块编译通过、调用点零改动。

---

## 14. 需求 → 验收映射

| FR | AC |
| --- | --- |
| FR-001 / 002 / 017 | AC-001、AC-002、AC-003、AC-004、AC-041 |
| FR-003 / 004 / 023 | AC-021、AC-022、AC-026 |
| FR-005 / 007 | AC-023、AC-024、AC-028 |
| FR-006 | AC-025、AC-027 |
| FR-008 / 009 / 010 | AC-011、AC-012、AC-013、AC-014、AC-015 |
| FR-011 / 012 / 013 / 014 / 015 | AC-031~AC-036 |
| FR-016 / 018 / 022 | AC-043、AC-044、AC-045 |
| FR-019 / 020 / 021 / 024 | AC-042、AC-061~AC-065 |
| 全量 | AC-051~AC-053（性能）、AC-001（基线隔离） |

---

## 15. 风险与开放问题

| # | 风险 / 待确认 | 处置 |
| --- | --- | --- |
| O-1 | **D8 落点语义**：VP2 原生 snap 与 `N-UI-003` R05「停哪落哪」不一致 | 过渡态默认原生 snap 并在设置页标注；子开关 `PAGING_FLAT_SNAP_V1` 真机 A/B 后定稿。需产品确认（本规格不擅自裁决为已定） |
| O-2 | `ContextThemeWrapper` 下 BNV 与 `AbyssTheme`（Compose）色板可能出现双源 | `Theme.Abyss.Paging` 只提供控件所需属性，颜色一律由 `AbyssColors` → XML 同源生成；实施 PR 附明暗/动态取色/Mono 三档截图 |
| O-3 | 三个新依赖与 AGP 9.1.1 / Compose BOM 2026.12.00 的 aar-metadata 兼容 | 按 `AGENTS.md` 整组联动评估，CI 全量验证；红灯即关 flag 回退，禁止单独升降工具链 |
| O-4 | `BackdropBridge` 跨 composition 只传状态，玻璃折射精度相对旧壳下降 | 登记为过渡态可见降级（D4），终态回归时恢复；不得为「看起来一样」在每页各起 RenderEffect |
| O-5 | `QA-007` 当前仍是「规划中」规格，性能阈值无历史实测基线 | §13 数值为建议阈值，P0 阶段先采基线快照，P5 灰度前校准定稿 |
| O-6 | `targetSdk 28` 与 Material Components 新版本的最低 SDK / `EdgeEffect` API 31 分支 | 三个坐标钉在满足 minSdk 26 的版本；运行时按 `SDK_INT` 分支，禁反射 |
| O-7 | 过渡态「底栏详情页常显」与 `ARC-004` FR-001「底栏仅顶层显示」不同 | 明确登记为过渡态行为差异，仅在 flag 开时生效；终态回归时恢复 `ARC-004` 语义 |
| O-8 | 用户诉求里的「顶部 Elastic Overscroll」若实际指顶部 Tab/Header 随横滑弹性拉伸 | §8.1 已覆盖 A（垂直顶部，主）与 B（横向边界，次）；若产品要「Header 随横滑弹性」，追加 `PAGING_HEADER_ELASTIC_V1` 并在 `DC-020` 增字段，不动本规格其余契约 |

---

## 16. 变更记录

| 版本 | 日期 | 说明 |
| --- | --- | --- |
| 0.1 | 2026-12-10 | 基于 `github.com/abyss-tool` 组织 21 仓库全量克隆 + 主仓 `main`（v0.11.83 / 157）源码逐行核对编制；新增过渡壳总体架构、BNV↔VP2 联动、Flat Paging、顶部 Elastic Overscroll、8 项冲突裁决、迁移灰度与退出判据、FR/AC 追溯；配套 `ADR-018` / `DC-020`。状态为设计稿，未落库实现。 |
| 0.2 | 2026-12-10 | **P1~P4 落库**（flag 默认 false，FR-001 旧壳逐字保留）。P1 骨架由 #211（`DC-020` 契约：`PagingMotionTokens` / `ElasticMath` + 单测 + ui_token_lint T3c/T3d）与 #213（三坐标钉版 / `Theme.Abyss.Paging` / `FragmentActivity` 宿主 / `pagingShellMode` 判定内核 / `PagingShellFlags`）先行合入；本 PR 补 P2~P4：桥接层 `app/ui/paging` 12 件（PagerTabContract / NavLinkController 双向联动 syncing 卫语句 / AbyssPagerAdapter + ComposeTabFragment nestedScrollInterop / PagingTabContent 旧壳路由镜像 + 四子栈 `tab:{i}:` 命名空间 / FlatPageTransformer 恒定量锁死 token / ElasticOverScrollLayout NSP3 三代接口 / ElasticRefreshGate / AbyssEdgeEffectFactory 零反射 / BackdropBridge 纯状态采样桥 / BarInsetPolicy / PagingShellRoot 装配 + 全局背景 host + PagingShellHost 派发）；`GlassProfile` PAGING_BRIDGE 档（core:designsystem）；MainActivity 双壳派发消费 `pagingShellMode()` 内核 + `onSaveInstanceState`（`paging:*` 前缀）；`ElasticMath` 增量 `springSettleDurationSec` / `TIME_ORIGIN_SEC`（v1 只增不减）；门禁同步（landmarks 3 条 / dcl_guard R6 插件句柄边界）。**实施修正登记**：① ElasticRefreshGate 按互操作边界把「48dp 冻结交回」收敛为「可刷新页整体让位页面内 PullToRefreshBox」（语义不变：refreshable=true 刷新入口可见 / false 零网络，见 §8.4 与 ADR-018 0.2）；② FR-002「详情页回落旧壳」按 §6.4 权威矩阵落为「详情页留壳 + 横滑禁用 + 底栏常显」（O-7 过渡态行为差异，`pagingShellMode` 的 detailDepth 判定由壳内 §6.4 矩阵承担）。P5 真机灰度（帧率 AC-051~053 / 旋转恢复 AC-023 / RTL AC-016 / TalkBack AC-045）与 O-1 落点 A/B 待排期如实标注。 |
