#!/usr/bin/env python3
"""N-UPD-004 · vcdiff 差分包生成器（发布流水线 L0，R1 收口）。

职责（§5.1，全部 fail-closed）：
  1. 下载上一版已发布 APK（GitHub Release 资产），校验其 sha256 必须
     等于当前通道 version.json 的 download.sha256 —— 不符即跳过差分
     （exit 3），绝不现场重建基包（NB-24：同源码重构建字节可能不同）；
  2. 用 xdelta3 生成与客户端 VcdiffDecoder 兼容的差分包（`-S lzma`，
     与 VcdiffDecoderTest 夹具同工艺 —— 兼容性由「夹具同源」保证）；
  3. 自验：xdelta3 -d 回读解码 → 产物 sha256 必须等于目标 APK sha256
     （参考实现 = 同一工具的解码器，最权威的自证路径）；
  4. 体积门禁：size(patch) ≤ 0.25 × size(target)，超限不发补丁（exit 3，
     发布日志写明 skip reason —— 整包发布照常）；
  5. 输出元数据 JSON（fromTag/toTag/sizeBytes/sha256/baseSha256/
     targetSha256/compression/chunkSize/chunkSha256s）供 publish 消费。

退出码：0 = 差分就绪；3 = 诚实跳过（体积不划算 / 基包不可得 / 摘要不符）；
       1 = 环境或参数错误（xdelta3 缺失、文件不存在等）。

只用 Python stdlib（urllib/hashlib/lzma 不引入运行时依赖 —— ADR-011 语义，
本脚本只活在发布流水线，不进 Android 运行时）。
"""
from __future__ import annotations

import argparse
import hashlib
import json
import os
import shutil
import subprocess
import sys
import tempfile
import urllib.request
from pathlib import Path

API = "https://api.github.com"
DEFAULT_REPO = os.environ.get("ABYSS_RELEASE_REPO", "abyss-tool/Abyss-Tools-Release")
DEFAULT_CHUNK_SIZE = 2 * 1024 * 1024  # 2 MiB 分片口径常量（v3 客户端实验下线后停读）
DEFAULT_MAX_RATIO = 0.25


def die(msg: str, code: int = 1) -> None:
    print(f"[make_vcdiff] ✗ {msg}", file=sys.stderr)
    sys.exit(code)


def skip(msg: str) -> None:
    """诚实跳过：差分不划算 / 基包不可得 —— 整包发布不受影响（N-UPD-001 FR-004）。"""
    print(f"[make_vcdiff] ⏭ {msg}")
    sys.exit(3)


def sha256_of(path: str) -> str:
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 16), b""):
            h.update(chunk)
    return h.hexdigest()


def chunk_digests(path: str, chunk_size: int) -> list[str]:
    """按 chunk_size 切片逐段 SHA-256（N-UPD-004 §5.5 分片摘要，进已验签清单）。"""
    digests: list[str] = []
    with open(path, "rb") as f:
        while True:
            blob = f.read(chunk_size)
            if not blob:
                break
            digests.append(hashlib.sha256(blob).hexdigest())
    return digests


def ensure_xdelta3() -> str:
    which = shutil.which("xdelta3")
    if not which:
        die("xdelta3 不可用 —— 发布流水线需先安装（workflow 已带 apt-get install xdelta3）")
    return which


def api_json(path: str, token: str) -> dict:
    req = urllib.request.Request(f"{API}{path}")
    req.add_header("Authorization", f"Bearer {token}")
    req.add_header("Accept", "application/vnd.github+json")
    with urllib.request.urlopen(req, timeout=60) as resp:
        return json.loads(resp.read().decode())


def download_asset_bytes(asset_api_url: str, token: str) -> bytes:
    req = urllib.request.Request(asset_api_url)
    req.add_header("Authorization", f"Bearer {token}")
    req.add_header("Accept", "application/octet-stream")
    with urllib.request.urlopen(req, timeout=300) as resp:
        return resp.read()


def fetch_prev_base_apk(repo: str, prev_tag: str, token: str, out: Path) -> str:
    """按 tag 取上一版 Release 的首个 .apk 资产（已发布资产，绝不现场重建）。"""
    release = api_json(f"/repos/{repo}/releases/tags/{prev_tag}", token)
    assets = [a for a in release.get("assets", []) if a["name"].endswith(".apk")]
    if not assets:
        raise RuntimeError(f"{repo} {prev_tag} 无 .apk 资产")
    payload = download_asset_bytes(assets[0]["url"], token)
    out.write_bytes(payload)
    return sha256_of(str(out))


def run_xdelta3_encode(xdelta3: str, base: str, target: str, out: str) -> None:
    """-S lzma：与 VcdiffDecoderTest 夹具（Ubuntu 发行版 CI 默认行为）同工艺。"""
    proc = subprocess.run(
        [xdelta3, "-e", "-S", "lzma", "-s", base, target, out],
        capture_output=True, text=True, timeout=600,
    )
    if proc.returncode != 0 or not os.path.isfile(out) or os.path.getsize(out) == 0:
        raise RuntimeError(f"xdelta3 编码失败（exit {proc.returncode}）：{proc.stderr.strip()[:300]}")


def run_xdelta3_decode(xdelta3: str, base: str, patch: str, out: str) -> None:
    """自验（§5.1 步骤 3）：参考实现解码回读，产物必须逐字节等于目标 APK。"""
    proc = subprocess.run(
        [xdelta3, "-d", "-s", base, patch, out],
        capture_output=True, text=True, timeout=600,
    )
    if proc.returncode != 0:
        raise RuntimeError(f"xdelta3 解码自验失败（exit {proc.returncode}）：{proc.stderr.strip()[:300]}")


def main() -> None:
    parser = argparse.ArgumentParser(description="N-UPD-004 vcdiff 差分包生成器")
    parser.add_argument("--target", required=True, help="本次 release APK 路径")
    parser.add_argument("--from-tag", required=True, help="基版本 tag（如 v0.11.48）")
    parser.add_argument("--to-tag", required=True, help="目标版本 tag（如 v0.11.49）")
    parser.add_argument("--out", required=True, help="差分产物输出路径（.vcdiff）")
    parser.add_argument("--meta-out", required=True, help="元数据 JSON 输出路径")
    parser.add_argument("--base", default=None, help="本地基 APK 路径（缺省 = 从发布仓下载）")
    parser.add_argument("--base-sha256", default=None, help="基 APK 期望摘要（通道 version.json.download.sha256）")
    parser.add_argument("--repo", default=DEFAULT_REPO)
    parser.add_argument("--token", default=os.environ.get("RELEASE_TOKEN", ""))
    parser.add_argument("--max-ratio", type=float, default=DEFAULT_MAX_RATIO)
    parser.add_argument("--chunk-size", type=int, default=DEFAULT_CHUNK_SIZE)
    args = parser.parse_args()

    if not os.path.isfile(args.target):
        die(f"目标 APK 不存在：{args.target}")
    xdelta3 = ensure_xdelta3()

    target_sha = sha256_of(args.target)
    target_size = os.path.getsize(args.target)

    # ── 1. 基 APK（已发布资产 + 摘要门禁）────────────────────────────
    tmpdir = Path(tempfile.mkdtemp(prefix="abyss-vcdiff-"))
    try:
        if args.base:
            base_path = args.base
            if not os.path.isfile(base_path):
                die(f"基 APK 不存在：{base_path}")
            base_sha = sha256_of(base_path)
        else:
            if not args.token:
                die("远程取基包需要 RELEASE_TOKEN（或改用 --base 本地基）")
            base_path = str(tmpdir / f"base-{args.from_tag}.apk")
            try:
                base_sha = fetch_prev_base_apk(args.repo, args.from_tag, args.token, Path(base_path))
            except Exception as e:  # noqa: BLE001
                skip(f"基 APK 获取失败（{args.from_tag}）：{e} —— 整包发布照常")
                return
        if args.base_sha256 and base_sha != args.base_sha256.lower():
            skip(
                f"基 APK 摘要与通道不符（实际 {base_sha[:12]}… ≠ 期望 {args.base_sha256[:12]}…）"
                "—— NB-24：绝不基于未确认基线发差分"
            )
            return

        # ── 2. 编码 + 自验 ─────────────────────────────────────────
        out_dir = Path(args.out).parent
        out_dir.mkdir(parents=True, exist_ok=True)
        try:
            run_xdelta3_encode(xdelta3, base_path, args.target, args.out)
            decoded = str(tmpdir / "decoded.apk")
            run_xdelta3_decode(xdelta3, base_path, args.out, decoded)
        except Exception as e:  # noqa: BLE001
            skip(f"差分生成/自验失败：{e} —— 整包发布照常")
            return
        if sha256_of(decoded) != target_sha:
            skip("自验产物摘要 ≠ 目标 APK 摘要 —— 拒绝该差分包")
            return

        # ── 3. 体积门禁（FR-014）────────────────────────────────────
        patch_size = os.path.getsize(args.out)
        patch_sha = sha256_of(args.out)
        if patch_size > args.max_ratio * target_size:
            skip(
                f"体积门禁未过：差分 {patch_size} B > {args.max_ratio:.0%} × 整包 "
                f"{target_size} B —— 只发整包（D_ratio 诚实回退）"
            )
            return

        # ── 4. 元数据（含分片摘要，进已验签清单）────────────────────
        meta = {
            "schema": "abyss-patch-asset-v1",
            "fromTag": args.from_tag,
            "toTag": args.to_tag,
            "url": None,  # 由 publish_release.py 上传后回填资产 URL
            "sizeBytes": patch_size,
            "sha256": patch_sha,
            "baseSha256": base_sha,
            "targetSha256": target_sha,
            "targetSizeBytes": target_size,
            "compression": "xdelta3-lzma",
            "chunkSize": args.chunk_size,
            "chunkSha256s": chunk_digests(args.out, args.chunk_size),
        }
        Path(args.meta_out).parent.mkdir(parents=True, exist_ok=True)
        Path(args.meta_out).write_text(
            json.dumps(meta, ensure_ascii=False, indent=2) + "\n", encoding="utf-8",
        )
        print(f"[make_vcdiff] ✓ 差分就绪：{args.from_tag} → {args.to_tag}")
        print(
            f"[make_vcdiff]   patch {patch_size} B / target {target_size} B "
            f"= {patch_size / target_size:.1%}（门禁 ≤ {args.max_ratio:.0%}）"
        )
        print(f"[make_vcdiff]   sha256={patch_sha}  meta → {args.meta_out}")
    finally:
        shutil.rmtree(tmpdir, ignore_errors=True)


if __name__ == "__main__":
    main()
