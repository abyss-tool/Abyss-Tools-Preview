package com.abyss.tools.feature.wallpaper

import androidx.compose.runtime.compositionLocalOf
import com.abyss.tools.core.common.background.WallpaperResolution

/**
 * N-WP-007 / N-BG-010（第七轮方案 FR-009/FR-013/FR-014 · P4）·
 * 壁纸裁决结论与帧心跳注入点。
 *
 * AbyssRoot（生产方，单一组合树内 resolve 一次）→ CompositionLocalProvider
 * → 设置页状态诊断卡（消费方）与渲染层共用**同一结论**——「想要的 vs
 * 实际渲染的」永远同源，UI 状态卡不再各自读偏好猜结论（S3/S5 根治）。
 *
 * 帧心跳（FR-014）：内存计数（零网络 / 零落盘）；最近 1s 窗口渲染帧数
 * —— 动画源在播 > 0，POSTER / 暂停 / 让位 = 0；null = 尚未接线
 * （动态媒体链帧心跳未接线，如实标注不编数 —— 规格已知限制登记）。
 */
val LocalWallpaperResolution = compositionLocalOf<WallpaperResolution?> { null }

/** 最近 1s 窗口帧心跳（null = 未接线 / 无动画源在播）。 */
val LocalWallpaperFrameHeartbeat = compositionLocalOf<Int?> { null }
