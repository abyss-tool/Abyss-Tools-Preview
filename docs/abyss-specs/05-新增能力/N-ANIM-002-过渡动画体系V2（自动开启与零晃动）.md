# N-ANIM-002 · 过渡动画体系 V2（双动效自动开启 · 换页零晃动 · 零飞行模块）

> 深渊工具 Abyss Tools · 软件规格说明书（新增能力）
> 状态：**已批准（实现待落库）**（用户产品指令 2026-12-10 追加：「两个动效自动开启」+「换页面很晃、有模块飞过去，解决一下，不要了」）｜ 优先级：**P1** ｜ 里程碑：**M5** ｜ 承载形态：**新增能力（取代 `N-ANIM-001` 的产品口径）** ｜ 基线：**v0.12.4 / versionCode 173** ｜ 编制日期：**2026-12-10**

| 项 | 值 |
| --- | --- |
| 规格编号 | `N-ANIM-002` |
| 所属域 | 05-新增能力 |
| 承载形态 | 新增能力（动效体系收口规格） |
| 当前状态 | 已批准（实现待落库；用户产品指令 2026-12-10 追加：两个动效自动开启 + 换页零晃动 + 零飞行模块） |
| 优先级 / 里程碑 | P1 / M5（用户产品指令，较 `N-ANIM-001` 的 P2 提级） |
| 组织与基线 | 用户产品指令（2026-12-10）；`github.com/abyss-tool` 组织 21 仓库调研；主仓 `main` 快照 v0.12.4 / 173 |
| 关联规格 | `N-ANIM-001`（被取代）、`N-UI-003`、`N-UI-004`、`DC-020`、`ADR-018`、`ARC-004`、`ARC-006`、`ARC-012`、`N-UPD-002`、`QA-008`、`AGENTS.md` |
| 标签 | Shared Axis X · Circular Reveal · 自动开启 · 零晃动 · 共享元素下线 · motionScheme · fail-closed |

---

## 0. 决策摘要（给产品 / 开发 / 测试的一页）

**结论**：换页动效收敛为 **2 种 + 1 种兜底**，安装即生效、无需任何设置项；其余一切会造成「晃」或「模块飞过去」的视觉效果，从换页链路整体下线。

| 用户诉求 | 本规格裁决 |
| --- | --- |
| 增加全景平移 / X 轴共享轴过渡 | **采用**：顶层四 tab 切换 = Horizontal Pan（Material Shared Axis X），新旧页 1:1 反向纯 X 位移，无缩放、无纵向位移、无景深、无旋转 |
| 增加径向揭示 / 无界圆形揭示 | **采用**：卡片 → 详情 = Circular Reveal（点击点为圆心、半径 0 → 屏幕斜对角线），返回逆收缩回原点 |
| 两个动效自动开启 | **采用**：编译期默认 `FULL`，装配期自动接线，不新增用户开关、不挂 `PAGING_BRIDGE_V1`、不读偏好存储；仅系统无障碍 / Mono / SafeMode / LowRam 自动降级为直切，设置恢复后自动回到 `FULL` |
| 换页面很晃 | **下线**：PUSH/POP 视差位移（it/8、−it/12）、TAB 缩放 + 6dp 纵向位移、转场底色 alpha 呼吸、拖动预览缩淡形变、边界倾斜、换页期背景视差 |
| 有模块飞过去，不要了 | **下线**：`SharedTransitionScope` / `abyssSharedBounds` / `sharedBoundsKey()` 全链路（即 Material Container Transform / 共享元素容器变换）。**明确不采用 Container Transform** |

**与 `N-ANIM-001` 的关系**：`N-ANIM-001`（2026-12-10 早批）已把两种动效的 Compose 基建落库（TAB 纯横移、圆形揭示、View 侧 Helper），本规格**继承其实现资产并收紧产品口径**；其 §1「范围外：不改插件卡容器变换链路」「不改 PUSH/POP 滑动淡切语义」两条被用户新指令推翻，以本规格 §4 为准。`N-ANIM-001` 状态改为「已被 `N-ANIM-002` 取代」，其 AC-001/002 并入本规格 AC 集。

**关键数字**：2 种动效、0 个新增第三方依赖、0 个用户开关、1 个动效策略单点（`AbyssMotionMode`）、6 类换页晃动源下线、1 套新增静态门禁（换页链路零禁用符号）。

---

## 1. 目标与范围

### 1.1 范围内

- 两种动效的 **默认自动启用**与运行期自动降级 / 自动恢复；
- 换页链路的「去晃动、去飞行模块」根治，含旧壳（Compose `AbyssRoot`）与过渡壳（`app/ui/paging/**`）双路径；
- 动效语义、参数来源、路由分派、生命周期与失败语义的单一事实源；
- 静态门禁、真机验收、灰度熔断、文档与追溯登记。

### 1.2 范围外

- 不改动 `AbyssBackStack` 的 `serialize()/restore()` token、四 tab 子栈模型、`Screen` 类型与路由分支（`ARC-004` FR-005 继续适用）；
- 不改动插件 ABI（`HOST_APIv1`）、`ServiceRegistry` 手动 DI、发布仓三件套与数据补丁链；
- 不改动玻璃采样单点、液态玻璃底栏液滴物理与 ≥600dp `NavigationSuiteScaffold` 布局；
- 不改动页内按压反馈 `pressScale`、卡片错峰入场 `entranceStagger`（非换页链路，但须满足 §4 FR-006「换页帧零缩放」）；
- 不引入 `navigation-compose`、`material-motion-compose`、Hilt 等任何新依赖（`AGENTS.md` §6）。

### 1.3 术语与规范口径

| 用户术语 | 英文 / Material 官方术语 | 本规格结论 |
| --- | --- | --- |
| 全景平移 / X 轴共享轴过渡 | Horizontal Pan / **Shared Axis X** | 采用：平级导航（四 tab）专用 |
| 径向揭示 / 无界圆形揭示 | **Circular Reveal** / Radial Expand | 采用：卡片 → 详情专用；「无界」解释为半径取宿主斜对角线，任意圆心均可覆盖全屏 |
| 从图标无缝放大变成新页面 | **Container Transform** | **不采用**：即现状 `sharedBounds` 容器变换，是「模块飞过去」的唯一来源，全链路下线 |
| — | Shared Element / `sharedBounds` | 同上，下线 |
| — | Fade Through / Shared Axis Z | 不引入（不做缩放与纵深） |

> 参数纪律：Material 侧常见 300ms / 标准曲线等数值**不落地为字面量**。本仓一律由 `MaterialTheme.motionScheme` 六档 spec 供给（`ARC-006` / `ui_token_lint` T3a、T3b）；View 侧由 `DC-020.PagingMotionTokens` 冻结字段供给。

---

## 2. 现状锚点（2026-12-10 组织克隆调研实测）

### 2.1 组织与仓库口径

`https://github.com/abyss-tool` 是 **GitHub 组织页，不是 git 仓库**，`git clone https://github.com/abyss-tool` 不可用。等价调研方式：REST API 枚举 21 个公开仓库 → 逐仓浅克隆 / codeload 快照（附录 A 给出可复现脚本）。本次已落盘主仓 `main` 全量快照（1202 文件：`app` 52 / `core` 284 / `feature` 272 / `docs` 500 / `vendor` 30 / `tools` 33 / `plugin-sdk` 11），21 仓元数据清单见附录 A。

### 2.2 代码锚点（行号基于本次 `main` 快照，实施时以符号名为准）

| 事实 | 位置 |
| --- | --- |
| TAB 已实现 1:1 纯 X 平移（`tabDirection`、`tabSweepSpec`）、旧 R04 缩放档已在旧壳下线 | `app/.../ui/AbyssRoot.kt` L271-278、L943-945、L1505-1516 |
| 圆形揭示基建已落库：`AbyssCircularRevealState`、`abyssCircularReveal`、`revealOriginCapture`、View 侧 `CircularRevealHelper` | `core/designsystem/.../component/CircularReveal.kt`、`CircularRevealHelper.kt` |
| 揭示会话与转场分派已接线（NavHub `onOpenTool` 建会话，PUSH `snap()` / POP `ExitTransition.None`） | `AbyssRoot.kt` L691-728、L990-1002、L1460-1498、L1570-1576 |
| **共享元素容器变换仍在线**（= 模块飞过去） | `SharedTransition.kt` 全文件；`AbyssRoot.kt` L235-239、L1450-1452、L1562-1563、L1578-1579；`PrivilegeChip.kt` L280；`feature/plugins/.../PluginScreens.kt` L566 |
| **PUSH/POP 视差滑屏仍在线**（it/8、−it/12 + 淡切） | `AbyssRoot.kt` L1484-1485、L1496-1497；`PagingTabContent.kt` L245-249 |
| **过渡壳 TAB 分支仍有缩放 + 6dp 纵向位移**（`N-ANIM-001` AC-001 要求全仓清零，此处残留） | `PagingTabContent.kt` L233-235、L250-259、L288 |
| **转场底色 alpha 呼吸**（0 ↔ 0.55 / 1.0 随 fade 渐变，整屏明暗变化） | `AbyssRoot.kt` L1541-1549、L1585-1593 |
| 拖动预览缩淡形变（`NavDragState` → `graphicsLayer`）、边界倾斜 1.5°、背景视差 | `AbyssRoot.kt` L1610-1622、L1681+；`AbyssEdgeEffectFactory.kt` L47/L114；`AnimatedBackgroundLayer.kt` L109 |
| View 分页壳 `FlatPageTransformer` 已是 1:1 履带式纯平移，且为唯一 PageTransformer（AC-013） | `FlatPageTransformer.kt` L17-33；`PagingShellRoot.kt` L165 |
| `PAGING_BRIDGE_V1 = false`（过渡壳灰度默认关）；动效降级闸 `motionEnabled` 已含 reducedMotion / Mono / SafeMode / LowRam / View animator scale | `PagingShellFlags.kt` L18；`PagingShellRoot.kt` L270-289 |
| `DC-020` v1 冻结 `FLAT_PARALLAX=0` / `FLAT_ALPHA=1` / `FLAT_SCALE=1` / `FLAT_TRANSLATION_Z=0` / `FLING_MOMENTUM_ENABLED=false` | `core/common/.../PagingMotionTokens.kt` L25-31；`DC-020` §6 |
| `rememberReducedMotion()` 用 `remember {}` 进程内缓存，系统设置运行中改变不会自动刷新 | `core/designsystem/.../component/Motion.kt` L67-77 |

### 2.3 症状归因

| 用户描述 | 根因 | 归属 |
| --- | --- | --- |
| 「有模块飞过去」 | 卡片 / 图标经 `sharedBounds` 与详情页同 key 匹配，push/pop 期间 bounds 空间连续 → 卡片被拉伸成整页（Container Transform）。插件卡、工具卡、仪表盘入口均可能命中 | 唯一根因，FR-005 |
| 「换页面很晃」① | PUSH/POP 视差滑屏：新旧页以不同比例横移（it/8 对 −it/12）并叠加淡入淡出，页面内容相对滑动 | FR-006 |
| ② | TAB 分支 `scaleIn(0.985)` + `slideInVertically(6dp)`：整页缩放 + 上下颠簸（过渡壳残留） | FR-006 / FR-007 |
| ③ | 转场底色 `animateFloatAsState` 0 → 0.55/1.0 → 0：背景平面激活时整屏明暗呼吸，与页面透明化叠加成「闪一下」 | FR-006 |
| ④ | 拖动预览缩淡形变（draw 阶段 scale/alpha）与落点吸附后的正式转场两套视觉接力 | FR-006 |
| ⑤ | 边界弹性倾斜 1.5°、背景视差随页面切换位移 | FR-006（P1 降幅） |
| ⑥ | 双壳口径不一致：旧壳已纯 X，过渡壳仍缩放+纵向，flag 一旦开启即复发 | FR-007 |

---

## 3. 设计总览

### 3.1 动效矩阵（唯一分派表）

| 触发路径 | 动效 | 进入 | 退出 | 备注 |
| --- | --- | --- | --- | --- |
| 四 tab 点按 / 拖动吸附 / rail 点按 | **Shared Axis X**（Horizontal Pan） | `slideInHorizontally(fastSpatialSpec) { sweep * it }` + 轻 `fadeIn` | `slideOutHorizontally(fastSpatialSpec) { sweep * -it }` + 轻 `fadeOut` | 1:1 反向、首尾相接；`sweep = tabDirection ∈ {-1,0,+1}` |
| 功能卡 / 插件卡 → 详情 | **Circular Reveal** | 目标页 `fadeIn(snap())` 立即接管，内容由 `abyssCircularReveal` 圆形扩散 + alpha 淡入 | 旧页 `fadeOut(defaultEffectsSpec)` | 圆心 = 点击点（root 坐标系） |
| 会话屏返回（页内箭头 / 系统返回键） | **Circular Reveal 逆收缩** | 父页 `fadeIn(defaultEffectsSpec)` | `ExitTransition.None`（旧页保留至收缩完毕） | 圆心不变，收缩与父页淡入并行 |
| 其它 PUSH/POP（仪表盘快捷卡、搜索、WidgetStudio、外部入口、DeepLink、门禁 ungated replace） | **直切**（静止切换） | `EnterTransition.None` | `ExitTransition.None` | 无位移、无缩放、无淡变；origin 缺失即不建会话 |
| 同 tab 重按 / 进程恢复 | **直切** | `EnterTransition.None` | `ExitTransition.None` | `sweep == 0`，零幽灵扫动 |
| 任一降级档（`REDUCED`） | **全直切** | `EnterTransition.None` | `ExitTransition.None` | 见 §4 FR-002 |
| 系统 Activity 跳转（设置页、安装器、分享 chooser） | 平台默认 | — | — | 不在壳内，本规格不改 |

**互斥约束**：TAB 与 reveal 不得同时生效；reveal 会话屏不参与任何横移；横移期间不启动 reveal。

### 3.2 三条硬约束

1. **单轴**：换页位移只允许 X 轴；Y / Z / rotation / scale 全链路恒等。
2. **零跨页共享**：任何 UI 元素不得跨页面保持 bounds 连续性（无 `sharedBounds`、无 `SharedTransitionScope`、无 `ActivityOptions.makeSceneTransitionAnimation`）。
3. **零额外自由度**：换页期间除「1:1 平移」或「圆形裁剪」外，不允许整屏 alpha 呼吸、位移、缩放、倾斜、视差。

### 3.3 架构分层

```
MainActivity / setContent
  └─ AbyssRoot（或 PagingShellRoot 过渡壳）
       ├─ AbyssMotionMode（core:designsystem，单点策略：FULL / REDUCED）
       ├─ AbyssBackStack.tabDirection（运行时，不序列化）
       ├─ LocalCircularRevealOrigin + AbyssCircularRevealState（会话，不序列化）
       └─ AnimatedContent（唯一转场分派点）
            └─ 页面槽：abyssCircularReveal（仅会话屏） → composeScreen(screen)
                 （删除 SharedTransitionScope / sharedBounds 层）
```

数值来源：`MaterialTheme.motionScheme`（Compose）与 `DC-020.PagingMotionTokens`（View）双单一事实源；`MotionPolicy` 只做开关，**不提供第二套数值**（`DC-020` §4 红线）。

---

## 4. 功能需求

| 编号 | 需求描述（原子、可验证） |
| --- | --- |
| FR-001 | **自动开启**：`AbyssMotionMode` 编译期默认 `FULL`；`AbyssRoot` / `PagingTabContent` 装配期自动提供 `LocalAbyssMotionMode`、`LocalCircularRevealOrigin`、reveal state、`tabDirection`，无用户设置项、无 `SharedPreferences` 键、无首次引导询问、不挂 `PAGING_BRIDGE_V1`。新装与覆盖升级用户零配置即见两种动效。 |
| FR-002 | **自动降级与自动恢复**：`mode = REDUCED` 当且仅当命中系统「移除动画」/ 开发者动画时长缩放 = 0、Mono 档（`ARC-012`）、`RenderSafeMode` 断路器、LowRam 设备、View 侧 animator scale = 0 任一；`REDUCED` 下全部换页直切（`EnterTransition.None togetherWith ExitTransition.None`），reveal 修饰符原样返回、TAB 零位移。系统设置在运行中改变须在 `ON_RESUME` 重读并自动切回 `FULL`（修正 `rememberReducedMotion()` 的 `remember {}` 进程内缓存），读取失败 fail-open 保留动效（沿用 `Motion.kt` 既有裁决）。 |
| FR-003 | **Shared Axis X 规格**：TAB 转场为纯 X 位移，新旧页 1:1 反向、`fastSpatialSpec<IntOffset>()` 驱动，轻淡切用 `fastEffectsSpec/defaultEffectsSpec`；`sweep == 0` 直切；禁用 `scaleIn/scaleOut/slideInVertically/slideOutVertically`、`translationZ`、`rotation`；`TabTransitionDip / tabScaleSpec / tabSlideSpec / tabDipPx` 全仓零残留（含过渡壳）。View 壳 `FlatPageTransformer` 保持唯一且 `FLAT_PARALLAX=0`（1:1 履带语义），`setCurrentItem(pos, smooth=true)` 与 VP2 手势滑动口径不变。 |
| FR-004 | **Circular Reveal 规格**：所有「卡片 → 详情」入口统一捕获圆心（`revealOriginCapture()` 挂功能卡与插件卡；`LocalCircularRevealOrigin` 由壳提供），会话 = 目标屏 `stateKey()` + 圆心；`expand/shrink` 由 `Animatable` + `defaultSpatialSpec<Float>()` 驱动；半径 = `fraction × hypot(w,h)`（无界覆盖）；`fraction=0` 首帧不绘制内容（零闪烁）；四重降级（active / REDUCED / Mono / 未接线）原样返回；窗口尺寸变化按 draw 期实时尺寸计算，圆心为会话快照不追踪布局漂移。 |
| FR-005 | **零飞行模块（Container Transform 下线）**：删除 `SharedTransitionScope`、`LocalSharedTransitionScope`、`LocalNavAnimatedVisibilityScope`、`Screen.sharedBoundsKey()`、`abyssSharedBounds()` 全部消费点；`SharedTransition.kt` 先降级为 no-op 保留一个发布版本、随后删除；`AbyssSharedBoundsKeys` 全仓零引用。卡片 → 详情的视觉连续性由 FR-004 圆形揭示承接，不得出现任何跨页元素飞行 / 拉伸 / 形变。 |
| FR-006 | **零晃动（换页链路）**：① 删除 PUSH/POP 视差 `it / 8`、`-it / 12` 分支，非会话 PUSH/POP 一律直切；② 删除过渡壳 TAB 的 `scaleIn(0.985f)` + `slideInVertically(6dp)`；③ 转场防叠影底色改为**恒定值 + `snap()` 切换**（`!transitionRunning → 0`、`backdropActive → 0.55`、`else → 1f`，但去掉 `animateFloatAsState` 的渐变），消除整屏明暗呼吸；④ 拖动预览层去掉缩淡形变，仅保留与正式 TAB 同构的纯 X 位移（或整体下线，落点提交统一走 Shared Axis X）；⑤ 换页期间冻结背景视差（`AnimatedBackgroundLayer` 的 `translationX` 在 `transition.isRunning` 时不更新）；⑥ `ELASTIC_EDGE_TILT_DEG` 默认由 1.5f 调为 0f（合法区间内调整，同步 `DC-020` §2/单测/`N-UI-004` §9/`QA-008`），边界弹性位移保留但换页期禁用。 |
| FR-007 | **双壳一致**：旧壳（flag 关，生产链路）与过渡壳（flag 开）使用同一张 §3.1 分派表；`PagingTabContent.kt` TAB 分支改为直切或纯 X 1:1（跨 tab 由 VP2 `FlatPageTransformer` 承担，两套转场不得同时可见触发）；`PAGING_BRIDGE_V1` 保持灰度默认关且**与动效解耦**——动效自动开启不依赖该 flag，flag 开启后也不得引入任何缩放 / 纵向 / 视差。 |
| FR-008 | **参数单一事实源**：业务与壳代码零自写 `tween(` / `spring(` / 硬编码时长；全部取 `motionScheme` 六档 spec；View 侧只取 `PagingMotionTokens` 冻结字段；`ui_token_lint` T3a/T3b/T3c/T3d 零新增白名单行。新增 `LocalAbyssMotionMode` 只表达开关，不携带数值。 |
| FR-009 | **状态与生命周期**：`tabDirection`、reveal 会话（key / origin / fraction）均为运行时状态，不进 `rememberSaveable`；进程恢复首帧 `sweep=0`、无会话、直切；快速连点 / 收缩中再 push 同屏时 `expand()` 从当前 fraction 续跑（`Animatable.animateTo`），无跳变；push 非会话屏 / selectTab 时 `reset()` 清会话；`ON_STOP` / dispose 时协程取消即中断，零泄漏。 |
| FR-010 | **可观测与熔断**：`DiagnosticsLog` 记录 `mode` 切换（含原因）、reveal 会话建立 / 丢弃、降级命中，不采集坐标与用户数据；发布侧远程 `motion_kill_switch`（走 `N-UPD-002` 灰度配置，默认 false）仅用于 P0 熔断：命中 → 全量 `REDUCED`，不回滚 APK；配置缺失 / 非法 / 签名不符 → fail-closed 保持编译期默认 `FULL` 并记诊断，绝不猜测。 |
| FR-011 | **文档与门禁登记**：`SPEC-INDEX.md` 登记 `N-ANIM-002`（总数 +1）、`N-ANIM-001` 状态改「已被取代」；`QA-008` 增 FR↔AC 追溯行；`landmarks.txt` 删 `SharedTransition` / `AbyssSharedBoundsKeys` 地标、增 `AbyssMotionMode` / `MotionPolicy` 地标；新增 `tools/motion_transition_lint.py` 静态扫描（§5.3）；`ui_token_lint.py` 增 T3e 换页链路禁用符号规则；release notes 记「两种过渡动画默认开启；移除共享元素容器变换与页面切换晃动」。 |

> 纪律：每条 FR 至少被一条 AC 或一个自动化用例覆盖（`SRS-005`）；实施按 §8 WBS 小步提交，Conventional commits + 中文描述（`AGENTS.md`）。

---

## 5. 契约与接口

### 5.1 新增公共面

```kotlin
// core/designsystem/src/main/kotlin/com/abyss/tools/core/designsystem/motion/MotionPolicy.kt
package com.abyss.tools.core.designsystem.motion

/** 换页动效唯一开关。FULL = 两种动效自动生效；REDUCED = 全直切。 */
enum class AbyssMotionMode { FULL, REDUCED }

/** 编译期默认：自动开启，无用户开关、无偏好存储、不挂灰度 flag。 */
object AbyssMotionDefaults {
    const val AUTO_ENABLE: Boolean = true
    const val EXPOSE_USER_SWITCH: Boolean = false
}

val LocalAbyssMotionMode = compositionLocalOf { AbyssMotionMode.FULL }

/**
 * 装配期单点判定：reducedMotion / Mono / RenderSafeMode / LowRam /
 * View animator scale / 远程 kill-switch。ON_RESUME 重读系统设置，
 * 读取异常 fail-open 保留动效（与 Motion.rememberReducedMotion 同款裁决）。
 */
@Composable
fun rememberAbyssMotionMode(): AbyssMotionMode
```

### 5.2 转场分派（实施伪代码，替换 `AbyssRoot.kt` L1468-1520 与 `PagingTabContent.kt` L239-262）

```kotlin
val mode = LocalAbyssMotionMode.current
AnimatedContent(
    targetState = backStack.current,
    transitionSpec = {
        if (mode == AbyssMotionMode.REDUCED) {
            EnterTransition.None togetherWith ExitTransition.None
        } else when (backStack.lastAction) {

            NavAction.TAB -> {
                val sweep = backStack.tabDirection
                if (sweep == 0) {
                    EnterTransition.None togetherWith ExitTransition.None
                } else {
                    (slideInHorizontally(tabSweepSpec) { sweep * it } +
                        fadeIn(screenFadeSpec)) togetherWith
                        (slideOutHorizontally(tabSweepSpec) { sweep * -it } +
                            fadeOut(screenFadeFastSpec))
                }
            }

            NavAction.PUSH -> if (revealSession && targetState.stateKey() == revealKey) {
                // 圆形扩散由内容槽 abyssCircularReveal 呈现，壳层零位移零缩放
                fadeIn(animationSpec = snap()) togetherWith fadeOut(screenFadeSpec)
            } else {
                EnterTransition.None togetherWith ExitTransition.None   // 非卡片入口：直切
            }

            NavAction.POP -> if (revealSession && initialState.stateKey() == revealKey) {
                fadeIn(screenFadeSpec) togetherWith ExitTransition.None  // 逆收缩露出父页
            } else {
                EnterTransition.None togetherWith ExitTransition.None
            }
        }
    },
) { screen ->
    // 页面槽：只允许圆形揭示裁剪；不再有 SharedTransitionScope / sharedBounds
    Box(Modifier.fillMaxSize()
        .abyssCircularReveal(state = revealState, active = revealSession && screen.stateKey() == revealKey)
        .then(staticTransitionBackground(...))   // 恒定底色，snap 切换，见 FR-006③
    ) { composeScreen(screen) }
}
```

### 5.3 静态门禁规则（新增 `tools/motion_transition_lint.py`）

| 规则 | 扫描范围 | 禁用符号 / 模式 | 判定 |
| --- | --- | --- | --- |
| M1 | `app/**/ui/AbyssRoot.kt`、`app/**/ui/paging/PagingTabContent.kt`、`core/designsystem/**/component/**` | `abyssSharedBounds`、`sharedBounds(`、`SharedTransitionScope`、`sharedBoundsKey`、`AbyssSharedBoundsKeys` | 命中即失败 |
| M2 | 同上 | `scaleIn(`、`scaleOut(`、`slideInVertically(`、`slideOutVertically(`、`TabTransitionDip`、`it / 8`、`-it / 12`、`rotation` | 命中即失败（页内组件文件白名单化，白名单须带过期版本） |
| M3 | 同上 | `animateFloatAsState` 用于 `transitionOverlayAlpha` | 必须为 `snap()` / 常量 |
| M4 | 全仓 | 自写 `tween(` / `spring(` / 硬编码时长 | 由既有 `ui_token_lint` T3a~T3d 拦截，本规则只做二次断言 |
| M5 | `PagingShellFlags.kt` | 动效开关与 `PAGING_BRIDGE_V1` 耦合 | 动效代码零引用该 flag |

### 5.4 公共面变更清单

| 类型 | 符号 / 文件 | 处置 |
| --- | --- | --- |
| 新增 | `AbyssMotionMode` / `AbyssMotionDefaults` / `LocalAbyssMotionMode` / `rememberAbyssMotionMode()` | `core:designsystem` motion 包 |
| 新增 | `tools/motion_transition_lint.py` | 仓库门禁 |
| 保留 | `AbyssCircularRevealState` / `abyssCircularReveal` / `revealOriginCapture` / `LocalCircularRevealOrigin` / `CircularRevealHelper` | `N-ANIM-001` 资产原样继承；`revealOriginCapture` 扩展至插件卡 |
| 保留 | `AbyssBackStack.tabDirection` / `FlatPageTransformer` / `PagingMotionTokens` 冻结字段 | 口径不变 |
| 降级 → 删除 | `SharedTransition.kt` 全文件、`AbyssSharedBoundsKeys`、`Screen.sharedBoundsKey()` | 先 no-op 一代，再删除（可回滚，§8） |
| 删除 | `TabTransitionDip` / `tabScaleSpec` / `tabSlideSpec` / `tabDipPx` | 含过渡壳残留（合入 `N-ANIM-001` AC-001） |
| 不动 | `pressScale` / `entranceStagger` / `AbyssLiquidMotion` / `NavDragState` 数据结构 | 页内反馈保留；仅约束换页帧（FR-006） |

---

## 6. 失败语义与边界

| 场景 | 语义 |
| --- | --- |
| 系统「移除动画」/ 动画时长缩放 = 0 | `REDUCED` 全直切；TAB 无位移、reveal 无裁剪、PUSH/POP 无淡变；零半透明残影、零闪屏 |
| Mono 档 / `RenderSafeMode` / LowRam | 同上（`ARC-012`「不引入新动效」、`DC-020` §5 一致） |
| 系统设置运行中恢复动画 | `ON_RESUME` 重读 → 自动回 `FULL`，无需重启 Activity、无需用户操作 |
| 远程 kill-switch 命中 / 配置异常 | 命中 → `REDUCED`；缺失 / 非法 / 签名不符 → 保持编译期 `FULL` + 诊断日志，fail-closed 不猜测 |
| `LocalCircularRevealOrigin` 未接线（预览、分页壳独立组合树、进程恢复） | capture 零开销、不建会话、回直切；无 reveal、无幽灵圆心 |
| 圆心越界 / NaN / fraction 越界 | 丢弃会话并直切；`fraction` 强制 `coerceIn(0f,1f)`；不抛异常 |
| 窗口折叠 / 旋转 / 分屏 | 半径按 draw 期 `size` 斜对角线实时计算；圆心为会话快照，允许可感知范围内的布局漂移容差，不做坐标追踪（与 `N-ANIM-001` §5 一致） |
| 快速连点 / 收缩中再 push 同屏 | `expand()` 从当前 fraction 续跑；`reset()` 仅在离开会话屏时执行；无跳变、无双动画叠加 |
| 搜索 / DeepLink / 桌面快捷方式 / WidgetStudio / 仪表盘快捷卡 | 无圆心 → 直切；不得回退到共享元素或视差滑动 |
| 插件卡 → 插件详情 | 接 reveal（FR-004），不再走容器变换；`PluginDetail` 路由与 ABI 零改动 |
| 跨壳（flag 开 / 关） | 同一分派表；flag 切换不得造成动效有无变化（只造成承载形态变化） |
| 系统 Activity 跳转 | 平台默认转场，不改（`overridePendingTransition` 零新增） |
| 数据契约 | 本规格不写 `version.json` / `patches.json` / `plugins.json`，不参与 detached 签名与补丁链 |

---

## 7. 验收标准

| 编号 | 验收条件 | 方法 |
| --- | --- | --- |
| AC-001 | 静态：`motion_transition_lint` M1~M5 全绿；全仓零 `abyssSharedBounds` / `sharedBounds(` / `SharedTransitionScope` / `AbyssSharedBoundsKeys` / `TabTransitionDip` / `tabScaleSpec` / `tabSlideSpec` 残留（规格与历史 release notes 除外） | CI 脚本 + 代码走查 |
| AC-002 | 静态：`ui_token_lint` 零新增白名单行；`gradle` 依赖清单零新增坐标；`spec_lint` 通过（`N-ANIM-002` 已在 `SPEC-INDEX` 登记、头部三字段齐备、正文登记编号） | `bash tools/local_gate.sh --jvm` |
| AC-003 | 自动开启：全新安装 / 覆盖升级 / 清数据后首次启动，**无任何设置动作**，点按底栏即见 1:1 横移、点功能卡即见点击点圆形揭示；`SharedPreferences` 无新增动效键、UI 无动效开关 | 真机 + 静态扫描 |
| AC-004 | 自动降级/恢复：开启系统「移除动画」→ 所有换页直切；不重启 App 关闭该设置 → 回前台自动恢复两种动效；Mono / SafeMode / LowRam 档同验 | 真机（Android 15 / 16 各一台） |
| AC-005 | 真机·零飞行：慢放 240fps 录屏逐帧检查功能卡 / 插件卡 / 仪表盘入口 / 搜索入口 / 返回全流程，**任意帧无跨页元素移动、拉伸、缩放、飞块**；插件详情与工具详情视觉连续性由圆形揭示承接 | 逐帧走查 |
| AC-006 | 真机·零晃动：TAB / PUSH / POP / 拖动吸附 / rail 点按全流程，任意帧无 Y 位移、无缩放、无旋转、无 Z 景深、无整屏 alpha 呼吸、无背景视差位移；两页横移期间首尾像素级相接 | 逐帧走查 + 像素比对 |
| AC-007 | 真机：TAB 方向随索引差（右 tab 新页自右入、左 tab 自左入）；同 tab 重按 / 进程恢复零位移直切；reveal 圆心与点击点一致、返回逆收缩回原点、无全屏闪现帧 | 真机 |
| AC-008 | 双壳一致：`PAGING_BRIDGE_V1` 关（默认）与开（灰度）两态，动效矩阵逐条一致；`FlatPageTransformer` 仍为唯一 PageTransformer（AC-013）；`PagingTabContent` 无缩放 / 纵向位移 | 真机 + 静态 |
| AC-009 | 生命周期：快速连点、收缩中再进同页、旋转 / 折叠 / 分屏、锁屏回前台、进程重建 → 无跳变、无幽灵动效、无 NPE / 泄漏；`tabDirection` 与 reveal 会话不进 Bundle | 单测 + 真机 |
| AC-010 | 性能：TAB 切页掉帧 ≤1 帧、reveal ≤2 帧；p95 帧时间 <16.7ms（60Hz）/ <8.3ms（120Hz）；圆形 `clipPath` 单层 GPU 操作、零重组；冷启与内存相对基线无回归（`QA-007` 口径） | Perfetto / GPU 呈现模式 |
| AC-011 | 无障碍与兼容：系统大字体、RTL、≥600dp rail、26~30 / 31+ 边界效果降级路径全部无闪屏；`EffectBadgeGoldenTest` 等既有 golden 用例不回退 | 既有 CI 套件 |
| AC-012 | 文档：`SPEC-INDEX`（+1 份）、`QA-008` 追溯行、`landmarks.txt` 增删、release notes、本规格变更记录齐备；`N-ANIM-001` 标注取代关系 | 文档走查 |

---

## 8. 实施拆解、提交与回滚

### 8.1 WBS（建议 5 个小步提交，每步自洽可读）

| 阶段 | 内容 | 主要文件 | 前置 |
| --- | --- | --- | --- |
| P0 规格与门禁 | 本规格落库、`SPEC-INDEX` / `QA-008` / `landmarks` 登记、`motion_transition_lint.py` 落库（先允许存量命中、标 TODO） | `docs/abyss-specs/**`、`tools/**` | — |
| P1 零飞行 | `SharedTransition.kt` 降 no-op、删全部消费点与 `sharedBoundsKey()`、插件卡改挂 `revealOriginCapture()`、会话建立扩展到 `onOpenPlugin` | `AbyssRoot.kt`、`PrivilegeChip.kt`、`PluginScreens.kt`、`SharedTransition.kt` | P0 |
| P2 零晃动 | PUSH/POP 视差 → 直切、转场底色恒定 + `snap()`、拖动预览去缩淡形变、换页期冻结背景视差、tilt 调 0 并同步 DC-020 登记 | `AbyssRoot.kt`、`AnimatedBackgroundLayer.kt`、`PagingMotionTokens.kt` | P1 |
| P3 自动开启 + 双壳一致 | `MotionPolicy.kt`、`LocalAbyssMotionMode` 注入、`ON_RESUME` 重读、`PagingTabContent` TAB 分支收口、flag 解耦 | `core/designsystem/motion/**`、`AbyssRoot.kt`、`PagingTabContent.kt`、`PagingShellRoot.kt` | P2 |
| P4 验收与收口 | 真机慢放 / 性能 / 无障碍回归、门禁转硬失败、删除 `SharedTransition.kt` 与旧地标、release notes | 全部 | P3 |

提交示例：`feat(ui:motion): 两种过渡动画默认自动开启并下线共享元素容器变换`、`fix(ui:motion): 换页链路去除缩放与纵向位移`、`chore(spec): 登记 N-ANIM-002 与动效门禁`。

### 8.2 三级回滚

1. **运行期熔断**：远程 `motion_kill_switch` → 全量 `REDUCED` 直切，不回滚 APK（`N-UPD-002` 灰度通道）。
2. **编译期降级**：`AbyssMotionDefaults.AUTO_ENABLE = false` 发版 → 全直切；保留代码结构，便于定位。
3. **版本回退**：仅在依赖级兼容事故时走发布通道版本回退；`SharedTransition.kt` 的「先 no-op 一代再删除」保证 P1 可原样恢复。

> 终态回归（`ADR-018` §4.2 T-A）删除 `app/ui/paging/**` 时，本规格的 `MotionPolicy` / 两种动效 / 门禁规则继续成立，26 个 feature 模块调用点零改动。

---

## 9. 依赖与风险

**依赖**：`N-ANIM-001`（资产继承、口径取代）、`N-UI-003`（TAB / 拖动语义）、`N-UI-004` + `DC-020`（View 壳 1:1 平移与冻结字段）、`ARC-004`（返回栈）、`ARC-006`（motionScheme 六 spec）、`ARC-012`（Mono 零动效）、`N-UPD-002`（灰度熔断）、`QA-008`（追溯）、`AGENTS.md`（依赖与提交纪律）。

| 风险 | 影响 | 缓解 |
| --- | --- | --- |
| 删 `sharedBounds` 后卡片→详情视觉连续性下降 | 用户觉得「突变」 | 统一由圆形揭示承接（含插件卡）；其它无圆心入口诚实直切，不编造动效 |
| `AnimatedContent` 弹簧时长与 reveal `Animatable` 收敛不同步 | POP 收缩被 dispose 截断 | 沿用 `ExitTransition.None` 保留旧页；截断时 `fraction≈0` 无可见跳变；慢放验收 AC-005/007 |
| 圆形 `clipPath` 每帧重设半径 | 绘制开销 | 单层 clip + `graphicsLayer` draw 阶段读值零重组；AC-010 卡 GPU pass 与帧时间 |
| 转场底色改恒定值后页面透明化叠影复发 | 双页内容短暂透叠 | `transitionRunning` 期间恒定 `0.55f` / `1f`（按 `backdropActive`），静止态 0 不挂 background；慢放逐帧确认 |
| 过渡壳残留缩放被 flag 开启后暴露 | 双壳不一致 | P3 收口 + AC-008 双态真机；`motion_transition_lint` M2 全仓扫描 |
| `rememberReducedMotion` 进程内缓存 | 系统设置改了不自动恢复 | `ON_RESUME` 重读 + FR-002 / AC-004 |
| `ELASTIC_EDGE_TILT_DEG` 调 0 触发 DC-020 契约同步面 | 门禁漏登记 | 列入 P2 同批：§2 表格、单测、`N-UI-004` §9、`QA-008` 四处同步；不升 v2（合法区间内默认数值调整） |
| 门禁白名单被滥用绕过 M1/M2 | 「不要了」回潮 | 白名单必须带过期版本，过期行报错（`ui_token_lint` 既有纪律） |

---

## 10. 需求追溯矩阵（FR → AC → 落点）

| FR | AC | 主要落点 |
| --- | --- | --- |
| FR-001 | AC-003 / AC-001 | `MotionPolicy.kt`、`AbyssRoot` 装配 |
| FR-002 | AC-004 / AC-009 | `rememberAbyssMotionMode()`、`ON_RESUME` |
| FR-003 | AC-006 / AC-007 / AC-008 | `AbyssRoot` TAB 分支、`FlatPageTransformer` |
| FR-004 | AC-005 / AC-007 | `CircularReveal.kt`、`PrivilegeChip` / `PluginScreens` capture |
| FR-005 | AC-001 / AC-005 | `SharedTransition.kt` 下线 |
| FR-006 | AC-001 / AC-006 | `AbyssRoot` / `PagingTabContent` / `AnimatedBackgroundLayer` |
| FR-007 | AC-008 | `PagingTabContent` / `PagingShellRoot` |
| FR-008 | AC-002 | `ui_token_lint` / `motion_transition_lint` M4 |
| FR-009 | AC-009 | `AbyssBackStack` / reveal 会话 |
| FR-010 | AC-004 / AC-012 | `DiagnosticsLog` / `N-UPD-002` |
| FR-011 | AC-002 / AC-012 | `SPEC-INDEX` / `QA-008` / `landmarks.txt` |

---

## 11. 附录 A · 克隆与调研口径

**为什么不是一条 `git clone`**：`github.com/abyss-tool` 是组织主页（Overview / Repositories 21 / 无 public members），Git 协议只接受仓库路径。等价可复现命令：

```bash
# 1) 枚举组织全部公开仓库（需 UA；匿名 API 有速率限制）
curl -sS -H "User-Agent: YuanbaoSpecBot" -H "Accept: application/vnd.github+json" \
  "https://api.github.com/orgs/abyss-tool/repos?per_page=100&type=public" \
  -o repos.json

# 2) 逐仓浅克隆（若 git pack I/O 失败，改用 codeload tarball 快照）
#    https://codeload.github.com/abyss-tool/<repo>/tar.gz/refs/heads/<default_branch>
# 完整脚本随本规格交付：clone_abyss_tool.sh
```

**21 仓分组（2026-12-10 REST 实测，默认分支均为 `main`）**

- 开发 / 发布 / 索引：`Abyss-Tools`（Kotlin，主仓）、`Abyss-Tools-Release`（Python，version.json 等）、`Abyss-Plugins`（Python，plugins.json）、`Abyss-Tools-Preview`（Kotlin，`:core:preview`）
- 活跃引擎级插件（Kotlin）：`abyss-plugin-app-builder`、`abyss-plugin-virus-guard`、`abyss-plugin-linux`
- 归档插件仓（14，Python 为主）：`abyss-plugin-terminal`、`python-lab`、`shizuku-kit`、`app-manager`、`sandbox`、`disguise`、`media-lab`、`automation`、`island`、`wallpaper`、`network-guard`、`qr-craft`、`backup`、`virtual-machine`

**本次落盘**：主仓 `main` 全量快照（1202 文件）+ 21 仓元数据；`docs/abyss-specs` 500 份规格、`tools/` 33 个门禁脚本均已核对。行号引用基于该快照，实施时以符号名为准。

---

## 12. 附录 B · 删除 / 保留清单（精确落点）

**P0 删除（零飞行）**

| 文件 | 符号 / 行 |
| --- | --- |
| `core/designsystem/.../component/SharedTransition.kt` | 全文件（先 no-op 一代） |
| `app/.../ui/AbyssRoot.kt` | `import SharedTransitionScope` L7；`LocalNavAnimatedVisibilityScope` L59；`LocalSharedTransitionScope` L60；`Screen.sharedBoundsKey()` L235-239；`SharedTransitionScope { ... }` L1450-1452；`sharedBoundsKey` L1562-1563；`LocalNavAnimatedVisibilityScope provides this` L1565；`.abyssSharedBounds(...)` L1578-1579 |
| `core/designsystem/.../component/PrivilegeChip.kt` | `.abyssSharedBounds(...)` L280（保留 `.revealOriginCapture()` L284 与 `.pressScale` L285） |
| `feature/plugins/.../PluginScreens.kt` | `.abyssSharedBounds(...)` L566（改挂 `.revealOriginCapture()`） |

**P0 删除（零晃动）**

| 文件 | 符号 / 行 |
| --- | --- |
| `AbyssRoot.kt` | PUSH 视差 L1484-1485、POP 视差 L1496-1497 → 直切；`transitionOverlayAlpha` L1541-1549 → 恒定值 + `snap()`；`alpha = transitionOverlayAlpha` L1588 改为常量；拖动预览缩淡形变 L1610-1622 → 纯 X / 下线 |
| `PagingTabContent.kt` | `tabScaleSpec` L233、`tabSlideSpec` L234、`tabDipPx` L235、TAB 分支 L250-259（scale + 纵向）、`TabTransitionDip` L288、PUSH/POP 视差 L245-249 |
| `feature/background/.../AnimatedBackgroundLayer.kt` | `translationX = parallax.x * size.width` L109 → 换页期冻结 |
| `app/.../ui/paging/AbyssEdgeEffectFactory.kt` | tilt 消费保留，值由 `PagingMotionTokens.ELASTIC_EDGE_TILT_DEG` 调 0（同批同步 DC-020 四处登记） |

**保留不动**：`CircularReveal.kt` / `CircularRevealHelper.kt`、`AbyssBackStack.tabDirection`、`FlatPageTransformer`、`PagingMotionTokens` 冻结 A 组字段、`pressScale`、`entranceStagger`、`AbyssLiquidMotion`、`NavDragState` 数据结构、玻璃采样链、返回栈序列化。

---

## 13. 变更记录

| 版本 | 日期 | 说明 |
| --- | --- | --- |
| 0.1 | 2026-12-10 | 用户产品指令新建：在 `N-ANIM-001` 两种动效基础上追加「自动开启」与「换页零晃动、零飞行模块」裁决；Container Transform / `sharedBounds` 全链路下线；新增 `AbyssMotionMode`、双壳一致、静态门禁、追溯矩阵与克隆调研附录。状态：设计稿 · 待评审。 |
| 0.2 | 2026-12-10 | 评审通过落库：状态推进「已批准（实现待落库）」；`SPEC-INDEX` 登记 320 号、`N-ANIM-001` 标注取代关系、`QA-008` 0.23 追溯行同批登记。基线更新为落库时点 `main` 快照（v0.12.6 / 175，含 `N-ANIM-001` 实现合入，行号锚点仍以符号名为准）。 |
