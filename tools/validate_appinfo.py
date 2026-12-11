#!/usr/bin/env python3
"""CORE-002 FR-005 · AppInfo 单一事实源一致性校验。

`AppInfo.kt` 自称「版本单一事实源」，但 SDK 档位仍以字面量写在
`app/build.gradle.kts`，README 的「当前版本」又与 AppInfo 脱钩 —— 两处
漂移都真实发生过（2026-12：AppInfo.MIN_SDK=28 vs gradle minSdk=26；
README 停在 v0.10.0/46 而 AppInfo 已是 v0.10.24/70）。

本脚本把三处钉在同一组事实上：

  1. VERSION_NAME 必须为严格 `X.Y.Z`（三段十进制；预发布/构建段不入
     版本事实源 —— release-notes 命名与 version.json 校验都只认三段）；
  2. VERSION_CODE 必须为正整数；
  3. AppInfo.MIN_SDK / TARGET_SDK 必须等于 app/build.gradle.kts 的
     minSdk / targetSdk（AGENTS.md 工具链整组纪律；pr_guard R3 只守
     字面量，守不住「两处不一致」）；
  4. README.md 若声明「当前版本 **vX.Y.Z / versionCode N**」，必须与
     AppInfo 一致；
  5. docs/ANDROID_COMPAT.md 若声明「基线：compileSdk N」，必须与
     app/build.gradle.kts 的 compileSdk 同源（C-08：文档曾漂移在 36，
     代码在 M3E 改版 U0 已整组联动到 37）。

失败即 exit 1（fail-closed）；解析失败报人话原因，不静默跳过。每条不一致
都带**行号**（`文件:行`），便于贡献者直接定位漂移处。

自测（门禁自测基线 [7/17 自动纳入]）：
  python3 tools/validate_appinfo.py --self-test
"""
from __future__ import annotations

import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
APPINFO = ROOT / "core/common/src/main/kotlin/com/abyss/tools/core/common/AppInfo.kt"
GRADLE = ROOT / "app/build.gradle.kts"
README = ROOT / "README.md"

SEMVER_STRICT = re.compile(r"^(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)$")

READ_APPINFO = {
    "VERSION_NAME": re.compile(r'VERSION_NAME:\s*String\s*=\s*"([^"]+)"'),
    "VERSION_CODE": re.compile(r"VERSION_CODE:\s*Int\s*=\s*(\d+)"),
    "MIN_SDK": re.compile(r"MIN_SDK:\s*Int\s*=\s*(\d+)"),
    "TARGET_SDK": re.compile(r"TARGET_SDK:\s*Int\s*=\s*(\d+)"),
}

READ_GRADLE = {
    "minSdk": re.compile(r"\bminSdk\s*=\s*(\d+)"),
    "targetSdk": re.compile(r"\btargetSdk\s*=\s*(\d+)"),
    "compileSdk": re.compile(r"\bcompileSdk\s*=\s*(\d+)"),
}

# C-08：ANDROID_COMPAT.md 首行「基线」声明若存在，必须与 gradle 同源
#（文档曾漂移在 compileSdk 36，代码已是 37 —— M3E 改版 U0 整组联动）。
ANDROID_COMPAT = ROOT / "docs" / "ANDROID_COMPAT.md"
READ_COMPAT_COMPILE = re.compile(r"基线[：:]\s*compileSdk\s*(\d+)")

# 只认 README 的显式声明行；措辞变了（例如不再写「当前版本」）即视为不声明。
READ_README_VERSION = re.compile(
    r"当前版本\s*\*\*v([0-9]+\.[0-9]+\.[0-9]+)\s*/\s*versionCode\s*([0-9]+)\*\*"
)


def _first(pattern: re.Pattern[str], text: str) -> tuple[str, int] | None:
    """取首个匹配 → (值, 行号)；无匹配返回 None（解析失败不静默降级）。"""
    m = pattern.search(text)
    if m is None:
        return None
    return m.group(1), text.count("\n", 0, m.start()) + 1


def validate(
    *,
    appinfo_text: str,
    gradle_text: str,
    readme_text: str,
    compat_text: str | None = None,
) -> list[str]:
    """纯函数：对注入的文本做单一事实源校验，返回不一致清单（空即通过）。

    文本可注入 —— 供 --self-test 用合成夹具构造坏输入，不动真实文件。
    """
    errors: list[str] = []

    values: dict[str, tuple[str, int]] = {}
    for label, pattern in READ_APPINFO.items():
        hit = _first(pattern, appinfo_text)
        if hit is None:
            errors.append(f"AppInfo.kt: 缺少 {label} 字段（形态变更？本校验需同步更新）")
        else:
            values[label] = hit

    gradle_values: dict[str, tuple[str, int]] = {}
    for label, pattern in READ_GRADLE.items():
        hit = _first(pattern, gradle_text)
        if hit is None:
            errors.append(
                f"app/build.gradle.kts: 缺少 {label} 字面量（形态变更？本校验需同步更新）"
            )
        else:
            gradle_values[label] = hit

    # ① 版本名 / 版本号
    version_name = values.get("VERSION_NAME")
    if version_name is not None and not SEMVER_STRICT.match(version_name[0]):
        errors.append(
            f"AppInfo.kt:{version_name[1]}: VERSION_NAME 非严格 X.Y.Z（禁前导零 / 禁预发布段）"
            f" → {version_name[0]!r}"
        )
    version_code = values.get("VERSION_CODE")
    if version_code is not None and int(version_code[0]) <= 0:
        errors.append(
            f"AppInfo.kt:{version_code[1]}: VERSION_CODE 必须为正整数 → {version_code[0]}"
        )

    # ② AppInfo ↔ Gradle 的 SDK 档位
    for appinfo_key, gradle_key in (("MIN_SDK", "minSdk"), ("TARGET_SDK", "targetSdk")):
        a = values.get(appinfo_key)
        g = gradle_values.get(gradle_key)
        if a is not None and g is not None and a[0] != g[0]:
            errors.append(
                f"SDK 档位漂移：AppInfo.kt:{a[1]} {appinfo_key}={a[0]} 而 "
                f"app/build.gradle.kts:{g[1]} {gradle_key}={g[0]} —— 两处必须同值（升 SDK 须整组联动）"
            )

    # ③ ANDROID_COMPAT.md 的「基线 compileSdk」声明（C-08：可选声明，
    #    声明了就必须与 gradle 同源 —— 文档曾漂移在 36，代码已是 37）
    if compat_text is not None:
        mc = READ_COMPAT_COMPILE.search(compat_text)
        if mc is not None:
            g_compile = gradle_values.get("compileSdk")
            if g_compile is not None and mc.group(1) != g_compile[0]:
                cline = compat_text.count("\n", 0, mc.start()) + 1
                errors.append(
                    f"docs/ANDROID_COMPAT.md:{cline}: 基线 compileSdk {mc.group(1)} 与 "
                    f"app/build.gradle.kts:{g_compile[1]} compileSdk {g_compile[0]} 不一致 —— "
                    f"文档必须随整组联动同步（pr_guard R3）"
                )

    # ④ README 的「当前版本」声明（可选声明，声明了就必须对）
    m = READ_README_VERSION.search(readme_text)
    if m is not None:
        rline = readme_text.count("\n", 0, m.start()) + 1
        doc_name, doc_code = m.group(1), m.group(2)
        if version_name is not None and doc_name != version_name[0]:
            errors.append(
                f"README.md:{rline}: 当前版本 v{doc_name} 与 AppInfo.VERSION_NAME {version_name[0]} 不一致"
            )
        if version_code is not None and doc_code != version_code[0]:
            errors.append(
                f"README.md:{rline}: versionCode {doc_code} 与 AppInfo.VERSION_CODE {version_code[0]} 不一致"
            )

    return errors


# ── 合成夹具（坏输入必须被拒）────────────────────────────────────────
_APPINFO_OK = (
    "object AppInfo {\n"
    '    const val VERSION_NAME: String = "1.2.3"\n'
    "    const val VERSION_CODE: Int = 42\n"
    "    const val MIN_SDK: Int = 26\n"
    "    const val TARGET_SDK: Int = 28\n"
    "}\n"
)
_GRADLE_OK = (
    "android {\n"
    "    compileSdk = 37\n"
    "    defaultConfig {\n"
    "        minSdk = 26\n"
    "        targetSdk = 28\n"
    "    }\n"
    "}\n"
)
_README_OK = "> 当前版本 **v1.2.3 / versionCode 42**（AppInfo.kt 单一事实源）\n"
_COMPAT_OK = "> 基线：compileSdk 37 / minSdk 26 / **targetSdk 28（刻意钉死）**。\n"


def self_test() -> int:
    """门禁自身回归自检（--self-test）：一组「必须被拒」的坏输入夹具。

    断言两件事：确实报错 + 报错带正确行号。夹具取自真实回归形态
    （前导零版本 / SDK 档位漂移 / README 脱钩 / 文档 compileSdk 漂移）。
    """
    failed = 0

    def check(desc: str, ok: bool, detail: str = "") -> None:
        nonlocal failed
        if ok:
            print(f"[self-test] ✓ {desc}")
        else:
            failed += 1
            print(f"[self-test] ✗ {desc} {detail}", file=sys.stderr)

    def errs(appinfo=_APPINFO_OK, gradle=_GRADLE_OK, readme=_README_OK, compat=_COMPAT_OK):
        return validate(
            appinfo_text=appinfo, gradle_text=gradle, readme_text=readme, compat_text=compat
        )

    # 反例：全一致不许误报
    check("全一致不许误报", not errs())

    # 夹具 1：前导零 01.2.3（第 2 行）—— 运行时 SemVer.parse 拒绝，门禁必须同步拒
    bad = _APPINFO_OK.replace('"1.2.3"', '"01.2.3"')
    e = errs(appinfo=bad)
    check(
        "前导零 01.2.3 必须被拒且行号正确",
        any("AppInfo.kt:2" in x and "非严格" in x for x in e),
        f"→ {e}",
    )

    # 夹具 2：VERSION_CODE=0（第 3 行）—— 必须被拒
    bad = _APPINFO_OK.replace("VERSION_CODE: Int = 42", "VERSION_CODE: Int = 0")
    e = errs(appinfo=bad)
    check(
        "VERSION_CODE=0 必须被拒且行号正确",
        any("AppInfo.kt:3" in x and "正整数" in x for x in e),
        f"→ {e}",
    )

    # 夹具 3：MIN_SDK 28 vs gradle minSdk 26（AppInfo 第 4 行 / gradle 第 4 行）
    bad = _APPINFO_OK.replace("MIN_SDK: Int = 26", "MIN_SDK: Int = 28")
    e = errs(appinfo=bad)
    check(
        "SDK 档位漂移必须被拒且两侧行号正确",
        any(
            "档位漂移" in x and "AppInfo.kt:4" in x and "app/build.gradle.kts:4" in x
            for x in e
        ),
        f"→ {e}",
    )

    # 夹具 4：README 版本脱钩（README 第 1 行）
    e = errs(readme="> 当前版本 **v9.9.9 / versionCode 42**\n")
    check(
        "README 版本脱钩必须被拒且行号正确",
        any("README.md:1" in x and "不一致" in x for x in e),
        f"→ {e}",
    )

    # 夹具 5：ANDROID_COMPAT.md 基线 compileSdk 漂移（第 1 行）
    e = errs(compat="> 基线：compileSdk 36 / minSdk 26。\n")
    check(
        "文档 compileSdk 漂移必须被拒且行号正确",
        any("ANDROID_COMPAT.md:1" in x and "compileSdk" in x for x in e),
        f"→ {e}",
    )

    # 夹具 6：字段缺失（形态变更）—— 必须报「缺少」
    e = errs(appinfo='object AppInfo {\n    const val VERSION_NAME: String = "1.2.3"\n}\n')
    check("字段缺失必须被拒", any("缺少" in x for x in e), f"→ {e}")

    if failed:
        print(f"[self-test] ✗ {failed} 例不符 —— appinfo-sync 门禁回归失败", file=sys.stderr)
        return 1
    print("[self-test] ✓ validate_appinfo 全部夹具符合预期")
    return 0


def main(argv: list[str]) -> int:
    # ── 可选：门禁自身回归自检（python3 tools/validate_appinfo.py --self-test）
    if "--self-test" in argv:
        return self_test()

    appinfo_text = APPINFO.read_text(encoding="utf-8")
    gradle_text = GRADLE.read_text(encoding="utf-8")
    readme_text = README.read_text(encoding="utf-8")
    compat_text = ANDROID_COMPAT.read_text(encoding="utf-8") if ANDROID_COMPAT.is_file() else None

    errors = validate(
        appinfo_text=appinfo_text,
        gradle_text=gradle_text,
        readme_text=readme_text,
        compat_text=compat_text,
    )

    if errors:
        print(f"::error::[appinfo-sync] ✗ {len(errors)} 处不一致：", file=sys.stderr)
        for e in errors:
            print(f"  - {e}", file=sys.stderr)
        return 1

    version_name = _first(READ_APPINFO["VERSION_NAME"], appinfo_text)
    version_code = _first(READ_APPINFO["VERSION_CODE"], appinfo_text)
    min_sdk = _first(READ_GRADLE["minSdk"], gradle_text)
    target_sdk = _first(READ_GRADLE["targetSdk"], gradle_text)
    print(
        "[appinfo-sync] ✓ 单一事实源一致："
        f"v{version_name[0]} / versionCode {version_code[0]} / "
        f"minSdk {min_sdk[0]} / targetSdk {target_sdk[0]}"
    )
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
