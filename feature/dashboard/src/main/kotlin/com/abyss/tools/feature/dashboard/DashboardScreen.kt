package com.abyss.tools.feature.dashboard

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt
import com.abyss.tools.core.common.AppInfo
import com.abyss.tools.core.common.Capability
import com.abyss.tools.core.common.PrivilegeSnapshot
import com.abyss.tools.core.common.QuickToolsPrefs
import com.abyss.tools.core.common.ToolCatalog
import com.abyss.tools.core.update.UpdateCheckResult
import com.abyss.tools.core.update.UpdateManager
import com.abyss.tools.core.designsystem.component.AbyssIcons
import com.abyss.tools.core.designsystem.component.AbyssLoadingIndicator
import com.abyss.tools.core.designsystem.component.ChipTone
import com.abyss.tools.core.designsystem.component.EffectBadgeTone
import com.abyss.tools.core.designsystem.component.badgeIcon
import com.abyss.tools.core.designsystem.component.GatedToolCard
import com.abyss.tools.core.designsystem.component.LabeledStatusChip
import com.abyss.tools.core.designsystem.component.PermissionManagementCard
import com.abyss.tools.core.designsystem.component.SectionHeader
import com.abyss.tools.core.designsystem.component.entranceStagger
import com.abyss.tools.core.designsystem.component.rememberReducedMotion
import com.abyss.tools.core.designsystem.component.rememberSheetHideExit
import com.abyss.tools.core.designsystem.glass.AbyssGlassSurface
import com.kyant.backdrop.Backdrop
import kotlinx.coroutines.launch

/**
 * 仪表盘 —— 主界面第一 tab（N-UI-003 四段式信息架构）：
 * 页面头（仅标题）→ 权限管理 → 版本更新 → 快捷工具（可自定义）。
 *
 * R07：统计卡 / 插件生态入口 / 框架路线图下线（插件入口统一底部「插件」
 * tab；仪表盘不再拉插件索引 —— 省一次首页网络请求）；R10：标题旁版本号
 * chip 与副标题下线（版本语义保留在版本更新卡与设置页关于区，CORE-002
 * `AppInfo` 单一事实源零改动）。
 */

/** Shizuku 徽章语义（app 壳从 core:shell 状态映射，避免 dashboard 依赖 Shizuku AAR）。 */
sealed interface ShizukuUi {
    data object NotRunning : ShizukuUi
    data object RunningUnauthorized : ShizukuUi
    data object Authorized : ShizukuUi
}

/**
 * 仪表盘更新卡片状态（app 不直接消费 UpdateCheckResult，映射到此）。
 */
internal sealed interface UpdateUi {
    data object Idle : UpdateUi
    data object Checking : UpdateUi
    data object UpToDate : UpdateUi
    data class Available(
        val version: String,
        val notes: String?,
        val patchApplicable: Boolean,
    ) : UpdateUi

    data class Failed(val message: String) : UpdateUi
}

/**
 * 生效态四分类计数（U3，M3E 改版 §6.1「生效态概览」）：app 壳从
 * core:shell EffectStateStore 映射传入 —— dashboard 零 shell 依赖
 * （与 ShizukuUi 的「app 壳映射」模式同构）。null = 不渲染（旧调用零破坏）。
 */
data class EffectOverview(
    val applied: Int,
    val reverted: Int,
    val blocked: Int,
    val profileOnly: Int,
) {
    /** 登记总数（空态判定：全 0 不渲染概览行）。 */
    val total: Int get() = applied + reverted + blocked + profileOnly
}

@Composable
fun DashboardScreen(
    backdrop: Backdrop?,
    updateManager: UpdateManager,
    onOpenTool: (String) -> Unit,
    bottomClearance: Dp,
    /** N-UI-003 R08：快捷工具有序 id 列表（abyss_settings 单一事实源，读时已归一化）。 */
    quickToolIds: List<String>,
    /** R08：编辑面板退出时一次性回写（读写均经 SettingsRepository）。 */
    onQuickToolsChange: (List<String>) -> Unit,
    autoCheckUpdates: Boolean = false,
    shizukuUi: ShizukuUi = ShizukuUi.NotRunning,
    installPermGranted: Boolean = false,
    /** ARC-011 / FEAT-038：权限能力快照；null = 旧调用（退回两枚圆点，零破坏）。 */
    snapshot: PrivilegeSnapshot? = null,
    /** 「去授权」统一落点（能力 → 系统页 / 请求）。 */
    onOpenCapability: (Capability) -> Unit = {},
    /** U3：生效态四分类计数；null = 不渲染概览行（旧调用零破坏）。 */
    effectOverview: EffectOverview? = null,
    /** U3 收口（M3E 改版 §6.1）：概览格点击 → 诊断中心（真实导航，非死点击）。 */
    onOpenDiagnostics: () -> Unit = {},
) {
    val scope = rememberCoroutineScope()

    // ── N-UI-003 R08：快捷工具数据源 = 偏好归一化结果（QUICK_TOOL_IDS
    // 降级为「默认表」，不再是唯一数据源）；count / key 全部由列表推导
    //（FEAT-039 FR-007 纪律不变）。
    val quickTools = remember(quickToolIds) { quickToolIds.mapNotNull(ToolCatalog::byId) }
    val quickRows = remember(quickTools) { quickTools.chunked(2) }

    // R08 编辑态：工作副本在打开时重置为当前已存值，退出（完成 / 侧滑
    // 关闭）才一次性落盘 —— 编辑中的增删 / 排序只动内存态，避免每步 IO。
    var editing by remember { mutableStateOf(false) }
    var draftIds by remember { mutableStateOf(quickToolIds) }

    // ── 更新检查 ─────────────────────────────────────────────────────
    var updateUi by remember { mutableStateOf<UpdateUi>(UpdateUi.Idle) }
    val checkUpdate: () -> Unit = {
        if (updateUi !is UpdateUi.Checking) {
            updateUi = UpdateUi.Checking
            scope.launch {
                val result = updateManager.checkForUpdate(AppInfo.version)
                updateUi = when (result) {
                    is UpdateCheckResult.UpToDate -> UpdateUi.UpToDate
                    is UpdateCheckResult.Available -> UpdateUi.Available(
                        version = result.manifest.versionName,
                        notes = result.manifest.notes,
                        patchApplicable = result.patchApplicable,
                    )

                    is UpdateCheckResult.Failed -> UpdateUi.Failed(
                        result.error.message ?: result.error.javaClass.simpleName
                    )
                }
                // N-UPD-004 v3（v0.12.20）· 实验下线裁决：检查到新版本后的
                // WiFi 闲时预热（prefetchBest）随实验链移除 —— 回退 v0.11.49
                // 基线行为（用户点击「下载并安装」才发生下载，零后台流量）。
            }
        }
    }

    // ── 启动时自动检查（设置页开关接线）──────────────────────────────
    LaunchedEffect(autoCheckUpdates) {
        if (autoCheckUpdates && updateUi is UpdateUi.Idle) checkUpdate()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
    ) {
        // ── 页面头（N-UI-003 R10：仅标题 —— 版本号 chip 与副标题下线，
        // 版本语义保留在版本更新卡 / 设置页关于区，AppInfo 零改动）。──
        Column(Modifier.statusBarsPadding().padding(horizontal = 20.dp)) {
            Spacer(Modifier.size(10.dp))
            Text(
                text = "深渊工具",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                // N-UI-002 FR-003：标题显式取色（onSurface）
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.size(10.dp))
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                start = 20.dp,
                end = 20.dp,
                bottom = bottomClearance,
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // ── 区块一 · 权限管理（N-UI-003 R06：原档位头卡 + 权限中心
            // 合并为单卡；档位是能力的派生展示标签，首屏不再呈现档位 /
            // 能力条 / 升级话术 —— 档位模型 D3 裁决全保留）。快照为 null
            // 的旧调用退回 v0.10.1 的两枚圆点（预览 / 旧测试零破坏）。
            item {
                Box(Modifier.fillMaxWidth().entranceStagger(0)) {
                    if (snapshot == null) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            val (shizukuLabel, shizukuTone) = when (shizukuUi) {
                                ShizukuUi.Authorized -> "Shizuku · 已授权" to ChipTone.OK
                                ShizukuUi.RunningUnauthorized -> "Shizuku · 未授权" to ChipTone.WARN
                                ShizukuUi.NotRunning -> "Shizuku · 未运行" to ChipTone.NEUTRAL
                            }
                            // 审查修正 0.7：旧调用回退分支的圆点只进 contentDescription，
                            // 肉眼不可见 —— 换 LabeledStatusChip 回补可见文字。
                            LabeledStatusChip(text = shizukuLabel, tone = shizukuTone)
                            LabeledStatusChip(
                                text = if (installPermGranted) "安装未知应用 · 已允许" else "安装未知应用 · 未允许",
                                tone = if (installPermGranted) ChipTone.OK else ChipTone.WARN,
                            )
                        }
                    } else {
                        Column {
                            PermissionManagementCard(
                                snapshot = snapshot,
                                onOpenCapability = onOpenCapability,
                            )
                            // U3（M3E 改版 §6.1）：生效态概览行 —— 诊断中心入口
                            // 保留；空态（全 0）不渲染，避免首次启动多一行无信息卡。
                            if (effectOverview != null && effectOverview.total > 0) {
                                Spacer(Modifier.size(10.dp))
                                EffectOverviewRow(
                                    overview = effectOverview,
                                    onOpenDiagnostics = onOpenDiagnostics,
                                )
                            }
                        }
                    }
                }
            }

            // ── 区块二 · 版本更新（原样保留，含渠道文案与检查更新按钮）──
            item {
                Box(Modifier.fillMaxWidth().entranceStagger(1)) {
                    UpdateCard(
                        backdrop = backdrop,
                        updateUi = updateUi,
                        onCheck = checkUpdate,
                    )
                }
            }

            // ── 区块三 · 快捷工具（N-UI-003 R08：可自定义）────────────
            item {
                SectionHeader(
                    title = "快捷工具",
                    trailing = {
                        TextButton(
                            onClick = {
                                draftIds = quickToolIds
                                editing = true
                            },
                        ) {
                            Text("自定义")
                        }
                    },
                )
            }
            // R08 空态：未添加快捷工具（网格区不渲染）+ 恢复默认；
            // 显隐走 fast 档小幅过渡（R09），reduced motion 直切。
            item {
                val reducedMotion = rememberReducedMotion()
                AnimatedVisibility(
                    visible = quickTools.isEmpty(),
                    enter = if (reducedMotion) EnterTransition.None
                    else fadeIn(MaterialTheme.motionScheme.fastEffectsSpec<Float>()) +
                        expandVertically(
                            MaterialTheme.motionScheme
                                .fastSpatialSpec<androidx.compose.ui.unit.IntSize>(),
                        ),
                    exit = if (reducedMotion) ExitTransition.None
                    else fadeOut(MaterialTheme.motionScheme.fastEffectsSpec<Float>()) +
                        shrinkVertically(
                            MaterialTheme.motionScheme
                                .fastSpatialSpec<androidx.compose.ui.unit.IntSize>(),
                        ),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.large)
                            .background(MaterialTheme.colorScheme.surfaceContainerLow)
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "未添加快捷工具",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = { onQuickToolsChange(QuickToolsPrefs.DEFAULT) },
                        ) {
                            Text("恢复默认")
                        }
                    }
                }
            }
            // ARC-012 §7.4：行内两列、间距 12dp；卡片数量由偏好归一化结果
            // 推导（FEAT-039 FR-007 单一数据源纪律延续），奇数尾行不补空卡。
            items(
                count = quickRows.size,
                key = { row -> "quick-row-" + quickRows[row].joinToString("-") { it.id } },
            ) { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    quickRows[row].forEachIndexed { col, tool ->
                        Box(
                            Modifier
                                .weight(1f)
                                .entranceStagger(3 + row * 2 + col),
                        ) {
                            // 锁定 / 解锁由同一份快照裁决；点击统一交给
                            // onOpenTool（AbyssRoot 裁决：门禁说明页 / 真实页）
                            GatedToolCard(
                                tool = tool,
                                snapshot = snapshot,
                                onOpen = { onOpenTool(tool.id) },
                            )
                        }
                    }
                }
            }
        }
    }

    // ── N-UI-003 R08：自定义编辑面板（退出即落盘）────────────────────
    if (editing) {
        QuickToolsEditSheet(
            draft = draftIds,
            onChange = { draftIds = it },
            onRestoreDefault = { draftIds = QuickToolsPrefs.DEFAULT },
            onDone = {
                onQuickToolsChange(draftIds)
                editing = false
            },
        )
    }
}

/** 编辑面板行高（固定值：拖拽排序的位移 → 目标档换算基准）。 */
private val EditRowHeight = 52.dp

/**
 * 快捷工具编辑面板（N-UI-003 R08 §7.2；R12 v2）：上半「已选」（长按拖拽排序 +
 * 工具图标 + 移除），下半「添加」（按 [com.abyss.tools.core.common.ToolCategory]
 * 分组 FilterChip 流式排布，满 [QuickToolsPrefs.MAX] 停用），底部「恢复默认 / 完成」。
 *
 *  - 落盘时机：仅「完成」/ 侧滑关闭（onDismissRequest）时一次性回写，
 *    编辑中的顺序变更即时写内存 state，避免每步 IO；
 *  - 空态：已选区显示「未添加快捷工具」；
 *  - 满额纪律：候选满 8 条后未选项停用（选中态可反向取消）；
 *  - 门禁语义零改动：编辑的只是 id 清单，`GatedToolCard` 的锁标 /
 *    未授权点击裁决仍在网格渲染层；
 *  - R12：拖拽反馈补 draw-phase 缩放（拖动全程零重组纪律不变），
 *    已选计数直读上限（N / 8），添加区整行 Checkbox 改芯片（同屏候选翻倍，
 *    存储契约 / 归一化 / 满额纪律零变更）。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun QuickToolsEditSheet(
    draft: List<String>,
    onChange: (List<String>) -> Unit,
    onRestoreDefault: () -> Unit,
    onDone: () -> Unit,
) {
    val sheetState = androidx.compose.material3.rememberModalBottomSheetState()
    // 平滑退场（过渡动画优化）：完成先播 M3 隐场动画再落盘 —— 弹层不再
    // 瞬移消失（侧滑 / scrim 路径 ModalBottomSheet 内部本就先 hide 再回调）。
    val exitSheet = rememberSheetHideExit(sheetState, onDone)
    val rowHeightPx = with(LocalDensity.current) { EditRowHeight.toPx() }
    // 拖拽排序：draggingIndex = 当前拖拽行（-1 = 无）；dragOffset 仅在
    // graphicsLayer（draw 阶段）消费 —— 拖动全程零重组。
    var draggingIndex by remember { mutableStateOf(-1) }
    var dragOffset by remember { mutableFloatStateOf(0f) }

    ModalBottomSheet(
        onDismissRequest = onDone,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
        ) {
            Text(
                text = "自定义快捷工具",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.size(4.dp))
            Text(
                text = "长按拖动排序 · 上限 ${QuickToolsPrefs.MAX} 个",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.size(10.dp))

            // ── 已选 ──────────────────────────────────────────────
            Text(
                text = "已选 ${draft.size} / ${QuickToolsPrefs.MAX}",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.size(4.dp))
            if (draft.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.medium)
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .padding(vertical = 20.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "未添加快捷工具",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                draft.forEachIndexed { index, id ->
                    val tool = ToolCatalog.byId(id) ?: return@forEachIndexed
                    val dragging = draggingIndex == index
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(EditRowHeight)
                            .clip(MaterialTheme.shapes.medium)
                            .background(
                                if (dragging) {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerLow
                                },
                            )
                            .zIndex(if (dragging) 1f else 0f)
                            .graphicsLayer {
                                // draw 阶段读拖拽偏移：拖动全程零重组；
                                // R12 补缩放反馈（底色抬升 + 轻微放大）
                                if (dragging) {
                                    translationY = dragOffset
                                    scaleX = 1.03f
                                    scaleY = 1.03f
                                }
                            }
                            .pointerInput(draft) {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = {
                                        draggingIndex = index
                                        dragOffset = 0f
                                    },
                                    onDrag = { change, amount ->
                                        change.consume()
                                        dragOffset += amount.y
                                    },
                                    onDragEnd = {
                                        // 位移 → 目标档（固定行高换算），
                                        // 钳制在合法域内 —— 停在哪落哪。
                                        val target = (index + (dragOffset / rowHeightPx).roundToInt())
                                            .coerceIn(0, draft.lastIndex)
                                        if (target != index) {
                                            onChange(
                                                draft.toMutableList().apply { add(target, removeAt(index)) },
                                            )
                                        }
                                        draggingIndex = -1
                                        dragOffset = 0f
                                    },
                                    onDragCancel = {
                                        draggingIndex = -1
                                        dragOffset = 0f
                                    },
                                )
                            }
                            .padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        // 拖拽把手（≡）：长按任意位置即可拖动
                        Text(
                            text = "≡",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.size(8.dp))
                        // R12：与 GatedToolCard 同源的工具图标（扫视可辨）
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(MaterialTheme.shapes.small)
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = AbyssIcons.icon(tool.iconKey),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        Spacer(Modifier.size(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = tool.title,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                            )
                            Text(
                                text = tool.status.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(onClick = { onChange(draft - id) }) {
                            Text("移除")
                        }
                    }
                    Spacer(Modifier.size(4.dp))
                }
            }

            Spacer(Modifier.size(8.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(Modifier.size(8.dp))

            // ── 添加（按 ToolCategory 分组芯片，R12 v2）──────────────
            val full = draft.size >= QuickToolsPrefs.MAX
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "添加",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                if (full) {
                    Text(
                        text = "已满",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline,
                    )
                }
            }
            Spacer(Modifier.size(2.dp))
            ToolCatalog.tools.groupBy { it.category }.forEach { (category, tools) ->
                Text(
                    text = category.title,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp, bottom = 2.dp),
                )
                // R12：整行 Checkbox → FilterChip 流式排布（chip = 图标 + 标题；
                // label 颜色由组件托管供给，满 8 未选项停用语义不变）
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    tools.forEach { tool ->
                        val checked = tool.id in draft
                        FilterChip(
                            selected = checked,
                            enabled = checked || !full,
                            onClick = {
                                onChange(if (checked) draft - tool.id else draft + tool.id)
                            },
                            label = { Text(tool.title, maxLines = 1) },
                            leadingIcon = {
                                Icon(
                                    imageVector = AbyssIcons.icon(tool.iconKey),
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                        )
                    }
                }
            }

            // ── 底部：恢复默认 / 完成 ─────────────────────────────
            Spacer(Modifier.size(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(
                    onClick = onRestoreDefault,
                    enabled = draft != QuickToolsPrefs.DEFAULT,
                ) {
                    Text("恢复默认")
                }
                Spacer(Modifier.weight(1f))
                Button(onClick = exitSheet) {
                    Text("完成")
                }
            }
        }
    }
}

@Composable
private fun UpdateCard(
    backdrop: Backdrop?,
    updateUi: UpdateUi,
    onCheck: () -> Unit,
) {
    AbyssGlassSurface(
        backdrop = backdrop,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "版本更新",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    // N-UI-002 FR-003：标题显式取色（onSurface）
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                when (updateUi) {
                    is UpdateUi.Checking -> AbyssLoadingIndicator(
                        modifier = Modifier.size(18.dp),
                    )

                    is UpdateUi.UpToDate -> LabeledStatusChip("已是最新", ChipTone.OK)
                    is UpdateUi.Available -> LabeledStatusChip(
                        if (updateUi.patchApplicable) "增量可用" else "新版本",
                        ChipTone.WARN,
                    )

                    is UpdateUi.Failed -> LabeledStatusChip("检查失败", ChipTone.ERROR)
                    UpdateUi.Idle -> LabeledStatusChip("待检查", ChipTone.NEUTRAL)
                }
            }
            Spacer(Modifier.size(8.dp))
            val statusText = when (updateUi) {
                UpdateUi.Idle -> "渠道：Abyss-Tools-Release · version.json（GitHub Raw）"
                UpdateUi.Checking -> "正在读取发布仓清单…"
                UpdateUi.UpToDate -> "当前 v${AppInfo.VERSION_NAME} 已是通道最新"
                is UpdateUi.Available -> buildString {
                    append("发现 v")
                    append(updateUi.version)
                    append("：")
                    append(updateUi.notes ?: "（未附说明）")
                    append(" · ")
                    append(
                        if (updateUi.patchApplicable) "含增量补丁资产，将优先合成后安装"
                        else "本次为整包更新（通道暂无增量补丁资产）"
                    )
                }

                is UpdateUi.Failed -> "更新通道不可达：${updateUi.message}"
            }
            // N-UI-003 R09：三态文案切换小幅快速过渡（Crossfade + fast 档，
            // 零自写 tween）；reduced motion 直切。
            if (rememberReducedMotion()) {
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Crossfade(
                    targetState = statusText,
                    animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
                    label = "update-status",
                ) { text ->
                    Text(
                        text = text,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.size(12.dp))
            Button(onClick = onCheck, enabled = updateUi !is UpdateUi.Checking) {
                Text("检查更新")
            }
        }
    }
}

/**
 * 生效态概览行（U3，M3E 改版 §6.1）：四态计数紧跟权限管理卡 ——
 * 「● 已生效 12 ▲ 已回滚 1 ▣ 未就绪 3 ◇ 仅档案 2」。
 *
 * D-2 四通道冗余（色觉 / 灰度 / TalkBack 下均能区分）：
 *  - 颜色 role：APPLIED→primary / REVERTED→error / BLOCKED→outline /
 *    PROFILE_ONLY→tertiary（仅档案不是成功，不用主色绿系语义）；
 *  - 图标：check_circle / undo / lock / description（与 EffectBadge 同源）；
 *  - 数字 + 文案：状态词直接可见；
 *  - contentDescription：整行完整语义（不只朗读数字）。
 *
 * U3 收口（M3E 改版 §6.1）：每格可点 → 诊断中心（真实导航，非死点击）。
 */
@Composable
private fun EffectOverviewRow(overview: EffectOverview, onOpenDiagnostics: () -> Unit) {
    androidx.compose.material3.Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            EffectOverviewCell(
                icon = EffectBadgeTone.APPLIED.badgeIcon(),
                label = "已生效",
                count = overview.applied,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f),
                onClick = onOpenDiagnostics,
            )
            EffectOverviewCell(
                icon = EffectBadgeTone.REVERTED.badgeIcon(),
                label = "已回滚",
                count = overview.reverted,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.weight(1f),
                onClick = onOpenDiagnostics,
            )
            EffectOverviewCell(
                icon = EffectBadgeTone.BLOCKED.badgeIcon(),
                label = "未就绪",
                count = overview.blocked,
                color = MaterialTheme.colorScheme.outline,
                modifier = Modifier.weight(1f),
                onClick = onOpenDiagnostics,
            )
            EffectOverviewCell(
                icon = EffectBadgeTone.PROFILE_ONLY.badgeIcon(),
                label = "仅档案",
                count = overview.profileOnly,
                color = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.weight(1f),
                onClick = onOpenDiagnostics,
            )
        }
    }
}

@Composable
private fun EffectOverviewCell(
    icon: ImageVector,
    label: String,
    count: Int,
    color: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit = {},
) {
    Column(
        modifier = modifier
            .clip(MaterialTheme.shapes.small)
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = "$label $count 项，点开诊断中心" }
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = color, modifier = Modifier.size(18.dp))
        Text(
            text = count.toString(),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            // N-UI-002 FR-003：大数字显式取色（onSurface）
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
