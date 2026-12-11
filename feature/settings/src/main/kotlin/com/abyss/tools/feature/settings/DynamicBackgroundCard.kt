package com.abyss.tools.feature.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.abyss.tools.core.common.background.BackgroundErrorCode
import com.abyss.tools.core.common.background.BackgroundQuality
import com.abyss.tools.core.common.background.SamplePolicy
import com.abyss.tools.core.common.background.toHumanMessage
import com.abyss.tools.feature.background.BackgroundRepository
import com.abyss.tools.feature.background.ImportRoute
import com.abyss.tools.feature.background.MpkgImportRouter
import com.abyss.tools.feature.background.PkgmMediaImporter
import com.abyss.tools.feature.background.PkgmPackageDecoder
import com.abyss.tools.feature.background.PosterExtractor
import com.abyss.tools.feature.background.SafBackgroundAssetGateway
import com.abyss.tools.feature.background.SystemWallpaperGateway
import com.abyss.tools.feature.interactive.MpkgExtractor
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * N-BG-006 / N-BG-009 · 动态背景导入路由助手（原「动态背景」设置卡随
 * N-UI-006 壁纸分区重组下线 —— 卡片 UI 与私有子行已删，本文件只保留
 * 扫描页 [MpkgScanScreen] 与外部打开入口 MpkgOpenActivity 共用的导入
 * 链：[RouteDispatch] / [executeRoute] / [finishMediaImport] /
 * [finishZipImport] / [finishPkgmImport] / [importSuccessText] /
 * [importViaRouter]。
 *
 * 语义不变（N-BG-007 FR-012/016 收口口径）：
 *  - 全链路失败 [toHumanMessage] 人话回执（FR-014：UI 无 `E_BG_*` 码）；
 *  - 浏览入口选到非 PKGM 时回执引导并丢弃已搬运的整包产物；
 *  - N-BG-009 起 internal：扫描页 / 外部打开入口经 [importViaRouter] 共用。
 */
/** 路由执行结果（UI 分派四态：浏览就绪 / 导入完成 / 引导回执 / 失败）。 */
internal sealed interface RouteDispatch {
    /** PKG 只读浏览就绪（零状态变更，拉起 PkgmBrowserSheet）。 */
    data class Browsed(val opened: PkgmPackageDecoder.OpenedPackage) : RouteDispatch

    /** 媒体 / ZIP 导入完成（kind → 成功文案；mutates 决定静态让位）。 */
    data class Imported(val kind: String, val mutates: Boolean) : RouteDispatch

    /** 人话回执（拒收 / 引导，零状态变更）。 */
    data class Feedback(val human: String) : RouteDispatch

    /** 失败（人话收敛在 UI 侧 toHumanMessage）。 */
    data class Failed(val error: Throwable) : RouteDispatch
}

/**
 * Stage 3 执行（IO 线程）：Media / ZipScene 沿用 N-BG-007 的网关 / 解包器
 * + 真实闸门快照（零改动收口）；浏览入口选到非 PKGM 时回执引导并丢弃已
 * 搬运的整包产物（FR-012 / FR-016）；全部失败交 [RouteDispatch.Failed]。
 * N-BG-009 起 internal：扫描页 / 外部打开入口经 [importViaRouter] 共用。
 */
internal fun executeRoute(
    context: android.content.Context,
    repo: BackgroundRepository,
    mpkg: MpkgExtractor,
    route: ImportRoute,
    mono: Boolean,
    fromBrowse: Boolean,
): RouteDispatch = try {
    when (route) {
        is ImportRoute.Rejected -> RouteDispatch.Feedback(route.human)
        is ImportRoute.PkgmPackage ->
            if (fromBrowse) {
                RouteDispatch.Browsed(route.opened)
            } else {
                val imported = PkgmMediaImporter()
                    .import(context, repo, route.opened, mono)
                    .getOrElse { throw it }
                RouteDispatch.Imported(imported.kind, mutates = true)
            }
        is ImportRoute.Media ->
            if (fromBrowse) {
                runCatching { route.snapshot.file.delete() }
                RouteDispatch.Feedback("请用导入入口")
            } else {
                RouteDispatch.Imported(
                    finishMediaImport(context, repo, route, mono),
                    route.mutatesBackground,
                )
            }
        is ImportRoute.ZipScene ->
            if (fromBrowse) {
                runCatching { route.snapshot.file.delete() }
                RouteDispatch.Feedback("请用导入入口")
            } else {
                RouteDispatch.Imported(
                    finishZipImport(context, repo, mpkg, route, mono),
                    route.mutatesBackground,
                )
            }
    }
} catch (t: Throwable) {
    RouteDispatch.Failed(t)
}

/** 媒体收口（沿用 N-BG-007 语义：import → 导入时刻真实闸门快照 → register）。 */
internal fun finishMediaImport(
    context: android.content.Context,
    repo: BackgroundRepository,
    route: ImportRoute.Media,
    mono: Boolean,
): String {
    try {
        val asset = SafBackgroundAssetGateway.import(route.snapshot, route.signature, repo)
            .getOrElse { throw it }
        val gate = SafBackgroundAssetGateway.importGate(
            context,
            mono,
            asset.mime.takeIf { it.startsWith("video/") },
        )
        SafBackgroundAssetGateway.register(repo, asset, gate).getOrElse { throw it }
        return asset.kind
    } finally {
        // 临时区清场（媒体成功路径已原子改名 / 去重即弃；失败即删半份文件）。
        runCatching { route.snapshot.file.delete() }
    }
}

/** ZIP 场景包收口（N-BG-005 链零改动：extract → 真实闸门快照 → register）。 */
internal fun finishZipImport(
    context: android.content.Context,
    repo: BackgroundRepository,
    mpkg: MpkgExtractor,
    route: ImportRoute.ZipScene,
    mono: Boolean,
): String {
    try {
        val unpacked = mpkg.extract(route.snapshot).getOrElse { throw it }
        val gate = SafBackgroundAssetGateway.importGate(
            context,
            mono,
            unpacked.media.mime.takeIf { it.startsWith("video/") },
        )
        mpkg.register(unpacked, gate).getOrElse { throw it }
        return "MPKG"
    } finally {
        // 临时区清场（解包链读完即弃）。
        runCatching { route.snapshot.file.delete() }
    }
}


/** N-BG-011：PKG 容器媒体提取 → 同一 DC-014 注册链；返回播放资产 kind。 */
internal fun finishPkgmImport(
    context: android.content.Context,
    repo: BackgroundRepository,
    route: ImportRoute.PkgmPackage,
    mono: Boolean,
): String {
    return PkgmMediaImporter()
        .import(context, repo, route.opened, mono)
        .getOrElse { throw it }
        .kind
}

/** 导入成功回执（N-BG-009 起公共可见：扫描页 / 外部打开入口同口径）。 */
fun importSuccessText(kind: String): String = when (kind) {
    "ANIMATED_IMAGE" -> "动图已应用"
    "VIDEO" -> "视频已应用"
    "MPKG", "MPKG_MEDIA" -> "壁纸包已解包"
    else -> "背景已应用"
}

/**
 * N-BG-009 · 外部入口统一导入（扫描页预览「导入为动态壁纸」/ 系统关联
 * 打开 ACTION_VIEW 的 ZIP 场景包导入）：与主卡两入口共用
 * [MpkgImportRouter] 单路由与收口（零第二套判定）。
 *
 * 返回值 = [importSuccessText] 的 kind；浏览分支由 UI 直接打开浏览器；导入分支提取媒体并返回资产 kind；拒收 / 失败 → Result.failure 人话。
 */
fun importViaRouter(
    context: android.content.Context,
    repo: BackgroundRepository,
    mpkg: MpkgExtractor,
    uri: Uri,
    mono: Boolean,
): Result<String> = runCatching {
    val route = MpkgImportRouter.resolve(context, uri, repo).getOrElse { original ->
        throw original
    }
    when (route) {
        is ImportRoute.Rejected -> throw IllegalStateException(route.human)
        is ImportRoute.PkgmPackage -> finishPkgmImport(context, repo, route, mono)
        is ImportRoute.Media -> finishMediaImport(context, repo, route, mono)
        is ImportRoute.ZipScene -> finishZipImport(context, repo, mpkg, route, mono)
    }
}

/** 通道 B：poster 重抽帧 + setStream（Binder 链路必须非主线程）。 */
private fun applySystemWallpaper(
    context: android.content.Context,
    repo: BackgroundRepository,
    gateway: SystemWallpaperGateway,
    asset: com.abyss.tools.core.common.background.BackgroundAsset,
): Result<Unit> {
    return runCatching {
        val posterResult = PosterExtractor.extract(
            context,
            repo,
            asset,
            BackgroundQuality.BALANCED,
        ).getOrElse { throw it }
        gateway.applyStatic(asset, posterResult.poster.asAndroidBitmap())
            .getOrElse { throw it }
        // 通道 B 结果回填（本地审计回显，DC-014 systemWallpaper；
        // 回填失败不影响主结果 —— 壁纸已写入）。
        repo.update { spec ->
            spec.copy(
                systemWallpaper = spec.systemWallpaper.copy(
                    appliedAt = java.time.OffsetDateTime.now().toString(),
                    flags = listOf("SYSTEM", "LOCK"),
                    lastResult = "OK",
                ),
            )
        }.getOrNull()
        Unit
    }
}
