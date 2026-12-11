#!/usr/bin/env bash
#
# N-ENG-001 · 本地可复现门禁（M1，P1）
#
# 目标：一条命令在本地跑出与 GitHub Actions CI 相同的门禁结果，
#      杜绝「CI 绿本地红 / 本地绿 CI 红」（FR-003）。CI 的 manifests
#      任务直接调用本脚本 --jvm 模式 —— 两侧共用同一入口，永不漂移；
#      合并判决仍以 GitHub Actions 为唯一事实源（AGENTS.md 纪律）。
#
# 用法：
#   bash tools/local_gate.sh            # 全量：Gradle 双变体构建 + 单测 + 全部 Python 门禁
#   bash tools/local_gate.sh --jvm      # 轻量：仅 Python 门禁（无需 JDK / Android SDK）
#   bash tools/local_gate.sh --gradle   # 仅 Gradle（assembleDebug/Release + test）
#
# Python 门禁共 18 步（与 ci.yml manifests 注释逐条对齐；D-3 修正：
# 文件头此前的 [1/9]…[9/9] 为历史残留 —— 实际步骤数以 echo 标签为准；
# N-UPD-004 起新增 [15/18] 差分链契约门禁；DC-019 第七轮起新增
# [16/18] 参考图标定常量门禁；N-ANIM-002 起新增 [17/18] 换页动效门禁）：
#   [1/18] validate_manifests.py  通道夹具 schema + 版本单一事实源
#   [2/18] validate_appinfo.py    AppInfo ↔ gradle ↔ README（CORE-002 FR-005）
#   [3/18] spec_lint.py           N-ENG-008 规格登记完整性
#   [4/18] ui_text_budget.py      UI-001 文案预算
#   [5/18] validate_release_notes.py --markdown   N-ENG-010 逐文件
#   [6/18] 语言门禁               lang_budget / Shell 模板 / Lua 策略包（N-LANG-001/003/004）
#   [7/18] 门禁自测基线           循环所有实现 --self-test 的门禁脚本（坏输入必须被拒）
#   [8/18] landmark_check.py      N-ENG-011 地标完整性（合并静默回退守卫）
#   [9/18] verified_action_guard.py  SHL-009 + N-ACC-001：verify/rollback
#                                   完整性 / 静默吞错 / Composable 直调 Shizuku /
#                                   无障碍滥用红线（dispatchGesture 等）
#   [10/18] ui_token_lint.py     M3E 改版 §10：业务页硬编码 token 门禁
#                                   （DC-020 起分页路径 /ui/paging/** 加扫
#                                   T3c/T3d：ValueAnimator.ofFloat 字面量 /
#                                   setDuration 硬编码时长；例外须带过期版本，
#                                   过期行报错）
#   [11/18] ui_state_matrix.py   M3E 改版 §10：四态控件四通道完备性门禁
#   [12/18] ui_contrast_lint.py  ARC-013 §7.2：已适配功能域 Text 显式取色门禁
#   [13/18] dcl_guard.py         N-DCL-001：DexClassLoader/PathClassLoader
#                                   构造点五类坏写法红线（归口/校验/内部存储）
#   [14/18] policy_contract_test.py  N-SCR-001/N-POL-001/N-SCN-001/
#                                   N-VIZ-001 新契约夹具校验（DC-015/DC-016/
#                                   DC-017/DC-018 镜像 + 坏输入自测 + 遥测
#                                   零网络静态断言 N-VIZ-001 AC-002）
#   [15/18] validate_patch_channel.py  N-UPD-004 差分链契约门禁（DC-010 镜像：
#                                   摘要 64hex / chunk 成对 / 链无环 / 聚合窗口≤8 /
#                                   体积比≤0.25 + 坏输入自测）
#   [16/18] validate_blur_reference.py  DC-019 参考图标定常量门禁（未标定态
#                                   诚实 null / 已标定八字段 + 64hex hash 与夹具
#                                   一致 / 坏输入自测）
#   [17/18] motion_transition_lint.py  N-ANIM-002 换页动效链路门禁
#                                   （M1 零飞行 sharedBounds / M2 零晃动
#                                   缩放纵向视差倾斜 / M3 转场底色恒定 /
#                                   M4 参数二次断言 / M5 flag 解耦；
#                                   P0 存量 TODO 模式 → P4 转 --strict
#                                   硬失败，--self-test 自入 [7] 基线）
#   [18/18] preview_gate.py        N-FPV-008 预览模块门禁：离线边界 /
#                                   纯 JVM 边界 / 渲染器注册表 / UI 文案
#                                   （--self-test 自入 [7] 基线）
#
# 环境要求（FR-002：版本钉死，与 AGENTS.md 工具链整组对齐，勿单独升降）：
#   - JDK 17（temurin 推荐）
#   - Android SDK：compileSdk 37 平台包（build-tools 版本由 AGP 9.1.1 自取）
#   - Gradle 无需安装：仓库 wrapper（9.3.1）自动拉取发行版
#   - Python 3.10+（stdlib 即可，无第三方依赖）
#
# 签名材料（可选，FR-004）：ABYSS_KEYSTORE_FILE / ABYSS_KEYSTORE_PASSWORD /
#   ABYSS_KEY_ALIAS / ABYSS_KEY_PASSWORD 环境变量，或 local.properties 同名项。
#   缺失时 assembleRelease 自动降级为未签名产物（app/build.gradle.kts 既有
#   语义，与 CI fork PR 同款）—— 编译门禁照常执行，发布门禁由 release.yml
#   的发布者指纹校验兜底。
#
# 退出码：0 = 全部门禁通过；非 0 = 存在失败（fail-closed，不静默降级）。

set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

MODE="${1:-full}"
case "$MODE" in
  full)     RUN_GRADLE=1; RUN_PYTHON=1 ;;
  --jvm)    RUN_GRADLE=0; RUN_PYTHON=1 ;;
  --gradle) RUN_GRADLE=1; RUN_PYTHON=0 ;;
  *)
    echo "用法: bash tools/local_gate.sh [full | --jvm | --gradle]" >&2
    echo "  full      Gradle 双变体构建 + 单测 + 全部 Python 门禁（默认）" >&2
    echo "  --jvm     仅 Python 门禁（无需 JDK / Android SDK）" >&2
    echo "  --gradle  仅 Gradle 构建与单测" >&2
    exit 2
    ;;
esac

echo "── N-ENG-001 本地门禁 · 模式: $MODE ─────────────────────────────"

# ── Gradle 部分（与 ci.yml build 任务同一组任务）──────────────────────
run_gradle() {
  # FR-004：签名材料缺失 → 显著提示后照常执行（未签名降级语义在 Gradle 侧）
  if [ -z "${ABYSS_KEYSTORE_FILE:-}" ] || [ ! -f "${ABYSS_KEYSTORE_FILE:-}" ]; then
    echo "⚠ 未检测到 release 签名材料（ABYSS_KEYSTORE_FILE）—— assembleRelease 将产出未签名 APK"
    echo "  （与 CI fork PR 同语义；发布门禁由 release.yml 指纹校验兜底）"
  fi
  ./gradlew assembleDebug assembleRelease --stacktrace
  ./gradlew test --stacktrace
  echo "✓ Gradle 门禁通过：assembleDebug + assembleRelease + test"
}

# ── Python 门禁部分（与 ci.yml manifests 任务同一组脚本）──────────────
run_python_gates() {
  echo "── [1/18] 通道清单 / 夹具 / 版本单一事实源（validate_manifests.py）"
  python3 tools/validate_manifests.py

  echo "── [2/18] AppInfo 单一事实源一致性（CORE-002 FR-005：AppInfo ↔ gradle ↔ README）"
  python3 tools/validate_appinfo.py

  echo "── [3/18] Spec-Lint（N-ENG-008）"
  python3 tools/spec_lint.py

  echo "── [4/18] UI 文案预算（UI-001）"
  python3 tools/ui_text_budget.py

  echo "── [5/18] 发布说明质量门禁（N-ENG-010，逐文件）"
  shopt -s nullglob
  local_files=(docs/release-notes/v*.md)
  shopt -u nullglob
  if [ "${#local_files[@]}" -eq 0 ]; then
    echo "主仓没有任何 docs/release-notes/v*.md —— N-ENG-010 要求每版本附说明" >&2
    exit 1
  fi
  for f in "${local_files[@]}"; do
    echo "校验 $f"
    python3 tools/validate_release_notes.py --markdown "$f"
  done
  # C-01 跨版本归属断言：同一 PR 只归属首次发布版本的说明 —— 旧聚合窗口
  # 固定取最近 50 条提交，同一批 PR 重复出现在连续多版说明里（v0.11.51
  # 列了 #158–#167 旧 PR）。gen_release_note 已修窗口边界，此处守回归。
  python3 tools/validate_release_notes.py --cross-version docs/release-notes
  echo "✓ ${#local_files[@]} 份发布说明全部通过质量门禁（含跨版本归属断言）"

  # ── [6] 语言门禁（N-LANG-001 §3.3 / N-LANG-003 / N-LANG-004）─────
  # 三条门禁都先跑 --self-test：空跑通过（当前尚无 .sh/.lua 资产）无法区分
  # 「规则通过」与「规则失灵」，自检是这条门禁唯一诚实的证据。
  echo "── [6/18] 语言门禁（lang_budget + Shell 模板 + Lua 策略包）"
  python3 tools/lang_budget.py --self-test
  python3 tools/lang_budget.py
  python3 tools/validate_shell_templates.py --self-test
  python3 tools/validate_shell_templates.py
  python3 tools/validate_lua.py --self-test
  python3 tools/validate_lua.py

  # ── [7] 门禁自测基线（Gate Self-Test Baseline）────────────────────
  # 目标：把「人工一轮轮深挖才发现门禁脚本本身有缺陷」变成 CI 自动发现。
  # 做法：循环运行所有支持 --self-test 的门禁脚本，坏输入夹具必须被拒、
  #       行号必须准确 —— 规则修好与规则失灵由此可区分。
  # 自动发现而非硬编码清单：脚本只要真正实现了 --self-test（代码中以
  # 引号形式出现该参数）就会被纳入，新脚本自带自测即自动上基线。
  echo "── [7/18] 门禁自测基线（循环所有 --self-test）"
  shopt -s nullglob
  local_self_test_scripts=(tools/*.py)
  shopt -u nullglob
  local_self_test_ran=0
  for py in "${local_self_test_scripts[@]}"; do
    if grep -qE "['\"]--self-test['\"]" "$py"; then
      echo "  → $py --self-test"
      python3 "$py" --self-test
      local_self_test_ran=$((local_self_test_ran + 1))
    fi
  done
  if [ "$local_self_test_ran" -eq 0 ]; then
    echo "没有任何门禁脚本实现 --self-test —— 自测基线为空，fail-closed 拒绝通过" >&2
    exit 1
  fi
  echo "✓ $local_self_test_ran 个门禁脚本自测通过"

  # ── [8] 地标完整性（N-ENG-011）────────────────────────────────
  # 合并静默回退守卫：已合入的功能入口必须仍在代码里。PR #102 曾被并行分支
  # 在合并时整体盖回旧版本 —— 两侧 CI 全绿，功能静默消失，直到人工读代码
  # 才发现。有意删除功能时须在同一个 PR 修改 tools/landmarks.txt。
  echo "── [8/18] 地标完整性（N-ENG-011 合并静默回退守卫）"
  python3 tools/landmark_check.py

  # ── [9] 生效态断言静态门禁（SHL-009 + N-ACC-001 V4）──────────────
  # 《Abyss-Tools 功能实现调研与重写方案》附录 A 的落地门禁：
  #   V1 VerifiedAction 构造必须带 verify / rollback，禁止 verify = { true }
  #      假动作（A.5.5 退出判据：local_gate --jvm 拦得住假 action）；
  #   V2 禁止空 catch / 空 onFailure（根因六：静默吞错 = 功能不存在）；
  #   V3 禁止 Composable 内直调 Shizuku（AGENTS.md 模块纪律 5）；
  #   V4 无障碍滥用红线：dispatchGesture / performAction / 冒称
  #      isAccessibilityTool=true 一律 CI 失败（N-ACC-001 FR-005）。
  echo "── [9/18] 生效态断言静态门禁（SHL-009 / N-ACC-001 verified_action_guard.py）"
  python3 tools/verified_action_guard.py

  # ── [10] 业务页硬编码 token 门禁（M3E 改版 §10）────────────────
  #   颜色 / 形状 / 动效一律走主题 token（colorScheme / shapes /
  #   motionScheme）；存量例外显式登记在 tools/ui_token_whitelist.txt
  #   （fail-closed：缺关联编号即红；对已收敛文件的过期行同样报错）。
  echo "── [10/18] UI token 门禁（M3E 改版 ui_token_lint.py）"
  python3 tools/ui_token_lint.py

  # ── [11] 四态控件四通道完备性门禁（M3E 改版 §10 / D-2）─────────
  #   EffectBadge 四态必须同时具备 颜色 role / 图标 / 形状 / 文案 四通道，
  #   缺一即红 —— 防止后人把状态退化回「一个绿点」（色彩不得单独表意）。
  echo "── [11/18] 四态四通道矩阵门禁（M3E 改版 ui_state_matrix.py）"
  python3 tools/ui_state_matrix.py

  # ── [12] 文本显式取色门禁（ARC-013 §7.2 / N-UI-001 D-03）──────
  #   承载信息的 Text 必须显式 color =（深色 / Mono 档下 LocalContentColor
  #   缺省纯黑 —— 未取色 Text 黑底黑字近乎不可见的回归防线）；Button 族 /
  #   AlertDialog / M3 FilterChip 等组件托管容器豁免（contentColor 由组件
  #   提供）；存量例外 fail-closed 登记在 tools/ui_contrast_whitelist.txt。
  #   扫描面 = 已全量适配的功能域（feature/plugins），扩面随后续适配批次推进。
  echo "── [12/18] 文本显式取色门禁（ARC-013 ui_contrast_lint.py）"
  python3 tools/ui_contrast_lint.py

  # ── [13] DCL 构造点红线（N-DCL-001 FR-007）────────────────────
  #   DexClassLoader / PathClassLoader 构造只允许出现在 core/plugin 且
  #   必须带摘要 + 签名校验证据、内部存储断言；外部存储 / 远程 dex 一律拒 ——
  #   为 N-PLG-001 预置「先加载后补安全」的静态防线。
  echo "── [13/18] DCL 安全加固门禁（N-DCL-001 dcl_guard.py）"
  python3 tools/dcl_guard.py

  # ── [14] 新契约夹具校验（N-SCR-001 / N-POL-001）───────────────
  #   abyss-script-index-v1（DC-015）与 abyss-policy-v1（DC-016）
  #   夹具镜像校验 + 坏输入自测（DC-010 纪律的扩展步）。
  echo "── [14/18] 新契约夹具校验（policy_contract_test.py）"
  python3 tools/policy_contract_test.py

  # ── [15] 差分链契约门禁（N-UPD-004）────────────────────────────
  #   通道夹具即契约镜像（DC-010）：摘要 64hex / chunkSize ↔ chunkSha256s
  #   成对 / patches 链无环 / aggregates toTag == latestTag / 窗口 ≤ 8 /
  #   体积比 ≤ 0.25；带 --self-test（自动纳入 [7/18] 自测基线）。
  echo "── [15/18] 差分链契约门禁（N-UPD-004 validate_patch_channel.py）"
  python3 tools/validate_patch_channel.py

  # ── [16] 参考图标定常量门禁（DC-019 · N-WP-007 第七轮）─────────
  #   未标定态诚实（PROFILE = null，无 reference 档 UI，FR-019 无假
  #   成功）；已标定八字段 + 64hex hash 与 tools/fixtures/reference.hash
  #   一致；带 --self-test（自动纳入 [7/18] 自测基线）。
  echo "── [16/18] 参考图标定常量门禁（DC-019 validate_blur_reference.py）"
  python3 tools/validate_blur_reference.py

  # ── [17] 换页动效链路门禁（N-ANIM-002 §5.3，P4 起硬失败）──────────
  #   零飞行（M1 sharedBounds 全链路下线）/ 零晃动（M2 缩放 / 纵向 /
  #   it÷8·÷12 视差 / rotation）/ 转场底色恒定（M3 禁 animateFloatAsState
  #   渐变）/ 参数二次断言（M4）/ 灰度 flag 解耦（M5）。
  #   P0 落库时存量命中为 TODO 警告形态；P4 收口（SharedTransition.kt 删除、
  #   换页链路全直切）起转 --strict 硬失败 —— 任何禁用符号回归即红。
  echo "── [17/18] 换页动效链路门禁（N-ANIM-002 motion_transition_lint.py --strict）"
  python3 tools/motion_transition_lint.py --strict

  # ── [18] 预览模块门禁（N-FPV-008）───────────────────────────────
  #   四项检查与 CI preview job 同源：离线边界（无网络权限 / 依赖 / API）/
  #   纯 JVM 边界（contract/route/parser 零 android.* import）/
  #   渲染器注册表（preview-renderers.json ↔ BuiltinParsers key）/
  #   UI 文案（Kotlin 字面量零 CJK，全部进 strings.xml）。
  echo "── [18/18] 预览模块门禁（N-FPV-008：离线 / 纯 JVM / 注册表 / 文案）"
  python3 tools/preview_gate.py --self-test
  python3 tools/preview_gate.py
}

if [ "$RUN_GRADLE" -eq 1 ]; then
  run_gradle
fi
if [ "$RUN_PYTHON" -eq 1 ]; then
  run_python_gates
fi

echo "── N-ENG-001 本地门禁全部通过（与 GitHub Actions CI 同一组命令）"
