#!/usr/bin/env python3
"""N-UPD-004 · 差分链与契约门禁（local_gate [15/15]）。

校验对象（DC-010 纪律：测试夹具即通道契约镜像）：
  - core/update/src/test/resources/channel/version-*.json：
      · patch.baseSha256 / patch.targetSha256（存在时）= 64 位 hex；
      · download.chunkSize ↔ download.chunkSha256s 成对出现（有 chunk 必有
        摘要列表，反之亦然；逐条 64 位 hex）；
      · patch.sizeBytes ≤ 0.25 × download.sizeBytes（体积门禁镜像，FR-014）；
  - core/update/src/test/resources/channel/patches-index.json：
      · patches[] 无重复 (fromTag, toTag) 段；
      · patches[] / aggregates[] 摘要字段 64 位 hex；
      · aggregates[] 的 toTag 必须等于 latestTag（聚合直达语义，FR-012）；
      · aggregates 窗口 ≤ 8（防组合爆炸，§11）；
      · fromTag → toTag 有向图无环（BFS，访问集上限 64 —— 与客户端
        UpdateChecker.resolvePatchChain 同语义）。

带 --self-test：坏输入夹具（坏 hex / chunk 不成对 / 链有环 / latestTag
漂移 / 聚合超窗 / 体积超比）必须被拒 —— 规则失灵与规则通过可区分
（local_gate [7/15] 自测基线自动纳入）。
"""
from __future__ import annotations

import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
FIXTURE_DIR = ROOT / "core/update/src/test/resources/channel"
HEX64 = re.compile(r"^[0-9a-fA-F]{64}$")
MAX_AGGREGATES = 8
MAX_PATCH_RATIO = 0.25
MAX_CHAIN_NODES = 64


def fail(msg: str) -> None:
    print(f"::error file=tools/validate_patch_channel.py::validate_patch_channel: {msg}")
    print(f"[patch-channel] ✗ {msg}", file=sys.stderr)
    FAILURES.append(msg)


FAILURES: list[str] = []


def _check_hex(value, ctx: str) -> None:
    if not isinstance(value, str) or not HEX64.match(value):
        fail(f"{ctx}: 摘要须为 64 位 hex（实测 {value!r}）")


def _check_chunks(obj: dict, ctx: str) -> None:
    size = obj.get("chunkSize")
    shas = obj.get("chunkSha256s")
    has_size, has_shas = size is not None, shas is not None
    if has_size != has_shas:
        fail(f"{ctx}: chunkSize 与 chunkSha256s 必须成对出现（FR-009 分片信任链）")
        return
    if not has_shas:
        return
    if not isinstance(size, int) or size <= 0:
        fail(f"{ctx}: chunkSize 须为正整数（实测 {size!r}）")
    if not isinstance(shas, list) or not shas:
        fail(f"{ctx}: chunkSha256s 须为非空列表")
        return
    for i, sha in enumerate(shas):
        _check_hex(sha, f"{ctx}.chunkSha256s[{i}]")


def check_version_fixtures(base: Path) -> None:
    for path in sorted(base.glob("version-*.json")):
        data = json.loads(path.read_text(encoding="utf-8"))
        patch = data.get("patch")
        download = data.get("download")
        if isinstance(patch, dict):
            for field in ("baseSha256", "targetSha256", "sha256"):
                if patch.get(field) is not None:
                    _check_hex(patch[field], f"{path.name}:patch.{field}")
            if patch.get("fromTag") and not str(patch["fromTag"]).startswith("v"):
                fail(f"{path.name}: patch.fromTag 应为 v 前缀 tag")
        if isinstance(download, dict):
            _check_chunks(download, f"{path.name}:download")
            if isinstance(patch, dict) and isinstance(download.get("sizeBytes"), int) \
                    and isinstance(patch.get("sizeBytes"), int) and download["sizeBytes"] > 0:
                ratio = patch["sizeBytes"] / download["sizeBytes"]
                if ratio > MAX_PATCH_RATIO:
                    fail(
                        f"{path.name}: patch 体积 {patch['sizeBytes']} B 超过整包 "
                        f"{MAX_PATCH_RATIO:.0%}（实测 {ratio:.0%}，FR-014 体积门禁镜像）"
                    )


def _has_cycle(patches: list) -> bool:
    """BFS 判环（访问集上限 64，与客户端 resolvePatchChain 同语义）。"""
    edges: dict[str, list[str]] = {}
    for entry in patches:
        f, t = entry.get("fromTag"), entry.get("toTag")
        if isinstance(f, str) and isinstance(t, str) and f and t:
            edges.setdefault(f, []).append(t)
    for start in edges:
        seen = {start}
        queue = [start]
        while queue:
            node = queue.pop(0)
            for nxt in edges.get(node, []):
                if nxt == start:
                    return True
                if nxt not in seen:
                    seen.add(nxt)
                    if len(seen) > MAX_CHAIN_NODES:
                        return True
                    queue.append(nxt)
    return False


def check_patches_index(base: Path) -> None:
    path = base / "patches-index.json"
    if not path.exists():
        return
    data = json.loads(path.read_text(encoding="utf-8"))
    latest = data.get("latestTag")
    for section in ("patches", "aggregates"):
        seen: set[tuple] = set()
        entries = data.get(section) or []
        if not isinstance(entries, list):
            fail(f"{path.name}: {section} 须为列表")
            continue
        for i, entry in enumerate(entries):
            if not isinstance(entry, dict):
                fail(f"{path.name}: {section}[{i}] 须为对象")
                continue
            ctx = f"{path.name}:{section}[{i}]"
            f, t = entry.get("fromTag"), entry.get("toTag")
            if not f or not t:
                fail(f"{ctx}: fromTag/toTag 必填（禁止无资产可用的补丁条目，FR-001）")
                continue
            key = (f, t)
            if key in seen:
                fail(f"{ctx}: 重复补丁段 {key}")
            seen.add(key)
            for field in ("sha256", "baseSha256", "targetSha256"):
                if entry.get(field) is not None:
                    _check_hex(entry[field], f"{ctx}.{field}")
            _check_chunks(entry, ctx)
    aggregates = data.get("aggregates") or []
    if len(aggregates) > MAX_AGGREGATES:
        fail(f"{path.name}: aggregates 窗口 {len(aggregates)} 超上限 {MAX_AGGREGATES}（防组合爆炸）")
    for i, entry in enumerate(aggregates):
        if isinstance(entry, dict) and latest and entry.get("toTag") != latest:
            fail(
                f"{path.name}:aggregates[{i}].toTag({entry.get('toTag')}) ≠ latestTag({latest})"
                " —— 聚合直达必须指向最新版（FR-012）"
            )
    patches = data.get("patches") or []
    if _has_cycle(patches + aggregates):
        fail(f"{path.name}: fromTag → toTag 有向图存在环（客户端 BFS 会误判不可达）")


def run_checks(files: dict[str, str]) -> list[str]:
    """对「路径 → JSON 文本」映射执行全部规则（主模式与自测共用同一入口）。"""
    global FAILURES
    FAILURES = []
    import tempfile

    with tempfile.TemporaryDirectory(prefix="patch-channel-") as tmp:
        base = Path(tmp)
        for rel, text in files.items():
            path = base / rel
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(text, encoding="utf-8")
        check_version_fixtures(base)
        check_patches_index(base)
    return FAILURES


def main() -> None:
    if not FIXTURE_DIR.exists():
        fail(f"夹具目录不存在：{FIXTURE_DIR}")
        sys.exit(1)
    run_checks({p.name: p.read_text(encoding="utf-8") for p in FIXTURE_DIR.glob("*.json")})
    if FAILURES:
        print(f"validate_patch_channel: {len(FAILURES)} 处违约（fail-closed）", file=sys.stderr)
        sys.exit(1)
    print("validate_patch_channel: ✓ 差分链契约夹具全部通过（DC-010 镜像）")


def self_test() -> None:
    """坏输入夹具必须被拒（与主模式共用 run_checks，杜绝「规则失灵仍绿」）。"""
    good_ver = json.dumps({
        "schema": "abyss-version-v1", "versionName": "0.2.0", "versionCode": 2, "tag": "v0.2.0",
        "download": {"url": "https://example.com/a.apk", "sizeBytes": 1000,
                     "sha256": "a" * 64, "chunkSize": 512, "chunkSha256s": ["b" * 64, "c" * 64]},
        "patch": {"fromTag": "v0.1.0", "toTag": "v0.2.0", "url": "https://example.com/p",
                  "sizeBytes": 100, "sha256": "d" * 64, "baseSha256": "e" * 64, "targetSha256": "a" * 64},
    })
    good_idx = json.dumps({
        "schema": "abyss-patches-v1", "latestTag": "v0.3.0",
        "patches": [{"fromTag": "v0.1.0", "toTag": "v0.2.0", "url": "https://x/p",
                     "sizeBytes": 100, "sha256": "f" * 64, "baseSha256": "e" * 64, "targetSha256": "a" * 64},
                    {"fromTag": "v0.2.0", "toTag": "v0.3.0", "url": "https://x/p2",
                     "sizeBytes": 100, "sha256": "ab" * 32, "baseSha256": "cd" * 32, "targetSha256": "ef" * 32}],
        "aggregates": [{"fromTag": "v0.1.0", "toTag": "v0.3.0", "url": "https://x/agg",
                        "sizeBytes": 150, "sha256": "ab" * 32, "baseSha256": "cd" * 32, "targetSha256": "ef" * 32}],
    })

    cases: list[tuple[str, dict[str, str], bool]] = [
        ("正向夹具全绿", {"version-ok.json": good_ver, "patches-index.json": good_idx}, True),
        ("坏 hex 摘要被拒", {"version-bad.json": good_ver.replace("e" * 64, "e" * 63)}, False),
        ("chunk 不成对被拒", {"version-bad.json": good_ver.replace(
            '"chunkSize": 512, "chunkSha256s": ["' + "b" * 64 + '", "' + "c" * 64 + '"]',
            '"chunkSize": 512')}, False),
        ("chunkSha256s 缺 chunkSize 被拒", {"version-bad.json": good_ver.replace(
            '"chunkSize": 512, "chunkSha256s": ["' + "b" * 64 + '", "' + "c" * 64 + '"]',
            '"chunkSha256s": ["' + "b" * 64 + '", "' + "c" * 64 + '"]')}, False),
        ("体积超比被拒", {"version-bad.json": good_ver.replace('"sizeBytes": 100,', '"sizeBytes": 999,')}, False),
    ]
    import copy

    bad_cycle = json.loads(good_idx)
    bad_cycle["patches"].append({"fromTag": "v0.3.0", "toTag": "v0.1.0", "url": "https://x/c",
                                 "sizeBytes": 1, "sha256": "0" * 64})
    cases.append(("链有环被拒", {"patches-index.json": json.dumps(bad_cycle)}, False))

    bad_latest = json.loads(good_idx)
    bad_latest["aggregates"][0]["toTag"] = "v0.2.0"
    cases.append(("聚合 toTag ≠ latestTag 被拒", {"patches-index.json": json.dumps(bad_latest)}, False))

    bad_window = json.loads(good_idx)
    bad_window["aggregates"] = [
        {"fromTag": f"v0.1.{i}", "toTag": "v0.3.0", "url": "https://x/a", "sizeBytes": 1, "sha256": "0" * 64}
        for i in range(9)
    ]
    cases.append(("聚合窗口超 8 被拒", {"patches-index.json": json.dumps(bad_window)}, False))

    bad_dup = json.loads(good_idx)
    bad_dup["patches"].append(bad_dup["patches"][0])
    cases.append(("重复补丁段被拒", {"patches-index.json": json.dumps(bad_dup)}, False))

    passed = 0
    for name, files, expect_ok in cases:
        failures = run_checks(files)
        ok = (not failures) if expect_ok else bool(failures)
        if ok:
            passed += 1
            print(f"[self-test] ✓ {name}")
        else:
            print(f"[self-test] ✗ {name}：期望{'通过' if expect_ok else '被拒'}，实测 {failures or '通过'}", file=sys.stderr)
    if passed != len(cases):
        print(f"[self-test] ✗ {len(cases) - passed} 例不符 —— 门禁自身回归失败", file=sys.stderr)
        sys.exit(1)
    print(f"[self-test] ✓ validate_patch_channel 全部 {len(cases)} 例符合预期")


if __name__ == "__main__":
    if "--self-test" in sys.argv:
        self_test()
    else:
        main()
