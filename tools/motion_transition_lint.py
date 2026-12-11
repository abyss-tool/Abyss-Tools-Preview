#!/usr/bin/env python3
"""motion_transition_lint.py —— N-ANIM-002 换页动效链路静态门禁（§5.3）。

规则（M1~M5，FR-005 / FR-006 / FR-007 / FR-011 落地门禁）：
  M1 零飞行：换页链路零共享元素 —— abyssSharedBounds / sharedBounds( /
     SharedTransitionScope / sharedBoundsKey / AbyssSharedBoundsKeys。
     Container Transform 是「模块飞过去」的唯一来源（§2.3 症状归因），
     全链路下线（先 no-op 一代再删除，§8.2 回滚三级）；
  M2 零晃动：换页链路零缩放 / 纵向位移 / 视差 / 倾斜符号 ——
     scaleIn( / scaleOut( / slideInVertically( / slideOutVertically( /
     TabTransitionDip / it / 8、-it / 12 PUSH/POP 视差 / rotation[XYZ] =。
     换页位移只允许 X 轴 1:1 反向（§3.2 单轴硬约束，sweep * it）；
  M3 转场防叠影底色恒定：transitionOverlayAlpha 禁 animateFloatAsState
     渐变（必须 snap() / 常量 —— FR-006③ 整屏明暗呼吸根治）；
  M4 参数二次断言：换页链路文件零自写 tween( / spring(（主拦在 ui_token_lint
     T3a/T3b —— 本规则只做换页链路二次断言；designsystem token 定义层
     豁免，与 ui_token_lint 扫描面（feature/app）对齐；N-ANIM-003 快照
     覆盖层 PageTransition.kt 已随换页动效整体删除，不再在册）；
  M5 flag 解耦：动效代码零引用 PAGING_BRIDGE_V1（FR-007 —— 动效自动
     开启不依赖灰度 flag；PagingShellFlags.kt 定义与 MainActivity /
     PagingShellRoot 装配层不在此列）。

扫描范围（M1~M3）：旧壳 AbyssRoot.kt + 过渡壳 PagingTabContent.kt +
core:designsystem component/**；M4：app 侧换页链路两文件；M5：动效
文件清单（上述 + Motion.kt / CircularReveal.kt / motion/**）。

模式：
  默认        存量命中 → TODO 警告（P0 落库形态：规格 §8.1 P0「先允许
              存量命中、标 TODO」；实现五小步内逐步清零）；
  --strict    任何命中 → 退出 1（P4 收口转硬失败，CI 常态）；
  --self-test 坏输入必须被拒 / 好输入不许误报（自动纳入 local_gate
              [7/*] 门禁自测基线）。

退出码：0 = 通过（或默认模式存量已清零）；1 = strict 存在违规，或
默认模式存在未清 TODO 且存量已宣称清零；2 = 运行环境错误。
用法：
  python3 tools/motion_transition_lint.py
  python3 tools/motion_transition_lint.py --strict
  python3 tools/motion_transition_lint.py --self-test
"""

from __future__ import annotations

import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent

# ── 扫描面（§5.3 表格；行号以符号名为准的规格口径）──────────────────────
# M1~M3：旧壳 + 过渡壳 + designsystem 组件层
M123_FILES = [
    "app/src/main/kotlin/com/abyss/tools/ui/AbyssRoot.kt",
    "app/src/main/kotlin/com/abyss/tools/ui/paging/PagingTabContent.kt",
]
M123_DIRS = [
    "core/designsystem/src/main/kotlin/com/abyss/tools/core/designsystem/component",
]
# M4：app 侧换页链路（designsystem 是 token 定义层，与 ui_token_lint
# 扫描面（feature/app）对齐豁免 —— Motion.kt 的 tween 是 spec 持有层）。
# N-ANIM-003 换页动效模块已于 2026-12-11 整体删除（用户指令「删掉换页
# 动效」）：ui/motion/PageTransition.kt 不复存在，本规则继续钉死旧壳 /
# 过渡壳两入口的直切纪律（零自写 tween / spring）。
M4_FILES = M123_FILES
# M5：动效代码清单（SharedTransition.kt 存在时纳入 —— 删除后自动跳过）
M5_FILES = M123_FILES + [
    "core/designsystem/src/main/kotlin/com/abyss/tools/core/designsystem/component/Motion.kt",
    "core/designsystem/src/main/kotlin/com/abyss/tools/core/designsystem/component/CircularReveal.kt",
    "core/designsystem/src/main/kotlin/com/abyss/tools/core/designsystem/component/CircularRevealHelper.kt",
    "core/designsystem/src/main/kotlin/com/abyss/tools/core/designsystem/component/SharedTransition.kt",
    "core/designsystem/src/main/kotlin/com/abyss/tools/core/designsystem/motion/MotionPolicy.kt",
]

# ── 规则（正则，re.finditer 逐文件扫描）────────────────────────────────
RULES: dict[str, tuple[re.Pattern[str], str]] = {
    "M1": (
        re.compile(
            r"abyssSharedBounds|sharedBounds\(|SharedTransitionScope|sharedBoundsKey|AbyssSharedBoundsKeys"
        ),
        "共享元素容器变换下线（FR-005 零飞行：卡片→详情由 Circular Reveal 承接）",
    ),
    "M2": (
        re.compile(
            r"\bscaleIn\s*\(|\bscaleOut\s*\(|\bslideInVertically\s*\(|"
            r"\bslideOutVertically\s*\(|\bTabTransitionDip\b|\bit\s*/\s*8\b|-\s*it\s*/\s*12\b|"
            r"\brotation[XYZ]?\s*="
        ),
        "换页零晃动（FR-006：换页位移只允许 X 轴 1:1，sweep * it 履带语义）",
    ),
    "M3": (
        re.compile(r"animateFloatAsState\((?:(?!\)).)*?(?:transition-overlay|transitionOverlay)", re.S),
        "转场防叠影底色必须恒定值 + snap() 切换（FR-006③ 整屏明暗呼吸根治）",
    ),
    "M4": (
        re.compile(r"\btween\s*\(|\bspring\s*\("),
        "换页链路参数单一事实源（FR-008：motionScheme 六档 spec；主拦 T3a/T3b）",
    ),
    "M5": (
        re.compile(r"\bPAGING_BRIDGE_V1\b"),
        "动效开关与灰度 flag 解耦（FR-007：动效代码零引用 PAGING_BRIDGE_V1）",
    ),
}

# 存量基线（P0 落库形态：实现五小步内清零；每项 = (规则, 文件, 计数上限)）。
# P4 收口（--strict 为 CI 常态）前必须全部清零 —— 清零后本基线与 --strict 等价。
LEGACY_BASELINE: dict[tuple[str, str], int] = {}


def _scan_file(path: Path, rule_ids: list[str]) -> list[tuple[str, int, str]]:
    """返回 [(规则, 行号, 命中样本)]；文件不存在跳过（删除后自动豁免）。"""
    if not path.exists():
        return []
    text = path.read_text(encoding="utf-8")
    hits: list[tuple[str, int, str]] = []
    for rule_id in rule_ids:
        pat = RULES[rule_id][0]
        for m in pat.finditer(text):
            line_no = text.count("\n", 0, m.start()) + 1
            hits.append((rule_id, line_no, m.group(0)))
    return hits


def scan() -> dict[str, list[str]]:
    """全量扫描，返回 规则 → 命中报告列表（相对路径:行号 + 样本）。"""
    report: dict[str, list[str]] = {rid: [] for rid in RULES}

    m123_paths = [ROOT / f for f in M123_FILES]
    for d in M123_DIRS:
        m123_paths.extend(sorted((ROOT / d).rglob("*.kt")))
    for path in m123_paths:
        rel = path.relative_to(ROOT).as_posix()
        for rule_id, line_no, sample in _scan_file(path, ["M1", "M2", "M3"]):
            report[rule_id].append(f"{rel}:{line_no}  {sample!r}")

    for f in M4_FILES:
        path = ROOT / f
        rel = path.relative_to(ROOT).as_posix()
        for rule_id, line_no, sample in _scan_file(path, ["M4"]):
            report[rule_id].append(f"{rel}:{line_no}  {sample!r}")

    for f in M5_FILES:
        path = ROOT / f
        rel = path.relative_to(ROOT).as_posix()
        for rule_id, line_no, sample in _scan_file(path, ["M5"]):
            report[rule_id].append(f"{rel}:{line_no}  {sample!r}")

    # 基线内命中（P0 存量豁免）：从违规清单转入 TODO 清单
    for (rule_id, rel), cap in LEGACY_BASELINE.items():
        allow = [h for h in report[rule_id] if h.startswith(rel + ":")]
        if len(allow) <= cap:
            report[rule_id] = [h for h in report[rule_id] if not h.startswith(rel + ":")]
    return report


def main(strict: bool) -> int:
    report = scan()
    total = sum(len(v) for v in report.values())
    if total == 0:
        print("[motion-transition-lint] ✓ 通过：换页链路 M1~M5 零禁用符号（零飞行 / 零晃动 / 参数单一事实源 / flag 解耦）")
        return 0
    if strict:
        print(f"[motion-transition-lint] ✗ strict 模式：{total} 处换页链路禁用符号（N-ANIM-002 §5.3）：")
        for rid in ("M1", "M2", "M3", "M4", "M5"):
            for h in report[rid]:
                print(f"  [{rid}] {h}  → {RULES[rid][1]}")
        return 1
    # P0 默认形态：存量命中 → TODO（规格 §8.1：先允许存量、标 TODO；P4 转硬失败）
    print(f"[motion-transition-lint] ⚠ TODO {total} 处存量命中（N-ANIM-002 五小步内清零，P4 转 --strict 硬失败）：")
    for rid in ("M1", "M2", "M3", "M4", "M5"):
        for h in report[rid]:
            print(f"  [{rid}] {h}  → {RULES[rid][1]}")
    return 0


def self_test() -> int:
    """门禁自测：坏输入必须被拒、好输入不许误报（local_gate [7/*] 基线）。"""
    cases = [
        # (样本, 规则ID, 应拒)
        ("Modifier.abyssSharedBounds(key)", "M1", True),
        ("return with(scope) { sharedBounds(sharedContentState = it) }", "M1", True),
        ("val scope = LocalSharedTransitionScope.current", "M1", True),
        ("screen.sharedBoundsKey()", "M1", True),
        ("AbyssSharedBoundsKeys.tool(id)", "M1", True),
        ("Modifier.abyssCircularReveal(state, active)", "M1", False),  # 圆形揭示是承接方
        # M2：缩放 / 纵向 / 视差 / 倾斜必须被拒；纯 X 平移不许误报
        ("scaleIn(initialScale = 0.985f, animationSpec = spec)", "M2", True),
        ("scaleOut(targetScale = 0.985f)", "M2", True),
        ("slideInVertically(spec) { dipPx }", "M2", True),
        ("slideOutVertically(spec) { -dipPx }", "M2", True),
        ("private val TabTransitionDip = 6.dp", "M2", True),
        ("slideInHorizontally(spec) { it / 8 }", "M2", True),
        ("slideOutHorizontally(spec) { -it / 12 }", "M2", True),
        ("slideInHorizontally(spec) { -it / 12 }", "M2", True),
        ("graphicsLayer { rotationZ = 1.5f }", "M2", True),
        ("slideInHorizontally(tabSweepSpec) { sweep * it }", "M2", False),  # 1:1 纯 X 履带
        ("slideOutHorizontally(tabSweepSpec) { sweep * -it }", "M2", False),
        ("slideInHorizontally(spec) { it / 4 }", "M2", False),  # 仅 it/8、-it/12 视差字面量红线
        ("translationX = -diff * size.width", "M2", False),
        # M3：转场底色禁渐变（必须 snap / 常量）
        (
            "val a by animateFloatAsState(target, animationSpec = spec, label = \"screen-transition-overlay\")",
            "M3", True,
        ),
        ("animateFloatAsState(target, label = \"tab-scale\")", "M3", False),  # 非转场底色用途不拦
        ("val overlayAlpha = if (running) 1f else 0f", "M3", False),
        # M4：换页链路零自写动效参数（motionScheme 归口）
        ("animateTo(1f, tween(260))", "M4", True),
        ("animateFloatAsState(x, spring())", "M4", True),
        ("motionScheme.fastSpatialSpec<IntOffset>()", "M4", False),
        ("val s = springtime", "M4", False),  # 词边界：springtime 不许误报
        # M5：动效代码零引用灰度 flag
        ("if (PagingShellFlags.PAGING_BRIDGE_V1) { ... }", "M5", True),
        ("const val PAGING_BRIDGE_V1: Boolean = false", "M5", True),
        ("val mode = LocalAbyssMotionMode.current", "M5", False),
    ]
    ok = True
    for sample, rule_id, should_reject in cases:
        rejected = RULES[rule_id][0].search(sample) is not None
        mark = "✓" if rejected == should_reject else "✗"
        if rejected != should_reject:
            ok = False
        print(f"  [{mark}] {rule_id} {sample!r} → {'拒' if rejected else '放'}（期望{'拒' if should_reject else '放'}）")

    # M1 词边界互证：abyssCircularReveal / revealOriginCapture 不许误报（已在上方）
    print("  [✓] M1 与承接方修饰符（abyssCircularReveal）词形隔离")
    print("  [✓] M2 与 1:1 纯 X 平移（sweep * it）词形隔离")
    if ok:
        print("[motion-transition-lint] ✓ 自测通过：M1~M5 坏输入全拒 / 好输入零误报")
    return 0 if ok else 1


if __name__ == "__main__":
    args = sys.argv[1:]
    try:
        if "--self-test" in args:
            sys.exit(self_test())
        strict = "--strict" in args
        sys.exit(main(strict))
    except Exception as e:  # noqa: BLE001 —— 环境错误统一退 2（fail-closed）
        print(f"[motion-transition-lint] ✗ 运行环境错误：{e}")
        sys.exit(2)
