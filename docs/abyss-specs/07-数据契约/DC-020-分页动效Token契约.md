# DC-020 · 分页动效 Token 契约（`abyss-paging-motion-v1`）

> 深渊工具 Abyss Tools · 软件规格说明书（数据契约 / 编译期常量）  
> 状态：**已实现（契约代码 + 单测 + 门禁 #211；消费方接线随 N-UI-004 P2~P4 完成）** ｜ 优先级：**P1** ｜ 里程碑：**M2** ｜ 承载形态：**`:core:common` 纯 JVM 编译期契约** ｜ 基线：**v0.11.83 / versionCode 157** ｜ 编制日期：**2026-12-10**

| 项 | 值 |
| --- | --- |
| 规格编号 | `DC-020` |
| 契约名 | `abyss-paging-motion-v1` |
| 所属域 | 07-数据契约 |
| 当前状态 | 已实现（`PagingMotionTokens` / `ElasticMath` 落 `core:common` + 单测与门禁（#211）；P2~P4 桥接层消费接线完成（`FlatPageTransformer` A 组恒定量 / `ElasticOverScrollLayout` B 组 + ELASTIC_ENABLED 与门 / `AbyssEdgeEffect` B 组横向 / BNV `BNV_LABEL_VISIBILITY` 映射 / `springSettleDurationSec` / `TIME_ORIGIN_SEC` 增量） |
| 优先级 / 里程碑 | P1 / M2 |
| 关联规格 | `ARC-006`（motionScheme / ui_token_lint）、`ARC-008`（纯 JVM 边界）、`ARC-012`（Mono 零动效）、`N-UI-002`、`N-UI-003`、`N-UI-004`、`ADR-018`、`QA-008` |
| 标签 | 动效 token · 单一事实源 · 阻尼函数 · 弹簧回弹 · fail-closed |

---

## 1. 目标与范围

为 `N-UI-004` 的 **Flat Paging** 与 **顶部 Elastic Overscroll** 提供唯一数值来源，解决「View 侧一套字面量、Compose 侧 `motionScheme` 另一套数值」的漂移风险。

**形态说明**：本契约是**编译期 Kotlin 常量 + 纯 JVM 数学函数**，不是运行时 JSON、不落盘、不进 `version.json` / `patches.json` / `changelog.json`、不参与清单签名链与数据补丁链（`UPD-*` / `HUB-*` 零改动）。版本演进通过源码常量与 `SPEC-INDEX` 登记管理。

**范围内**

- `PagingMotionTokens`（`:core:common`，纯 JVM，`object`）；
- `ElasticMath`（`:core:common`，阻尼与弹簧闭式解，纯 JVM 可单测）；
- 字段取值范围、默认值、消费方、降级语义、校验与 fail-closed 规则；
- 与 `MaterialTheme.motionScheme` 的映射边界；
- 单测与门禁登记。

**范围外**

- 不改 `Theme.kt` / `AbyssShapes` / `motionScheme` 本身；
- 不在业务页新增任何 token 字面量；
- 不定义 BNV 颜色 / 形状（颜色走 `core:designsystem` 的 role，形状走 `AbyssShapes`）；
- 不定义 `AbyssBackStack` token（沿用 `ARC-004` 既有 `serialize()/restore()`）。

---

## 2. 字段总表

> 单位约定：`*_MS` = 毫秒；`*_DP` = dp（View 层按 `resources.displayMetrics.density` 换算 px）；`*_RATIO` / `*_SCALE` / `*_DEG` 为无量纲或角度；`Boolean` 为总闸。所有 `Float` 常量在 v1 内不可为 `NaN` / `Infinity` / 负数（除显式允许区间）。

### 2.1 Flat Paging（A 组）

| 字段 | 类型 | 默认 | 合法范围 | 消费方 | 说明 |
| --- | --- | --- | --- | --- | --- |
| `FLAT_SCROLL_DURATION_MS` | `Int` | `220` | `[120, 400]` | `NavLinkController` / 自定义 `LinearLayoutManager.calculateTimeForScrolling` | 点按切页 smoothScroll 目标时长；VP2 不暴露 duration，由实现层换算 |
| `FLAT_PARALLAX` | `Float` | `0f` | `{0f}`（v1 锁死） | `FlatPageTransformer` | 视差系数；开启视差须另立规格升 v2 |
| `FLAT_ALPHA` | `Float` | `1f` | `{1f}` | `FlatPageTransformer` | 页面透明全程恒定，禁止淡入淡出 |
| `FLAT_SCALE` | `Float` | `1f` | `{1f}` | `FlatPageTransformer` | `scaleX = scaleY`，禁止缩放 |
| `FLAT_TRANSLATION_Z` | `Float` | `0f` | `{0f}` | `FlatPageTransformer` | 同一 z 层，禁止景深 |
| `OFFSCREEN_PAGE_LIMIT` | `Int` | `1` | `[1, 2]` | `ViewPager2` | 4 tab 下最多 3 个活跃 composition + 1 全局背景 |
| `FLAT_SNAP_DISTANCE_RATIO` | `Float` | `0.5f` | `(0f, 1f)` | `PAGING_FLAT_SNAP_V1` 落点判定 | 与 `round(continuousIndex)` 配合决定目标页 |
| `FLING_MOMENTUM_ENABLED` | `Boolean` | `false` | `{false}`（v1 锁死） | 自定义 fling 拦截 | 与 `N-UI-003` R05「去动量外推」一致 |
| `TOUCH_SLOP_RATIO` | `Float` | `1.2f` | `[1.0f, 2.0f]` | 手势仲裁 | `|dx| > |dy| * ratio` 才由 VP2 接管 |

### 2.2 Elastic Overscroll（B 组）

| 字段 | 类型 | 默认 | 合法范围 | 消费方 | 说明 |
| --- | --- | --- | --- | --- | --- |
| `ELASTIC_MAX_OFFSET_DP` | `Float` | `96f` | `[0f, 160f]` | `ElasticOverScrollLayout` / `ElasticMath` | 垂直弹性位移渐近上限 |
| `ELASTIC_RESISTANCE` | `Float` | `2.0f` | `[1.0f, 5.0f]` | `ElasticMath.offsetOf` | 阻尼系数 R，小位移斜率 `1/R` |
| `ELASTIC_TOPBAR_STRETCH_MAX_DP` | `Float` | `24f` | `[0f, 48f]` | 页头 `scaleY`（`elasticHeader = true` 时） | 不裁切文字，`TransformOrigin.TopCenter` |
| `ELASTIC_SPRING_STIFFNESS` | `Float` | `220f` | `[50f, 600f]` | `ElasticMath.springDisplacement` | 单自由度弹簧刚度 k（m = 1） |
| `ELASTIC_SPRING_DAMPING_RATIO` | `Float` | `0.82f` | `[0.5f, 1.0f]` | 同上 | 欠阻尼，ζ < 1 |
| `ELASTIC_REST_THRESHOLD_DP` | `Float` | `0.5f` | `(0f, 2f]` | 回弹结束判定 | `|offset| < 阈值` 即归零，禁止残留抖动 |
| `ELASTIC_REFRESH_HANDOFF_DP` | `Float` | `48f` | `(0f, MAX]` | `ElasticRefreshGate` | 超阈值且 `refreshable = true` 才交回 `PullToRefreshBox` |
| `ELASTIC_HORIZONTAL_MAX_DP` | `Float` | `12f` | `[0f, 32f]` | `AbyssEdgeEffect` | 首/末页横向边界弹性位移上限 |
| `ELASTIC_EDGE_TILT_DEG` | `Float` | `0f`（v0.2 起，N-ANIM-002 FR-006⑥ 调 0） | `[0f, 4f]` | 同上 | 边界倾斜上限，Mono / reducedMotion 关闭；机制保留，默认零倾斜（换页零晃动根治） |
| `ELASTIC_ENABLED` | `Boolean` | `true` | `{true, false}` | 弹性总闸 | 实际生效再与 `PagingNavState.motionEnabled` 取与 |

### 2.3 形状与兼容（C 组）

| 字段 | 类型 | 默认 | 合法范围 | 消费方 | 说明 |
| --- | --- | --- | --- | --- | --- |
| `BNV_ACTIVE_INDICATOR_CORNER_DP` | `Float` | `16f` | `[0f, 16f]` | `Theme.Abyss.Paging` 的 `shapeAppearance` | 不得超过 `AbyssShapes.large`（16dp） |
| `BNV_LABEL_VISIBILITY` | `PagingLabelVisibility` | `LABELED` | `{LABELED}`（v1 锁死） | BNV | 四标签常显，关闭选中显隐/位移动画 |
| `EDGE_EFFECT_STRETCH_MIN_SDK` | `Int` | `31` | `{31}` | `AbyssEdgeEffect` | `SDK_INT >= 31` 用 stretch 语义；26–30 走 `onPull` 兜底 |
| `HEADER_ELASTIC_ENABLED` | `Boolean` | `false` | `{false}`（v1 锁死） | 预留 | 开放问题 O-8（Header 随横滑拉伸）若采纳，升 v2 开启 |

---

## 3. 契约代码（实现基线）

```kotlin
// core/common/src/main/kotlin/com/abyss/tools/core/common/PagingMotionTokens.kt
package com.abyss.tools.core.common

enum class PagingLabelVisibility { LABELED }

/**
 * abyss-paging-motion-v1 —— 分页过渡壳动效唯一数值来源。
 * 纯 JVM：零 Android / 零 Compose / 零 View 依赖（ARC-008）。
 * 字段语义变更须升 v2 并同步 N-UI-004 / DC-020 / QA-008。
 */
object PagingMotionTokens {
    const val CONTRACT_VERSION: String = "abyss-paging-motion-v1"

    // A · Flat Paging
    const val FLAT_SCROLL_DURATION_MS: Int = 220
    const val FLAT_PARALLAX: Float = 0f
    const val FLAT_ALPHA: Float = 1f
    const val FLAT_SCALE: Float = 1f
    const val FLAT_TRANSLATION_Z: Float = 0f
    const val OFFSCREEN_PAGE_LIMIT: Int = 1
    const val FLAT_SNAP_DISTANCE_RATIO: Float = 0.5f
    const val FLING_MOMENTUM_ENABLED: Boolean = false
    const val TOUCH_SLOP_RATIO: Float = 1.2f

    // B · Elastic Overscroll
    const val ELASTIC_MAX_OFFSET_DP: Float = 96f
    const val ELASTIC_RESISTANCE: Float = 2.0f
    const val ELASTIC_TOPBAR_STRETCH_MAX_DP: Float = 24f
    const val ELASTIC_SPRING_STIFFNESS: Float = 220f
    const val ELASTIC_SPRING_DAMPING_RATIO: Float = 0.82f
    const val ELASTIC_REST_THRESHOLD_DP: Float = 0.5f
    const val ELASTIC_REFRESH_HANDOFF_DP: Float = 48f
    const val ELASTIC_HORIZONTAL_MAX_DP: Float = 12f
    const val ELASTIC_EDGE_TILT_DEG: Float = 0f
    const val ELASTIC_ENABLED: Boolean = true

    // C · 形状与兼容
    const val BNV_ACTIVE_INDICATOR_CORNER_DP: Float = 16f
    val BNV_LABEL_VISIBILITY: PagingLabelVisibility = PagingLabelVisibility.LABELED
    const val EDGE_EFFECT_STRETCH_MIN_SDK: Int = 31
    const val HEADER_ELASTIC_ENABLED: Boolean = false

    /** 启动期校验：返回全部违规项；空列表 = 契约有效。调用方不得静默使用默认值。 */
    fun validate(): List<String> = buildList {
        fun check(name: String, ok: Boolean) { if (!ok) add(name) }
        check("FLAT_SCROLL_DURATION_MS", FLAT_SCROLL_DURATION_MS in 120..400)
        check("OFFSCREEN_PAGE_LIMIT", OFFSCREEN_PAGE_LIMIT in 1..2)
        check("TOUCH_SLOP_RATIO", TOUCH_SLOP_RATIO in 1.0f..2.0f)
        check("ELASTIC_MAX_OFFSET_DP", ELASTIC_MAX_OFFSET_DP in 0f..160f)
        check("ELASTIC_RESISTANCE", ELASTIC_RESISTANCE in 1.0f..5.0f)
        check("ELASTIC_SPRING_STIFFNESS", ELASTIC_SPRING_STIFFNESS in 50f..600f)
        check("ELASTIC_SPRING_DAMPING_RATIO", ELASTIC_SPRING_DAMPING_RATIO in 0.5f..1.0f)
        check("ELASTIC_REST_THRESHOLD_DP", ELASTIC_REST_THRESHOLD_DP > 0f && ELASTIC_REST_THRESHOLD_DP <= 2f)
        check("ELASTIC_REFRESH_HANDOFF_DP", ELASTIC_REFRESH_HANDOFF_DP > 0f && ELASTIC_REFRESH_HANDOFF_DP <= ELASTIC_MAX_OFFSET_DP)
        check("ELASTIC_HORIZONTAL_MAX_DP", ELASTIC_HORIZONTAL_MAX_DP in 0f..32f)
        check("ELASTIC_EDGE_TILT_DEG", ELASTIC_EDGE_TILT_DEG in 0f..4f)
        check("BNV_ACTIVE_INDICATOR_CORNER_DP", BNV_ACTIVE_INDICATOR_CORNER_DP in 0f..16f)
        check("frozen-flat", FLAT_PARALLAX == 0f && FLAT_ALPHA == 1f && FLAT_SCALE == 1f &&
            FLAT_TRANSLATION_Z == 0f && !FLING_MOMENTUM_ENABLED && !HEADER_ELASTIC_ENABLED)
    }
}
```

```kotlin
// core/common/src/main/kotlin/com/abyss/tools/core/common/ElasticMath.kt
package com.abyss.tools.core.common

import kotlin.math.exp
import kotlin.math.sqrt
import kotlin.math.sin
import kotlin.math.cos

/** 弹性数学（纯 JVM、无状态、可单测）；View 层只负责把 dp 换算成 px 并驱动 ValueAnimator。 */
object ElasticMath {
    /** 阻尼位移：渐近 MAX，小位移斜率 1/R。rawDp <= 0 返回 0f。 */
    fun offsetOf(rawDp: Float): Float {
        if (rawDp <= 0f || rawDp.isNaN() || rawDp.isInfinite()) return 0f
        val max = PagingMotionTokens.ELASTIC_MAX_OFFSET_DP
        val r = PagingMotionTokens.ELASTIC_RESISTANCE
        return (max * (1f - exp(-rawDp / (max * r)))).coerceIn(0f, max)
    }

    /**
     * 欠阻尼弹簧闭式解（m = 1）：
     *   ωn = sqrt(k), ζ = dampingRatio, ωd = ωn * sqrt(1 - ζ²)
     *   x(t) = e^(-ζωn t) * [ x0 cos(ωd t) + (v0 + ζωn x0)/ωd * sin(ωd t) ]
     * 用于 ValueAnimator 逐帧取位移；t 单位秒，x0/v0 单位 dp。
     */
    fun springDisplacement(tSec: Float, x0: Float, v0: Float = 0f): Float {
        if (tSec <= 0f) return x0
        val k = PagingMotionTokens.ELASTIC_SPRING_STIFFNESS
        val z = PagingMotionTokens.ELASTIC_SPRING_DAMPING_RATIO.coerceIn(0.5f, 0.999f)
        val wn = sqrt(k)
        val wd = wn * sqrt(1f - z * z)
        val decay = exp(-z * wn * tSec)
        return decay * (x0 * cos(wd * tSec) + ((v0 + z * wn * x0) / wd) * sin(wd * tSec))
    }

    /** 是否已达静止判据（调用方把 px 结果换算回 dp 后比较）。 */
    fun atRest(offsetDp: Float): Boolean =
        kotlin.math.abs(offsetDp) < PagingMotionTokens.ELASTIC_REST_THRESHOLD_DP
}
```

> 实现约束：View 层**不得**另写阻尼/弹簧插值；`ValueAnimator` 只按帧回调 `ElasticMath.springDisplacement(tSec, x0)` 并把 dp 转 px。这样避免引入 `androidx.dynamicanimation`（`N-UI-004` D6），且数学可在纯 JVM 单测钉死。

---

## 4. 与 `motionScheme` / 既有动效体系的边界

| 层 | 数值来源 | 职责 |
| --- | --- | --- |
| 旧壳（flag 关） | `MaterialTheme.motionScheme`（fast / default / slow × spatial / effects） | 原样保留，`abyssQuickTransition` / `screenFadeSpec` 零改动 |
| 过渡壳 View 层 | `PagingMotionTokens` + `ElasticMath` | Flat Paging / 弹性 / 落点 / 边界效果 |
| 过渡壳 Compose 层 | `rememberReducedMotion()` / `LocalMonoTheme` / `RenderSafeMode` | **只做开关**，不提供第二套数值 |
| 颜色 / 形状 | `core:designsystem` 的 role 与 `AbyssShapes` | 不在本契约内定义任何色值 |

**红线**：`tools/ui_token_lint.py` 对 `:app/ui/paging/**` 新增扫描——自写 `tween(` / `spring(` / `ValueAnimator.ofFloat(数字字面量, …)` / `ObjectAnimator` 硬编码时长一律拦截；确需例外须登记白名单并带过期版本，过期行报错。

---

## 5. 失败语义（fail-closed）

- `PagingMotionTokens.validate()` 非空 → **拒绝启用过渡壳**：关闭 `PAGING_BRIDGE_V1`、走旧壳、给人话提示（不静默改用默认值），并把违规字段写入诊断日志（`:app` 侧调用 `DiagnosticsLog`，`core:common` 保持纯 JVM 只返回违规列表）；
- `ElasticMath.offsetOf` 遇到 `NaN` / `Infinity` / 负位移 → 返回 `0f`，不抛、不猜测；
- `ELASTIC_REFRESH_HANDOFF_DP > ELASTIC_MAX_OFFSET_DP` 视为契约违规（validate 覆盖）；
- 未声明 `refreshable = true` 的页面，下拉超过阈值**只回弹不刷新**（`N-UI-004` D5）；
- `EDGE_EFFECT_STRETCH_MIN_SDK` 在 `SDK_INT < 31` 时走 `onPull` 兜底，禁止反射 `RecyclerView` 私有字段；
- 减少动效 / Mono / SafeMode / LowRam 命中任一 → `motionEnabled = false`，所有 B 组字段不参与运行期计算（不是「把数值调小」，而是整条动效链路关闭）。

---

## 6. 版本演进

| 规则 | 内容 |
| --- | --- |
| v1 冻结字段 | `FLAT_PARALLAX` / `FLAT_ALPHA` / `FLAT_SCALE` / `FLAT_TRANSLATION_Z` / `FLING_MOMENTUM_ENABLED` / `BNV_LABEL_VISIBILITY` / `HEADER_ELASTIC_ENABLED` / `EDGE_EFFECT_STRETCH_MIN_SDK` |
| 允许变更 | 只增新字段；或在合法范围内调整默认数值（需同步 §2 表格、单测、`N-UI-004` §9 与 `QA-008`） |
| 语义变更 | 必须升 `abyss-paging-motion-v2`，同步 `N-UI-004` / `ADR-018` / 本文件 / `SPEC-INDEX.md`，并在 `AC-061` 门禁复核 |
| 不进发布链 | 本契约不写入 `version.json` / `patches.json` / `plugins.json`，不参与 detached 签名与数据补丁链 |

---

## 7. 单测与门禁

| 用例 | 断言 |
| --- | --- |
| `PagingMotionTokensTest.validate_default` | `validate().isEmpty()` |
| `PagingMotionTokensTest.frozen_fields` | v1 冻结字段逐字等于 §3 默认值 |
| `PagingMotionTokensTest.range_guard` | 构造越界副本（通过反射或测试替身）逐一返回违规字段名 |
| `ElasticMathTest.offset_monotonic` | `offsetOf` 单调递增且 `<= MAX`；`rawDp → ∞` 渐近 `MAX` |
| `ElasticMathTest.offset_invalid` | `0f` / 负值 / `NaN` / `Infinity` 一律 `0f` |
| `ElasticMathTest.spring_converges` | `springDisplacement(t, x0)` 在有限时间内落入 `atRest()` 判据，不发散 |
| `ElasticMathTest.spring_t0` | `t = 0` 返回 `x0`，不跳变 |

**门禁**：`bash tools/local_gate.sh --jvm` / `ui_token_lint.py`（新增 `:app/ui/paging/**` 扫描路径）/ `spec_lint.py` / `QA-008` 追溯登记 / `landmark_check.py`（`PagingMotionTokens` / `ElasticMath` 地标）。

---

## 8. 依赖与风险

**依赖**：`ARC-006`（motionScheme 归口）、`ARC-008`（纯 JVM 边界）、`N-UI-004`（消费方）、`ADR-018`（过渡窗口）。

**风险**

- 若实现层为图省事在 `ElasticOverScrollLayout` 内另写插值公式，本契约即失去单一事实源意义 → 由 `ui_token_lint` 扫描 + 代码走查双重拦截；
- `FLAT_SCROLL_DURATION_MS` 需靠自定义 `LinearLayoutManager` 达成，若实现层放弃换算而直接接受 VP2 原生时长，须在 `N-UI-004` 变更记录中显式登记偏差，不得静默；
- 本契约是编译期常量，灰度期若需按设备档位动态调参，应另立 `abyss-paging-motion-v2` 并保留纯 JVM 校验，不得在 View 层直接改常量。

---

## 9. 变更记录

| 版本 | 日期 | 说明 |
| --- | --- | --- |
| 0.1 | 2026-12-10 | 随 `N-UI-004` / `ADR-018` 同批创建：定义 `abyss-paging-motion-v1` 编译期常量契约（A/B/C 三组共 24 字段）、`ElasticMath` 阻尼与弹簧闭式解、fail-closed 校验、motionScheme 边界、单测与门禁。状态：设计稿 · 待评审。 |
| 0.2 | 2026-12-10 | 实现落地：`PagingMotionTokens` / `ElasticMath` 落 `core:common`（纯 JVM，`validate()` 校验内核参数化供单测构造越界副本——const 字段编译期内联，反射改写不可行，走 §7 允许的测试替身路线）；`PagingMotionTokensTest` / `ElasticMathTest` 七用例；`ui_token_lint.py` 接入 `:app/ui/paging/**` T3c/T3d 扫描与白名单过期版本 fail-closed；地标双登记。状态转「已实现 · 待同批评审」。 |
| 0.3 | 2026-12-10 | **消费方接线（N-UI-004 P2~P4）**：`FlatPageTransformer` 恒定量（FLAT_ALPHA/FLAT_SCALE/FLAT_TRANSLATION_Z）走 A 组锁死 token；`ElasticOverScrollLayout` 接 `ELASTIC_ENABLED` 与门 + `offsetOf`/`springDisplacement` 闭式解采样；`AbyssEdgeEffect` 消费 `ELASTIC_HORIZONTAL_MAX_DP`(12f) / `ELASTIC_EDGE_TILT_DEG`(1.5f)；BNV `labelVisibilityMode` 经 `BNV_LABEL_VISIBILITY` 契约映射；增量函数 `springSettleDurationSec(x0, v0)`（回弹收敛时长上界：T3d 红线下 ValueAnimator duration 的派生来源）与 `TIME_ORIGIN_SEC`（闭式解采样时间原点：T3c 红线下 ofFloat 区间起点）—— v1 只增不减；`ElasticMathTest` 增 3 例（收敛时长有限性 / 低于阈值归零 / 采样区间收敛）。 |
