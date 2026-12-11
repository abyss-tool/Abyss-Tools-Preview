# N-ANIM-003 · 换页动效体系 V3（六样式自主选择 · 快照覆盖层 · 拖动跟手）

> 深渊工具 Abyss Tools · 软件规格说明书（新增能力）
> 状态：**已删除（2026-12-11 用户指令「删掉换页动效」—— 模块全量下线，换页一律直切）** ｜ 优先级：**P1** ｜ 里程碑：**M5** ｜ 承载形态：**新增能力（收口 `N-ANIM-002` 产品口径）** ｜ 基线：**v0.12.11 / versionCode 180** ｜ 编制日期：**2026-12-11**

| 项 | 值 |
| --- | --- |
| 规格编号 | `N-ANIM-003` |
| 所属域 | 05-新增能力 |
| 当前状态 | **已删除**（2026-12-11 用户指令「删掉换页动效」：`PageTransition.kt` / `PageTransitionStyle` / `PageTransitionMath` / `NavDragState` / 设置换页动效页全删，换页恢复 #231 直切语义；`motion_transition_lint` 直切纪律门禁保留） |
| 优先级 / 里程碑 | P1 / M5（用户产品指令 2026-12-11） |
| 关联规格 | `N-ANIM-001`（基建已被取代）、`N-ANIM-002`（零晃动/零飞行产品口径由本规格收口）、`N-UI-003`（NavDragState 拖动态）、`N-UI-004`、`DC-020`、`ARC-006`、`ARC-004`、`ARC-012`、`N-WP-008`、`QA-008` |
| 标签 | 六样式 · 自主选择 · 快照覆盖层 · 拖动跟手 · fail-closed · motionScheme |

---

## 0. 决策摘要

**用户产品指令（2026-12-11）**：「十字翻转 波浪 外盒子 内盒子 玻璃窗 经典平滑 —— 作用于底部导航栏拖动」「让这些过渡动画能自主选择」。

**结论**：换页动效从「全下线直切」（#231，v0.12.10）恢复为 **六种样式 + 用户自主选择**，全部**只作用于底部导航栏 TAB 切换与拖动**（点按 / 拖动吸附 / rail 点按三路）；PUSH/POP 二级界面保持直切（#231 语义不变）。

| 样式 | 动效语义 | 关键几何 |
| --- | --- | --- |
| 经典平滑（默认） | 新旧页 1:1 对向纯 X 平移 | `tx = ∓w·f`，零旋转零缩放 |
| 外盒子 | 双页绕外侧棱对旋翻开（经典 Cube） | 出页 pivot=0 / 入页 pivot=1，`rotY ±90°·f` |
| 内盒子 | 双页绕共享棱向内翻合 | 出页 pivot=1 / 入页 pivot=0，方向反转 |
| 十字翻转 | 双页绕中央竖轴对旋交叉 | 出页 `rotY −90°·f` / 入页 `+90°·(1−f)`，中段 ±45° 十字 |
| 波浪 | 横条错峰波浪推进 | 条带进度滞后 `0.35·phase` + 正弦起伏 `p − 0.08·sin(2πp)`（单调） |
| 玻璃窗 | 磨砂玻璃带扫掠揭页 | 页不动，带心 `f·1.36 − 0.18` 扫掠；带内 1/8 降采样 StackBlur 双页混合 |

**架构裁决（§3.3 快照覆盖层）**：#231「重影 / 互相遮挡」的根因是**转场期双页并存组合**。本规格反其道 —— **同一时刻有且只有一页活组合**（AnimatedContent 恒 `None/None` 直切不动）：旧页在提交路由前由 `GraphicsLayer.record` 录成位图，新页在提交后一帧补录；覆盖层只画两张位图并压住活页，背景平面（应用内壁纸 / 动态背景 / 系统透传）在下层照常实时渲染。双页实时组合（`N-UI-003` R05 三重契约证死）与半透双页透叠（#231）均无复发面。

**拖动跟手**：拖动期进度 = `|连续索引 − 起拖档|`（`NavDragState.continuousIndex` draw 阶段读，零重组）；松手取消由液滴回位曲线自然带回零；吸附提交（`endDrag → onSelect`）后播入页动画。

---

## 1. 范围内 / 范围外

**范围内**：六样式枚举与存储契约、纯 JVM 变换数学、快照覆盖层（采集 / 压页 / 绘制 / 状态机）、三路提交入口接线、设置 → 外观 → 换页动效三级页、单测与门禁登记。

**范围外**：不改 PUSH/POP 直切语义（#231 不变）；不改 `AbyssBackStack` 序列化与 `stateKey()` 口径；不改玻璃采样链与壁纸桥（`N-WP-008` 不动）；不引任何新依赖（`GraphicsLayer.record` 为 Compose 1.7 既有 API，`StackBlurKernel` 为 `core:appearance` 既有内核）；不覆盖 `motion_kill_switch` 远程熔断（沿用 `N-ANIM-002` FR-010 通道规划）。

---

## 2. 公共面

```kotlin
// core/common · PageTransitionStyle.kt —— 存储契约（key page_transition_style）
enum class PageTransitionStyle(val storage: String) {
    CLASSIC_SMOOTH("classic"), OUTER_BOX("outer_box"), INNER_BOX("inner_box"),
    CROSS_FLIP("cross_flip"), WAVE("wave"), GLASS("glass");
    // fail-closed：非法值回落 CLASSIC_SMOOTH，不抛不写回
}

// core/common · PageTransitionMath.kt —— 纯 JVM 变换数学（绘制层唯一几何来源）
object PageTransitionMath {
    fun outgoing(style, f01, forward): PageLayerTransform   // 出页 0=原位 → 1=完全离场
    fun incoming(style, f01, forward): PageLayerTransform   // 入页 0=起始 → 1=原位
    fun stripProgress(style, f01, stripPhase): Float        // 波浪条带错峰进度
    fun stripTranslation(style, f01, stripPhase, forward, entering): Float
    fun glassSplit(style, f01, forward): Float              // 玻璃窗带心扫掠位
    fun glassSheen(splitFrac, xFrac): Float                 // 带内 cos 高光包络
}

// app/ui/motion · PageTransition.kt —— 快照覆盖层
fun rememberPageTransition(enabled, style, spec): PageTransitionHandle
fun Modifier.pageTransitionCapture(handle, isCurrent: () -> Boolean): Modifier
@Composable fun PageTransitionOverlay(handle, modifier)
```

`PageLayerTransform(translationXFrac, rotationYDeg, pivotXFrac, alpha, opaqueBacking)`：`opaqueBacking=true` 的样式（3D / 波浪）绘制前以主题底色铺不透明背板 —— 半透页永不裸叠（#231 二级界面不透明语义同构）。经典平滑 / 玻璃窗无双页同位叠放，背板关闭、背景层透出。

---

## 3. 快照覆盖层架构

```
AnimatedContent（恒 None/None —— 单活组合）
 └─ 内容 Box + pageTransitionCapture（IDLE 零开销直画）
      ├─ 转场期：captureWanted → GraphicsLayer.record 当前页（不上屏）
      └─ suppressContent → 活页不直画（覆盖层位图是唯一可见来源）
PageTransitionOverlay（页内容之上、玻璃底栏之下；宽屏在 scaffold 内容槽内，rail 不受遮挡）
 ├─ 画位图 + 按样式变换（Camera 3D / 条带切片 / 磨砂带扫掠）
 └─ 背景平面在覆盖层之下照常实时渲染（壁纸动画不冻结）
```

- **点按路径**：采旧（1 帧）→ 保持旧页静帧 → 提交 → 补采新（1 帧）→ 双页同进度动画（motionScheme `fastSpatialSpec`）→ 收口回收。
- **拖动路径**：起拖采旧 → 出页变换由连续索引驱动（跟手）→ 松手取消 = 液滴回位曲线带回零（位图与活页逐像素一致零跳变）→ 吸附提交 = 冻结旧页 → 补采新 → 入页动画。
- **采集握手**：请求纪元自增 / draw 端回执对齐，六帧超时 fail-safe 放弃（覆盖层不激活、外观退化为直切 —— 动效绝不能成为故障源）。
- **压页门控**：`isCurrent`（`screen.stateKey() == backStack.current.stateKey()`）draw 阶段读取 —— AnimatedContent 直切同帧互换的残留节点整页跳过，永不双画。
- **位图生命周期 = 转场生命周期**：入场动画结束即清空引用；一个转场至多两张全屏位图 + 玻璃窗两张 1/8 模糊副本（短命对象交 GC）。

---

## 4. 功能需求（摘要）

| 编号 | 需求 |
| --- | --- |
| FR-001 | 六样式全量作用于 TAB 点按 / 底栏拖动吸附 / rail 点按三路；同 tab 重按直提零幽灵转场。 |
| FR-002 | REDUCED（系统移除动画 / Mono / SafeMode / LowRam 任一）→ 全直切、覆盖层零激活；`rememberAbyssMotionMode` 单点判定不新增第二套。 |
| FR-003 | 样式偏好只存字符串（`page_transition_style`），fail-closed 回退经典平滑；不存 ordinal / 类名。 |
| FR-004 | 参数单一事实源：动画 spec 只取 `MaterialTheme.motionScheme.fastSpatialSpec`；几何只取 `PageTransitionMath`；覆盖层文件零 tween/spring 字面量（M4 扫描面扩至 `app/ui/motion/**`）。 |
| FR-005 | 同一时刻至多一页活组合（N-UI-003 R05 三重契约不触碰）；转场期双页均带不透明背板或同位不叠（半透页永不裸叠成重影）。 |
| FR-006 | 拖动跟手：进度由 `NavDragState.continuousIndex` draw 阶段驱动（零重组）；取消 / 提交分别走液滴回位曲线与入页动画。 |
| FR-007 | 快速连点：新请求取消在途会话并即时快照收口；采集失败 fail-safe 直切。 |
| FR-008 | 设置 → 外观 → 换页动效三级页：六样式互斥单选即时生效重启保持；徽章显示当前样式名。 |
| FR-009 | PUSH/POP 与系统 Activity 跳转零变化（#231 直切语义与平台默认转场不动）。 |

---

## 5. 验收标准（摘要）

| 编号 | 验收 |
| --- | --- |
| AC-001 | 静态：`motion_transition_lint` M1~M5 全绿（M4 扫描面含 `app/ui/motion/PageTransition.kt`）；全仓零 `sharedBounds` 复发。 |
| AC-002 | 单测：`PageTransitionStyleTest`（存储契约 fail-closed）+ `PageTransitionMathTest`（端点恒等 / 完全离场 / 方向镜像 / 波浪单调 / 扫掠包络 / 越界收口）。 |
| AC-003 | 真机：六样式 TAB 点按 / 拖动吸附 / rail 点按全流程；任意帧无双页重影（慢放 240fps 走查）。 |
| AC-004 | 真机：系统「移除动画」/ Mono / SafeMode / LowRam 全直切；设置恢复自动回 FULL。 |
| AC-005 | 真机：拖动跟手零重组（Layout Inspector 验证）；取消回位零跳变；玻璃窗带内模糊 26+ 设备观感一致（minSdk 26 纯 Kotlin 内核，无 RenderEffect 依赖）。 |
| AC-006 | 覆盖升级：`page_transition_style` 非法存量值回退经典平滑不迁移不写回。 |

---

## 6. 变更记录

| 版本 | 日期 | 说明 |
| --- | --- | --- |
| 0.1 | 2026-12-11 | 用户产品指令新建：六样式自主选择（取代 #231「全下线直切」的收口口径）+ 快照覆盖层架构 + 拖动跟手 + 设置三级页 + 单测门禁。状态：已实现（同批落地）。 |
| 0.2 | 2026-12-11 | **整体下线（用户指令「删掉换页动效」）**：真机三轮反馈（#235 采集门控修复 / #236 覆盖层重绘根治后，拖动仍闪屏且无动画）后用户裁决放弃该体系 —— `ui/motion/PageTransition.kt`、`PageTransitionStyle` / `PageTransitionMath`（含单测）、`NavDragState`（拖动态上抛接线）与设置「换页动效」三级页全量删除；TAB 点按 / 拖动吸附 / rail 三路直提 `selectTab`（直切，#231 语义）；`AnimatedContent` 保留 SaveableStateProvider 键控组合语义；`motion_transition_lint` M1~M5 与 `ui_token_lint` T3e 直切纪律门禁保留钉死旧壳/过渡壳。存量 `page_transition_style` 偏好键随属性删除不再读取（fail-closed 无感降级）。状态：**已删除**。 |
