package com.abyss.tools.feature.wallpaper

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.abyss.tools.core.designsystem.component.AbyssIcons
import com.abyss.tools.core.designsystem.component.ChipTone
import com.abyss.tools.core.designsystem.component.SectionHeader
import com.abyss.tools.core.designsystem.component.StatusChip
import com.abyss.tools.core.designsystem.theme.LocalMonoTheme
import kotlinx.coroutines.launch

/**
 * N-WP-002 · 应用内壁纸页（工具页壳：页头 + 主体）。
 *
 * N-WP-009 v3（2026-12-11）：主体拆出 [CustomWallpaperBody] —— 设置 →
 * 外观 →「自定义壁纸」三级页与工具页共用同一主体（相册选图 / 选视频 →
 * 实时预览 → 一键应用）；本壳只保留功能页页头（返回键 + 标题 + 生效徽章）。
 *
 * @param wallpaper 应用内壁纸控制器（AbyssRoot 注入，Compose state 扇出）
 * @param staticBackgroundActive 静态外观背景是否生效（状态卡诚实展示）
 * @param dynamicBackgroundActive 动态背景（.mpkg）是否生效
 * @param onYieldDynamicBackground 应用时让位动态背景（AbyssRoot 接线）
 * @param onBack 返回上级路由
 */
@Composable
fun WallpaperScreen(
    wallpaper: InAppWallpaperController,
    staticBackgroundActive: Boolean,
    dynamicBackgroundActive: Boolean,
    onYieldDynamicBackground: () -> Unit,
    onBack: () -> Unit,
) {
    val mono = LocalMonoTheme.current
    Column(
        modifier = Modifier
            .fillMaxSize()
    ) {
        WallpaperHeader(onBack = onBack, active = wallpaper.enabled && !mono)

        // N-WP-009 v2：主体下沉共用件（weight 占满页头以下空间）。
        CustomWallpaperBody(
            wallpaper = wallpaper,
            staticBackgroundActive = staticBackgroundActive,
            dynamicBackgroundActive = dynamicBackgroundActive,
            onYieldDynamicBackground = onYieldDynamicBackground,
            modifier = Modifier.weight(1f),
        )
    }
}

/**
 * N-WP-009 v3 · 自定义壁纸主体（设置三级页与工具页共用）。
 *
 * 用户自选本地图片 / 视频：相册选择（Photo Picker，图片视频通选）→
 * 拷入应用私有目录（不依赖相册授权跨重启存活）→ 设备屏幕镜像实时
 * 预览（与主页生效层同一渲染后端，预览即所得）→ 一键应用。
 *
 * 优先级语义（诚实展示）：动态背景（.mpkg）> 应用内壁纸 > 静态背景；
 * Mono 主题自动停用（ARC-012 D-8）。应用时按替换语义让位动态背景。
 */
@Composable
fun CustomWallpaperBody(
    wallpaper: InAppWallpaperController,
    staticBackgroundActive: Boolean,
    dynamicBackgroundActive: Boolean,
    onYieldDynamicBackground: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val mono = LocalMonoTheme.current
    val scope = rememberCoroutineScope()

    // 预览播放态（独立于 AbyssRoot 生效层实例；视频解码长边收小省 CPU）
    val previewPlayback = rememberCustomWallpaperPlayback()

    var importing by remember { mutableStateOf(false) }
    var feedbackMessage by remember { mutableStateOf<String?>(null) }
    var feedbackError by remember { mutableStateOf(false) }

    // 相册选择（Photo Picker：图片 + 视频通选；系统返回临时授权 URI，
    // 导入即拷贝进私有目录，授权失效不影响后续渲染）
    val pickMedia = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        importing = true
        feedbackMessage = null
        scope.launch {
            when (val result = wallpaper.importMedia(uri)) {
                is WallpaperImportResult.Success -> {
                    feedbackMessage = if (result.kind == WallpaperKind.VIDEO) {
                        "视频已导入，预览确认后设为壁纸"
                    } else {
                        "图片已导入，预览确认后设为壁纸"
                    }
                    feedbackError = false
                }

                WallpaperImportResult.Unsupported -> {
                    feedbackMessage = "仅支持图片或视频文件"
                    feedbackError = true
                }

                WallpaperImportResult.TooLarge -> {
                    feedbackMessage = "文件过大（视频上限 256MB / 图片上限 64MB）"
                    feedbackError = true
                }

                WallpaperImportResult.Failed -> {
                    feedbackMessage = "导入失败，请重试或换一个文件"
                    feedbackError = true
                }
            }
            importing = false
        }
    }

    /** 一键应用（移动端壁纸 App 主行动作：本地翻转，恒成功）。 */
    fun applyAsInAppWallpaper() {
        // 替换语义：动态背景在位时先让位（用户意图 =「这就是我的壁纸」；
        // 让位由 AbyssRoot 接线执行，失败留诊断不静默）。
        if (dynamicBackgroundActive) onYieldDynamicBackground()
        wallpaper.enable()
        feedbackMessage = "已设为自定义壁纸，返回主页即可看到"
        feedbackError = false
    }

    fun disableWallpaper() {
        wallpaper.disable()
        feedbackMessage = "已关闭，静态背景或纯色恢复"
        feedbackError = false
    }

    fun removeMedia() {
        wallpaper.clearMedia()
        feedbackMessage = "已移除素材"
        feedbackError = false
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp),
    ) {
            Spacer(Modifier.size(12.dp))

            SectionHeader(title = "选择媒体")
            MediaPickCard(
                kind = wallpaper.kind,
                sourceName = wallpaper.sourceName,
                importing = importing,
                onPick = {
                    pickMedia.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo),
                    )
                },
                onRemove = if (wallpaper.kind != null && !importing) {
                    { removeMedia() }
                } else {
                    null
                },
            )

            Spacer(Modifier.size(18.dp))

            SectionHeader(title = "实时预览")
            // N-WP-007（P3 · FR-002）：设备屏幕镜像预览（比例 / insets /
            // 圆角示意随设备实时刷新）；渲染与主页生效层同一后端
            //（预览即所得）。
            Box {
                DeviceScreenPreview(
                    device = rememberDeviceScreenSpec(),
                ) {
                    InAppWallpaperLayer(
                        wallpaper = wallpaper,
                        playback = previewPlayback,
                        // 预览解码收小一档：画面足够清晰，视频 CPU 减半
                        decodeLongEdgePx = 720,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                // 预览徽章（示意层之上，不跟手）
                Text(
                    text = "预览",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.78f),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 8.dp)
                        .clip(MaterialTheme.shapes.extraSmall)
                        .background(Color.Black.copy(alpha = 0.35f))
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }

            Spacer(Modifier.size(18.dp))

            if (wallpaper.enabled) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = { disableWallpaper() },
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp),
                        shape = MaterialTheme.shapes.large,
                    ) {
                        Text(text = "关闭壁纸", style = MaterialTheme.typography.titleMedium)
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        shape = MaterialTheme.shapes.large,
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp)
                            .clip(MaterialTheme.shapes.large),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.size(6.dp))
                                Text(
                                    text = "应用内生效中",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    // N-UI-002 FR-003：Surface 容器内仍显式取色
                                    //（对比度门禁 C1：非 Button 族托管面）
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                        }
                    }
                }
            } else {
                Button(
                    onClick = { applyAsInAppWallpaper() },
                    enabled = wallpaper.kind != null && !importing,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                    shape = MaterialTheme.shapes.large,
                ) {
                    // N-BG-010（FR-021 · P4）：文案分化 —— 应用内壁纸
                    // 明示「应用内生效」，不冒充系统壁纸。
                    Text(text = "设为壁纸（应用内生效）", style = MaterialTheme.typography.titleMedium)
                }
            }

            Spacer(Modifier.size(10.dp))
            FeedbackBar(message = feedbackMessage, isError = feedbackError)

            Spacer(Modifier.size(18.dp))

            SectionHeader(title = "当前状态")
            StatusCard(
                mono = mono,
                wallpaperEnabled = wallpaper.enabled,
                kind = wallpaper.kind,
                sourceName = wallpaper.sourceName,
                staticBackgroundActive = staticBackgroundActive,
                dynamicBackgroundActive = dynamicBackgroundActive,
            )

            Spacer(Modifier.size(18.dp))

            SectionHeader(title = "工作方式")
            HowItWorksCard()

            Spacer(Modifier.size(32.dp))
    }
}

// ── 页头 ────────────────────────────────────────────────────────────────────

/** 页头（返回键 + 标题 + 生效徽章，与兄弟模块页头同构）。 */
@Composable
private fun WallpaperHeader(onBack: () -> Unit, active: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "返回",
            )
        }
        Text(
            text = "应用内壁纸",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            // N-UI-002 FR-003：标题显式取色（onSurface）
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        StatusChip(
            text = if (active) "生效中" else "应用内",
            tone = if (active) ChipTone.OK else ChipTone.INFO,
        )
    }
}

// ── 素材选择卡 ──────────────────────────────────────────────────────────────

/**
 * 媒材选择卡：主行动作「选择图片或视频」+ 当前素材摘要（类型徽章 +
 * 展示名）+ 移除素材。导入中（IO 拷贝）按钮禁用 + 进度指示。
 */
@Composable
private fun MediaPickCard(
    kind: WallpaperKind?,
    sourceName: String?,
    importing: Boolean,
    onPick: () -> Unit,
    onRemove: (() -> Unit)? = null,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Button(
                onClick = onPick,
                enabled = !importing,
                modifier = Modifier.weight(1f),
                shape = MaterialTheme.shapes.large,
            ) {
                if (importing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(Modifier.size(8.dp))
                    Text("正在导入…")
                } else {
                    Icon(
                        imageVector = AbyssIcons.icon("wallpaper"),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.size(8.dp))
                    Text(text = "选择图片或视频")
                }
            }
        }
        if (kind != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = if (kind == WallpaperKind.VIDEO) {
                        AbyssIcons.icon("movie")
                    } else {
                        AbyssIcons.icon("wallpaper")
                    },
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
                StatusChip(
                    text = if (kind == WallpaperKind.VIDEO) "视频素材" else "图片素材",
                    tone = ChipTone.INFO,
                )
                Text(
                    text = sourceName ?: "未命名素材",
                    style = MaterialTheme.typography.bodySmall,
                    // N-UI-002 FR-003：文件名显式取色（onSurfaceVariant）
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (onRemove != null) {
                    TextButton(onClick = onRemove) {
                        Text("移除")
                    }
                }
            }
        } else {
            Text(
                text = "从相册选择图片或视频，导入后即时预览",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

// ── 反馈条 / 状态卡 / 说明卡 ────────────────────────────────────────────────

@Composable
private fun FeedbackBar(message: String?, isError: Boolean) {
    if (message == null) return
    val tone = if (isError) ChipTone.ERROR else ChipTone.OK
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(tone.container.copy(alpha = 0.45f))
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
            color = tone.content,
        )
    }
}

/** 状态卡（诚实展示生效链：谁在位 / 谁让位 / 为何停用）。 */
@Composable
private fun StatusCard(
    mono: Boolean,
    wallpaperEnabled: Boolean,
    kind: WallpaperKind?,
    sourceName: String?,
    staticBackgroundActive: Boolean,
    dynamicBackgroundActive: Boolean,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val mediaLabel = when (kind) {
            WallpaperKind.VIDEO -> "视频${sourceName?.let { " · $it" } ?: ""}"
            WallpaperKind.IMAGE -> "图片${sourceName?.let { " · $it" } ?: ""}"
            null -> "未选择素材"
        }
        val primary = when {
            dynamicBackgroundActive -> "动态背景生效中，本壁纸已让位"
            mono -> "Mono 主题下自动停用"
            wallpaperEnabled && kind != null -> "$mediaLabel · 应用内生效中"
            staticBackgroundActive -> "静态图片背景生效中"
            else -> "未启用"
        }
        Text(
            text = primary,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            // N-UI-002 FR-003：状态主行显式取色（onSurface）
            color = MaterialTheme.colorScheme.onSurface,
        )
        if (mono && !dynamicBackgroundActive && wallpaperEnabled) {
            Text(
                text = "关闭 Mono 主题后自动恢复",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (dynamicBackgroundActive) {
            Text(
                text = "关闭动态背景后即恢复本壁纸",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 人话说明卡：应用内生效 / 玻璃联动 / 优先级。 */
@Composable
private fun HowItWorksCard() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = "说明",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            // N-UI-002 FR-003：标题显式取色（onSurface）
            color = MaterialTheme.colorScheme.onSurface,
        )
        Bullet("从相册选图或选视频，素材保存在本应用内")
        Bullet("壁纸作用于本应用内，返回主页即时可见")
        Bullet("视频循环播放，省电模式下自动静止")
        Bullet("液态玻璃底栏折射壁纸（低频采样不耗帧）")
        Bullet("Mono 主题与动态背景优先级更高")
    }
}

@Composable
private fun Bullet(text: String) {
    Text(
        text = "· $text",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
