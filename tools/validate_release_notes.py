#!/usr/bin/env python3
"""
N-ENG-010 发布说明质量门禁（M1, P0）。

规约（对应规格 N-ENG-010）：
  1. version.json 的 notes 字段不得直接等于 PR 标题（如 "Merge PR #4: ..."）；
  2. notes 至少 3 条要点（以 - / * / 数字. 开头），非空、非纯空白；
  3. breaking change 必须出现在首条要点并显著标注（BREAKING / ⚠ / 不兼容 /
     升级注意）；
  4. notes 长度必须在 20 ~ 4000 字符之间；
  5. notes 的任一条目不得以 GitHub 自动生成的合并消息开头
     （"Merge pull request #N from …" / "Merge branch …" / "auto-merge …"），
     列表项、非首行同样适用。

返回码：
  0  → 合格
  1  → 不合格（门禁失败，CI 拒绝发布）
  2  → 文件无法读取 / JSON 解析错误

使用：
  python3 tools/validate_release_notes.py Abyss-Tools-Release/version.json
  python3 tools/validate_release_notes.py Abyss-Tools-Release/changelog.json --entry-latest
  python3 tools/validate_release_notes.py --markdown docs/release-notes/v0.9.18.md

B-05 收口（2026-11-27）：
  - changelog.json 的 notes 允许结构化数组（join 换行后校验）；
  - --markdown 模式：主仓 docs/release-notes/v*.md 逐文件校验
    （版本号从文件名提取），CI 不再因缺 latest.md 双跳过；
  - 校验逻辑抽到 notes_gate.py 与 publish_release.py 共用同一入口
    （发布侧 fail-closed：notes 不合格 → 拒绝发布，而非发布后补审）。

C-01 收口（2026-12-08）：
  - --cross-version 模式：扫描目录内全部 v*.md，同一 PR 归属引用
    （行尾 `(#N)` / 全角 `（#N）`，即提交主题的归属后缀）只允许出现
    在一份说明里 —— 跨版本重复直接红灯（旧聚合窗口污染的回归守卫）。
"""

from __future__ import annotations

import json
import re
import sys
from pathlib import Path


PR_TITLE_PATTERNS = [
    re.compile(r"^Merge (PR|pull request) #\d+", re.IGNORECASE),
    re.compile(r"^Merge branch ", re.IGNORECASE),
    re.compile(r"^auto-merge", re.IGNORECASE),
    re.compile(r"^chore\(release\):", re.IGNORECASE),
    re.compile(r"^bump v?\d", re.IGNORECASE),
]

# 规则 5「notes 不得包含 GitHub 自动生成的合并消息」—— 旧实现只在首行做
# `^` 锚定匹配，于是两条真实绕过都整篇过门禁：
#   A. '- Merge pull request #12 from a/b'   （行首 '-' 让 ^Merge 失配）
#   B. 第二条要点写 'Merge branch main …'      （只看首行 / 只锚首行）
# 现在：先剥掉 markdown 行首装饰（标题 / 列表 / 引用），再逐行扫全篇。
# 锚定「行首」而非「全文包含」：GitHub 生成的合并消息恒以这些词开头，
# 而「新增自动合并（auto-merge）开关」这类正常功能描述不会被误杀。
MERGE_NOISE_PATTERNS = [
    re.compile(r"^Merge (pull request|PR) #\d+", re.IGNORECASE),
    re.compile(r"^Merge (remote-tracking )?branch\b", re.IGNORECASE),
    re.compile(r"^auto-merge\b", re.IGNORECASE),
]

# 行首装饰：'## ' / '- ' / '1. ' / '> '，可叠加（如 '> - '）。
LINE_PREFIX = re.compile(r"^\s*(?:#{1,6}\s+|[-*+]\s+|\d+[.)]\s+|>\s+)*")

# C-01 跨版本归属断言：行尾 PR 引用（提交主题的归属后缀）。半角/全角括号
# 都认；只认行尾形态 —— 正文里的「回退 #150」「(issue #116)」「(CI #427
# 实证)」是对别的对象的提及，不是本行要点的归属 PR，不计入。
TRAILING_PR_REF = re.compile(r"[（(]#(\d+)[)）]\s*$")

# B-05 精确化：只识别「声明形态」—— 原列表含裸 "不兼容"/"⚠"，
# 描述性句子（如「防止静默拉到不兼容清单」「权限面板标注 ⚠ 会上传数据」）
# 会误触发首条要点强制，实测 v0.9.10/v0.9.16 双双假阳性。
BREAKING_KEYWORDS = ("BREAKING", "breaking change", "破坏性变更", "升级注意")
BULLET_PREFIX = re.compile(r"^\s*(?:[-*]|\d+[.)])\s+")

# 占位符：ASCII 用字母边界（LOOKAROUND 而非 \b —— 紧邻中文时 \b 不成立），
# 中文占位符按原样匹配（无大小写概念），补齐常见写法。
PLACEHOLDER_PATTERNS = [
    re.compile(r"(?<![A-Za-z])todo(?![A-Za-z])", re.IGNORECASE),
    re.compile(r"(?<![A-Za-z])tbd(?![A-Za-z])", re.IGNORECASE),
    re.compile(r"(?<![A-Za-z])xxx(?![A-Za-z])", re.IGNORECASE),
    re.compile(r"待补充"),
    re.compile(r"待填写"),
    re.compile(r"尚未填写"),
]


def fail(msg: str) -> None:
    print(f"::error::{msg}", file=sys.stderr)
    sys.exit(1)


def load_notes_from_version_json(path: Path) -> tuple[str, str]:
    try:
        data = json.loads(path.read_text(encoding="utf-8"))
    except Exception as e:
        print(f"::error::无法解析 {path}: {e}", file=sys.stderr)
        sys.exit(2)
    notes = data.get("notes") or ""
    version = data.get("versionName") or data.get("tag") or "?"
    return notes, version


def load_latest_from_changelog(path: Path) -> tuple[str, str]:
    try:
        data = json.loads(path.read_text(encoding="utf-8"))
    except Exception as e:
        print(f"::error::无法解析 {path}: {e}", file=sys.stderr)
        sys.exit(2)
    # 真实 schema（abyss-changelog-v1）：顶层 latest = 当前版本，history =
    # 历史版本。旧实现误读 history[0]（恰为上一版），latest 判定错位。
    latest = data.get("latest")
    if latest is None:
        history = data.get("history") or data.get("versions") or []
        if not history:
            fail("changelog 既无 latest 也无 history")
        latest = history[0] if isinstance(history, list) else next(iter(history.values()))
    raw_notes = latest.get("notes") or ""
    # B-05：changelog notes 允许结构化数组（逐行要点）—— join 换行后校验
    notes = "\n".join(raw_notes) if isinstance(raw_notes, list) else raw_notes
    version = latest.get("versionName") or latest.get("tag") or "?"
    return notes, version


def stripped_lines(text: str) -> list[tuple[int, str]]:
    """逐行剥掉 markdown 行首装饰，返回 (1-based 行号, 内容)。"""
    return [
        (no, LINE_PREFIX.sub("", line).strip())
        for no, line in enumerate(text.splitlines(), 1)
    ]


def count_bullets(text: str) -> int:
    count = 0
    for line in text.splitlines():
        if BULLET_PREFIX.match(line):
            count += 1
    return count


def first_bullet(text: str) -> str:
    for line in text.splitlines():
        if BULLET_PREFIX.match(line):
            return BULLET_PREFIX.sub("", line).strip()
    return text.strip()


def validate(notes: str, version: str) -> None:
    n = notes.strip()
    if not n:
        fail(f"v{version} 发布说明为空：notes 字段必须填写，不允许 PR 标题自动填充")

    if len(n) < 20:
        fail(f"v{version} 发布说明过短（{len(n)} 字符）：至少 20 字符，必须说明用户影响")
    if len(n) > 4000:
        fail(f"v{version} 发布说明过长（{len(n)} 字符）：超过 4000 字符，请精简")

    body = [(no, line) for no, line in stripped_lines(n) if line]
    first_line = body[0][1] if body else ""
    for pat in PR_TITLE_PATTERNS:
        if pat.search(first_line):
            fail(
                f"v{version} 发布说明疑似直接使用 PR/合并提交标题："
                f"'{first_line[:80]}'。N-ENG-010 要求至少 3 条要点，禁止"
                f"用自动生成的合并信息作 notes。"
            )

    # 规则 5：合并消息关键词全篇禁入（不限于首行，且先剥行首装饰）
    for no, line in body:
        for pat in MERGE_NOISE_PATTERNS:
            if pat.search(line):
                fail(
                    f"v{version} 发布说明第 {no} 行含 GitHub 自动生成的合并消息："
                    f"'{line[:80]}'。请改写为用户可感知的变更要点。"
                )

    bullets = count_bullets(n)
    if bullets < 3:
        fail(
            f"v{version} 发布说明仅识别到 {bullets} 条要点（要求 ≥ 3）。"
            f"请以 '- ' 或数字编号列出用户可感知的变更。"
        )

    # breaking change 检查：若 notes 包含 BREAKING 关键词，则必须出现在第一条要点
    lower = n.lower()
    has_breaking = any(k.lower() in lower for k in BREAKING_KEYWORDS)
    if has_breaking:
        first = first_bullet(n)
        if not any(k.lower() in first.lower() for k in BREAKING_KEYWORDS):
            fail(
                f"v{version} 发布说明包含 breaking change 相关关键词，"
                f"但未放在首条要点显著标注。N-ENG-010 要求 breaking 内容"
                f"必须是第一条并明确提示。"
            )

    # 不允许占位符：ASCII 词按「字母边界 + 大小写不敏感」判，中文补常见写法。
    # 旧实现是大小写敏感的裸子串匹配，两头都错：
    #   · 'todo' / 'XXX' / 'Tbd' / '尚未填写' 全部漏检（假通过）；
    #   · 'TODOList' 这类词内出现反被误杀。
    for pat in PLACEHOLDER_PATTERNS:
        hit = pat.search(n)
        if hit is not None:
            fail(
                f"v{version} 发布说明包含占位符 '{hit.group(0)}'，发布前必须填写完整"
            )

    print(f"✅ v{version} 发布说明质量门禁通过：{len(n)} 字符 / {bullets} 条要点")


def load_notes_from_markdown(path: Path) -> tuple[str, str]:
    """B-05：主仓 docs/release-notes/v*.md 模式 —— 全文作 notes，
    版本号从文件名提取（v0.9.18.md → 0.9.18）。"""
    m = re.match(r"^v(\d+\.\d+\.\d+)\.md$", path.name)
    if not m:
        fail(f"文件名形态非法（需 vX.Y.Z.md）: {path.name}")
    return path.read_text(encoding="utf-8"), m.group(1)


def cross_version_check(dir_path: Path) -> None:
    """C-01：同一 PR 归属引用只允许出现在首次发布版本的说明里。

    根因：旧聚合窗口固定取最近 50 条提交（gen_release_note 已修），同一
    PR 重复写进连续多版说明 —— 实测 v0.11.51 列了 #158–#167 十条旧 PR，
    而它真正随本版发布的只有一条直推提交。本断言保证窗口再污染时当场
    红灯，而不是把旧 PR 重复推给每版的更新日志读者。
    """
    files = sorted(dir_path.glob("v*.md"))
    if not files:
        fail(f"目录内没有任何 v*.md：{dir_path}")
    owner: dict[str, str] = {}
    for f in files:
        for no, line in enumerate(f.read_text(encoding="utf-8").splitlines(), 1):
            m = TRAILING_PR_REF.search(line.rstrip())
            if not m:
                continue
            pr = m.group(1)
            if pr in owner and owner[pr] != f.name:
                fail(
                    f"PR #{pr} 的归属引用同时出现在 {owner[pr]} 与 {f.name}"
                    f"（{f.name} 第 {no} 行）—— 每个 PR 只归属其首次发布"
                    f"版本的说明（C-01 / N-ENG-010）"
                )
            owner.setdefault(pr, f.name)
    print(f"✓ 跨版本归属断言通过：{len(files)} 份说明 / {len(owner)} 个 PR 引用无跨文件重复")


def self_test() -> int:
    """门禁自身回归自检（--self-test）：一组「必须被拒」的坏输入夹具。

    · 占位符（TODO / 待补充 等）必须被拒并点名占位符；
    · 合并消息（'Merge branch …'）须全篇扫描，列表项亦适用，且行号准确；
    · 合法发布说明不许误报。
    """
    import contextlib
    import io

    failed = 0

    def check(desc: str, ok: bool, detail: str = "") -> None:
        nonlocal failed
        if ok:
            print(f"[self-test] ✓ {desc}")
        else:
            failed += 1
            print(f"[self-test] ✗ {desc} {detail}", file=sys.stderr)

    def run(notes: str) -> tuple[int, str]:
        buf = io.StringIO()
        try:
            with contextlib.redirect_stderr(buf), contextlib.redirect_stdout(buf):
                validate(notes, "0.0.1")
            return 0, buf.getvalue()
        except SystemExit as e:
            return (e.code if isinstance(e.code, int) else 1), buf.getvalue()

    # 夹具 1：占位符 —— 必须被拒并点名（大小写不敏感，'TODO' 也算）
    code, out = run("- 新增 x 功能说明文案\n- 修复 y 问题说明文案\n- TODO 待补充")
    check(
        "占位符必须被拒并点名（TODO）",
        code == 1 and "占位符" in out and "TODO" in out,
        f"→ code={code} {out!r}",
    )

    # 夹具 2：合并消息全篇扫描 —— 第三行 'Merge branch …' 必须报，行号=3
    code, out = run(
        "- 新增 x 功能说明文案\n- 修复 y 问题说明文案\n- Merge branch main into dev"
    )
    check(
        "合并消息须全篇扫描且行号正确（第 3 行）",
        code == 1 and "第 3 行" in out,
        f"→ code={code} {out!r}",
    )

    # 反例：合法发布说明不许误报
    code, out = run(
        "- 新增省电优化开关\n- 修复工具箱控制台在横屏下错位\n- 提升后台保活稳定性"
    )
    check("合法发布说明不许误报", code == 0, f"→ code={code} {out!r}")

    # C-01：跨版本归属断言 —— 同一 PR 引用在两份说明里必须被拒；
    # 行内提及（非行尾归属）与全角括号各验一例。
    import tempfile

    def run_cross(files: dict[str, str]) -> tuple[int, str]:
        with tempfile.TemporaryDirectory() as td:
            d = Path(td)
            for name, text in files.items():
                (d / name).write_text(text, encoding="utf-8")
            buf = io.StringIO()
            try:
                with contextlib.redirect_stdout(buf), contextlib.redirect_stderr(buf):
                    cross_version_check(d)
                return 0, buf.getvalue()
            except SystemExit as e:
                return (e.code if isinstance(e.code, int) else 1), buf.getvalue()

    code, out = run_cross({
        "v0.0.1.md": "# v0.0.1 发布要点\n\n- 修复某问题 (#101)\n- 新增某功能说明文案\n- 优化某流程说明文案\n",
        "v0.0.2.md": "# v0.0.2 发布要点\n\n- 窗口污染把旧 PR 带进来 (#101)\n- 新增另一个功能说明\n- 优化另一个流程说明\n",
    })
    check(
        "跨版本重复 PR 必须被拒并点名两份文件",
        code == 1 and "v0.0.1.md" in out and "v0.0.2.md" in out and "#101" in out,
        f"→ code={code} {out!r}",
    )

    code, out = run_cross({
        "v0.0.1.md": "# v0.0.1 发布要点\n\n- 撤销某功能（回退 #90） (#91)\n- 新增某功能说明文案\n- 优化某流程说明文案\n",
        "v0.0.2.md": "# v0.0.2 发布要点\n\n- 新功能先行（大字 + 徽章）（#141）\n- 另一条要点说明文案\n- 第三条要点说明文案\n",
    })
    check(
        "行内提及/全角括号不误报（归属只认行尾后缀）",
        code == 0,
        f"→ code={code} {out!r}",
    )

    if failed:
        print(f"[self-test] ✗ {failed} 例不符 —— 发布说明门禁回归失败", file=sys.stderr)
        return 1
    print("[self-test] ✓ validate_release_notes 全部夹具符合预期")
    return 0


def main(argv: list[str]) -> int:
    # ── 可选：门禁自身回归自检（python3 tools/validate_release_notes.py --self-test）
    if "--self-test" in argv:
        return self_test()
    if len(argv) < 2:
        print(__doc__)
        return 2
    if "--markdown" in argv:
        idx = argv.index("--markdown")
        if idx + 1 >= len(argv):
            fail("--markdown 需要一个文件参数")
        path = Path(argv[idx + 1])
        if not path.exists():
            fail(f"文件不存在: {path}")
        notes, version = load_notes_from_markdown(path)
        validate(notes, version)
        return 0
    if "--cross-version" in argv:
        idx = argv.index("--cross-version")
        if idx + 1 >= len(argv):
            fail("--cross-version 需要一个目录参数（如 docs/release-notes）")
        path = Path(argv[idx + 1])
        if not path.is_dir():
            fail(f"目录不存在: {path}")
        cross_version_check(path)
        return 0
    path = Path(argv[1])
    if not path.exists():
        fail(f"文件不存在: {path}")
    if "--entry-latest" in argv or path.name == "changelog.json":
        notes, version = load_latest_from_changelog(path)
    else:
        notes, version = load_notes_from_version_json(path)
    validate(notes, version)
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
