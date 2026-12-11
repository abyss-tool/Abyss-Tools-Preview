#!/usr/bin/env python3
"""DC-019（第七轮方案 §7.2-4 · P5）· 参考图标定常量门禁（local_gate 第 16 步）。

校验 `core/appearance/.../BlurReference.kt` 与标定产物三处一致（常量表 /
golden / 门禁）：
  - 未标定态（`PROFILE: BlurReferenceProfile? = null`）：PASS —— 状态诚实
    （isCalibrated == false，无 reference 档 UI，FR-019 无假成功）；
  - 已标定态：`PROFILE = BlurReferenceProfile(` 八字段完整（sigmaPx/radius/
    downscale/passes/edgeFade/chromaticBleed/tintMix/referenceHash），
    referenceHash 须为 64 位 hex 且与 tools/fixtures/reference.hash 一致；
  - 半套常量 / 残缺表 / 非 hex hash：FAIL（禁止手改 —— 修改须重跑标定）。

--self-test：坏输入必须被拒（纳入 [7/16] 自测基线的自动发现）。
"""
import re
import sys
from pathlib import Path

REPO = Path(__file__).resolve().parent.parent
KT_PATH = REPO / "core/appearance/src/main/kotlin/com/abyss/tools/core/appearance/BlurReference.kt"
FIXTURE_HASH = REPO / "tools/fixtures/reference.hash"

FIELDS = ["sigmaPx", "radius", "downscale", "passes", "edgeFade",
          "chromaticBleed", "tintMix", "referenceHash"]
HEX64 = re.compile(r"^[0-9a-f]{64}$")


def check(source: str, fixture_hash: str | None) -> list[str]:
    errors: list[str] = []
    m = re.search(r"val PROFILE: BlurReferenceProfile\? = (\w+)\(", source)
    if "val PROFILE: BlurReferenceProfile? = null" in source:
        # 未标定态：唯一合法形态（不允许 null 之外再出现半套常量）
        if re.search(r"PROFILE\s*=\s*BlurReferenceProfile\(", source):
            errors.append("未标定态不得出现 PROFILE = BlurReferenceProfile( 常量形态")
        return errors
    if not m:
        return ["BlurReference.kt 缺少 PROFILE 声明（null 或完整常量二选一）"]
    block = source[m.start():source.index(")", m.start())]
    for field in FIELDS:
        fm = re.search(rf"{field}\s*=\s*([^,)\n]+)", block)
        if not fm:
            errors.append(f"已标定常量缺字段：{field}")
    hm = re.search(r"referenceHash\s*=\s*\"([^\"]+)\"", block)
    if hm and not HEX64.match(hm.group(1)):
        errors.append("referenceHash 须为 64 位小写 hex")
    if hm and fixture_hash is not None and hm.group(1) != fixture_hash:
        errors.append("referenceHash 与 tools/fixtures/reference.hash 不一致（须重跑标定，禁止手改）")
    return errors


def self_test() -> int:
    ok = True
    cases = [
        # (name, source, fixture, expect_pass)
        ("未标定 null", "object BlurReference { val PROFILE: BlurReferenceProfile? = null }", None, True),
        ("未标定但混入常量", "val PROFILE: BlurReferenceProfile? = null\n val PROFILE = BlurReferenceProfile(", None, False),
        ("已标定完整", "val PROFILE: BlurReferenceProfile? = BlurReferenceProfile(sigmaPx = 5.0f, radius = 12, downscale = 4, passes = 2, edgeFade = 0.35f, chromaticBleed = 0.0f, tintMix = 0.45f, referenceHash = \""
         + "a" * 64 + "\")", "a" * 64, True),
        ("已标定缺字段", "val PROFILE: BlurReferenceProfile? = BlurReferenceProfile(radius = 12)", None, False),
        ("非 hex hash", "val PROFILE: BlurReferenceProfile? = BlurReferenceProfile(radius = 12, referenceHash = \"xyz\")", None, False),
        ("hash 不一致", "val PROFILE: BlurReferenceProfile? = BlurReferenceProfile(radius = 12, referenceHash = \""
         + "b" * 64 + "\")", "a" * 64, False),
        ("缺声明", "object BlurReference { }", None, False),
    ]
    for name, src, fx, expect_pass in cases:
        got = check(src, fx)
        passed = (not got) == expect_pass
        print(f"[self-test] {'✓' if passed else '✗'} {name}" + ("" if passed else f" → {got}"))
        ok = ok and passed
    print("OK" if ok else "FAILED")
    return 0 if ok else 1


def main() -> int:
    if "--self-test" in sys.argv[1:]:
        return self_test()
    if not KT_PATH.exists():
        print("error: BlurReference.kt 不存在", file=sys.stderr)
        return 2
    source = KT_PATH.read_text(encoding="utf-8")
    fixture = FIXTURE_HASH.read_text(encoding="utf-8").strip() if FIXTURE_HASH.exists() else None
    errors = check(source, fixture)
    if errors:
        for e in errors:
            print(f"validate_blur_reference: ✗ {e}")
        return 1
    state = "未标定（PROFILE = null · 状态诚实）" if " = null" in source else "已标定（hash 与夹具一致）"
    print(f"validate_blur_reference: ✓ {state}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
