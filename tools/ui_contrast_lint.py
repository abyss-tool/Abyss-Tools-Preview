#!/usr/bin/env python3
"""ui_contrast_lint.py —— 承载信息 Text 显式取色门禁（ARC-013 §7.2 / N-UI-001 D-03）。

规则（N-UI-001 D-03 根因的回归防线：material3 LocalContentColor 缺省纯黑，
深色 / Mono 档页面底色近黑时，未显式取色的 Text 黑底黑字近乎不可见）：
  扫描面（feature/plugins/src/main —— ARC-013 全量适配落地的首个功能域，
  扩面随后续适配批次推进）内每个 `Text(` 调用必须：
    1. 显式 `color =`（或 `contentColor =`）；或
    2. 位于组件托管容器内 —— Button 族 / AlertDialog / M3 FilterChip 等
       由组件向 content 提供 LocalContentColor 的调用面（嵌套括号域判定）。

豁免：
  - /src/test/ 与 /src/androidTest/：夹具不拦；
  - tools/ui_contrast_whitelist.txt：显式登记的存量例外（fail-closed：
    每条必须带 <ARC-013> 关联编号与理由，未登记即红；对已无命中的过期
    白名单行同样报错，防过期债务）。

退出码：0 = 通过；1 = 存在违规；2 = 运行环境错误。
用法：
  python3 tools/ui_contrast_lint.py             # 人类可读报告
  python3 tools/ui_contrast_lint.py --self-test # 门禁自测（坏输入必须被拒）
"""

from __future__ import annotations

import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
WHITELIST = ROOT / "tools" / "ui_contrast_whitelist.txt"
WHITELIST_TAG = "ARC-013"

# 扫描面：ARC-013 已全量适配的功能域（扩面前先适配、后扩面，不一刀切全仓）。
# N-UI-002 PR-2（D-02 批次 1/4）：+ 门面五页（dashboard / navhub / plugins /
# settings / onboarding，plugins 域 N-UI-001 零回退）。
# N-UI-002 PR-3（D-02 批次 2/4）：+ 系统工具域七页（syspower / shizukukit /
# battery / guard / terminal / scriptlab / appmgr）。
# N-UI-002 PR-4（D-02 批次 3/4）：+ 伪装与数据域七页（disguise / blueprint /
# backup / sandbox / privacyguard / netaudit / media）。
# N-UI-002 PR-5（D-02 批次 4/4，收口）：+ 美化四页（island / wallpaper /
# qrcraft / widgets）与背景 / 交互两域 —— 扫描面覆盖全部 feature/*（AC-002）。
SCAN_ROOTS = tuple(
    f"feature/{d.name}/src/main"
    for d in sorted((ROOT / "feature").iterdir())
    if d.is_dir()
)

# 词边界：拦 `Text(`，放 `MyText(` / `.Text(`（限定调用）；注释与字符串先剔除
TEXT_CALL = re.compile(r"(?<![\w.])Text\s*\(")
# 显式取色：color = / contentColor = （named 实参）
COLOR_ARG = re.compile(r"\b(?:color|contentColor)\s*=")

# 组件托管容器：组件向 content lambda 提供 LocalContentColor（含限定名形态，
# 如 androidx.compose.material3.FilterChip）。词边界保证 IconButton( 不匹配
# Button 规则、MyButton( 不被误豁免。
#
# N-UI-002 PR-2（FR-003 / D-02）追加三类「向 label/content 提供 LocalContentColor
# 的 M3 调用面」——与 Button 族同构（组件自带状态化取色，强行显式 color =
# 会冻结焦点 / 选中态配色，违反「保持 Material 3 风格」硬约束 1）：
#   TextField / OutlinedTextField —— label / placeholder / trailingIcon 由
#     字段按焦点态供给颜色；
#   SegmentedButton —— label / content 按选中态供给颜色；
#   AssistChip / InputChip —— label 由 chip 的 labelColor 供给。
# N-UI-002 PR-3（FR-003 / D-02）追加：
#   PlainTooltip / RichTooltip —— tooltip 容器向 content 供给反色系
#     LocalContentColor（inverseSurface 系）；
#   FloatingActionButton / ExtendedFloatingActionButton —— FAB 族向
#     text / icon content 供给 contentColor（与 Button 族同构）；
#   SearchBar / DockedSearchBar —— placeholder / input 由 SearchBar 按
#     状态供给颜色（PR-3：appmgr 搜索条）。
MANAGED_CALLS = (
    "Button",
    "TextButton",
    "OutlinedButton",
    "ElevatedButton",
    "FilledTonalButton",
    "AlertDialog",
    "FilterChip",
    "DropdownMenuItem",
    "ListItem",
    "Snackbar",
    "TextField",
    "OutlinedTextField",
    "SegmentedButton",
    "AssistChip",
    "InputChip",
    "PlainTooltip",
    "RichTooltip",
    "FloatingActionButton",
    "ExtendedFloatingActionButton",
    "SearchBar",
    "DockedSearchBar",
)
_MANAGED_ALT = "|".join(re.escape(name) for name in MANAGED_CALLS)
# N-UI-002 PR-3：纯尾随 lambda 调用（如 `PlainTooltip { Text(…) }`，无括号）
# 同属托管面 —— 括号或花括号起始均匹配。
MANAGED_CALL = re.compile(
    r"(?<![\w])(?:[\w.]+\.)?(?:" + _MANAGED_ALT + r")\s*[\({]"
)


def strip_noise(src: str) -> str:
    """剔除注释与字符串字面量（保换行 —— 行号必须与原文件一致）。"""
    out: list[str] = []
    i, n = 0, len(src)
    while i < n:
        ch = src[i]
        if src.startswith("//", i):
            j = src.find("\n", i)
            end = n if j < 0 else j
            out.append(" " * (end - i))
            i = end
        elif src.startswith("/*", i):
            j = src.find("*/", i + 2)
            end = n if j < 0 else j + 2
            seg = src[i:end]
            out.append("".join(c if c == "\n" else " " for c in seg))
            i = end
        elif src.startswith('"""', i):
            j = src.find('"""', i + 3)
            end = n if j < 0 else j + 3
            seg = src[i:end]
            out.append("".join(c if c == "\n" else " " for c in seg))
            i = end
        elif ch == '"':
            j = i + 1
            while j < n:
                if src[j] == "\\":
                    j += 2
                elif src[j] == '"':
                    break
                else:
                    j += 1
            end = min(j + 1, n)
            out.append(" " * (end - i))
            i = end
        else:
            out.append(ch)
            i += 1
    return "".join(out)


def _matching_paren(src: str, open_idx: int) -> int:
    """返回 open_idx（左括号下标）配对的右括号下标；未闭合返回 -1。"""
    depth = 0
    for i in range(open_idx, len(src)):
        if src[i] == "(":
            depth += 1
        elif src[i] == ")":
            depth -= 1
            if depth == 0:
                return i
    return -1


def _matching_brace(src: str, open_idx: int) -> int:
    """返回 open_idx（左花括号下标）配对的右花括号下标；未闭合返回 -1。"""
    depth = 0
    for i in range(open_idx, len(src)):
        if src[i] == "{":
            depth += 1
        elif src[i] == "}":
            depth -= 1
            if depth == 0:
                return i
    return -1


def _managed_span(src: str, m: re.Match) -> tuple[int, int]:
    """托管容器括号域：调用名起点 → 配对右括号；若紧随尾随 lambda（Kotlin
    允许末参 lambda 提到括号外，如 `Button(…) { content }`），扩展到配对
    右花括号（Button 族 / FilterChip 的 label content 即在此）。
    纯尾随 lambda 调用（`PlainTooltip { … }`，无括号）：花括号域即全域。"""
    open_idx = m.end() - 1
    if src[open_idx] == "{":
        brace_end = _matching_brace(src, open_idx)
        if brace_end < 0:
            return (m.start(), -1)
        return (m.start(), brace_end)
    close_idx = _matching_paren(src, open_idx)
    if close_idx < 0:
        return (m.start(), -1)
    i = close_idx + 1
    while i < len(src) and src[i] in " \t\r\n":
        i += 1
    if i < len(src) and src[i] == "{":
        brace_end = _matching_brace(src, i)
        if brace_end >= 0:
            return (m.start(), brace_end)
    return (m.start(), close_idx)


def scan_source(src: str, managed_spans: list[tuple[int, int]] | None = None) -> list[tuple[int, str]]:
    """返回 [(行号, 违规摘录)]。managed_spans 为预计算的托管容器域。"""
    clean = strip_noise(src)
    managed = managed_spans if managed_spans is not None else [
        _managed_span(clean, m) for m in MANAGED_CALL.finditer(clean)
    ]
    violations: list[tuple[int, str]] = []
    for m in TEXT_CALL.finditer(clean):
        open_idx = m.end() - 1
        close_idx = _matching_paren(clean, open_idx)
        if close_idx < 0:
            # 未闭合（语法坏文件）：交给编译器，本门禁不重复报
            continue
        text_start = m.start()
        if any(s <= text_start and close_idx <= e for s, e in managed if e > 0):
            continue  # 组件托管 content（LocalContentColor 由组件提供）
        if COLOR_ARG.search(clean[open_idx + 1 : close_idx]):
            continue  # 显式取色
        line = clean.count("\n", 0, text_start) + 1
        raw_line = src.splitlines()[line - 1].strip() if line <= len(src.splitlines()) else ""
        violations.append((line, raw_line[:64]))
    return violations


def load_whitelist() -> dict[str, str]:
    """读白名单：路径 → 理由（缺关联编号的行即红，fail-closed）。"""
    entries: dict[str, str] = {}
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
        entries[path] = reason
    return entries


def scan(whitelist: dict[str, str]) -> tuple[list[str], list[str]]:
    """返回 (违规清单, 过期白名单行清单)。"""
    violations: list[str] = []
    stale: list[str] = []
    hit_paths: set[str] = set()
    for base in SCAN_ROOTS:
        base_dir = ROOT / base
        if not base_dir.is_dir():
            violations.append(f"扫描根不存在：{base}（门禁扫描面配置漂移）")
            continue
        for kt in base_dir.rglob("*.kt"):
            rel = kt.relative_to(ROOT).as_posix()
            src = kt.read_text(encoding="utf-8")
            found = scan_source(src)
            if not found:
                continue
            if rel in whitelist:
                # 登记存量：记录命中（供过期行检测），不报违规
                hit_paths.add(rel)
                continue
            for line, snippet in found:
                violations.append(f"[C1] {rel}:{line}  Text 未显式取色  …{snippet}…")
    for path in whitelist:
        if path not in hit_paths:
            stale.append(f"白名单行已过期（无命中，请删除）：{path}")
    return violations, stale


def main() -> int:
    try:
        whitelist = load_whitelist()
    except ValueError as e:
        print(f"[ui-contrast-lint] ✗ {e}")
        return 1
    violations, stale = scan(whitelist)
    problems = violations + stale
    if problems:
        print(f"[ui-contrast-lint] ✗ {len(problems)} 处问题（Text 未显式取色 / 过期白名单）：")
        for p in problems:
            print(f"  {p}")
        return 1
    print(
        f"[ui-contrast-lint] ✓ 通过：{len(SCAN_ROOTS)} 个扫描面 Text 显式取色完备"
        f"（白名单 {len(whitelist)} 项）"
    )
    return 0


def self_test() -> int:
    """门禁自测：坏输入必须被拒、好输入不许误报（N-ENG-001 [7/11] 基线纪律）。"""
    cases = [
        # (样本, 应报违规)
        ('Text("标题")', True),
        ('Text(\n    text = "标题",\n    style = MaterialTheme.typography.titleMedium,\n)', True),
        ('Text("标题", color = MaterialTheme.colorScheme.onSurface)', False),
        ('Text(\n    text = "标题",\n    style = MaterialTheme.typography.bodySmall,\n    color = MaterialTheme.colorScheme.onSurfaceVariant,\n)', False),
        ('Button(onClick = { done() }) { Text("确认") }', False),
        ('TextButton(onClick = dismiss) { Text("取消") }', False),
        ('androidx.compose.material3.FilterChip(selected = true, onClick = {}, label = { Text("arm64") })', False),
        ('AlertDialog(onDismissRequest = {}, title = { Text("摘要") })', False),
        ('MyText("自定义组件")', False),  # 词边界：MyText 不许误报
        ('SectionHeader(title = "分区")', False),  # 非 Text 调用不扫
        ('// Text("注释里的")', False),  # 注释剔除
        ('val s = "Text(没闭合也不报)"', False),  # 字符串剔除
    ]
    ok = True
    for sample, should_flag in cases:
        found = scan_source(sample)
        flagged = bool(found)
        mark = "✓" if flagged == should_flag else "✗"
        if flagged != should_flag:
            ok = False
        print(
            f"  [{mark}] {'报' if flagged else '放'}（期望{'报' if should_flag else '放'}）  {sample[:56]!r}"
        )

    # 托管容器嵌套域判定：Button 内嵌 Box 再嵌 Text 也在括号域内 → 放
    nested = "Button(onClick = {}) {\n    Box {\n        Text(\"按钮内容\")\n    }\n}"
    if scan_source(nested):
        print("  [✗] 托管容器嵌套 Box 的 Text 被误报（嵌套域判定失灵）")
        ok = False
    else:
        print("  [✓] 托管容器嵌套 Box 的 Text 放行（嵌套域判定生效）")

    # N-UI-002 PR-2：字段 / 分段按钮 / 辅助 chip 三类托管面 —— M3 状态化
    # 取色不得被显式 color = 冻结，也不许被本门禁误报。
    for managed_sample in (
        'OutlinedTextField(value = v, onValueChange = {}, label = { Text("包名") })',
        'TextField(value = v, onValueChange = {}, label = { Text("包名") })',
        'SegmentedButton(selected = true, onClick = {}, label = { Text("冷白") })',
        'AssistChip(onClick = {}, label = { Text("高清") })',
        'PlainTooltip { Text("返回") }',
        'ExtendedFloatingActionButton(text = { Text("清屏") }, onClick = {})',
        'SearchBar(query = q, onQueryChange = {}, placeholder = { Text("搜索") })',
    ):
        if scan_source(managed_sample):
            print(f"  [✗] M3 托管面被误报：{managed_sample[:48]!r}")
            ok = False
        else:
            print(f"  [✓] M3 托管面放行：{managed_sample[:48]!r}")

    # 白名单 fail-closed：缺关联编号的行必须被拒
    import tempfile

    with tempfile.NamedTemporaryFile(
        "w", suffix=".txt", delete=False, encoding="utf-8"
    ) as f:
        f.write("some/File.kt    # 只是理由没有编号\n")
        bad_path = f.name
    try:
        original = WHITELIST.read_text(encoding="utf-8") if WHITELIST.exists() else ""
        WHITELIST.write_text(
            original + "\n" + Path(bad_path).read_text(encoding="utf-8"),
            encoding="utf-8",
        )
        try:
            load_whitelist()
            print("  [✗] 缺关联编号的白名单行未被拒（fail-closed 失灵）")
            ok = False
        except ValueError:
            print("  [✓] 缺关联编号的白名单行被拒（fail-closed 生效）")
    finally:
        if original:
            WHITELIST.write_text(original, encoding="utf-8")
        else:
            WHITELIST.unlink(missing_ok=True)
        Path(bad_path).unlink(missing_ok=True)

    print(f"[ui-contrast-lint] 自测{'全部通过' if ok else '存在失败'}")
    return 0 if ok else 1


if __name__ == "__main__":
    if "--self-test" in sys.argv:
        sys.exit(self_test())
    sys.exit(main())
