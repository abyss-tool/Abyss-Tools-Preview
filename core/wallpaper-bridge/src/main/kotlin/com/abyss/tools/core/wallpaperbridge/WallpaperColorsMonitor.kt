package com.abyss.tools.core.wallpaperbridge

import android.app.WallpaperColors
import android.app.WallpaperManager
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.awaitCancellation

/**
 * N-WP-008 v2.1 §5.2 · T1 颜色监听（Android 薄实现，零权限，不读像素）。
 *
 * API 27+（getWallpaperColors / OnColorsChangedListener）；API 26 上
 * colorsAvailable 恒 false（§7：高版本行为用 SDK_INT 显式分支）。
 * 监听随组合生命周期注册 / 注销（DisposableEffect 语义由
 * [rememberWallpaperBridgeState] 承担，本类只做系统侧收发）。
 */
class WallpaperColorsMonitor(context: Context) {

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())

    private val _snapshot = mutableStateOf<WallpaperThemeSnapshot?>(null)
    /** 最近一次语义快照（组合层只读）。 */
    val snapshot: WallpaperThemeSnapshot? get() = _snapshot.value

    /** 开关关闭时清快照（不留旧色引导状态行）。 */
    fun clear() {
        _snapshot.value = null
    }

    /**
     * 注册监听并立即产出首帧快照（重复调用幂等 —— 调用方保证一次性注册；
     * 返回注销句柄）。
     */
    fun start(): () -> Unit {
        val wm = WallpaperManager.getInstance(appContext)
        // 首帧快照（含动态壁纸判定 / 失效键）。
        publish(wm)
        if (Build.VERSION.SDK_INT >= 27) {
            val listener = WallpaperManager.OnColorsChangedListener { colors, which ->
                if (which and WallpaperManager.FLAG_SYSTEM != 0 || which == 0) {
                    publish(wm, colors)
                }
            }
            runCatching {
                wm.addOnColorsChangedListener(listener, mainHandler)
            }
            return {
                runCatching {
                    if (Build.VERSION.SDK_INT >= 27) {
                        wm.removeOnColorsChangedListener(listener)
                    }
                }
            }
        }
        // API 26：无颜色通道，仅一次性快照（isLive / id），colorsAvailable=false。
        return {}
    }

    private fun publish(wm: WallpaperManager, preset: WallpaperColors? = null) {
        runCatching {
            val colors = preset
                ?: if (Build.VERSION.SDK_INT >= 27) wm.getWallpaperColors(WallpaperManager.FLAG_SYSTEM) else null
            _snapshot.value = WallpaperThemeSnapshot(
                wallpaperId = wm.getWallpaperId(WallpaperManager.FLAG_SYSTEM),
                isLive = wm.wallpaperInfo != null,
                primaryColor = colors?.primaryColor?.toArgbCompat(),
                secondaryColor = colors?.secondaryColor?.toArgbCompat(),
                tertiaryColor = colors?.tertiaryColor?.toArgbCompat(),
                colorHints = if (Build.VERSION.SDK_INT >= 31) colors?.colorHints ?: 0 else 0,
                capturedAtMs = System.currentTimeMillis(),
            )
        }
    }

    private fun android.graphics.Color.toArgbCompat(): Int = toArgb()
}

/** 组合内最近一次 T1 语义快照（未接线 = null；设置页色点 / 状态行消费）。 */
val LocalWallpaperThemeSnapshot = compositionLocalOf<WallpaperThemeSnapshot?> { null }

/**
 * N-WP-008 v2.1 §4.3 / §5.1 / §5.2 · wallpaper-bridge 组合态（双壳单一入口）。
 *
 * 输出 [BridgeState.source] 为 bridge 语义六态之一（决策树 [resolveWallpaperSource]）：
 *  - [SYSTEM_TRANSPARENCY]：透传候选在位（结构自检 + 非 Mono + 用户未显式
 *    选应用内源）—— 渲染层是否真透传由 `core:common` 的
 *    `WallpaperSourceResolver` 单点终裁（AUTO 下动态媒体在位时仍让位，
 *    显式总控卡选「系统桥」时透传最高，§4.3 首行「保留用户主动选择」）；
 *  - [SEMANTIC_COLORS]：T1 并行常驻（scrim / 状态行消费 [BridgeState.theme]）；
 *  - 其余态：现有链兜底（bridge 让位）。
 *
 * T0 自检「一次成型」纪律（§5.1）：probe 结果按「开关 + choice + mono +
 * 壁纸 id」组合键缓存 —— 失效事件到来才重跑（组合键变化 = LaunchedEffect
 * 重启），不在每次重组重探。
 */
data class BridgeState(
    val source: WallpaperSource,
    val theme: WallpaperThemeSnapshot?,
    val probeOk: Boolean,
)

@Composable
fun rememberWallpaperBridgeState(
    context: Context,
    bridgeEnabled: Boolean,
    monoTheme: Boolean,
    userSelectedInApp: Boolean,
    inAppWallpaperEnabled: Boolean,
): BridgeState {
    val monitor = remember { WallpaperColorsMonitor(context) }

    // T1 常驻：开关开即监听（即使 T0 生效，语义色仍驱动 scrim —— §4.3 并行层）；
    // 关即注销并清快照（AC-4 语义：关闭后不留活监听与旧状态）。
    LaunchedEffect(bridgeEnabled) {
        if (!bridgeEnabled) {
            monitor.clear()
            return@LaunchedEffect
        }
        val dispose = monitor.start()
        try {
            // 挂起直至开关翻转（失效事件 = 开关；壁纸变化由 listener 直推快照）。
            awaitCancellation()
        } finally {
            dispose()
        }
    }

    // T1 快照：组合直接观察 monitor 状态源（listener 直推，零拷贝）。
    val theme = monitor.snapshot

    // T0 自检：失效事件（开关 / 壁纸 id / Mono / 用户改选 / **回前台**）到
    // 来才重跑，一次成型、不在每次重组重探（§5.1 探测与降级）。
    //
    // 失灵时不灵（用户反馈）根因修正：壁纸服务冷启瞬态（服务未就绪 /
    // id 暂 0 / OEM 慢热）下一次探针判负后，旧键组合一整个会话不再触发
    // —— 桥「死了」直到重启。ON_RESUME epoch 重探（MotionPolicy 同款
    // 生命周期观察器模式）让回前台即自愈，不引入轮询、不破「不反复重试」
    // 纪律（每回前台至多一次，仍是事件驱动）。
    //
    // N-WP-008 补丁二轮（用户反馈「启动瞬间背景变白」）：初值改为同步种子
    // —— 旧实现 probeOk 恒以 false 起步、LaunchedEffect 异步补探，冷启 /
    // 开桥的首帧组合里 transparencyLive 必为 false，根 Box 先画近白回退底
    // 色再翻透明（一帧白闪）。remember(bridgeEnabled) 语义不变（开关翻转
    // 事件才重探一次），只是把那一次搬到组合期同步完成 —— binder 快调用
    // 单次，主线程可承受；探针失败仍由后续失效事件自愈。
    var probeOk by remember(bridgeEnabled) {
        mutableStateOf(bridgeEnabled && TransparencyProbe.probe(context))
    }
    var probeEpoch by remember { mutableStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, bridgeEnabled) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && bridgeEnabled) {
                probeEpoch += 1
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    // 键位追加「T1 首帧快照到达」（theme null → 非 null 一次性翻位）：
    // 壁纸服务冷启慢热时首次探针可判负，监听器随后才产出首份语义快照 ——
    // 该到达本身就是「服务已就绪」的事件证据，驱动一次重探（仍是事件
    // 驱动，非轮询；快照已到位时键值不变、零重探）。
    LaunchedEffect(bridgeEnabled, theme?.wallpaperId, theme != null, monoTheme, userSelectedInApp, probeEpoch) {
        if (!bridgeEnabled) {
            probeOk = false
            return@LaunchedEffect
        }
        probeOk = TransparencyProbe.probe(context)
    }

    val caps = remember(bridgeEnabled, monoTheme, userSelectedInApp, inAppWallpaperEnabled, theme, probeOk) {
        WallpaperCaps(
            sdkInt = Build.VERSION.SDK_INT,
            wallpaperSupported = theme != null || probeOk,
            transparencyProbeOk = probeOk,
            colorsAvailable = theme != null,
            isLiveWallpaper = theme?.isLive ?: false,
            wallpaperId = theme?.wallpaperId ?: 0,
            shizukuReady = false,
            readGatewayOk = false,
            monoTheme = monoTheme,
            userOptIn = false,
            captureEnabled = false,
            userSelectedInApp = userSelectedInApp,
            inAppWallpaperEnabled = inAppWallpaperEnabled,
        )
    }
    val source = remember(caps) { resolveWallpaperSource(caps) }
    return BridgeState(source = source, theme = theme, probeOk = probeOk)
}
