package com.abyss.tools.feature.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.abyss.tools.core.common.AppInfo
import com.abyss.tools.core.common.CrashGuard
import com.abyss.tools.core.common.RenderSafeMode
import com.abyss.tools.core.common.QuickToolsPrefs
import com.abyss.tools.core.common.ToolCatalog
import com.abyss.tools.core.common.AbyssChannels
import com.abyss.tools.core.common.AbyssEdgeTint
import com.abyss.tools.core.common.AbyssIndicatorStyle
import com.abyss.tools.core.common.LauncherIcon
import com.abyss.tools.core.common.LauncherIconGateway
import com.abyss.tools.core.common.UiState
import com.abyss.tools.core.common.toUiState
import com.abyss.tools.core.common.ThemeFlags
import com.abyss.tools.core.common.withCyberpunk
import com.abyss.tools.core.common.withMono
import com.abyss.tools.core.common.wallpaper.WallpaperSourceChoice
import com.abyss.tools.core.wallpaperbridge.LocalWallpaperThemeSnapshot
import com.abyss.tools.core.common.background.WallpaperSourceKind
import com.abyss.tools.feature.wallpaper.InAppWallpaperController
import com.abyss.tools.feature.wallpaper.CustomWallpaperBody
import com.abyss.tools.feature.wallpaper.LocalWallpaperResolution
import com.abyss.tools.feature.wallpaper.LocalWallpaperFrameHeartbeat
import com.abyss.tools.core.appearance.AppearanceBackdrop
import com.abyss.tools.feature.background.BackgroundRepository
import com.abyss.tools.core.appearance.LocalAppearanceSettings
import com.abyss.tools.core.designsystem.component.AbyssWavyProgress
import com.abyss.tools.core.designsystem.component.AbyssIcons
import com.abyss.tools.core.designsystem.component.ChipTone
import com.abyss.tools.core.designsystem.component.EmptyState
import com.abyss.tools.core.designsystem.component.InfoRow
import com.abyss.tools.core.designsystem.component.LabeledStatusChip
import com.abyss.tools.core.designsystem.component.ListRowCard
import com.abyss.tools.core.designsystem.component.LoadingState
import com.abyss.tools.core.designsystem.component.SectionHeader
import com.abyss.tools.core.designsystem.component.StatusChip
import com.abyss.tools.core.designsystem.component.entranceStagger
import com.abyss.tools.core.designsystem.glass.AbyssGlassSurface
import com.abyss.tools.core.designsystem.glass.LocalGlassIntensity
import com.abyss.tools.core.appearance.AppearanceSettings
import com.abyss.tools.core.appearance.BlurQuality
import com.abyss.tools.core.appearance.BlurSpec
import com.abyss.tools.core.appearance.BlurTarget
import com.abyss.tools.core.appearance.WallpaperFit
import com.abyss.tools.core.appearance.AppearancePrefsV2Migration
import com.abyss.tools.core.appearance.FrostSpec
import com.abyss.tools.core.appearance.GaussianBlurProfile
import com.abyss.tools.core.appearance.GlassSampleSpec
import com.abyss.tools.core.appearance.InAppWallpaperScrimPolicy
import com.abyss.tools.core.appearance.legacyScrimMigrates
import androidx.compose.ui.semantics.Role
import com.abyss.tools.core.designsystem.theme.CyberpunkAccent
import com.abyss.tools.core.designsystem.theme.LocalMonoTheme
import com.abyss.tools.core.update.ChangelogManifest
import com.abyss.tools.core.update.InstallExpectation
import com.abyss.tools.core.update.InstallExpectationViolation
import com.abyss.tools.core.update.UpdateCheckResult
import com.abyss.tools.core.update.UpdateManager
import com.abyss.tools.core.update.VersionManifest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.abyss.tools.core.update.PatchInfo
import com.abyss.tools.core.update.UpdateFailureClassifier
import com.abyss.tools.core.shell.SessionEvent
import com.abyss.tools.core.shell.SessionLog
import com.abyss.tools.core.shell.SessionOutcome
import java.io.File
import androidx.compose.ui.platform.LocalContext
import kotlin.math.roundToInt

/**
 * 设置仓储（SharedPreferences + Compose 状态直读直写）。
 * 手动 DI：app 壳构造单例注入，不引 Hilt —— 框架期保持零代码生成依赖。
 */
class SettingsRepository(context: Context) {

    private val prefs = context.getSharedPreferences("abyss_settings", Context.MODE_PRIVATE)

    init {
        // N-WP-006 · 存量蒙层一次性迁移（升级即全彩，用户三图对照反馈的
        // 直接根因）：N-WP-005 只改了默认值与四入口落值，存量用户 prefs
        // 里的历史程序足迹值（0.45 初代默认 / 0.25 N-WP-004 默认 /
        // 0.2 N-WP-004 入口落值）升级后原样生效 —— 壁纸继续被罩。等值
        // 迁移到 0f（全彩直出）；用户主动调过的任意其他值原样保留
        //（偏好不被程序覆盖）。flag 幂等，全进程只跑一次。
        // 必须先于下方所有 _bg* 属性初始化执行（属性声明序 = 初始化序）。
        if (!prefs.getBoolean(KEY_BG_SCRIM_V3_MIGRATED, false)) {
            prefs.edit().putBoolean(KEY_BG_SCRIM_V3_MIGRATED, true).apply()
            val legacy = prefs.getFloat(KEY_BG_SCRIM, Float.NaN)
            if (legacyScrimMigrates(legacy)) {
                prefs.edit().putFloat(KEY_BG_SCRIM, 0f).apply()
            }
        }
        // DC-019 · v2 效果分层一次性迁移（第七轮方案 §6，P1）：旧
        // blur_enabled 等值拷入 gaussian_enabled，四层新键落程序足迹
        // 默认值；幂等 flag + 已有值不覆盖 + 旧键保留一版 —— 决策纯函数
        // 在 core:appearance 全组合单测，此处仅执行 I/O。同样必须先于
        // 下方 _* 属性初始化执行。
        val v2Writes = AppearancePrefsV2Migration.migrate { key ->
            when (key) {
                AppearancePrefsV2Migration.KEY_MIGRATED_FLAG ->
                    if (prefs.contains(key)) prefs.getBoolean(key, false) else null
                else -> if (prefs.contains(key)) prefs.all[key] else null
            }
        }
        if (v2Writes.isNotEmpty()) {
            val editor = prefs.edit()
            for ((k, v) in v2Writes) {
                when (v) {
                    is Boolean -> editor.putBoolean(k, v)
                    is Float -> editor.putFloat(k, v)
                    is Int -> editor.putInt(k, v)
                    is String -> editor.putString(k, v)
                }
            }
            editor.apply()
        }
    }

    private var _glassIntensity by androidx.compose.runtime.mutableFloatStateOf(
        prefs.getFloat(KEY_GLASS_INTENSITY, 1f)
    )

    /** 液态玻璃强度（0.4 弱 ~ 1.6 强）：实时驱动 blur / lens 参数。 */
    var glassIntensity: Float
        get() = _glassIntensity
        set(value) {
            _glassIntensity = value.coerceIn(0.4f, 1.6f)
            prefs.edit().putFloat(KEY_GLASS_INTENSITY, _glassIntensity).apply()
        }

    // ── FEAT-042 精调三参：色散 / 边缘光泽 / 膜浓度 ────────────────────

    private var _glassChromatic by androidx.compose.runtime.mutableStateOf(
        prefs.getBoolean(KEY_GLASS_CHROMATIC, true)
    )

    /** 折射色散总开关：与件级 AbyssGlassStyle.chromaticAberration 取与。 */
    var glassChromatic: Boolean
        get() = _glassChromatic
        set(value) {
            _glassChromatic = value
            prefs.edit().putBoolean(KEY_GLASS_CHROMATIC, value).apply()
        }

    private var _glassEdgeGlow by androidx.compose.runtime.mutableFloatStateOf(
        prefs.getFloat(KEY_GLASS_EDGE_GLOW, 1f)
    )

    /** 边缘光泽系数（0 无光泽 ~ 1 默认）：乘进 Highlight alpha。 */
    var glassEdgeGlow: Float
        get() = _glassEdgeGlow
        set(value) {
            _glassEdgeGlow = value.coerceIn(0f, 1f)
            prefs.edit().putFloat(KEY_GLASS_EDGE_GLOW, _glassEdgeGlow).apply()
        }

    private var _glassEdgeLightEnabled by mutableStateOf(
        prefs.getBoolean(KEY_GLASS_EDGE_LIGHT_ENABLED, true)
    )

    /**
     * 边缘渐变光总开关（v0.11.12）：关闭后整条边缘光链下线 —— 栏顶 1px
     * 三段式 rim、液滴 4d 流光、Highlight 描边同受一个闸门（经
     * LocalGlassEdgeGlow = 0 下发），不再出现「滑杆归零光带还亮」。
     */
    var glassEdgeLightEnabled: Boolean
        get() = _glassEdgeLightEnabled
        set(value) {
            _glassEdgeLightEnabled = value
            prefs.edit().putBoolean(KEY_GLASS_EDGE_LIGHT_ENABLED, value).apply()
        }

    private var _glassTintOpacity by androidx.compose.runtime.mutableFloatStateOf(
        prefs.getFloat(KEY_GLASS_TINT_OPACITY, 1f)
    )

    /** 玻璃膜浓度（0.1 极透 ~ 1 默认）：缩放整栏渐变 tint alpha。 */
    var glassTintOpacity: Float
        get() = _glassTintOpacity
        set(value) {
            _glassTintOpacity = value.coerceIn(0.1f, 1f)
            prefs.edit().putFloat(KEY_GLASS_TINT_OPACITY, _glassTintOpacity).apply()
        }

    // ── v0.11.22 液态玻璃精调扩展：模糊 / 折射 / 色温 / 液滴放大 ────────

    private var _glassBlurScale by androidx.compose.runtime.mutableFloatStateOf(
        prefs.getFloat(KEY_GLASS_BLUR_SCALE, 1f)
    )

    /** 模糊强度系数（0.4 弱 ~ 1.6 强）：乘进 blur 半径。 */
    var glassBlurScale: Float
        get() = _glassBlurScale
        set(value) {
            _glassBlurScale = value.coerceIn(0.4f, 1.6f)
            prefs.edit().putFloat(KEY_GLASS_BLUR_SCALE, _glassBlurScale).apply()
        }

    private var _glassLensScale by androidx.compose.runtime.mutableFloatStateOf(
        prefs.getFloat(KEY_GLASS_LENS_SCALE, 1f)
    )

    /** 折射强度系数（0.4 弱 ~ 1.6 强）：乘进 lens 高度与位移。 */
    var glassLensScale: Float
        get() = _glassLensScale
        set(value) {
            _glassLensScale = value.coerceIn(0.4f, 1.6f)
            prefs.edit().putFloat(KEY_GLASS_LENS_SCALE, _glassLensScale).apply()
        }

    private var _glassDropletMagnify by mutableStateOf(
        prefs.getBoolean(KEY_GLASS_DROPLET_MAGNIFY, true)
    )

    /** 液滴放大图标开关：关闭后液滴只保留玻璃透镜与选中色薄膜。 */
    var glassDropletMagnify: Boolean
        get() = _glassDropletMagnify
        set(value) {
            _glassDropletMagnify = value
            prefs.edit().putBoolean(KEY_GLASS_DROPLET_MAGNIFY, value).apply()
        }

    private var _glassEdgeTint by mutableStateOf(
        com.abyss.tools.core.common.AbyssEdgeTint.from(
            prefs.getString(KEY_GLASS_EDGE_TINT, null),
        )
    )

    /** 边缘光色温档位（冷白 / 暖金 / 极光）。 */
    var glassEdgeTint: com.abyss.tools.core.common.AbyssEdgeTint
        get() = _glassEdgeTint
        set(value) {
            _glassEdgeTint = value
            prefs.edit().putString(KEY_GLASS_EDGE_TINT, value.storageValue).apply()
        }

    /**
     * 恢复「玻璃与液滴」面板全部精调项默认值（不含滑动指示器样式 ——
     * 独立域；同面板的玻璃采样清晰度与应用内壁纸浅色蒙层一并纳入 ——
     * 面板内所见即所复）。
     */
    fun resetGlassSettings() {
        glassIntensity = 1f
        glassChromatic = true
        glassEdgeLightEnabled = true
        glassEdgeGlow = 1f
        glassTintOpacity = 1f
        glassBlurScale = 1f
        glassLensScale = 1f
        glassDropletMagnify = true
        glassEdgeTint = com.abyss.tools.core.common.AbyssEdgeTint.DEFAULT
        glassSnapshotScale = GlassSampleSpec.DEFAULT_SNAPSHOT_SCALE
        inAppScrimLight = InAppWallpaperScrimPolicy.LIGHT_DEFAULT
    }

    // ── 外观背景（ARC-013 / DC-013 · abyss-appearance-prefs-v1）──────
    // 偏好单一事实源仍是本仓储（D-5：不新建第二份 SharedPreferences）；
    // 非法持久化值一律读取侧回落默认（fail-closed），不静默当作成功。

    private var _bgEnabled by mutableStateOf(prefs.getBoolean(KEY_BG_ENABLED, false))

    /** 自定义背景总开关（默认关闭，D-4：新增项零打扰）。 */
    var bgEnabled: Boolean
        get() = _bgEnabled
        set(value) {
            _bgEnabled = value
            prefs.edit().putBoolean(KEY_BG_ENABLED, value).apply()
        }

    private var _bgUri by mutableStateOf(prefs.getString(KEY_BG_URI, null))

    /** 背景图片 content:// 持久化 URI（渲染首选私有缓存，不依赖授权存活）。 */
    var bgUri: String?
        get() = _bgUri
        set(value) {
            _bgUri = value
            // putString(key, null) 按平台契约删除该键（等价 remove）
            prefs.edit().putString(KEY_BG_URI, value).apply()
        }

    private var _bgScale by mutableFloatStateOf(
        prefs.getFloat(KEY_BG_SCALE, 1f).coerceIn(0.8f, 3f),
    )

    /** 背景缩放（0.8 ~ 3.0，绘制期参数；N-WP-004 扩域支持壁纸裁切构图）。 */
    var bgScale: Float
        get() = _bgScale
        set(value) {
            _bgScale = value.coerceIn(0.8f, 3f)
            prefs.edit().putFloat(KEY_BG_SCALE, _bgScale).apply()
        }

    private var _bgGrayscale by mutableStateOf(prefs.getBoolean(KEY_BG_GRAYSCALE, false))

    /** 背景灰度化（Mono 档强制 true，ADR-013-C）。 */
    var bgGrayscale: Boolean
        get() = _bgGrayscale
        set(value) {
            _bgGrayscale = value
            prefs.edit().putBoolean(KEY_BG_GRAYSCALE, value).apply()
        }

    private var _blurEnabled by mutableStateOf(prefs.getBoolean(KEY_BG_BLUR_ENABLED, false))

    /** 静态高斯模糊开关（默认关闭；开启后走纯 Kotlin 预模糊，零 GPU pass）。 */
    var blurEnabled: Boolean
        get() = _blurEnabled
        set(value) {
            _blurEnabled = value
            prefs.edit().putBoolean(KEY_BG_BLUR_ENABLED, value).apply()
        }

    private var _blurRadius by mutableStateOf(
        prefs.getInt(KEY_BG_BLUR_RADIUS, BlurSpec.DEFAULT_RADIUS)
            .coerceIn(0, BlurSpec.MAX_RADIUS),
    )

    /** 模糊半径（0 ~ 32，降采样后像素；写入侧即校验，非法值拒绝）。 */
    var blurRadius: Int
        get() = _blurRadius
        set(value) {
            _blurRadius = value.coerceIn(0, BlurSpec.MAX_RADIUS)
            prefs.edit().putInt(KEY_BG_BLUR_RADIUS, _blurRadius).apply()
        }

    private var _blurTarget by mutableStateOf(
        BlurTarget.fromStorage(prefs.getString(KEY_BG_BLUR_TARGET, null)),
    )

    /** 模糊应用范围（global / header / bottombar / cards，fail-closed 回落 GLOBAL）。 */
    var blurTarget: BlurTarget
        get() = _blurTarget
        set(value) {
            _blurTarget = value
            prefs.edit().putString(KEY_BG_BLUR_TARGET, value.name.lowercase()).apply()
        }

    private var _bgScrim by mutableFloatStateOf(
        prefs.getFloat(KEY_BG_SCRIM, 0.1f).coerceIn(0f, 0.75f),
    )

    /** 背景蒙层不透明度（0 ~ 0.75，保证文字对比度；N-WP-005 默认 0.1 轻蒙）。 */
    var bgScrim: Float
        get() = _bgScrim
        set(value) {
            _bgScrim = value.coerceIn(0f, 0.75f)
            prefs.edit().putFloat(KEY_BG_SCRIM, _bgScrim).apply()
        }

    // ── DC-019 · v2 效果分层四层（第七轮方案 §4.5 / §6，P1 契约层）──
    // 高斯 / 磨砂 / 蒙层 / 玻璃采样各自独立开关 + 独立强度（FR-015/
    // FR-020）；渲染层接线在 P2，总控卡 UI 在 P4 —— 本段只落偏好读写
    // 与 fail-closed 值域，不触既有 v1 行为。

    private var _gaussianEnabled by mutableStateOf(
        if (prefs.contains(KEY_BG_GAUSSIAN_ENABLED)) {
            prefs.getBoolean(KEY_BG_GAUSSIAN_ENABLED, false)
        } else {
            prefs.getBoolean(KEY_BG_BLUR_ENABLED, false)
        },
    )

    /**
     * L1 高斯模糊独立开关（v2）：迁移自旧 blur_enabled（等值继承，
     * 观感连续）；旧键回退读取仅防御迁移失败场景，写入一律走新键
     * （旧键保留一版不删，P6 再清理）。
     */
    var gaussianEnabled: Boolean
        get() = _gaussianEnabled
        set(value) {
            _gaussianEnabled = value
            prefs.edit().putBoolean(KEY_BG_GAUSSIAN_ENABLED, value).apply()
        }

    private var _gaussianProfile by mutableStateOf(
        GaussianBlurProfile.fromStorage(prefs.getString(KEY_BG_GAUSSIAN_PROFILE, null)),
    )

    /**
     * L1 高斯档位（baseline / light / standard / strong / reference）；
     * REFERENCE 未标定前置灰（FR-019），UI 在 P4 接。
     */
    var gaussianProfile: GaussianBlurProfile
        get() = _gaussianProfile
        set(value) {
            _gaussianProfile = value
            prefs.edit().putString(KEY_BG_GAUSSIAN_PROFILE, value.name.lowercase()).apply()
        }

    private var _frostEnabled by mutableStateOf(prefs.getBoolean(KEY_BG_FROST_ENABLED, false))

    /** L2 磨砂/霜面独立开关（默认关，零打扰；FR-015/FR-016）。 */
    var frostEnabled: Boolean
        get() = _frostEnabled
        set(value) {
            _frostEnabled = value
            prefs.edit().putBoolean(KEY_BG_FROST_ENABLED, value).apply()
        }

    private var _frostIntensity by mutableFloatStateOf(
        prefs.getFloat(KEY_BG_FROST_INTENSITY, FrostSpec.DEFAULT_INTENSITY).coerceIn(0f, 1f),
    )

    /** L2 磨砂强度（0 ~ 1，写入侧 coerce；即时预览 + 去抖在 P4 UI）。 */
    var frostIntensity: Float
        get() = _frostIntensity
        set(value) {
            _frostIntensity = value.coerceIn(0f, 1f)
            prefs.edit().putFloat(KEY_BG_FROST_INTENSITY, _frostIntensity).apply()
        }

    private var _scrimEnabled by mutableStateOf(prefs.getBoolean(KEY_BG_SCRIM_ENABLED, true))

    /**
     * L3 蒙层总开关（默认开，保持既有 scrim 值语义；v2 起不再随高斯
     * 开关一起隐藏 —— S4 根治）。
     */
    var scrimEnabled: Boolean
        get() = _scrimEnabled
        set(value) {
            _scrimEnabled = value
            prefs.edit().putBoolean(KEY_BG_SCRIM_ENABLED, value).apply()
        }

    private var _glassSnapshotScale by mutableStateOf(
        GlassSampleSpec.snapshotScaleFromStorage(
            prefs.getInt(KEY_WALLPAPER_GLASS_SNAPSHOT_SCALE, GlassSampleSpec.DEFAULT_SNAPSHOT_SCALE),
        ),
    )

    /**
     * L4 玻璃采样面分辨率档（1 高清 / 2 默认 / 3 性能；fail-closed
     * 回落 2；采样面接线在 P2 —— FR-005 / AC-005）。
     */
    var glassSnapshotScale: Int
        get() = _glassSnapshotScale
        set(value) {
            _glassSnapshotScale = GlassSampleSpec.snapshotScaleFromStorage(value)
            prefs.edit().putInt(KEY_WALLPAPER_GLASS_SNAPSHOT_SCALE, _glassSnapshotScale).apply()
        }

    private var _inAppScrimLight by mutableFloatStateOf(
        prefs.getFloat(
            KEY_WALLPAPER_IN_APP_SCRIM_LIGHT,
            InAppWallpaperScrimPolicy.LIGHT_DEFAULT,
        ).coerceIn(0f, InAppWallpaperScrimPolicy.LIGHT_MAX),
    )

    /**
     * 应用内壁纸浅色蒙层（FR-006 / AC-004）：替代硬编码 0.7f（S1
     * 洗白根因）；深色 0.12 常量保留不参数化。消费方接线在 P2。
     */
    var inAppScrimLight: Float
        get() = _inAppScrimLight
        set(value) {
            _inAppScrimLight = value.coerceIn(0f, InAppWallpaperScrimPolicy.LIGHT_MAX)
            prefs.edit().putFloat(KEY_WALLPAPER_IN_APP_SCRIM_LIGHT, _inAppScrimLight).apply()
        }

    private var _wallpaperSourceChoice by mutableStateOf(
        WallpaperSourceChoice.fromStorage(prefs.getString(KEY_WALLPAPER_SOURCE_CHOICE, null)),
    )

    /**
     * N-BG-010（FR-010 · P4）· 壁纸源总控卡四选一：
     * AUTO（默认，按三源开关推导 —— 存量用户零打扰）/ 显式四选一
     * （选择 + 联动翻源开关，旧源参数偏好保留不删，回滚零成本）。
     * fail-closed：非法值回落 AUTO（FR-018）。
     */
    var wallpaperSourceChoice: WallpaperSourceChoice
        get() = _wallpaperSourceChoice
        set(value) {
            _wallpaperSourceChoice = value
            prefs.edit().putString(KEY_WALLPAPER_SOURCE_CHOICE, value.storage).apply()
        }

    private var _bridgeEnabled by mutableStateOf(prefs.getBoolean(KEY_WALLPAPER_BRIDGE_ENABLED, false))

    /**
     * N-WP-008 M0（§6.4）· 系统壁纸桥总开关（bridge_enabled，默认 false
     * —— 存量用户零打扰，AC-6 回滚零成本）。开 = T0 透传候选 + T1 语义
     * 色常驻（AUTO 下次位于动态媒体，显式选「系统桥」时最高）。
     */
    var bridgeEnabled: Boolean
        get() = _bridgeEnabled
        set(value) {
            _bridgeEnabled = value
            prefs.edit().putBoolean(KEY_WALLPAPER_BRIDGE_ENABLED, value).apply()
        }

    private var _bgFit by mutableStateOf(
        WallpaperFit.fromStorage(prefs.getString(KEY_BG_FIT, null)),
    )

    /** 壁纸填充方式（crop / fit / stretch，fail-closed 回落 CROP；N-WP-005）。 */
    var bgFit: WallpaperFit
        get() = _bgFit
        set(value) {
            _bgFit = value
            prefs.edit().putString(KEY_BG_FIT, value.name.lowercase()).apply()
        }

    private var _bgOffsetX by mutableFloatStateOf(
        prefs.getFloat(KEY_BG_OFFSET_X, 0f).coerceIn(-1f, 1f),
    )

    /** 壁纸水平平移（-1 ~ 1 归一化，绘制期参数；N-WP-005）。 */
    var bgOffsetX: Float
        get() = _bgOffsetX
        set(value) {
            _bgOffsetX = value.coerceIn(-1f, 1f)
            prefs.edit().putFloat(KEY_BG_OFFSET_X, _bgOffsetX).apply()
        }

    private var _bgOffsetY by mutableFloatStateOf(
        prefs.getFloat(KEY_BG_OFFSET_Y, 0f).coerceIn(-1f, 1f),
    )

    /** 壁纸垂直平移（-1 ~ 1 归一化，绘制期参数；N-WP-005）。 */
    var bgOffsetY: Float
        get() = _bgOffsetY
        set(value) {
            _bgOffsetY = value.coerceIn(-1f, 1f)
            prefs.edit().putFloat(KEY_BG_OFFSET_Y, _bgOffsetY).apply()
        }

    private var _blurQuality by mutableStateOf(
        BlurQuality.fromStorage(prefs.getString(KEY_BG_QUALITY, null)),
    )

    /** 解码画质（low / balanced / high，fail-closed 回落 BALANCED）。 */
    var blurQuality: BlurQuality
        get() = _blurQuality
        set(value) {
            _blurQuality = value
            prefs.edit().putString(KEY_BG_QUALITY, value.name.lowercase()).apply()
        }

    /**
     * 外观背景聚合快照（ARC-013 §5.2 生效链）：AbyssRoot 经
     * LocalAppearanceSettings 注入渲染层；设置页 1:1 预览卡同构消费。
     */
    val appearanceSettings: AppearanceSettings
        get() = AppearanceSettings(
            enabled = bgEnabled,
            imageUri = bgUri,
            blur = BlurSpec(
                enabled = blurEnabled,
                radius = blurRadius,
                target = blurTarget,
                quality = blurQuality,
            ),
            // N-WP-007 / DC-019（FR-015 · P4）：L3 蒙层独立开关折算 ——
            // 关 = 渲染层按 0（AppearanceBackdrop scrim 段），滑杆值
            // 保留可调（偏好不丢）。
            scrim = if (scrimEnabled) bgScrim else 0f,
            grayscale = bgGrayscale,
            scale = bgScale,
            fit = bgFit,
            offsetX = bgOffsetX,
            offsetY = bgOffsetY,
        )

    /** 恢复外观背景全部默认值（不触碰玻璃精调项；缓存文件由调用方清理）。 */
    fun resetAppearanceBackground() {
        bgEnabled = false
        bgUri = null
        bgScale = 1f
        bgGrayscale = false
        blurEnabled = false
        blurRadius = BlurSpec.DEFAULT_RADIUS
        blurTarget = BlurTarget.GLOBAL
        bgScrim = 0.1f
        blurQuality = BlurQuality.BALANCED
        bgFit = WallpaperFit.CROP
        bgOffsetX = 0f
        bgOffsetY = 0f
        // DC-019（FR-020）：v2 四层新键同步归位（高斯 / 磨砂 / 蒙层 /
        // 玻璃采样 + 应用内浅色蒙层）—— reset 不留半套旧值。
        gaussianEnabled = false
        gaussianProfile = GaussianBlurProfile.BASELINE
        frostEnabled = false
        frostIntensity = FrostSpec.DEFAULT_INTENSITY
        scrimEnabled = true
        glassSnapshotScale = GlassSampleSpec.DEFAULT_SNAPSHOT_SCALE
        inAppScrimLight = InAppWallpaperScrimPolicy.LIGHT_DEFAULT
    }

    private var _checkOnLaunch by mutableStateOf(prefs.getBoolean(KEY_CHECK_ON_LAUNCH, false))

    /** 启动时自动检查补丁更新。 */
    var checkOnLaunch: Boolean
        get() = _checkOnLaunch
        set(value) {
            _checkOnLaunch = value
            prefs.edit().putBoolean(KEY_CHECK_ON_LAUNCH, value).apply()
        }

    // ── N-UI-003 R08：快捷工具自定义（abyss_settings 单一事实源，禁止第二份 prefs）──

    /**
     * 快捷工具有序 id 列表：读 = 存储串经 [QuickToolsPrefs.normalize]
     * 归一化（未知 id 丢弃 / 去重 / 截断 8 / 坏值 fail-closed 回默认表，
     * 绝不抛）；写 = 逗号串落盘。旧版本 / 坏数据升级零崩溃（AC-008）。
     */
    private var _quickToolIds by mutableStateOf(
        QuickToolsPrefs.normalize(prefs.getString(KEY_QUICK_TOOLS, null), ToolCatalog.allIds),
    )

    /** 仪表盘快捷工具（有序，≤ [QuickToolsPrefs.MAX]；编辑面板退出时一次性回写）。 */
    var quickToolIds: List<String>
        get() = _quickToolIds
        set(value) {
            _quickToolIds = value
            prefs.edit().putString(KEY_QUICK_TOOLS, value.joinToString(",")).apply()
        }

    // ── N-UPD-004 v3（v0.12.20）· 实验全量下线裁决（用户指令：「下载速度
    //    还没之前快，恢复之前的下载方式，实验性内容直接不要了」）：加速
    //    机制整体移除，下载回退 v0.11.49 基线（单连接断点续传 + 整包缓存
    //    命中秒回 + 跨版本补丁链一次合成）。旧键 update_fast_* / 自动预热
    //    残值停读停写（SharedPreferences 残值无害，自然过期）。

    private var _lastCheckSummary by mutableStateOf(prefs.getString(KEY_LAST_CHECK, null) ?: "尚未检查")

    /** 上次检查结果摘要（人话）。 */
    var lastCheckSummary: String
        get() = _lastCheckSummary
        set(value) {
            _lastCheckSummary = value
            prefs.edit().putString(KEY_LAST_CHECK, value).apply()
        }

    private var _lastCheckAt by mutableStateOf(prefs.getLong(KEY_LAST_CHECK_AT, 0L))

    var lastCheckAt: Long
        get() = _lastCheckAt
        set(value) {
            _lastCheckAt = value
            prefs.edit().putLong(KEY_LAST_CHECK_AT, value).apply()
        }

    private var _onboardingCompleted by mutableStateOf(prefs.getBoolean(KEY_ONBOARDING_DONE, false))

    /** 首启新手引导（权限一站式）是否已完成 —— 未完成不进主界面。 */
    var onboardingCompleted: Boolean
        get() = _onboardingCompleted
        set(value) {
            _onboardingCompleted = value
            prefs.edit().putBoolean(KEY_ONBOARDING_DONE, value).apply()
        }

    private var _downloadMirror by mutableStateOf(
        prefs.getString(KEY_DOWNLOAD_MIRROR, com.abyss.tools.core.common.MIRROR_AUTO)
            ?: com.abyss.tools.core.common.MIRROR_AUTO,
    )

    private var _dynamicColor by mutableStateOf(prefs.getBoolean(KEY_DYNAMIC_COLOR, false))

    private var _monoTheme by mutableStateOf(prefs.getBoolean(KEY_MONO_THEME, false))

    private var _cyberpunkTheme by mutableStateOf(prefs.getBoolean(KEY_CYBERPUNK_THEME, false))

    private var _cyberpunkAccent by mutableStateOf(
        CyberpunkAccent.parse(prefs.getString(KEY_CYBERPUNK_ACCENT, null))
    )

    /**
     * 单色 Mono 主题档（ARC-012 D-8，v0.11.x）：默认关闭 —— 可选档 +
     * 灰度开关上线，关闭即回到现有 M3E 玻璃主题（回滚零成本）；开启时
     * 动态取色自动失效（零色相优先于壁纸种子色），玻璃收敛为中性实底。
     * ARC-014 D-1：与赛博档互斥（后开者胜）—— 写入侧经 [ThemeFlags]
     * 单点裁决，全局仅 默认 / Mono / 赛博 三合法态。
     */
    var monoTheme: Boolean
        get() = _monoTheme
        set(value) {
            val next = ThemeFlags(_monoTheme, _cyberpunkTheme).withMono(value)
            _monoTheme = next.mono
            _cyberpunkTheme = next.cyberpunk
            prefs.edit()
                .putBoolean(KEY_MONO_THEME, next.mono)
                .putBoolean(KEY_CYBERPUNK_THEME, next.cyberpunk)
                .apply()
        }

    /**
     * 霓虹夜城赛博主题档（ARC-014，v0.12.x）：默认关闭 —— 可选档 + 灰度
     * 开关上线，关闭即回到现有主题（回滚零成本）；开启时动态取色自动
     * 失效（主题语义优先于壁纸种子色），底栏换近黑实底 + 2dp 荧光黄指示
     * 条。互斥裁决同 [monoTheme]（后开者胜）。不强制灰度（ARC-014 裁决
     * 三）：外观背景用户偏好原样生效 —— 与 Mono 档 ADR-013-C 形成对照，
     * 赛博档靠霓虹三色 role 映射表达，不靠背景让位。
     */
    var cyberpunkTheme: Boolean
        get() = _cyberpunkTheme
        set(value) {
            val next = ThemeFlags(_monoTheme, _cyberpunkTheme).withCyberpunk(value)
            _monoTheme = next.mono
            _cyberpunkTheme = next.cyberpunk
            prefs.edit()
                .putBoolean(KEY_MONO_THEME, next.mono)
                .putBoolean(KEY_CYBERPUNK_THEME, next.cyberpunk)
                .apply()
        }

    /**
     * 霓虹夜城强调色子档（ARC-014 M3 D-13，v0.12.20）：义眼红（视频红态，
     * 默认）/ 霓虹青（视频青态）/ 荧光黄（M2 存量档）三选 —— 同一套布局
     * 仅替换强调色族（视频「区域状态整体换色」语义）。仅赛博档开启时生效；
     * 未知 / 损坏持久化值经 [CyberpunkAccent.parse] fail-closed 回落义眼红档。
     */
    var cyberpunkAccent: CyberpunkAccent
        get() = _cyberpunkAccent
        set(value) {
            _cyberpunkAccent = value
            prefs.edit().putString(KEY_CYBERPUNK_ACCENT, value.key).apply()
        }

    private var _secureScreen by mutableStateOf(prefs.getBoolean(KEY_SECURE_SCREEN, false))

    /**
     * 防截屏 FLAG_SECURE（N-PRV-001 FR-001）：作用于本 App 窗口，
     * 状态持久化；MainActivity 按此值重算窗口 flag（开关即时生效）。
     */
    var secureScreen: Boolean
        get() = _secureScreen
        set(value) {
            _secureScreen = value
            prefs.edit().putBoolean(KEY_SECURE_SCREEN, value).apply()
        }

    /**
     * 跟随壁纸动态取色（v0.8.0，Material You）：Android 12+ 生效 ——
     * 整套 M3 色板从壁纸种子色派生；老系统 / 关闭时回落深渊默认色板。
     * 学习 Google 的个性化色彩语言，装饰层 fail-open（能力缺失不闪退）。
     */
    var dynamicColor: Boolean
        get() = _dynamicColor
        set(value) {
            _dynamicColor = value
            prefs.edit().putBoolean(KEY_DYNAMIC_COLOR, value).apply()
        }

    /**
     * 下载镜像偏好（v0.7.0）：镜像 id 或 "auto"（延迟择优）。
     * 插件中心与更新通道共用；MirrorRouter 实时读取。
     */
    var downloadMirror: String
        get() = _downloadMirror
        set(value) {
            _downloadMirror = value
            prefs.edit().putString(KEY_DOWNLOAD_MIRROR, value).apply()
        }

    private var _navIndicatorStyle by mutableStateOf(
        com.abyss.tools.core.common.AbyssIndicatorStyle.from(
            prefs.getString(KEY_NAV_INDICATOR_STYLE, null),
        ),
    )

    /**
     * 底栏滑动指示器渲染档位（FEAT-033）：只存字符串 "frosted"/"clear"
     * （不存 ordinal / 类名）；读取端 fail-closed —— 任何非两值字符串
     * （含空串 / 旧版残留 / 被篡改）经 AbyssIndicatorStyle.from 回退
     * FROSTED，不抛、不写回覆盖用户原值（下次读仍回退）。
     */
    var navIndicatorStyle: com.abyss.tools.core.common.AbyssIndicatorStyle
        get() = _navIndicatorStyle
        set(value) {
            _navIndicatorStyle = value
            prefs.edit().putString(KEY_NAV_INDICATOR_STYLE, value.storageValue).apply()
        }

    private var _launcherIcon by mutableStateOf(
        com.abyss.tools.core.common.LauncherIcon.from(prefs.getString(KEY_LAUNCHER_ICON, null)),
    )

    /**
     * 桌面图标档位（FEAT-036）：只存字符串
     * "girl"/"boy"/"cyan"/"red"/"blue"；fail-closed 回退默认档。显示缓存 ——
     * 真值以 LauncherIconGateway 的组件启停态为准（apply 成功后才写回）。
     */
    var launcherIcon: com.abyss.tools.core.common.LauncherIcon
        get() = _launcherIcon
        set(value) {
            _launcherIcon = value
            prefs.edit().putString(KEY_LAUNCHER_ICON, value.storageValue).apply()
        }

    // ── N-ICON-002：自定义图片模式（用户意图标记，真值以组件态为准）──

    private var _iconCustomMode by mutableStateOf(
        prefs.getBoolean(KEY_ICON_CUSTOM_MODE, false),
    )

    /**
     * 自定义图片模式（FR-004）：true = 用户已确认「钉自定义图 + 隐匿原图标」。
     * 恢复三入口（深链 / 隐匿开关 / 点少女）均清零；显示真值仍以
     * LauncherIconGateway 组件态（全部别名 DISABLED）为准。
     */
    var iconCustomMode: Boolean
        get() = _iconCustomMode
        set(value) {
            _iconCustomMode = value
            prefs.edit().putBoolean(KEY_ICON_CUSTOM_MODE, value).apply()
        }

    // ── N-BG-009：.mpkg 全机扫描与关联打开 ──────────────────────

    /**
     * 通道 B 已授权目录树（≤8 棵；SAF 持久授权 URI —— 扫描发起时读取，
     * 非响应式：新增 / 删除目录后重扫即可生效）。
     */
    var mpkgScanTreeUris: List<String>
        get() = prefs.getStringSet(KEY_MPKG_SCAN_TREES, emptySet())?.toList() ?: emptyList()
        set(value) {
            prefs.edit().putStringSet(KEY_MPKG_SCAN_TREES, value.toSet()).apply()
        }

    /**
     * 「取消关联」开关（默认开；实际组件启停由 app 壳网关执行，
     * 本仓只存偏好）。
     */
    var mpkgOpenAssociation: Boolean
        get() = prefs.getBoolean(KEY_MPKG_OPEN_ASSOCIATION, true)
        set(value) {
            prefs.edit().putBoolean(KEY_MPKG_OPEN_ASSOCIATION, value).apply()
        }

    private companion object {
        const val KEY_GLASS_INTENSITY = "glass_intensity"
        const val KEY_GLASS_CHROMATIC = "glass_chromatic"
        const val KEY_GLASS_EDGE_GLOW = "glass_edge_glow"
        const val KEY_GLASS_EDGE_LIGHT_ENABLED = "glass_edge_light_enabled"
        const val KEY_GLASS_TINT_OPACITY = "glass_tint_opacity"
        const val KEY_GLASS_BLUR_SCALE = "glass_blur_scale"
        const val KEY_GLASS_LENS_SCALE = "glass_lens_scale"
        const val KEY_GLASS_DROPLET_MAGNIFY = "glass_droplet_magnify"
        const val KEY_GLASS_EDGE_TINT = "glass_edge_tint"
        const val KEY_CHECK_ON_LAUNCH = "check_updates_on_launch"
        const val KEY_LAST_CHECK = "last_check_summary"
        const val KEY_LAST_CHECK_AT = "last_check_at"

        // N-UPD-004 v3：update_fast_* 五键与加速机制全量下线（停读停写）。
        const val KEY_ONBOARDING_DONE = "onboarding_completed"

        // ── N-UI-003 R08：快捷工具自定义 ──────────────────
        const val KEY_QUICK_TOOLS = "quick_tool_ids"
        const val KEY_DOWNLOAD_MIRROR = "download_mirror"
        const val KEY_DYNAMIC_COLOR = "dynamic_color"
        const val KEY_MONO_THEME = "theme_mono"
        const val KEY_CYBERPUNK_THEME = "theme_cyberpunk"

        /** ARC-014 M3 D-13：强调色子档持久化键（eye_red / neon_cyan / flux_yellow）。 */
        const val KEY_CYBERPUNK_ACCENT = "theme_cyberpunk_accent"
        const val KEY_SECURE_SCREEN = "secure_screen"
        const val KEY_NAV_INDICATOR_STYLE = "nav_indicator_style"
        const val KEY_LAUNCHER_ICON = "launcher_icon"
        const val KEY_ICON_CUSTOM_MODE = "icon_custom_mode"

        // ── N-BG-009：扫描目录树 + 外部关联打开 ──────────
        const val KEY_MPKG_SCAN_TREES = "mpkg_scan_tree_uris"
        const val KEY_MPKG_OPEN_ASSOCIATION = "mpkg_open_association"

        // ── DC-013 · abyss-appearance-prefs-v1（ARC-013 §5.2 全表）──────
        const val KEY_BG_ENABLED = "appearance_bg_enabled"
        const val KEY_BG_URI = "appearance_bg_uri"
        const val KEY_BG_SCALE = "appearance_bg_scale"
        const val KEY_BG_GRAYSCALE = "appearance_bg_grayscale"
        const val KEY_BG_BLUR_ENABLED = "appearance_bg_blur_enabled"
        const val KEY_BG_BLUR_RADIUS = "appearance_bg_blur_radius"
        const val KEY_BG_BLUR_TARGET = "appearance_bg_blur_target"
        const val KEY_BG_SCRIM = "appearance_bg_scrim"
        // N-WP-006 · 存量蒙层一次性迁移幂等 flag（只跑一次）
        const val KEY_BG_SCRIM_V3_MIGRATED = "appearance_bg_scrim_v3_migrated"
        const val KEY_BG_QUALITY = "appearance_bg_quality"
        const val KEY_BG_FIT = "appearance_bg_fit"
        const val KEY_BG_OFFSET_X = "appearance_bg_offset_x"
        const val KEY_BG_OFFSET_Y = "appearance_bg_offset_y"

        // ── DC-019 · abyss-appearance-prefs-v2（第七轮方案 §6，P1）──
        // 四层效果分层新键（高斯 / 磨砂 / 蒙层 / 玻璃采样）+ 应用内壁纸
        // 浅色蒙层；旧键（blur_enabled / blur_radius 等）保留一版不删。
        const val KEY_BG_GAUSSIAN_ENABLED = "appearance_bg_gaussian_enabled"
        const val KEY_BG_GAUSSIAN_PROFILE = "appearance_bg_gaussian_profile"
        const val KEY_BG_FROST_ENABLED = "appearance_bg_frost_enabled"
        const val KEY_BG_FROST_INTENSITY = "appearance_bg_frost_intensity"
        const val KEY_BG_SCRIM_ENABLED = "appearance_bg_scrim_enabled"
        const val KEY_WALLPAPER_GLASS_SNAPSHOT_SCALE = "wallpaper_glass_snapshot_scale"
        const val KEY_WALLPAPER_IN_APP_SCRIM_LIGHT = "wallpaper_in_app_scrim_light"

        // N-BG-010（FR-010 · P4）：壁纸源总控卡选择（AUTO = 推导模式默认）。
        const val KEY_WALLPAPER_SOURCE_CHOICE = "wallpaper_source_choice"

        // N-WP-008 M0（§6.4）：系统壁纸桥总开关（默认 false）。
        const val KEY_WALLPAPER_BRIDGE_ENABLED = "bridge_enabled"
    }
}

private sealed interface CheckUi {
    data object Idle : CheckUi
    data object Checking : CheckUi
    data object UpToDate : CheckUi
    data class Available(
        val manifest: VersionManifest,
        val patchApplicable: Boolean,
        /** BUG-P1（补丁更新排查报告 §三）：可用补丁不再在映射时丢弃。 */
        val patch: PatchInfo? = null,
        /** P0 硬卡死修复（N-UPD-004 0.4）：补丁链全路径 —— 调用方沿链一次
         * 合成到终态后安装（首跳中间产物会被期望门禁拒且旧链无回退）。 */
        val patchChain: List<PatchInfo> = emptyList(),
    ) : CheckUi
    data class Failed(val message: String) : CheckUi
}

/** 自更新整包下载安装阶段。 */
private enum class SelfUpdatePhase { IDLE, DOWNLOADING, INSTALLING, DONE, FAILED }

/**
 * 设置分区注册表（FEAT-035，设计语言参考 Ultra-Guru/Android-Guru-Agent
 * 设置中心 —— 用户自有项目授权借鉴；实现贴合深渊工具手动 DI 轻壳）。
 *
 * sectionId 是返回栈序列化 token 的一部分（`settings:<sectionId>`），
 * 未知 id 在 AbyssRoot restore 处 fail-closed 丢弃。
 */
object SettingsSections {
    const val PERMISSION = "permission"
    const val APPEARANCE = "appearance"
    const val UPDATE = "update"
    const val SESSION = "session"
    const val DIAGNOSTICS = "diagnostics"
    const val ABOUT = "about"

    data class Entry(
        val id: String,
        val iconKey: String,
        val title: String,
    )

    // UI-001：Entry.summary 装饰字段删除 —— 分区入口卡只留图标 + 标题。
    val ALL: List<Entry> = listOf(
        Entry(PERMISSION, "security", "权限"),
        Entry(APPEARANCE, "wallpaper", "界面"),
        Entry(UPDATE, "update", "更新"),
        Entry(SESSION, "history", "会话"),
        // U3 收口（M3E 改版 §5 诊断中心行）：DiagnosticsLog 首个真实渲染页
        Entry(DIAGNOSTICS, "bug_report", "诊断"),
        Entry(ABOUT, "info", "关于"),
    )

    fun byId(id: String): Entry? = ALL.firstOrNull { it.id == id }
}

@Composable
fun SettingsScreen(
    settings: SettingsRepository,
    onOpenSection: (String) -> Unit,
    launcherIcons: LauncherIconGateway,
    bottomClearance: Dp,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Column(Modifier.statusBarsPadding().padding(horizontal = 20.dp)) {
                Spacer(Modifier.size(10.dp))
                Text(
                    text = "设置",
                    style = MaterialTheme.typography.headlineSmall,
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
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                // 分区入口卡（FEAT-035）：错峰 Box 只包卡片（标题在页头，
                // 不与卡片同框 —— v0.9.x「文字重叠」病灶防线）。
                items(
                    count = SettingsSections.ALL.size,
                    key = { index -> "section-${SettingsSections.ALL[index].id}" },
                ) { index ->
                    val entry = SettingsSections.ALL[index]
                    Box(Modifier.fillMaxWidth().entranceStagger(index)) {
                        ListRowCard(
                            icon = AbyssIcons.icon(entry.iconKey),
                            title = entry.title,
                            onClick = { onOpenSection(entry.id) },
                        )
                    }
                }
            }
        }

        // 沉在悬浮玻璃底栏上方（bottomClearance 与列表底部预留同一基准），
        // 瞬时确认不遮挡列表关键内容。
        SnackbarHost(
            hostState = remember { SnackbarHostState() },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(start = 16.dp, end = 16.dp, bottom = bottomClearance),
        )
    }
}

/** 设置分区子页公共页头（与 NavHub DetailHeader 同构；settings 模块独立持有）。 */
@Composable
internal fun SettingsDetailHeader(title: String, onBack: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            // N-UI-002 FR-003：标题显式取色（onSurface）
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

/**
 * 设置分区子页（FEAT-035 FR-003）：能力零删减重组 —— 全部既有设置项
 * 语义与行为逐字不变（FR-005 零回归底线）；未知 sectionId 诚实报错
 * （fail-closed，不猜）。
 */
@Composable
fun SettingsSectionScreen(
    sectionId: String,
    settings: SettingsRepository,
    updateManager: UpdateManager,
    versionName: String,
    launcherIcons: LauncherIconGateway,
    onClearPluginCache: () -> Unit,
    onRestartOnboarding: (() -> Unit)?,
    /** N-EXP-002：统一会话日志（撤销中心数据源，app 壳注入全局单例）。 */
    sessionLog: SessionLog? = null,
    /** N-EXP-002：撤销回调（app 壳接 UndoCenter，返回人话结果）。 */
    onUndoEvent: (suspend (String) -> String)? = null,
    onBack: () -> Unit,
    // N-BG-001 §3.2：动态背景仓储注入（系统壁纸桥一键启动的源联动；
    // N-WP-009 v2 后壁纸与背景页/壁纸源总控卡下线，仅桥卡消费）。
    backgroundRepository: BackgroundRepository? = null,
    // N-UI-006：自定义壁纸状态注入（应用内壁纸控制器；app 壳单点接线）。
    wallpaper: InAppWallpaperController? = null,
    /** N-UI-005：外观三级详情页入口（app 壳 push Screen.AppearanceDetail）。 */
    onOpenAppearanceDetail: ((String) -> Unit)? = null,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
    ) {
        SettingsDetailHeader(
            title = SettingsSections.byId(sectionId)?.title ?: "设置",
            onBack = onBack,
        )
        when (sectionId) {
            SettingsSections.PERMISSION -> PermissionSectionPage(
                settings = settings,
                onRestartOnboarding = onRestartOnboarding,
            )
            SettingsSections.APPEARANCE -> AppearanceSectionPage(
                settings = settings,
                launcherIcons = launcherIcons,
                onOpenAppearanceDetail = onOpenAppearanceDetail,
                backgroundRepository = backgroundRepository,
                wallpaper = wallpaper,
            )
            SettingsSections.UPDATE -> UpdateSectionPage(
                settings = settings,
                updateManager = updateManager,
                versionName = versionName,
                onClearPluginCache = onClearPluginCache,
            )
            SettingsSections.ABOUT -> AboutSectionPage(
                versionName = versionName,
            )
            SettingsSections.SESSION -> if (sessionLog != null && onUndoEvent != null) {
                SessionSectionPage(
                    sessionLog = sessionLog,
                    onUndoEvent = onUndoEvent,
                )
            } else {
                Column(Modifier.padding(20.dp)) {
                    Text(
                        text = "会话日志未初始化",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            // U3 收口（M3E 改版 §5 诊断中心行）：诊断时间线（ListItem 三行 +
            // 级别徽章 + 筛选 + FloatingToolbar 导出）
            SettingsSections.DIAGNOSTICS -> DiagnosticsSectionPage()
            else -> Column(Modifier.padding(20.dp)) {
                Text(
                    text = "未知设置分区：$sectionId",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

@Composable
private fun PermissionSectionPage(
    settings: SettingsRepository,
    onRestartOnboarding: (() -> Unit)?,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp)
            .padding(bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SectionHeader(title = "权限与引导")
        // N-PRV-001：防截屏开关（零授权；隐私守卫页同款状态源）
        Box(Modifier.fillMaxWidth().entranceStagger(0)) {
            SecureScreenCard(settings)
        }
        if (onRestartOnboarding != null) {
            Box(Modifier.fillMaxWidth().entranceStagger(1)) {
                OnboardingSectionCard(onRestart = onRestartOnboarding)
            }
        }
    }
}

@Composable
private fun SecureScreenCard(settings: SettingsRepository) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = "防截屏（FLAG_SECURE）",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    // N-UI-002 FR-003：标题显式取色（onSurface）
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "系统截图 / 录屏 / 最近任务缩略图无法捕获本 App 内容",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = settings.secureScreen,
                onCheckedChange = { settings.secureScreen = it },
            )
        }
    }
}

@Composable
private fun AppearanceSectionPage(
    settings: SettingsRepository,
    launcherIcons: LauncherIconGateway,
    onOpenAppearanceDetail: ((String) -> Unit)? = null,
    // N-BG-001 §3.2：动态背景仓储（系统壁纸桥一键启动的源联动消费）。
    backgroundRepository: BackgroundRepository? = null,
    // N-UI-006：自定义壁纸状态徽章（应用内壁纸控制器注入；null = 未接线）。
    wallpaper: InAppWallpaperController? = null,
) {
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    Box(Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SectionHeader(title = "外观")
            // ARC-012 §12.4：单色 Mono 开关（灰度入口，theme_mono_v1 控制
            // 可见性；关闭即回滚，无需回滚二进制）
            if (THEME_MONO_V1) {
                Box(Modifier.fillMaxWidth().entranceStagger(0)) {
                    MonoThemeCard(settings)
                }
            }
            // ARC-014 §9：霓虹夜城赛博档开关（灰度入口，theme_cyberpunk_v1
            // 控制可见性；与单色界面互斥 —— 后开者胜，裁决在仓储写入侧）
            if (THEME_CYBERPUNK_V1) {
                Box(Modifier.fillMaxWidth().entranceStagger(1)) {
                    CyberpunkThemeCard(settings)
                }
            }
            // N-WP-008 补丁（用户反馈）：系统壁纸桥独立一键启动卡 —— 与
            // 「单色界面」同级的专属入口：一键启动 = 显式选「系统桥」
            //（透传最高优先级，AUTO 下动态媒体在位时让位的规则不再挡路）；
            // 一键停止 = 回 AUTO 显式回滚（旧源参数偏好保留，零成本切回）。
            // N-WP-009 v2（2026-12-11 · 用户指令「删掉壁纸与背景、壁纸源
            // 整个模块」）：壁纸源总控卡随分区重组下线，本卡保留为唯一
            // 壁纸源快捷开关。
            if (WALLPAPER_BRIDGE_V1) {
                Box(Modifier.fillMaxWidth().entranceStagger(2)) {
                    WallpaperBridgeCard(
                        settings = settings,
                        backgroundRepository = backgroundRepository,
                        onFeedback = { message ->
                            scope.launch { snackbarHostState.showSnackbar(message) }
                        },
                    )
                }
            }
            // N-WP-009 v2 · 三级详情入口：壁纸链收敛为「自定义壁纸」三级页
            //（应用内壁纸主体，N-UI-006 迁入）+ 玻璃与液滴 / 应用图标；
            // 壁纸源总控卡与「壁纸与背景」页随用户指令下线；
            // 「换页动效」页随 N-ANIM-003 整体下线（2026-12-11 用户指令）。
            AppearanceDetailPages.ALL.forEachIndexed { index, entry ->
                Box(Modifier.fillMaxWidth().entranceStagger(3 + index)) {
                    AppearanceDetailEntryCard(
                        entry = entry,
                        settings = settings,
                        wallpaper = wallpaper,
                        onClick = { onOpenAppearanceDetail?.invoke(entry.id) },
                    )
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }
}

/**
 * N-UI-005 · 外观分区三级页面目录（设置 → 界面 → 详情）。
 *
 * pageId 进返回栈 token（`appearance:` 前缀）与 SaveableStateProvider 键
 * —— 未知 id fail-closed 丢弃（与 SettingsSections 同纪律）；app 壳
 * 序列化恢复时经 [byId] 校验，本对象是唯一事实源。
 *
 * N-WP-009 v2（2026-12-11）：WALLPAPER 页由「壁纸与背景」改为「自定义壁纸」
 *（应用内壁纸主体迁入，pageId 字符串不变 —— 返回栈 token / 键存量兼容）；
 * N-ANIM-003 `motion` 换页动效页已随换页动效整体下线删除（2026-12-11
 * 用户指令「删掉换页动效」，存量 token fail-closed 丢弃）。
 */
object AppearanceDetailPages {
    /** 自定义壁纸：用户自选本地图片 / 视频（预览即所得 → 一键应用）。 */
    const val WALLPAPER = "wallpaper"

    /** 玻璃与液滴：强度三参 / 色散 / 边缘光 / 指示器 / 采样档。 */
    const val GLASS = "glass"

    /** 应用图标：少女 / 自定义图片 / 隐匿模式（N-ICON-002 精简版）。 */
    const val ICONS = "icons"

    data class Entry(
        val id: String,
        val iconKey: String,
        val title: String,
    )

    val ALL: List<Entry> = listOf(
        Entry(WALLPAPER, "wallpaper", "自定义壁纸"),
        Entry(GLASS, "brush", "玻璃与液滴"),
        Entry(ICONS, "apps", "应用图标"),
    )

    fun byId(id: String): Entry? = ALL.firstOrNull { it.id == id }
}

/**
 * N-UI-005 · 三级入口卡：图标 + 标题 + 实时状态徽章（ListRowCard 形制，
 * 与设置分区入口同款按压反馈；徽章读各自域的 Compose 状态即时刷新）。
 */
@Composable
private fun AppearanceDetailEntryCard(
    entry: AppearanceDetailPages.Entry,
    settings: SettingsRepository,
    wallpaper: InAppWallpaperController? = null,
    onClick: () -> Unit,
) {
    val mono = LocalMonoTheme.current
    ListRowCard(
        icon = AbyssIcons.icon(entry.iconKey),
        title = entry.title,
        badge = {
            StatusChip(
                text = when (entry.id) {
                    // N-UI-006：自定义壁纸徽章 = 应用内壁纸生效态（Mono 让位诚实展示）。
                    AppearanceDetailPages.WALLPAPER ->
                        if (wallpaper != null && wallpaper.enabled && !mono) "生效中" else "未启用"
                    AppearanceDetailPages.GLASS ->
                        String.format(Locale.ROOT, "%.1f×", settings.glassIntensity)
                    // N-ICON-002：图标区徽章自定义态感知（偏好缓存口径）
                    else -> if (settings.iconCustomMode) "自定义" else settings.launcherIcon.label
                },
                tone = ChipTone.INFO,
            )
        },
        onClick = onClick,
    )
}

/**
 * N-UI-005 · 外观三级详情页（FEAT-035 分区页之下再一级）：
 *  - 自定义壁纸：用户自选本地图片 / 视频（N-WP-009 v3，预览即所得）；
 *  - 玻璃与液滴：玻璃调校卡（含断路器横幅）+ 采样档 / 浅色蒙层；
 *  - 应用图标：少女 + 自定义图片 + 隐匿模式（N-ICON-002 精简版）。
 * 未知 pageId 诚实报错（fail-closed，与 SettingsSectionScreen 同纪律）。
 */
@Composable
fun AppearanceDetailScreen(
    pageId: String,
    settings: SettingsRepository,
    launcherIcons: LauncherIconGateway,
    onBack: () -> Unit,
    // N-UI-006 · 自定义壁纸页注入（feature:settings → feature:wallpaper 既有依赖，
    // app 壳单点接线；null = 未接线诚实报错，不静默空白）。
    wallpaper: InAppWallpaperController? = null,
    staticBackgroundActive: Boolean = false,
    dynamicBackgroundActive: Boolean = false,
    onYieldDynamicBackground: () -> Unit = {},
) {
    Column(modifier = Modifier.fillMaxSize()) {
        SettingsDetailHeader(
            title = AppearanceDetailPages.byId(pageId)?.title ?: "外观",
            onBack = onBack,
        )
        when (pageId) {
            AppearanceDetailPages.WALLPAPER -> if (wallpaper != null) {
                CustomWallpaperPage(
                    wallpaper = wallpaper,
                    staticBackgroundActive = staticBackgroundActive,
                    dynamicBackgroundActive = dynamicBackgroundActive,
                    onYieldDynamicBackground = onYieldDynamicBackground,
                )
            } else {
                Column(Modifier.padding(20.dp)) {
                    Text(
                        text = "壁纸控制器未接线",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            AppearanceDetailPages.GLASS -> GlassDetailPage(settings)
            AppearanceDetailPages.ICONS -> IconsDetailPage(
                settings = settings,
                launcherIcons = launcherIcons,
            )
            else -> Column(Modifier.padding(20.dp)) {
                Text(
                    text = "未知外观详情页：$pageId",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

/**
 * 三级页 · 自定义壁纸（N-WP-009 v2：应用内壁纸主体迁入设置，页头由设置壳承载）。
 * 旧「壁纸与背景」页（背景与模糊卡 + 动态背景卡）随 2026-12-11 用户指令
 * 「删掉壁纸与背景、壁纸源整个模块」显式下线，由本页接续承载壁纸入口。
 */
@Composable
private fun CustomWallpaperPage(
    wallpaper: InAppWallpaperController,
    staticBackgroundActive: Boolean,
    dynamicBackgroundActive: Boolean,
    onYieldDynamicBackground: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        CustomWallpaperBody(
            wallpaper = wallpaper,
            staticBackgroundActive = staticBackgroundActive,
            dynamicBackgroundActive = dynamicBackgroundActive,
            onYieldDynamicBackground = onYieldDynamicBackground,
        )
    }
}

/** 三级页 · 玻璃与液滴（断路器横幅 + 强度三参 + 边缘光 + 指示器 + 采样档）。 */
@Composable
private fun GlassDetailPage(settings: SettingsRepository) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp)
            .padding(bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SectionHeader(title = "玻璃与液滴")
        Box(Modifier.fillMaxWidth().entranceStagger(0)) {
            GlassIntensityCard(settings)
        }
    }
}

/** 三级页 · 应用图标（少女 + 自定义图片 + 隐匿模式，N-ICON-002 精简版）。 */
@Composable
private fun IconsDetailPage(
    settings: SettingsRepository,
    launcherIcons: LauncherIconGateway,
) {
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    Box(Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SectionHeader(title = "应用图标")
            Box(Modifier.fillMaxWidth().entranceStagger(0)) {
                LauncherIconCard(
                    settings = settings,
                    launcherIcons = launcherIcons,
                    onFeedback = { message ->
                        scope.launch { snackbarHostState.showSnackbar(message) }
                    },
                )
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }
}

/**
 * ARC-012 §12.4 · theme_mono_v1 灰度 flag：控制设置页「单色界面」入口
 * 可见性（编译期开关，出现对比度 / 门禁 / 真机回归问题时置 false 即回
 * 到现有 M3E 玻璃主题，无需回滚二进制）。稳定后再讨论是否默认开启。
 */
private const val THEME_MONO_V1 = true

/**
 * ARC-014 §9 · theme_cyberpunk_v1 灰度 flag：控制设置页「霓虹夜城」入口
 * 可见性（编译期开关，出现对比度 / 门禁 / 真机回归问题时置 false 即
 * 回到现有主题，无需回滚二进制）。与 THEME_MONO_V1 相互独立：两卡同屏
 * 可见，档位互斥由仓储写入侧裁决（后开者胜）。
 */
private const val THEME_CYBERPUNK_V1 = true

/**
 * N-WP-009 v2（2026-12-11）· wallpaper_bridge_v1 灰度 flag：控制设置页
 * 「系统壁纸桥」一键启动卡可见性（编译期开关；出现回归置 false 即整卡
 * 下线，回滚零成本）。appearance_bg_v1 / dynamic_bg_v1 / wallpaper_v2_v1
 * 三 flag 随「壁纸与背景」页与壁纸源总控卡下线同批删除。
 */
private const val WALLPAPER_BRIDGE_V1 = true

/**
 * N-WP-009 v2（2026-12-11 · 用户指令「删掉壁纸与背景、壁纸源整个模块」）：
 * `WallpaperSourceCard`（壁纸源总控卡，四选一 + 状态诊断 + 一键修复）显式
 * 删除 —— 壁纸源快捷入口收敛为系统壁纸桥一键启动卡；裁决内核
 * （WallpaperSourceResolver）与存量偏好原样生效，状态诊断行保留在诊断中心。
 */

/**
 * N-WP-008 补丁（用户反馈）· 系统壁纸桥独立一键启动卡（与「单色界面」同级）。
 *
 *  - 一键启动 = [startWallpaperBridge] 显式选「系统桥」：透传升为最高优先级
 *    （AUTO 推导下动态媒体在位时桥让位 ——「开了桥没反应」的让位规则
 *    不再挡路）、旧源开关联动关闭（旧源参数偏好保留，回滚 = 切回零
 *    成本）、桥开关联动打开（探针因 bridgeEnabled 键控即时重跑）；
 *  - 一键停止 = 桥关 + 回 AUTO：不动其他源偏好，按钮语境下给人话反馈；
 *  - 状态行 + T1 色点保留（resolver 终裁结论同源回显，§5.5 文案表）；
 *  - 诚实口径（M1 更新）：透传态玻璃经 T2 位图镜像折射系统壁纸
 *    （静态快照，玻璃调校照常生效）；镜像不可得（动态壁纸无快照 /
 *    OEM 拒读）时玻璃回落 M3 卡面 —— 不冒充实时折射。
 */
@Composable
private fun WallpaperBridgeCard(
    settings: SettingsRepository,
    backgroundRepository: BackgroundRepository?,
    onFeedback: (String) -> Unit,
) {
    val resolution = LocalWallpaperResolution.current
    val theme = LocalWallpaperThemeSnapshot.current
    val bridgeOn = settings.bridgeEnabled

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = "系统壁纸桥（透传）",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "一键把桌面壁纸透入应用背景，动态壁纸照常动",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Button(
                onClick = {
                    if (bridgeOn) {
                        // 停止：桥关 + 回 AUTO（不动其他源偏好；按钮语境给人话反馈）。
                        settings.bridgeEnabled = false
                        settings.wallpaperSourceChoice = WallpaperSourceChoice.AUTO
                        onFeedback("已停止透传：回退到既有背景链（偏好保留）")
                    } else {
                        startWallpaperBridge(
                            settings = settings,
                            backgroundRepository = backgroundRepository,
                            onFeedback = onFeedback,
                        )
                    }
                },
            ) {
                Text(if (bridgeOn) "停止" else "一键启动")
            }
        }

        if (bridgeOn) {
            // 状态行：resolver 终裁结论（同源状态卡，S3/S5 纪律）。
            val status = when {
                resolution == null -> "裁决未接线"
                resolution.renderedSource == WallpaperSourceKind.SYSTEM_TRANSPARENCY ->
                    "透传壁纸中（含动态壁纸）"
                resolution.requested == WallpaperSourceKind.SYSTEM_TRANSPARENCY ->
                    "本机型不支持透传，已按壁纸配色显示"
                else -> "透传候选待命中（动态背景优先时让位）"
            }
            Text(
                text = status,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // T1 语义色点（零权限 WallpaperColors；26 无通道时如实缺席）。
            if (theme != null) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (theme.isLive) "动态壁纸 · 语义色" else "语义色",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    listOfNotNull(
                        theme.primaryColor,
                        theme.secondaryColor,
                        theme.tertiaryColor,
                    ).forEach { argb ->
                        Box(
                            modifier = Modifier
                                .size(14.dp)
                                .clip(MaterialTheme.shapes.small)
                                .background(
                                    androidx.compose.ui.graphics.Color(argb)
                                        .copy(alpha = 1f),
                                ),
                        )
                    }
                }
            }
        }
    }
}

/** 系统壁纸桥一键启动（N-WP-009 v2：applySourceChoice 桥分支收口单助手）。 */
private fun startWallpaperBridge(
    settings: SettingsRepository,
    backgroundRepository: BackgroundRepository?,
    onFeedback: (String) -> Unit,
) {
    val controller = InAppWallpaperController.liveOrNull()
    // 源联动：关旧源（开新源 = 桥；旧源参数偏好保留不删，回滚零成本）。
    settings.bgEnabled = false
    controller?.disable()
    backgroundRepository?.update { it.copy(enabled = false) }
    settings.bridgeEnabled = true
    settings.wallpaperSourceChoice = WallpaperSourceChoice.SYSTEM_BRIDGE
    onFeedback("系统桥已启用：桌面壁纸将透入应用背景")
}

/**
 * N-WP-009 v2：`DynamicBackgroundUnavailableCard` 与 `BackgroundBlurCard`
 * （背景与模糊卡）随「壁纸与背景」页下线同批删除；静态背景仍可经壁纸包
 * 直通（MpkgOpenActivity / MpkgScanScreen）设置，调校项回默认值。
 */

/**
 * 单色界面开关（ARC-012 D-8）：零色相黑白灰主题档 —— 开启后动态取色
 * 自动失效、玻璃底栏收敛为中性实底；关闭即回到现有玻璃主题。
 */
@Composable
private fun MonoThemeCard(settings: SettingsRepository) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = "单色界面",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    // N-UI-002 FR-003：标题显式取色（onSurface）
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "零色相黑白灰主题 · 开启后动态取色自动失效",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = settings.monoTheme,
                onCheckedChange = { settings.monoTheme = it },
            )
        }
    }
}

/**
 * 霓虹夜城开关（ARC-014 D-3 → M3 D-13）：赛博朋克风主题档 —— 开启后动态
 * 取色自动失效、底栏换近黑实底 + 2dp 强调色指示条；与单色界面互斥
 * （后开者胜，写入侧经 ThemeFlags 单点裁决）；关闭即回到现有主题。
 * M3：开启后展开「强调色」子档三选（义眼红 / 霓虹青 / 荧光黄，视频红青
 * 双态换装复刻）—— 切换即整树换色 + 一次性 glitch 换装转场。
 */
@Composable
private fun CyberpunkThemeCard(settings: SettingsRepository) {
    val accent = settings.cyberpunkAccent
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = "霓虹夜城",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    // N-UI-002 FR-003：标题显式取色（onSurface）
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "赛博霓虹三色主题 · 与单色界面互斥",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = settings.cyberpunkTheme,
                onCheckedChange = { settings.cyberpunkTheme = it },
            )
        }
        // ── ARC-014 M3 D-13：强调色子档三选（仅档内展开）─────────────
        // 视频「区域状态」换装复刻：义眼红（红态 · 默认）/ 霓虹青（青态）/
        // 荧光黄（M2 存量）。色样 = 各档 primary（token 经 CyberpunkAccent.swatch
        // 消费，业务页零硬编码）；选中态描边走 colorScheme.primary 同源。
        if (settings.cyberpunkTheme) {
            Spacer(Modifier.size(12.dp))
            Text(
                text = "强调色 // ACCENT",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.size(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CyberpunkAccent.entries.forEach { option ->
                    val selected = option == accent
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(MaterialTheme.shapes.small)
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .border(
                                width = if (selected) 1.5.dp else 1.dp,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.outlineVariant
                                },
                                shape = MaterialTheme.shapes.small,
                            )
                            .clickable(
                                onClickLabel = "切换强调色到${option.label}",
                                role = Role.Button,
                            ) { settings.cyberpunkAccent = option }
                            .padding(vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            Modifier
                                .size(18.dp)
                                .clip(MaterialTheme.shapes.extraSmall)
                                .background(option.swatch),
                        )
                        Text(
                            text = option.label,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = option.labelEn,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun UpdateSectionPage(
    settings: SettingsRepository,
    updateManager: UpdateManager,
    versionName: String,
    onClearPluginCache: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var checkUi by remember { mutableStateOf<CheckUi>(CheckUi.Idle) }

    // ── 更新日志查看 ─────────────────────────────────────────────────
    var showChangelog by remember { mutableStateOf(false) }
    var changelogState by remember { mutableStateOf<UiState<ChangelogManifest>>(UiState.Loading) }
    val openChangelog: () -> Unit = {
        showChangelog = true
        scope.launch {
            changelogState = updateManager.fetchChangelog().toUiState()
        }
    }

    // ── 自更新整包流水线 ─────────────────────────────────────────────
    var selfPhase by remember { mutableStateOf(SelfUpdatePhase.IDLE) }
    var selfProgress by remember { mutableFloatStateOf(-1f) }
    var selfFailure by remember { mutableStateOf<String?>(null) }
    // N-UPD-004（P4）：分阶段进度文本（清单 → 下载 → 校验 → 增量合成 → 安装）
    var selfStage by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current

    val downloadAndInstall: () -> Unit = {
        val state = checkUi as? CheckUi.Available
        val download = state?.manifest?.download
        val patchChain = state?.patchChain.orEmpty()
        val patch = state?.patch?.takeIf { it.baseSha256 != null }
        val busy = selfPhase == SelfUpdatePhase.DOWNLOADING ||
            selfPhase == SelfUpdatePhase.INSTALLING
        if (state != null && !busy && (download != null || patch != null)) {
            selfPhase = SelfUpdatePhase.DOWNLOADING
            selfFailure = null
            selfStage = "清单已验签，准备下载" // keep-text: N-UPD-004 阶段进度（清单阶段）
            scope.launch {
                // v0.7.8 管线：下载（.part 断点续传 + 原子落盘）→ SHA-256
                // 内聚校验（失败即弃缓存，不留 30 MB 坏文件占坑）→ 缓存命中
                // 秒回（安装失败重试不重付流量）；期望门禁在网关侧 ——
                // APK versionCode 必须与通道清单一致 + 拒绝降级包。
                val expectation = InstallExpectation(
                    expectedVersionCode = state.manifest.versionCode.toLong(),
                )
                // P0 硬卡死修复（N-UPD-004 0.4）：期望违约回退闩 —— 只允许
                // 自动改走整包一次；若整包也违约（通道级资产错位），如实
                // 失败展示，绝不无限「回退→安装→回退」循环。
                // Kotlin 局部函数不允许前向引用：installVerified 回退调用
                // 后声明的 downloadWholePackage 经由此变量间接分发。
                var expectationFallbackUsed = false
                var fallbackToWholePackage: suspend () -> Unit = {}
                suspend fun installVerified(file: File) {
                    selfPhase = SelfUpdatePhase.INSTALLING
                    val result = withContext(Dispatchers.IO) {
                        updateManager.installApk(file, expectation)
                    }
                    result
                        .onSuccess { selfPhase = SelfUpdatePhase.DONE }
                        .onFailure {
                            // P0 硬卡死修复（N-UPD-004 0.4）：装前期望违约（清单
                            // 声明与 APK 版本不一致）不再死胡同 —— 同一清单的
                            // 整包资产与声明恒一致，自动回退整包下载即自救
                            //（v0.11.89 → v0.11.91 跨版本链首跳被拒且无回退
                            // 的事故复盘；其余安装失败仍如实展示人话原因）。
                            if (it is InstallExpectationViolation && !expectationFallbackUsed) {
                                expectationFallbackUsed = true
                                selfPhase = SelfUpdatePhase.DOWNLOADING
                                selfStage = "版本校验未过，改走整包下载" // keep-text: N-UPD-004 阶段进度（期望违约回退）
                                fallbackToWholePackage()
                            } else {
                                selfPhase = SelfUpdatePhase.FAILED
                                // BUG-P0(补丁更新排查报告 §三):原始 message(含
                                // status=-2147483648 之类)直出 —— 改经分类器映射
                                // 为人话 + 可行动提示(UpdateFailureClassifier 的
                                // INSTALL_* 映射此前全仓无调用点)
                                selfFailure = UpdateFailureClassifier
                                    .classify(it).formatUserMessage()
                            }
                        }
                }
                suspend fun downloadWholePackage() {
                    val dl = download ?: run {
                        // 通道只有补丁资产而无整包时的诚实兜底文案
                        selfPhase = SelfUpdatePhase.FAILED
                        selfFailure = "通道未发布整包资产，且增量合成不可用 —— 请稍后重试" // keep-text: 错误：fail-closed 兼底反馈（无整包资产时的人话提示）
                        return
                    }
                    selfStage = "下载整包（镜像择优 / 断点续传）" // keep-text: N-UPD-004 阶段进度（下载）
                    updateManager.downloadVerifiedApk(dl) { read, total ->
                        selfProgress = if (total > 0) read.toFloat() / total else -1f
                    }.onSuccess { file ->
                        selfStage = "校验完成，提交安装" // keep-text: N-UPD-004 阶段进度（校验→安装）
                        installVerified(file)
                    }
                        .onFailure {
                            selfPhase = SelfUpdatePhase.FAILED
                            selfFailure = UpdateFailureClassifier
                                .classify(it).formatUserMessage()
                        }
                }
                // 间接分发接线（installVerified → downloadWholePackage 的后向
                // 引用经 fallbackToWholePackage 变量；赋值先于任何调用发生）。
                fallbackToWholePackage = { downloadWholePackage() }
                // P0 硬卡死修复（N-UPD-004 0.4）：多跳链一次合成到终态 ——
                // 旧链只装 BFS 首跳（中间产物 versionCode ≠ 最新版），装前
                // 期望门禁必拒且无整包回退，跨版本用户永久卡死（v0.11.89 →
                // v0.11.91 实证：合成 164 / 期望 165 拒装）。链尾 toTag 必须
                // 等于通道最新 tag（防清单漂移）；任一跳缺 base/target 摘要
                // （旧清单）→ 诚实整包，绝不盲合成。
                val chainUsable = patchChain.isNotEmpty() &&
                    patchChain.all { !it.baseSha256.isNullOrBlank() && !it.targetSha256.isNullOrBlank() } &&
                    patchChain.last().toTag == state.manifest.resolvedTag
                if (chainUsable) {
                    // ── BUG-P1(排查报告 §五·P1-1):优先增量补丁合成 ——
                    // base/target 双重校验在 VcdiffPatchApplier 内;任何一步
                    // 失败自动回退整包下载(合成绝不产生半截可安装文件)
                    val baseApk = context.packageManager
                        .getPackageInfo(context.packageName, 0)
                        .applicationInfo?.sourceDir?.let(::File)
                    if (baseApk == null) {
                        downloadWholePackage()
                    } else {
                        selfStage = if (patchChain.size > 1) {
                            "下载增量补丁链并逐跳合成（${patchChain.size} 跳）" // keep-text: N-UPD-004 阶段进度（多跳链合成）
                        } else {
                            "下载增量补丁并合成（vcdiff）" // keep-text: N-UPD-004 阶段进度（增量合成）
                        }
                        updateManager.downloadAndSynthesizeChain(
                            chain = patchChain,
                            // 终态双重锚点：通道整包摘要（version.json.download
                            // .sha256）；链尾 targetSha256 已在跳内校验，此处再对齐
                            // 整包声明，防清单漂移（都缺时链内已拒绝合成）。
                            finalSha256 = download?.sha256 ?: patchChain.last().targetSha256 ?: "",
                            finalSizeBytes = download?.sizeBytes ?: 0L,
                            baseApk = baseApk,
                        ) { read, total ->
                            selfProgress = if (total > 0) read.toFloat() / total else -1f
                        }.onSuccess { synthesized ->
                            selfFailure = null
                            selfStage = "合成完成，提交安装" // keep-text: N-UPD-004 阶段进度（合成→安装）
                            installVerified(synthesized)
                        }.onFailure {
                            selfPhase = SelfUpdatePhase.DOWNLOADING
                            selfStage = "合成失败，回退整包下载" // keep-text: N-UPD-004 阶段进度（回退）
                            downloadWholePackage()
                        }
                    }
                } else {
                    downloadWholePackage()
                }
            }
        }
    }

    val checkUpdate: () -> Unit = {
        if (checkUi !is CheckUi.Checking) {
            checkUi = CheckUi.Checking
            selfPhase = SelfUpdatePhase.IDLE
            selfFailure = null
            selfStage = "拉取并验签通道清单" // keep-text: N-UPD-004 阶段进度（清单）
            scope.launch {
                checkUi = when (val r = updateManager.checkForUpdate(AppInfo.version)) {
                    is UpdateCheckResult.UpToDate -> CheckUi.UpToDate
                    is UpdateCheckResult.Available -> CheckUi.Available(
                        manifest = r.manifest,
                        patchApplicable = r.patchApplicable,
                        patch = r.patch,
                        patchChain = r.patchChain,
                    )

                    is UpdateCheckResult.Failed -> CheckUi.Failed(
                        r.error.message ?: r.error.javaClass.simpleName
                    )
                }
                settings.lastCheckAt = System.currentTimeMillis()
                settings.lastCheckSummary = when (val state = checkUi) {
                    CheckUi.UpToDate -> "已是最新（v${AppInfo.VERSION_NAME}）"
                    is CheckUi.Available -> "发现 v${state.manifest.versionName}"
                    is CheckUi.Failed -> "检查失败：${state.message}"
                    else -> "—"
                }
                selfStage = null
                // N-UPD-004 v3（v0.12.20）· 实验下线裁决：检查到新版本后的
                // WiFi 闲时预热（prefetchBest）随实验链移除 —— 回退 v0.11.49
                // 基线行为（用户点击「下载并安装」才发生下载，零后台流量）。
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SectionHeader(title = "补丁更新")
            Box(Modifier.fillMaxWidth().entranceStagger(0)) {
                UpdateSectionCard(
                    checkUi = checkUi,
                    settings = settings,
                    selfPhase = selfPhase,
                    selfProgress = selfProgress,
                    selfFailure = selfFailure,
                    selfStage = selfStage,
                    onCheck = checkUpdate,
                    onDownloadAndInstall = downloadAndInstall,
                    onOpenChangelog = openChangelog,
                )
            }

            SectionHeader(title = "插件")
            Box(Modifier.fillMaxWidth().entranceStagger(1)) {
                PluginSectionCard(
                    onClearPluginCache = {
                        onClearPluginCache()
                        // 清的是磁盘目录，界面上零可见变化 —— 不补一句确认，
                        // 用户无法判断动作是否生效。
                        scope.launch { snackbarHostState.showSnackbar("插件缓存已清除") }
                    },
                )
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }

    if (showChangelog) {
        ChangelogDialog(
            state = changelogState,
            onDismiss = { showChangelog = false },
            onRetry = {
                scope.launch {
                    changelogState = UiState.Loading
                    changelogState = updateManager.fetchChangelog().toUiState()
                }
            },
        )
    }
}

/**
 * N-UPD-004 v2（v0.12.17）：更新加速实验开关卡已删除 ── 加速内置到补丁
 * 更新流程，每次更新自动检测最佳下载方案（批量并发验签 / 镜像竞速 /
 * 条件分片 / 聚合直达增量 / WiFi 预热），用户侧无需任何手动设置。
 * 自动选型结果可通过「诊断导出」的 update 链路事件查看（autoScheme 字段）。
 */

@Composable
private fun AboutSectionPage(versionName: String) {
    var showLicense by remember { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp)
            .padding(bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SectionHeader(title = "关于")
        Box(Modifier.fillMaxWidth().entranceStagger(0)) {
            AboutCard(
                versionName = versionName,
                onShowLicense = { showLicense = true },
            )
        }
        // 诊断（v0.7.0：崩溃防护网本地取证）—— 关于区副项（FEAT-035 归组）
        SectionHeader(title = "诊断")
        Box(Modifier.fillMaxWidth().entranceStagger(1)) {
            DiagnosticsCard()
        }
    }

    if (showLicense) {
        AlertDialog(
            onDismissRequest = { showLicense = false },
            title = { Text("许可与免责声明") },
            text = {
                Text(
                    // keep-text: 免责声明（UGRL 许可全文，用户主动展开阅读）
                    text = "深渊工具为受限许可（UGRL）软件：仅供个人学习与安全研究，" +
                        "在你拥有全部控制权或已获书面授权的设备上编译、运行与测试。\n\n" +
                        "禁止再分发、商业使用与未授权测试。本软件内置系统级能力（Shell 执行、" +
                        "沙箱虚拟化、设备伪装），滥用可能违反你所在司法辖区的法律 —— 由此产生" +
                        "的一切风险与合规义务由使用者独自承担。\n\n" +
                        "完整协议见仓库根目录 LICENSE。",
                    style = MaterialTheme.typography.bodySmall,
                )
            },
            confirmButton = {
                TextButton(onClick = { showLicense = false }) { Text("我已阅读") }
            },
        )
    }
}

/**
 * 应用图标卡（FEAT-036 + N-ICON-002 精简版）：选择网格只保留「少女」+
 * 「自定义图片」两选项；切换走 LauncherIconGateway（PackageManager 别名
 * 互斥启停，阻塞调用切 IO 线程），成功才写偏好，失败人话回执不崩。
 *
 * N-ICON-002（2026-12-10）：
 *  - 档位精简：旧四档（少年/碧眼/绯眼/隐眼）UI 下线，legacy 组件态由
 *    启动自愈线程迁回默认档（本卡只呈现 selectable 档）；
 *  - 自定义图片：SAF 选图 → 居中裁方落盘 → 全别名 DISABLED +
 *    ShortcutManager 钉图标（确认对话框先行，FR-004）；
 *  - 场景化自动切换整体下线（UI / 键位 / 引擎删除，FR-003）；
 *  - 隐匿模式零改动（N-ICON-001 双确认 + 深链恢复，FR-007）—— 自定义
 *    模式与其共享「全部别名 DISABLED」底层态，恢复三入口共用。
 */
@Composable
private fun LauncherIconCard(
    settings: SettingsRepository,
    launcherIcons: LauncherIconGateway,
    onFeedback: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    // 真值源：gateway 组件态（切换成功后本地刷新 —— 组件态非 Compose state，
    // 用本地快照驱动选中描边重绘）。
    var currentIcon by remember { mutableStateOf(launcherIcons.current()) }
    val busy = remember { mutableStateOf(false) }
    var hiddenNow by remember { mutableStateOf(launcherIcons.currentHidden()) }

    // N-ICON-002：自定义图预览（已落盘图 / 刚选图共用）+ 桌面钉图支持探测
    var customPreview by remember { mutableStateOf<Bitmap?>(null) }
    var pinSupported by remember { mutableStateOf(true) }
    var customConfirm by remember { mutableStateOf(false) }
    var hideConfirm by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        pinSupported = CustomIconPinner.isSupported(context)
        customPreview = withContext(Dispatchers.IO) { CustomIconPinner.loadSaved(context) }
    }
    val customActive = settings.iconCustomMode && hiddenNow

    // SAF 图片选择（与背景选图同款纪律：免存储权限；取消保持安静）
    val pickImage = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            busy.value = true
            val decoded = withContext(Dispatchers.IO) { CustomIconPinner.decodeAndSave(context, uri) }
            busy.value = false
            decoded.fold(
                onSuccess = { bitmap ->
                    customPreview = bitmap
                    customConfirm = true
                },
                onFailure = { onFeedback(it.message ?: "这张图片无法读取，请换一张") },
            )
        }
    }

    AbyssGlassSurface(
        backdrop = null,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "应用图标",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    // N-UI-002 FR-003：标题显式取色（onSurface）
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                StatusChip(
                    text = if (customActive) "自定义" else if (hiddenNow) "隐匿" else currentIcon.label,
                    tone = ChipTone.INFO,
                )
            }
            Spacer(Modifier.size(6.dp))
            Text(
                text = "图标随选随换（刷新可能延迟数秒）",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.size(12.dp))
            // N-ICON-002 两选项：少女（selectable 档唯一）+ 自定义图片
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                // ── 少女（默认档；点按 = 立即应用，FR-002 裁决沿承 FEAT-036）──
                val girlSelected = !hiddenNow && !customActive && currentIcon == LauncherIcon.GIRL
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(MaterialTheme.shapes.medium)
                        .clickable(enabled = !busy.value && !girlSelected) {
                            if (busy.value || girlSelected) return@clickable
                            busy.value = true
                            scope.launch {
                                val result = withContext(Dispatchers.IO) {
                                    launcherIcons.apply(LauncherIcon.GIRL)
                                }
                                busy.value = false
                                result
                                    .onSuccess {
                                        currentIcon = LauncherIcon.GIRL
                                        settings.launcherIcon = LauncherIcon.GIRL
                                        settings.iconCustomMode = false
                                        hiddenNow = false
                                        onFeedback("已切换为「少女」，桌面图标稍后刷新")
                                    }
                                    .onFailure {
                                        onFeedback(it.message ?: "图标切换失败")
                                    }
                            }
                        }
                        .padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .clip(MaterialTheme.shapes.large)
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .then(
                                if (girlSelected) {
                                    Modifier.border(
                                        width = 2.dp,
                                        color = MaterialTheme.colorScheme.primary,
                                        shape = MaterialTheme.shapes.large,
                                    )
                                } else {
                                    Modifier
                                },
                            )
                            .padding(8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Image(
                            painter = painterResource(
                                com.abyss.tools.core.designsystem.R.drawable.ic_launcher_foreground_girl,
                            ),
                            contentDescription = LauncherIcon.GIRL.label,
                            modifier = Modifier.size(48.dp),
                        )
                    }
                    Spacer(Modifier.size(6.dp))
                    Text(
                        text = LauncherIcon.GIRL.label,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (girlSelected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }

                // ── 自定义图片（选图 → 确认 → 钉到桌面 + 原图标隐匿）──
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(MaterialTheme.shapes.medium)
                        .clickable(enabled = !busy.value) {
                            if (busy.value) return@clickable
                            if (!pinSupported) {
                                onFeedback("当前桌面不支持添加自定义图标")
                                return@clickable
                            }
                            runCatching { pickImage.launch(arrayOf("image/*")) }
                                .onFailure { onFeedback("无法打开系统选图器") }
                        }
                        .padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .clip(MaterialTheme.shapes.large)
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .then(
                                if (customActive) {
                                    Modifier.border(
                                        width = 2.dp,
                                        color = MaterialTheme.colorScheme.primary,
                                        shape = MaterialTheme.shapes.large,
                                    )
                                } else {
                                    Modifier
                                },
                            )
                            .padding(8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        val preview = customPreview
                        if (preview != null) {
                            Image(
                                bitmap = preview.asImageBitmap(),
                                contentDescription = "自定义图片",
                                modifier = Modifier.size(48.dp),
                            )
                        } else {
                            Icon(
                                imageVector = AbyssIcons.icon("image"),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(28.dp),
                            )
                        }
                    }
                    Spacer(Modifier.size(6.dp))
                    Text(
                        text = "自定义图片",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (customActive) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }

            // ── N-ICON-001：隐匿模式（hide）+ 深链恢复入口 ──────────
            Spacer(Modifier.size(14.dp))
            HorizontalDivider()
            Spacer(Modifier.size(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "隐匿模式",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    // N-UI-002 FR-003：标题显式取色（onSurface）
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                Switch(
                    checked = hiddenNow,
                    enabled = !busy.value,
                    onCheckedChange = { want ->
                        if (want) hideConfirm = true
                        else scope.launch {
                            busy.value = true
                            val result = withContext(Dispatchers.IO) { launcherIcons.restore() }
                            busy.value = false
                            result.onSuccess {
                                hiddenNow = false
                                currentIcon = LauncherIcon.DEFAULT
                                settings.launcherIcon = LauncherIcon.DEFAULT
                                settings.iconCustomMode = false
                                onFeedback("已恢复默认图标")
                            }.onFailure { onFeedback(it.message ?: "恢复失败") }
                        }
                    },
                )
            }
            Spacer(Modifier.size(6.dp))
            Text(
                text = "桌面图标全部隐藏，深链 abyss://restore 一键恢复（先记下该链接）",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    // 自定义图标确认（FR-004：影响 + 恢复路径先行告知，与隐匿双确认同纪律）
    if (customConfirm) {
        AlertDialog(
            onDismissRequest = { customConfirm = false },
            title = { Text("钉自定义图标？") },
            text = {
                Column {
                    Text("选好的图片将钉到桌面作为图标，原图标同时隐藏")
                    Spacer(Modifier.size(8.dp))
                    Text(
                        text = "图片按桌面默认形状裁边显示，桌面弹窗若取消可经深链恢复",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.size(8.dp))
                    Text(
                        text = "abyss://restore",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    customConfirm = false
                    if (busy.value) return@TextButton
                    busy.value = true
                    scope.launch {
                        // 先隐匿原图标（与隐匿模式同一底层态），再请求钉图
                        //（系统弹窗由用户最终决定；取消即隐匿态，恢复三入口可达）
                        val hidden = withContext(Dispatchers.IO) { launcherIcons.hide() }
                        hidden.fold(
                            onSuccess = {
                                hiddenNow = true
                                settings.iconCustomMode = true
                                val pinned = CustomIconPinner.requestPin(context)
                                pinned.fold(
                                    onSuccess = {
                                        onFeedback("已发起添加，请在桌面弹窗中确认")
                                    },
                                    onFailure = { onFeedback(it.message ?: "钉图标失败") },
                                )
                            },
                            onFailure = { onFeedback(it.message ?: "隐匿失败") },
                        )
                        busy.value = false
                    }
                }) { Text("钉到桌面") }
            },
            dismissButton = {
                TextButton(onClick = { customConfirm = false }) { Text("取消") }
            },
        )
    }

    // 隐匿双确认（FR-002：影响 + 恢复路径先行告知；不可达恢复 = 拒绝隐匿）
    if (hideConfirm) {
        AlertDialog(
            onDismissRequest = { hideConfirm = false },
            title = { Text("隐匿桌面图标？") },
            text = {
                Column {
                    Text("隐藏后桌面与本页都将成为无图标状态，只能经深链恢复：")
                    Spacer(Modifier.size(8.dp))
                    Text(
                        text = "abyss://restore",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.size(8.dp))
                    Text(
                        text = "请先把该链接保存到笔记或浏览器书签（浏览器地址栏直输会被当搜索，须从可点击链接进入）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    hideConfirm = false
                    if (busy.value) return@TextButton
                    busy.value = true
                    scope.launch {
                        val result = withContext(Dispatchers.IO) { launcherIcons.hide() }
                        busy.value = false
                        result.onSuccess {
                            hiddenNow = true
                            onFeedback("已隐匿，深链 abyss://restore 可恢复")
                        }.onFailure { onFeedback(it.message ?: "隐匿失败") }
                    }
                }) { Text("确认隐匿") }
            },
            dismissButton = {
                TextButton(onClick = { hideConfirm = false }) { Text("取消") }
            },
        )
    }
}

/**
 * CORE-006 v2 · 断路器降级横幅（玻璃调校页专用）：调校被启动档位冻结时
 * 的可见解释 —— 纯展示（无 onClick，pr_guard R1 死点击族合规）。
 * 取色全部走 colorScheme 语义角色（N-UI-002 FR-003 / ui_contrast_lint）。
 */
@Composable
private fun GlassSafeModeBanner(text: String) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            Box(
                Modifier
                    .size(8.dp)
                    .background(MaterialTheme.colorScheme.error, CircleShape),
            )
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    Spacer(Modifier.size(10.dp))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GlassIntensityCard(settings: SettingsRepository) {
    // CORE-006 v2（断路器可见性收口）：玻璃调校页必须如实告知「为什么调了
    // 不生效」—— 断路器降级档（NO_LENS / FROSTED）下本页参数被启动档位钉死，
    // 用户看到的却是滑杆全失效。横幅只读启动时档位（与 MainActivity 同一
    // Decision 快照语义，不重复计数）；读取失败 fail-open（横幅不显示，
    // 不阻设置页可用）。
    val context = LocalContext.current
    val safeGlassMode = remember {
        runCatching {
            RenderSafeMode.currentDecision(
                File(context.filesDir, RenderSafeMode.FILE_NAME),
            ).glassMode
        }.getOrNull()
    }
    AbyssGlassSurface(
        backdrop = null,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(18.dp)) {
            if (safeGlassMode == RenderSafeMode.GlassMode.NO_LENS) {
                GlassSafeModeBanner(
                    text = "检测到近期异常退出，折射（lens）已临时停用 —— 本页折射 / 色散调校暂不生效；正常使用后自动恢复", // keep-text: 断路器降级状态反馈（NO_LENS 档）——调校不生效必须可解释
                )
            } else if (safeGlassMode == RenderSafeMode.GlassMode.FROSTED) {
                GlassSafeModeBanner(
                    text = "渲染安全模式已启用：为保主壳可用，玻璃效果已整体降级，本页调校暂不生效；正常使用一段时间自动恢复，或到 设置 → 诊断 立即重置", // keep-text: 断路器降级状态反馈（FROSTED 档）——调校不生效必须可解释 + 可自愈路径
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "玻璃强度",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    // N-UI-002 FR-003：标题显式取色（onSurface）
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                StatusChip(
                    text = String.format(Locale.ROOT, "%.1f×", LocalGlassIntensity.current),
                    tone = ChipTone.INFO,
                )
            }
            Spacer(Modifier.size(6.dp))
            Text(
                text = "实时驱动底部导航与卡片的 blur / lens 折射参数（0.4 弱 ~ 1.6 强）",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.size(8.dp))
            Slider(
                value = settings.glassIntensity,
                onValueChange = { settings.glassIntensity = it },
                valueRange = 0.4f..1.6f,
            )

            // ── v0.11.22：模糊 / 折射拆开调，不再绑在同一个强度滑杆上 ──
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "模糊强度",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    // N-UI-002 FR-003：标题显式取色（onSurface）
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                StatusChip(
                    text = "${(settings.glassBlurScale * 100).roundToInt()}%",
                    tone = ChipTone.INFO,
                )
            }
            Slider(
                value = settings.glassBlurScale,
                onValueChange = { settings.glassBlurScale = it },
                valueRange = 0.4f..1.6f,
            )
            Text(
                text = "只影响磨砂半径，0.4 弱 ~ 1.6 强",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "折射强度",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    // N-UI-002 FR-003：标题显式取色（onSurface）
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                StatusChip(
                    text = "${(settings.glassLensScale * 100).roundToInt()}%",
                    tone = ChipTone.INFO,
                )
            }
            Slider(
                value = settings.glassLensScale,
                onValueChange = { settings.glassLensScale = it },
                valueRange = 0.4f..1.6f,
            )
            Text(
                text = "只影响边缘透镜折射，0.4 弱 ~ 1.6 强",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            // ── FEAT-042 液态玻璃精调三参：色散 / 边缘光泽 / 膜浓度 ──
            HorizontalDivider(Modifier.padding(vertical = 12.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "折射色散",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    // N-UI-002 FR-003：标题显式取色（onSurface）
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                Switch(
                    checked = settings.glassChromatic,
                    onCheckedChange = { settings.glassChromatic = it },
                )
            }

            Spacer(Modifier.size(10.dp))

            // v0.11.12：边缘渐变光总开关。此前只有一个 0~100% 光泽滑杆，
            // 归零也只压 Highlight —— 栏顶 1px 光带与液滴 4d 流光仍常亮，
            // 用户无从关闭"边缘渐变光"。现在开关是总闸、滑杆只调强弱。
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "边缘渐变光",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        // N-UI-002 FR-003：标题显式取色（onSurface）
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "关闭后栏顶光带与液滴边缘流光一并隐藏",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = settings.glassEdgeLightEnabled,
                    onCheckedChange = { settings.glassEdgeLightEnabled = it },
                )
            }

            Spacer(Modifier.size(6.dp))

            Text(
                text = "边缘光色温",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                // N-UI-002 FR-003：标题显式取色（onSurface）
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.size(6.dp))
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                AbyssEdgeTint.entries.forEachIndexed { index, tint ->
                    SegmentedButton(
                        selected = settings.glassEdgeTint == tint,
                        onClick = { settings.glassEdgeTint = tint },
                        shape = SegmentedButtonDefaults.itemShape(index, AbyssEdgeTint.entries.size),
                        label = {
                            Text(
                                when (tint) {
                                    AbyssEdgeTint.COLD -> "冷白"
                                    AbyssEdgeTint.WARM -> "暖金"
                                    AbyssEdgeTint.AURORA -> "极光"
                                },
                            )
                        },
                    )
                }
            }

            Spacer(Modifier.size(6.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "边缘光泽",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    // N-UI-002 FR-003：标题显式取色（onSurface）
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                StatusChip(
                    text = if (settings.glassEdgeLightEnabled) {
                        "${(settings.glassEdgeGlow * 100).roundToInt()}%"
                    } else {
                        "已关闭"
                    },
                    tone = if (settings.glassEdgeLightEnabled) ChipTone.INFO else ChipTone.NEUTRAL,
                )
            }
            Slider(
                value = settings.glassEdgeGlow,
                onValueChange = { settings.glassEdgeGlow = it },
                valueRange = 0f..1f,
                enabled = settings.glassEdgeLightEnabled,
            )

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "玻璃膜浓度",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    // N-UI-002 FR-003：标题显式取色（onSurface）
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                StatusChip(
                    text = "${(settings.glassTintOpacity * 100).roundToInt()}%",
                    tone = ChipTone.INFO,
                )
            }
            Slider(
                value = settings.glassTintOpacity,
                onValueChange = { settings.glassTintOpacity = it },
                valueRange = 0.1f..1f,
            )

            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "液滴放大图标",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        // N-UI-002 FR-003：标题显式取色（onSurface）
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "关闭后液滴只保留玻璃透镜",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = settings.glassDropletMagnify,
                    onCheckedChange = { settings.glassDropletMagnify = it },
                )
            }

            HorizontalDivider(Modifier.padding(vertical = 12.dp))

            // ── N-WP-007 / DC-019（FR-005 · P4）：L4 玻璃采样档 ──────────
            // 1 高清 / 2 默认 / 3 性能（重录 ≤4fps 硬上限不变；AC-005：
            // 高清档底栏玻璃不再 3× 放大糊）。
            // N-UI-005：自「背景与模糊」卡迁入 —— 采样档调的是底栏玻璃
            // 折射壁纸的分辨率，语义归玻璃域，不再与静态背景卡混排。
            Text(
                text = "玻璃采样清晰度",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    1 to "高清",
                    2 to "均衡",
                    3 to "性能",
                ).forEach { (scaleValue, label) ->
                    val selected = settings.glassSnapshotScale == scaleValue
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (selected) MaterialTheme.colorScheme.onSurface
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .clip(MaterialTheme.shapes.medium)
                            .background(
                                if (selected) Color.Transparent
                                else MaterialTheme.colorScheme.surfaceContainerHighest,
                            )
                            .border(
                                width = 1.dp,
                                color = if (selected) MaterialTheme.colorScheme.onSurface
                                else Color.Transparent,
                                shape = MaterialTheme.shapes.medium,
                            )
                            .clickable { settings.glassSnapshotScale = scaleValue }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
            Text(
                text = "底栏玻璃折射壁纸的采样分辨率（重录频率不变）",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(Modifier.size(12.dp))

            // ── N-WP-007（FR-006 · P4）：应用内壁纸浅色蒙层 ──────────────
            // 0 ~ 75% 可调（默认 0.25，替代硬编码 0.7 洗白；深色 0.12
            // 常量不参数化 —— AC-004）。N-UI-005：自「背景与模糊」卡迁入
            //（作用对象是应用内壁纸渲染面，与静态背景无关）。
            var inAppScrimDraft by remember(settings.inAppScrimLight) {
                mutableFloatStateOf(settings.inAppScrimLight)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "应用内壁纸浅色蒙层",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "${(inAppScrimDraft * 100).roundToInt()}%",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Slider(
                value = inAppScrimDraft,
                onValueChange = { inAppScrimDraft = it },
                onValueChangeFinished = { settings.inAppScrimLight = inAppScrimDraft },
                valueRange = 0f..0.75f,
            )

            TextButton(onClick = { settings.resetGlassSettings() }) {
                Text("恢复玻璃默认值")
            }

            HorizontalDivider(Modifier.padding(vertical = 12.dp))

            // ── 滑动指示器双样式（FEAT-033）：两档互斥、随时互切、当前帧
            //    即时生效、重启保持；切换样式不重建 AbyssLiquidMotion。──
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "滑动指示器样式",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    // N-UI-002 FR-003：标题显式取色（onSurface）
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                StatusChip(
                    text = when (settings.navIndicatorStyle) {
                        AbyssIndicatorStyle.FROSTED -> "霜面液滴"
                        AbyssIndicatorStyle.CLEAR -> "清透玻璃"
                    },
                    tone = ChipTone.INFO,
                )
            }
            Spacer(Modifier.size(8.dp))
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                AbyssIndicatorStyle.entries.forEachIndexed { index, style ->
                    SegmentedButton(
                        selected = settings.navIndicatorStyle == style,
                        onClick = { settings.navIndicatorStyle = style },
                        shape = SegmentedButtonDefaults.itemShape(index, AbyssIndicatorStyle.entries.size),
                        label = {
                            Text(
                                when (style) {
                                    AbyssIndicatorStyle.FROSTED -> "霜面液滴"
                                    AbyssIndicatorStyle.CLEAR -> "清透玻璃"
                                },
                            )
                        },
                    )
                }
            }

            HorizontalDivider(Modifier.padding(vertical = 12.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "跟随壁纸动态取色",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        // N-UI-002 FR-003：标题显式取色（onSurface）
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Switch(
                    checked = settings.dynamicColor,
                    onCheckedChange = { settings.dynamicColor = it },
                )
            }
        }
    }
}

@Composable
private fun UpdateSectionCard(
    checkUi: CheckUi,
    settings: SettingsRepository,
    selfPhase: SelfUpdatePhase,
    selfProgress: Float,
    selfFailure: String?,
    selfStage: String? = null,
    onCheck: () -> Unit,
    onDownloadAndInstall: () -> Unit,
    onOpenChangelog: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "更新渠道",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                // N-UI-002 FR-003：标题显式取色（onSurface）
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            when (checkUi) {
                CheckUi.Checking -> CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                CheckUi.UpToDate -> StatusChip("已是最新", ChipTone.OK)
                is CheckUi.Available -> StatusChip("有新版本", ChipTone.WARN)
                is CheckUi.Failed -> StatusChip("失败", ChipTone.ERROR)
                CheckUi.Idle -> StatusChip("待检查", ChipTone.NEUTRAL)
            }
        }
        Spacer(Modifier.size(8.dp))
        InfoRow(label = "发布仓", value = AbyssChannels.RELEASE_REPO)
        InfoRow(label = "清单", value = "version.json / patches.json / changelog.json")
        // N-UPD-004 v3（v0.12.20）· 实验下线裁决：「下载方案：自动检测」
        // 信息行随加速实验移除 —— 下载方式回退 v0.11.49 基线（单连接
        // 断点续传 + 整包缓存命中秒回 + 跨版本补丁链一次合成）。
        InfoRow(label = "当前版本", value = "v${AppInfo.VERSION_NAME}（${AppInfo.VERSION_CODE}）")
        val time = settings.lastCheckAt
        InfoRow(
            label = "上次检查",
            value = if (time > 0) {
                SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(time))
            } else {
                "尚未检查"
            } + " · ${settings.lastCheckSummary}",
        )

        val available = checkUi as? CheckUi.Available
        val detail = when {
            selfPhase != SelfUpdatePhase.IDLE && selfPhase != SelfUpdatePhase.FAILED -> null
            checkUi is CheckUi.Checking -> "正在读取发布仓 version.json…"
            checkUi is CheckUi.UpToDate -> "当前已是通道最新版本。"
            available != null -> buildString {
                append("发现 v")
                append(available.manifest.versionName)
                append("：")
                append(available.manifest.notes ?: "（未附说明）")
                append(" · ")
                // 诚实声明（v0.7.8）：客户端二进制合成引擎（vcdiff）尚未
                // 接入 —— 通道即便带增量补丁资产，本次仍走整包覆盖安装。
                append(
                    if (available.patchApplicable) {
                        "含增量补丁资产，将优先合成后安装"
                    } else {
                        "本次为整包更新（通道暂无增量补丁资产）"
                    }
                )
            }

            checkUi is CheckUi.Failed ->
                "检查失败：${(checkUi as CheckUi.Failed).message}"

            else -> null
        }
        if (detail != null) {
            Spacer(Modifier.size(8.dp))
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // N-UPD-004（P4）：分阶段进度文本（与 SelfUpdateUi 的阶段条互补）
        if (selfStage != null) {
            Spacer(Modifier.size(6.dp))
            Text(
                text = selfStage,
                style = MaterialTheme.typography.labelMedium,
                // N-UI-002 FR-003：行主文本显式取色（onSurfaceVariant）
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // ── 自更新整包流水线（下载 → 校验 → PackageInstaller 安装）────
        if (available != null) {
            Spacer(Modifier.size(10.dp))
            SelfUpdateUi(
                phase = selfPhase,
                progress = selfProgress,
                failure = selfFailure,
                downloadUrl = available.manifest.download?.url,
                sizeBytes = available.manifest.download?.sizeBytes ?: 0L,
                onInstall = onDownloadAndInstall,
            )
        }

        Spacer(Modifier.size(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = onCheck, enabled = checkUi !is CheckUi.Checking) {
                Text("检查更新")
            }
            Spacer(Modifier.size(10.dp))
            OutlinedButton(onClick = onOpenChangelog) { Text("更新日志") }
        }
        Spacer(Modifier.size(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "启动时自动检查",
                style = MaterialTheme.typography.bodySmall,
                // N-UI-002 FR-003：行主文本显式取色（onSurface）
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Switch(
                checked = settings.checkOnLaunch,
                onCheckedChange = { settings.checkOnLaunch = it },
            )
        }
    }
}

@Composable
private fun SelfUpdateUi(
    phase: SelfUpdatePhase,
    progress: Float,
    failure: String?,
    downloadUrl: String?,
    sizeBytes: Long,
    onInstall: () -> Unit,
) {
    Column {
        when (phase) {
            SelfUpdatePhase.IDLE -> {
                if (downloadUrl != null) {
                    Button(onClick = onInstall) {
                        Text(
                            if (sizeBytes > 0) {
                                "下载并安装整包（${humanizeBytes(sizeBytes)}）"
                            } else {
                                "下载并安装整包"
                            }
                        )
                    }
                } else {
                    Text(
                        text = "通道尚未发布 APK 资产（download 为空）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            SelfUpdatePhase.DOWNLOADING -> {
                Text(
                    "下载整包…（中断自动续传）",
                    style = MaterialTheme.typography.bodySmall,
                    // N-UI-002 FR-003：进度叙述显式取色（onSurfaceVariant）
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.size(6.dp))
                if (progress >= 0f) {
                    // U2（M3E 改版 §5）：整包下载长任务 → 波浪进度
                    AbyssWavyProgress(progress = { progress }, modifier = Modifier.fillMaxWidth())
                } else {
                    AbyssWavyProgress(modifier = Modifier.fillMaxWidth())
                }
            }

            SelfUpdatePhase.INSTALLING -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(Modifier.size(8.dp))
                Text(
                    "校验通过 · 提交系统安装器（确认页如弹出请允许）…",
                    style = MaterialTheme.typography.bodySmall,
                    // N-UI-002 FR-003：进度叙述显式取色（onSurfaceVariant）
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            SelfUpdatePhase.DONE -> Text(
                "安装完成，重启后生效",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )

            SelfUpdatePhase.FAILED -> Column {
                Text(
                    text = failure ?: "安装失败",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
                Spacer(Modifier.size(8.dp))
                if (downloadUrl != null) {
                    Button(onClick = onInstall) { Text("重试下载并安装") }
                }
            }
        }
    }
}

/** 更新日志弹层：latest + history 全量条目（标题 / 日期 / 要点）。 */
@Composable
private fun ChangelogDialog(
    state: UiState<ChangelogManifest>,
    onDismiss: () -> Unit,
    onRetry: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("更新日志") },
        text = {
            when (state) {
                is UiState.Loading -> Box(Modifier.fillMaxWidth().padding(vertical = 24.dp)) {
                    LoadingState("正在读取发布仓 changelog.json…")
                }

                is UiState.Error -> Column {
                    Text(
                        text = "更新日志拉取失败：${state.message}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    Spacer(Modifier.size(8.dp))
                    TextButton(onClick = onRetry) { Text("重试") }
                }

                is UiState.Data -> Column(
                    Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                ) {
                    if (state.value.entries.isEmpty()) {
                        Text(
                            "通道暂无更新日志条目。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    state.value.entries.forEachIndexed { index, entry ->
                        if (index > 0) {
                            Spacer(Modifier.size(10.dp))
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            Spacer(Modifier.size(10.dp))
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "v${entry.versionName}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f),
                            )
                            entry.date?.let {
                                Text(
                                    text = it,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        entry.title?.let {
                            Text(
                                text = it,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                        entry.notes.forEach { note ->
                            Text(
                                text = "· $note",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        },
    )
}

@Composable
private fun OnboardingSectionCard(onRestart: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
            .padding(16.dp),
    ) {
        InfoRow(label = "Shizuku", value = "系统级功能钥匙（伪装四件套 / 提权指令）")
        InfoRow(label = "安装未知应用", value = "插件安装 / App 自更新")
        InfoRow(label = "可选权限", value = "定位基准（伪装定位）/ 通知")
        Spacer(Modifier.size(10.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Spacer(Modifier.size(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "换机 / 授权失效 / 新增权限？重跑一遍新手引导即可",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(onClick = onRestart) { Text("重新运行") }
        }
    }
}

@Composable
private fun PluginSectionCard(onClearPluginCache: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
            .padding(16.dp),
    ) {
        InfoRow(label = "索引源", value = AbyssChannels.PLUGIN_HUB_REPO)
        InfoRow(label = "补丁引擎", value = "abyss-patch-v1 · 备份 + 回滚 + SHA-256")
        InfoRow(label = "插件目录", value = "filesDir/plugins/<id>/plugin.json")
        Spacer(Modifier.size(10.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Spacer(Modifier.size(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "本地插件缓存（下载中的补丁 / 安装包）",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(onClick = onClearPluginCache) { Text("清除") }
        }
    }
}

@Composable
private fun AboutCard(versionName: String, onShowLicense: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
            .padding(16.dp),
    ) {
        Text(
            text = "深渊工具 Abyss Tools",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            // N-UI-002 FR-003：标题显式取色（onSurface）
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.size(8.dp))
        InfoRow(label = "版本", value = "v$versionName")
        InfoRow(label = "开发仓库", value = AbyssChannels.DEV_REPO)
        InfoRow(label = "发布仓库", value = AbyssChannels.RELEASE_REPO)
        InfoRow(label = "插件中心", value = AbyssChannels.PLUGIN_HUB_REPO)
        Spacer(Modifier.size(10.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Spacer(Modifier.size(10.dp))
        TextButton(onClick = onShowLicense) { Text("许可与免责声明（UGRL）") }
    }
}


/**
 * 诊断卡片（v0.7.0）：崩溃防护网（CrashGuard）本地取证入口。
 *
 *  - 无崩溃：显示「运行稳定」状态徽章；
 *  - 有崩溃：最近一次崩溃摘要（时间 / 版本 / 异常首行）+「查看完整报告」
 *    （AlertDialog 展示全文，可长按选择复制）+「清除全部诊断记录」。
 *
 * 纯读文件（files/crash/），不触网、不申请权限 —— 侧载渠道闪退排障的
 * 唯一现场来源。
 */
@Composable
private fun DiagnosticsCard() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val crashRoot = remember { context.filesDir }
    var lastReport by remember { mutableStateOf(CrashGuard.lastReport(crashRoot)) }
    var reportCount by remember { mutableStateOf(CrashGuard.allReports(crashRoot).size) }
    var showFullReport by remember { mutableStateOf(false) }


    AbyssGlassSurface(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "崩溃报告",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    // N-UI-002 FR-003：标题显式取色（onSurface）
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (lastReport == null) {
                    StatusChip("运行稳定", ChipTone.OK)
                } else {
                    StatusChip("$reportCount 份记录", ChipTone.WARN)
                }
            }

            // N-WP-007 / N-BG-010（FR-014 · P4）：壁纸帧行 —— 最近 1s 渲染
            // 帧数（内存计数，零网络零落盘）；null = 未接线（动态媒体链
            // 帧心跳未接线，如实标注）；0 = 暂停 / 静帧 / 让位（不冒充播放）。
            val wallpaperHeartbeat = LocalWallpaperFrameHeartbeat.current
            val wallpaperResolution = LocalWallpaperResolution.current
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "壁纸帧",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = when {
                        wallpaperResolution == null -> "未接线"
                        wallpaperHeartbeat == null -> "未接线"
                        wallpaperHeartbeat > 0 -> "${'$'}{wallpaperHeartbeat}/s"
                        else -> wallpaperResolution.humanReason
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (lastReport == null) {
                Text(
                    text = "自本版本安装以来未捕获到崩溃",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                // 摘要：报告头五行（时间 / 版本 / 线程 / 设备 / 分隔线前）
                val summary = lastReport!!.lines()
                    .filter { it.isNotBlank() && !it.startsWith("═") }
                    .take(4)
                    .joinToString("\n")
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { showFullReport = true }) {
                        Text("查看完整报告")
                    }
                    TextButton(
                        onClick = {
                            if (CrashGuard.clear(crashRoot)) {
                                lastReport = null
                                reportCount = 0
                            }
                        },
                    ) {
                        Text("清除记录", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }

    if (showFullReport && lastReport != null) {
        AlertDialog(
            onDismissRequest = { showFullReport = false },
            title = { Text("崩溃报告全文") },
            text = {
                Text(
                    text = lastReport!!,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier
                        .heightIn(max = 400.dp)
                        .verticalScroll(rememberScrollState()),
                )
            },
            confirmButton = {
                TextButton(onClick = { showFullReport = false }) { Text("关闭") }
            },
        )
    }

}

/** 字节量人话化（v0.7.8）：整包体积显示在安装按钮上 —— 用户知道要下多大。 */
private fun humanizeBytes(bytes: Long): String = when {
    bytes >= 1024L * 1024 * 1024 -> "%.2f GB".format(bytes / 1024f / 1024f / 1024f)
    bytes >= 1024L * 1024 -> "%.1f MB".format(bytes / 1024f / 1024f)
    bytes >= 1024L -> "%.0f KB".format(bytes / 1024f)
    else -> "$bytes B"
}

// ── N-EXP-002：会话分区（统一会话日志 + 撤销中心 UI）─────────────────

/** 终态 → 徽章语气（四态与 EffectBadge 口径对齐：仅成功是绿）。 */
private fun SessionOutcome.tone(): ChipTone = when (this) {
    SessionOutcome.APPLIED -> ChipTone.OK
    SessionOutcome.REVERTED -> ChipTone.WARN
    SessionOutcome.BLOCKED -> ChipTone.ERROR
    SessionOutcome.PROFILE_ONLY -> ChipTone.NEUTRAL
    SessionOutcome.PURGED -> ChipTone.NEUTRAL
}

/**
 * 会话分区页：倒序渲染统一会话事件（时间 / 归属域 / 终态徽章 / 人话）；
 * 可撤销事件逐条撤销入口（高危二次确认由撤销链自身的人话结果承担）；
 * 清空为显式动作 + 双确认（FR-006）。
 */
@Composable
private fun SessionSectionPage(
    sessionLog: SessionLog,
    onUndoEvent: suspend (String) -> String,
) {
    val scope = rememberCoroutineScope()
    var events by remember { mutableStateOf<List<SessionEvent>?>(null) }
    var busy by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<String?>(null) }
    var purgeConfirm by remember { mutableStateOf(false) }
    val timeFormat = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }

    LaunchedEffect(Unit) { events = sessionLog.events() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp)
            .padding(bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SectionHeader(title = "会话日志与撤销中心")

        // FR 失败语义：落盘失败时 UI 必须标注（不静默假装已入账）
        sessionLog.lastWriteError?.let { err ->
            Text(
                text = "上次写入失败：$err",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }

        feedback?.let { msg ->
            Text(
                text = msg,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        val current = events
        when {
            current == null -> LoadingState(message = "正在读取会话日志…")
            current.isEmpty() -> EmptyState(
                title = "暂无会话记录",
                message = "系统写入动作的终态会自动入账（仅本机保存，可随时清空）",
            )
            else -> current.asReversed().forEach { event ->
                SessionEventRow(
                    event = event,
                    timeText = timeFormat.format(Date(event.atMs)),
                    canUndo = !busy && event.reversible && event.rollbackRef != null,
                    onUndo = {
                        if (busy) return@SessionEventRow
                        busy = true
                        scope.launch {
                            feedback = onUndoEvent(event.id)
                            events = sessionLog.events()
                            busy = false
                        }
                    },
                )
            }
        }

        if (!current.isNullOrEmpty()) {
            OutlinedButton(
                enabled = !busy,
                onClick = { purgeConfirm = true },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("清空会话日志") }
        }
    }

    if (purgeConfirm) {
        AlertDialog(
            onDismissRequest = { purgeConfirm = false },
            title = { Text(text = "清空会话日志？", fontWeight = FontWeight.SemiBold) },
            text = {
                // keep-text: 高危确认（清空会话日志的不可恢复后果与留痕语义）
                Text(
                    text = "删除后不可恢复（清理动作本身会留一条 PURGED 痕迹）；撤销引用同时失效",
                    style = MaterialTheme.typography.bodySmall,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    purgeConfirm = false
                    if (busy) return@TextButton
                    busy = true
                    scope.launch {
                        sessionLog.purge()
                            .onSuccess { feedback = "已清空（保留清理痕迹）" }
                            .onFailure { feedback = "清空失败：${it.message ?: it.javaClass.simpleName}" }
                        events = sessionLog.events()
                        busy = false
                    }
                }) { Text("清空") }
            },
            dismissButton = { TextButton(onClick = { purgeConfirm = false }) { Text("取消") } },
        )
    }
}

@Composable
private fun SessionEventRow(
    event: SessionEvent,
    timeText: String,
    canUndo: Boolean,
    onUndo: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "$timeText · ${event.toolId}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            LabeledStatusChip(text = event.outcome.label, tone = event.outcome.tone())
        }
        Spacer(Modifier.size(6.dp))
        Text(
            text = event.note,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (event.actor != com.abyss.tools.core.shell.SessionActor.USER) {
            Spacer(Modifier.size(4.dp))
            Text(
                text = "发起方：${event.actor.label}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (canUndo) {
            Spacer(Modifier.size(8.dp))
            TextButton(onClick = onUndo) { Text("撤销") }
        } else if (event.reversible && event.rollbackRef == null) {
            Spacer(Modifier.size(4.dp))
            Text(
                text = "撤销引用缺失，无法撤销",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
