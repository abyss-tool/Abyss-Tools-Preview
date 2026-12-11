#!/usr/bin/env python3
"""ui_state_matrix.py —— 四态控件四通道完备性门禁（M3E 改版 §10 第 2 项）。

D-2 裁决的静态守卫：EffectBadge 的四态（APPLIED / REVERTED / BLOCKED /
PROFILE_ONLY）必须同时具备四个表达通道 —— 颜色 role / 图标 / 形状 / 文案，
缺一即红。防止后人把状态退化回「一个绿点」（M3E 改版 §5 组件清单的
StatusChip 行验收：色彩不得单独表意）。

检查项（对 core/designsystem/component/EffectBadge.kt 做结构断言）：
  M1  EffectBadgeTone 枚举四值齐全且 label 非空（文案通道）；
  M2  每个枚举值在 containerColor / contentColor / badgeIcon / badgeShape
      四个映射的 when 分支里各出现一次（颜色 ×2 / 图标 / 形状通道）；
  M3  APPLIED 不得映射 error 系 role；PROFILE_ONLY 不得映射 primary /
      secondary 系 role（「仅档案」不是成功 —— D-2 红线）；
  M4  EffectBadge 本体必须带 semantics contentDescription（完整语义朗读，
      不只读数字或颜色）。

退出码：0 = 通过；1 = 违规；2 = 环境错误。
用法：
  python3 tools/ui_state_matrix.py
  python3 tools/ui_state_matrix.py --self-test
"""

from __future__ import annotations

import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
BADGE = ROOT / "core/designsystem/src/main/kotlin/com/abyss/tools/core/designsystem/component/EffectBadge.kt"

TONES = ("APPLIED", "REVERTED", "BLOCKED", "PROFILE_ONLY")
MAPPERS = ("containerColor", "contentColor", "badgeIcon", "badgeShape")


def check(text: str) -> list[str]:
    problems: list[str] = []

    # M1 枚举四值 + 非空 label
    for tone in TONES:
        m = re.search(rf'{tone}\("([^"]*)"\)', text)
        if not m:
            problems.append(f"[M1] EffectBadgeTone.{tone} 枚举值或 label 缺失")
        elif not m.group(1).strip():
            problems.append(f"[M1] EffectBadgeTone.{tone} label 为空（文案通道退化）")

    # M2 四通道映射完备：每个 mapper 的 when 块里每个 tone 恰好一次
    for mapper in MAPPERS:
        m = re.search(
            rf"fun EffectBadgeTone\.{mapper}\(\)[^}}]*?when \(this\) \{{(.*?)\}}",
            text,
            re.S,
        )
        if not m:
            problems.append(f"[M2] 映射函数 {mapper} 不存在（通道缺失）")
            continue
        body = m.group(1)
        for tone in TONES:
            n = len(re.findall(rf"EffectBadgeTone\.{tone}\b", body))
            if n != 1:
                problems.append(
                    f"[M2] {mapper} 映射中 {tone} 出现 {n} 次（应恰好 1 —— 通道不完整）"
                )

    # M3 语义红线：APPLIED 不进 error 系；PROFILE_ONLY 不进 primary/secondary 系
    err = re.search(r"EffectBadgeTone\.APPLIED\s*->\s*MaterialTheme\.colorScheme\.error\w*", text)
    if err:
        problems.append("[M3] APPLIED 映射到 error 系 role（读回一致不是错误）")
    po = re.search(
        r"EffectBadgeTone\.PROFILE_ONLY\s*->\s*MaterialTheme\.colorScheme\.(primary|secondary)\w*",
        text,
    )
    if po:
        problems.append("[M3] PROFILE_ONLY 映射到 primary/secondary 系 role（仅档案不是成功 —— D-2 红线）")

    # M4 完整语义朗读
    if "contentDescription" not in text:
        problems.append("[M4] EffectBadge 缺 contentDescription（TalkBack 只能读颜色）")
    return problems


def main() -> int:
    if not BADGE.exists():
        print(f"[ui-state-matrix] ✗ 找不到 {BADGE.relative_to(ROOT)}")
        return 2
    problems = check(BADGE.read_text(encoding="utf-8"))
    if problems:
        print(f"[ui-state-matrix] ✗ {len(problems)} 处四通道退化：")
        for p in problems:
            print(f"  {p}")
        return 1
    print("[ui-state-matrix] ✓ 通过：四态 × 四通道（颜色/图标/形状/文案）矩阵完备")
    return 0


def self_test() -> int:
    """坏实现必须被拒（N-ENG-001 [7/9] 基线：防规则失灵静默放行）。"""
    good = """
enum class EffectBadgeTone(val label: String) {
    APPLIED("读回一致"), REVERTED("已回滚"), BLOCKED("被拦截"), PROFILE_ONLY("仅档案"),
}
fun EffectBadgeTone.containerColor() = when (this) {
    EffectBadgeTone.APPLIED -> MaterialTheme.colorScheme.primaryContainer
    EffectBadgeTone.REVERTED -> MaterialTheme.colorScheme.errorContainer
    EffectBadgeTone.BLOCKED -> MaterialTheme.colorScheme.surfaceContainerHigh
    EffectBadgeTone.PROFILE_ONLY -> MaterialTheme.colorScheme.surfaceContainerLow
}
fun EffectBadgeTone.contentColor() = when (this) {
    EffectBadgeTone.APPLIED -> MaterialTheme.colorScheme.onPrimaryContainer
    EffectBadgeTone.REVERTED -> MaterialTheme.colorScheme.onErrorContainer
    EffectBadgeTone.BLOCKED -> MaterialTheme.colorScheme.onSurface
    EffectBadgeTone.PROFILE_ONLY -> MaterialTheme.colorScheme.onSurfaceVariant
}
fun EffectBadgeTone.badgeIcon() = when (this) {
    EffectBadgeTone.APPLIED -> Icons.Rounded.CheckCircle
    EffectBadgeTone.REVERTED -> Icons.Rounded.Undo
    EffectBadgeTone.BLOCKED -> Icons.Rounded.Lock
    EffectBadgeTone.PROFILE_ONLY -> Icons.Rounded.Description
}
fun EffectBadgeTone.badgeShape() = when (this) {
    EffectBadgeTone.APPLIED -> MaterialTheme.shapes.full
    EffectBadgeTone.REVERTED -> MaterialTheme.shapes.small
    EffectBadgeTone.BLOCKED -> MaterialTheme.shapes.medium
    EffectBadgeTone.PROFILE_ONLY -> MaterialTheme.shapes.medium
}
// contentDescription = "$stateText，$honestLabel"
"""
    bad_cases = [
        (good.replace('BLOCKED("被拦截")', 'BLOCKED("")'), "M1 空 label"),
        (good.replace("EffectBadgeTone.BLOCKED -> Icons.Rounded.Lock\n", ""), "M2 图标通道缺 BLOCKED"),
        (good.replace(
            "EffectBadgeTone.APPLIED -> MaterialTheme.colorScheme.primaryContainer",
            "EffectBadgeTone.APPLIED -> MaterialTheme.colorScheme.errorContainer"), "M3 APPLIED 进 error 系"),
        (good.replace(
            "EffectBadgeTone.PROFILE_ONLY -> MaterialTheme.colorScheme.surfaceContainerLow",
            "EffectBadgeTone.PROFILE_ONLY -> MaterialTheme.colorScheme.primaryContainer"), "M3 PROFILE_ONLY 进 primary 系"),
        (good.replace('contentDescription = "$stateText，$honestLabel"', ""), "M4 缺 contentDescription"),
    ]
    ok = True
    # 好实现不许误报
    if check(good):
        print("  [✗] 合法四通道实现被误报")
        ok = False
    else:
        print("  [✓] 合法四通道实现零误报")
    for sample, label in bad_cases:
        probs = check(sample)
        mark = "✓" if probs else "✗"
        if not probs:
            ok = False
        print(f"  [{mark}] {label} → {'拒（' + '; '.join(probs[:1]) + '…）' if probs else '未拒（规则失灵）'}")
    print(f"[ui-state-matrix] 自测{'全部通过' if ok else '存在失败'}")
    return 0 if ok else 1


if __name__ == "__main__":
    if "--self-test" in sys.argv:
        sys.exit(self_test())
    sys.exit(main())
