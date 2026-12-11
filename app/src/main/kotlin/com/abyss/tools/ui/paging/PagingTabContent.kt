package com.abyss.tools.ui.paging

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.abyss.tools.MpkgOpenAssociation
import com.abyss.tools.ServiceRegistry
import com.abyss.tools.core.common.AppInfo
import com.abyss.tools.core.common.Capability
import com.abyss.tools.core.common.PrivilegeSnapshot
import com.abyss.tools.core.common.ToolCatalog
import com.abyss.tools.core.common.diagnostics.DiagnosticsLog
import com.abyss.tools.core.shell.EffectStateStore
import com.abyss.tools.core.shell.ShizukuStatus
import com.abyss.tools.core.shell.humanMessage
import com.abyss.tools.feature.appmgr.AppDetailScreen
import com.abyss.tools.feature.appmgr.AppManagerScreen
import com.abyss.tools.feature.backup.BackupScreen
import com.abyss.tools.feature.battery.BatteryDoctorScreen
import com.abyss.tools.feature.battery.TelemetryScreen
import com.abyss.tools.feature.blueprint.BlueprintScreen
import com.abyss.tools.feature.blueprint.BlueprintTab
import com.abyss.tools.feature.dashboard.DashboardScreen
import com.abyss.tools.feature.dashboard.EffectOverview
import com.abyss.tools.feature.dashboard.ShizukuUi
import com.abyss.tools.feature.disguise.BatterySpoofScreen
import com.abyss.tools.feature.disguise.LocationSpoofScreen
import com.abyss.tools.feature.disguise.ModelSpoofScreen
import com.abyss.tools.feature.disguise.ProviderProbeScreen
import com.abyss.tools.feature.disguise.SignalSpoofScreen
import com.abyss.tools.feature.downloader.DownloaderScreen
import com.abyss.tools.feature.guard.GuardScreen
import com.abyss.tools.feature.island.IslandScreen
import com.abyss.tools.feature.media.MediaLabScreen
import com.abyss.tools.feature.navhub.NavHubScreen
import com.abyss.tools.feature.navhub.ToolScreen
import com.abyss.tools.feature.netaudit.NetAuditScreen
import com.abyss.tools.feature.plugins.PluginDetailScreen
import com.abyss.tools.feature.plugins.PluginHubScreen
import com.abyss.tools.feature.privacyguard.PrivacyGuardScreen
import com.abyss.tools.feature.qrcraft.QrCraftScreen
import com.abyss.tools.feature.sandbox.SandboxScreen
import com.abyss.tools.feature.scriptlab.ScriptLabScreen
import com.abyss.tools.feature.settings.AppearanceDetailScreen
import com.abyss.tools.feature.settings.MpkgScanScreen
import com.abyss.tools.feature.settings.SettingsRepository
import com.abyss.tools.feature.settings.SettingsScreen
import com.abyss.tools.feature.settings.SettingsSectionScreen
import com.abyss.tools.feature.settings.SettingsSections
import com.abyss.tools.feature.shizukukit.ShizukuKitScreen
import com.abyss.tools.feature.syspower.DeviceAdminScreen
import com.abyss.tools.feature.syspower.ScenarioScreen
import com.abyss.tools.feature.syspower.SysControlScreen
import com.abyss.tools.feature.terminal.TerminalScreen
import com.abyss.tools.feature.wallpaper.WallpaperScreen
import com.abyss.tools.feature.widgets.WidgetStudioScreen
import com.abyss.tools.ui.AbyssBackStack
import com.abyss.tools.ui.NavAction
import com.abyss.tools.ui.Screen
import com.abyss.tools.ui.stateKey

/**
 * 过渡壳依赖快照（N-UI-004 §5.4）：MainActivity 主 composition 每次重组
 * 重建并推入 PagingShellController（快照值，非对象共享 —— 与 BackdropBridge
 * 同纪律：跨 composition 只传值不传生命周期）。
 */
class PagingShellDeps(
    val shizukuStatus: ShizukuStatus,
    val onRequestShizukuPermission: () -> Unit,
    val onOpenShizuku: () -> Unit,
    val onReopenOnboarding: () -> Unit,
    val privilegeSnapshot: PrivilegeSnapshot,
    val onOpenCapability: (Capability) -> Unit,
    val glassEnabled: Boolean,
    val lensEnabled: Boolean,
    val motionEnabled: Boolean,
)

/**
 * tab 内容入口（ComposeTabFragment → AbyssTheme 内调用）：读壳控制器，
 * 未就绪 fail-closed 渲染空内容并记诊断（不猜、不闪退）。
 */
@Composable
fun PagingTabContentHost(tabIndex: Int) {
    val controller = PagingShellController.active
    val deps = controller?.deps
    if (controller == null || deps == null) {
        // 壳未挂载 / 依赖未推（窗口切换瞬态）：空内容 + 诊断（fail-closed）
        DiagnosticsLog.warn(
            DiagnosticsLog.Kind.GENERAL,
            subject = "paging-shell",
            message = "tab $tabIndex 内容请求时壳未就绪（controller=${controller != null}, deps=${deps != null}）",
        )
        Box(Modifier.fillMaxSize())
        return
    }
    PagingTabContent(tabIndex = tabIndex, controller = controller, deps = deps)
}

/**
 * 单 tab 内容（N-UI-004 FR-005/006/007）：本 tab 独立 AbyssBackStack 子栈 +
 * AnimatedContent 路由承载（N-ANIM-002 换页链路全直切：跨 tab 平移由
 * VP2 FlatPageTransformer 唯一承担，两套转场不同时可见触发）+
 * 屏幕路由镜像（旧壳 AbyssRoot 的 when 分支逐字对齐，参数改由依赖快照与
 * 本 tab 栈供给；26 个 feature 模块签名零改动，FR-023）。
 *
 * - stateKey 命名空间：`tab:{index}:{screen.stateKey()}`（§5.3，禁止跨
 *   tab 同键并存 / 双页预览 —— N-UI-003 0.4 三重 runtime 契约裁决）；
 * - 返回键（§6.3）：先出子栈 → 子栈见底且非 tab 0 → 回 tab 0 → 系统默认；
 * - 子栈深度 > 1 → 通知控制器关闭 VP2 横滑（FR-006 / §6.4）；
 * - 进程重建首帧按 NavAction.TAB 处理，不播放推入动画（§6.2，ADR-005 FR-003）。
 */
@Composable
fun PagingTabContent(
    tabIndex: Int,
    controller: PagingShellController,
    deps: PagingShellDeps,
) {
    val registry = ServiceRegistry
    val settings = registry.settings
    val appContext = LocalContext.current
    val backStack = remember(tabIndex, controller) { controller.stack(tabIndex) }
    if (backStack == null) {
        // 子栈缺失（壳未挂载 / 索引起界）：fail-closed 空内容 + 诊断，不猜不闪退
        DiagnosticsLog.warn(
            DiagnosticsLog.Kind.GENERAL,
            subject = "paging-shell",
            message = "tab $tabIndex 子栈缺失（fail-closed 渲染空页）",
        )
        Box(Modifier.fillMaxSize())
        return
    }
    val shizukuStatus = deps.shizukuStatus
    val privilegeSnapshot = deps.privilegeSnapshot
    val onOpenCapability = deps.onOpenCapability

    // 屏幕级状态保持：本 tab 独立 holder（Fragment SavedStateRegistry 归属；
    // §5.3 双层归属单一：栈只在 Activity Bundle，表单态只在这里）
    val stateHolder = rememberSaveableStateHolder()

    // 插件本机状态版本（旧壳同款，本 tab 作用域）
    var pluginStateVersion by remember { mutableStateOf(0) }
    val bumpPluginState = { pluginStateVersion += 1 }
    val installedPluginIds = remember(pluginStateVersion) {
        registry.pluginInstaller.installed().map { it.id }.toSet()
    }

    // U3 生效态四分类计数（旧壳同构，dashboard 零 shell 依赖）
    val effectEntries by EffectStateStore.entries.collectAsState()
    val effectOverview = remember(effectEntries) {
        effectEntries.values.groupingBy { it.outcome }.eachCount().let { byOutcome ->
            EffectOverview(
                applied = byOutcome[EffectStateStore.Outcome.APPLIED] ?: 0,
                reverted = byOutcome[EffectStateStore.Outcome.REVERTED] ?: 0,
                blocked = byOutcome[EffectStateStore.Outcome.BLOCKED] ?: 0,
                profileOnly = byOutcome[EffectStateStore.Outcome.PROFILE_ONLY] ?: 0,
            )
        }
    }

    // 恢复出的待重挂应用详情（一次性消费；key 不挂 pending 值 —— NB-15 同款纪律）
    LaunchedEffect(Unit) {
        val pkg = backStack.pendingAppDetailPackage ?: return@LaunchedEffect
        backStack.pendingAppDetailPackage = null
        val onAppManager = (backStack.current as? Screen.Tool)?.toolId == ToolCatalog.ID_APP_MANAGER
        if (!onAppManager) return@LaunchedEffect
        val app = registry.appInfoProvider.installedApps()
            .firstOrNull { it.packageName == pkg }
        if (app != null) backStack.push(Screen.AppManagerDetail(app))
    }

    // 返回键（§6.3）：子栈出栈 → 回 tab 0 → 系统默认；仅当前 tab 生效
    //（offscreen 页的 BackHandler 关门，多 tab 叠放不抢返回键）
    val isCurrentTab = controller.currentTabIndex == tabIndex
    BackHandler(enabled = isCurrentTab && (backStack.canPop || tabIndex != 0)) {
        if (backStack.canPop) {
            backStack.pop()
        } else {
            controller.selectTab(0, smooth = false)
        }
    }

    // 子栈深度 → VP2 横滑总闸（FR-006 / §6.4：详情页横滑禁用；
    // §6.4 降级矩阵：动效关闭档横滑同样关闭）
    val currentScreen = backStack.current
    LaunchedEffect(isCurrentTab, currentScreen, deps.motionEnabled) {
        if (isCurrentTab) {
            controller.onCurrentTabStateChanged(backStack.showBottomBar, deps.motionEnabled)
        }
    }

    // 内容底部让位（FR-018）：BNV 栏高（含 nav inset）+ IME inset + 呼吸位
    val barMetrics by BarInsetPolicy.metrics.collectAsState()
    val bottomClearance = with(LocalDensity.current) {
        (barMetrics.barHeightPx + barMetrics.imeInsetPx).toDp()
    } + BottomBreathingRoom

    // N-ANIM-002 FR-006①② / FR-007 双壳一致：过渡壳换页链路**全直切** ——
    // ① PUSH/POP 视差（it÷8 对 -it÷12）与 TAB 缩放 + 6dp 纵向位移档是
    // 「换页面很晃」的根因（症状②：flag 一旦开启即复发），全链路下线
    //（旧壳同批收口，两壳同一张动效分派表）；
    // ② 跨 tab 平移由 VP2 FlatPageTransformer（1:1 履带）唯一承担 ——
    // 本页 AnimatedContent 只承载同 tab 栈内路由，两套转场不得同时
    // 可见触发（N-UI-004 §7.5）；REDUCED 降级档语义重合（同为直切）。
    AnimatedContent(
        targetState = currentScreen,
        transitionSpec = {
            EnterTransition.None togetherWith ExitTransition.None
        },
        label = "paging-tab-$tabIndex",
    ) { screen ->
        stateHolder.SaveableStateProvider(key = "tab:${tabIndex}:${screen.stateKey()}") {
            PagingScreenRouter(
                screen = screen,
                controller = controller,
                deps = deps,
                backStack = backStack,
                registry = registry,
                settings = settings,
                appContext = appContext,
                shizukuStatus = shizukuStatus,
                privilegeSnapshot = privilegeSnapshot,
                onOpenCapability = onOpenCapability,
                bottomClearance = bottomClearance,
                effectOverview = effectOverview,
                pluginStateVersion = pluginStateVersion,
                bumpPluginState = bumpPluginState,
                installedPluginIds = installedPluginIds,
            )
        }
    }
}

/** tab 内容底部呼吸位（BNV 已按实测栏高让位，此处补旧壳同款净空语义）。 */
private val BottomBreathingRoom = 24.dp

/**
 * 屏幕路由（旧壳 AbyssRoot 路由镜像）：when 分支与 v0.11.83 逐字对齐，
 * `backStack` 指向本 tab 子栈；过渡壳专属差异（玻璃降级 backdrop=null，
 * §4.5 PAGING_BRIDGE 静态 tint）按 N-UI-004 裁决。此镜像随 ADR-018 终态
 * 回归整体删除（桥接层删除清单成员）。
 */
@Composable
private fun PagingScreenRouter(
    screen: Screen,
    controller: PagingShellController,
    deps: PagingShellDeps,
    backStack: AbyssBackStack,
    registry: ServiceRegistry,
    settings: SettingsRepository,
    appContext: Context,
    shizukuStatus: ShizukuStatus,
    privilegeSnapshot: PrivilegeSnapshot,
    onOpenCapability: (Capability) -> Unit,
    bottomClearance: Dp,
    effectOverview: EffectOverview,
    pluginStateVersion: Int,
    bumpPluginState: () -> Unit,
    installedPluginIds: Set<String>,
) {
    when (screen) {
        Screen.Dashboard -> DashboardScreen(
            // 过渡壳玻璃降级（§4.5）：页内玻璃全 Frosted（静态 tint，同 v0.8.0 收敛）
            backdrop = null,
            updateManager = registry.updateManager,
            onOpenTool = { backStack.push(Screen.Tool(it)) },
            bottomClearance = bottomClearance,
            quickToolIds = settings.quickToolIds,
            onQuickToolsChange = { settings.quickToolIds = it },
            autoCheckUpdates = settings.checkOnLaunch,
            shizukuUi = shizukuStatus.toShizukuUi(),
            installPermGranted = registry.installPermGranted(),
            snapshot = privilegeSnapshot,
            onOpenCapability = onOpenCapability,
            effectOverview = effectOverview,
            onOpenDiagnostics = {
                backStack.push(Screen.SettingsSection(SettingsSections.DIAGNOSTICS))
            },
        )

        Screen.NavHub -> NavHubScreen(
            bottomClearance = bottomClearance,
            onOpenTool = { backStack.push(Screen.Tool(it)) },
            snapshot = privilegeSnapshot,
        )

        Screen.Settings -> SettingsScreen(
            settings = registry.settings,
            onOpenSection = { backStack.push(Screen.SettingsSection(it)) },
            launcherIcons = registry.launcherIconGateway,
            bottomClearance = bottomClearance,
        )

        is Screen.SettingsSection -> SettingsSectionScreen(
            sectionId = screen.sectionId,
            settings = registry.settings,
            updateManager = registry.updateManager,
            versionName = AppInfo.VERSION_NAME,
            launcherIcons = registry.launcherIconGateway,
            onClearPluginCache = { registry.pluginInstaller.clearCache() },
            onRestartOnboarding = deps.onReopenOnboarding,
            sessionLog = registry.sessionLog,
            onUndoEvent = { eventId ->
                registry.undoCenter.undo(eventId).humanMessage()
            },
            onBack = { backStack.pop() },
            // N-BG-001 §3.2：动态背景仓储（系统壁纸桥一键启动消费；双壳同构）。
            backgroundRepository = registry.backgroundRepository,
            // N-UI-006：自定义壁纸状态注入（双壳同构，旧壳同款单点扇出）。
            wallpaper = controller.wallpaperController,
            onOpenAppearanceDetail = { pageId ->
                backStack.push(Screen.AppearanceDetail(pageId))
            },
        )

        // N-UI-005 · 外观三级详情页（设置 → 界面 → 详情，双壳同构）
        is Screen.AppearanceDetail -> AppearanceDetailScreen(
            pageId = screen.pageId,
            settings = registry.settings,
            launcherIcons = registry.launcherIconGateway,
            onBack = { backStack.pop() },
            // N-UI-006 · 自定义壁纸页注入（双壳同构；动态背景让位接线同旧壳）。
            wallpaper = controller.wallpaperController,
            staticBackgroundActive = settings.bgEnabled && settings.bgUri != null,
            dynamicBackgroundActive = controller.dynamicBackgroundActive,
            onYieldDynamicBackground = {
                registry.backgroundRepository.disable()
                    .onFailure { failure ->
                        DiagnosticsLog.warn(
                            DiagnosticsLog.Kind.GENERAL,
                            subject = "in-app-wallpaper",
                            message = "动态背景让位失败：${failure.javaClass.simpleName}",
                        )
                    }
            },
        )

        Screen.MpkgScan -> MpkgScanScreen(
            settings = registry.settings,
            repo = registry.backgroundRepository,
            mpkg = registry.mpkgExtractor,
            scanner = registry.mpkgScanner,
            store = registry.mpkgScanStore,
            wallpaper = controller.wallpaperController,
            applyOpenAssociation = { enabled ->
                MpkgOpenAssociation.apply(appContext, enabled)
            },
            onBack = { backStack.pop() },
        )

        Screen.PluginHub -> PluginHubScreen(
            repository = registry.pluginRepository,
            channelClient = registry.channelClient,
            installer = registry.pluginInstaller,
            onBack = null,
            onOpenPlugin = { backStack.push(Screen.PluginDetail(it)) },
            stateVersion = pluginStateVersion,
            onPluginsChanged = bumpPluginState,
            mirrorRouter = registry.mirrorRouter,
            mirrorPreference = settings.downloadMirror,
            onMirrorPreference = { settings.downloadMirror = it },
            title = "插件",
            agentRelease = registry.agentRelease,
        )

        is Screen.PluginDetail -> PluginDetailScreen(
            pluginId = screen.pluginId,
            repository = registry.pluginRepository,
            channelClient = registry.channelClient,
            installer = registry.pluginInstaller,
            backdrop = null,
            onBack = { backStack.pop() },
            onPluginsChanged = bumpPluginState,
            onEnterPlugin = if (screen.pluginId == "abyss-plugin-virus-guard") {
                { backStack.push(Screen.Tool(ToolCatalog.ID_ABYSS_GUARD)) }
            } else {
                null
            },
        )

        is Screen.AppManagerDetail -> AppDetailScreen(
            app = screen.app,
            provider = registry.appInfoProvider,
            gateway = registry.shellGateway,
            shizukuStatus = shizukuStatus,
            onRequestShizukuPermission = deps.onRequestShizukuPermission,
            onOpenShizuku = deps.onOpenShizuku,
            onBack = { backStack.pop() },
        )

        is Screen.Tool -> {
            // 门禁裁决 + 会话内粘性（NB-30 同款语义，镜像自旧壳）
            val gateTool = ToolCatalog.byId(screen.toolId)
            val allowedNow = privilegeSnapshot.allows(gateTool?.access?.required ?: emptySet())
            val gateKey = screen.stateKey()
            if (!screen.ungated && gateTool != null && allowedNow) {
                backStack.markGatePassed(gateKey)
            }
            val gateOpen = screen.ungated || gateTool == null || allowedNow ||
                backStack.isGatePassed(gateKey)
            if (gateTool != null && !gateOpen) {
                val anyModeUsable = gateTool.access.modes
                    .filterNot { Capability.SHIZUKU_SHELL in it.required }
                    .filterNot { it.deprecated }
                    .any { privilegeSnapshot.allows(it.required) }
                ToolScreen(
                    toolId = screen.toolId,
                    onOpenPlugin = { pluginId ->
                        if (pluginId.isBlank()) controller.selectTab(2, smooth = true)
                        else backStack.push(Screen.PluginDetail(pluginId))
                    },
                    onBack = { backStack.pop() },
                    snapshot = privilegeSnapshot,
                    onOpenCapability = onOpenCapability,
                    installedPluginIds = installedPluginIds,
                    onEnterUngated = if (anyModeUsable) {
                        { backStack.replace(Screen.Tool(screen.toolId, ungated = true)) }
                    } else {
                        null
                    },
                )
            } else when (screen.toolId) {
                ToolCatalog.ID_BATTERY_DISGUISE -> BatterySpoofScreen(
                    shizukuStatus = shizukuStatus,
                    gateway = registry.shellGateway,
                    settings = registry.disguiseSettings,
                    onRequestShizukuPermission = deps.onRequestShizukuPermission,
                    onOpenShizuku = deps.onOpenShizuku,
                    onBack = { backStack.pop() },
                    privilegeSnapshot = privilegeSnapshot,
                    onOpenCapability = onOpenCapability,
                )

                ToolCatalog.ID_MODEL_DISGUISE -> ModelSpoofScreen(
                    shizukuStatus = shizukuStatus,
                    gateway = registry.shellGateway,
                    settings = registry.disguiseSettings,
                    onRequestShizukuPermission = deps.onRequestShizukuPermission,
                    onOpenShizuku = deps.onOpenShizuku,
                    onBack = { backStack.pop() },
                    privilegeSnapshot = privilegeSnapshot,
                    onOpenCapability = onOpenCapability,
                )

                ToolCatalog.ID_SIGNAL_DISGUISE -> SignalSpoofScreen(
                    shizukuStatus = shizukuStatus,
                    gateway = registry.shellGateway,
                    settings = registry.disguiseSettings,
                    onRequestShizukuPermission = deps.onRequestShizukuPermission,
                    onOpenShizuku = deps.onOpenShizuku,
                    onBack = { backStack.pop() },
                    privilegeSnapshot = privilegeSnapshot,
                    onOpenCapability = onOpenCapability,
                )

                ToolCatalog.ID_LOCATION_DISGUISE -> LocationSpoofScreen(
                    shizukuStatus = shizukuStatus,
                    gateway = registry.shellGateway,
                    settings = registry.disguiseSettings,
                    onRequestShizukuPermission = deps.onRequestShizukuPermission,
                    onOpenShizuku = deps.onOpenShizuku,
                    onBack = { backStack.pop() },
                    privilegeSnapshot = privilegeSnapshot,
                    onOpenCapability = onOpenCapability,
                )

                ToolCatalog.ID_APP_MANAGER -> AppManagerScreen(
                    provider = registry.appInfoProvider,
                    gateway = registry.shellGateway,
                    shizukuStatus = shizukuStatus,
                    onRequestShizukuPermission = deps.onRequestShizukuPermission,
                    onOpenShizuku = deps.onOpenShizuku,
                    onBack = { backStack.pop() },
                    onOpenApp = { backStack.push(Screen.AppManagerDetail(it)) },
                )

                ToolCatalog.ID_SHIZUKU_KIT -> ShizukuKitScreen(
                    gateway = registry.shellGateway,
                    shizukuStatus = shizukuStatus,
                    onRequestShizukuPermission = deps.onRequestShizukuPermission,
                    onOpenShizuku = deps.onOpenShizuku,
                    onBack = { backStack.pop() },
                )

                ToolCatalog.ID_QR_CRAFT -> QrCraftScreen(
                    onBack = { backStack.pop() },
                )

                ToolCatalog.ID_TASK_BLUEPRINT -> BlueprintScreen(
                    gateway = registry.shellGateway,
                    shizukuStatus = shizukuStatus,
                    onRequestShizukuPermission = deps.onRequestShizukuPermission,
                    onOpenShizuku = deps.onOpenShizuku,
                    onBack = { backStack.pop() },
                )

                ToolCatalog.ID_AUTOMATION -> BlueprintScreen(
                    gateway = registry.shellGateway,
                    shizukuStatus = shizukuStatus,
                    onRequestShizukuPermission = deps.onRequestShizukuPermission,
                    onOpenShizuku = deps.onOpenShizuku,
                    onBack = { backStack.pop() },
                    initialTab = BlueprintTab.AUTOMATION,
                )

                ToolCatalog.ID_DYNAMIC_ISLAND -> IslandScreen(
                    onBack = { backStack.pop() },
                )

                // N-UI-006 回滚（用户指令「删掉自定义壁纸、恢复系统壁纸桥按钮」）：
                // 应用内壁纸功能页入口随壁纸分区重组回滚恢复（双壳同构）。
                ToolCatalog.ID_LIVE_WALLPAPER -> WallpaperScreen(
                    wallpaper = controller.wallpaperController,
                    staticBackgroundActive = settings.bgEnabled && settings.bgUri != null,
                    dynamicBackgroundActive = controller.dynamicBackgroundActive,
                    onYieldDynamicBackground = {
                        registry.backgroundRepository.disable()
                            .onFailure { failure ->
                                DiagnosticsLog.warn(
                                    DiagnosticsLog.Kind.GENERAL,
                                    subject = "in-app-wallpaper",
                                    message = "动态背景让位失败：${failure.javaClass.simpleName}",
                                )
                            }
                    },
                    onBack = { backStack.pop() },
                )

                ToolCatalog.ID_TERMINAL -> TerminalScreen(
                    shizukuStatus = shizukuStatus,
                    gateway = registry.shellGateway,
                    onRequestShizukuPermission = deps.onRequestShizukuPermission,
                    onOpenShizuku = deps.onOpenShizuku,
                    onBack = { backStack.pop() },
                )

                ToolCatalog.ID_SCRIPT_LAB -> ScriptLabScreen(
                    shizukuStatus = shizukuStatus,
                    gateway = registry.shellGateway,
                    onRequestShizukuPermission = deps.onRequestShizukuPermission,
                    onOpenShizuku = deps.onOpenShizuku,
                    scriptRepository = registry.scriptRepository,
                    sessionLog = registry.sessionLog,
                    onBack = { backStack.pop() },
                )

                ToolCatalog.ID_SANDBOX_SPACE, ToolCatalog.ID_DUAL_OPEN -> SandboxScreen(
                    shizukuStatus = shizukuStatus,
                    gateway = registry.shellGateway,
                    onRequestShizukuPermission = deps.onRequestShizukuPermission,
                    onOpenShizuku = deps.onOpenShizuku,
                    onBack = { backStack.pop() },
                )

                ToolCatalog.ID_MEDIA_LAB -> MediaLabScreen(
                    onBack = { backStack.pop() },
                )

                ToolCatalog.ID_NET_AUDIT -> NetAuditScreen(
                    shizukuStatus = shizukuStatus,
                    gateway = registry.shellGateway,
                    onBack = { backStack.pop() },
                )

                ToolCatalog.ID_DOWNLOADER -> DownloaderScreen(
                    onBack = { backStack.pop() },
                )

                ToolCatalog.ID_BACKUP -> BackupScreen(
                    onBack = { backStack.pop() },
                )

                ToolCatalog.ID_SYS_CONTROL -> SysControlScreen(
                    shizukuStatus = shizukuStatus,
                    gateway = registry.shellGateway,
                    onRequestShizukuPermission = deps.onRequestShizukuPermission,
                    onOpenShizuku = deps.onOpenShizuku,
                    onBack = { backStack.pop() },
                )

                ToolCatalog.ID_WIDGET_STUDIO -> WidgetStudioScreen(
                    onOpenTool = { backStack.push(Screen.Tool(it)) },
                    onBack = { backStack.pop() },
                )

                ToolCatalog.ID_PRIVACY_GUARD -> PrivacyGuardScreen(
                    gateway = registry.shellGateway,
                    shizukuStatus = shizukuStatus,
                    onRequestShizukuPermission = deps.onRequestShizukuPermission,
                    onOpenShizuku = deps.onOpenShizuku,
                    onBack = { backStack.pop() },
                    secureScreen = settings.secureScreen,
                    onSecureScreenChange = { settings.secureScreen = it },
                    privilegeSnapshot = privilegeSnapshot,
                    onOpenCapability = onOpenCapability,
                )

                ToolCatalog.ID_BATTERY_DOCTOR -> BatteryDoctorScreen(
                    gateway = registry.shellGateway,
                    shizukuStatus = shizukuStatus,
                    onRequestShizukuPermission = deps.onRequestShizukuPermission,
                    onOpenShizuku = deps.onOpenShizuku,
                    onBack = { backStack.pop() },
                    privilegeSnapshot = privilegeSnapshot,
                    onOpenCapability = onOpenCapability,
                )

                ToolCatalog.ID_DEVICE_ADMIN -> DeviceAdminScreen(
                    gateway = registry.devicePolicyGateway,
                    snapshot = privilegeSnapshot,
                    onOpenCapability = onOpenCapability,
                    onBack = { backStack.pop() },
                )

                ToolCatalog.ID_ABYSS_GUARD -> GuardScreen(
                    gateway = registry.shellGateway,
                    shizukuStatus = shizukuStatus,
                    settings = registry.guardSettings,
                    onRequestShizukuPermission = deps.onRequestShizukuPermission,
                    onOpenShizuku = deps.onOpenShizuku,
                    onBack = { backStack.pop() },
                )

                ToolCatalog.ID_VIRUS_GUARD -> {
                    if ("abyss-plugin-virus-guard" in installedPluginIds) {
                        GuardScreen(
                            gateway = registry.shellGateway,
                            shizukuStatus = shizukuStatus,
                            settings = registry.guardSettings,
                            onRequestShizukuPermission = deps.onRequestShizukuPermission,
                            onOpenShizuku = deps.onOpenShizuku,
                            onBack = { backStack.pop() },
                        )
                    } else {
                        ToolScreen(
                            toolId = screen.toolId,
                            onOpenPlugin = { pluginId ->
                                backStack.push(Screen.PluginDetail(pluginId))
                            },
                            onBack = { backStack.pop() },
                            installedPluginIds = installedPluginIds,
                        )
                    }
                }

                ToolCatalog.ID_PROVIDER_PROBE -> ProviderProbeScreen(
                    shizukuStatus = shizukuStatus,
                    onBack = { backStack.pop() },
                )

                ToolCatalog.ID_SCENARIO_ENGINE -> ScenarioScreen(
                    shizukuStatus = shizukuStatus,
                    gateway = registry.shellGateway,
                    onRequestShizukuPermission = deps.onRequestShizukuPermission,
                    onOpenShizuku = deps.onOpenShizuku,
                    onBack = { backStack.pop() },
                )

                ToolCatalog.ID_TELEMETRY -> TelemetryScreen(
                    onBack = { backStack.pop() },
                )

                else -> ToolScreen(
                    toolId = screen.toolId,
                    onOpenPlugin = { pluginId ->
                        if (pluginId.isBlank()) {
                            // FEAT-034 AC-007 同款：全 app 只有一个插件中心深度
                            controller.selectTab(2, smooth = true)
                        } else {
                            backStack.push(Screen.PluginDetail(pluginId))
                        }
                    },
                    onBack = { backStack.pop() },
                    installedPluginIds = installedPluginIds,
                    onEnterPlugin = if (screen.toolId == ToolCatalog.ID_VIRUS_GUARD) {
                        { backStack.push(Screen.Tool(ToolCatalog.ID_ABYSS_GUARD)) }
                    } else {
                        null
                    },
                )
            }
        }
    }
}

/** core:shell 状态 → 仪表盘徽章语义（旧壳同款映射，私有镜像）。 */
private fun ShizukuStatus.toShizukuUi(): ShizukuUi = when (val s = this) {
    ShizukuStatus.NotRunning -> ShizukuUi.NotRunning
    is ShizukuStatus.Running ->
        if (s.authorized) ShizukuUi.Authorized else ShizukuUi.RunningUnauthorized
}
