package com.abyss.tools

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.system.OsConstants
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.abyss.tools.core.common.Capability
import com.abyss.tools.core.common.PagingShellMode
import com.abyss.tools.core.common.RenderSafeMode
import com.abyss.tools.core.common.diagnostics.DiagnosticsLog
import com.abyss.tools.core.common.pagingShellMode
import com.abyss.tools.core.wallpaperbridge.WallpaperWindowController
import com.abyss.tools.core.shell.ShizukuMonitor
import com.abyss.tools.core.shell.ShizukuPermissionGuide
import com.abyss.tools.core.shell.ShizukuPermissionOutcome
import com.abyss.tools.core.designsystem.theme.AbyssTheme
import com.abyss.tools.core.designsystem.theme.CyberpunkAccent
import com.abyss.tools.feature.onboarding.OnboardingScreen
import com.abyss.tools.privilege.CapabilityGuideIntents
import com.abyss.tools.ui.AbyssRoot
import com.abyss.tools.ui.paging.PagingShellController
import com.abyss.tools.ui.paging.PagingShellFlags
import com.abyss.tools.ui.paging.PagingShellHost
import com.abyss.tools.ui.rememberPrivilegeSnapshot
import com.abyss.tools.ui.rememberShizukuStatus
import java.io.File

// D7（N-UI-004 P1）：父类 ComponentActivity → FragmentActivity —— 后者是前者
// 的子类，setContent / enableEdgeToEdge / OnBackPressedDispatcher 语义全部保留；
// FragmentStateAdapter 需要 FragmentActivity 宿主。仅改此一行，不新增
// Activity、不动 Manifest / activity-alias / 深链路径（AC-003）。
class MainActivity : FragmentActivity() {

    /**
     * 进程门闩（CORE-006 v2 语义）：温重建（旋转 / 进程内 Activity 重建）
     * 不重复计数 —— onColdStart / markStable 全进程只走一次。
     */
    private companion object {
        @Volatile
        var coldStartHandled = false

        /** N-UI-005：崩溃类致命信号（SIGKILL 系统杀不在此列 —— 非崩溃）。 */
        val FATAL_SIGNALS = intArrayOf(
            OsConstants.SIGILL,
            OsConstants.SIGABRT,
            OsConstants.SIGBUS,
            OsConstants.SIGFPE,
            OsConstants.SIGSEGV,
        )
    }

    /** 本次会话断路器判定（冷启动一次成型，温重建沿用；Compose 侧只读）。 */
    private lateinit var safemodeDecision: RenderSafeMode.Decision

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // CORE-006 v2（v0.11.81 恢复接线）：跨会话闪退循环断路器 —— 从
        // 「进程死亡 → 快速重启」的外部行为特征识别闪退循环（Java / 原生
        // 崩溃全适用，不依赖崩溃类型），engaged 后本会话强制降级渲染档，
        // 保主壳可用、诊断可读（历史 #1 RenderThread 栈溢出剧本的最后一道
        // 防线）。v0.9.6 曾以「单会话 runCatching 降级」为由切断接线 —— 但
        // 单会话降级拦不住跨会话循环：任何渲染链在真机崩溃（OEM 差异 /
        // OOM / AGSL）时用户将陷入无限闪退、连诊断页都进不去。
        if (!coldStartHandled) {
            coldStartHandled = true
            val stateFile = File(filesDir, RenderSafeMode.FILE_NAME)
            // v3（N-UI-005）：exit-info 感知 —— API 30+ 查询上一进程真实
            // 死因，崩溃类才计数；滑卡 / LRU 回收 / 系统杀不再误触 FROSTED
            //（国产 ROM 误伤链根治，详见 RenderSafeMode v3 语义表）。
            safemodeDecision = RenderSafeMode.onColdStart(
                stateFile,
                previousExitAbnormal = previousExitAbnormal(),
            )
            // 会话存活达标 → 清快速计数与 engaged（慢性 crashStreak 保留，
            // 由 RenderSafeMode 语义控制 —— 一次干净退出才归零）。
            Handler(Looper.getMainLooper()).postDelayed(
                { RenderSafeMode.markStable(stateFile) },
                RenderSafeMode.STABLE_AFTER_MS,
            )
            // FR-003：进入安全模式必须给人话提示（降级可见、可自愈、可解除）。
            if (safemodeDecision.engage) {
                Toast.makeText(
                    this,
                    "检测到连续异常退出，已临时降级渲染效果保主壳可用；" +
                        "正常使用一段时间或到 设置 → 诊断 重置即可恢复",
                    Toast.LENGTH_LONG,
                ).show()
            }
            if (safemodeDecision.glassMode == RenderSafeMode.GlassMode.NO_LENS) {
                DiagnosticsLog.warn(
                    DiagnosticsLog.Kind.CRASH,
                    "render-safemode",
                    "检测到近期异常终止，本会话已停 AGSL lens 档（NO_LENS 中间档止血；" +
                        "一次干净退出自愈，阈值 ${RenderSafeMode.TRIGGER_CRASH_STREAK} 见 CORE-006 v2）",
                )
            }
        } else {
            // 温重建：只读判定，不计数（档位与冷启动一致 —— 状态文件可能已被
            // markStable 清零 engaged，currentDecision 按实时状态报告）。
            safemodeDecision = RenderSafeMode.currentDecision(
                File(filesDir, RenderSafeMode.FILE_NAME),
            )
        }

        // N-PRV-001 FR-001：防截屏开关 —— 首帧即生效（设置仓储在
        // Application.onCreate 已就绪，ServiceRegistry.ready 先于 Activity）。
        if (ServiceRegistry.ready && ServiceRegistry.settings.secureScreen) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }

        // N-WP-008 补丁二轮（用户反馈「冷启瞬间背景变白」）：桥开着时窗口
        // 预热进透传形态 —— Theme.Abyss 的 windowBackground 是浅色近白冷启
        // 底色（v0.9.6 改浅），透传用户冷启会先见一帧近白、待 Compose 侧
        // WallpaperWindowController 翻透明才露出壁纸（§5.1.1 冷启门禁
        // 「无白/黑闪」的透传态漏洞）。此处只做预热不做裁决：按
        // bridgeEnabled 单开关提前挂 FLAG_SHOW_WALLPAPER + 透明底（幂等去重
        // 见 WallpaperWindowController），探针 / 让位 / Mono 终裁仍由
        // AbyssRoot 的 SideEffect 收口 —— 探针失败会翻回既有底色，语义
        // 不变（回滚零变化）。
        if (ServiceRegistry.ready && ServiceRegistry.settings.bridgeEnabled) {
            WallpaperWindowController.apply(
                window = window,
                active = true,
                fallbackColor = ContextCompat.getColor(this, R.color.abyss_background),
            )
        }

        setContent {
            // v0.8.0：动态取色（Material You）—— 读取设置仓储的 Compose 状态，
            // 开关切换即时重换整套色板；老系统 / 关闭档回落深渊默认色板。
            val registry = ServiceRegistry

            // FR-001 后半：开关变更即时生效（隐私守卫页 / 设置页切换 →
            // 窗口 flag 同步重算；幂等 add/clear，重组频次无关紧要）。
            val secureScreen = registry.settings.secureScreen
            SideEffect {
                if (secureScreen) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
            }

            // ARC-012 D-8：mono 单色主题档 —— 读设置仓储的 Compose 状态，
            // 开关切换即时重换整套中性色板；关闭时 M3E 玻璃主题零回归。
            // ARC-014 D-3：cyberpunk 赛博主题档同构接线 —— 霓虹三色 role
            // 映射 + 实底底栏；与 mono 经仓储写入侧互斥（后开者胜）。
            AbyssTheme(
                dynamicColor = registry.settings.dynamicColor,
                mono = registry.settings.monoTheme,
                cyberpunk = registry.settings.cyberpunkTheme,
                // ARC-014 M3 D-13：强调色子档同源接线（义眼红 / 霓虹青 / 荧光黄）。
                cyberpunkAccent = registry.settings.cyberpunkAccent,
            ) {
                val shizukuStatus by rememberShizukuStatus(ShizukuMonitor)
                // ARC-011（v0.10.2）：权限能力快照 —— 仪表盘档位徽章 / 功能页门禁 /
                // 引导页档位中心 / 伪装模式卡共用的单一事实源。
                val privilegeSnapshot by rememberPrivilegeSnapshot(registry.privilegeRepository)

                val openShizuku: () -> Unit = {
                    runCatching {
                        startActivity(ShizukuMonitor.shizukuEntryIntent(this))
                    }
                }
                // NB-SH-001：授权结果必须可见 + 可自愈。旧实现仅一行
                // `{ ShizukuMonitor.requestPermission() }`，任何失败都被吞成一次
                // 无响应的点击 —— 仪表盘能力片 / 门禁页 / 引导页全部共用这里。
                val requestShizukuPermission: () -> Unit = {
                    val outcome = ShizukuMonitor.requestPermission()
                    val reason = ShizukuMonitor.lastFailure
                    Toast.makeText(
                        this,
                        ShizukuPermissionGuide.message(outcome) +
                            (reason?.let { "\n$it" } ?: ""),
                        Toast.LENGTH_LONG,
                    ).show()
                    if (!ShizukuPermissionGuide.isDelivered(outcome)) {
                        DiagnosticsLog.warn(
                            DiagnosticsLog.Kind.SHIZUKU,
                            "shizuku-permission",
                            "${outcome.name} ${reason ?: ""}",
                        )
                    }
                    // 不会再弹窗的场景直接把用户送到能修的地方，而不是干等。
                    if (ShizukuPermissionGuide.openManager(outcome) ||
                        ShizukuPermissionGuide.openDownloadPage(outcome)
                    ) {
                        openShizuku()
                    }
                    if (outcome == ShizukuPermissionOutcome.ALREADY_GRANTED) {
                        ShizukuMonitor.refresh()
                    }
                }
                // 「去授权」统一落点：能力 → 系统设置页 / 授权请求（FEAT-038 FR-007）
                val openCapability: (Capability) -> Unit = { capability ->
                    CapabilityGuideIntents.open(
                        context = this,
                        capability = capability,
                        shizukuStatus = shizukuStatus,
                        onRequestShizukuPermission = requestShizukuPermission,
                        onOpenShizuku = openShizuku,
                    )
                }

                // 首启新手引导（权限一站式申请）：完成前不进主界面；
                // 设置页「重新运行新手引导」可随时重开。
                var onboardingDone by remember { mutableStateOf(registry.settings.onboardingCompleted) }

                if (!onboardingDone) {
                    OnboardingScreen(
                        shizukuStatus = shizukuStatus,
                        onRequestShizukuPermission = requestShizukuPermission,
                        onOpenShizukuApp = openShizuku,
                        privilegeSnapshot = privilegeSnapshot,
                        onOpenCapability = openCapability,
                        onDone = {
                            registry.settings.onboardingCompleted = true
                            onboardingDone = true
                        },
                    )
                } else {
                    // N-UI-004 P2 · 双壳派发（P1 骨架消费接线）：pagingShellMode
                    // 纯函数内核裁决（FR-002/§6.4/§6.5）。flag 默认 false ——
                    // 编译期常量分支消除，旧壳逐字保留（FR-001）。派发层
                    // detailDepth 恒 1：详情页深度由过渡壳内部 §6.4 矩阵裁决
                    //（留壳 + 横滑禁用 + 底栏常显，O-7），MainActivity 不感知。
                    val compactWidth = LocalConfiguration.current.screenWidthDp < 600
                    when (
                        pagingShellMode(
                            flagEnabled = PagingShellFlags.PAGING_BRIDGE_V1,
                            compactWidth = compactWidth,
                            detailDepth = 1,
                        )
                    ) {
                        PagingShellMode.VIEW_PAGING -> PagingShellHost(
                            activity = this,
                            savedState = savedInstanceState,
                            shizukuStatus = shizukuStatus,
                            onRequestShizukuPermission = requestShizukuPermission,
                            onOpenShizuku = openShizuku,
                            onReopenOnboarding = { onboardingDone = false },
                            privilegeSnapshot = privilegeSnapshot,
                            onOpenCapability = openCapability,
                            glassEnabled = safemodeDecision.glassMode != RenderSafeMode.GlassMode.FROSTED,
                            lensEnabled = safemodeDecision.glassMode == RenderSafeMode.GlassMode.FULL,
                        )

                        PagingShellMode.COMPOSE_LEGACY -> AbyssRoot(
                            shizukuStatus = shizukuStatus,
                            onRequestShizukuPermission = requestShizukuPermission,
                            onOpenShizuku = openShizuku,
                            onReopenOnboarding = { onboardingDone = false },
                            privilegeSnapshot = privilegeSnapshot,
                            onOpenCapability = openCapability,
                            // CORE-006 v2（v0.11.81 恢复接线）：断路器档位映射 ——
                            // FROSTED = 全玻璃下线（glassEnabled=false 即采样源
                            // backdrop=null，AbyssRoot 既有语义）；NO_LENS = 只停
                            // AGSL lens（GPU 驱动最脆弱面，代价最小中间档）；
                            // FULL = 全效果。单会话内的 runCatching 单项降级
                            //（blur/lens/renderEffect 各自守卫）保持不变，跨会话
                            // 断路器只做分级止血。
                            glassEnabled = safemodeDecision.glassMode != RenderSafeMode.GlassMode.FROSTED,
                            lensEnabled = safemodeDecision.glassMode == RenderSafeMode.GlassMode.FULL,
                        )
                    }
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        // N-UI-004 §6.2：过渡壳状态保存（paging:* 前缀：tabIndex + 四子栈
        // token + 横滑总闸）。flag 关闭时壳永不挂载（active 恒 null），
        // 零写入、旧壳行为逐字不变（FR-001 / ADR-018 §7 一级回滚）。
        PagingShellController.active?.saveState(outState)
    }

    override fun onResume() {
        super.onResume()
        // ARC-011 FR-008：从系统设置返回（安装未知应用 / 悬浮窗 / Dhizuku 授权 /
        // 无障碍 / 设备管理员）后重读真值 —— 这几项没有通用广播可用。
        if (ServiceRegistry.ready) ServiceRegistry.privilegeRepository.refresh()
    }

    override fun onDestroy() {
        super.onDestroy()
        // CORE-006 v2：干净退出标记 —— 用户主动离开（isFinishing 销毁）才补写；
        // 崩溃 / 被杀走不到这里，下次冷启动按异常终止计数（连崩阈值 3）。
        if (isFinishing) {
            RenderSafeMode.markCleanExit(File(filesDir, RenderSafeMode.FILE_NAME))
        }
    }

    /**
     * N-UI-005 · 上一进程死因三态查询（RenderSafeMode v3 接线）。
     *
     * API 30+ 经 [ApplicationExitInfo] 拿到系统记录的上一进程真实死因：
     *  - 崩溃类（REASON_CRASH / CRASH_NATIVE / ANR / SIGSEGV 等致命信号）
     *    → `true`（连崩 +1，真防护）；
     *  - 非崩溃类（REASON_USER_REQUESTED 滑卡清理 / REASON_LOW_MEMORY LRU
     *    回收 / SIGKILL 系统杀 / REASON_EXIT_SELF / REASON_OTHER）→ `false`
     *    （连崩归零 + 释放粘滞 engaged —— v2 已知误伤在国产 ROM 上成为
     *    常态：滑卡三次 = FROSTED 三连降级，用户看到「进 App 弹提示 +
     *    液态玻璃变哑光 + 调校页全冻结」）；
     *  - 查不到（API < 30 / 无记录 / 查询异常）→ `null`（维持 v2
     *    lastCleanExit 启发式，保守方向不变）。
     *
     * 查询自身 runCatching 兜底（fail-open：查不到 ≠ 崩溃，交给断路器
     * 既有启发式），绝不成为新的崩溃源。
     */
    private fun previousExitAbnormal(): Boolean? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        return runCatching {
            val am = getSystemService(ActivityManager::class.java) ?: return null
            val last = am.getHistoricalProcessExitReasons(packageName, 0, 1).firstOrNull()
                ?: return null
            // 致命信号集合：崩溃类 SIGILL / SIGABRT / SIGBUS / SIGFPE /
            // SIGSEGV；SIGKILL 是系统杀 / LMK，归非崩溃。
            when (last.reason) {
                ApplicationExitInfo.REASON_CRASH,
                ApplicationExitInfo.REASON_CRASH_NATIVE,
                ApplicationExitInfo.REASON_ANR,
                -> true
                ApplicationExitInfo.REASON_SIGNALED ->
                    last.status in FATAL_SIGNALS
                else -> false
            }
        }.getOrNull()
    }
}
