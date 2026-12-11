package com.abyss.tools.feature.background

import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.MediaCodecList
import android.os.Build
import android.os.PowerManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.compose.ui.platform.LocalLifecycleOwner
import com.abyss.tools.core.common.background.BackgroundEnv
import com.abyss.tools.core.common.background.BackgroundPolicy
import com.abyss.tools.core.common.background.BackgroundSpec
import com.abyss.tools.core.common.background.PlaylistMath
import com.abyss.tools.core.common.background.ResolvedBackground
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.delay

/**
 * N-BG-002 §3.1 / N-BG-003 §3 · AbyssRoot 接线辅助（环境快照 / 生效裁决 /
 * 播放列表选片）。
 *
 *  - [rememberBackgroundEnv]：省电 / 低内存 / 可见 / 解码能力快照（广播与
 *    生命周期订阅即时刷新，N-BG-003 FR-010）；
 *  - [rememberResolvedBackground]：BackgroundPolicy 纯函数裁决的 Compose
 *    入口（播放 / 采样 / 画质 / 玻璃档）；
 *  - [rememberPlaylistAssetId]：播放列表选片（INTERVAL 间隔 / BY_TIME_OF_DAY
 *    时段，M1 交付，ADR-015 D-7）。
 */
@Composable
fun rememberBackgroundEnv(
    mono: Boolean,
    cyberpunk: Boolean = false,
    videoMime: String?,
): BackgroundEnv {
    val context = LocalContext.current
    var powerSave by remember { mutableStateOf(probePowerSave(context)) }
    var lowMemory by remember { mutableStateOf(false) }
    var visible by remember { mutableStateOf(true) }
    // 解码能力：视频走 MediaCodecList 硬解探测（每资产一次，非逐帧）。
    val decodeOk by remember(videoMime) { mutableStateOf(probeDecode(videoMime)) }

    // 省电模式广播（ACTION_POWER_SAVE_MODE_CHANGED）。
    DisposableEffect(Unit) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, intent: Intent?) {
                powerSave = probePowerSave(context)
            }
        }
        context.registerReceiver(receiver, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED))
        onDispose { context.unregisterReceiver(receiver) }
    }

    // 低内存（onTrimMemory ≥ RUNNING_LOW → 强制冻结；FR-010）。
    DisposableEffect(Unit) {
        val callbacks = object : ComponentCallbacks2 {
            override fun onTrimMemory(level: Int) {
                if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
                    lowMemory = true
                }
            }

            override fun onLowMemory() {
                lowMemory = true
            }

            @Deprecated("Rotation callback not used", ReplaceWith(""))
            override fun onConfigurationChanged(newConfig: android.content.res.Configuration) = Unit
        }
        context.registerComponentCallbacks(callbacks)
        onDispose { context.unregisterComponentCallbacks(callbacks) }
    }

    // 可见性（生命周期 STARTED 以上 = 可见；后台冻结由 resolve 裁决）。
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, _ ->
            visible = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    return remember(mono, cyberpunk, powerSave, lowMemory, visible, decodeOk) {
        BackgroundEnv(
            apiLevel = Build.VERSION.SDK_INT,
            powerSave = powerSave,
            lowMemory = lowMemory,
            visible = visible,
            mono = mono,
            // ARC-014 D-8（M2 修订）：赛博档环境快照 —— 背景本体保留，
            // 仅背景玻璃档位在裁决层强制 NEUTRAL。
            cyberpunk = cyberpunk,
            userOptInLive = true,
            decodeOk = decodeOk,
        )
    }
}

/** 生效裁决入口（BackgroundPolicy.resolve 的 Compose 包装）。 */
@Composable
fun rememberResolvedBackground(spec: BackgroundSpec, env: BackgroundEnv): ResolvedBackground =
    remember(spec, env) { BackgroundPolicy.resolve(spec, env) }

/**
 * 播放列表选片：返回应显示的 assetId（null = 沿用 spec.activeId）。
 * 切换「先生成新快照再原子替换」由渲染层（AnimatedBackgroundLayer 的
 * poster 先生成链）承担（N-BG-003 FR-009）。
 */
@Composable
fun rememberPlaylistAssetId(spec: BackgroundSpec, active: Boolean): String? {
    if (!active || !spec.playlist.enabled) return null
    var selectedId by remember(spec) { mutableStateOf<String?>(null) }
    var startEpochMin by remember(spec) { mutableLongStateOf(nowMinutes()) }

    // 起播时刻快照（list 复位即重锚，进程冷启重算 — D-7「冷启续播」）。
    LaunchedEffect(spec) {
        startEpochMin = nowMinutes()
        selectedId = null
    }
    LaunchedEffect(spec, spec.playlist.mode, spec.playlist.intervalMin, spec.playlist.byTimeOfDay) {
        val tickMin = 1L
        while (true) {
            val now = nowMinutes()
            val elapsed = (now - startEpochMin).coerceAtLeast(0L).toInt()
            selectedId = PlaylistMath.select(
                spec = spec,
                nowMinutes = now.toInt(),
                startMinutes = elapsed,
            )
            delay(tickMin * 60_000L / 2) // 半分钟粒度对齐 INTERVAL 切换边界。
        }
    }
    return selectedId
}

// ── 内部探测 ────────────────────────────────────────────────────────

internal fun probePowerSave(context: Context): Boolean = runCatching {
    (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isPowerSaveMode ?: false
}.getOrDefault(false)

internal fun probeDecode(videoMime: String?): Boolean {
    if (videoMime == null) return true // 图片 / GIF：平台解码器恒可用
    return runCatching {
        MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { info ->
            info.isEncoder.not() && info.supportedTypes.any { it.equals(videoMime, ignoreCase = true) }
        }
    }.getOrDefault(false)
}

internal fun nowMinutes(): Long =
    LocalDateTime.now(ZoneId.systemDefault()).let { it.hour * 60L + it.minute }

/** 低内存回执（ActivityManager 快照；真机回归用，非组合态）。 */
internal fun isLowRamDevice(context: Context): Boolean = runCatching {
    (context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)?.isLowRamDevice ?: false
}.getOrDefault(false)
