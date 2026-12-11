#!/usr/bin/env python3
"""Abyss-Tools 发布流水线：构建产物 → 发布仓（Abyss-Tools-Release）。

职责（对齐 Android-Guru-Agent 双仓库模式）：
  1. 计算发布 APK 的 SHA-256 与体积；
  2. 在发布仓创建 GitHub Release（tag = v{versionName}）并上传 APK 资产；
  3. 更新发布仓三份通道清单（Contents API，带 sha 的原子更新）：
     - version.json   download.url/sha256/sizeBytes + versionCode/tag/notes
     - patches.json   latestTag 滚动（APK 二进制增量 v0.2 接入，当前只记链）
     - changelog.json previous latest 下沉 history，新版本置顶

凭据：RELEASE_TOKEN 环境变量（PAT，需 repo 权限——发布仓写入 + Release 创建）。
只用 Python stdlib（urllib），CI 与本机行为一致。

用法：
  RELEASE_TOKEN=ghp_xxx python3 tools/publish_release.py \
      --tag v0.1.1 --version-code 2 \
      --apk app/build/outputs/apk/release/app-release.apk \
      --notes "第一行要点" --notes "第二行要点" \
      --channel framework-preview \
      --commit-sha <git-sha> \
      [--patch-file patch.vcdiff --patch-meta patch-meta.json]

N-UPD-004（v0.12）：--patch-file/--patch-meta 由 tools/make_vcdiff.py 产出；
传入时上传差分资产并写入 version.json.patch 与 patches.json（直达 + 聚合
窗口）；缺失/失败 → 整包发布照常（诚实回退，N-UPD-001 FR-004）。

N-UPD-004 0.4（P0 硬卡死修复）：另支持 --extra-patch-list 多基座聚合腿 ——
为最近 3 个历史基座各生成 base→N 差分，随 patches[]（旧客户端 BFS 单跳
逃生）+ aggregates[]（delta 聚合直达）落库；任一条失败只告警不阻断。
"""
from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import sys
import time
import urllib.error
import urllib.request
from datetime import datetime, timezone
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import minisign_py  # noqa: E402  (N-SEC-001 清单签名)
import validate_release_notes as notes_gate  # noqa: E402  (N-ENG-010 共用同一门禁，B-05)

API = "https://api.github.com"
RELEASE_REPO = os.environ.get("ABYSS_RELEASE_REPO", "abyss-tool/Abyss-Tools-Release")
TOKEN = os.environ.get("RELEASE_TOKEN", "")


# ── C-02 修复（2026-12-08）：changelog 结构降级的发布侧兜底 ──────────────
# 旧链路 auto-release.yml 把说明文件逐行喂进 --notes（含首行 H1 与生成器
# 溯源行），四处上屏全部失真（v0.11.53 实测）：
#   · changelog title 拼成 "v0.11.53 —— # v0.11.53 发布要点"（标题重复拼接）；
#   · changelog notes[0] 是 Markdown H1 文本；
#   · changelog markdown 给 H1 加 "- " 前缀，标题变成列表项；
#   · Release 正文要点行双前缀 "- - fix(...)"。
# 发布侧装配前剥掉「结构行」：Markdown 标题行是文件结构不是要点；要点
# 自带的列表前缀在拼 title / Release 正文时剥除。工作流侧已同步只喂要点
# 行（auto-release / release 同改），此处是最后一道防线 —— 手工 --notes
# 误带标题行也不再上屏。
HEADING_LINE = re.compile(r"^\s*#{1,6}\s")
BULLET_MARK = re.compile(r"^\s*(?:[-*+]|\d+[.)])\s+")
# 生成器溯源行（gen_release_note.py 产出的固定开头）—— 文件结构，不是要点
PROVENANCE_PREFIX = "本文件由 tools/gen_release_note.py 自动生成"


def channel_notes(raw_notes: list[str]) -> list[str]:
    """剥掉结构行（Markdown 标题 / 空行 / 生成器溯源行），其余原样保序。"""
    return [
        n for n in raw_notes
        if n.strip() and not HEADING_LINE.match(n) and not n.lstrip().startswith(PROVENANCE_PREFIX)
    ]


def channel_title(tag: str, notes: list[str], fallback: str = "例行发布") -> str:
    """「tag —— 首条要点」；要点自带的列表前缀剥除，无要点时用 fallback。"""
    first = notes[0] if notes else ""
    return f"{tag} —— {BULLET_MARK.sub('', first).strip() or fallback}"


def release_body_lines(notes: list[str]) -> list[str]:
    """Release 正文行：统一加 "- " 前缀，已带列表前缀的先剥掉（不双前缀）。"""
    return [f"- {BULLET_MARK.sub('', n).strip()}" for n in notes]


def die(msg: str) -> None:
    print(f"[publish] ✗ {msg}", file=sys.stderr)
    sys.exit(1)


def api(
    method: str,
    path: str,
    token: str,
    body: dict | None = None,
    raw: bytes | None = None,
    accept: str = "application/vnd.github+json",
    base: str = API,
    not_found_ok: bool = False,
) -> dict:
    url = path if path.startswith("http") else f"{base}{path}"
    data = raw if raw is not None else (json.dumps(body).encode() if body is not None else None)
    req = urllib.request.Request(url, method=method, data=data)
    req.add_header("Authorization", f"Bearer {token}")
    req.add_header("Accept", accept)
    req.add_header("X-GitHub-Api-Version", "2022-11-28")
    if data is not None and body is not None:
        req.add_header("Content-Type", "application/json")
    elif data is not None and raw is not None:
        req.add_header("Content-Type", "application/octet-stream")
    for attempt in range(4):
        try:
            with urllib.request.urlopen(req, timeout=60) as resp:
                payload = resp.read()
                if resp.status in (201, 202, 204) and not payload:
                    return {}
                return json.loads(payload.decode()) if payload else {}
        except urllib.error.HTTPError as e:
            detail = e.read().decode(errors="replace")
            if e.code == 404 and not_found_ok:
                return {}
            if e.code in (409, 422) and attempt < 3:
                time.sleep(1.5 * (attempt + 1))
                continue
            die(f"GitHub API {method} {url} → HTTP {e.code}\n{detail[:600]}")
        except urllib.error.URLError as e:
            if attempt < 3:
                time.sleep(2 * (attempt + 1))
                continue
            die(f"GitHub API {method} {url} → 网络错误 {e.reason}")
    return {}


def get_contents(token: str, path: str, not_found_ok: bool = False) -> dict:
    """读取发布仓文件：{content(base64), sha}；404 可选兑底（首次发布）。"""
    return api(
        "GET",
        f"/repos/{RELEASE_REPO}/contents/{path}?ref=main",
        token,
        not_found_ok=not_found_ok,
    )


def put_contents(token: str, path: str, text: str, sha: str | None, message: str) -> None:
    import base64

    body = {
        "message": message,
        "content": base64.b64encode(text.encode()).decode(),
        "branch": "main",
    }
    if sha:
        body["sha"] = sha
    api("PUT", f"/repos/{RELEASE_REPO}/contents/{path}", token, body)
    print(f"[publish] ✓ 发布仓已更新 {path}")


def sha256_of(path: str) -> str:
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 16), b""):
            h.update(chunk)
    return h.hexdigest()


CHUNK_SIZE = 2 * 1024 * 1024  # N-UPD-004 §5.5：分片口径常量（v3 客户端实验下线后停读，字段保留为通道元数据）
MAX_AGGREGATES = 8            # §11：聚合窗口上限（防组合爆炸）


def chunk_digests(path: str, chunk_size: int = CHUNK_SIZE) -> list[str]:
    """按 chunk_size 切片逐段 SHA-256（分片摘要进已验签清单，FR-009）。"""
    digests: list[str] = []
    with open(path, "rb") as f:
        while True:
            blob = f.read(chunk_size)
            if not blob:
                break
            digests.append(hashlib.sha256(blob).hexdigest())
    return digests


def asset_sha256_from_digest(digest: str | None) -> str | None:
    """GitHub 资产 digest（"sha256:xxx"）→ 纯十六进制（无摘要 → None）。"""
    if not digest:
        return None
    return digest.removeprefix("sha256:").lower() or None


def download_asset_bytes(asset_api_url: str, token: str) -> bytes:
    """按资产 API 地址回读原始字节（GitHub 会 302 到对象存储，urlopen 自动跟随）。"""
    req = urllib.request.Request(asset_api_url)
    req.add_header("Authorization", f"Bearer {token}")
    req.add_header("Accept", "application/octet-stream")
    with urllib.request.urlopen(req, timeout=120) as resp:
        return resp.read()


def verify_uploaded_asset(repo: str, release_id: int, asset_name: str, expected_sha: str) -> str:
    """回读资产真实 digest 并与预期比对（fail-closed）。

    v0.7.0 加固：发布仓 / 主仓各自上传后立即回读 —— 任何环节（传输截断 /
    上传期间源文件被改 / GitHub 入档异常）导致资产字节 ≠ 预期，就地报错
    拒绝继续（通道清单不会指向一个校验必失败的资产）。

    digest 字段缺失时不再「跳过比对」：回读资产字节自算摘要，回读失败或
    不一致一律拒绝 —— 两种路径都必须真的校验过。返回资产真实摘要。
    """
    assets = api("GET", f"/repos/{repo}/releases/{release_id}/assets", TOKEN)
    asset = next((a for a in assets if a["name"] == asset_name), None)
    if asset is None:
        die(f"资产回读失败（{repo} / {asset_name} 不在资产列表）")
    actual = asset_sha256_from_digest(asset.get("digest"))
    if actual is None:
        # digest 缺失（旧版 API / GHES）不能「跳过比对」—— 那正是截断上传
        # 静默通过的 fail-open 口子。改为回读资产字节自算 SHA-256；
        # 回读失败同样拒绝（无法校验 ⇒ 不可发布）。
        print(f"[publish] ⚠ {repo} 资产无 digest 字段 —— 回读字节自算 SHA-256 校验")
        try:
            payload = download_asset_bytes(asset["url"], TOKEN)
        except Exception as e:  # noqa: BLE001
            die(
                f"资产字节回读失败（{repo} / {asset_name}）：{e}\n"
                f" —— 无法完成校验，拒绝发布（fail-closed）"
            )
        actual = hashlib.sha256(payload).hexdigest()
    if actual != expected_sha:
        die(
            f"资产摘要与构建产物不一致（{repo} / {asset_name}）：\n"
            f"  资产真实: {actual}\n  预期:    {expected_sha}\n"
            f" —— 拒绝发布（fail-closed，防通道指向校验必失败的资产）"
        )
    print(f"[publish] ✓ 资产摘要回读一致（{repo}）")
    return actual


def ensure_release_with_apk(
    repo: str,
    tag: str,
    title: str | None,
    notes: list[str],
    apk_path: str,
    asset_name: str,
) -> int:
    """在指定仓库幂等创建 Release 并上传 APK 资产，返回 release id。

    （v0.7.0 抽取成函数：发布仓与主仓镜像发布共用同一套幂等逻辑 ——
    Release 已存在则复用；同名资产先删后传。）
    """
    existing_release = api("GET", f"/repos/{repo}/releases/tags/{tag}", TOKEN, not_found_ok=True)
    if "id" in existing_release:
        release_id = existing_release["id"]
        print(f"[publish] 复用既有 Release {tag}（{repo}，id={release_id}）")
    else:
        created = api(
            "POST",
            f"/repos/{repo}/releases",
            TOKEN,
            {
                "tag_name": tag,
                "target_commitish": "main",
                "name": title or f"Abyss Tools {tag}",
                "body": ("\n".join(release_body_lines(notes))) or tag,
                "draft": False,
                "prerelease": False,
            },
        )
        release_id = created.get("id")
        if not release_id:
            die(f"Release 创建失败（{repo} / {tag}）")
        print(f"[publish] ✓ Release {tag} 已创建（{repo}，id={release_id}）")

    existing_assets = {a["name"]: a for a in api("GET", f"/repos/{repo}/releases/{release_id}/assets", TOKEN)}
    if asset_name in existing_assets:
        api("DELETE", existing_assets[asset_name]["url"], TOKEN)
        print(f"[publish] 已移除旧资产 {asset_name}（{repo}），重新上传")
    upload_url = f"https://uploads.github.com/repos/{repo}/releases/{release_id}/assets?name={asset_name}"
    with open(apk_path, "rb") as f:
        api("POST", upload_url, TOKEN, raw=f.read(), base="https://uploads.github.com")
    return release_id


def main() -> None:
    if "--self-test" in sys.argv[1:]:
        sys.exit(self_test())
    parser = argparse.ArgumentParser(description="Abyss-Tools 发布流水线")
    parser.add_argument("--tag", required=True, help="git tag，如 v0.1.1（必须等于 v{versionName}）")
    parser.add_argument("--version-code", type=int, required=True)
    parser.add_argument("--apk", required=True, help="release APK 路径")
    parser.add_argument("--notes", action="append", default=[], help="更新要点（可多次）")
    parser.add_argument("--title", default=None, help="版本标题（缺省用 tag）")
    parser.add_argument("--channel", default="stable")
    parser.add_argument("--commit-sha", default=None)
    parser.add_argument("--asset-name", default=None, help="资产文件名（缺省 abyss-tools-<tag>.apk）")
    parser.add_argument(
        "--mirror-to-repo",
        default=None,
        help="（v0.7.0）同步发布 APK 到第二个仓库（如主开发仓 abyss-tool/Abyss-Tools）："
        "同 tag 建 Release + 上传同资产；通道清单（version.json 等）仍只写发布仓，"
        "镜像仓不产生任何通道文件。",
    )
    parser.add_argument(
        "--seed-file", type=Path, default=None,
        help="清单签名私钥（raw Ed25519 seed base64 单行；CI secret RELEASE_SIGNING_KEY 原文）。"
        "N-SEC-001（M1 起）：缺省必填，缺失即拒绝发布（fail-closed）。",
    )
    parser.add_argument(
        "--pubkey-file", type=Path, default=None,
        help="清单签名公钥文本（与客户端 TRUSTED_KEYS 一致；由 tools/publisher_pubkey.py "
        "从 Kotlin 源提取传入）。缺省必填，缺失即拒绝发布。",
    )
    parser.add_argument(
        "--patch-file", type=Path, default=None,
        help="（N-UPD-004）vcdiff 差分产物（tools/make_vcdiff.py 生成）；"
        "传入即上传差分资产并写入 version.json.patch / patches.json。",
    )
    parser.add_argument(
        "--patch-meta", type=Path, default=None,
        help="（N-UPD-004）差分元数据 JSON（make_vcdiff --meta-out 产出，"
        "含 fromTag/toTag/baseSha256/targetSha256/chunk 摘要）。",
    )
    parser.add_argument(
        "--extra-patch-list", type=Path, default=None,
        help="（N-UPD-004 0.4 · P0 硬卡死修复）多基座聚合腿清单：每行 "
        "'<patch.vcdiff>\\t<meta.json>'（auto-release delta 步产出 extras.list）。"
        "每条校验通过后上传为 abyss-<from>-to-<to>.vcdiff 资产，并写入 "
        "patches.json patches[]（旧客户端 BFS 单跳逃生）+ aggregates[]（delta "
        "聚合直达）；任一条失败只告警跳过，不阻断发布。",
    )
    args = parser.parse_args()

    if not TOKEN:
        die("RELEASE_TOKEN 未设置（需要具有 repo 权限的 PAT）")
    if not os.path.isfile(args.apk):
        die(f"APK 不存在：{args.apk}")

    # C-02：--notes 进装配前先剥 Markdown 结构行（标题/空行/生成器溯源行）。
    # 派生在 main()、经参数传入 _main_publish()（单一事实源；先于任何
    # 网络调用做 fail-closed 校验）。
    notes = channel_notes(args.notes)
    if args.notes and not notes:
        die("--notes 全部是结构行（标题/空行）—— 拒绝发布空要点（fail-closed）")

    # ── N-SEC-001（M1 起）：清单签名材料强制（fail-closed）──────────
    # 私钥/公钥缺失即拒绝发布 —— 「无签名也放行」的兼容后门不存在。
    if not args.seed_file or not args.pubkey_file:
        die("缺少清单签名材料：--seed-file / --pubkey-file 必须由发布流水线提供"
            "（RELEASE_SIGNING_KEY secret + tools/publisher_pubkey.py 提取的公钥）")
    if not args.seed_file.is_file() or not args.pubkey_file.is_file():
        die("清单签名材料文件不存在（seed / pubkey）")
    try:
        seed, keynum, _ = minisign_py.load_seed(
            args.seed_file.read_text(encoding="utf-8"),
            args.pubkey_file.read_text(encoding="utf-8"),
        )
    except minisign_py.MinisignError as e:
        die(f"清单签名材料校验失败：{e}")
    pub_text = args.pubkey_file.read_text(encoding="utf-8")

    version_name = args.tag.removeprefix("v").removeprefix("V")
    asset_name = args.asset_name or f"abyss-tools-{args.tag}.apk"

    # ── N-UPD-004 差分元数据（可选）：预读 + 自洽门禁 ──────────────────
    # 传入但损坏 → 告警降级为纯整包发布（诚实回退，不阻塞升级）；
    # fromTag/toTag 与本次 tag 不一致 → 同样拒绝使用（防错位差分）。
    patch_meta: dict | None = None
    if args.patch_file or args.patch_meta:
        if not (args.patch_file and args.patch_meta):
            print("[publish] ⚠ --patch-file / --patch-meta 必须成对提供 —— 本次降级为整包发布（N-UPD-004）")
        elif not args.patch_file.is_file() or not args.patch_meta.is_file():
            print("[publish] ⚠ 差分产物/元数据文件不存在 —— 本次降级为整包发布（N-UPD-004）")
        else:
            try:
                patch_meta = json.loads(args.patch_meta.read_text(encoding="utf-8"))
                if patch_meta.get("toTag") != args.tag:
                    print(f"[publish] ⚠ 差分元数据 toTag({patch_meta.get('toTag')}) ≠ 本次 tag({args.tag}) —— 降级整包")
                    patch_meta = None
            except Exception as e:  # noqa: BLE001
                print(f"[publish] ⚠ 差分元数据解析失败（{e}）—— 本次降级为整包发布（N-UPD-004）")
                patch_meta = None
        if patch_meta is not None and args.patch_file is not None \
                and sha256_of(str(args.patch_file)) != patch_meta.get("sha256"):
            print("[publish] ⚠ 差分产物摘要与元数据不符 —— 本次降级为整包发布（fail-closed）")
            patch_meta = None

    # ── 快照（v0.7.0 加固）：构建产物复制到不可变临时路径，后续哈希 / 双仓
    # 上传全部消费快照 —— 构建目录里的源文件即使在脚本执行期间被改写
    # （缓存回写 / 并发任务），也不可能污染发布字节。
    import shutil
    import tempfile

    snapshot_fd, snapshot_path = tempfile.mkstemp(suffix=".apk", prefix="abyss-publish-")
    os.close(snapshot_fd)
    shutil.copyfile(args.apk, snapshot_path)
    args.apk = snapshot_path
    patch_snapshot: str | None = None
    if patch_meta is not None and args.patch_file is not None:
        # 差分产物同样快照（与 APK 同款纪律：上传字节 = 验证字节）
        patch_fd, patch_snapshot = tempfile.mkstemp(suffix=".vcdiff", prefix="abyss-publish-")
        os.close(patch_fd)
        shutil.copyfile(str(args.patch_file), patch_snapshot)

    # ── N-UPD-004 0.4（P0 硬卡死修复）：多基座聚合腿预读 + 快照 ──────
    # 任一条损坏 / toTag 漂移 / 摘要不符 → 告警跳过该条（诚实回退，绝不
    # 阻断发布；与主差分同款 fail-closed 校验 + 同款快照纪律）。
    extra_patches: list[tuple[dict, str]] = []
    if args.extra_patch_list is not None:
        if not args.extra_patch_list.is_file():
            print("[publish] ⚠ --extra-patch-list 文件不存在 —— 忽略聚合腿（不影响发布）")
        else:
            for line_no, raw_line in enumerate(
                args.extra_patch_list.read_text(encoding="utf-8").splitlines(), 1,
            ):
                line = raw_line.strip()
                if not line:
                    continue
                parts = line.split("\t")
                if len(parts) != 2:
                    print(f"[publish] ⚠ 聚合腿清单第 {line_no} 行非 <patch>\t<meta> 格式 —— 跳过该行")
                    continue
                patch_path, meta_path = Path(parts[0]), Path(parts[1])
                try:
                    extra_meta = json.loads(meta_path.read_text(encoding="utf-8"))
                except Exception as e:  # noqa: BLE001
                    print(f"[publish] ⚠ 聚合腿 {meta_path} 元数据解析失败（{e}）—— 跳过")
                    continue
                if extra_meta.get("toTag") != args.tag:
                    print(f"[publish] ⚠ 聚合腿 toTag({extra_meta.get('toTag')}) ≠ 本次 tag({args.tag}) —— 跳过（防错位差分）")
                    continue
                if not extra_meta.get("baseSha256") or not extra_meta.get("targetSha256"):
                    print(f"[publish] ⚠ 聚合腿 {extra_meta.get('fromTag')} 缺 base/target 摘要 —— 跳过（FR-002）")
                    continue
                if not patch_path.is_file() or sha256_of(str(patch_path)) != extra_meta.get("sha256"):
                    print(f"[publish] ⚠ 聚合腿 {patch_path} 摘要与元数据不符 —— 跳过（fail-closed）")
                    continue
                extra_fd, extra_snap = tempfile.mkstemp(suffix=".vcdiff", prefix="abyss-publish-extra-")
                os.close(extra_fd)
                shutil.copyfile(str(patch_path), extra_snap)
                extra_patches.append((extra_meta, extra_snap))
            if extra_patches:
                print(f"[publish] ✓ 多基座聚合腿预读通过：{len(extra_patches)} 条")
    try:
        apk_sha = sha256_of(args.apk)
        apk_size = os.path.getsize(args.apk)
        _main_publish(args, version_name, asset_name, apk_sha, apk_size, seed, keynum, pub_text,
                      notes, patch_meta=patch_meta, patch_snapshot=patch_snapshot,
                      extra_patches=extra_patches)
    finally:
        try:
            os.unlink(snapshot_path)
        except OSError:
            pass
        if patch_snapshot:
            try:
                os.unlink(patch_snapshot)
            except OSError:
                pass
        for _meta, snap in extra_patches:
            try:
                os.unlink(snap)
            except OSError:
                pass


def _main_publish(args, version_name: str, asset_name: str, apk_sha: str, apk_size: int,
                  seed: bytes, keynum: bytes, pub_text: str, notes: list[str],
                  patch_meta: dict | None = None, patch_snapshot: str | None = None,
                  extra_patches: list[tuple[dict, str]] | None = None) -> None:
    published_at = datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    today = datetime.now(timezone.utc).strftime("%Y-%m-%d")

    # C-02：notes 经参数传入（派生在 main()，先于任何网络调用 fail-closed
    # 校验）—— 跨函数接线由 self_test 的「静态断言 + 冒烟」双重把守
    # （v0.11.54 首发的 NameError 与 v0.11.55 首发的缺参两种形态均实测过）。
    print(f"[publish] 版本 {version_name} (code {args.version_code}) · {asset_name}")
    print(f"[publish] sha256 = {apk_sha} · {apk_size} bytes")

    # ── 0. 通道预检（v0.7.1 加固）：versionCode 单调门禁与同 tag 重发拦截
    # 【前置到一切上传之前】—— 此前该检查在资产上传后才执行，被拦截时
    # 发布仓资产已被删除重传（v0.7.0 事故实证：同源码不同 SDK 依赖块
    # 字节的 APK 覆盖了已发布资产，制造资产↔清单摘要不一致）。
    cur = get_contents(TOKEN, "version.json", not_found_ok=True)
    import base64 as _b64

    if cur.get("content"):
        try:
            existing_version = json.loads(_b64.b64decode(cur["content"]).decode())
        except Exception:
            die("version.json 现存内容损坏 —— 拒绝覆盖（先人工排查发布仓）")
        existing_code = existing_version.get("versionCode", 0)
        existing_tag = existing_version.get("tag")
        # NB-24（tag / auto-release 双通道幂等）：合并触发 auto-release 完成
        # 发布后，owner 再按 README 流程补打同版本 tag 时，通道里已是同一
        # tag + 同一 versionCode 的发布成品 —— 这是「同一发布的重复触发」
        # 而非版本回退：摘要一致即优雅跳过（绝不重写通道 / 覆盖资产：
        # 同源码重构建的 APK 字节可能因 SDK 依赖块非确定性而不同，覆盖
        # 即制造资产↔清单不一致）。
        if existing_tag == args.tag and existing_code == args.version_code:
            existing_sha = (existing_version.get("download") or {}).get("sha256")
            if existing_sha and existing_sha != apk_sha:
                die(
                    f"同 tag 同 code 但通道 APK 摘要不一致"
                    f"（通道 {existing_sha} vs 本次 {apk_sha}）—— 同 tag 重发需人工清理"
                )
            print(
                f"[publish] ✓ v{version_name} (code {args.version_code}) 已在通道中发布"
                f"{'（APK 摘要一致）' if existing_sha else '（通道未登记摘要）'}"
                "—— 幂等跳过本次写通道（auto-release / tag 双通道收敛）"
            )
            return
        if args.version_code <= existing_code:
            die(
                f"versionCode 必须严格递增：通道现值 {existing_code}，"
                f"本次 {args.version_code} —— 防误发旧版本把 latest 拉回去"
            )
        if existing_tag == args.tag:
            die(f"tag {args.tag} 已在通道中发布过 —— 同 tag 重发需先人工清理")

    # ── N-ENG-010 发布说明质量门禁（B-05：与 validate_release_notes.py
    #    共用同一入口，发布侧 fail-closed —— notes 不合格 → 任何网络写
    #    发生之前拒绝，杜绝「先发布后补审」）
    notes_text = "\n".join(notes) if notes else ""
    try:
        notes_gate.validate(notes_text, args.tag.lstrip("v"))
    except SystemExit as e:
        # validate() 失败走 sys.exit(1) —— 统一转 die 语义并保留退出码
        if e.code:
            die(f"N-ENG-010 发布说明门禁未过（exit {e.code}）—— 拒绝发布")

    # ── 1. 发布仓创建 Release + 上传 APK（幂等，双仓复用）─────────────
    release_id = ensure_release_with_apk(
        repo=RELEASE_REPO,
        tag=args.tag,
        title=args.title,
        notes=notes,
        apk_path=args.apk,
        asset_name=asset_name,
    )
    # v0.7.0 加固：回读资产真实 digest，与快照摘要比对（fail-closed）
    verify_uploaded_asset(RELEASE_REPO, release_id, asset_name, apk_sha)
    download_url = f"https://github.com/{RELEASE_REPO}/releases/download/{args.tag}/{asset_name}"
    print(f"[publish] ✓ APK 资产已上传 → {download_url}")

    # ── N-UPD-004（v0.12）：差分资产上传 + 回读自验 ─────────────────────
    patch_entry: dict | None = None
    patch_asset_name: str | None = None
    if patch_meta is not None and patch_snapshot is not None:
        patch_asset_name = (
            f"abyss-{patch_meta.get('fromTag')}-to-{patch_meta.get('toTag')}.vcdiff"
        )
        patch_sha = patch_meta["sha256"]
        patch_size = patch_meta["sizeBytes"]
        existing_assets = {
            a["name"]: a for a in api("GET", f"/repos/{RELEASE_REPO}/releases/{release_id}/assets", TOKEN)
        }
        if patch_asset_name in existing_assets:
            api("DELETE", existing_assets[patch_asset_name]["url"], TOKEN)
            print(f"[publish] 已移除旧差分资产 {patch_asset_name}，重新上传")
        upload_url = (
            f"https://uploads.github.com/repos/{RELEASE_REPO}/releases/{release_id}"
            f"/assets?name={patch_asset_name}"
        )
        with open(patch_snapshot, "rb") as f:
            api("POST", upload_url, TOKEN, raw=f.read(), base="https://uploads.github.com")
        verify_uploaded_asset(RELEASE_REPO, release_id, patch_asset_name, patch_sha)
        patch_url = f"https://github.com/{RELEASE_REPO}/releases/download/{args.tag}/{patch_asset_name}"
        patch_entry = {
            "fromTag": patch_meta["fromTag"],
            "toTag": patch_meta["toTag"],
            "url": patch_url,
            "sizeBytes": patch_size,
            "sha256": patch_sha,
            "baseSha256": patch_meta["baseSha256"],
            "targetSha256": patch_meta["targetSha256"],
            "compression": patch_meta.get("compression", "xdelta3-lzma"),
        }
        print(f"[publish] ✓ 差分资产已上传 → {patch_url}（{patch_size} B）")

    # ── 2b. N-UPD-004 0.4（P0 硬卡死修复）：多基座聚合腿上传 ──────
    # 与主差分同款纪律：同名旧资产先删后传 + 回读摘要自验；任一条失败
    # die（预读已验元数据，上传失败属网络/仓库异常，fail-closed 拒绝半写）。
    extra_entries: list[dict] = []
    if extra_patches:
        existing_assets = {
            a["name"]: a for a in api("GET", f"/repos/{RELEASE_REPO}/releases/{release_id}/assets", TOKEN)
        }
        for extra_meta, extra_snap in extra_patches:
            extra_asset = f"abyss-{extra_meta.get('fromTag')}-to-{extra_meta.get('toTag')}.vcdiff"
            if extra_asset in existing_assets:
                api("DELETE", existing_assets[extra_asset]["url"], TOKEN)
                print(f"[publish] 已移除旧聚合腿资产 {extra_asset}，重新上传")
            extra_upload = (
                f"https://uploads.github.com/repos/{RELEASE_REPO}/releases/{release_id}"
                f"/assets?name={extra_asset}"
            )
            with open(extra_snap, "rb") as f:
                api("POST", extra_upload, TOKEN, raw=f.read(), base="https://uploads.github.com")
            verify_uploaded_asset(RELEASE_REPO, release_id, extra_asset, extra_meta["sha256"])
            extra_entries.append({
                "fromTag": extra_meta["fromTag"],
                "toTag": extra_meta["toTag"],
                "url": f"https://github.com/{RELEASE_REPO}/releases/download/{args.tag}/{extra_asset}",
                "sizeBytes": extra_meta["sizeBytes"],
                "sha256": extra_meta["sha256"],
                "baseSha256": extra_meta["baseSha256"],
                "targetSha256": extra_meta["targetSha256"],
                "compression": extra_meta.get("compression", "xdelta3-lzma"),
            })
            print(f"[publish] ✓ 聚合腿资产已上传 → {extra_asset}（{extra_meta['sizeBytes']} B）")

    # ── 3. version.json（单调门禁已在上传前预检，此处只写）────────────
    import base64

    def put_manifest_signed(path: str, text: str, sha: str | None, message: str) -> None:
        """清单 + detached 签名相邻原子提交（N-SEC-001）。

        签名对象 = 写入字节本身（text.encode('utf-8')，无归一化）——客户端
        验签字节与远端字节恒一致；.minisig 紧随清单同 job 相邻提交。
        """
        sig = minisign_py.sign_message(
            seed, keynum, text.encode("utf-8"),
            "signature from abyss release key", path,
        )
        put_contents(TOKEN, path, text, sha, message)
        # .minisig 更新语义（v0.9.14 修）：文件已存在时（第二个及以后的签名版
        # 本），GitHub contents PUT 必须携带旧文件 blob sha，否则 422
        # "sha wasn't supplied" —— v0.9.14 发版即栽在此（v0.9.13 首建无 sha
        # 掩盖了该 bug）。首次发布（404 → not_found_ok 空 dict）不受影响。
        sig_existing = get_contents(TOKEN, f"{path}.minisig", not_found_ok=True)
        put_contents(
            TOKEN, f"{path}.minisig", sig, sig_existing.get("sha"),
            f"chore(channel): {path}.minisig detached 签名（N-SEC-001）[skip ci]",
        )

    version = {
        "schema": "abyss-version-v1",
        "versionName": version_name,
        "versionCode": args.version_code,
        "tag": args.tag,
        "publishedAt": published_at,
        "channel": args.channel,
        # B-05：notes 保留逐行结构（旧 "；" 单行压缩让逐行要点识别恒为 0，
        # 门禁形同虚设）。客户端 notes 为 String，多行文本直接展示。
        "notes": "\n".join(notes) if notes else None,
        "download": {
            "url": download_url,
            "sizeBytes": apk_size,
            "sha256": apk_sha,
            # N-UPD-004（FR-009 可选字段）：分片大小与逐段摘要 —— 受清单
            # detached 签名保护（v3 客户端实验下线后停读 —— ignoreUnknownKeys 前向兼容忽略）。
            "chunkSize": CHUNK_SIZE,
            "chunkSha256s": chunk_digests(args.apk),
        },
        # N-UPD-004（R1 收口）：真实差分对象（旧链恒 null）；baseSha256 /
        # targetSha256 必填（缺失时客户端跳过合成回退整包，FR-002）。
        "patch": patch_entry,
        "commitSha": args.commit_sha,
    }
    put_manifest_signed(
        "version.json",
        json.dumps(version, ensure_ascii=False, indent=2) + "\n",
        cur.get("sha"),
        f"chore(channel): version.json → {args.tag}（发布流水线）[skip ci]",
    )

    # ── 4. patches.json（N-UPD-004：直达 + 聚合窗口）────────────────
    cur_patches = get_contents(TOKEN, "patches.json", not_found_ok=True)
    try:
        patches = json.loads(base64.b64decode(cur_patches["content"]).decode())
    except Exception:
        patches = {"schema": "abyss-patches-v1", "patches": []}
    patches["schema"] = "abyss-patches-v1"
    patches["generatedAt"] = published_at
    patches["latestTag"] = args.tag
    prev_entries = [p for p in patches.get("patches", []) if isinstance(p, dict)]
    # 直达条目去重置顶（FR-001：只写真实差分，无资产不写条目）
    direct_key = ((patch_entry or {}).get("fromTag"), (patch_entry or {}).get("toTag"))
    prev_entries = [p for p in prev_entries if (p.get("fromTag"), p.get("toTag")) != direct_key]
    # N-UPD-004 0.4（P0 硬卡死修复）：多基座聚合腿补进 patches[] —— 旧客户端
    # BFS 从任意近三版基座单跳直达最新版（不再走「首跳中间产物被期望门禁
    # 拒绝且无回退」的死路）；同 (from, to) 去重，新边置顶。
    extra_keys = {(e["fromTag"], e["toTag"]) for e in extra_entries}
    prev_entries = [p for p in prev_entries if (p.get("fromTag"), p.get("toTag")) not in extra_keys]
    patches["patches"] = (
        ([patch_entry] if patch_entry else []) + list(extra_entries) + prev_entries
    )
    # 聚合窗口（R8）：toTag 必须等于最新 tag（validate_patch_channel 门禁镜像）；
    # 每版发布时用本版直达差分重建聚合（旧聚合因 toTag 漂移淘汰），上限 8。
    # v0.11.52 发布自检断裂点（N-UPD-004 0.3）：旧实现只按 fromTag 去重、
    # 未淘汰 toTag 漂移的旧聚合 —— 第三个差分版本起（首版聚合落库后的
    # 第二次发布）aggregates[旧].toTag ≠ latestTag，写后自检必炸，主仓
    # 镜像发布被阻断。聚合直达语义（FR-012）下未随本版重建的窗口没有
    # 对应差分资产（FR-001 只写真实差分），一律淘汰。
    # 0.4 修订：多基座聚合腿（本版真实生成 base→N 差分）随直达一并入窗。
    aggregates = [p for p in patches.get("aggregates", []) if isinstance(p, dict)]
    aggregates = [p for p in aggregates if p.get("toTag") == args.tag]
    if patch_entry:
        aggregates = [p for p in aggregates if p.get("fromTag") != patch_entry["fromTag"]]
        aggregates.insert(0, dict(patch_entry))
    for e in extra_entries:
        aggregates = [p for p in aggregates if p.get("fromTag") != e["fromTag"]]
        aggregates.append(dict(e))
    patches["aggregates"] = aggregates[:MAX_AGGREGATES]
    put_manifest_signed(
        "patches.json",
        json.dumps(patches, ensure_ascii=False, indent=2) + "\n",
        cur_patches.get("sha"),
        f"chore(channel): patches.json latestTag → {args.tag} [skip ci]",
    )

    # ── 5. changelog.json ──────────────────────────────────────────────
    cur_log = get_contents(TOKEN, "changelog.json", not_found_ok=True)
    try:
        changelog = json.loads(base64.b64decode(cur_log["content"]).decode())
    except Exception:
        changelog = {"schema": "abyss-changelog-v1", "latest": None, "history": []}
    changelog["schema"] = "abyss-changelog-v1"
    changelog["generatedAt"] = published_at
    if changelog.get("latest"):
        changelog.setdefault("history", []).insert(0, changelog["latest"])
    changelog["latest"] = {
        "versionName": version_name,
        "versionCode": args.version_code,
        "tag": args.tag,
        "date": today,
        # C-02：title 不再重复拼接 H1；notes 只含要点行；markdown 前缀统一
        # （已带列表前缀的先剥再加，杜绝 "- - " 双前缀与 "- # 标题" 列表项）。
        "title": args.title or channel_title(args.tag, notes),
        "notes": notes,
        "markdown": ("\n".join(release_body_lines(notes))) if notes else None,
        "releaseUrl": f"https://github.com/{RELEASE_REPO}/releases/tag/{args.tag}",
    }
    changelog["history"] = changelog.get("history", [])[:20]
    put_manifest_signed(
        "changelog.json",
        json.dumps(changelog, ensure_ascii=False, indent=2) + "\n",
        cur_log.get("sha"),
        f"chore(channel): changelog.json 置顶 {args.tag} [skip ci]",
    )

    # ── 6. 写后自检（回读三份清单 + 签名，防半写 / 错分支状态）────────
    for path_ in ("version.json", "patches.json", "changelog.json"):
        back = get_contents(TOKEN, path_, not_found_ok=True)
        if not back.get("content"):
            die(f"写后自检失败：{path_} 回读为空")
        try:
            raw_bytes = base64.b64decode(back["content"])
            data = json.loads(raw_bytes.decode())
        except Exception:
            die(f"写后自检失败：{path_} 回读内容无法解析")
        # N-SEC-001：回读签名并对回读字节验签 —— 通道终态必须「清单 ↔ 签名」
        # 逐字节配对（任何人手改清单而签名未同步，发布流水线当场拦截）。
        sig_back = get_contents(TOKEN, f"{path_}.minisig", not_found_ok=True)
        if not sig_back.get("content"):
            die(f"写后自检失败：{path_}.minisig 回读为空")
        try:
            sig_text = base64.b64decode(sig_back["content"]).decode("utf-8")
        except Exception:
            die(f"写后自检失败：{path_}.minisig 回读内容无法解析")
        if not minisign_py.verify(pub_text, sig_text, raw_bytes):
            die(f"写后自检失败：{path_} 回读字节与 .minisig 验签不符 —— 拒绝发布")
        if path_ == "version.json":
            if data.get("tag") != args.tag or data.get("versionCode") != args.version_code:
                die(f"写后自检失败：version.json 回读 tag/code 与本次发布不符（{data.get('tag')} / {data.get('versionCode')}）")
            if data.get("download", {}).get("sha256") != apk_sha:
                die("写后自检失败：version.json 回读摘要与本次 APK 不符")
            # N-UPD-004：差分对象 ↔ 已上传资产的摘要一致性（通道不得指向
            # 校验必失败的差分 —— verify_uploaded_asset 的清单侧镜像）
            remote_patch = data.get("patch")
            if remote_patch is not None:
                if not remote_patch.get("baseSha256") or not remote_patch.get("targetSha256"):
                    die("写后自检失败：version.json.patch 缺 baseSha256/targetSha256（FR-002）")
                if remote_patch.get("sha256") != (patch_entry or {}).get("sha256"):
                    die("写后自检失败：version.json.patch 摘要与已上传差分资产不符")
        elif path_ == "patches.json":
            if data.get("latestTag") != args.tag:
                die(f"写后自检失败：patches.json latestTag ≠ {args.tag}")
            # N-UPD-004：聚合窗口 toTag == latestTag + 窗口 ≤ 8（门禁镜像）
            for agg in data.get("aggregates", []) or []:
                if agg.get("toTag") != args.tag:
                    die(f"写后自检失败：patches.json aggregates[{agg.get('fromTag')}] toTag ≠ {args.tag}")
            if len(data.get("aggregates", []) or []) > MAX_AGGREGATES:
                die(f"写后自检失败：patches.json aggregates 超上限 {MAX_AGGREGATES}")
            # N-UPD-004 0.4：本版新增条目（直达 + 聚合腿，toTag == 本次 tag）
            # 必须 base/target 摘要齐全（FR-002 —— 客户端合成前置条件）。
            for p in data.get("patches", []) or []:
                if p.get("toTag") == args.tag and (not p.get("baseSha256") or not p.get("targetSha256")):
                    die(
                        f"写后自检失败：patches.json 本版条目（{p.get('fromTag')} → {args.tag}）"
                        "缺 baseSha256/targetSha256（FR-002）"
                    )
        else:
            if not data.get("latest") or data["latest"].get("tag") != args.tag:
                die(f"写后自检失败：changelog.json latest ≠ {args.tag}")
        print(f"[publish] ✓ 写后自检通过 {path_}")


    # ── 7. 主开发仓镜像发布（v0.7.0；v0.7.1 调序：置于通道三件套与自检
    # 【之后】）—— 主仓 Release 会顺带创建本仓 tag，tag 推送会触发
    # release.yml；此时 version.json 已落盘，release.yml 的「已发布检测」
    # 能读到最新通道状态并优雅跳过（若镜像在前，则触发时通道还是旧值，
    # 检测失效 → 双流水线互相踩踏 —— v0.7.0 事故根因）。
    if args.mirror_to_repo:
        mirror_release_id = ensure_release_with_apk(
            repo=args.mirror_to_repo,
            tag=args.tag,
            title=args.title,
            notes=notes,
            apk_path=args.apk,
            asset_name=asset_name,
        )
        # 加固：镜像资产同样回读比对（与发布仓字节级一致才算双仓完成）
        verify_uploaded_asset(args.mirror_to_repo, mirror_release_id, asset_name, apk_sha)
        print(
            f"[publish] ✓ 主仓镜像发布完成 → "
            f"https://github.com/{args.mirror_to_repo}/releases/tag/{args.tag}"
        )

    print(f"[publish] ✓ 发布完成：{download_url}")
    print(f"[publish] ✓ version.json / patches.json / changelog.json 已同步（含写后自检）")


def self_test() -> int:
    """C-02 修复的自测夹具（纯函数，零网络 / 零签名材料）。

    用 v0.11.53 的实测坏形态作输入，断言四处上屏全部矫正：
    title 不再重复拼接 H1、notes 不含结构行、markdown 无 "- # " 列表项、
    Release 正文无 "- - " 双前缀。
    """
    failed = 0

    def check(desc: str, ok: bool, detail: str = "") -> None:
        nonlocal failed
        if ok:
            print(f"[self-test] ✓ {desc}")
        else:
            failed += 1
            print(f"[self-test] ✗ {desc} {detail}", file=sys.stderr)

    raw = [
        "# v0.11.53 发布要点",
        "本文件由 tools/gen_release_note.py 自动生成（v0.11.53 / versionCode 127）；要点取自本版提交历史。",
        "- fix(release): N-UPD-004 聚合窗口淘汰 toTag 漂移旧聚合 (#171)",
        "- fix(background): N-BG-007 动态壁纸导入识别与显示缺陷修复 (#170)",
        "  ",
        "## 附注小节",
    ]
    notes = channel_notes(raw)
    check("结构行（H1/空行/溯源/小节标题）全部剥除", notes == raw[2:4], f"→ {notes!r}")
    title = channel_title("v0.11.53", notes)
    check(
        "title = tag —— 首条要点（无重复拼接、无列表前缀）",
        title == "v0.11.53 —— fix(release): N-UPD-004 聚合窗口淘汰 toTag 漂移旧聚合 (#171)",
        f"→ {title!r}",
    )
    body = release_body_lines(notes)
    check(
        "Release 正文统一前缀且无双前缀",
        body == ["- fix(release): N-UPD-004 聚合窗口淘汰 toTag 漂移旧聚合 (#171)",
                 "- fix(background): N-BG-007 动态壁纸导入识别与显示缺陷修复 (#170)"],
        f"→ {body!r}",
    )
    check("无要点行时 title 用 fallback", channel_title("vX", []) == "vX —— 例行发布")
    check("无要点行时正文为空列表", release_body_lines([]) == [])

    # 接线冒烟（v0.11.54 发布中断回归，CI run 47906531872）：_main_publish
    # 在装配路径（notes 派生 → 通道预检 → N-ENG-010 门禁 → Release 创建）
    # 上不得 NameError —— C-02 改动曾把 notes 定义在 main() 而使用在
    # _main_publish()，纯函数夹具覆盖不到跨函数作用域接线，此冒烟补位：
    # monkeypatch 两个网络原语（通道预检回空、Release 创建即停），零外联。
    import types

    class _SmokeStop(Exception):
        pass

    reached: list[str] = []

    def _fake_get_contents(*_a, **_k):
        reached.append("get_contents")
        return {"content": None}

    def _fake_ensure_release(*_a, **_k):
        reached.append("ensure_release")
        raise _SmokeStop()

    _saved = (globals()["get_contents"], globals()["ensure_release_with_apk"])
    globals()["get_contents"] = _fake_get_contents
    globals()["ensure_release_with_apk"] = _fake_ensure_release
    wiring_err: Exception | None = None
    try:
        stub = types.SimpleNamespace(
            tag="v0.0.2",
            version_code=2,
            title=None,
            apk="stub.apk",
            channel="stable",
            commit_sha=None,
            mirror_to_repo=None,
            notes=[
                "- 修复 A 问题说明文案",
                "- 新增 B 功能说明文案",
                "- 优化 C 流程说明文案",
            ],
        )
        try:
            _main_publish(
                stub, "0.0.2", "abyss-tools-v0.0.2.apk", "0" * 64, 1024,
                b"s", b"k", "pub", notes=channel_notes(stub.notes),
            )
        except _SmokeStop:
            pass
        except Exception as e:  # NameError 等接线缺陷 → 冒烟捕获并报人话
            wiring_err = e
    finally:
        globals()["get_contents"], globals()["ensure_release_with_apk"] = _saved
    check(
        "接线冒烟：装配路径（派生→预检→门禁→Release）无 NameError",
        reached == ["get_contents", "ensure_release"] and wiring_err is None,
        f"→ reached={reached} err={wiring_err!r}",
    )

    # main() 接线静态断言（两种实测中断形态的静态守卫：①调用点缺 notes 实参
    # ②调用点传了未派生变量）—— main() 必须先有对 notes 的赋值（行号更早）
    # 且 _main_publish 调用点带 notes 实参。
    import ast as _ast

    _tree = _ast.parse(Path(__file__).read_text(encoding="utf-8"))
    _main_fn = next(
        n for n in _tree.body
        if isinstance(n, _ast.FunctionDef) and n.name == "main"
    )
    _assigns = [
        n.lineno for n in _ast.walk(_main_fn)
        if isinstance(n, _ast.Assign)
        and any(isinstance(t, _ast.Name) and t.id == "notes" for t in n.targets)
    ]
    _calls = [
        n for n in _ast.walk(_main_fn)
        if isinstance(n, _ast.Call)
        and isinstance(n.func, _ast.Name)
        and n.func.id == "_main_publish"
    ]
    _call_line = _calls[0].lineno if _calls else -1
    _has_notes_arg = bool(_calls) and (
        any(isinstance(a, _ast.Name) and a.id == "notes" for a in _calls[0].args)
        or any(kw.arg == "notes" for kw in _calls[0].keywords)
    )
    check(
        "main() 接线静态断言：notes 先派生后传参",
        bool(_assigns) and all(l < _call_line for l in _assigns) and _has_notes_arg,
        f"→ assigns={_assigns} call@{_call_line} has_notes_arg={_has_notes_arg}",
    )
    # ── 资产回读 fail-closed 四路（N-SEC/FR-007；#117 修复的回归钉）──────────
    # digest 缺失时旧实现「跳过比对」直接放行 —— 截断 / 被替换的资产照样通过。
    # 用本地 HTTP 夹具（零外联）证明三条拒绝路径真的拒绝，且正常路径不白下载。
    import http.server
    import threading

    good = b"GOOD-APK-BYTES" * 64
    bad = b"TRUNCATED" * 31
    hits = {"n": 0}

    class _AssetHandler(http.server.BaseHTTPRequestHandler):
        def do_GET(self):  # noqa: N802
            hits["n"] += 1
            body = bad if self.path.endswith("/bad") else good
            self.send_response(404 if self.path.endswith("/404") else 200)
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)

        def log_message(self, *a):  # 静音访问日志
            pass

    _srv = http.server.HTTPServer(("127.0.0.1", 0), _AssetHandler)
    threading.Thread(target=_srv.serve_forever, daemon=True).start()
    _base = f"http://127.0.0.1:{_srv.server_address[1]}"
    _expected = hashlib.sha256(good).hexdigest()
    _saved_api = globals()["api"]

    def _probe(desc: str, digest, path: str, expect_ok: bool, expect_dl: int) -> None:
        before = hits["n"]
        globals()["api"] = lambda *a, **k: [
            {"name": "x.apk", "digest": digest, "url": _base + path}
        ]
        try:
            verify_uploaded_asset("o/r", 1, "x.apk", _expected)
            ok, detail = True, "通过"
        except SystemExit as e:
            ok, detail = False, f"拒绝(code={e.code})"
        dl = hits["n"] - before
        check(
            f"资产回读：{desc}",
            ok == expect_ok and dl == expect_dl,
            f"→ {detail} / 下载 {dl} 次（期望 {'通过' if expect_ok else '拒绝'} / {expect_dl}）",
        )

    try:
        _probe("① digest 缺失 + 字节一致", None, "/good", True, 1)
        _probe("② digest 缺失 + 字节被截断", None, "/bad", False, 1)
        _probe("③ digest 缺失 + 回读 404", None, "/404", False, 1)
        _probe("④ digest 存在 + 字节一致（不下载）", f"sha256:{_expected}", "/good", True, 0)
    finally:
        globals()["api"] = _saved_api
        _srv.shutdown()

    if failed:
        print(f"[self-test] ✗ {failed} 例不符 —— publish_release notes 装配回归失败", file=sys.stderr)
        return 1
    print("[self-test] ✓ publish_release notes 装配夹具全部符合预期")
    return 0


if __name__ == "__main__":
    main()
