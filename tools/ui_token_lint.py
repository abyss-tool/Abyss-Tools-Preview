#!/usr/bin/env python3
"""ui_token_lint.py —— 业务页硬编码 UI token 门禁（M3E 改版 §10 第 1 项）。

规则（ARC-006「业务页不硬编码色值」+ M3E 改版 D-1 的落地门禁）：
  业务页（feature/** 与 app/** 的 src/main Kotlin 源集）禁止：
    T1  Color(0x…            —— 颜色一律走 MaterialTheme.colorScheme 的 role
                                （或 core:designsystem 调色板层的静态语义色对）；
    T2  RoundedCornerShape(数字…) —— 形状一律走 MaterialTheme.shapes 十级阶梯；
    T3  tween( / spring(      —— 动效一律走 MaterialTheme.motionScheme 的六个
                                spec（物理弹簧参数由主题统一供给）。

DC-020 · abyss-paging-motion-v1 追加（分页过渡壳 View 层红线，仅
  app/**/ui/paging/** 生效）：
    T3c ValueAnimator.ofFloat(数字字面量, …) —— 弹性/回弹位移唯一来源是
       core:common 的 ElasticMath（阻尼与弹簧闭式解）+ PagingMotionTokens；
    T3d .setDuration(数字…) / .duration = 数字… —— 时长一律取
       PagingMotionTokens 常量（FLAT_SCROLL_DURATION_MS 等）；ObjectAnimator
       硬编码时长同罪。该路径例外除 <M3E-U4> 外必须带「过期:vX.Y.Z」
       过期版本，当前版本到达/超过过期线即报错（过期行报错，fail-closed）。

扫描面与豁免：
  - core/designsystem/**（含 glass 包）：调色板定义层，合法持有色值 /
    形状常量（Theme.kt 的 AbyssDarkColors 就是 Color(0xFF…) 的家）；
  - /src/test/ 与 /src/androidTest/：夹具不拦；
  - tools/ui_token_whitelist.txt：显式登记的存量例外（fail-closed：每条
    必须带 <M3E-U4> 关联编号与理由，未登记即红）—— 门禁只拦新增，存量
    随各页 M3E 改版迁移后删行（对已无命中的白名单行同样报错，防过期）。

退出码：0 = 通过；1 = 存在违规；2 = 运行环境错误。
用法：
  python3 tools/ui_token_lint.py             # 人类可读报告
  python3 tools/ui_token_lint.py --self-test # 门禁自测（坏输入必须被拒）
"""

from __future__ import annotations

import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
WHITELIST = ROOT / "tools" / "ui_token_whitelist.txt"
WHITELIST_TAG = "M3E-U4"

# DC-020 · abyss-paging-motion-v1：分页过渡壳 View 层（:app/ui/paging/**）。
# 消费方（N-UI-004 过渡壳）落位前先立门禁 —— 红线先于代码，不做事后追认。
PAGING_PATH_MARK = "/ui/paging/"
# 白名单过期版本标记：`过期:vX.Y.Z`；当前版本取 AppInfo.VERSION_NAME
# （CORE-002 版本单一事实源）—— 到达/超过过期线即过期（fail-closed）。
EXPIRY_RE = re.compile(r"过期[:：]\s*v(\d+)\.(\d+)\.(\d+)")
APPINFO = (
    ROOT / "core" / "common" / "src" / "main" / "kotlin" / "com" / "abyss"
    / "tools" / "core" / "common" / "AppInfo.kt"
)
APPINFO_VERSION_RE = re.compile(r'VERSION_NAME\s*:\s*String\s*=\s*"([^"]+)"')

# 扫描面：业务模块 main 源集（core:designsystem 是 token 定义层，豁免）
SCAN_ROOTS = ("feature", "app")
SRC_MAIN = "/src/main/"

RULES = {
    "T1": (re.compile(r"Color\(0[xX]"), "硬编码色值 → MaterialTheme.colorScheme role"),
    "T2": (re.compile(r"RoundedCornerShape\(\s*\d"), "圆角字面量 → MaterialTheme.shapes 阶梯"),
    "T3a": (re.compile(r"\btween\("), "自写 tween → motionScheme spec"),
    "T3b": (re.compile(r"\bspring\("), "自写 spring → motionScheme spec"),
}

# DC-020 §4 红线：仅 /ui/paging/ 文件启用（数字前负向后顾防 x0px 类
# 标识符误报；T3d 覆盖 .setDuration(数字 与 .duration = 数字两形态）。
PAGING_RULES = {
    "T3c": (
        re.compile(
            r"ValueAnimator\s*\.\s*ofFloat\s*\([^)]*?(?<![0-9A-Za-z_.])-?(?:\d+\.?\d*|\.\d+)"
        ),
        "ValueAnimator.ofFloat(数字字面量…) → ElasticMath.springDisplacement + PagingMotionTokens（DC-020 §4 红线）",
    ),
    "T3d": (
        re.compile(r"(?:\.\s*setDuration\s*\(\s*|\.\s*duration\s*=\s*)-?\d"),
        "硬编码时长（ValueAnimator/ObjectAnimator.setDuration 或 .duration）→ PagingMotionTokens 常量（DC-020 §4 红线）",
    ),
}

# N-ANIM-002 §5.3 / FR-011 T3e：换页链路文件（旧壳 AbyssRoot.kt +
# 过渡壳 PagingTabContent.kt）禁用 TAB 换页禁用符号 —— 换页位移只允许
# X 轴 1:1（sweep * it 履带语义，§3.2 单轴硬约束）；缩放 / 纵向位移是
# 「换页面很晃」的直接来源（症状②），与 motion_transition_lint M2 双保险。
TRANSITION_PATHS = {
    "app/src/main/kotlin/com/abyss/tools/ui/AbyssRoot.kt",
    "app/src/main/kotlin/com/abyss/tools/ui/paging/PagingTabContent.kt",
}
TRANSITION_RULES = {
    "T3e": (
        re.compile(
            r"\bscaleIn\s*\(|\bscaleOut\s*\(|\bslideInVertically\s*\(|\bslideOutVertically\s*\("
        ),
        "换页链路禁用符号（缩放 / 纵向位移）→ N-ANIM-002 零晃动：纯 X 轴 1:1（sweep * it）或圆形揭示",
    ),
}


def _current_version() -> tuple[int, int, int] | None:
    """读 AppInfo.VERSION_NAME（CORE-002 单一事实源）→ (major, minor, patch)。

    读不到返回 None：过期线判定失败必须 fail-closed，不得静默放过。
    """
    try:
        text = APPINFO.read_text(encoding="utf-8")
    except OSError:
        return None
    m = APPINFO_VERSION_RE.search(text)
    if not m:
        return None
    parts = m.group(1).split(".")
    try:
        return (int(parts[0]), int(parts[1]), int(parts[2]))
    except (IndexError, ValueError):
        return None


def load_whitelist() -> dict[str, dict]:
    """读白名单：路径 → {reason, expires, expired}（fail-closed）。

    - 每行必须带 <M3E-U4> 关联编号与理由（既有纪律不变）；
    - 带「过期:vX.Y.Z」的行：当前版本（AppInfo.VERSION_NAME）到达/超过
      过期线 → expired=True（scan 侧报「过期行」且不再豁免）；
    - DC-020：分页路径（/ui/paging/）例外必须带过期版本，缺失即红 ——
      分页红线例外是「限时债务」，不是永久许可。
    """
    entries: dict[str, dict] = {}
    if not WHITELIST.exists():
        return entries
    for raw in WHITELIST.read_text(encoding="utf-8").splitlines():
        line = raw.strip()
        if not line or line.startswith("#"):
            continue
        if "#" not in line:
            raise ValueError(f"白名单行缺理由注释：{line}")
        path, reason = line.split("#", 1)
        path = path.strip()
        reason = reason.strip()
        if not path or not reason:
            raise ValueError(f"白名单行不完整：{line}")
        if WHITELIST_TAG not in reason:
            raise ValueError(f"白名单行缺 {WHITELIST_TAG} 关联编号：{line}")
        m = EXPIRY_RE.search(reason)
        expires = (int(m.group(1)), int(m.group(2)), int(m.group(3))) if m else None
        expired = False
        if expires is not None:
            cur = _current_version()
            if cur is None:
                raise ValueError("AppInfo.VERSION_NAME 读取失败：白名单过期线无法判定（fail-closed）")
            if cur >= expires:
                expired = True
        if PAGING_PATH_MARK in path and expires is None:
            raise ValueError(f"分页路径例外必须带过期版本（过期:vX.Y.Z，DC-020 §4）：{line}")
        entries[path] = {"reason": reason, "expires": expires, "expired": expired}
    return entries


def scan(whitelist: dict[str, dict]) -> tuple[list[str], list[str]]:
    """返回 (违规清单, 过期白名单行清单)。"""
    violations: list[str] = []
    stale: list[str] = []
    hit_paths: set[str] = set()

    for base in SCAN_ROOTS:
        base_dir = ROOT / base
        if not base_dir.is_dir():
            continue
        for kt in base_dir.rglob("*.kt"):
            rel = kt.relative_to(ROOT).as_posix()
            if SRC_MAIN not in rel:
                continue
            text = kt.read_text(encoding="utf-8")
            # DC-020：分页过渡壳 View 层启用 T3c/T3d 加扫；
            # N-ANIM-002：换页链路文件（AbyssRoot / PagingTabContent）启用 T3e 加扫
            rules: dict[str, tuple[re.Pattern[str], str]] = dict(RULES)
            if PAGING_PATH_MARK in rel:
                rules.update(PAGING_RULES)
            if rel in TRANSITION_PATHS:
                rules.update(TRANSITION_RULES)
            entry = whitelist.get(rel)
            if entry is not None and entry["expired"]:
                # 过期例外不再是例外（DC-020 §4：过期行报错，见尾部清单）
                entry = None
            for rule_id, (pat, hint) in rules.items():
                for m in pat.finditer(text):
                    line_no = text.count("\n", 0, m.start()) + 1
                    if entry is not None:
                        # 登记存量：记录命中（供过期行检测），不报违规
                        hit_paths.add(rel)
                        break
                    violations.append(
                        f"[{rule_id}] {rel}:{line_no}  {m.group(0)!r}  → {hint}"
                    )
                    break  # 每文件每规则只报首个命中（报告可读性）

    # 过期白名单行：到期即报错（DC-020 过期版本线）；未到期但已无命中
    # （或文件不存在）→ 债务已清，删行。
    for path, entry in whitelist.items():
        if entry["expired"]:
            ver = ".".join(str(p) for p in entry["expires"])
            stale.append(f"白名单行已过过期版本 v{ver}（不再豁免，请删除或续期）：{path}")
        elif path not in hit_paths:
            stale.append(f"白名单行已过期（无命中，请删除）：{path}")
    return violations, stale


def main() -> int:
    try:
        whitelist = load_whitelist()
    except ValueError as e:
        print(f"[ui-token-lint] ✗ {e}")
        return 1
    violations, stale = scan(whitelist)
    problems = violations + stale
    if problems:
        print(f"[ui-token-lint] ✗ {len(problems)} 处问题（业务页硬编码 token / 过期白名单）：")
        for p in problems:
            print(f"  {p}")
        return 1
    print(f"[ui-token-lint] ✓ 通过：业务页零硬编码 token（存量白名单 {len(whitelist)} 文件全部仍有命中）")
    return 0


def self_test() -> int:
    """门禁自测：坏输入必须被拒、好输入不许误报（N-ENG-001 [7/9] 基线纪律）。"""
    import tempfile

    cases = [
        # (样本, 规则ID, 应拒)
        ("val c = Color(0xFF112233)", "T1", True),
        ("val c = Color(0x112233)", "T1", True),
        ("val c = MaterialTheme.colorScheme.primary", "T1", False),
        ("RoundedCornerShape(16.dp)", "T2", True),
        ("MaterialTheme.shapes.large", "T2", False),
        ("animateTo(1f, tween(260))", "T3a", True),
        ("motionScheme.fastSpatialSpec()", "T3a", False),
        ("animateFloatAsState(x, spring())", "T3b", True),
        ("val s = springtime", "T3b", False),  # 词边界：springtime 不许误报
        # DC-020 · T3c/T3d（分页 View 层）：字面量必须被拒，token 取值不许误报
        ("ValueAnimator.ofFloat(0f, 96f)", "T3c", True),
        ("ValueAnimator.ofFloat(startPx, endPx)", "T3c", False),
        ("ValueAnimator.ofFloat(x0px, y1px)", "T3c", False),  # 标识符内数字不许误报
        ("animator.setDuration(220)", "T3d", True),
        ("animator.duration = 220L", "T3d", True),
        ("animator.setDuration(PagingMotionTokens.FLAT_SCROLL_DURATION_MS.toLong())", "T3d", False),
        # N-ANIM-002 · T3e（换页链路）：缩放 / 纵向位移必须被拒，纯 X 平移不许误报
        ("scaleIn(initialScale = 0.985f)", "T3e", True),
        ("slideInVertically(spec) { dipPx }", "T3e", True),
        ("slideOutVertically(spec) { -dipPx }", "T3e", True),
        ("slideInHorizontally(tabSweepSpec) { sweep * it }", "T3e", False),
    ]
    ok = True
    for sample, rule_id, should_reject in cases:
        pat = (RULES | PAGING_RULES | TRANSITION_RULES)[rule_id][0]
        rejected = pat.search(sample) is not None
        mark = "✓" if rejected == should_reject else "✗"
        if rejected != should_reject:
            ok = False
        print(f"  [{mark}] {rule_id} {sample!r} → {'拒' if rejected else '放'}（期望{'拒' if should_reject else '放'}）")

    # 白名单 fail-closed：缺关联编号的行必须被拒
    with tempfile.NamedTemporaryFile("w", suffix=".txt", delete=False, encoding="utf-8") as f:
        f.write("some/File.kt    # 只是理由没有编号\n")
        bad_path = f.name
    try:
        original = WHITELIST.read_text(encoding="utf-8")
        WHITELIST.write_text(
            original + "\n" + Path(bad_path).read_text(encoding="utf-8"), encoding="utf-8"
        )
        try:
            load_whitelist()
            print("  [✗] 缺关联编号的白名单行未被拒（fail-closed 失灵）")
            ok = False
        except ValueError:
            print("  [✓] 缺关联编号的白名单行被拒（fail-closed 生效）")
    finally:
        WHITELIST.write_text(original, encoding="utf-8")
        Path(bad_path).unlink(missing_ok=True)

    # DC-020 fail-closed：分页路径例外必须带过期版本；过期线到期即红
    original = WHITELIST.read_text(encoding="utf-8")
    cur = _current_version()
    try:
        if cur is None:
            print("  [✗] AppInfo.VERSION_NAME 读取失败，过期线夹具无法执行")
            ok = False
        else:
            # 夹具 1：分页路径缺过期版本 → 必须拒
            WHITELIST.write_text(
                original
                + "\napp/src/main/kotlin/com/abyss/tools/ui/paging/NoVer.kt    # <M3E-U4> <DC-020> 想永久豁免\n",
                encoding="utf-8",
            )
            try:
                load_whitelist()
                print("  [✗] 分页例外缺过期版本未被拒（fail-closed 失灵）")
                ok = False
            except ValueError:
                print("  [✓] 分页例外缺过期版本被拒（fail-closed 生效）")
            # 夹具 2：过期线已到（v0.0.1 ≤ 当前版本）→ expired=True
            WHITELIST.write_text(
                original
                + "\napp/src/main/kotlin/com/abyss/tools/ui/paging/Old.kt    # <M3E-U4> <DC-020> 过期:v0.0.1 临时降级\n",
                encoding="utf-8",
            )
            entries = load_whitelist()
            if entries.get("app/src/main/kotlin/com/abyss/tools/ui/paging/Old.kt", {}).get("expired") is True:
                print("  [✓] 过期线已到的分页例外标记 expired")
            else:
                print("  [✗] 过期线已到的分页例外未标记 expired")
                ok = False
            # 夹具 3：过期线未到（下一 major）→ expired=False（限时例外有效）
            nxt = f"v{cur[0] + 1}.0.0"
            WHITELIST.write_text(
                original
                + f"\napp/src/main/kotlin/com/abyss/tools/ui/paging/New.kt    # <M3E-U4> <DC-020> 过期:{nxt} 限时\n",
                encoding="utf-8",
            )
            entries = load_whitelist()
            if entries.get("app/src/main/kotlin/com/abyss/tools/ui/paging/New.kt", {}).get("expired") is False:
                print("  [✓] 未到过期线的分页例外保持有效")
            else:
                print("  [✗] 未到过期线的分页例外被误判过期")
                ok = False
    finally:
        WHITELIST.write_text(original, encoding="utf-8")

    print(f"[ui-token-lint] 自测{'全部通过' if ok else '存在失败'}")
    return 0 if ok else 1


if __name__ == "__main__":
    if "--self-test" in sys.argv:
        sys.exit(self_test())
    sys.exit(main())
