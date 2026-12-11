package com.abyss.tools.feature.settings

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.abyss.tools.core.common.UiState
import com.abyss.tools.core.common.background.BackgroundFileSignature
import com.abyss.tools.core.common.background.MpkgContainerKind
import com.abyss.tools.core.common.background.MpkgScanItem
import com.abyss.tools.core.common.background.MpkgScanVerdict
import com.abyss.tools.core.common.background.ScanChannel
import com.abyss.tools.core.common.background.ScanProgress
import com.abyss.tools.core.common.background.ScanRequest
import com.abyss.tools.core.common.background.ScanResult
import com.abyss.tools.core.common.background.toHumanMessage
import com.abyss.tools.core.appearance.AppearanceImageCache
import com.abyss.tools.core.appearance.WallpaperFit
import com.abyss.tools.feature.background.BackgroundRepository
import com.abyss.tools.feature.background.MpkgPreviewSource
import com.abyss.tools.feature.background.MpkgScanStore
import com.abyss.tools.feature.background.MpkgScanner
import com.abyss.tools.feature.background.PkgmPackageDecoder
import com.abyss.tools.feature.background.WALLPAPER_IMAGE_MIMES
import com.abyss.tools.feature.background.readProbeHead
import com.abyss.tools.feature.background.zipHasSceneAt
import com.abyss.tools.feature.interactive.MpkgExtractor
import com.abyss.tools.feature.wallpaper.InAppWallpaperController
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * N-BG-009 §5.5 · 扫描件界面（四态控件 + 列表 + 筛选排序）。
 *
 *  - 四态真实（FR-018）：Loading（进度 + 停止）/ Empty（引导通道 B 与
 *    「打开其他文件」）/ Error（人话 + 重试）/ Data（列表）；
 *  - 扫描纯用户发起前台协程、可取消；取消保留上一轮 Data（FR-014）；
 *  - 每条扫描件：容器徽标 / 大小 / 条目数 / 修改时间 / 来源通道 /
 *    `NEED_AUTH` 置灰（FR-019）；
 *  - 点击 → [MpkgPreviewSheet]（零落盘预览，FR-020~022）；PKGM「设为
 *    壁纸」提取包内图片直通应用内壁纸（N-WP-003）；
 *    图片件（N-WP-002）→ [WallpaperImageSheet]（看图 → 设为壁纸）；
 *  - 底部固定「取消关联」开关（FR-005）与「清理扫描缓存」（FR-016）；
 *  - 手动 DI（AbyssRoot 注入 [MpkgScanner] / [MpkgScanStore] /
 *    [InAppWallpaperController]，零 Hilt）。
 */
@Composable
fun MpkgScanScreen(
    settings: SettingsRepository,
    repo: BackgroundRepository,
    mpkg: MpkgExtractor,
    scanner: MpkgScanner,
    store: MpkgScanStore,
    wallpaper: InAppWallpaperController,
    applyOpenAssociation: (Boolean) -> Result<Unit>,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    val previewSource = remember { MpkgPreviewSource() }
    val decoder = remember { PkgmPackageDecoder() }

    var scanJob by remember { mutableStateOf<Job?>(null) }
    var uiState by remember { mutableStateOf<UiState<ScanResult>>(UiState.Loading) }
    var progress by remember { mutableStateOf<ScanProgress?>(null) }
    var lastResult by remember { mutableStateOf<ScanResult?>(null) }
    var filter by rememberSaveable { mutableStateOf(0) }
    var sort by rememberSaveable { mutableStateOf(0) }
    var previewItem by remember { mutableStateOf<MpkgScanItem?>(null) }
    var externalPreview by remember { mutableStateOf<Pair<Uri, MpkgContainerKind>?>(null) }
    // N-WP-002：图片壁纸预览（扫描件 / 打开其他文件共用；名称可空）。
    var imagePreview by remember { mutableStateOf<Pair<Uri, String?>?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    var importBusy by remember { mutableStateOf(false) }
    // N-WP-002：图片壁纸应用中（复制私有缓存，IO）。
    var imageApplyBusy by remember { mutableStateOf(false) }
    var associationOn by remember { mutableStateOf(settings.mpkgOpenAssociation) }

    fun feedback(message: String) {
        scope.launch { snackbar.showSnackbar(message) }
    }

    fun runScan() {
        scanJob?.cancel()
        scanJob = scope.launch {
            uiState = UiState.Loading
            progress = null
            val request = ScanRequest(
                channels = setOf(ScanChannel.MEDIASTORE, ScanChannel.TREE),
                treeUris = settings.mpkgScanTreeUris,
            )
            try {
                val result = scanner.scan(context, request) { step -> progress = step }
                lastResult = result
                uiState = UiState.Data(result)
            } catch (cancelled: CancellationException) {
                // 取消：保留上一轮 Data（不显示半份列表，FR-014）。
                uiState = lastResult?.let { UiState.Data(it) } ?: UiState.Error("扫描已停止")
                throw cancelled
            } catch (failure: Throwable) {
                uiState = UiState.Error(failure.toHumanMessage())
            }
        }
    }

    // N-WP-001 FR-005：通道 A 的 READ_EXTERNAL_STORAGE 运行时请求。
    // Android 10+ 的 scoped storage 下无此权限则 MediaStore.Files 只见
    // 自己贡献的行（本机扫描恒空的根因，R-03）；拒绝时通道 A 由
    // MpkgScanner 前置闸门跳过、目录树照常 —— 空态页同步明示。
    var hasStorageRead by remember {
        mutableStateOf(
            context.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    val requestStorage = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasStorageRead = granted
        runScan()
    }
    // 首入自动扫描一次（用户进入页面即发起；可随时停止）。API 29+ 且未
    // 授权时先请求存储读取 —— 扫描即用户意图，运行时权限在用户操作语境
    // 中请求；回调后无论授权与否都扫描（拒绝仅降级媒体库通道，目录树
    // 照常，N-WP-001 FR-005）。
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 29 &&
            context.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestStorage.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
        } else {
            runScan()
        }
    }

    // 离开页面清空位图缓存（FR-023）。
    DisposableEffect(Unit) {
        onDispose { previewSource.clearMemory() }
    }

    // 通道 B：目录树授权（FR-012：持久授权 best-effort + 偏好登记 ≤8 棵）。
    val pickTree = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }
        settings.mpkgScanTreeUris =
            (settings.mpkgScanTreeUris + uri.toString()).takeLast(MAX_TREES)
        runScan()
    }


    // 「打开其他文件」（FR-001：`*/*` —— 系统选文件，应用判内容）。
    val openOther = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                val head = readProbeHead(context, uri)
                if (head == null) {
                    Result.failure<MpkgContainerKind>(IllegalStateException("原文件不可用"))
                } else {
                    val isZip = head.size >= 4 &&
                        head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte()
                    val signature = BackgroundFileSignature.sniff(
                        head = head,
                        displayName = null,
                        declaredMime = null,
                        zipHasScene = isZip && zipHasSceneAt(context, uri),
                    )
                    when (signature.kind) {
                        BackgroundFileSignature.SourceKind.MPKG_PKGM ->
                            Result.success(MpkgContainerKind.PKGM)
                        BackgroundFileSignature.SourceKind.MPKG_PKGV ->
                            Result.success(MpkgContainerKind.PKGV)
                        BackgroundFileSignature.SourceKind.MPKG ->
                            Result.success(MpkgContainerKind.ZIP_SCENE)
                        // N-WP-002：白名单图片 → 图片壁纸预览（看图 → 设为
                        // 壁纸）；非白名单媒体（gif / heif / 视频）保持人话拒绝。
                        BackgroundFileSignature.SourceKind.MEDIA ->
                            if (signature.mime in WALLPAPER_IMAGE_MIMES) {
                                Result.success(MpkgContainerKind.IMAGE)
                            } else {
                                Result.failure(
                                    IllegalStateException("该格式暂不支持，仅 PNG / JPEG / WebP"),
                                )
                            }
                        else -> Result.failure(
                            IllegalStateException(signature.reason ?: "认不出这个文件"),
                        )
                    }
                }
            }
            outcome.fold(
                onSuccess = { kind ->
                    // N-WP-002：图片走专用面板（看图 → 设为壁纸），
                    // 其余容器走 mpkg 预览面板。
                    if (kind == MpkgContainerKind.IMAGE) {
                        imagePreview = uri to null
                    } else {
                        externalPreview = uri to kind
                    }
                },
                onFailure = { feedback(it.toHumanMessage()) },
            )
        }
    }

    // N-WP-002 · 图片壁纸应用（移动端壁纸 App 主行动作）：复制进私有缓存
    // （授权撤销不影响已选壁纸，ARC-013 §5.4 ⑤）→ 静态背景链路（单一事实
    // 源 SettingsRepository）→ 应用内动态壁纸让位（替换语义）。
    fun applyImageWallpaper(uri: Uri) {
        if (imageApplyBusy) return
        imageApplyBusy = true
        imagePreview = null
        scope.launch {
            val copied = withContext(Dispatchers.IO) {
                // 持久化授权 best-effort（MediaStore 行无此语义，失败不阻塞）。
                runCatching {
                    context.contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION,
                    )
                }
                AppearanceImageCache.copyFromUri(context, uri)
                    // 替换语义（N-WP-003 0.3）：直图设壁纸同样关闭动态背景。
                    .mapCatching { file ->
                        repo.disable().getOrThrow()
                        file
                    }
            }
            imageApplyBusy = false
            copied.fold(
                onSuccess = {
                    wallpaper.disable()
                    settings.bgUri = uri.toString()
                    if (!settings.bgEnabled) settings.bgEnabled = true
                    // N-WP-005 · 壁纸展示语义（四入口统一口径）：彩色 ·
                    // 全清晰 · 零蒙层，填充 / 位置回默认（设置可重调）。
                    settings.bgGrayscale = false
                    settings.blurEnabled = false
                    settings.bgScrim = 0f
                    settings.bgFit = WallpaperFit.CROP
                    settings.bgOffsetX = 0f
                    settings.bgOffsetY = 0f
                    feedback("已设为应用背景（自定义）")
                },
                onFailure = { feedback(it.message ?: "这张图片无法读取，请换一张") },
            )
        }
    }

    // N-WP-003 · 壁纸包「设为壁纸」直通（移动端壁纸 App 主行动作）：
    // 提取包内最大图片（PKGM IMAGE 条目 dataSize 最大者）→ 字节直存外观
    // 私有缓存（AppearanceImageCache.saveBytes 原子替换，授权撤销不影响
    // 已选壁纸）→ 静态背景链路（SettingsRepository 单一事实源，与直图
    // 同链）→ 应用内动态壁纸让位（替换语义，N-WP-002 同口径）。
    fun applyPkgmWallpaper(uri: Uri) {
        if (imageApplyBusy) return
        imageApplyBusy = true
        previewItem = null
        externalPreview = null
        scope.launch {
            val saved = withContext(Dispatchers.IO) {
                previewSource.extractWallpaperImage(context, uri)
                    .mapCatching { image ->
                        AppearanceImageCache.saveBytes(context, image.bytes, image.extension).getOrThrow()
                    }
                    .mapCatching { file ->
                        // 替换语义（N-WP-003 0.3）：「设为壁纸」= 本图成为
                        // 当前壁纸 —— 动态背景同步关闭，否则其优先级会压制
                        // 静态壁纸（提示成功却不可见的缺陷形态）。
                        repo.disable().getOrThrow()
                        file
                    }
            }
            imageApplyBusy = false
            saved.fold(
                onSuccess = {
                    wallpaper.disable()
                    settings.bgUri = uri.toString()
                    if (!settings.bgEnabled) settings.bgEnabled = true
                    // N-WP-005 · 壁纸展示语义（四入口统一口径）：彩色 ·
                    // 全清晰 · 零蒙层，填充 / 位置回默认（静态背景调校
                    // UI 已随 N-WP-009 v2 分区重组下线，壁纸入口见
                    // 设置 → 外观 → 自定义壁纸）。
                    settings.bgGrayscale = false
                    settings.blurEnabled = false
                    settings.bgScrim = 0f
                    settings.bgFit = WallpaperFit.CROP
                    settings.bgOffsetX = 0f
                    settings.bgOffsetY = 0f
                    feedback("已设为应用背景（自定义）")
                },
                onFailure = { feedback(it.toHumanMessage()) },
            )
        }
    }

    // 列表可见集（筛选 + 排序，默认按修改时间倒序；N-WP-002：+图片档）。
    val allItems = (uiState as? UiState.Data)?.value?.items
    val visible = remember(allItems, filter, sort) {
        val base = when (filter) {
            1 -> allItems?.filter { it.container == MpkgContainerKind.PKGM.name }
            2 -> allItems?.filter { it.container == MpkgContainerKind.ZIP_SCENE.name }
            3 -> allItems?.filter { it.container == MpkgContainerKind.IMAGE.name }
            4 -> allItems?.filter { it.verdict == MpkgScanVerdict.NEED_AUTH.name }
            else -> allItems
        } ?: emptyList()
        when (sort) {
            1 -> base.sortedBy { it.displayName.lowercase(Locale.ROOT) }
            2 -> base.sortedByDescending { it.sizeBytes }
            else -> base.sortedByDescending { it.lastModifiedMs }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            SettingsDetailHeader(title = "本机扫描", onBack = onBack)

            when (val state = uiState) {
                is UiState.Loading -> LoadingPane(progress) { scanJob?.cancel() }
                is UiState.Error -> ErrorPane(state.message, onRetry = { runScan() }) {
                    pickTree.launch(null)
                }
                is UiState.Data -> if (state.value.items.isEmpty()) {
                    EmptyPane(
                        hasStorageRead = hasStorageRead,
                        onRequestPermission = {
                            requestStorage.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
                        },
                        onPickTree = { pickTree.launch(null) },
                        onOpenOther = { openOther.launch(arrayOf("*/*")) },
                    )
                } else {
                    DataPane(
                        result = state.value,
                        visible = visible,
                        filter = filter,
                        sort = sort,
                        onFilter = { filter = it },
                        onSort = { sort = it },
                        onRescan = { runScan() },
                        onOpenItem = { item ->
                            if (item.verdict == MpkgScanVerdict.NEED_AUTH.name) {
                                feedback("目录授权已失效")
                            } else if (item.container == MpkgContainerKind.IMAGE.name) {
                                imagePreview = Uri.parse(item.uri) to item.displayName
                            } else {
                                previewItem = item
                            }
                        },
                    )
                }
            }

            // 底部固定：取消关联开关（FR-005）+ 清理缓存（FR-016）。
            AssociationCard(
                enabled = associationOn,
                onToggle = { enabled ->
                    applyOpenAssociation(enabled).fold(
                        onSuccess = {
                            associationOn = enabled
                            settings.mpkgOpenAssociation = enabled
                        },
                        onFailure = { feedback(it.toHumanMessage()) },
                    )
                },
                onClearCache = { confirmClear = true },
            )
        }

        SnackbarHost(
            hostState = snackbar,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }

    // ── 预览面板（扫描件 / 打开其他文件共用，FR-025）─────────────────
    previewItem?.let { item ->
        MpkgPreviewSheet(
            displayName = item.displayName,
            uri = Uri.parse(item.uri),
            kind = if (item.container == MpkgContainerKind.ZIP_SCENE.name) {
                MpkgContainerKind.ZIP_SCENE
            } else {
                MpkgContainerKind.PKGM
            },
            previewSource = previewSource,
            decoder = decoder,
            onImportZipScene = {
                if (!importBusy) {
                    importBusy = true
                    previewItem = null
                    scope.launch {
                        val outcome = withContext(Dispatchers.IO) {
                            importViaRouter(
                                context,
                                repo,
                                mpkg,
                                Uri.parse(item.uri),
                                settings.monoTheme,
                            )
                        }
                        importBusy = false
                        outcome.fold(
                            onSuccess = { feedback(importSuccessText(it)) },
                            onFailure = { feedback(it.toHumanMessage()) },
                        )
                    }
                }
            },
            onDismiss = { previewItem = null },
            onFeedback = { feedback(it) },
            onSetWallpaper = { applyPkgmWallpaper(Uri.parse(item.uri)) },
            wallpaperBusy = imageApplyBusy,
        )
    }

    externalPreview?.let { (uri, kind) ->
        MpkgPreviewSheet(
            displayName = null,
            uri = uri,
            kind = kind,
            previewSource = previewSource,
            decoder = decoder,
            onImportZipScene = {
                if (!importBusy) {
                    importBusy = true
                    externalPreview = null
                    scope.launch {
                        val outcome = withContext(Dispatchers.IO) {
                            importViaRouter(
                                context,
                                repo,
                                mpkg,
                                uri,
                                settings.monoTheme,
                            )
                        }
                        importBusy = false
                        outcome.fold(
                            onSuccess = { feedback(importSuccessText(it)) },
                            onFailure = { feedback(it.toHumanMessage()) },
                        )
                    }
                }
            },
            onDismiss = { externalPreview = null },
            onFeedback = { feedback(it) },
            onSetWallpaper = { applyPkgmWallpaper(uri) },
            wallpaperBusy = imageApplyBusy,
        )
    }

    // N-WP-002：图片壁纸预览面板（扫描件 / 打开其他文件共用）。
    imagePreview?.let { (uri, name) ->
        WallpaperImageSheet(
            displayName = name,
            uri = uri,
            previewSource = previewSource,
            busy = imageApplyBusy,
            onApply = { applyImageWallpaper(uri) },
            onDismiss = { if (!imageApplyBusy) imagePreview = null },
        )
    }

    // 清理扫描缓存（二次确认；索引删除即无痕，FR-016）。
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("清理扫描缓存") },
            text = { Text("删除本机扫描索引，不影响已导入壁纸") },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    store.clear()
                    feedback("已清理")
                }) { Text("清理") }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("取消") }
            },
        )
    }
}

// ── 四态控件 ───────────────────────────────────────────────────────

@Composable
private fun LoadingPane(progress: ScanProgress?, onStop: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        CircularProgressIndicator()
        Spacer(Modifier.size(12.dp))
        Text(
            text = "已扫 ${progress?.scanned ?: 0} 个 · 找到 ${progress?.candidates ?: 0} 个",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        // 委托属性不做智能转换（let 局部化）。
        progress?.let { step ->
            Text(
                text = "正在扫描${channelLabel(listOf(step.channel.name))}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.size(16.dp))
        OutlinedButton(onClick = onStop) { Text("停止扫描") }
    }
}

/**
 * 空态：区分「真的没扫到」与「媒体库通道因未授权不可用」（N-WP-001
 * FR-006 —— 未授权不再伪装成「没文件」），并提供再授权入口。
 */
@Composable
private fun EmptyPane(
    hasStorageRead: Boolean,
    onRequestPermission: () -> Unit,
    onPickTree: () -> Unit,
    onOpenOther: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = "没找到壁纸包与图片",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.size(6.dp))
        Text(
            text = if (hasStorageRead) {
                "扫描覆盖壁纸包、相册图片与授权目录"
            } else {
                "存储读取未授权，媒体库通道不可用"
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.size(16.dp))
        if (!hasStorageRead) {
            OutlinedButton(
                onClick = onRequestPermission,
                modifier = Modifier.fillMaxWidth(),
            ) { Text("授予存储权限") }
            Spacer(Modifier.size(8.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onPickTree) { Text("选择扫描目录") }
            OutlinedButton(onClick = onOpenOther) { Text("打开其他文件") }
        }
    }
}

@Composable
private fun ErrorPane(
    message: String,
    onRetry: () -> Unit,
    onPickTree: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
        )
        Spacer(Modifier.size(16.dp))
        OutlinedButton(onClick = onRetry) { Text("重试") }
        TextButton(onClick = onPickTree) { Text("选择扫描目录") }
    }
}

@Composable
private fun DataPane(
    result: ScanResult,
    visible: List<MpkgScanItem>,
    filter: Int,
    sort: Int,
    onFilter: (Int) -> Unit,
    onSort: (Int) -> Unit,
    onRescan: () -> Unit,
    onOpenItem: (MpkgScanItem) -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                listOf("全部", "真实容器", "场景包", "图片", "需授权").forEachIndexed { index, label ->
                    FilterChip(
                        selected = filter == index,
                        onClick = { onFilter(index) },
                        label = { Text(label) },
                    )
                }
            }
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                listOf("按时间", "按名称", "按大小").forEachIndexed { index, label ->
                    AssistChip(onClick = { onSort(index) }, label = { Text(label) })
                }
                TextButton(onClick = onRescan) { Text("重扫") }
            }
            if (result.truncated) {
                Text(
                    text = "结果较多，已显示前 2000 个",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(visible, key = { it.uri }) { item ->
                ScanItemRow(item = item, onClick = { onOpenItem(item) })
            }
        }
    }
}

// ── 扫描件行 ───────────────────────────────────────────────────────

@Composable
private fun ScanItemRow(item: MpkgScanItem, onClick: () -> Unit) {
    val needAuth = item.verdict == MpkgScanVerdict.NEED_AUTH.name
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
            .clickable { onClick() }
            .then(if (needAuth) Modifier.alpha(0.55f) else Modifier)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .sizeIn(minWidth = 56.dp, minHeight = 24.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.secondaryContainer)
                .padding(horizontal = 8.dp, vertical = 2.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = when {
                    needAuth -> "需授权"
                    item.verdict == MpkgScanVerdict.PENDING.name -> "待校验"
                    item.container == MpkgContainerKind.ZIP_SCENE.name -> "场景包"
                    item.container == MpkgContainerKind.IMAGE.name -> "图片"
                    else -> "PKGM"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
        Column(Modifier.weight(1f)) {
            Text(
                text = item.displayName,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = listOfNotNull(
                    humanBytes(item.sizeBytes),
                    item.entryCount?.let { "$it 条目" },
                    formatDate(item.lastModifiedMs),
                ).joinToString(" · "),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!needAuth) {
                Text(
                    text = item.projectTitle ?: channelLabel(item.sourceChannels),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

// ── 底部固定卡（关联开关 + 清理缓存）──────────────────────────────

@Composable
private fun AssociationCard(
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
    onClearCache: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 8.dp)
            .clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = "文件管理器关联打开",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "关闭后不再出现在打开方式",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = enabled, onCheckedChange = onToggle)
        }
        TextButton(onClick = onClearCache) { Text("清理扫描缓存") }
    }
}

// ── 工具 ───────────────────────────────────────────────────────────

/** 通道徽标（中文短标签；未知通道人话占位，不崩）。 */
private fun channelLabel(channels: List<String>): String = channels
    .map { name ->
        when (runCatching { ScanChannel.valueOf(name) }.getOrNull()) {
            ScanChannel.MEDIASTORE -> "媒体库"
            ScanChannel.TREE -> "目录"
            ScanChannel.SHIZUKU -> "Shizuku"
            null -> "未知"
        }
    }
    .joinToString("/")

private val scanDateFmt = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())

private fun formatDate(ms: Long): String =
    if (ms <= 0) "--" else scanDateFmt.format(Date(ms))

private const val MAX_TREES = 8
