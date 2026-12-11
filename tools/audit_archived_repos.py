#!/usr/bin/env python3
"""
N-ENG-009 · 归档仓历史清单漂移审计（M1，P2）。

背景（HUB-014 漂移台账）：14 个归档插件仓中 6 仓 plugin.json 的
repo / patchChannel 仍指向旧组织 Ultra-Guru —— GitHub 归档仓只读
不可改，治理方式为「台账登记 + 持续审计」，绝不让漂移值被现网索引
采纳（FR-001/FR-002：不复活、不进 plugins.json）。
2026-12-08（C-06）：补登第 14 仓 abyss-plugin-virtual-machine
（ADR-100 Linux 插件解耦时归档，实测无漂移）—— 此前台账漏登，
README「14 个归档仓」与台账 13 仓口径漂移。

检查项（全部 fail-closed）：
  1. 台账与 HUB-014 规格 md 双向一致：14 仓名逐仓互查（防脚本/文档漂移）；
  2. 每仓 plugin.json 的 repo 字段与台账登记值一致 —— 出现台账未登记的
     新漂移（仓库改名 / 字段被改）即失败（FR-001 归档快照不得再动）；
  3. 归档仓 GitHub API archived=true（HUB-014 AC-002；--offline 跳过）；
  4. 主仓测试夹具 plugins-index.json 不含任何归档 id（HUB-014 AC-001）；
  5. PluginFrameworkTest retired 集合覆盖全部 13 个归档 id（FR-004）。

用法：
  python3 tools/audit_archived_repos.py            # 全量（需网络）
  python3 tools/audit_archived_repos.py --offline  # 跳过 GitHub API 网络检查
  python3 tools/audit_archived_repos.py --self-test  # 门禁自身回归自检（离线）

环境变量：GITHUB_TOKEN（可选，只读即可，用于提高 API 限额）。
"""

from __future__ import annotations

import json
import re
import sys
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
HUB014 = ROOT / "docs" / "abyss-specs" / "04-插件生态" / "HUB-014-14个归档插件仓治理.md"
FIXTURE = ROOT / "core" / "plugin" / "src" / "test" / "resources" / "plugins-index.json"
TEST = ROOT / "core" / "plugin" / "src" / "test" / "kotlin" / "com" / "abyss" / "tools" / "core" / "plugin" / "PluginFrameworkTest.kt"

API_BASE = "https://api.github.com/repos/abyss-tool"
RAW_BASE = "https://raw.githubusercontent.com/abyss-tool"

# ── HUB-014 漂移台账（2026-11-27 实测登记；原值 = 归档时只读快照）──────
# 每仓登记两项实测原值：`repo` 与 `patch_channel`（补丁资产通道 URL，
# 末段 patches/index.json）—— 后者此前只靠 repo 前缀推导、未显式留痕，
# 补丁资产一旦指向旧 owner 无从逐字追溯（FIND-08）。显式登记后由本脚本
# 逐条比对实测值（N-ENG-009 FR-004 原值留痕）。
# drift=True 的 6 仓 repo/patchChannel 仍为 Ultra-Guru 旧组织前缀 ——
# 归档仓不可修改，治理 = 台账留痕（N-ENG-009 FR-001「或显式标注为历史
# 只读快照」路径）+ 本脚本持续审计防再漂移。
LEDGER: dict[str, dict[str, object]] = {
    # v0.2.0 七仓内置化归档（六仓漂移 + disguise 干净）
    "abyss-plugin-app-manager": {
        "repo": "Ultra-Guru/abyss-plugin-app-manager",
        "patch_channel": "https://raw.githubusercontent.com/Ultra-Guru/abyss-plugin-app-manager/main/patches/index.json",
        "drift": True,
    },
    "abyss-plugin-shizuku-kit": {
        "repo": "Ultra-Guru/abyss-plugin-shizuku-kit",
        "patch_channel": "https://raw.githubusercontent.com/Ultra-Guru/abyss-plugin-shizuku-kit/main/patches/index.json",
        "drift": True,
    },
    "abyss-plugin-automation": {
        "repo": "Ultra-Guru/abyss-plugin-automation",
        "patch_channel": "https://raw.githubusercontent.com/Ultra-Guru/abyss-plugin-automation/main/patches/index.json",
        "drift": True,
    },
    "abyss-plugin-island": {
        "repo": "Ultra-Guru/abyss-plugin-island",
        "patch_channel": "https://raw.githubusercontent.com/Ultra-Guru/abyss-plugin-island/main/patches/index.json",
        "drift": True,
    },
    "abyss-plugin-wallpaper": {
        "repo": "Ultra-Guru/abyss-plugin-wallpaper",
        "patch_channel": "https://raw.githubusercontent.com/Ultra-Guru/abyss-plugin-wallpaper/main/patches/index.json",
        "drift": True,
    },
    "abyss-plugin-qr-craft": {
        "repo": "Ultra-Guru/abyss-plugin-qr-craft",
        "patch_channel": "https://raw.githubusercontent.com/Ultra-Guru/abyss-plugin-qr-craft/main/patches/index.json",
        "drift": True,
    },
    "abyss-plugin-disguise": {
        "repo": "abyss-tool/abyss-plugin-disguise",
        "patch_channel": "https://raw.githubusercontent.com/abyss-tool/abyss-plugin-disguise/main/patches/index.json",
        "drift": False,
    },
    # v0.8.0 大内置化六仓归档（均已更正为 abyss-tool 组织）
    "abyss-plugin-terminal": {
        "repo": "abyss-tool/abyss-plugin-terminal",
        "patch_channel": "https://raw.githubusercontent.com/abyss-tool/abyss-plugin-terminal/main/patches/index.json",
        "drift": False,
    },
    "abyss-plugin-python-lab": {
        "repo": "abyss-tool/abyss-plugin-python-lab",
        "patch_channel": "https://raw.githubusercontent.com/abyss-tool/abyss-plugin-python-lab/main/patches/index.json",
        "drift": False,
    },
    "abyss-plugin-sandbox": {
        "repo": "abyss-tool/abyss-plugin-sandbox",
        "patch_channel": "https://raw.githubusercontent.com/abyss-tool/abyss-plugin-sandbox/main/patches/index.json",
        "drift": False,
    },
    "abyss-plugin-media-lab": {
        "repo": "abyss-tool/abyss-plugin-media-lab",
        "patch_channel": "https://raw.githubusercontent.com/abyss-tool/abyss-plugin-media-lab/main/patches/index.json",
        "drift": False,
    },
    "abyss-plugin-network-guard": {
        "repo": "abyss-tool/abyss-plugin-network-guard",
        "patch_channel": "https://raw.githubusercontent.com/abyss-tool/abyss-plugin-network-guard/main/patches/index.json",
        "drift": False,
    },
    "abyss-plugin-backup": {
        "repo": "abyss-tool/abyss-plugin-backup",
        "patch_channel": "https://raw.githubusercontent.com/abyss-tool/abyss-plugin-backup/main/patches/index.json",
        "drift": False,
    },
    # ADR-100 Linux 插件解耦归档（2026-12-08 C-06 补登；实测 plugin.json
    # 为 abyss-tool 前缀，无漂移）—— 收编为 abyss-plugin-linux 的 QEMU 执行域
    "abyss-plugin-virtual-machine": {
        "repo": "abyss-tool/abyss-plugin-virtual-machine",
        "patch_channel": "https://raw.githubusercontent.com/abyss-tool/abyss-plugin-virtual-machine/main/patches/index.json",
        "drift": False,
    },
}

errors: list[str] = []


def fail(msg: str) -> None:
    errors.append(msg)


def http_get_json(url: str) -> object:
    req = urllib.request.Request(url, headers={
        "Accept": "application/vnd.github+json",
        "User-Agent": "abyss-archived-audit",
    })
    import os
    token = os.environ.get("GITHUB_TOKEN")
    if token:
        req.add_header("Authorization", f"Bearer {token}")
    with urllib.request.urlopen(req, timeout=30) as resp:
        return json.loads(resp.read().decode("utf-8"))


def http_get_text(url: str) -> str:
    req = urllib.request.Request(url, headers={"User-Agent": "abyss-archived-audit"})
    with urllib.request.urlopen(req, timeout=30) as resp:
        return resp.read().decode("utf-8")


# ── 纯检查（文本 / 数据可注入，供 --self-test 构造坏输入夹具）─────────
def ledger_vs_spec_errors(text: str) -> list[str]:
    """检查 1：台账与 HUB-014 规格 md 逐仓互查（单一事实源，防漂移）。"""
    errs: list[str] = []
    for name, entry in LEDGER.items():
        if name not in text:
            errs.append(f"HUB-014 台账缺仓：{name}（审计脚本已登记，规格 md 未登记 —— 两侧漂移）")
        expected = f"`{entry['repo']}`"
        if entry["drift"] and expected not in text:
            errs.append(
                f"HUB-014 台账未登记 {name} 的 repo 原值 {entry['repo']!r}（FR-004 原值留痕）"
            )
        expected_channel = f"`{entry['patch_channel']}`"
        if entry["drift"] and expected_channel not in text:
            errs.append(
                f"HUB-014 台账未登记 {name} 的 patchChannel 原值 "
                f"{entry['patch_channel']!r}（FR-004 补丁资产原值留痕）"
            )
    return errs


def fixture_exclusion_errors(data: object) -> list[str]:
    """检查 4：现网索引夹具不含任何归档 id（HUB-014 AC-001）。"""
    if not isinstance(data, dict):
        return [f"plugins-index.json: 结构非法（顶层应为对象）→ {type(data).__name__}"]
    plugins = data.get("plugins", [])
    if not isinstance(plugins, list):
        return [f"plugins-index.json: plugins 应为数组 → {type(plugins).__name__}"]
    ids = {p.get("id") for p in plugins if isinstance(p, dict)}
    leaked = ids & set(LEDGER)
    if leaked:
        return [f"plugins-index.json 夹具出现归档 id：{sorted(leaked)} —— 归档插件绝不允许再进索引"]
    return []


def retired_coverage_errors(text: str) -> list[str]:
    """检查 5：PluginFrameworkTest retired 集合覆盖全部归档 id（FR-004）。"""
    m = re.search(r"val retired\s*=\s*setOf\((.*?)\)", text, re.DOTALL)
    if not m:
        return ["PluginFrameworkTest 未找到 retired 集合 —— HUB-014 FR-004 断言缺失"]
    retired = set(re.findall(r'"(abyss-plugin-[a-z0-9-]+)"', m.group(1)))
    missing = set(LEDGER) - retired
    if missing:
        return [f"retired 集合缺归档 id：{sorted(missing)}"]
    return []


def check_manifest_snapshot() -> None:
    """检查 2：归档仓 plugin.json 快照与台账一致（需网络）。

    归档仓只读 —— manifest 理论上永不变化；任何与台账不符的偏差都说明
    仓库被动过（改名 / 手改字段），fail-closed 提示人工复核台账。
    """
    for name, entry in LEDGER.items():
        url = f"{RAW_BASE}/{name}/main/plugin.json"
        try:
            data = json.loads(http_get_text(url))
        except Exception as e:  # 网络失败 / 404 / 坏 JSON
            fail(f"{name}: plugin.json 拉取失败（{e}）—— 归档仓应恒可读")
            continue
        actual_repo = data.get("repo")
        if actual_repo != entry["repo"]:
            fail(
                f"{name}: repo 字段与台账不符 → 实测 {actual_repo!r}，"
                f"台账 {entry['repo']!r} —— 归档仓被改动？请人工复核 HUB-014 台账"
            )
        channel = data.get("patchChannel", "")
        expected_prefix = f"https://raw.githubusercontent.com/{entry['repo']}/"
        if not channel.startswith(expected_prefix):
            fail(
                f"{name}: patchChannel 前缀与 repo 字段错位 → {channel[:72]!r}，"
                f"应为 {expected_prefix}… 前缀"
            )


def check_archived_flag() -> None:
    """检查 3：GitHub API archived=true（HUB-014 AC-002）。"""
    for name in LEDGER:
        try:
            data = http_get_json(f"{API_BASE}/{name}")
        except Exception as e:
            fail(f"{name}: GitHub API 查询失败（{e}）")
            continue
        if not isinstance(data, dict) or data.get("archived") is not True:
            archived = data.get("archived") if isinstance(data, dict) else data
            fail(f"{name}: archived={archived} —— 归档仓被解档？HUB-014 FR-001 禁止复活")


def self_test() -> int:
    """门禁自身回归自检（--self-test）：一组「必须被拒」的坏输入夹具。

    断言「确实报错 + 关键信息正确」。三项纯检查（台账↔规格 / 夹具排除 /
    retired 覆盖）全部离线可验，不触网。本门禁（ci.yml Audit archived repos
    步骤）此前无自测 —— 一旦正则或比对逻辑退化，漂移会被静默放行。
    """
    failed = 0

    def check(desc: str, ok: bool, detail: str = "") -> None:
        nonlocal failed
        if ok:
            print(f"[self-test] ✓ {desc}")
        else:
            failed += 1
            print(f"[self-test] ✗ {desc} {detail}", file=sys.stderr)

    names = list(LEDGER)

    def spec_text(subset: list[str], *, with_channel: bool = True) -> str:
        lines: list[str] = []
        for n in subset:
            e = LEDGER[n]
            lines.append(f"| {n} | `{e['repo']}` |")
            if with_channel:
                lines.append(f"台账原值 patchChannel：`{e['patch_channel']}`")
        return "\n".join(lines) + "\n"

    # 反例：全登记不许误报
    check("HUB-014 全登记不许误报", not ledger_vs_spec_errors(spec_text(names)))

    # 夹具 1：规格 md 漏登一仓 —— 必须报「缺仓」
    missing_repo = names[-1]
    e = ledger_vs_spec_errors(spec_text(names[:-1]))
    check(
        "规格漏登归档仓必须被拒",
        any("缺仓" in x and missing_repo in x for x in e),
        f"→ {e}",
    )

    # 夹具 2：drift 仓的 patchChannel 原值未留痕 —— 必须报「patchChannel 原值」
    drift_repo = next(n for n in names if LEDGER[n]["drift"])
    e = ledger_vs_spec_errors(spec_text(names, with_channel=False))
    check(
        "drift 仓 patchChannel 原值未留痕必须被拒",
        any("patchChannel" in x and "原值" in x for x in e),
        f"→ {e}",
    )

    # 夹具 3：夹具泄漏归档 id —— 必须被拒；干净夹具不许误报
    e_bad = fixture_exclusion_errors({"plugins": [{"id": "abyss-plugin-clean"}, {"id": drift_repo}]})
    check(
        "夹具漏入归档 id 必须被拒",
        any("归档 id" in x and drift_repo in x for x in e_bad),
        f"→ {e_bad}",
    )
    check(
        "干净的 plugins-index 不许误报",
        not fixture_exclusion_errors({"plugins": [{"id": "abyss-plugin-clean"}]}),
    )

    # 夹具 4：retired 集合缺 id —— 必须被拒；全覆盖不许误报
    full = "val retired = setOf(" + ", ".join(f'"{n}"' for n in names) + ")\n"
    check("retired 全覆盖不许误报", not retired_coverage_errors(full))
    partial = "val retired = setOf(" + ", ".join(f'"{n}"' for n in names[:-1]) + ")\n"
    e = retired_coverage_errors(partial)
    check(
        "retired 集合缺归档 id 必须被拒",
        any("缺归档 id" in x and names[-1] in x for x in e),
        f"→ {e}",
    )

    # 夹具 5：缺 retired 集合（断言缺失）—— 必须被拒
    e = retired_coverage_errors("class PluginFrameworkTest { }\n")
    check("retired 集合缺失必须被拒", any("未找到 retired" in x for x in e), f"→ {e}")

    if failed:
        print(f"[self-test] ✗ {failed} 例不符 —— archived-audit 门禁回归失败", file=sys.stderr)
        return 1
    print("[self-test] ✓ audit_archived_repos 全部夹具符合预期")
    return 0


def main() -> int:
    # ── 可选：门禁自身回归自检（python3 tools/audit_archived_repos.py --self-test）
    if "--self-test" in sys.argv[1:]:
        return self_test()

    offline = "--offline" in sys.argv[1:]
    print(f"[archived-audit] 台账仓数：{len(LEDGER)}（漂移 {sum(1 for e in LEDGER.values() if e['drift'])} 仓）")

    errors.extend(ledger_vs_spec_errors(HUB014.read_text(encoding="utf-8")))
    try:
        fixture_data = json.loads(FIXTURE.read_text(encoding="utf-8"))
    except Exception as e:  # 读 / 解析失败一律人话错误，不抛 traceback
        errors.append(f"plugins-index.json 读取失败（{e}）—— 插件索引夹具应恒可读")
    else:
        errors.extend(fixture_exclusion_errors(fixture_data))
    errors.extend(retired_coverage_errors(TEST.read_text(encoding="utf-8")))

    if offline:
        print("[archived-audit] --offline：跳过 GitHub API / 归档仓快照网络检查")
    else:
        check_manifest_snapshot()
        check_archived_flag()

    if errors:
        print(f"::error::归档仓漂移审计失败，共 {len(errors)} 处：", file=sys.stderr)
        for e in errors:
            print(f"  - {e}", file=sys.stderr)
        return 1

    where = "（--offline 轻量模式）" if offline else "（含网络实测）"
    print(f"[archived-audit] ✓ {len(LEDGER)} 归档仓治理审计通过 {where}：台账/规格/夹具/retired 四方一致，无未登记漂移")
    return 0


if __name__ == "__main__":
    sys.exit(main())
