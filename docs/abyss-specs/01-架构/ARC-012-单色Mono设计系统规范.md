# ARC-012 · 单色（Mono）设计系统规范

> 深渊工具 Abyss Tools · 软件规格说明书（架构）  
> 状态：**已实现（v0.11.x，可选档 + 灰度开关）** ｜ 优先级：**P1** ｜ 里程碑：**M2** ｜ 承载形态：**主壳内置** ｜ 基线：**v0.11.33 / versionCode 107** ｜ 编制日期：**2026-12-06**

| 项 | 值 |
| --- | --- |
| 规格编号 | `ARC-012` |
| 所属域 | 架构 |
| 承载形态 | 主壳内置 |
| 当前状态 | 已实现（v0.11.x，默认关闭灰度） |
| 优先级 / 里程碑 | P1 / M2 |
| 标签 | 单色主题 · 零色相 · 明度 role · 8 段能力条 · 可回滚 |
| 关联规格 | `ARC-006`（M3 设计系统）、`ARC-007`（UiState 三态）、`ARC-011`（权限能力与档位模型）、`FEAT-001`（仪表盘统计）、`FEAT-038`（档位徽章）、`FEAT-039`（功能级门禁）、`FEAT-033`（指示器双样式）、`SHL-009`（生效态断言）、`QA-008` |
| 建议落盘路径 | `docs/abyss-specs/01-架构/ARC-012-单色Mono设计系统规范.md` |
| 输入 | 《深渊工具 · 黑白主题设计规格说明书》（草案 + 8 项冲突裁决）+ 主仓 `main` 分支源码 |

---

## 1. 目标与范围

把「黑白主题」从换配色落成**换主题体系**的工程规范：现状是「近黑蓝底 + 冷冽青蓝主色 + 液态玻璃 + Material You 动态取色 + 五档五色档位徽章」；Mono 档要求**零彩色**（页面任意像素 R=G=B，抗锯齿容差 ≤ 2）。

1. **不是换配色，是换主题体系**：改造面覆盖 `core:designsystem` 的 `Theme.kt` / `MonoColors.kt`（新增）/ `GlassPalette.kt` / `AbyssGlassBottomBar.kt` / `PrivilegeCards.kt` / `Components.kt`（`ChipTone`）以及仪表盘业务页的统计与快捷工具区块；
2. **复用既有模型，不另起炉灶**：`ARC-011` 的 8 项正交能力与五档派生标签是已有模型，`PrivilegeHeroCard` 直接消费同一份 `PrivilegeSnapshot`；
3. **8 处与既有规格/门禁的冲突已裁决**（§4），最重要的一条：进度条**不能**叫「升级进度」——能力集合是偏序、档位是派生标签，4/8 只表示「已获得 4 项能力」。

**范围内**：仪表盘首屏五个区块（顶部状态区 / 权限中心 / 数据概览 / 快捷工具 / 底部导航）的视觉与交互；`core:designsystem` 单色 token 体系；相关文案、门禁登记与追溯。

**范围外**：功能页内部逻辑、Shizuku 网关与执行链、`ToolCatalog` 权限矩阵数值、插件仓与发布仓契约（`version.json` / `plugins.json` 不改）、桌面组件与动态壁纸的渲染内核、Hero 吸顶紧凑条（附录 B Q6 裁决：延后 v1.1）。

### 1.1 术语

| 术语 | 定义 |
| --- | --- |
| 能力（Capability） | `ARC-011` 的 8 项正交能力，集合语义，不可比大小 |
| 档位（Tier） | `TierCalculator.compute(capabilities)` 派生的展示标签，**不参与功能放行** |
| 单色（Mono） | 本规格定义的零色相主题档；仅用黑、白、灰及其中性透明度 |
| 主操作 | 单屏唯一一个白底黑字按钮，指向当前最高优先级的授权动作 |
| 锁定项 | `snapshot.allows(tool.access.required) == false` 的快捷工具 |

---

## 2. 设计目标与可度量指标

| 目标 | 验收指标 |
| --- | --- |
| 零彩色 | 页面任意像素 R=G=B（允许抗锯齿误差 ≤ 2）；Lint 扫描业务页 `Color(0x` 命中数 = 0（`ui_token_lint.py`） |
| 状态可读 | 5 种权限状态仅靠形状 + 图标 + 文案即可区分，去色截图人工识别正确率 100% |
| 主操作唯一 | 首屏白底黑字实心块数量 = 1（即 Hero 主按钮） |
| 扫读效率 | 首屏可见文案字数较现状减少 ≥ 30%（过 `ui_text_budget.py`）；3 秒内可读出「档位 / 已获能力数 / 下一步动作」 |
| 对比度 | 承载信息的文字 ≥ 4.5:1；大数字与标题 ≥ 7:1；`#555555` 不得承载任何信息 |
| 无假数据 | 加载中显示骨架，禁止显示「—」或上次缓存值（`ARC-007` / `FEAT-001` FR-004） |
| 可回滚 | 设置页保留「单色界面」开关，关闭即回到现有 M3E 主题；发布走灰度通道 |

**非目标**：不做亮色反转主题（色板以 `#0F0F0F` 为基底，定义为唯一暗色单色档）；不引入新动效；不改功能放行规则。

---

## 3. 色彩系统

### 3.1 基础色板（草案给定，原样保留）

| 用途 | Token | 色值 |
| --- | --- | --- |
| 页面背景 | `mono.bg` | `#0F0F0F` |
| 卡片背景 | `mono.surface` | `#1C1C1C` |
| 主文字 | `mono.on` | `#FFFFFF` |
| 次要文字 | `mono.onVariant` | `#999999` |
| 禁用 / 锁定 | `mono.disabled` | `#555555` |
| 主按钮 | `mono.inverse` | 白底 `#FFFFFF` + 黑字 `#0F0F0F` |
| 次要按钮 | `mono.outline` | 深灰描边 `#555555` |
| 进度填充 | `mono.progressFill` | `#FFFFFF` |

### 3.2 扩展中性阶（草案未定义，补齐工程必需项）

| Token | 色值 | 用途 |
| --- | --- | --- |
| `mono.surfaceLow` | `#161616` | 数据概览卡（比卡片更暗，降低存在感） |
| `mono.track` | `#2A2A2A` | 进度条轨道、卡片 1dp 描边、分割线 |
| `mono.pressed` | `#242424` | 按压态 / Ripple |
| `mono.skeleton` | `#202020` | 骨架屏基色（1Hz 明度呼吸 ±4，reduced motion 静态） |
| `mono.navUnselected` | `#888888` | 底部导航未选中图标与文字 |
| `mono.navBg` | `#1C1C1C` | 底栏实底（替代玻璃） |
| `mono.scrim` | `#000000` @ 60% | 对话框遮罩 |

全部为 `R=G=B` 的中性灰。**禁止**任何 `Color(0xFF…)` 带色相字面量进入业务页；所有值定义在 `core:designsystem`（`ARC-006` FR-002 / `ui_token_lint.py`）。role 映射：`primary = #FFFFFF` / `onPrimary = #0F0F0F` / `error = #999999`（错误不再用色），其余 role 一律映射到中性值 —— 业务组件消费的任意 role 在 Mono 档自动去色，业务页零改动。

### 3.3 对比度实测（WCAG 2.1）

| 组合 | 对比度 | 判定 |
| --- | --- | --- |
| `#FFFFFF` on `#0F0F0F` | **19.17:1** | AAA，主文字 / 大数字 |
| `#FFFFFF` on `#1C1C1C` | **17.04:1** | AAA，卡片主文字 |
| `#999999` on `#1C1C1C` | **5.98:1** | AA，次要文字 |
| `#888888` on `#1C1C1C` | **4.81:1** | AA，未选中导航 |
| `#555555` on `#1C1C1C` | **2.29:1** | ❌ **仅供装饰 / 禁用图标，禁止承载信息** |
| `#2A2A2A` on `#1C1C1C` | 1.19:1 | 仅描边 / 轨道，非信息层 |

关键约束：草案把 `#555555` 定义为「禁用/锁定」，实测不足以承载文字 —— 锁定项可读文案必须用 `#999999`，`#555555` 只画锁体轮廓、空心圆描边与分割线。

### 3.4 语义映射（去色四通道）

| 语义 | Mono 表达 | 禁止 |
| --- | --- | --- |
| 成功 / 已开启 | 白色对勾 `✓` + 灰字「已开启」 | 绿色 |
| 警告 / 未就绪 | 空心圆 `○` + 灰描边按钮 | 橙色、棕色 WARN 容器 |
| 错误 / 失败 | 灰色文字 + 空心圆 + 「重试」 | 红色 `error` role |
| 档位高低 | 明度递进 + 徽章形状 + 文案 | 蓝/绿/橙/紫 |
| 锁定 | 白色小锁 + `#999999` 文案 | 整卡降透明度、彩色锁 |
| 进度 | 白色分段填充 | 渐变、彩色、动画扫光 |

`ui_state_matrix.py` 的四通道完备性语义在 Mono 档的登记口径：颜色 role 降级为**明度 role**（`ChipTone` 内部 `monoContainer` / `monoContent` 映射），图标 / 形状 / 文案三通道保留 → 四通道仍完备（D-6）。

---

## 4. 对草案的 8 项裁决（必读）

| # | 草案原文 | 冲突 / 风险 | 裁决 |
| --- | --- | --- | --- |
| D-1 | 「能力 4/8」用白色横向进度条 | `ARC-011`：能力是**正交集合**、档位是**偏序派生**，连续进度条会被读成「升级到 50%」 | 采用 **8 段式离散进度条**（`MonoCapabilityProgress`），标签固定为「已获得 n / 8 项能力」，禁止「升级进度」措辞；「距下一档」的真实语义出口收进 `TierExplanationDialog` |
| D-2 | 主按钮固定「立即开启无障碍」 | `FEAT-038` FR-004 引导优先级 `SHIZUKU_SHELL > ACCESSIBILITY > …`；固定文案会指向错误动作 | 按钮**动态绑定** `snapshot.guideTarget()`：仅当首缺项 = `ACCESSIBILITY` 时用草案原文，否则渲染「去授权 · {能力}」；无缺失 → 灰字「权限已就绪」（MAXED） |
| D-3 | 「已就绪 → 白色实心按钮」 | 与 Hero 白底黑字主按钮形成两个同级主操作 | 单屏白底黑字块仅 Hero 一处（48dp 全宽）；权限行按钮统一降级为 **1dp 描边 + h=32dp**，靠尺寸与描边区分层级 |
| D-4 | 「锁定项统一灰色需 Shizuku」 | 整卡 `alpha 0.62` 在纯灰体系里把文字压到 2.3:1 以下；缺失能力未必是 Shizuku | 移除整卡降透明度；改**灰度分层**（卡 `#1C1C1C`、锁白、说明 `#999999`）；文案仍由 `lockedLabel(missing)` 动态生成 |
| D-5 | 数据卡「25 / — / 0」 | 「—」语义易混「未探测」与「不适用」；`FEAT-001` 统计源是 `ToolCatalog` | 三卡绑定 `builtInCount` / 插件索引 / UpdateChecker 待更新数；「—」**仅**表示「不适用」（未检查待更新数），加载中一律骨架，数值禁止写死 |
| D-6 | 五档档位、权限状态去掉彩色 | `ui_state_matrix.py` 要求四通道完备 | 颜色 role 降级为明度 role，图标 / 形状 / 文案三通道保留；`ChipTone` 在 Mono 档内部换中性映射，调用点零改动 |
| D-7 | 底部导航选中白色图标 + 白字 | 现状是玻璃底栏 + 液滴指示器（`FEAT-033` 双样式） | 保留 `AbyssGlassBottomBar` **组件签名与注入通道**（模块纪律 1：业务零感知），Mono 档内部换实底 `#1C1C1C` + 顶部 2dp 白色指示条；双样式在 Mono 档收敛为单样式 |
| D-8 | 「所有彩色全部移除」 | 现状深浅双档 + `dynamicColor` + `GlassPalette` 双档 + 业务页 `ChipTone` 语义色 | 新增 `mono: Boolean` 主题档（默认关闭，设置页「界面」分区可切），Mono 档下 `dynamicColor` 强制失效、玻璃注入中性色板；旧档完整保留作为回滚路径 |

---

## 5. 排版、栅格与形状

字体沿用系统 Roboto / Noto Sans SC，字重只用 `400 / 500 / 700`。数字统一 `tnum` 等宽（`AbyssTabularNum` / `AbyssDisplayNum` token），避免 `4/8 → 5/8` 时数字跳动。

| 层级 | Token | 字号 / 行高 | 字重 | 颜色 | 用途 |
| --- | --- | --- | --- | --- | --- |
| Display | `AbyssDisplayNum` | 40 / 48 | 700 | `#FFFFFF` | 数据卡大数字（tnum） |
| Hero | `headlineSmall` | 24 / 32 | 700 | `#FFFFFF` | 「当前可用：{档位}」 |
| Section | `titleSmall`/`titleMedium` | 14/16 | 500 | `#FFFFFF` | 区块标题 |
| Item | `titleSmall` | 14 / 20 | 500 | `#FFFFFF` | 权限名 / 工具名 |
| Body | `bodySmall` | 12 / 16 | 400 | `#999999` | 说明 / 提示 |
| Caption | `labelSmall` | 11 / 16 | 400 | `#999999` | 数据卡说明 / 标签 |
| Num | `AbyssTabularNum` | 14 / 20 | 500 | `#FFFFFF` | 「n/8」统计值（tnum） |

8dp 栅格：页面左右边距 20dp；卡片内边距 16dp；区块间距 24dp；行间距 12dp；卡片圆角 12dp（Hero 与权限中心 16dp）；按钮圆角 12dp。形状阶梯沿用 `AbyssShapes`，Mono 档**禁用 28dp 以上圆角**。文案预算：权限行短标签 ≤ 6 字、锁定文案 ≤ 12 字（`FEAT-039` FR-003），新增文案过 `ui_text_budget.py`。

---

## 6. 区块规格（仪表盘）

> **N-UI-003 标注（2026-12-09）**：§6.1 / §6.2 描述的仪表盘首屏「档位头卡（PrivilegeHeroCard）+ 权限中心（PermissionCenterCard）」已合并为「权限管理」单卡（`PermissionManagementCard`）—— 首屏档位展示下线 = 显式删除，规格保留为历史基线；Mono 档纪律不变（新卡沿用 `surfaceContainerHigh` 容器、灰度分层与显式取色裁决，零新增动效例外维持）。现行区块规格以 N-UI-003 §3 四段式为准。

### 6.1 顶部状态区（Hero · `PrivilegeHeroCard`）

容器：圆角 16dp，背景 `surfaceContainerHigh`（Mono 档 `#1C1C1C`），内边距 16dp，无描边、无阴影、无玻璃。

| 元素 | 规格 |
| --- | --- |
| 眉标 | 「当前档位」· `labelSmall` · `#999999` |
| 大标题 | 「当前可用：{snapshot.tier.label}」· `headlineSmall` 700 · `#FFFFFF`（保留草案原文） |
| 进度标签 | 「已获得 {n} / 8 项能力」· `bodySmall` · `#999999`；右侧同排 `{n}/8` · `AbyssTabularNum` · `#FFFFFF` |
| 进度条 | **8 段式**（`MonoCapabilityProgress`）：段间距 4dp、段高 6dp、圆角 3dp；已获得段 primary（Mono `#FFFFFF`），未获得段 outlineVariant（Mono `#2A2A2A`）；段变化 200ms `fastEffectsSpec` 交叉淡入，禁扫光；contentDescription =「已获得 {n} 项能力，共 8 项」，**不播报百分比** |
| 下一档提示 | `nextTierSummary` →「开启{X}后可升级{档位}」；`toNextTier == null` 时显示「已是最高档」 |
| 主按钮 | primary（Mono 白底）+ onPrimary（Mono 黑字）、高 48dp、全宽、圆角 12dp；文案动态（D-2） |
| 辅助信息 | 「距下一档」明细与「探测时间」收进 `TierExplanationDialog`，首屏不堆叠 |

主按钮的生效态断言（`SHL-009`）：按钮统一走 `onOpenCapability(cap)` → `CapabilityGuideIntents.open()`；verify = 返回后 `onResume` 重探，rollback = 未生效时引导仍在（GUIDING 态不消失）；**禁止 Composable 直调 Shizuku**（`verified_action_guard.py` V3）。MAXED 态（无缺失能力）：主按钮位降级为灰字「权限已就绪」，进度条 8/8。

### 6.2 权限中心（`PermissionCenterCard`）

容器 `#1C1C1C` 圆角 16dp；标题「权限中心」+ 右侧「5 项」caption；行间 1dp `#2A2A2A` 分割线（左缩进 32dp）。数据源 `CENTER_CAPABILITIES` 保持 5 项顺序；另 3 项（`SELF_BRANDING` / `APP_OBSERVE` / `DHIZUKU_ACTIVE`）收入折叠区「系统信息」，只读无按钮。

行结构：`[状态图标 20dp] [名称 14sp 白] [说明 12sp #999 单行省略] [操作区]`。未开启 = 空心圆 + 灰描边「去开启」（D-3）；异常（有 `reasons`）= 白描边「重新授权」+ 人话原因；已开启 = 白色对勾 + 右侧灰字「已开启」（无按钮）。排序：未开启 > 异常 > 已开启（引导优先，同权重保持原顺序）。整行一个可聚焦节点（TalkBack「{名称}，{状态}，{说明}，双击{动作}」），触控区 ≥ 48dp；禁止刷新按钮（R1 / `verified_action_guard.py`），状态由 `onResume` 重探驱动。

### 6.3 数据概览（`StatsRow` / `StatCard`）

3 等分，间距 12dp，背景 `surfaceContainerLow`（Mono `#161616`），圆角 12dp，无描边。数字 40sp/700/tnum（`AbyssDisplayNum`）；说明 11sp `#999999`：「内置功能」「引擎插件」「待更新」。取值四态（`StatValue`）：数字（`builtInCount` / 插件索引 / UpdateChecker 待更新数）/ 骨架（`MonoSkeleton`，Loading）/「—」（仅不适用，装饰层明度）/「不可用」（Error，诚实失败）。

### 6.4 快捷工具（`GatedToolCard`）

2×2 网格（行内两列、间距 12dp），卡片数量仍由 `QUICK_TOOL_IDS` 单一数据源推导（`FEAT-039` FR-007），奇数尾行不补空卡。锁定项 = 白色小锁 + `#999999` 的 `lockedLabel(missing)`；**不降整卡透明度**（D-4）；点击统一交给 `onOpenTool`（AbyssRoot 裁决进门禁说明页 / 真实页），禁止「点了没反应」。

### 6.5 底部导航（`AbyssGlassBottomBar` Mono 分支）

容器 64dp + 安全区；实底 `#1C1C1C`；顶部 1dp `#2A2A2A`；**无 blur / lens / 液滴**。选中 = 白色图标 24dp + `#FFFFFF` 11sp 文字 + 项顶部 2dp 白色指示条（宽 32dp、圆角 2dp）；未选中 = `#888888`。badge 用 4dp 白点且不带数字；不用白色填充块区分选中（与主按钮白块竞争）。组件签名与 `LocalAbyssGlassPalette` 注入通道不变（D-7）。

---

## 7. 状态模型与门禁

- `DEGRADED`（系统撤销授权 / Shizuku 服务停止）是**正常路径**，不是错误路径，禁止用红色/警告色表达；段数与行状态一次重组内同步回落（`onResume` 重探，`ARC-011` FR-008）；
- 档位标签**永不参与放行**：`unlocked = snapshot.allows(tool.access.required)`（`FEAT-039` FR-002），UI 去色不得改动此公式；
- 所有探测异常按 `ARC-011` 第 5 节吞为 `false` 并写 `reasons`，UI 显示人话原因，不假装生效。

---

## 8. 无障碍与兼容性

- 承载信息的文字一律 ≥ 4.5:1，`#555555` 只做装饰（§3.3）；
- 所有可点元素 ≥ 48dp × 48dp；权限行整行合并语义节点；
- TalkBack：Hero「{档位}，已获得 {n} 项能力，共 8 项，{提示}，按钮：{文案}」；进度条不播报百分比；
- 大字模式 200%：权限行说明允许折两行，操作区不挤压；数据卡数字 40sp 随缩放（不截断）；
- 色觉：零色相天然安全；状态必须同时具备形状与文案，禁止「只靠明度」单通道编码；
- `dynamicColor` 在 Mono 档失效（Android 12+ 也不取色）；`BlendMode.Plus` 高光在 Mono 玻璃色板换 `SrcOver`，避免低版本过曝；Mono 档不使用**玻璃件实时** blur，降低 GPU 负担；**装饰层例外**（ADR-013）：自定义背景位图允许一次性**静态预模糊**（默认关闭，运行期零 RenderEffect / 零 GPU pass），两类模糊渲染路径显式隔离、互不复用参数。

---

## 9. 工程落地

### 9.1 Token 与主题（`core:designsystem`）

- `theme/MonoColors.kt`（新增）：`MonoColors` 中性阶 + `AbyssMonoColors` 全 role 中性映射 + `AbyssDisplayNum` / `AbyssTabularNum` 排版 token；
- `theme/Theme.kt`：`AbyssTheme(mono: Boolean = false)`；Mono 档短路 `dynamicColor`、注入 `AbyssGlassPalette.Mono`、提供 `LocalMonoTheme`（动态 CompositionLocal，开关即时重组）；
- `glass/GlassPalette.kt`：新增 `AbyssGlassPalette.Mono`（全中性、无 blur、无 lens、`SrcOver`）；`derivedGlassPalette(darkTheme, mono)` 在 Mono 档返回 Mono；
- `glass/AbyssGlassBottomBar.kt`：Mono 分支 `MonoBottomBar`（实底 + 2dp 指示条），签名不变；
- `component/Components.kt`：`ChipTone` Mono 明度映射（`monoContainer` / `monoContent`）+ `MonoSkeleton`；
- `component/PrivilegeCards.kt`：`MonoCapabilityProgress` + Hero 重排 + 权限行三态；
- `component/PrivilegeChip.kt`：`GatedToolCard` 去 `alpha 0.62`；对话框补探测时间；
- `component/InteractiveChip.kt`：`LockBadge` 白锁 + 灰文案；删除 `Modifier.lockedAlpha`；
- `component/EffectBadge.kt`：四态图标改「对勾 / 回退箭头 / 空心圆（TripOrigin）/ 空框（CropDin）」，四通道仍完备；
- `feature/dashboard/DashboardScreen.kt`：三卡绑定 `StatValue` 四态 + 2×2 网格 + Hero 主按钮接线；
- `feature/settings`：「界面」分区「单色界面」开关（持久化 `theme_mono`，默认关闭）+ `THEME_MONO_V1` 灰度 flag；
- `app/MainActivity.kt`：`AbyssTheme(mono = registry.settings.monoTheme)`；`app/ui/AbyssRoot.kt`：Mono 档底栏全宽无悬浮边距。

### 9.2 门禁与提交纪律

| 门禁 | 要求 |
| --- | --- |
| `ui_token_lint.py` | 新色值只在 `core:designsystem`；业务页 `Color(0x` / `RoundedCornerShape(数字` 零新增（本规格实现零新增白名单行） |
| `ui_state_matrix.py` | `EffectBadge` 四态四通道完备：颜色 role 保留 role 语法（Mono 档下自动中性），图标 / 形状 / 文案通道升级为去色可辨 |
| `ui_text_budget.py` | 新文案过预算；Hero / 权限行文案均为短句，无句号长文案 |
| `verified_action_guard.py` | 主按钮统一走 `onOpenCapability` → `CapabilityGuideIntents.open()`；禁 Composable 直调 Shizuku（`SHL-009`） |
| `landmark_check.py` | `AbyssGlassBottomBar` / `PrivilegeHeroCard` / `PermissionCenterCard` / `ShizukuGateNotice` 等功能入口地标零删减 |
| `spec_lint.py` | 本规格 `ARC-012` 落盘并登记 `SPEC-INDEX.md`；`QA-008` 追溯矩阵补行 |
| `local_gate.sh --jvm` | 提交前本地跑通；合并判决仍以 GitHub Actions 为准（`AGENTS.md`） |

### 9.3 灰度与回滚

1. 设置页开关默认关闭，Mono 作为可选主题档上线（`theme_mono_v1` flag 控制入口可见性）；
2. 出现对比度 / 门禁 / 真机回归问题 → 关闭 flag 即回到现有 M3E 玻璃主题，无需回滚二进制；
3. 稳定后再讨论是否设为默认（**本规格不默认切换**）。

---

## 10. 验收标准

**视觉**
- [x] `AbyssMonoColors` 全 role 中性（R=G=B），业务页零硬编码色值（`ui_token_lint` 全绿）
- [x] Hero 主按钮为单屏唯一白底黑字实心块（填充按钮 role = primary/onPrimary；其余按钮均描边态）
- [x] 进度条 8 段，段数 = `snapshot.capabilities.size`，文案「已获得 n / 8 项能力」
- [x] 五档档位仅用明度 + 形状 + 文案区分，无蓝/绿/橙/紫（`ChipTone` Mono 映射）
- [x] 底栏无 blur / lens，选中项 2dp 白色指示条，badge 4dp 白点

**状态**
- [x] 权限行三态（未开启 / 异常 / 已开启）去色可辨：空心圆 / 白描边按钮 / 白对勾
- [x] 锁定卡不降透明度，文案由 `lockedLabel(missing)` 生成，点击进门禁说明页
- [x] 撤销授权后 `onResume` 重探，段数与行状态一次重组内同步降级（既有 `ARC-011` 机制）
- [x] 加载中骨架（`MonoSkeleton`）；「—」仅未检查待更新数一处（不适用）

**工程**
- [x] `ui_token_lint` / `ui_state_matrix` / `ui_text_budget` / `spec_lint` / `landmark_check` / `verified_action_guard` / `pr_guard` / `pr-lint` 全绿
- [x] 主按钮统一走 `onOpenCapability` → `CapabilityGuideIntents.open()`，verify = onResume 重探
- [x] `mono = false` 时玻璃 / 动态取色 / 旧 M3E 色板路径逐字保留（回滚路径可用）
- [ ] Android 15 / 16 真机各一台：大字模式 200%、TalkBack、减少动态效果三项回归（真机项，随版本验收）
- [ ] 全界面截图像素扫描 R=G=B（真机项，随版本验收）

---

## 11. 依赖与风险

- **风险 1**：静态语义色对（WARN / MAX 的 `warnStatic` / `maxStatic`）带色相 —— 已由 `ChipTone` Mono 分支前置拦截，Mono 档不进该分支；
- **风险 2**：`dynamicColor` 与 `mono` 同时开启 —— Theme 层短路裁决（`effectiveDynamic = dynamicColor && !mono`），Mono 恒优先；
- **风险 3**：第三方插件页（DexClassLoader）尚未 M3E 化，Mono 档下仍可能自带色彩 —— 插件 ABI 不在本规格范围（§1），后续随插件侧同构改造收敛；
- **风险 4**（ADR-013 增补）：背景静态预模糊属装饰层例外，与玻璃件实时 blur 两类渲染路径已显式隔离 —— 后续新增模糊能力时不得把两类路径合并实现；
- **依赖**：`ARC-006`（形状 / 动效 token 体系）、`ARC-011`（能力 / 档位单一事实源）、`FEAT-039`（门禁语义）、`SHL-009`（生效态断言）、`ADR-013`（背景静态预模糊例外裁决）。

---

## 12. 待确认问题（附录 B 延续）

1. Hero 吸顶紧凑条（滚动后 48dp 单行）→ **裁决：延后 v1.1**（v0.11.x 不纳入）；
2. `FEAT-033` 玻璃指示器双样式在 Mono 档收敛为单样式，设置项保留不置灰（Mono 档下无副作用，回到玻璃档仍生效）；
3. 数据概览第三卡 = UpdateChecker 待更新数（未检查 →「—」不适用）；本机已装插件计数保留在「插件生态」入口卡；
4. Mono 是否最终设为默认 → 本规格默认「可选档 + 灰度开关」，稳定后另立规格裁决。

---

## 13. 变更记录

| 版本 | 日期 | 说明 |
| --- | --- | --- |
| 1.0 | 2026-12-06 | 基于《深渊工具 · 黑白主题设计规格说明书》（草案 + 8 项冲突裁决）+ 主仓 `main` 源码编制；落成 `mono` 主题档、中性 token 层、8 段能力条、动态主按钮、去色四通道与灰度回滚方案 |
| 1.1 | 2026-12-07 | §8 修订（ADR-013）：blur 拆「玻璃件实时（仍禁用）」与「背景位图静态预模糊（装饰层例外，默认关闭）」两类；§11 增补风险 4（两类渲染路径隔离）与 ADR-013 依赖 |
