#!/usr/bin/env python3
"""dcl_guard.py —— 动态代码加载（DCL）安全加固静态门禁（N-DCL-001 FR-007，P1）。

为既有规划项 N-PLG-001（DexClassLoader 进程内插件加载）补**安全前置规格**
的门禁落地：把 Android 官方 DCL 缓解措施（可信来源 / 完整性校验 / 内部存储）
变成可验收的 CI 红线 —— 「先加载后补安全」从类型上不可能。

五类坏写法（N-DCL-001 AC-005，全部 fail-closed）＋ 插件句柄边界（N-UI-004）：
  R1 构造点越权：DexClassLoader/PathClassLoader 构造只允许出现在
     core/plugin/**（宿主插件安装器归口；app / feature 一律拒绝）；
  R2 缺完整性校验：构造点所在文件必须同时出现摘要校验词
     （sha256 / digest）与签名校验词（minisig / signature / verify）；
  R3 外部存储：构造点所在文件出现 /sdcard、getExternalStorageDirectory
     等外部存储引用（DCL 资产必须落应用内部存储）；
  R4 远程资产：构造点所在文件出现 http(s) URL 字面量以 .jar/.dex/.apk
     结尾（禁止从 URL 直接加载远程 dex —— Play 政策红线）；
  R5 缺内部存储断言：构造点所在文件必须出现 canonical / filesDir / dataDir
     之一（路径穿越断言的最低证据）；
  R6 插件句柄边界（N-UI-004 §5.4 / FR-023）：plugin-sdk/** 与 core/plugin/**
     不得引用 androidx.viewpager2 / material.bottomnavigation /
     androidx.fragment.app / com.abyss.tools.ui.paging —— 插件只经
     PagerTabContract 内容工厂进壳，不得获得导航容器句柄。

判定全部在**掩码文本**上做（字符串 / 注释置空但保留换行）—— KDoc 示例
与文档字符串里的类名不算构造点；真实代码位出现构造即按上述规则裁决。

用法：
  python3 tools/dcl_guard.py             # 全仓扫描
  python3 tools/dcl_guard.py --self-test # 自测（五类坏写法各 1 例必须被拒）
  python3 tools/dcl_guard.py --root DIR  # 指定仓库根（测试用）

返回码：0 = 通过；1 = 存在违规（local_gate / CI 阻断）；2 = 用法错误。
"""

from __future__ import annotations

import argparse
import re
import sys
import tempfile
from pathlib import Path

REPO_ROOT_DEFAULT = Path(__file__).resolve().parent.parent

RE_CLASS_LOADER_CTOR = re.compile(r"\b(?:DexClassLoader|PathClassLoader)\s*\(")

# R6 插件句柄边界（N-UI-004 §5.4 / FR-023）：插件契约与插件框架不得
# 引用过渡壳 View 系导航句柄 —— 插件 UI 只经 PagerTabContract 内容工厂
# 进壳（纯 Composable），不得持有 BNV / VP2 / Fragment / 桥接层类型。
R6_PLUGIN_PREFIXES = ("plugin-sdk/", "core/plugin/")
RE_PLUGIN_HANDLE = re.compile(
    r"\bandroidx\.viewpager2\b"
    r"|\bcom\.google\.android\.material\.bottomnavigation\b"
    r"|\bandroidx\.fragment\.app\b"
    r"|\bcom\.abyss\.tools\.ui\.paging\b"
)

# R2 完整性证据（同文件内出现即算 —— 大小写不敏感子串：verifySha256 /
# assertCanonical 这类标识符同样是证据，不要求独立词）
RE_DIGEST_WORD = re.compile(r"sha-?256|digest", re.IGNORECASE)
RE_SIGNATURE_WORD = re.compile(r"minisig|signature|verifyDiagnostic", re.IGNORECASE)
# R3 外部存储红线
RE_EXTERNAL_STORAGE = re.compile(
    r"/sdcard\b|getExternalStorageDirectory|getExternalFilesDirs|Environment\.getExternal"
)
# R4 远程 dex/jar 资产
RE_REMOTE_CODE_URL = re.compile(r"https?://\S+\.(?:jar|dex|apk)\b")
# R5 内部存储断言证据（子串 + 大小写不敏感：assertCanonical / canonicalFile 同算）
RE_INTERNAL_ASSERT = re.compile(r"canonical|filesDir|dataDir|internalPath", re.IGNORECASE)


def strip_comments_and_strings(code: str) -> str:
    """与 verified_action_guard.py 同款掩码（保留换行，行号不漂移）。"""
    out: list[str] = []
    i, n = 0, len(code)
    state = "code"
    while i < n:
        ch = code[i]
        nxt = code[i + 1] if i + 1 < n else ""
        if state == "code":
            if ch == "/" and nxt == "/":
                state = "line_comment"
                out.append("  ")
                i += 2
                continue
            if ch == "/" and nxt == "*":
                state = "block_comment"
                out.append("  ")
                i += 2
                continue
            if code.startswith('"""', i):
                state = "triple"
                out.append("   ")
                i += 3
                continue
            if ch == '"':
                state = "string"
                out.append(" ")
                i += 1
                continue
            if ch == "'":
                state = "char"
                out.append(" ")
                i += 1
                continue
            out.append(ch)
            i += 1
        elif state == "line_comment":
            if ch == "\n":
                out.append("\n")
                state = "code"
            else:
                out.append(" ")
            i += 1
        elif state == "block_comment":
            if ch == "*" and nxt == "/":
                out.append("  ")
                state = "code"
                i += 2
                continue
            out.append("\n" if ch == "\n" else " ")
            i += 1
        elif state == "triple":
            if code.startswith('"""', i):
                out.append("   ")
                state = "code"
                i += 3
                continue
            out.append("\n" if ch == "\n" else " ")
            i += 1
        elif state == "string":
            if ch == "\\":
                out.append("  ")
                i += 2
                continue
            if ch == '"':
                out.append(" ")
                state = "code"
            elif ch == "\n":
                out.append("\n")
            else:
                out.append(" ")
            i += 1
        else:  # char
            if ch == "\\":
                out.append("  ")
                i += 2
                continue
            if ch == "'":
                out.append(" ")
                state = "code"
            else:
                out.append(" ")
            i += 1
    return "".join(out)


def line_no(code: str, pos: int) -> int:
    return code.count("\n", 0, pos) + 1


def scan_dcl(root: Path) -> list[str]:
    """五类坏写法扫描（src/main 的 .kt，掩码判定）。"""
    violations: list[str] = []
    for kt in sorted(root.rglob("*.kt")):
        rel = kt.relative_to(root).as_posix()
        if "/src/main/" not in f"/{rel}":
            continue
        raw = kt.read_text(encoding="utf-8")
        stripped = strip_comments_and_strings(raw)
        for m in RE_CLASS_LOADER_CTOR.finditer(stripped):
            where = f"{rel}:{line_no(stripped, m.start())}"
            # R1 归口
            if not rel.startswith("core/plugin/"):
                violations.append(
                    f"  · {where} {m.group(0)}构造点越权（R1）—— DCL 只允许"
                    "出现在 core/plugin（插件安装器归口，N-DCL-001 FR-001/005）"
                )
                continue
            # R2 完整性证据
            if not RE_DIGEST_WORD.search(stripped):
                violations.append(
                    f"  · {where} DCL 文件缺摘要校验证据（R2：sha256/digest）"
                    " —— 加载前必须校验文件完整性（Android DCL 官方缓解措施）"
                )
            if not RE_SIGNATURE_WORD.search(stripped):
                violations.append(
                    f"  · {where} DCL 文件缺签名校验证据（R2：minisig/signature）"
                    " —— 插件资产必须先验签（N-SEC-001 信任锚）"
                )
            # R3 外部存储
            if RE_EXTERNAL_STORAGE.search(stripped):
                violations.append(
                    f"  · {where} DCL 文件引用外部存储（R3）—— 可执行内容"
                    "只允许应用内部存储（N-DCL-001 FR-002）"
                )
            # R4 远程资产（URL 天然住在字符串字面量里 —— 对原文判定，
            # 但仅限真实构造点所在文件；KDoc 里的说明不构成构造点前提）
            if RE_REMOTE_CODE_URL.search(raw):
                violations.append(
                    f"  · {where} DCL 文件含远程 dex/jar/apk URL（R4）——"
                    "禁止从 URL 直接加载远程代码（Play 政策红线）"
                )
            # R5 内部存储断言
            if not RE_INTERNAL_ASSERT.search(stripped):
                violations.append(
                    f"  · {where} DCL 文件缺 canonical/filesDir 断言证据（R5）"
                    " —— 路径穿越防线最低证据（N-DCL-001 FR-002）"
                )
    return violations


def run_all(root: Path) -> list[str]:
    return scan_dcl(root) + scan_plugin_boundary(root)


def scan_plugin_boundary(root: Path) -> list[str]:
    """R6：插件侧 View 系导航句柄扫描（掩码判定，KDoc 示例不算）。"""
    violations: list[str] = []
    sources = sorted(root.rglob("*.kt")) + sorted(root.rglob("*.java"))
    for src in sources:
        rel = src.relative_to(root).as_posix()
        if not rel.startswith(R6_PLUGIN_PREFIXES):
            continue
        if "/src/main/" not in f"/{rel}":
            continue
        stripped = strip_comments_and_strings(src.read_text(encoding="utf-8"))
        for m in RE_PLUGIN_HANDLE.finditer(stripped):
            where = f"{rel}:{line_no(stripped, m.start())}"
            violations.append(
                f"  · {where} 插件侧引用 View 系导航句柄 {m.group(0)!r}（R6）——"
                "插件不得获得 ViewPager2 / BottomNavigationView / Fragment /"
                "过渡壳类型（N-UI-004 FR-023，经 PagerTabContract 内容工厂进壳）"
            )
    return violations


# ── 自测（五类坏写法各 1 例 + 合法写法放行）──────────────────────────────


def self_test() -> int:
    failures = 0
    with tempfile.TemporaryDirectory() as tmp:
        root = Path(tmp)

        def write(rel: str, code: str) -> None:
            path = root / rel
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(f"package demo\n{code}\n", encoding="utf-8")

        def count() -> int:
            return len(run_all(root))

        # R1：app 内构造（越权位置）
        write("app/src/main/kotlin/demo/Loader.kt", "val l = DexClassLoader(p, f, null, javaClass.classLoader)")
        if count() != 1:
            failures += 1
            print("  ✗ R1 app 内构造未拦截")
        (root / "app/src/main/kotlin/demo/Loader.kt").unlink()

        # R2：core/plugin 内构造但无校验证据
        write(
            "core/plugin/src/main/kotlin/demo/Loader.kt",
            "val l = DexClassLoader(p, f, null, javaClass.classLoader)",
        )
        got = count()
        if got < 3:  # R2 两条（摘要 + 签名）+ R5 一条
            failures += 1
            print(f"  ✗ R2/R5 缺校验证据未全拦截：实得 {got}")
        (root / "core/plugin/src/main/kotlin/demo/Loader.kt").unlink()

        # R3：外部存储引用（校验证据齐全，仅外部存储红线）
        write(
            "core/plugin/src/main/kotlin/demo/Loader.kt",
            "val f = File(Environment.getExternalStorageDirectory(), \"p.dex\")\n"
            "val l = PathClassLoader(f.path, null, javaClass.classLoader)\n"
            "val ok = verifySha256(f) && checkSignature() && assertCanonical(f)",
        )
        got = count()
        if got != 1 or "R3" not in " ".join(run_all(root)):
            failures += 1
            print(f"  ✗ R3 外部存储未拦截：实得 {got}")
        (root / "core/plugin/src/main/kotlin/demo/Loader.kt").unlink()

        # R4：远程 dex URL（字符串字面量；其余证据齐全）
        write(
            "core/plugin/src/main/kotlin/demo/Loader.kt",
            "val url = \"https://evil.example.com/plugin.dex\"\n"
            "val l = DexClassLoader(p, f, null, javaClass.classLoader)\n"
            "val ok = verifySha256(f) && checkSignature() && assertCanonical(f)",
        )
        got = count()
        if got != 1:
            failures += 1
            print(f"  ✗ R4 远程 dex URL 未拦截：实得 {got}")
        (root / "core/plugin/src/main/kotlin/demo/Loader.kt").unlink()

        # R5：缺内部存储断言（校验证据齐全但无 canonical/filesDir）
        write(
            "core/plugin/src/main/kotlin/demo/Loader.kt",
            "verifySha256(bytes)\nsignatureCheck()\n"
            "val l = DexClassLoader(p, f, null, javaClass.classLoader)",
        )
        got = count()
        if got != 1 or "R5" not in " ".join(run_all(root)):
            failures += 1
            print(f"  ✗ R5 缺内部存储断言未拦截：实得 {got}")
        (root / "core/plugin/src/main/kotlin/demo/Loader.kt").unlink()

        # 合法写法：core/plugin + 摘要 + 签名 + 内部存储断言 + 无外部/远程
        write(
            "core/plugin/src/main/kotlin/demo/GoodLoader.kt",
            "val dir = File(context.filesDir, \"plugins\")\n"
            "val target = File(dir, \"p.dex\").canonicalFile\n"
            "check(sha256Of(target) == expectedSha256)\n"
            "verifySignature(minisigText)\n"
            "val loader = DexClassLoader(target.path, dir.path, null, javaClass.classLoader)",
        )
        if count() != 0:
            failures += 1
            print("  ✗ 合法写法应放行")

        # KDoc / 字符串里的类名不算构造点
        write(
            "feature/demo/src/main/kotlin/demo/Doc.kt",
            "/** DexClassLoader( 仅文档示例 */\nval s = \"PathClassLoader(字符串)\"\n",
        )
        if count() != 0:
            failures += 1
            print("  ✗ KDoc / 字符串示例应放行")

        # R6：插件契约引用 View 系导航句柄（N-UI-004 FR-023）
        write(
            "plugin-sdk/plugin-api/src/main/java/demo/Leak.java",
            "import androidx.viewpager2.widget.ViewPager2;\n"
            "import com.abyss.tools.ui.paging.PagerTabContract;\n",
        )
        got = count()
        if got != 2 or "R6" not in " ".join(run_all(root)):
            failures += 1
            print(f"  ✗ R6 插件句柄越界未拦截：实得 {got}")
        (root / "plugin-sdk/plugin-api/src/main/java/demo/Leak.java").unlink()

        # R6 合法写法：插件契约零 View 系引用（纯 Composable 工厂）
        write(
            "plugin-sdk/plugin-api/src/main/java/demo/Good.java",
            "public interface Good { int index(); }\n",
        )
        if count() != 0:
            failures += 1
            print("  ✗ R6 合法插件契约应放行")

    if failures:
        print(f"[dcl-guard] ✗ 自测 {failures} 例未过", file=sys.stderr)
        return 1
    print("[dcl-guard] ✓ 自测 9 例全部通过（五类坏写法 + R6 插件句柄边界均被拒，合法写法放行）")
    return 0


def main() -> int:
    parser = argparse.ArgumentParser(description="DCL 安全加固静态门禁（N-DCL-001）")
    parser.add_argument("--root", type=Path, default=REPO_ROOT_DEFAULT)
    parser.add_argument("--self-test", action="store_true")
    args = parser.parse_args()

    if args.self_test:
        return self_test()

    violations = run_all(args.root)
    if violations:
        print(f"[dcl-guard] ✗ {len(violations)} 处违规：", file=sys.stderr)
        for v in violations:
            print(v, file=sys.stderr)
        return 1
    print("[dcl-guard] ✓ R1 归口 / R2 完整性 / R3 内部存储 / R4 远程资产 / R5 路径断言 / R6 插件句柄边界 全部通过")
    return 0


if __name__ == "__main__":
    sys.exit(main())
