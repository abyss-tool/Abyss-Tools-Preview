package com.abyss.tools.core.designsystem.component

import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.abyss.tools.core.designsystem.theme.AbyssSpacing
import com.abyss.tools.core.designsystem.theme.LocalMonoTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 全局动效系统（v0.7.6；U1 收敛：自写 tween/spring → MaterialTheme
 * .motionScheme，M3E 改版 §3 动效行 / §4.4 token 表）：液态玻璃手感的
 * 通用件，业务页零直接动画 API（与玻璃纪律同构 —— 底层动效替换时只改
 * 本文件）。物理弹簧参数（spatial 过冲回弹 / effects 不过冲）由主题统一
 * 供给，业务侧不再手写 duration/easing/spring 常量。
 *
 *  - [rememberReducedMotion]：无障碍硬要求 —— 系统「移除动画」/ 开发者
 *    选项动画时长缩放 = 0 时，全部动效直切（转场 / 入场 / 按压全关）；
 *    主题侧同步降级 MotionScheme.standard()（Theme.kt U1）。
 *  - [Modifier.entranceStagger]：卡片错峰入场（alpha 0→1 + 上滑 16dp），
 *    屏内序号决定延迟步进，每张只播一次（LazyColumn 滚动复用不重播）。
 *  - [Modifier.pressScale]：按压缩放反馈（1f → 0.97）——「按进液体」手感。
 *  - [rememberSheetHideExit]：BottomSheet 应用内关闭的平滑退场（先播
 *    M3 隐场动画再回调，弹层不再瞬移消失）。
 */

// N-UI-002 FR-005（D-04）：屏幕转场时长常量已删除 —— AbyssRoot /
// Onboarding 的转场消费点全部迁移 motionScheme 六 spec 后零消费点，
// 死常量按「同 PR 删除并登记」裁决移除（2026-12-07，PR-5）。

/** 卡片错峰入场：步进间隔 / 最大步数（单张时长由 defaultSpatialSpec 供给）。 */
const val ENTRANCE_STAGGER_STEP_MS = 40
const val ENTRANCE_MAX_STAGGER_STEPS = 8

/** 按压缩放比例（1f - PRESS_SCALE = 视觉下陷量，玻璃件统一手感）。 */
const val PRESS_SCALE = 0.97f

/**
 * 系统动画已被移除（「移除动画」无障碍开关 / 开发者选项动画时长缩放
 * = 0）。读取失败 fail-open 为 false（保留动效 —— 与断路器纪律同构，
 * 动效检测自身绝不能成为新的故障源）。
 */
@Composable
fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    return remember {
        runCatching {
            val resolver = context.contentResolver
            Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f ||
                Settings.Global.getFloat(resolver, Settings.Global.TRANSITION_ANIMATION_SCALE, 1f) == 0f
        }.getOrDefault(false)
    }
}

/**
 * 卡片错峰入场：alpha 0→1 + 上滑 16dp。`index` 为卡片在屏内的序号 ——
 * 前 [ENTRANCE_MAX_STAGGER_STEPS] 张依次延迟步进形成波浪，更深的卡片
 * 立即入场（LazyColumn 滚动复用场景不让人等）。每张只播一次：
 * rememberSaveable 记「已播」，滚动出屏再回来不重播。
 *
 * U1（§4.4）：入场 spec 从自写 tween 换 motionScheme 弹簧；步进延迟保留
 * —— spring spec 无 delayMillis 参数，改由 kotlinx delay 承载（语义等价，
 * 仅换载体）。
 *
 * N-UI-001 D-04（入场中断残留修复）：
 *  - `played` 改为 `try/finally` 置位 —— 转场 / tab 切换中断 animateTo
 *    时不再冻结在中间进度，重新组合即从 1f 起（无低 alpha 残影）；
 *  - alpha 过冲 clamp 到 [0,1] —— 弹簧过冲属未定义输入；spec 换
 *    `defaultEffectsSpec`（不过冲）消除过冲源头；
 *  - Mono 档（ARC-012「不引入新动效」）：只保留 alpha 淡入，不做位移 ——
 *    组合期取 LocalMonoTheme 一次，draw 阶段零组合调用。
 *
 * 用法：`item { Box(Modifier.fillMaxWidth().entranceStagger(i)) { Card() } }`
 * —— 包裹 Box 而非侵入卡片签名，业务卡零改动。
 */
@Composable
fun Modifier.entranceStagger(index: Int): Modifier {
    if (rememberReducedMotion()) return this
    var played by rememberSaveable { mutableStateOf(false) }
    val progress = remember { Animatable(if (played) 1f else 0f) }
    // spec 在组合期取（LaunchedEffect 体非 Composable 上下文）；
    // N-UI-001 D-04：defaultEffectsSpec 不过冲 —— 入场 alpha 不再越过 1f。
    val spec = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    val mono = LocalMonoTheme.current
    LaunchedEffect(Unit) {
        if (!played) {
            try {
                if (index < ENTRANCE_MAX_STAGGER_STEPS) {
                    delay(index * ENTRANCE_STAGGER_STEP_MS.toLong())
                }
                progress.animateTo(targetValue = 1f, animationSpec = spec)
            } finally {
                // 中断（转场 / tab 切换取消协程）也视为已播：重进组合从
                // 1f 起，杜绝半透明残影常驻。
                played = true
            }
        }
    }
    return graphicsLayer {
        // draw 阶段读值：动画全程不重组（对齐玻璃 lambda 记忆化纪律）；
        // 过冲值 clamp 到合法域（alpha ∈ [0,1]）。
        // N-UI-002 FR-002：入场位移 16dp = AbyssSpacing.L（token 化，值不变）。
        val p = progress.value.coerceIn(0f, 1f)
        alpha = p
        if (!mono) {
            translationY = (1f - p) * AbyssSpacing.L.toPx()
        }
    }
}

/**
 * 环境呼吸 alpha（N-UI-002 FR-005 / §4.4 骨架呼吸同族）：[min] ↔ [max] 往复。
 *
 * 充电光环等环境性循环效果的统一载体 —— ambient 往复动效的物理弹簧
 * 不适用（infiniteRepeatable 要求 DurationBasedAnimationSpec，motionScheme
 * 六 spec 均为弹簧族），按 [MonoSkeleton] 呼吸同款裁决收口在本动效系统
 * 文件（token 定义层，业务页零直接动画 API；D-04 十七处债务的例外
 * 说明，非白名单例外）。
 *
 * [enabled] = false 或 reduced motion 命中时静态返回 [max]（呼吸即静止）。
 */
@Composable
fun rememberBreathAlpha(
    enabled: Boolean,
    min: Float = 0.6f,
    max: Float = 1.0f,
): Float {
    if (!enabled || rememberReducedMotion()) return max
    val breath = rememberInfiniteTransition(label = "abyss_breath")
    return breath.animateFloat(
        initialValue = min,
        targetValue = max,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "abyss_breath_alpha",
    ).value
}

/**
 * 按压缩放反馈：按下 1f → [PRESS_SCALE] 回弹 —— 玻璃件被指尖「按进液体」
 * 的手感。`interactionSource` 由调用方持有并同步喂给 clickable。
 *
 * U1（§4.4）：`pressScale → fastSpatialSpec`（快档空间弹簧，会过冲）
 * —— 原 spring(DampingRatioMediumBouncy, StiffnessMediumLow) 的参数
 * 语义由 motionScheme 统一供给，本文件不再持有弹簧常量。
 */
@Composable
fun Modifier.pressScale(interactionSource: MutableInteractionSource): Modifier {
    if (rememberReducedMotion()) return this
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) PRESS_SCALE else 1f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec<Float>(),
        label = "press_scale",
    )
    return graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/**
 * 小幅快速显隐过渡（N-UI-003 R09）：alpha 0↔1 + scale 0.97↔1 +
 * translationY ≤ 8dp（[AbyssSpacing.S]，从下方轻浮入）。
 *
 * 定量边界（§8.1）：位移 ≤ 8dp / 缩放 0.97–1.0 / 无大幅过冲 / 静止态零
 * 常驻动画 —— spec 只取 `motionScheme.fastEffectsSpec`（不过冲，alpha 域
 * 安全），业务页禁止自写 tween（ui_token_lint T3a 红线）。
 *
 * 消费面：权限管理系统信息展开 / 收起、版本更新卡三态、快捷工具编辑
 * 面板显隐等「打开 / 关闭」类小控件；页面级转场（TAB / push / pop）仍由
 * AbyssRoot 的 AnimatedContent 承担，不与本件叠加。
 *
 * 无障碍：`rememberReducedMotion()` 命中时直切（本修饰符链原样返回，
 * 显隐语义交给组合 / 布局本身）；Mono 档维持 ARC-012「不引入新动效」
 * 裁决 —— Mono 档调用方自行跳过（本件不读 Mono 开关，避免装饰层反向
 * 依赖主题档位语义）。
 *
 * @param visible true = 目标可见态（alpha 1 / scale 1 / 位移 0）
 */
@Composable
fun Modifier.abyssQuickTransition(visible: Boolean): Modifier {
    if (rememberReducedMotion()) return this
    val progress by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>(),
        label = "abyss_quick_transition",
    )
    return graphicsLayer {
        // draw 阶段读值：动画全程不重组（对齐 entranceStagger 纪律）；
        // fastEffectsSpec 不过冲，clamp 仅为防御未来 spec 替换。
        val p = progress.coerceIn(0f, 1f)
        alpha = p
        scaleX = 0.97f + 0.03f * p
        scaleY = 0.97f + 0.03f * p
        translationY = (1f - p) * AbyssSpacing.S.toPx()
    }
}

/**
 * BottomSheet 平滑退场（过渡动画优化：状态切换的收尾半边）：应用内
 * 动作（完成 / 应用 / 选择）关闭弹层时，先播 M3 hide() 隐场动画、动画
 * 收尾再回调 [onExit] —— 杜绝「按钮一按状态翻面、弹层瞬移消失」。
 *
 *  - scrim / 返回键路径不受影响：ModalBottomSheet 内部 settleToDismiss
 *    本就先 hide() 再 onDismissRequest，与本件幂等（重复触发只多一次
 *    已隐藏态的 hide，语义安全）；
 *  - 无障碍：reduced motion 下 M3 hide() 自身直切，语义不变；
 *  - [rememberUpdatedState] 承接最新回调（remember 键只挂 sheetState，
 *    回调身份变化不致引用旧闭包）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun rememberSheetHideExit(sheetState: SheetState, onExit: () -> Unit): () -> Unit {
    val scope = rememberCoroutineScope()
    val currentOnExit by rememberUpdatedState(onExit)
    return remember(sheetState) {
        {
            scope.launch { sheetState.hide() }
                .invokeOnCompletion { currentOnExit() }
        }
    }
}
