# N-ANIM-001 · 过渡动画体系（横向全景平移与圆形揭示）

> 深渊工具 Abyss Tools · 软件规格说明书（新增能力）  
> 状态：**已实现（产品口径已被 `N-ANIM-002` 取代）** ｜ 优先级：**P2** ｜ 里程碑：**M5** ｜ 承载形态：**新增能力** ｜ 基线：**v0.12.4 / versionCode 173** ｜ 编制日期：**2026-12-10**

| 项 | 值 |
| --- | --- |
| 规格编号 | `N-ANIM-001` |
| 所属域 | 新增能力 |
| 承载形态 | 新增能力 |
| 当前状态 | 已实现（v0.12.6 / #227 合入；产品口径已被 `N-ANIM-002` 取代 —— 两种动效自动开启 + 换页零晃动 + 零飞行模块，实现资产由 N-ANIM-002 继承） |
| 优先级 / 里程碑 | P2 / M5 |
| 组织与基线 | 用户产品指令（2026-12-10）；v0.12.4 / versionCode 173 |
| 标签 | 过渡动画 · Shared Axis X · Circular Reveal · AnimatedContent · ViewAnimationUtils |

## 1. 目标与范围

两种高级 UI 过渡动画，原生 API 实现（零新第三方依赖）：

- **动画一 · 横向全景平移（Shared Axis X）**：底部导航 tab 切页时页面内容 1:1 横向扫过 —— 无缩放（Z 轴不变）、无纵向位移、无剧烈透明度变化，仅纯 X 轴位移；页面 A 滑走时页面 B 无缝紧跟（履带语义），方向随 tab 索引差（左移 tab → 新页自左扫入）。落地于**生效壳**（Compose 旧壳 `AbyssRoot` 的 `NavAction.TAB` 转场）；View 分页壳（`PAGING_BRIDGE_V1`，flag 关闭态）的 `FlatPageTransformer` 已是履带式纯平移（N-UI-004 §7.1 / DC-020 `FLAT_PARALLAX=0`），本规格零改动、仅作口径登记。
- **动画二 · 点击处圆形揭示（Circular Reveal）**：点击功能卡片（`GatedToolCard`）时，详情页内容以**点击位置**为圆心、半径 0 → 屏幕斜对角线的水波式扩散进入，内容伴随淡入；返回时逆向收缩回原点击点后再销毁。Compose 壳为生产链路（`Screen.Tool` 详情）；传统 View 体系以基建 + 标准范式落库（`ViewAnimationUtils.createCircularReveal` + 透明主题 + `rawX/rawY` 坐标传递），供后续 View 壳 / 透明 Activity 接入。

范围外：不改动 PUSH/POP 详情页滑动淡切语义（既有 N-UI-003 R04 it/8、it/12 视差保留）；不改插件卡容器变换链路（`PluginCard` → `PluginDetail` 的 sharedBounds 语义零变化，见 §3 FR-004 分派）；不改底栏液滴指示器物理（`AbyssLiquidMotion`）；不改拖动预览缩淡形变（N-UI-003 R05 v2 降级裁决保留）。

## 2. 现状锚点（v0.12.4 实测）

- `AbyssRoot.kt` TAB 转场（N-UI-003 R04）：`fadeIn + scaleIn(0.985) + slideInVertically(6dp)` —— **有缩放、有纵向位移**，非横向平移；`TabTransitionDip / tabScaleSpec / tabSlideSpec` 为其专属常量；
- `AbyssBackStack.selectTab(index)` 无方向记录 —— 转场无从得知扫动方向；
- `FlatPageTransformer`（分页壳）：`translationX = -position × width × (1 - FLAT_PARALLAX)`，`FLAT_PARALLAX=0` → 履带式无缝衔接 ✓；BNV `setCurrentItem(index, smooth)` ✓；VP2 手势滑动 ✓ —— 动画一 View 侧**已达标**；
- 容器变换基建（PR #223）：`SharedTransition.kt` + `AbyssSharedBoundsKeys.tool(id)`；`GatedToolCard` 挂来源键、`Screen.Tool` 详情页内容 Box 挂目标键（`AbyssRoot` L1458 `screen.sharedBoundsKey()`）；
- 全仓无 Circular Reveal 任何实现（`ViewAnimationUtils` / `Animatable` 圆形裁剪 0 命中）；`Theme.Abyss.Translucent` 透明主题已存在（`RestoreAliasActivity` 在用）；
- 动效纪律：业务代码零自写 `tween(`/`spring(`（`ui_token_lint` T3a/T3b 红线），一律 `MaterialTheme.motionScheme` 六 spec；基建常量先例 `ENTRANCE_STAGGER_STEP_MS`（`Motion.kt`）。

## 3. 功能需求

| 编号 | 需求描述（原子、可验证） |
|---|---|
| FR-001 | **TAB 横向全景平移**：`AbyssBackStack` 新增 `tabDirection: Int`（`selectTab` 时 = 目标索引 − 改栈前 `tabIndex`，进程恢复初值 0，不序列化）；`AbyssRoot` TAB 转场改为纯 X 轴位移 —— 目标页 `slideInHorizontally { dir × it }` + 轻 `fadeIn`（`fastEffectsSpec`，M3 SharedAxis 同款轻淡切，非剧烈透明度变化），旧页 `slideOutHorizontally { dir × −it }` + `fadeOut(fastEffectsSpec)`；两页位移 1:1 反向（任意时刻首尾相接，履带语义）；方向非零时**禁用** `scaleIn/scaleOut/slideIn/OutVertically`（无缩放、无纵向）；`tabDirection == 0`（进程恢复 / 同键重按）退既有轻淡切。spec 全取 `fastSpatialSpec`（位移）/ `fastEffectsSpec`（淡切），`TabTransitionDip / tabScaleSpec / tabSlideSpec` 常量及消费点删除。 |
| FR-002 | **动画一 View 壳口径登记（零改动）**：分页壳 `FlatPageTransformer` 履带式纯平移、`NavLinkController.setCurrentItem(pos, smooth=true)`、VP2 手势滑动均已有（N-UI-004 / DC-020），本规格不重复实现、不调整 token；`PAGING_BRIDGE_V1` flag 状态不变（默认关）。 |
| FR-003 | **圆形揭示基建（Compose）**：新增 `core/designsystem/component/CircularReveal.kt` —— ① `AbyssCircularRevealState`（`fraction: Float` 0..1 进度 + 圆心，`suspend expand(spec)/shrink(spec)` 由宿主协程驱动，`Animatable` 承载、协程取消即中断无泄漏）；② `Modifier.abyssCircularReveal(state, active)`：`active=false` / reducedMotion / Mono 档 / 缺圆心 → 原样返回（与 `abyssSharedBounds` 同款四重降级）；active 时 `drawWithContent` 圆形 `clipPath`（半径 = fraction × 斜对角线 `hypot(w,h)`，首帧 fraction=0 不绘制内容 → 零闪烁）+ 内容 alpha 随 fraction 淡入（`graphicsLayer` draw 阶段读值零重组）；③ `LocalCircularRevealOrigin`（`MutableState<Offset?>`，壳提供、null = 未接线零开销）；④ `Modifier.revealOriginCapture()`：passive 手势监听（`awaitEachGesture` + `awaitFirstDown(requireUnconsumed=false)`，不消费事件、不干扰 `clickable`/`pressScale`），down 点 + 卡片 `positionInRoot()` 写入 origin（root 坐标系）。spec 一律 `motionScheme`（`defaultSpatialSpec` 空间弹簧），零自写 tween/spring。 |
| FR-004 | **圆形揭示接入（功能卡 → 工具详情）**：`GatedToolCard` 容器挂 `revealOriginCapture()`（签名零改动，CompositionLocal 自动接线）；`AbyssRoot` NavHub 的 `onOpenTool` 链路：origin 已捕获 → 记录 reveal 会话（目标屏 `stateKey()` + 圆心）→ push `Screen.Tool`；转场分派 —— PUSH 目标为会话屏时 enter=`fadeIn(snap())`（新页立即接管，由 `abyssCircularReveal` 圆形扩散呈现）、exit=旧页 `fadeOut(defaultEffectsSpec)`（下层渐隐让位）；POP 旧页为会话屏时 enter=父页 `fadeIn(defaultEffectsSpec)`、exit=`ExitTransition.None`（旧页保留至上层收缩完毕）→「圆收缩露出下层父页」互补呈现。逆收缩：pop 后由壳 `LaunchedEffect` 驱动 `shrink()`（圆心不变 = 原点击点），收缩与父页淡入并行，转场结束旧页 dispose；页内返回箭头（`onBack = backStack.pop()`）与系统返回键同链路零特殊分支。**转场分派**：reveal 会话屏（`Screen.Tool`）push 期间不挂 sharedBounds 目标键（`abyssSharedBounds` 源键保留、无匹配自动零效果）；非 reveal 入口（仪表盘快捷卡 / WidgetStudio / 搜索外跳转 / 进程恢复 / origin 缺失）→ 既有滑动淡切 + 容器变换语义逐字不变；`PluginDetail` 链路零改动。 |
| FR-005 | **圆形揭示基建（View）**：新增 `core/designsystem/component/CircularRevealHelper.kt` —— `revealEnter(view, cx, cy, onEnd)`：`doOnPreDraw` 后 `ViewAnimationUtils.createCircularReveal(view, cx, cy, 0f, hypot(w,h))` 启动（目标渲染完成再启，避免闪烁）；`revealExit(view, cx, cy, onEnd)`：逆向收缩后回调（返回键先播逆动画再销毁页面）；生命周期安全：未 attach 视图直接回调不启动、detach 即 cancel（`addOnAttachStateChangeListener`）、listener 用弱引用视图不泄漏；时长 / 插值器常量随文件登记（`REVEAL_ENTER_DURATION_MS` / `REVEAL_EXIT_DURATION_MS`，`Motion.kt` 基建常量先例）。KDoc 内给完整 Activity A → B 范式：A 侧 `MotionEvent.rawX/rawY` 传 `Intent` extra、B 侧 `Theme.Abyss.Translucent` + 根视图绑定 reveal。**本 M1 无 View 生产消费方**（分页壳 tab 内容同为 Compose），作为用户规格明确要求的传统体系标准实现落库，后续 View 壳 / 透明 Activity 接入即用。 |

## 4. 契约与接口

- `AbyssBackStack.tabDirection: Int` —— `mutableStateOf` 运行时状态（不序列化；`selectTab` 改栈前计算，`restore` 初值 0）；`NavAction` 枚举零改动。
- `CircularReveal.kt` 公共面：`rememberAbyssCircularRevealState()` / `Modifier.abyssCircularReveal(state, active)` / `Modifier.revealOriginCapture()` / `LocalCircularRevealOrigin`；内部 `fraction` 语义 = 圆形覆盖比例（0 = 全隐，1 = 全显），半径恒取屏幕斜对角线（覆盖任何圆心位置）。
- `AbyssRoot` reveal 会话状态（壳内私有，不进公共 API）：目标屏键 + 圆心 + state 三件；会话起 = NavHub `onOpenTool` 且 origin 非空；会话终 = `selectTab` / push 非会话屏（含 `replace` ungated）/ pop 收缩完毕后下一次导航事件顺带清理 —— 转场存续期内不得提前摘 `active`（防 exit 内容闪现，§5）。
- `CircularRevealHelper.kt` 公共面：`revealEnter / revealExit(view, cx, cy, duration, onEnd)`，返回 `Animator?`（调用方可 cancel）；坐标为**视图本地坐标系**（Activity A → B 传屏坐标时由调用方换算，KDoc 范式载明）。
- 依赖：`core:designsystem` 新增 `implementation(libs.androidx.core.ktx)`（`ViewAnimationUtils` 所在，Compose ui 传递依赖显式化）；其余零新增。

## 5. 失败语义与边界

- reducedMotion（系统「移除动画」）：TAB 直切（既有首分支零改动）、reveal 修饰符原样返回（fraction 无效、页面全显）、PUSH/POP 回既有滑动淡切 / 直切 —— 零新增闪屏；
- Mono 档（ARC-012「不引入新动效」）：TAB 横移为既有转场档位替换（非新增装饰动效，Mono 档维持直落既有淡切语义 —— 转场 spec 与 `abyssSharedBounds` 同款裁决，Mono 时 reveal 分派不启用）；reveal 修饰符原样返回；
- origin 缺失 / `LocalCircularRevealOrigin` 未接线（分页壳 Fragment 独立组合树、预览）：capture 零开销、转场回既有 PUSH/POP 滑动淡切，无 reveal 会话；
- 会话竞态：reveal 收缩中（POP 转场存续）快速再 push 同屏 —— `expand()` 从当前 fraction 续跑（`Animatable.animateTo` 语义），无跳变；push 非会话屏 → 会话清理（exit 内容此时已非会话屏，无闪现面）；
- 窗口尺寸变化（折叠 / 旋转）：半径实时取 `size` 斜对角线（draw 阶段计算），fraction 语义不变，无需重算；圆心为组合时快照 —— 收缩末帧与原点击点存在布局漂移容差（用户可感知范围内诚实呈现，不做坐标追踪）；
- 范围外：不做「水波纹涟漪持续动画」（一次性揭示，不做循环装饰）；不接管 `PUSH`/`POP` 全局语义（仅会话屏两分支）；`AppManagerDetail` / `SettingsSection` / `AppearanceDetail` 等其余详情链路不接 reveal（后续按需扩展）。

## 6. 验收标准

| 编号 | 验收条件 |
|---|---|
| AC-001 | 静态：TAB 转场分支零 `scaleIn/scaleOut/slideInVertically/slideOutVertically` 调用；`TabTransitionDip / tabScaleSpec / tabSlideSpec / tabDipPx` 全仓无残留（规格与历史 release notes 除外）。 |
| AC-002 | 静态：`CircularReveal.kt` / `CircularRevealHelper.kt` 存在且公共面与 §4 契约一致；`ui_token_lint` 零新增白名单行（T3a/T3b 零命中）；`core:designsystem` 依赖增量仅 `androidx-core-ktx`。 |
| AC-003 | 真机：功能页（含搜索结果行）点击卡片 → 详情页以点击点为圆心水波式圆形扩散进入、内容伴随淡入；系统返回键与页内返回箭头均先逆收缩回原点击点、父页淡入接管，无全屏闪现帧。 |
| AC-004 | 真机：底栏四 tab 点按 / 拖动吸附 / rail 点按（≥600dp）—— 页面纯横向扫过，方向随索引差（右 tab 新页自右入、左 tab 自左入），无缩放无纵向位移，两页首尾相接；同 tab 重按与进程恢复零位移淡切。 |
| AC-005 | 真机：无障碍「移除动画」/ Mono 档 —— TAB 与 reveal 全部退直切或既有淡切，无新增闪屏、无半透明残影；插件卡 → 插件详情容器变换回归不变。 |
| AC-006 | CI：`Build & Test` + 全部 Python 门禁绿（`spec_lint` 编号登记一致、`ui_token_lint` / `ui_contrast_lint` 零新增豁免）。 |

## 7. 依赖与风险

**依赖**

- `N-UI-003`（TAB 转场现状与 `AbyssBackStack` 运行时动作语义）、`N-UI-002` §4.4（motionScheme 六 spec 归口）、过渡动画优化 PR #223（`SharedTransition.kt` 基建 —— FR-004 分派以其为前提）、`N-UI-004` / `DC-020`（分页壳履带式平移口径）、`FEAT-039`（GatedToolCard 门禁裁决链）。

**风险**

- `AnimatedContent` 转场时长（弹簧估算）与 reveal `Animatable` 完整收敛时长不同步 → PUSH 侧旧页由 `fadeOut` 弹簧兜底（时长同族）、POP 侧 `ExitTransition.None` 保留旧页至转场结束（收缩被 dispose 截断时页面已 fraction≈0，无可见跳变）；
- 圆形 `clipPath` 每帧重设半径的 draw 开销 → 单层 clip（GPU 操作），`fraction` 经 `Animatable.value` 状态驱动仅 invalidate 绘制层（零重组），120fps 机型按 `fastSpatialSpec/defaultSpatialSpec` 弹簧收敛时长 <600ms，不构成持续负载；
- passive 手势监听与 `clickable` 并存 → `awaitFirstDown(requireUnconsumed=false)` 不消费事件，手势竞技场语义不变（滚动 / 涟漪 / 按压缩放零干扰）。

## 8. 变更记录

| 版本 | 日期 | 说明 |
|---|---|---|
| 0.1 | 2026-12-10 | 用户产品指令新建：动画一 TAB 横向全景平移（FR-001/002，View 壳口径登记零改动）、动画二圆形揭示（FR-003 Compose 基建 / FR-004 功能卡接入 / FR-005 View 基建与标准范式）。 |
