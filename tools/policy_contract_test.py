#!/usr/bin/env python3
"""policy_contract_test.py —— 新契约夹具校验 + 坏输入自测（local_gate 第 14 步）。

N-SCR-001（DC-015 abyss-script-index-v1）与 N-POL-001（DC-016
abyss-policy-v1）两份新契约的夹具镜像校验（DC-010 纪律：夹具即通道契约
镜像，validate_manifests.py 同款思路的扩展步）；v0.12 M3 批次扩容：

  1. 校验 `core/update/src/test/resources/channel/script-index.json`：
     schema / id 形态 / SemVer（无前导零、不超 Int）/ kind / riskLevel /
     capabilities 白名单 / https + 拉取域白名单 / 体积正且有界 / 64 位
     十六进制摘要 / license —— 与 Kotlin `ScriptIndexPolicy` 逐条同构；
  2. 校验 `feature/syspower/src/test/resources/policy/policy-templates.json`：
     schema / id / SemVer / 包名精确（禁通配、须点分、不重复）/ 权限名形态 /
     appop 枚举（大写下划线 + allow/ignore/default）/ 触发器类型白名单 /
     invalidatedBy 非空 —— 与 Kotlin `PolicyValidation` 逐条同构；
  3. 校验 `feature/syspower/src/test/resources/scenario/scenario-profiles.json`
     （DC-017 abyss-scenario-v1）：字段分层三组（display / scheduler /
     overlay）/ 取值域（refresh 30-240 或 auto、dpi 120-640、cache 16-128
     或 default）/ 标题禁 shell 元字符 / 触发器白名单 / invalidatedBy
     非空 —— 与 Kotlin `ScenarioValidation` 逐条同构；
  4. 校验 `feature/battery/src/test/resources/telemetry/telemetry-samples.jsonl`
     （DC-018 abyss-telemetry-v1）：逐行 JSON（单行一样本）/ schema /
     sampledAt 正整数 / 不可读字段 null（绝不填 0）/ 夹具恰含 1 条坏行
     （坏行跳过口径的镜像断言）—— 与 Kotlin `TelemetryParsers` 同构；
  5. 遥测零网络静态断言（N-VIZ-001 AC-002）：`feature/battery` 源集与
     构建脚本零网络引用（import 层面拒 okhttp / java.net / HttpClient /
     core:update —— 模块依赖图的结构性保证升格为 CI 门禁）；
  6. `--self-test`：一组「必须被拒」的坏输入夹具（前导零 SemVer / 通配符
     包名 / 非 https URL / 坏 sha256 / 空 invalidatedBy / 超域 dpi / 元
     字符标题……），规则失灵会在 CI 直接暴露（门禁自测基线纪律）。

用法：
  python3 tools/policy_contract_test.py             # 夹具校验
  python3 tools/policy_contract_test.py --self-test # 坏输入自测
  python3 tools/policy_contract_test.py --root DIR  # 指定仓库根（测试用）

返回码：0 = 通过；1 = 存在校验失败（local_gate / CI 阻断）。
"""

from __future__ import annotations

import argparse
import json
import re
import sys
from pathlib import Path

REPO_ROOT_DEFAULT = Path(__file__).resolve().parent.parent

SEMVER = re.compile(r"^(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)$")
INT_MAX = 2**31 - 1
SHA256 = re.compile(r"^[0-9a-fA-F]{64}$")
SCRIPT_ID = re.compile(r"^[a-z0-9][a-z0-9-]{0,63}$")
POLICY_ID = re.compile(r"^[a-z0-9][a-z0-9-]{0,63}$")
PACKAGE = re.compile(r"^[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z0-9_]+)+$")
PERMISSION = re.compile(r"^[a-z][a-zA-Z0-9_]*(\.[a-zA-Z0-9_]+)+$")
APP_OP = re.compile(r"^[A-Z_]+$")
SCRIPT_KINDS = {"shell", "python"}
RISK_LEVELS = {"low", "medium", "high"}
APP_OP_MODES = {"allow", "ignore", "default"}
KNOWN_CAPABILITIES = {"SHIZUKU_SHELL"}
TRIGGER_TYPES = {"FOREGROUND_PACKAGE", "TIME", "BATTERY_LEVEL", "CHARGING"}
SCENARIO_SHELL_METACHARS = set(";&|`$\"'\\<>")
SCENARIO_REFRESH_MIN, SCENARIO_REFRESH_MAX = 30, 240
SCENARIO_DPI_MIN, SCENARIO_DPI_MAX = 120, 640
SCENARIO_CACHE_MIN, SCENARIO_CACHE_MAX = 16, 128
SCRIPT_INDEX_HOSTS = {
    "raw.githubusercontent.com",
    "github.com",
    "objects.githubusercontent.com",
    "release-assets.githubusercontent.com",
}
MAX_ASSET_BYTES = 64 * 1024 * 1024

errors: list[str] = []


def fail(msg: str) -> None:
    errors.append(msg)


def read_json(path: Path):
    try:
        return json.loads(path.read_text(encoding="utf-8"))
    except FileNotFoundError:
        fail(f"{path}: 夹具文件缺失")
    except json.JSONDecodeError as e:
        fail(f"{path}: JSON 解析失败（第 {e.lineno} 行第 {e.colno} 列）→ {e.msg}")
    except OSError as e:
        fail(f"{path}: 读取失败 → {e}")
    return None


def check_semver(value, where: str) -> None:
    if not isinstance(value, str) or not SEMVER.match(value):
        fail(f"{where}: 非法 SemVer → {value!r}（须 0|[1-9] 开头，无前导零）")
        return
    oversize = [x for x in value.split(".") if int(x) > INT_MAX]
    if oversize:
        fail(f"{where}: 版本号数值段超 Int 范围 → {value!r}")


def script_url_problem(url) -> str | None:
    if not isinstance(url, str) or not url.startswith("https://"):
        return f"url 必须为 https → {url!r}"
    try:
        host = url.split("/", 3)[2].lower()
    except IndexError:
        return f"url 形态非法 → {url!r}"
    if host not in SCRIPT_INDEX_HOSTS:
        return f"拉取域不在白名单（{host}）"
    return None


def validate_script_item(item, where: str) -> None:
    if not isinstance(item, dict):
        fail(f"{where}: 条目应为对象 → {item!r}")
        return
    sid = item.get("id", "")
    if not isinstance(sid, str) or not SCRIPT_ID.match(sid):
        fail(f"{where}: id 形态非法（仅小写字母/数字/中划线，1..64 位）→ {sid!r}")
    check_semver(item.get("version"), f"{where}.version")
    check_semver(item.get("minApp"), f"{where}.minApp")
    kind = str(item.get("kind", "")).lower()
    if kind not in SCRIPT_KINDS:
        fail(f"{where}: kind 非法（仅 shell / python）→ {item.get('kind')!r}")
    risk = str(item.get("riskLevel", "")).lower()
    if risk not in RISK_LEVELS:
        fail(f"{where}: riskLevel 非法（仅 low / medium / high）→ {item.get('riskLevel')!r}")
    caps = item.get("capabilities")
    if not isinstance(caps, list) or not caps:
        fail(f"{where}: capabilities 为空（脚本必须显式声明能力面）")
    else:
        unknown = [c for c in caps if c not in KNOWN_CAPABILITIES]
        if unknown:
            fail(f"{where}: 未知能力声明 → {unknown}")
    problem = script_url_problem(item.get("url"))
    if problem:
        fail(f"{where}: {problem}")
    size = item.get("sizeBytes")
    if not isinstance(size, int) or size <= 0:
        fail(f"{where}: sizeBytes 必须为正数 → {size!r}")
    elif size > MAX_ASSET_BYTES:
        fail(f"{where}: sizeBytes 超上限（64MB）→ {size!r}")
    sha = item.get("sha256")
    if not isinstance(sha, str) or not SHA256.match(sha):
        fail(f"{where}: sha256 缺失或非 64 位十六进制 → {sha!r}")
    if not item.get("license"):
        fail(f"{where}: license 缺失")


def check_script_index_fixture(root: Path) -> None:
    path = root / "core/update/src/test/resources/channel/script-index.json"
    data = read_json(path)
    if data is None:
        return
    before = len(errors)
    if data.get("schema") != "abyss-script-index-v1":
        fail(f"{path}: schema 应为 abyss-script-index-v1")
    items = data.get("items", [])
    if not isinstance(items, list) or not items:
        fail(f"{path}: items 应为非空数组")
        return
    seen = set()
    for item in items:
        sid = item.get("id", "unknown") if isinstance(item, dict) else "unknown"
        validate_script_item(item, f"{path}[{sid}]")
        if isinstance(item, dict) and item.get("id") in seen:
            fail(f"{path}: id 重复登记 → {item.get('id')}")
        if isinstance(item, dict):
            seen.add(item.get("id"))
    if len(errors) == before:
        print(f"[policy-contract] 脚本索引夹具：{len(items)} 条目校验通过")


def validate_policy_template(t, where: str) -> None:
    if not isinstance(t, dict):
        fail(f"{where}: 模板应为对象 → {t!r}")
        return
    if t.get("schema") != "abyss-policy-v1":
        fail(f"{where}: schema 应为 abyss-policy-v1 → {t.get('schema')!r}")
    pid = t.get("id", "")
    if not isinstance(pid, str) or not POLICY_ID.match(pid):
        fail(f"{where}: id 形态非法 → {pid!r}")
    check_semver(t.get("version"), f"{where}.version")
    match = t.get("match", {})
    pkgs = match.get("packages", []) if isinstance(match, dict) else []
    if not pkgs:
        fail(f"{where}: match.packages 为空（精确匹配必须有目标包）")
    for pkg in pkgs:
        if not isinstance(pkg, str) or not PACKAGE.match(pkg):
            fail(f"{where}: 包名形态非法（禁通配符，须至少一段点分）→ {pkg!r}")
    if len(pkgs) != len(set(pkgs)):
        fail(f"{where}: match.packages 存在重复")
    perms = t.get("runtimePermissions", {})
    grant = perms.get("grant", []) if isinstance(perms, dict) else []
    revoke = perms.get("revoke", []) if isinstance(perms, dict) else []
    for perm in list(grant) + list(revoke):
        if not isinstance(perm, str) or not PERMISSION.match(perm):
            fail(f"{where}: 权限名形态非法 → {perm!r}")
    overlap = set(grant) & set(revoke)
    if overlap:
        fail(f"{where}: grant 与 revoke 重叠 → {sorted(overlap)}")
    app_ops = t.get("appOps", {})
    ops = app_ops.get("set", []) if isinstance(app_ops, dict) else []
    for spec in ops:
        if not isinstance(spec, dict):
            fail(f"{where}: appOps.set 项应为对象 → {spec!r}")
            continue
        op = spec.get("op", "")
        mode = str(spec.get("mode", ""))
        if not isinstance(op, str) or not APP_OP.match(op):
            fail(f"{where}: appop 名形态非法（大写/下划线）→ {op!r}")
        if mode.lower() not in APP_OP_MODES:
            fail(f"{where}: appop mode 非法（allow/ignore/default）→ {spec.get('mode')!r}")
    for trig in t.get("triggers", []) or []:
        if not isinstance(trig, dict) or trig.get("type") not in TRIGGER_TYPES:
            fail(f"{where}: 触发器类型非法 → {trig!r}")
        elif not str(trig.get("value", "")).strip():
            fail(f"{where}: 触发器 value 为空 → {trig.get('type')!r}")
        elif not isinstance(trig.get("cooldownSec", 60), int) or trig.get("cooldownSec", 60) < 0:
            fail(f"{where}: 触发器 cooldownSec 为负 → {trig.get('cooldownSec')!r}")
    scope = t.get("effectScope", {})
    invalidated = scope.get("invalidatedBy", []) if isinstance(scope, dict) else []
    if not invalidated:
        fail(f"{where}: effectScope.invalidatedBy 不能为空（声称永不失效 = 撒谎）")


def check_policy_fixture(root: Path) -> None:
    path = root / "feature/syspower/src/test/resources/policy/policy-templates.json"
    data = read_json(path)
    if data is None:
        return
    before = len(errors)
    templates = data.get("templates", [])
    if not isinstance(templates, list) or len(templates) < 3:
        fail(f"{path}: 内置模板至少 3 份（社交 / 支付 / 游戏，FR-002）")
        return
    seen = set()
    for t in templates:
        tid = t.get("id", "unknown") if isinstance(t, dict) else "unknown"
        validate_policy_template(t, f"{path}[{tid}]")
        if isinstance(t, dict) and t.get("id") in seen:
            fail(f"{path}: 模板 id 重复 → {t.get('id')}")
        if isinstance(t, dict):
            seen.add(t.get("id"))
    if len(errors) == before:
        print(f"[policy-contract] 策略模板夹具：{len(templates)} 份模板校验通过")



# ── DC-017 abyss-scenario-v1（N-SCN-001，与 Kotlin ScenarioValidation 同构）──


def validate_scenario_profile(t, where: str) -> None:
    if not isinstance(t, dict):
        fail(f"{where}: 档位应为对象 → {t!r}")
        return
    if t.get("schema") != "abyss-scenario-v1":
        fail(f"{where}: schema 应为 abyss-scenario-v1 → {t.get('schema')!r}")
    pid = t.get("id", "")
    if not isinstance(pid, str) or not POLICY_ID.match(pid):
        fail(f"{where}: id 形态非法（仅小写字母/数字/中划线） → {pid!r}")
    check_semver(t.get("version"), f"{where}.version")
    title = t.get("title", "")
    if not isinstance(title, str) or len(title) > 24:
        fail(f"{where}: title 超长（≤24 字符） → {title!r}")
    elif any(c in SCENARIO_SHELL_METACHARS for c in title):
        fail(f"{where}: title 含命令元字符（档位禁携带可执行内容） → {title!r}")
    # display 组
    display = t.get("display", {})
    if not isinstance(display, dict):
        fail(f"{where}: display 应为对象")
    else:
        refresh = display.get("refreshRate", "auto")
        if refresh != "auto" and not (
            isinstance(refresh, str) and refresh.isdigit()
            and SCENARIO_REFRESH_MIN <= int(refresh) <= SCENARIO_REFRESH_MAX
        ):
            fail(f"{where}: refreshRate 非法（auto 或 30-240 整数） → {refresh!r}")
        dpi = display.get("dpi")
        if dpi is not None and (not isinstance(dpi, int) or not SCENARIO_DPI_MIN <= dpi <= SCENARIO_DPI_MAX):
            fail(f"{where}: dpi 超出取值域 120-640 → {dpi!r}")
    # scheduler 组
    scheduler = t.get("scheduler", {})
    if not isinstance(scheduler, dict):
        fail(f"{where}: scheduler 应为对象")
    else:
        cache = scheduler.get("deviceConfigCache", "default")
        if cache != "default" and not (
            isinstance(cache, str) and cache.isdigit()
            and SCENARIO_CACHE_MIN <= int(cache) <= SCENARIO_CACHE_MAX
        ):
            fail(f"{where}: deviceConfigCache 非法（default 或 16-128 整数） → {cache!r}")
    # overlay 组：enabled 允许 True（应用侧显式 ProfileOnly，见 N-SCN-001 FR-003）
    overlay = t.get("overlay", {})
    if not isinstance(overlay, dict) or not isinstance(overlay.get("enabled", False), bool):
        fail(f"{where}: overlay.enabled 应为布尔")
    # triggers：与策略模板同一白名单口径
    for trig in t.get("triggers", []) or []:
        if not isinstance(trig, dict) or trig.get("type") not in TRIGGER_TYPES:
            fail(f"{where}: 触发器类型非法 → {trig!r}")
        elif not str(trig.get("value", "")).strip():
            fail(f"{where}: 触发器 value 为空 → {trig.get('type')!r}")
        elif not isinstance(trig.get("cooldownSec", 60), int) or trig.get("cooldownSec", 60) < 0:
            fail(f"{where}: 触发器 cooldownSec 为负 → {trig.get('cooldownSec')!r}")
    scope = t.get("effectScope", {})
    invalidated = scope.get("invalidatedBy", []) if isinstance(scope, dict) else []
    if not invalidated:
        fail(f"{where}: effectScope.invalidatedBy 不能为空（声称永不失效 = 撒谎）")


def check_scenario_fixture(root: Path) -> None:
    path = root / "feature/syspower/src/test/resources/scenario/scenario-profiles.json"
    data = read_json(path)
    if data is None:
        return
    before = len(errors)
    profiles = data.get("profiles", [])
    if not isinstance(profiles, list) or len(profiles) < 4:
        fail(f"{path}: 档位夹具至少 4 份（三内置 + 自定义全字段示例，FR-001）")
        return
    seen = set()
    for t in profiles:
        tid = t.get("id", "unknown") if isinstance(t, dict) else "unknown"
        validate_scenario_profile(t, f"{path}[{tid}]")
        if isinstance(t, dict) and t.get("id") in seen:
            fail(f"{path}: 档位 id 重复登记 → {t.get('id')}")
        if isinstance(t, dict):
            seen.add(t.get("id"))
    if len(errors) == before:
        print(f"[policy-contract] 场景档位夹具：{len(profiles)} 份档位校验通过")


# ── DC-018 abyss-telemetry-v1（N-VIZ-001，与 Kotlin TelemetryParsers 同构）──


def validate_telemetry_line(line: str, where: str) -> None:
    try:
        sample = json.loads(line)
    except (json.JSONDecodeError, TypeError):
        fail(f"{where}: 坏行（非法 JSON） → {line[:60]!r}")
        return
    if not isinstance(sample, dict):
        fail(f"{where}: 样本应为对象 → {line[:60]!r}")
        return
    if sample.get("schema") != "abyss-telemetry-v1":
        fail(f"{where}: schema 应为 abyss-telemetry-v1 → {sample.get('schema')!r}")
    sampled_at = sample.get("sampledAt")
    if not isinstance(sampled_at, int) or isinstance(sampled_at, bool) or sampled_at <= 0:
        fail(f"{where}: sampledAt 应为正整数 → {sampled_at!r}")
    battery = sample.get("battery")
    if battery is not None:
        if not isinstance(battery, dict):
            fail(f"{where}: battery 应为对象或 null")
        else:
            pct = battery.get("pct")
            if pct is not None and (not isinstance(pct, int) or not 0 <= pct <= 100):
                fail(f"{where}: battery.pct 超出 0-100 → {pct!r}")
    net = sample.get("netByApp", [])
    if not isinstance(net, list):
        fail(f"{where}: netByApp 应为数组")
    else:
        for entry in net:
            if not isinstance(entry, dict):
                fail(f"{where}: netByApp 项应为对象 → {entry!r}")
                continue
            if not isinstance(entry.get("pkg"), str) or not entry.get("pkg"):
                fail(f"{where}: netByApp.pkg 应为非空字符串 → {entry.get('pkg')!r}")
            for key in ("rxBytes", "txBytes"):
                v = entry.get(key)
                if not isinstance(v, int) or isinstance(v, bool) or v < 0:
                    fail(f"{where}: netByApp.{key} 应为非负整数 → {v!r}")


def check_telemetry_fixture(root: Path) -> None:
    path = root / "feature/battery/src/test/resources/telemetry/telemetry-samples.jsonl"
    if not path.exists():
        fail(f"{path}: 夹具文件缺失")
        return
    before = len(errors)
    lines = [l.strip() for l in path.read_text(encoding="utf-8").splitlines() if l.strip()]
    # 夹具纪律：恰 1 条非 JSON 坏行（坏行跳过口径的镜像断言，Kotlin 侧 badLines 断言同源）
    bad = [l for l in lines if not (l.startswith("{") and l.endswith("}"))]
    if len(bad) != 1:
        fail(f"{path}: 夹具应恰含 1 条非 JSON 坏行（实测 {len(bad)}）")
    good = 0
    for i, line in enumerate(lines, 1):
        if line in bad:
            continue
        before_line = len(errors)
        validate_telemetry_line(line, f"{path}:{i}")
        if len(errors) == before_line:
            good += 1
    if len(errors) == before:
        print(f"[policy-contract] 遥测样本夹具：{good} 条好行 + 1 条坏行（跳过口径）校验通过")


# ── 遥测零网络静态断言（N-VIZ-001 AC-002）─────────────────────────────

ZERO_NET_FORBIDDEN_IMPORTS = (
    "okhttp3.",
    "java.net.URL",
    "java.net.HttpURLConnection",
    "java.net.URI",
    "HttpClient",
    "com.abyss.tools.core.update",
)


def check_telemetry_zero_network(root: Path) -> None:
    """feature:battery 源集 import 层零网络引用（AC-002 结构性保证的 CI 化）。

    只扫 import / package 行与构建脚本依赖：注释里出现「okhttp」等说明词
    不误伤（与 ui_text_budget 的词法口径同理，门禁不猜语义）。"""
    before = len(errors)
    src_root = root / "feature/battery/src/main/kotlin"
    for kt in sorted(src_root.rglob("*.kt")):
        rel = kt.relative_to(root)
        for lineno, line in enumerate(kt.read_text(encoding="utf-8").splitlines(), 1):
            stripped = line.strip()
            if not (stripped.startswith("import ") or stripped.startswith("package ")):
                continue
            for token in ZERO_NET_FORBIDDEN_IMPORTS:
                if token in stripped:
                    fail(f"{rel}:{lineno}: 遥测零网络红线 → 引用 {token}（N-VIZ-001 AC-002）")
    gradle = root / "feature/battery/build.gradle.kts"
    if gradle.exists():
        text = gradle.read_text(encoding="utf-8")
        for token in ("okhttp", "core:update", "core:plugin"):
            if token in text:
                fail(f"{gradle.relative_to(root)}: 遥测模块依赖红线 → {token}")
    if len(errors) == before:
        print("[policy-contract] 遥测零网络静态断言：feature:battery 零网络引用")


# ── 自测（坏输入必须被拒，行号 / 关键信息必须可读）──────────────────────


def self_test() -> int:
    import tempfile

    failed = 0

    def check(desc: str, ok: bool, detail: str = "") -> None:
        nonlocal failed
        if ok:
            print(f"[self-test] ✓ {desc}")
        else:
            failed += 1
            print(f"[self-test] ✗ {desc} {detail}", file=sys.stderr)

    with tempfile.TemporaryDirectory() as td:
        # 坏脚本索引条目逐一被拒
        bad_script_items = {
            "前导零 version": {"version": "01.2.3"},
            "非 https url": {"url": "http://raw.githubusercontent.com/x"},
            "白名单外域": {"url": "https://evil.example.com/a.zip"},
            "坏 sha256": {"sha256": "deadbeef"},
            "空 capabilities": {"capabilities": []},
            "未知能力": {"capabilities": ["ROOT"]},
            "体积为零": {"sizeBytes": 0},
            "体积超限": {"sizeBytes": 128 * 1024 * 1024},
            "非法 kind": {"kind": "lua"},
            "非法 riskLevel": {"riskLevel": "extreme"},
            "缺 license": {"license": ""},
        }
        base_item = {
            "id": "clean-cache-lite",
            "version": "1.0.0",
            "minApp": "0.11.39",
            "kind": "shell",
            "riskLevel": "low",
            "capabilities": ["SHIZUKU_SHELL"],
            "url": "https://raw.githubusercontent.com/abyss-tool/Abyss-Tools-Release/main/scripts/assets/a.zip",
            "sizeBytes": 4096,
            "sha256": "a" * 64,
            "license": "UGRL-1.0",
        }
        for name, patch in bad_script_items.items():
            item = {**base_item, **patch}
            errors.clear()
            validate_script_item(item, "self-test")
            check(f"脚本条目坏输入被拒：{name}", bool(errors), f"→ {errors!r}")
        errors.clear()
        validate_script_item(base_item, "self-test")
        check("脚本条目合法输入不误报", not errors, f"→ {errors!r}")

        # 坏策略模板逐一被拒
        base_policy = {
            "schema": "abyss-policy-v1",
            "id": "payment-minimal",
            "version": "1.0.0",
            "title": "x",
            "match": {"packages": ["com.example.wallet"]},
            "runtimePermissions": {"grant": [], "revoke": ["android.permission.CAMERA"]},
            "appOps": {"set": [{"op": "CAMERA", "mode": "ignore"}]},
            "triggers": [],
            "effectScope": {"invalidatedBy": ["REBOOT"], "needsGuard": False},
        }
        bad_policies = {
            "坏 schema": {"schema": "abyss-policy-v2"},
            "通配符包名": {"match": {"packages": ["com.*"]}},
            "无点分包名": {"match": {"packages": ["single"]}},
            "空包列表": {"match": {"packages": []}},
            "坏权限名": {"runtimePermissions": {"grant": ["BAD PERM"], "revoke": []}},
            "grant revoke 重叠": {"runtimePermissions": {"grant": ["a.b.C"], "revoke": ["a.b.C"]}},
            "坏 appop 名": {"appOps": {"set": [{"op": "camera", "mode": "allow"}]}},
            "坏 appop mode": {"appOps": {"set": [{"op": "CAMERA", "mode": "toggle"}]}},
            "坏触发器": {"triggers": [{"type": "SHAKE", "value": "x", "cooldownSec": 1}]},
            "空 invalidatedBy": {"effectScope": {"invalidatedBy": [], "needsGuard": False}},
        }
        for name, patch in bad_policies.items():
            t = {**base_policy, **patch}
            if "runtimePermissions" in patch or "appOps" in patch or "match" in patch:
                t.update(patch)
            errors.clear()
            validate_policy_template(t, "self-test")
            check(f"策略模板坏输入被拒：{name}", bool(errors), f"→ {errors!r}")
        errors.clear()
        validate_policy_template(base_policy, "self-test")
        check("策略模板合法输入不误报", not errors, f"→ {errors!r}")
        errors.clear()

        # 坏场景档位逐一被拒（DC-017）
        base_scenario = {
            "schema": "abyss-scenario-v1",
            "id": "balanced",
            "version": "1.0.0",
            "title": "平衡",
            "display": {"refreshRate": "120", "dpi": None},
            "scheduler": {"deviceConfigCache": "default"},
            "overlay": {"enabled": False},
            "triggers": [],
            "effectScope": {"invalidatedBy": ["REBOOT"], "needsGuard": False},
        }
        bad_scenarios = {
            "坏 schema": {"schema": "abyss-scenario-v2"},
            "坏 id": {"id": "../x"},
            "坏 SemVer": {"version": "1.0"},
            "超域 refreshRate": {"display": {"refreshRate": "300", "dpi": None}},
            "非数字 refreshRate": {"display": {"refreshRate": "fast", "dpi": None}},
            "超域 dpi": {"display": {"refreshRate": "auto", "dpi": 700}},
            "超域 cache": {"scheduler": {"deviceConfigCache": "8"}},
            "元字符 title": {"title": "bad;title"},
            "超长 title": {"title": "x" * 25},
            "坏触发器": {"triggers": [{"type": "SHAKE", "value": "x", "cooldownSec": 1}]},
            "空 invalidatedBy": {"effectScope": {"invalidatedBy": [], "needsGuard": False}},
        }
        for name, patch in bad_scenarios.items():
            t = {**base_scenario, **patch}
            errors.clear()
            validate_scenario_profile(t, "self-test")
            check(f"场景档位坏输入被拒：{name}", bool(errors), f"→ {errors!r}")
        errors.clear()
        validate_scenario_profile(base_scenario, "self-test")
        check("场景档位合法输入不误报", not errors, f"→ {errors!r}")
        errors.clear()

        # 坏遥测行逐一被拒（DC-018）
        good_line = json.dumps({
            "schema": "abyss-telemetry-v1", "sampledAt": 1796421600000,
            "battery": {"pct": 88, "charging": False, "tempDeciC": 310},
            "memory": {"availMb": 2048, "totalMb": 8192},
            "storage": None, "netByApp": [], "foregroundCategory": None,
        })
        validate_telemetry_line(good_line, "self-test")
        check("遥测好行不误报", not errors, f"→ {errors!r}")
        for name, line in {
            "坏 JSON": "{broken",
            "坏 schema": json.dumps({"schema": "abyss-telemetry-v2", "sampledAt": 1}),
            "坏 sampledAt": json.dumps({"schema": "abyss-telemetry-v1", "sampledAt": 0}),
            "pct 超界": json.dumps({"schema": "abyss-telemetry-v1", "sampledAt": 1, "battery": {"pct": 150}}),
            "坏 netByApp": json.dumps({"schema": "abyss-telemetry-v1", "sampledAt": 1, "netByApp": {"x": 1}}),
        }.items():
            errors.clear()
            validate_telemetry_line(line, "self-test")
            check(f"遥测坏行被拒：{name}", bool(errors), f"→ {errors!r}")
        errors.clear()
    errors.clear()

    if failed:
        print(f"[self-test] ✗ {failed} 例不符 —— policy_contract_test 回归失败", file=sys.stderr)
        return 1
    print("[self-test] ✓ policy_contract_test 坏输入夹具全部符合预期")
    return 0


def main() -> int:
    parser = argparse.ArgumentParser(description="新契约夹具校验 + 坏输入自测（N-SCR-001 / N-POL-001 / N-SCN-001 / N-VIZ-001）")
    parser.add_argument("--root", type=Path, default=REPO_ROOT_DEFAULT)
    parser.add_argument("--self-test", action="store_true")
    args = parser.parse_args()

    if args.self_test:
        return self_test()

    check_script_index_fixture(args.root)
    check_policy_fixture(args.root)
    check_scenario_fixture(args.root)
    check_telemetry_fixture(args.root)
    check_telemetry_zero_network(args.root)
    if errors:
        print(f"\n[policy-contract] ✗ {len(errors)} 处校验失败：", file=sys.stderr)
        for e in errors:
            print(f"  - {e}", file=sys.stderr)
        return 1
    print("[policy-contract] ✓ 脚本索引 / 策略模板 / 场景档位 / 遥测样本夹具全部通过（DC-015/016/017/018 镜像 + 零网络断言）")
    return 0


if __name__ == "__main__":
    sys.exit(main())
