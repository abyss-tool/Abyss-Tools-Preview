package com.abyss.tools.core.designsystem.motion

import android.app.ActivityManager
import android.content.Context
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.abyss.tools.core.common.RenderSafeMode
import com.abyss.tools.core.common.diagnostics.DiagnosticsLog
import com.abyss.tools.core.designsystem.theme.LocalMonoTheme
import java.io.File

/**
 * 换页动效唯一策略单点（N-ANIM-002 FR-001/FR-002 · §5.1 公共面）。
 *
 * - **自动开启**：编译期默认 [AbyssMotionMode.FULL] —— 新装 / 覆盖升级 /
 *   清数据首启零配置即见两种动效（TAB 横向全景平移 + 卡片圆形揭示）；
 *   无用户设置项、无 SharedPreferences 键、无首次引导询问、不挂任何
 *   灰度 flag（FR-007：动效开关与分页桥灰度 flag 解耦 —— 动效代码
 *   零引用该 flag，flag 开关不造成动效有无变化）。
 * - **自动降级**：命中任一降级源 → [AbyssMotionMode.REDUCED] 全直切
 *   （`EnterTransition.None togetherWith ExitTransition.None`；reveal 修饰符
 *   原样返回、TAB 零位移、无半透明残影零闪屏）：
 *    1. 系统「移除动画」/ 开发者动画时长缩放 = 0（`ANIMATOR_DURATION_SCALE`
 *       / `TRANSITION_ANIMATION_SCALE`，与 `rememberReducedMotion` 同源双读）；
 *    2. Mono 档（`ARC-012`「不引入新动效」，`LocalMonoTheme` 组合期读取）；
 *    3. `RenderSafeMode` 断路器 engage（`DC-020` §5 一致：View 层同降级）；
 *    4. LowRam 设备（`ActivityManager.isLowRamDevice`）；
 *    5. View 侧 animator scale = 0（同 1 的 ANIMATOR_DURATION_SCALE 读取）。
 * - **自动恢复**：系统设置运行中改变（关闭「移除动画」→ 回前台）在
 *   `ON_RESUME` 重读并自动切回 `FULL`，无需重启 Activity、无需用户操作
 *   （修正 `rememberReducedMotion()` 的 `remember {}` 进程内缓存盲区）。
 * - **fail-open**：系统设置读取异常 → 保留动效（动效检测自身绝不能成为
 *   新的故障源，`Motion.kt` 既有裁决同款）。
 * - **可观测**（FR-010）：mode 切换（含原因）记 `DiagnosticsLog`；不采集
 *   坐标与用户数据。
 *
 * 参数纪律（FR-008）：本单点**只表达开关，不携带任何数值** —— 动效参数
 * 一律由 `MaterialTheme.motionScheme` 六档 spec（Compose）与
 * `DC-020.PagingMotionTokens` 冻结字段（View）供给。
 *
 * 远程熔断（FR-010 P0）：`motion_kill_switch` 走 `N-UPD-002` 灰度配置
 * （默认 false）。该通道当前「规划中 · 待实现」—— 通道缺失即 fail-closed
 * 保持编译期默认 `FULL`（下方常量即接线点，落地后由此读取；命中 → 全量
 * `REDUCED` 不回滚 APK）。
 */
enum class AbyssMotionMode {
    /**
     * View 侧动效（弹性过滚动 / View 圆形揭示 Helper）自动生效。
     *
     * N-ANIM-003：旧壳（AbyssRoot）的两种 Compose 换页动效（TAB
     * Shared Axis X / 卡片 Circular Reveal）已全量下线、不再消费本单点；
     * 本档现在只服务分页过渡壳（PagingShellRoot，灰度 flag 关）的 View
     * 侧动效门控。
     */
    FULL,

    /** 全直切（任一降级源命中；设置恢复后自动回到 [FULL]）。 */
    REDUCED,
}

/** 编译期默认与产品口径（零用户开关 —— EXPOSE_USER_SWITCH 恒 false）。 */
object AbyssMotionDefaults {
    const val AUTO_ENABLE: Boolean = true
    const val EXPOSE_USER_SWITCH: Boolean = false

    /**
     * 远程 P0 熔断开关（N-UPD-002 灰度配置 `motion_kill_switch`，默认
     * false）。通道未落地前恒 false = fail-closed 保持 FULL；落地后由
     * 灰度配置签名校验后供给，命中即全量 REDUCED（不回滚 APK）。
     */
    const val REMOTE_KILL_SWITCH: Boolean = false
}

/** 壳装配期注入；深层消费者（拖动预览 / 分页壳）读单点，不自带第二套判定。 */
val LocalAbyssMotionMode = androidx.compose.runtime.compositionLocalOf { AbyssMotionMode.FULL }

/** 系统动画时长缩放读取失败 → fail-open false（保留动效）。 */
private fun readSystemMotionOff(context: Context): Boolean = runCatching {
    val resolver = context.contentResolver
    Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f ||
        Settings.Global.getFloat(resolver, Settings.Global.TRANSITION_ANIMATION_SCALE, 1f) == 0f
}.getOrDefault(false)

/**
 * 装配期单点判定：reducedMotion / Mono / RenderSafeMode / LowRam /
 * 远程 kill-switch 任一命中 → [AbyssMotionMode.REDUCED]。
 *
 * `ON_RESUME` 重读系统设置（自动恢复）；Mono 经 `LocalMonoTheme` 组合期
 * 读取（设置页开关即时生效）；SafeMode / LowRam 为会话级判定（冷启定档、
 * 温重建不变 —— `remember` 缓存，文件只读一次）。
 */
@Composable
fun rememberAbyssMotionMode(): AbyssMotionMode {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val mono = LocalMonoTheme.current

    // 系统设置：初值 remember 缓存 + ON_RESUME 重读（FR-002 自动恢复）。
    var systemMotionOff by remember { mutableStateOf(readSystemMotionOff(context)) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val next = readSystemMotionOff(context)
                if (next != systemMotionOff) {
                    // FR-010 可观测：mode 切换（含原因，不采集用户数据）。
                    DiagnosticsLog.info(
                        DiagnosticsLog.Kind.GENERAL,
                        "motion-mode",
                        if (next) "系统动画关闭 → REDUCED 全直切" else "系统动画恢复 → FULL 双动效",
                    )
                    systemMotionOff = next
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // 会话级判定（冷启定档；温重建 remember 复用，零重复文件 IO）。
    val safeModeEngaged = remember(context) {
        RenderSafeMode.currentDecision(File(context.filesDir, RenderSafeMode.FILE_NAME)).engage
    }
    val lowRam = remember(context) {
        (context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)
            ?.isLowRamDevice == true
    }
    if (safeModeEngaged || lowRam) {
        // FR-010 降级命中可观测（组合期进入降级态时记录）。
        DiagnosticsLog.info(
            DiagnosticsLog.Kind.GENERAL,
            "motion-mode",
            "降级源命中（safeMode=$safeModeEngaged lowRam=$lowRam）→ REDUCED 全直切",
        )
    }

    return if (systemMotionOff || mono || safeModeEngaged || lowRam ||
        AbyssMotionDefaults.REMOTE_KILL_SWITCH
    ) {
        AbyssMotionMode.REDUCED
    } else {
        AbyssMotionMode.FULL
    }
}
