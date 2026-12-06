#!/usr/bin/env python3
"""N-FPV-008 · 文件预览模块门禁（preview_gate）。

四项检查（与 CI `preview` job 同源，AGENTS.md 门禁注册表纪律）：

  --offline-audit  离线边界：清单无网络权限、构建脚本无网络依赖、
                   源码无 HttpURLConnection / java.net.URL / loadUrl(
  --pure-jvm       纯 JVM 边界：contract / route / parser 三包零 android.* import
  --registry       注册表：preview-renderers.json 与代码 key 一一对应、priority 为整数
  --strings        文案：Kotlin 字符串字面量不得含 CJK（必须进 strings.xml）

门禁自测（--self-test）：用临时目录构造「必须被拒」的坏输入夹具，
确保检查项不是空跑。任一检查失败返回 1。
"""

from __future__ import annotations

import json
import re
import sys
import tempfile
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parent.parent
MODULE = "core/preview"
FORBIDDEN_DEPS = ("okhttp", "retrofit", "jsoup", "coil", "picasso", "glide", "volley")
FORBIDDEN_APIS = ("HttpURLConnection", "java.net.URL", "loadUrl(")
PURE_PACKAGES = ("contract", "route", "parser")
CJK = re.compile(r"[\u4e00-\u9fff]")


def strip_comments(text: str) -> str:
    """去掉 // 与 /* */ 注释，避免「注释里提到禁用词」被误判。"""
    out: list[str] = []
    i, n = 0, len(text)
    in_block = False
    while i < n:
        if in_block:
            j = text.find("*/", i)
            if j < 0:
                break
            i = j + 2
            in_block = False
            continue
        if text.startswith("/*", i):
            in_block = True
            i += 2
            continue
        if text.startswith("//", i):
            j = text.find("\n", i)
            i = n if j < 0 else j
            continue
        out.append(text[i])
        i += 1
    return "".join(out)


def kotlin_files(root: Path, sub: str = "src/main") -> list[Path]:
    base = root / MODULE / sub
    if not base.exists():
        return []
    return sorted(base.rglob("*.kt"))


def check_offline(root: Path) -> list[str]:
    errors: list[str] = []
    manifest = root / MODULE / "src/main/AndroidManifest.xml"
    if not manifest.exists():
        errors.append("缺少 AndroidManifest.xml")
    else:
        text = manifest.read_text(encoding="utf-8")
        if "INTERNET" in text or "ACCESS_NETWORK_STATE" in text:
            errors.append("AndroidManifest.xml 申请了网络权限")
    gradle = root / MODULE / "build.gradle.kts"
    if gradle.exists():
        for line in gradle.read_text(encoding="utf-8").splitlines():
            code = strip_comments(line)
            if "implementation(" not in code and "api(" not in code:
                continue
            low = code.lower()
            for dep in FORBIDDEN_DEPS:
                if dep in low:
                    errors.append(f"build.gradle.kts 引入了网络依赖：{dep}")
    for path in kotlin_files(root):
        code = strip_comments(path.read_text(encoding="utf-8"))
        for api in FORBIDDEN_APIS:
            if api in code:
                errors.append(f"{path.relative_to(root)} 使用了网络 API：{api}")
    return errors


def check_pure_jvm(root: Path) -> list[str]:
    errors: list[str] = []
    for pkg in PURE_PACKAGES:
        for path in kotlin_files(root, f"src/main/kotlin/com/abyss/tools/core/preview/{pkg}"):
            for line in path.read_text(encoding="utf-8").splitlines():
                code = strip_comments(line).strip()
                if code.startswith("import android."):
                    errors.append(f"{path.relative_to(root)} 违反纯 JVM 边界：{code}")
    return errors


def check_registry(root: Path) -> list[str]:
    errors: list[str] = []
    manifest = root / MODULE / "preview-renderers.json"
    if not manifest.exists():
        return ["缺少 preview-renderers.json"]
    data = json.loads(manifest.read_text(encoding="utf-8"))
    renderers = data.get("renderers", [])
    keys = [item.get("key") for item in renderers]
    if len(keys) != len(set(keys)):
        errors.append("preview-renderers.json 存在重复 key")
    for item in renderers:
        if not isinstance(item.get("priority"), int):
            errors.append(f"renderer {item.get('key')} 的 priority 必须是整数")
    source = root / MODULE / "src/main/kotlin/com/abyss/tools/core/preview/parser/BuiltinParsers.kt"
    if not source.exists():
        errors.append("缺少 BuiltinParsers.kt")
        return errors
    code = source.read_text(encoding="utf-8")
    code_keys = set(re.findall(r'override val key = "([a-z0-9]+)"', code))
    missing = sorted(set(keys) - code_keys)
    extra = sorted(code_keys - set(keys))
    if missing:
        errors.append(f"登记表有但代码没有的 renderer：{missing}")
    if extra:
        errors.append(f"代码有但登记表没有的 renderer：{extra}")
    return errors


def check_strings(root: Path) -> list[str]:
    """只扫 UI 层：解析器的异常消息是开发者诊断信息，不是用户可见文案。"""
    errors: list[str] = []
    for path in kotlin_files(root, "src/main/kotlin/com/abyss/tools/core/preview/ui"):
        code = strip_comments(path.read_text(encoding="utf-8"))
        for match in re.finditer(r'"((?:[^"\\]|\\.)*)"', code):
            literal = match.group(1)
            if CJK.search(literal):
                line = code[: match.start()].count("\n") + 1
                errors.append(f"{path.relative_to(root)}:{line} 字符串字面量含中文（应进 strings.xml）")
    return errors


CHECKS = {
    "--offline-audit": check_offline,
    "--pure-jvm": check_pure_jvm,
    "--registry": check_registry,
    "--strings": check_strings,
}


def run_all(root: Path) -> int:
    failed = 0
    for name, fn in CHECKS.items():
        errors = fn(root)
        if errors:
            failed += 1
            print(f"::error::preview_gate {name} 失败：", file=sys.stderr)
            for e in errors:
                print(f"  · {e}", file=sys.stderr)
        else:
            print(f"✅ {name} 通过")
    return 1 if failed else 0


def self_test() -> int:
    """坏输入夹具必须被拒，防止门禁空跑。"""
    cases = []

    with tempfile.TemporaryDirectory() as td:
        root = Path(td)
        (root / MODULE / "src/main").mkdir(parents=True)
        (root / MODULE / "src/main/AndroidManifest.xml").write_text(
            '<manifest xmlns:android="http://schemas.android.com/apk/res/android">'
            '<uses-permission android:name="android.permission.INTERNET"/></manifest>',
            encoding="utf-8",
        )
        cases.append(("网络权限必须被拒", check_offline(root)))

        pkg = root / MODULE / "src/main/kotlin/com/abyss/tools/core/preview/parser"
        pkg.mkdir(parents=True)
        (pkg / "Bad.kt").write_text("import android.net.Uri\n", encoding="utf-8")
        cases.append(("纯 JVM 边界必须被拒", check_pure_jvm(root)))

        (pkg / "Bad.kt").unlink()
        ui = root / MODULE / "src/main/kotlin/com/abyss/tools/core/preview/ui"
        ui.mkdir(parents=True)
        (ui / "Bad.kt").write_text('val s = "中文"\n', encoding="utf-8")
        cases.append(("中文字面量必须被拒", check_strings(root)))

    with tempfile.TemporaryDirectory() as td:
        root = Path(td)
        (root / MODULE).mkdir(parents=True)
        (root / MODULE / "preview-renderers.json").write_text(
            json.dumps({"renderers": [{"key": "pdf", "priority": 220}, {"key": "pdf", "priority": 220}]}),
            encoding="utf-8",
        )
        cases.append(("重复 key 必须被拒", check_registry(root)))

    failed = 0
    for desc, errors in cases:
        if errors:
            print(f"[self-test] ✓ {desc}")
        else:
            failed += 1
            print(f"[self-test] ✗ {desc} 未被检出", file=sys.stderr)
    if failed:
        return 1
    print("[self-test] ✓ preview_gate 全部夹具符合预期")
    return 0


def main(argv: list[str]) -> int:
    if "--self-test" in argv:
        return self_test()
    root = REPO_ROOT
    selected = [arg for arg in argv if arg in CHECKS]
    if not selected:
        return run_all(root)
    failed = 0
    for name in selected:
        errors = CHECKS[name](root)
        if errors:
            failed = 1
            print(f"::error::preview_gate {name} 失败：", file=sys.stderr)
            for e in errors:
                print(f"  · {e}", file=sys.stderr)
        else:
            print(f"✅ {name} 通过")
    return failed


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
