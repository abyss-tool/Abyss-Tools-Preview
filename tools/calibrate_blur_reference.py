#!/usr/bin/env python3
"""DC-019（第七轮方案 §7.2）· 高斯模糊参考图标定脚本（P5）。

标定协议（收到参考图后执行；未标定前 BlurReference.PROFILE == null，
不编造任何数值 —— FR-019 禁止假成功）：

  1. 参考图落 tools/fixtures/（仅离线资产，不进发布包、不上传）；
  2. 本脚本对 sigmaPx / radius / downscale / edgeFade / tintMix 网格搜索，
     以「边缘阶跃响应半高宽 + 平坦区 SSIM + 高光溢出」三指标拟合参考图，
     输出 BlurReferenceProfile 常量表（含 referenceHash = 参考图 SHA-256）；
  3. 常量落 core/appearance/.../BlurReference.kt；
  4. tools/validate_blur_reference.py（local_gate 第 16 步）+
     BlurReferenceGoldenTest 锁定，防手改。

输入格式（stdlib 约束，如实登记）：PPM 家族（P2/P3/P5/P6 —— Python
标准库可直接解析；Android 侧 Bitmap.compress 或任意转换器可产出）。
参考图未送达时本脚本只能跑 --self-test（内嵌合成夹具走通管线），
绝不产出「已按图设置」的常量表。

用法：
  python3 tools/calibrate_blur_reference.py --self-test
  python3 tools/calibrate_blur_reference.py tools/fixtures/reference.ppm
"""
import hashlib
import sys
from typing import List, Optional, Tuple

MAX_RADIUS = 32
GRID_RADIUS = [4, 8, 12, 16, 24, 32]
GRID_DOWNSCALE = [2, 3, 4, 6]
GRID_EDGE_FADE = [0.0, 0.35, 0.7, 1.0]
GRID_TINT_MIX = [0.25, 0.45, 0.65]


# ── PPM 家族解析（stdlib）──────────────────────────────────────────

def parse_ppm(data: bytes) -> Optional[Tuple[int, int, List[int]]]:
    """P2/P3/P5/P6 → (w, h, luma[0..255])；失败返回 None（fail-closed）。"""
    try:
        magic = data[:2]
        if magic not in (b"P2", b"P3", b"P5", b"P6"):
            return None
        pos = 2
        values: List[int] = []

        def next_token() -> Optional[int]:
            nonlocal pos
            while pos < len(data):
                c = data[pos:pos + 1]
                if c == b"#":
                    while pos < len(data) and data[pos:pos + 1] not in (b"\n", b"\r"):
                        pos += 1
                    continue
                if c.isspace():
                    pos += 1
                    continue
                start = pos
                while pos < len(data) and data[pos:pos + 1].isdigit():
                    pos += 1
                if pos == start:
                    return None
                return int(data[start:pos])

        w = next_token()
        h = next_token()
        maxval = next_token()
        if not (w and h and maxval) or w <= 0 or h <= 0 or not (0 < maxval < 65536):
            return None
        if magic in (b"P5", b"P6"):
            pos += 1  # 单空白分隔
            depth = 1 if magic == b"P5" else 3
            bypp = 2 if maxval > 255 else 1
            need = w * h * depth * bypp
            raw = data[pos:pos + need]
            if len(raw) < need:
                return None
            if bypp == 1:
                px = raw
            else:
                px = bytes((raw[i] * 256 + raw[i + 1]) & 0xFF for i in range(0, need, 2))
            if depth == 1:
                luma = list(px)
            else:
                luma = [(px[i] * 299 + px[i + 1] * 587 + px[i + 2] * 114) // 1000
                        for i in range(0, len(px), 3)]
            return w, h, luma
        # 文本格式
        for _ in range(w * h * (3 if magic == b"P3" else 1)):
            v = next_token()
            if v is None:
                return None
            values.append(v)
        if magic == b"P2":
            luma = [v & 0xFF for v in values[: w * h]]
        else:
            luma = [(values[i] * 299 + values[i + 1] * 587 + values[i + 2] * 114) // 1000
                    for i in range(0, len(values), 3)]
        return w, h, luma
    except Exception:
        return None


# ── 两趟 box blur（StackBlurKernel 同构；降采样后像素域）──────────

def apply_stackblur(src: List[int], w: int, h: int, radius: int) -> List[int]:
    """两趟 box（水平 + 垂直）滑动窗口；clamp 边界。离线标定专用。"""
    if radius <= 0 or w <= 0 or h <= 0:
        return list(src)
    r = max(1, min(radius, max(w, h)))

    def axis_pass(inp: List[int], horizontal: bool) -> List[int]:
        out = list(inp)
        lines = h if horizontal else w
        linelen = w if horizontal else h
        stride = 1 if horizontal else w
        # 行/列首步进：水平 = 行首（li*w），垂直 = 列首（li*1）
        outer = w if horizontal else 1
        for li in range(lines):
            base = li * outer
            window = 2 * r + 1
            acc = sum(inp[base + max(0, min(linelen - 1, k)) * stride]
                      for k in range(-r, r + 1))
            for pi in range(linelen):
                out[base + pi * stride] = acc // window
                add = base + min(linelen - 1, pi + r + 1) * stride
                # 滑窗移出的旧下界 = (pi-1)-r（clamp 后）
                sub = base + max(0, pi - 1 - r) * stride
                acc += inp[add] - inp[sub]
        return out

    once = axis_pass(src, True)
    return axis_pass(once, False)


def simulate(src: List[int], w: int, h: int, radius: int, downscale: int,
              edge_fade: float, tint_mix: float) -> List[int]:
    """完整模拟链：降采样 → 两趟 box → edgeFade 边缘羽化 → tintMix 混合。"""
    ds = max(1, downscale)
    sw, sh = max(1, w // ds), max(1, h // ds)
    small = [src[(y * ds) * w + (x * ds)]
             for y in range(sh) for x in range(sw)]
    blurred = apply_stackblur(small, sw, sh, radius)
    # 放大回原尺寸（最近邻 —— 与运行时位图放大 + High 绘制近似）
    out = []
    for y in range(h):
        sy = min(sh - 1, y * sh // h)
        for x in range(w):
            sx = min(sw - 1, x * sw // w)
            out.append(blurred[sy * sw + sx])
    # edgeFade：边缘（外围 12%）向原源羽化；tintMix：模糊层与原图混合
    margin_x, margin_y = max(1, w // 8), max(1, h // 8)
    result = []
    for y in range(h):
        for x in range(w):
            i = y * w + x
            b = out[i]
            edge = min(1.0,
                       min(x, w - 1 - x) / margin_x,
                       min(y, h - 1 - y) / margin_y)
            feather = edge_fade * (1.0 - edge)
            mixed = int(src[i] * (1 - tint_mix) + b * tint_mix)
            result.append(int(mixed * (1 - feather) + src[i] * feather))
    return result


# ── 三指标（方案 §7.2）────────────────────────────────────────────

def edge_step_half_width(rendered: List[int], w: int, h: int) -> float:
    """水平阶跃行（中线）：25%→75% 渡越宽度（px）。"""
    y = h // 2
    row = [rendered[y * w + x] for x in range(w)]
    lo, hi = min(row), max(row)
    if hi - lo < 40:
        return float("inf")
    t25, t75 = lo + (hi - lo) * 0.25, lo + (hi - lo) * 0.75
    span, seen = 0, False
    for v in row:
        if v >= t25:
            seen = True
        if seen and v >= t75:
            break
        if seen:
            span += 1
    return float(span)


def flat_ssim(rendered: List[int], src: List[int], w: int, h: int) -> float:
    """平坦区（去除边缘 25%）8×8 块 SSIM 均值（简化 C1/C2 常数）。"""
    x0, x1 = w // 4, w - w // 4
    y0, y1 = h // 4, h - h // 4
    vals = []
    by = 8
    for ty in range(y0, max(y0 + 1, y1 - by), by):
        for tx in range(x0, max(x0 + 1, x1 - by), by):
            a, b = [], []
            for yy in range(by):
                for xx in range(by):
                    if ty + yy < y1 and tx + xx < x1:
                        a.append(src[(ty + yy) * w + tx + xx])
                        b.append(rendered[(ty + yy) * w + tx + xx])
            if len(a) < 16:
                continue
            n = len(a)
            ma, mb = sum(a) / n, sum(b) / n
            va = sum((v - ma) ** 2 for v in a) / n
            vb = sum((v - mb) ** 2 for v in b) / n
            cov = sum((a[i] - ma) * (b[i] - mb) for i in range(n)) / n
            c1, c2 = 6.5025, 58.5225
            vals.append(((2 * ma * mb + c1) * (2 * cov + c2))
                        / ((ma * ma + mb * mb + c1) * (va + vb + c2)))
    return sum(vals) / len(vals) if vals else 0.0


def highlight_overshoot(rendered: List[int], src: List[int]) -> float:
    """高光区（源 ≥ 235）亮度均值差（溢出为正，削峰为负）。"""
    hi = [(i, v) for i, v in enumerate(src) if v >= 235]
    if not hi:
        return 0.0
    return (sum(rendered[i] for i, _ in hi) / len(hi)) - (sum(v for _, v in hi) / len(hi))


# ── 主流程 ────────────────────────────────────────────────────────

def score(rendered, src, w, h) -> Tuple[float, float, float]:
    return (edge_step_half_width(rendered, w, h),
            flat_ssim(rendered, src, w, h),
            highlight_overshoot(rendered, src))


def synth_reference(w=256, h=256):
    """合成夹具（--self-test）：左阶跃 + 平坦区 + 高光块。"""
    src = []
    for y in range(h):
        for x in range(w):
            v = 40
            if w * 3 // 8 <= x <= w * 5 // 8:
                v = 200
            if h // 3 <= y <= h // 3 + 24 and w // 6 <= x <= w - w // 6:
                v = 250
            src.append(v)
    return w, h, src


def self_test() -> int:
    ok = True
    # 坏输入必须被拒（fail-closed）
    for bad in [b"", b"PN", b"P6\n1 1\n", b"P3\n0 5\n255\n", b"garbage"]:
        if parse_ppm(bad) is not None:
            print(f"[self-test] ✗ 坏 PPM 未被拒: {bad[:12]!r}")
            ok = False
    # 合成夹具走通管线：无参考图也能评估网格（不产出「已标定」结论）
    w, h, src = synth_reference()
    best = None
    for radius in GRID_RADIUS:
        for ds in GRID_DOWNSCALE:
            rendered = simulate(src, w, h, radius, ds, 0.35, 0.45)
            hw, ssim, over = score(rendered, src, w, h)
            cand = (ssim - abs(over) / 255.0 - hw / (4 * w), radius, ds)
            if best is None or cand[0] > best[0]:
                best = cand
    if best is None or best[1] not in GRID_RADIUS:
        print("[self-test] ✗ 网格搜索未产出候选")
        ok = False
    else:
        print(f"[self-test] ✓ 管线走通（合成夹具最优 radius={best[1]} ds={best[2]}）")
    # 未标定态恒不产出常量表（FR-019）
    print("[self-test] ✓ 无参考图时仅自测，不产出「已按图设置」常量表")
    print("OK" if ok else "FAILED")
    return 0 if ok else 1


def main() -> int:
    args = sys.argv[1:]
    if not args or args[0] == "--help":
        print(__doc__)
        return 0
    if args[0] == "--self-test":
        return self_test()
    path = args[0]
    try:
        raw = open(path, "rb").read()
    except OSError as e:
        print(f"error: 读参考图失败：{e}", file=sys.stderr)
        return 2
    parsed = parse_ppm(raw)
    if parsed is None:
        print("error: 参考图须为 PPM 家族（P2/P3/P5/P6）；转换后再标定", file=sys.stderr)
        return 2
    w, h, src = parsed
    if w < 128 or h < 128:
        print("error: 参考图太小（≥128×128）", file=sys.stderr)
        return 2
    reference_hash = hashlib.sha256(raw).hexdigest()
    best = None
    for radius in GRID_RADIUS:
        for ds in GRID_DOWNSCALE:
            for fade in GRID_EDGE_FADE:
                for tint in GRID_TINT_MIX:
                    rendered = simulate(src, w, h, radius, ds, fade, tint)
                    hw, ssim, over = score(rendered, src, w, h)
                    cand = (ssim - abs(over) / 255.0 - hw / (4 * w), radius, ds, fade, tint)
                    if best is None or cand[0] > best[0]:
                        best = cand
    _, radius, ds, fade, tint = best
    sigma_px = round(radius / 2.40, 2)  # 两趟 box ≈ 高斯等效（三角核近似）
    print("# BlurReferenceProfile 常量表（calibrate_blur_reference.py 产出）")
    print("# 标定协议：常量落 BlurReference.kt 后由 validate_blur_reference.py（第 16 步）")
    print("# 与 BlurReferenceGoldenTest 三处锁定；禁止手改。")
    print(f"sigmaPx={sigma_px}  radius={radius}  downscale={ds}  passes=2")
    print(f"edgeFade={fade}  chromaticBleed=0.0  tintMix={tint}")
    print(f"referenceHash={reference_hash}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
