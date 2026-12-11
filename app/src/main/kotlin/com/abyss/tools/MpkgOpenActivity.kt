package com.abyss.tools

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.abyss.tools.core.appearance.AppearanceImageCache
import com.abyss.tools.core.appearance.WallpaperFit
import com.abyss.tools.core.common.background.BackgroundFileSignature
import com.abyss.tools.core.common.background.MpkgContainerKind
import com.abyss.tools.core.common.background.toHumanMessage
import com.abyss.tools.core.designsystem.theme.AbyssTheme
import com.abyss.tools.core.designsystem.theme.CyberpunkAccent
import com.abyss.tools.feature.background.MpkgPreviewSource
import com.abyss.tools.feature.background.PkgmPackageDecoder
import com.abyss.tools.feature.background.readProbeHead
import com.abyss.tools.feature.background.zipHasSceneAt
import com.abyss.tools.feature.settings.MpkgPreviewSheet
import com.abyss.tools.feature.settings.importViaRouter
import com.abyss.tools.feature.settings.importSuccessText
import com.abyss.tools.feature.wallpaper.InAppWallpaperController
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * N-BG-009 §5.2.2 / FR-002~FR-004 · `.mpkg` 系统`ACTION_VIEW` 关联入口。
 *
 * 宽 MIME 注册的代价与闸门：本 Activity 可能被任意「打开方式」唤起，
 * **第一件事**就是读 `intent.data` 前 32 字节跑 [BackgroundFileSignature]
 * 决策表（N-BG-008 四态魔数）
 * 闸门 —— 非 `PKGM` / `ZIP_SCENE` 立即 Toast「不是壁纸包」+ finish
 * （零授权、零落盘、零主界面跳转，FR-003）。
 *
 * 授权传递（FR-004）：外部 `content://` 的临时读授权只在本 Activity
 * 存活 —— 预览在**本 Activity 内**直接完成（薄壳 `setContent`），不转交
 * `MainActivity`（避免 grant 丢失），不进主返回栈。
 *
 * 「取消关联」：设置页开关（[MpkgOpenAssociation] 经
 * `setComponentEnabledSetting` 显式启停，默认开，FR-005）。
 */
class MpkgOpenActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uri = intent?.data
        if (uri == null) {
            rejectAndFinish()
            return
        }
        setContent {
            // 主题与主壳同构（Application 竞态期诚实回落默认色板）。
            val registry = ServiceRegistry
            val ready = registry.ready
            AbyssTheme(
                dynamicColor = if (ready) registry.settings.dynamicColor else false,
                mono = if (ready) registry.settings.monoTheme else false,
                // ARC-014 D-3：赛博档同构接线（与主壳同源，竞态期诚实回落）。
                cyberpunk = if (ready) registry.settings.cyberpunkTheme else false,
                // ARC-014 M3 D-13：强调色子档同源接线（竞态期回 EYE_RED 缺省）。
                cyberpunkAccent = if (ready) registry.settings.cyberpunkAccent else CyberpunkAccent.EYE_RED,
            ) {
                GateSurface(uri)
            }
        }
    }

    private fun rejectAndFinish() {
        Toast.makeText(applicationContext, "不是壁纸包", Toast.LENGTH_SHORT).show()
        finish()
    }

    @Composable
    private fun GateSurface(uri: Uri) {
        val context = LocalContext.current

        // 魔数闸门（32 字节 → 四态；非壁纸包立即 finish，FR-003）。
        val gate by produceState<GateResult?>(initialValue = null, uri) {
            value = withContext(Dispatchers.IO) { gateKind(context, uri) }
        }

        when (val result = gate) {
            null -> Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                CircularProgressIndicator(modifier = Modifier.size(32.dp))
                Text(
                    text = "识别中",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
            GateResult.Rejected -> {
                LaunchedEffect(Unit) {
                    Toast.makeText(context, "不是壁纸包", Toast.LENGTH_SHORT).show()
                    finish()
                }
                Box(modifier = Modifier.fillMaxSize())
            }
            is GateResult.Allowed -> OpenBody(uri = uri, kind = result.kind)
        }
    }

    @Composable
    private fun OpenBody(uri: Uri, kind: MpkgContainerKind) {
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val previewSource = remember { MpkgPreviewSource() }
        val decoder = remember { PkgmPackageDecoder() }
        var importBusy by remember { mutableStateOf(false) }

        MpkgPreviewSheet(
            displayName = null,
            uri = uri,
            kind = kind,
            previewSource = previewSource,
            decoder = decoder,
            onImportZipScene = {
                if (!importBusy) {
                    importBusy = true
                    scope.launch {
                        val registry = ServiceRegistry
                        val outcome = withContext(Dispatchers.IO) {
                            if (registry.ready) {
                                importViaRouter(
                                    context,
                                    registry.backgroundRepository,
                                    registry.mpkgExtractor,
                                    uri,
                                    registry.settings.monoTheme,
                                )
                            } else {
                                Result.failure(IllegalStateException("应用初始化未完成"))
                            }
                        }
                        importBusy = false
                        outcome.fold(
                            onSuccess = { kindTag ->
                                Toast.makeText(
                                    context,
                                    importSuccessText(kindTag),
                                    Toast.LENGTH_SHORT,
                                ).show()
                            },
                            onFailure = { failure ->
                                Toast.makeText(
                                    context,
                                    failure.toHumanMessage(),
                                    Toast.LENGTH_LONG,
                                ).show()
                            },
                        )
                    }
                }
            },
            onSetWallpaper = {
                // N-WP-003：PKGM「设为壁纸」直通 —— 提取包内最大图片 →
                // 外观私有缓存 → 静态背景链路（ServiceRegistry 单一事实源）；
                // 应用内动态壁纸经 yieldToStaticWallpaper 让位（替换语义）。
                if (!importBusy) {
                    importBusy = true
                    scope.launch {
                        val registry = ServiceRegistry
                        val saved = withContext(Dispatchers.IO) {
                            if (!registry.ready) {
                                Result.failure<File>(IllegalStateException("应用初始化未完成，请稍后重试"))
                            } else {
                                previewSource.extractWallpaperImage(context, uri)
                                    .mapCatching { image ->
                                        AppearanceImageCache.saveBytes(
                                            context,
                                            image.bytes,
                                            image.extension,
                                        ).getOrThrow()
                                    }
                                    // 替换语义（N-WP-003 0.3）：设壁纸同步关闭动态背景
                                    .mapCatching { file ->
                                        registry.backgroundRepository.disable().getOrThrow()
                                        file
                                    }
                            }
                        }
                        importBusy = false
                        saved.fold(
                            onSuccess = {
                                InAppWallpaperController.yieldToStaticWallpaper(context)
                                registry.settings.bgUri = uri.toString()
                                if (!registry.settings.bgEnabled) registry.settings.bgEnabled = true
                                // N-WP-005 · 壁纸展示语义：彩色 · 全清晰 · 零蒙层
                                //（四入口统一口径；填充 / 位置 / 大小回默认，
                                // 静态背景调校 UI 已随 N-WP-009 v2 分区重组下线）。
                                registry.settings.bgGrayscale = false
                                registry.settings.blurEnabled = false
                                registry.settings.bgScrim = 0f
                                registry.settings.bgFit = WallpaperFit.CROP
                                registry.settings.bgOffsetX = 0f
                                registry.settings.bgOffsetY = 0f
                                Toast.makeText(
                                    context,
                                    "已设为应用背景（自定义）",
                                    Toast.LENGTH_SHORT,
                                ).show()
                            },
                            onFailure = { failure ->
                                Toast.makeText(
                                    context,
                                    failure.toHumanMessage(),
                                    Toast.LENGTH_LONG,
                                ).show()
                            },
                        )
                    }
                }
            },
            wallpaperBusy = importBusy,
            onDismiss = { finish() },
            onFeedback = { message ->
                Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            },
        )
    }

    // ── 闸门（纯判定；IO 后台执行）──────────────────────────────────

    private sealed interface GateResult {
        data class Allowed(val kind: MpkgContainerKind) : GateResult
        data object Rejected : GateResult
    }

    private fun gateKind(context: Context, uri: Uri): GateResult {
        val head = readProbeHead(context, uri)
        if (head == null || head.isEmpty()) return GateResult.Rejected
        val isZip = head.size >= 4 &&
            head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte()
        val signature = BackgroundFileSignature.sniff(
            head = head,
            displayName = null,
            declaredMime = null,
            zipHasScene = isZip && zipHasSceneAt(context, uri),
        )
        return when (signature.kind) {
            BackgroundFileSignature.SourceKind.MPKG_PKGM ->
                GateResult.Allowed(MpkgContainerKind.PKGM)
            BackgroundFileSignature.SourceKind.MPKG_PKGV ->
                GateResult.Allowed(MpkgContainerKind.PKGV)
            BackgroundFileSignature.SourceKind.MPKG ->
                GateResult.Allowed(MpkgContainerKind.ZIP_SCENE)
            else -> GateResult.Rejected
        }
    }
}

/**
 * N-BG-009 FR-005 ·「取消关联」网关（`setComponentEnabledSetting` 显式
 * 启停 [MpkgOpenActivity]；偏好存 SettingsRepository，默认开）。
 */
object MpkgOpenAssociation {

    fun apply(context: Context, enabled: Boolean): Result<Unit> = runCatching {
        context.packageManager.setComponentEnabledSetting(
            ComponentName(context, MpkgOpenActivity::class.java),
            if (enabled) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            } else {
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            },
            PackageManager.DONT_KILL_APP,
        )
        Unit
    }
}
