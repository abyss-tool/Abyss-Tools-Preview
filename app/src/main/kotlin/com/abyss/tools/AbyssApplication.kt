package com.abyss.tools

import android.app.Application
import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import com.abyss.tools.core.common.AbyssChannels
import com.abyss.tools.core.common.AppInfo
import com.abyss.tools.core.common.CrashGuard
import com.abyss.tools.core.common.LauncherIcon
import com.abyss.tools.core.common.LauncherIconGateway
import com.abyss.tools.core.common.SemVer
import com.abyss.tools.core.common.diagnostics.DiagnosticsLog
import com.abyss.tools.core.common.diagnostics.DiagnosticExporter
import com.abyss.tools.core.plugin.DependencyResolver
import com.abyss.tools.core.plugin.PluginBroker
import com.abyss.tools.core.plugin.PluginChannelClient
import com.abyss.tools.core.plugin.PluginInstaller
import com.abyss.tools.core.plugin.PluginRepository
import com.abyss.tools.core.plugin.SessionGrantIssuer
import com.abyss.tools.core.shell.SessionActor
import com.abyss.tools.core.shell.SessionLog
import com.abyss.tools.core.shell.SessionOutcome
import com.abyss.tools.core.shell.SessionLogHub
import com.abyss.tools.core.shell.ShellGateway
import com.abyss.tools.core.shell.ShizukuMonitor
import com.abyss.tools.core.shell.ShizukuShellGateway
import com.abyss.tools.core.linuxruntime.LinuxPluginPackages
import com.abyss.tools.core.linuxruntime.LinuxRuntimeGateway
import com.abyss.tools.core.linuxruntime.PackageCallerTrust
import com.abyss.tools.core.plugin.CapabilityBinder
import com.abyss.tools.core.plugin.LinuxSessionRegistry
import com.abyss.tools.core.shell.ShizuposedProbe
import com.abyss.tools.core.shell.ShizuposedStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.abyss.tools.core.shell.UndoCenter
import com.abyss.tools.core.update.AgentReleaseManager
import com.abyss.tools.core.update.HttpTransport
import com.abyss.tools.core.update.MirrorRouter
import com.abyss.tools.core.update.MirroredTransport
import com.abyss.tools.core.update.OkHttpTransport
import com.abyss.tools.core.update.ScriptRepository
import com.abyss.tools.core.update.SignedHttpTransport
import com.abyss.tools.core.update.UpdateManager
import com.abyss.tools.core.update.signed
import com.abyss.tools.feature.appmgr.AppInfoProvider
import com.abyss.tools.feature.appmgr.PackageManagerProvider
import com.abyss.tools.feature.background.AndroidSystemWallpaperGateway
import com.abyss.tools.feature.background.BackgroundRepository
import com.abyss.tools.feature.background.MpkgScanStore
import com.abyss.tools.feature.background.MpkgScanner
import com.abyss.tools.feature.background.SystemWallpaperGateway
import com.abyss.tools.feature.battery.TelemetryDiagnostics
import com.abyss.tools.feature.battery.TelemetryHub
import com.abyss.tools.feature.blueprint.TriggerReceiver
import com.abyss.tools.feature.interactive.MpkgExtractor
import com.abyss.tools.feature.disguise.DisguiseSettings
import com.abyss.tools.feature.guard.GuardSettings
import com.abyss.tools.feature.settings.SettingsRepository
import com.abyss.tools.feature.syspower.AndroidDevicePolicyGateway
import com.abyss.tools.feature.syspower.DevicePolicyGateway
import com.abyss.tools.telemetry.DeviceTelemetrySampler
import com.abyss.tools.privilege.AbyssDeviceAdminReceiver
import com.abyss.tools.install.PackageInstallerApkGateway
import com.abyss.tools.install.PublisherSignatures
import com.abyss.tools.plugin.api.PluginContract
import com.abyss.tools.privilege.AndroidPrivilegeProbe
import com.abyss.tools.privilege.PrivilegeRepository
import java.io.File

/**
 * 手动 DI（框架期不引 Hilt —— 零代码生成依赖，KSP/kapt 面为零，
 * CI 编译面最小）。规模上来后迁移 Hilt 只改本文件。
 */
object ServiceRegistry {

    lateinit var settings: SettingsRepository
    lateinit var pluginRepository: PluginRepository
    lateinit var channelClient: PluginChannelClient
    lateinit var pluginInstaller: PluginInstaller
    lateinit var updateManager: UpdateManager

    /** 桌面图标三选一网关（FEAT-036，PackageManager 别名互斥启停实现）。 */
    lateinit var launcherIconGateway: LauncherIconGateway

    /** 深渊agent 直达下载（FEAT-037，Guru 发布仓通道 + 镜像链 + 网关安装）。 */
    lateinit var agentRelease: AgentReleaseManager

    /**
     * 镜像路由器（v0.7.0）：插件中心 / 设置页「测速」共享同一份探测缓存，
     * 所有下载经 [MirroredTransport] 按路由顺序自动择优 + 回退。
     */
    val mirrorRouter = MirrorRouter()

    /**
     * 伪装四件套 / 内置工具的系统级指令通道（Shizuku adb shell 上下文）。
     * v0.11.0：取 core:shell 的进程级共享实例（含并发闸门）—— 前台守护服务
     * 与 UI 页面共享同一闸门，防后台批量动作挤占交互命令。
     */
    val shellGateway: ShellGateway = ShizukuShellGateway.shared

    /** 伪装四件套的本地状态（用户上次的伪装配置）。 */
    lateinit var disguiseSettings: DisguiseSettings

    /** 深渊护盾（病毒拦截 / 锁机自救）的本地配置。 */
    lateinit var guardSettings: GuardSettings

    /** 应用管理器的已装应用数据源（PackageManager 实现，内存缓存）。 */
    lateinit var appInfoProvider: AppInfoProvider

    /**
     * 权限能力快照单一事实源（ARC-011，v0.10.2）：StateFlow 去重扇出，
     * 仪表盘 / 功能页 / 引导页 / 伪装模式卡全部消费同一份快照。
     */
    lateinit var privilegeRepository: PrivilegeRepository

    /**
     * N-DO-001（v0.10.19）：设备管理器面板的 DPM 网关 —— 官方
     * DevicePolicyManager 通道（与 Shizuku 无关），receiver 组件名由
     * 本仓装配（feature 模块不反向依赖 :app，手动 DI 同构 ShellGateway）。
     */
    lateinit var devicePolicyGateway: DevicePolicyGateway

    /**
     * 宿主 PluginBroker（ARC-104 §4）：主壳内部模块消费 Linux 底座的唯一入口
     * `getInternalSession()` —— 宿主自校验 + 能力收敛 + 60s 内部 grant + 审计分账；
     * 底座未装即 E_RUNTIME_UNAVAILABLE（UI 一键引导），绝不谎报可用。
     */
    lateinit var pluginBroker: PluginBroker
    lateinit var capabilityBinder: CapabilityBinder
    lateinit var linuxRuntime: LinuxRuntimeGateway
    lateinit var shizuposedProbe: ShizuposedProbe
    val shizuposedStatus = MutableStateFlow<ShizuposedStatus?>(null)
    private val runtimeScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** 主壳启动预热：加载插件索引并读取一次 Linux 运行环境状态。 */
    fun warmUpRuntime() {
        linuxRuntime.warmUp(runtimeScope)
    }

    /** 刷新 Linux 运行环境与 ShizuPosed 状态（插件中心进入 / 点击重试时调用）。 */
    fun refreshRuntimeEnvironment() {
        runtimeScope.launch {
            linuxRuntime.refresh()
            shizuposedStatus.value = withContext(Dispatchers.IO) { shizuposedProbe.probe() }
        }
    }

    /** 主壳进程退出：注销全部 grant 并断开与 Linux 插件的绑定。 */
    fun shutdownRuntime() {
        linuxRuntime.shutdown()
        runtimeScope.cancel()
    }

    /**
     * N-EXP-002（v0.12）：统一会话日志（filesDir/session/session-log.jsonl，
     * JSONL 只增不改；ActionRunner 终态经 [SessionLogHub] 全局入账）。
     */
    lateinit var sessionLog: SessionLog

    /** N-EXP-002：撤销中心（进程内 rollbackRef 注册表 + 读回断言编排）。 */
    lateinit var undoCenter: UndoCenter

    /**
     * N-SCR-001（v0.12）：签名脚本仓库（scripts/index.json 先验签再解析；
     * 默认不自动检查 —— ScriptLab「刷新仓库」显式触发）。
     */
    lateinit var scriptRepository: ScriptRepository

    // ── N-BG-001 §3.2（第 33 / 34 个模块）：动态背景族装配 ──────────────

    /** DC-014 动态背景清单单一事实源（AbyssRoot 双平面 / 设置页共享）。 */
    lateinit var backgroundRepository: BackgroundRepository

    /** N-BG-005：.mpkg 本地解包器（平台 ZipFile + MpkgContract 炸弹防护）。 */
    lateinit var mpkgExtractor: MpkgExtractor

    /** N-BG-004：通道 B 系统静态壁纸网关（只写 poster 静帧）。 */
    lateinit var systemWallpaperGateway: SystemWallpaperGateway

    /**
     * N-BG-009：全机扫描内核（三通道 / 去重 / 增量 / 可取消；
     * 纯用户发起前台协程，零 FGS 零后台任务）。
     */
    lateinit var mpkgScanner: MpkgScanner

    /**
     * N-BG-009：`abyss-mpkg-scan-v1` 本地索引仓储（发现层缓存，
     * 与 DC-014 清单严格分界 —— 不递增 revision、不进诊断导出）。
     */
    lateinit var mpkgScanStore: MpkgScanStore

    val ready: Boolean
        get() = ::settings.isInitialized

    fun init(context: Context) {
        val appContext = context.applicationContext
        appContextRef = appContext

        settings = SettingsRepository(appContext)
        disguiseSettings = DisguiseSettings(appContext)
        guardSettings = GuardSettings(appContext)
        appInfoProvider = PackageManagerProvider(appContext)

        // ── N-EXP-003 诊断日志（M1）：本地沙箱环形缓冲 + 滚动文件，零外传 ──
        DiagnosticsLog.attachLogDir(File(appContext.filesDir, "diag"))
        DiagnosticExporter.bind(DiagnosticsLog)

        // 传输层（v0.7.0）：镜像感知装饰器包住 OkHttp —— 更新检查 / 插件
        // 索引 / APK 与补丁下载全链路按「用户偏好 / 延迟实测」择优镜像，
        // 单镜像失败自动回退下一镜像（国内网络下载可用性的一揽子修复）。
        mirrorRouter.preferenceProvider = { settings.downloadMirror }
        // N-UPD-004 v3（v0.12.20）· 实验全量下线裁决：镜像健康分 + 竞速内置化
        // （MirrorHealthStore / raceEnabled / localRegion）随实验链移除 ——
        // 择镜回退 v0.11.49 基线（目录序 + probeCache 延迟升序 + 失败冷却），
        // 用户偏好镜像锁定行为与现状一致。
        val baseTransport: HttpTransport = MirroredTransport(OkHttpTransport(), mirrorRouter)

        // ── N-SEC-001 清单 detached 签名验签装饰器（M1 默认开启，fail-closed） ──
        // 版本清单 / 插件索引 / 插件补丁通道 三份清单均走 .minisig 验签；
        // APK 与补丁二进制不走 minisign（走 SHA-256 摘要 + Android 安装器签名校验）。
        val versionSigned = baseTransport.signed("version.json")
        val changelogSigned = baseTransport.signed("changelog.json")
        val pluginIndexSigned = baseTransport.signed("plugins.json")
        val pluginPatchSigned = baseTransport.signed("patches/index.json")

        // APK 安装网关（真实实现）：宿主自更新与 APK 插件共用同一条
        // PackageInstaller 通道（同签名门禁 + 用户确认页转发 + 结果广播等待）。
        val apkGateway = PackageInstallerApkGateway(appContext)

        // FEAT-036：桌面图标三选一（activity-alias 互斥启停）
        launcherIconGateway = PackageLauncherIconGateway(appContext)

        // ARC-011：权限能力探测 + 快照仓储（init 即探测一次，首帧不展示假态）
        privilegeRepository = PrivilegeRepository(AndroidPrivilegeProbe(appContext))

        // N-DO-001：设备管理器面板网关（官方 DPM 通道，receiver 组件名在此装配）
        devicePolicyGateway = AndroidDevicePolicyGateway(
            context = appContext,
            adminComponent = android.content.ComponentName(
                appContext,
                AbyssDeviceAdminReceiver::class.java,
            ),
        )

        // ── N-EXP-002 统一会话日志与撤销中心（M2）──────────────────────
        // ActionRunner 终态全局入账（与 EffectStateStore 的 object 登记簿同构）；
        // 读档失败不阻断启动（坏行已在 load 内跳过并计数，诊断中心可查）。
        sessionLog = SessionLog(file = File(appContext.filesDir, "session/session-log.jsonl"))
        runCatching { sessionLog.load() }
            .onFailure {
                DiagnosticsLog.warn(
                    DiagnosticsLog.Kind.GENERAL,
                    subject = "session-log",
                    message = "会话日志读档失败：${it.message ?: it.javaClass.simpleName}",
                )
            }
        undoCenter = UndoCenter(sessionLog)
        SessionLogHub.log = sessionLog

        // ── N-VIZ-001 本地遥测（M3）──────────────────────────────────────
        // 仅挂采样器与诊断出口（零作业：WorkManager 周期任务只有用户在
        // 「设备健康时间线」页开启开关后才 enqueue —— 冷启动零后台动作）。
        TelemetryHub.sampler = DeviceTelemetrySampler(appContext, shellGateway)
        TelemetryDiagnostics.sink = TelemetryDiagnostics { msg ->
            DiagnosticsLog.warn(
                DiagnosticsLog.Kind.GENERAL,
                subject = "telemetry",
                message = msg,
            )
        }

        // ── N-SCR-001 签名脚本仓库（M2）：.minisig 验签装饰器复用既有信任锚
        val scriptIndexSigned = baseTransport.signed("scripts/index.json")
        scriptRepository = ScriptRepository(scriptIndexSigned, AbyssChannels.SCRIPT_INDEX_JSON)

        // ARC-104 §4：宿主自消费通道 —— 宿主身份 = 自身包名 + 发布者指纹常量；
        // 审计走 DiagnosticsLog（PLUGIN_SESSION 分账，requesterId 为 subject）。
        // 中介与能力绑定共用同一个签发器：grant 的签发 / 吊销走同一本账
        val grantIssuer = SessionGrantIssuer()
        // 审计走 DiagnosticsLog（PLUGIN_SESSION 分账，requesterId 为 subject）
        // + N-EXP-002 统一会话日志（非 EffectState 来源的直挂通道）。
        pluginBroker = PluginBroker(
            resolver = DependencyResolver(hostAppVersion = AppInfo.version),
            grantIssuer = grantIssuer,
            hostPackage = appContext.packageName,
            hostSignerSha256 = PublisherSignatures.PINNED_SHA256,
            onAudit = { ev ->
                DiagnosticsLog.info(
                    DiagnosticsLog.Kind.PLUGIN_SESSION,
                    ev.requesterId,
                    "${ev.outcome} ${ev.capability} ${ev.sessionId}" +
                        (ev.baseVersion?.let { " base=$it" } ?: ""),
                )
                runCatching {
                    sessionLog.append(
                        sessionLog.newEvent(
                            actionId = "plugin.session.${ev.capability}",
                            toolId = "plugins",
                            outcome = if (ev.outcome.startsWith("DENIED")) {
                                SessionOutcome.BLOCKED
                            } else {
                                SessionOutcome.APPLIED
                            },
                            note = "${ev.outcome} ${ev.capability}（${ev.requesterId}）",
                            actor = SessionActor.USER,
                        ),
                    )
                }
            },
        )
        capabilityBinder = CapabilityBinder(
            resolver = DependencyResolver(hostAppVersion = AppInfo.version),
            grantIssuer = grantIssuer,
            trust = PackageCallerTrust(appContext, PublisherSignatures.PINNED_SHA256) { installedPluginVersions() },
        )
        linuxRuntime = LinuxRuntimeGateway(
            context = appContext,
            broker = pluginBroker,
            capabilityBinder = capabilityBinder,
            registry = LinuxSessionRegistry(grantIssuer),
            pluginPackage = LinuxPluginPackages.LINUX_PACKAGE,
            publisherSha256 = PublisherSignatures.PINNED_SHA256,
            hostPackage = appContext.packageName,
            hostSignerSha256 = PublisherSignatures.PINNED_SHA256,
            installedVersions = { installedPluginVersions() },
            indexLoader = { pluginRepository.fetchIndex().getOrNull() },
        )

        // FEAT-037：深渊agent 直达下载（Guru 发布仓 version.json 固定通道；
        // 走同一镜像感知 transport —— 下载资产自动吃 MirrorRouter 镜像链）
        agentRelease = AgentReleaseManager(
            transport = baseTransport,
            versionJsonUrl = AbyssChannels.AGENT_VERSION_JSON,
            cacheDir = File(appContext.filesDir, "agent"),
            apkGateway = apkGateway,
        )

        // N-BG-001 §3.2：动态背景族（清单 / 解包 / 系统壁纸桥）。
        backgroundRepository = BackgroundRepository(appContext)
        mpkgExtractor = MpkgExtractor(backgroundRepository)
        systemWallpaperGateway = AndroidSystemWallpaperGateway(appContext)

        // N-BG-009 §5.3/§5.4：.mpkg 发现层装配（filesDir/mpkg_scan/index.json；
        // 独立本地索引，非 DC-014 资产清单 —— 零清单写入）。
        mpkgScanStore = MpkgScanStore(File(appContext.filesDir, "mpkg_scan/index.json"))
        mpkgScanner = MpkgScanner(mpkgScanStore)

        // 插件域：索引（插件中心仓）+ 补丁通道 + 安装器
        pluginRepository = PluginRepository(pluginIndexSigned, AbyssChannels.PLUGIN_INDEX_JSON)
        channelClient = PluginChannelClient(pluginPatchSigned)
        pluginInstaller = PluginInstaller(
            pluginsRoot = File(appContext.filesDir, PluginContract.PLUGINS_DIR),
            transport = baseTransport,
            apkGateway = apkGateway,
        )

        // App 自身更新域：发布仓 version.json / changelog.json 固定读取点
        updateManager = UpdateManager(
            transport = baseTransport,
            versionSigned = versionSigned,
            changelogSigned = changelogSigned,
            versionJsonUrl = AbyssChannels.VERSION_JSON,
            cacheDir = File(appContext.filesDir, "updates"),
            changelogJsonUrl = AbyssChannels.CHANGELOG_JSON,
            // BUG-P1（补丁更新排查报告 §五·P1-2）：patches.json 读取点接线 ——
            // 跨版本补丁链回放自此可用（通道暂无资产时诚实回退整包）
            patchesJsonUrl = AbyssChannels.PATCHES_JSON,
            apkGateway = apkGateway,
        )
        // N-UPD-004 v3（v0.12.20）· 实验全量下线（用户指令：「下载速度还没
        // 之前快，恢复之前的下载方式，实验性内容直接不要了」）：加速链
        // AUTO 注入与 WiFi 预热条件安装器全量移除 —— 更新域回退 v0.11.49
        // 基线行为（逐份验签 + 单连接断点续传 + 整包缓存命中秒回）。
    }

    /**
     * 本机已装插件版本账本（PluginBroker.getInternalSession 的 installed 入参）。 */
    fun installedPluginVersions(): Map<String, SemVer> =
        runCatching {
            pluginInstaller.installed().mapNotNull { m ->
                SemVer.parse(m.version)?.let { m.id to it }
            }.toMap()
        }.getOrDefault(emptyMap())

    /** 「安装未知应用」授权态（新手引导 / 仪表盘徽章共用）。 */
    fun installPermGranted(): Boolean = runCatching {
        appContextRef?.packageManager?.canRequestPackageInstalls() ?: false
    }.getOrDefault(false)

    private var appContextRef: Context? = null
}

class AbyssApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // 崩溃防护网必须最先挂载（比任何服务初始化都早）：此后任何未捕获
        // 异常都会落盘 files/crash/last-crash.txt，设置页「诊断」可查看 ——
        // 侧载渠道无 Play 统计，闪退现场全靠本地取证（v0.7.0）。
        CrashGuard.install(filesDir)
        // Shizuku 变体接线（v0.8.5）：Sui（Root 集成形态）的 binder 必须经
        // Sui.init 显式挂载，且要先于一切 Shizuku API 调用 —— 官方 Shizuku /
        // Shevery / Shizuku+ 不需要，但也在此幂等探测一次。
        ShizukuMonitor.ensureInit(this)
        ServiceRegistry.init(this)
        ServiceRegistry.warmUpRuntime()

        // ── N-BP-002 事件触发动态注册（v0.10.25）──────────────────────────
        // 充电 / 电量 / 安装类广播属「非豁免隐式广播」：targetSdk ≥ 26 时清单
        // 静态注册收不到（Android 8.0 隐式广播限制），必须在进程存活时动态注册。
        // 豁免的开机 / 卸载仍走 manifest 静态接收。注册幂等，失败静默（绝不因
        // 触发器注册阻断启动）。
        runCatching { TriggerReceiver.register(this) }

        // ── FEAT-036 图标档位自愈 + N-ICON-002 旧档迁移（后台线程）──────
        // 档位扩容后老用户可能残留「两枚 alias 同时 enabled」（manifest 默认
        // 只对从未显式设置过的组件生效）。此处仅在数量异常时按偏好收敛，
        // 恰好一枚 = 零动作；失败静默，绝不因图标状态阻断启动。
        // N-ICON-002（2026-12-10）：UI 已精简为「少女」单档 —— 组件态仍停在
        // legacy 四档（少年/碧眼/绯眼/隐眼）的存量用户，启动即迁回默认档
        //（apply 互斥启停；隐匿态 current() 回退默认档，不误伤）。
        runCatching {
            val gateway = ServiceRegistry.launcherIconGateway
            val preferred = ServiceRegistry.settings.launcherIcon
            Thread({
                runCatching { gateway.reconcile(preferred) }
                runCatching {
                    if (!gateway.current().selectable) {
                        gateway.apply(LauncherIcon.DEFAULT)
                    }
                }
            }, "abyss-icon-reconcile").start()
        }

        // ── ARC-011 FR-008 快照刷新时机（全部不跨会话缓存）────────────
        // ① Shizuku binder 生死 / 授权结果 → 重算快照（监听器首调即同步一次）
        runCatching {
            ShizukuMonitor.addListener { ServiceRegistry.privilegeRepository.refresh() }
        }
        // ② 无障碍开关：Secure 设置变更即刷（系统设置里直接关闭也能实时降档）
        runCatching {
            contentResolver.registerContentObserver(
                Settings.Secure.getUriFor(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES),
                false,
                object : ContentObserver(Handler(Looper.getMainLooper())) {
                    override fun onChange(selfChange: Boolean) {
                        ServiceRegistry.privilegeRepository.refresh()
                    }
                },
            )
        }
        // ③ DeviceAdminReceiver.onEnabled/onDisabled 在 receiver 内直接刷新
        // ④ 安装未知应用 / 悬浮窗 / Dhizuku 授权页返回：MainActivity.onResume
    }

    override fun onTerminate() {
        ServiceRegistry.shutdownRuntime()
        super.onTerminate()
    }
}
