package com.abyss.tools.core.designsystem.component

import androidx.compose.animation.animateColor
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.abyss.tools.core.designsystem.theme.AbyssSpacing
import com.abyss.tools.core.designsystem.theme.LocalCyberpunkTheme
import com.abyss.tools.core.designsystem.theme.LocalMonoTheme
import com.abyss.tools.core.designsystem.theme.MonoColors

/**
 * 通用组件库：章节头 / 状态圆点 / 三态占位（Loading/Error/Empty）/
 * 信息行。全部从 AbyssTheme 派生颜色，业务页不手写色彩。
 *
 * UI-001（功能文案精简）：章节头副标题、行卡摘要、状态徽章文字
 * 全部退位 —— 功能卡 = 图标 + 单行标题 + 状态圆点；被删文字语义
 * 经 contentDescription 保留给无障碍朗读。
 */

@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            // N-UI-002 FR-002：栅格 token 化（8dp 基线，值不变）
            .padding(vertical = AbyssSpacing.S),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            // N-UI-001 D-03：章节标题显式取色（深色 / Mono 档可见性双保险）
            color = MaterialTheme.colorScheme.onSurface,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f),
        )
        trailing?.invoke()
    }
}

/**
 * 语气化状态色（U1 语义化改造，M3E 改版 D-1/§5）：M3 颜色系统的 26+
 * color role 表示「用途」而非「色相」—— 原六组硬编码 `Color(0xFF…)`
 * 收敛为语义映射，动态取色 / 三档对比度 / 深色算法化对比度不再被旁路：
 *  - 有对应 role 的语气（INFO/OK/NEUTRAL/ERROR/ULTRA）→ colorScheme role；
 *  - 无对应 role 的语气（WARN/MAX）→ 官方「静态语义色」做法的本仓
 *    简化：集中在调色板层成对定义（dark/light 两档，不随壁纸漂移），
 *    与 AbyssDarkColors/AbyssLightColors 同构 —— 业务页零 hex
 *    （ui_token_lint 的扫描面只豁免 core:designsystem 调色板定义层）。
 * 属性从构造期 val 改为 @Composable getter：调用点语法零改动，但取值
 * 始终来自当前主题（动态取色切换后新旧调用点都拿到正确色）。
 */
enum class ChipTone {
    INFO,
    OK,
    NEUTRAL,
    WARN,
    ERROR,
    /** ARC-011 五档徽章：abyss-max（橙，静态语义色对）。 */
    MAX,
    /** ARC-011 五档徽章：abyss-ultra（紫 → tertiaryContainer 同源）。 */
    ULTRA,
    ;

    /**
     * 容器底色：全部从当前主题取（role 优先 / 静态语义色兑底）。
     * ARC-012 D-6：Mono 档降级为明度 role（零色相）—— 档位与状态
     * 改由 明度 + 形状 + 图标 + 文案 四通道表达，颜色通道不再承担语义。
     */
    val container: Color
        @Composable get() = if (LocalMonoTheme.current) monoContainer() else when (this) {
            INFO -> MaterialTheme.colorScheme.secondaryContainer
            OK -> MaterialTheme.colorScheme.primaryContainer
            NEUTRAL -> MaterialTheme.colorScheme.surfaceContainerHigh
            WARN -> warnStatic().container
            ERROR -> MaterialTheme.colorScheme.errorContainer
            MAX -> maxStatic().container
            ULTRA -> MaterialTheme.colorScheme.tertiaryContainer
        }

    /**
     * 容器上的内容色（文字 / 圆点 / 图标）。
     * ARC-012 D-6：Mono 档同降明度 —— 成功 / 高档位用最高明度（白），
     * 警告 / 中性降为 #999999，错误不用色（§4.3），明度只分层不表意。
     */
    val content: Color
        @Composable get() = if (LocalMonoTheme.current) monoContent() else when (this) {
            INFO -> MaterialTheme.colorScheme.onSecondaryContainer
            OK -> MaterialTheme.colorScheme.onPrimaryContainer
            NEUTRAL -> MaterialTheme.colorScheme.onSurfaceVariant
            WARN -> warnStatic().content
            ERROR -> MaterialTheme.colorScheme.onErrorContainer
            MAX -> maxStatic().content
            ULTRA -> MaterialTheme.colorScheme.onTertiaryContainer
        }

    /**
     * Mono 档明度映射（ARC-012 §4.3 / D-6）：容器三档明度 ——
     * Track（最高强调）→ Surface → SurfaceLow；内容两档 —— 白 / #999999。
     * 状态可辨性由文案（徽章可见文字）与图标通道承担，不靠色相。
     */
    private fun monoContainer(): Color = when (this) {
        OK, MAX, ULTRA -> MonoColors.Track
        INFO, WARN, ERROR -> MonoColors.Surface
        NEUTRAL -> MonoColors.SurfaceLow
    }

    /** Mono 档内容明度：成功 / 高档 / 提示 = 白；警告 / 中性 / 错误 = #999999。 */
    private fun monoContent(): Color = when (this) {
        OK, MAX, ULTRA, INFO -> MonoColors.On
        WARN, NEUTRAL, ERROR -> MonoColors.OnVariant
    }
}

/** 静态语义色对（dark/light 成对，色相互换对称，调色板定义层合法持有）。 */
private data class StaticTonePair(val container: Color, val content: Color)
@Composable
private fun warnStatic(): StaticTonePair = if (LocalCyberpunkTheme.current) {
    // ARC-014 M3（D-13）：赛博档 WARN → tertiary 系 role 消费 —— 强调色子档
    // 跟随（红态 / 青态 = 周期警示黄 #FFD400 on #302B1B，9.86:1 AA；黄态 =
    // 品红 #FF2E9C on #30172E，4.75:1 AA）。四通道表意中色彩仅其一，
    // 图标 / 形状 / 文案通道零改动（去色可辨不退化）。
    StaticTonePair(
        container = MaterialTheme.colorScheme.tertiaryContainer,
        content = MaterialTheme.colorScheme.onTertiaryContainer,
    )
} else if (isSystemInDarkTheme()) {
    StaticTonePair(container = Color(0xFF4A2B00), content = Color(0xFFFFDDB0))
} else {
    StaticTonePair(container = Color(0xFFFFDDB0), content = Color(0xFF4A2B00))
}

@Composable
private fun maxStatic(): StaticTonePair = if (LocalCyberpunkTheme.current) {
    // ARC-014 M3（D-13）：赛博档 MAX → secondary 系 role 消费 —— 强调色
    // 子档跟随（红态 = 冷青 #00E5FF on #122D3A，9.34:1 AA；青态 = 品红
    // 4.75:1；黄态 = 冷青 10.09:1 AAA），「高档位」语义与系统状态色同源。
    StaticTonePair(
        container = MaterialTheme.colorScheme.secondaryContainer,
        content = MaterialTheme.colorScheme.onSecondaryContainer,
    )
} else if (isSystemInDarkTheme()) {
    StaticTonePair(container = Color(0xFF5A3A00), content = Color(0xFFFFCF8A))
} else {
    StaticTonePair(container = Color(0xFFFFCF8A), content = Color(0xFF5A3A00))
}

/**
 * 状态圆点（UI-001）：不再渲染徽章文字，仅画 8dp 圆点 —— [text] 保留
 * 在签名里作为无障碍 contentDescription（TalkBack 仍可朗读状态语义），
 * 全部既有调用点零改动编译。
 */
@Composable
fun StatusChip(text: String, tone: ChipTone = ChipTone.NEUTRAL, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .semantics { contentDescription = text }
            .size(8.dp)
            .clip(CircleShape)
            .background(tone.content),
    )
}

/**
 * 骨架屏占位（ARC-012 §9 MonoSkeleton）：`#202020` 圆角块，1Hz 明度呼吸
 * （±4）；`rememberReducedMotion()` 命中时静态 —— 加载中禁止显示缓存值
 * 或「—」（ARC-007 / D-5），骨架是唯一诚实的 Loading 态视觉。
 */
@Composable
fun MonoSkeleton(modifier: Modifier = Modifier) {
    val reduced = rememberReducedMotion()
    val base = if (LocalMonoTheme.current) MonoColors.Skeleton else MaterialTheme.colorScheme.surfaceContainerHighest
    val color by if (reduced) {
        remember(base) { mutableStateOf(base) }
    } else {
        rememberInfiniteTransition(label = "mono_skeleton").animateColor(
            initialValue = base,
            targetValue = base.copy(alpha = 0.85f),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 500),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "mono_skeleton_breath",
        )
    }
    Box(
        modifier = modifier
            .clip(MaterialTheme.shapes.small)
            .background(color),
    )
}

@Composable
fun LoadingState(message: String = "加载中…", modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(AbyssSpacing.XXXL),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        // U2（M3E 改版 §5 LoadingState 行）：短等待 → shape-morphing
        // LoadingIndicator（reduced motion 自动降级静态确定态）
        AbyssLoadingIndicator(modifier = Modifier.size(32.dp))
        Spacer(Modifier.size(AbyssSpacing.M))
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
fun ErrorState(
    message: String,
    modifier: Modifier = Modifier,
    onRetry: (() -> Unit)? = null,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(AbyssSpacing.XXXL),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = "⚠",
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.size(AbyssSpacing.S))
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (onRetry != null) {
            Spacer(Modifier.size(AbyssSpacing.M))
            Button(onClick = onRetry) { Text("重试") }
        }
    }
}

@Composable
fun EmptyState(title: String, message: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(AbyssSpacing.XXXL),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.size(AbyssSpacing.XS))
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** 键值信息行（插件详情 / 设置页通用）。 */
@Composable
fun InfoRow(label: String, value: String, modifier: Modifier = Modifier, trailing: (@Composable () -> Unit)? = null) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.34f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            // N-UI-001 D-03：键值信息行取值侧显式取色（与 label 同等可见性）
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        trailing?.invoke()
    }
}

/** 图标 + 单行标题 + 徽章 的行卡（导航页工具行 / 插件行通用骨架）。 */
@Composable
fun ListRowCard(
    icon: ImageVector,
    title: String,
    modifier: Modifier = Modifier,
    badge: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    // 按压反馈（v0.7.6）：interactionSource 自持并同步喂给 clickable +
    // pressScale —— 按下整卡「按进液体」缩放，spring 回弹。
    // UI-001：summary 摘要行删除；可点击卡片挂 contentDescription = title，
    // 摘要语义由 badge 内 StatusChip 圆点的 contentDescription 承接。
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .pressScale(interaction)
            .clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
            .then(
                if (onClick != null) {
                    Modifier
                        .semantics { contentDescription = title }
                        .clickable(
                            interactionSource = interaction,
                            indication = null, // 涟漪让位给果冻缩放（与底栏同款纪律）
                            onClick = onClick,
                        )
                } else {
                    Modifier
                }
            )
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            color = MaterialTheme.colorScheme.primaryContainer,
            shape = MaterialTheme.shapes.medium,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier
                    .padding(8.dp)
                    .size(22.dp),
            )
        }
        Spacer(Modifier.size(12.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.weight(1f),
        )
        badge?.invoke()
    }
}
