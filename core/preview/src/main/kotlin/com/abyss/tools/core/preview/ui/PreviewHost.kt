package com.abyss.tools.core.preview.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Toc
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.abyss.tools.core.designsystem.glass.AbyssGlassSurface
import com.abyss.tools.core.preview.R
import com.abyss.tools.core.preview.contract.DegradeReason
import com.abyss.tools.core.preview.contract.PageMode
import com.abyss.tools.core.preview.contract.PreviewDescriptor
import com.abyss.tools.core.preview.contract.PreviewRequest
import com.abyss.tools.core.preview.contract.PreviewUiState
import com.abyss.tools.core.preview.contract.ReaderPrefs
import com.abyss.tools.core.preview.contract.Stage
import com.abyss.tools.core.preview.contract.ThemeMode
import com.abyss.tools.core.preview.ui.content.DescriptorContent
import com.abyss.tools.core.preview.ui.content.exportText
import com.abyss.tools.core.preview.ui.content.searchHits
import kotlinx.coroutines.launch

/**
 * N-FPV-001 · 预览宿主（全屏阅读器）。
 *
 * 结构：玻璃顶栏 → 内容区 → 玻璃底栏，外加查找 / 目录 / 偏好三个浮层。
 * 返回栈纪律：系统返回先关浮层，再退路由；压缩包内嵌预览先退子预览。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PreviewHost(
    request: PreviewRequest,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenExternal: (String) -> Unit = {},
    compact: Boolean = false,
) {
    val context = LocalContext.current
    val controller = remember(request.uri) { PreviewController(context) }
    var childRequest by remember { mutableStateOf<PreviewRequest?>(null) }
    var searchOpen by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var prefsOpen by remember { mutableStateOf(false) }
    var tocOpen by remember { mutableStateOf(false) }
    var tocAnchor by remember { mutableStateOf(-1) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(request) { controller.open(request) }
    DisposableEffect(controller) {
        onDispose { controller.close() }
    }

    val state = controller.state
    val hits = remember(state.descriptor, query) { searchHits(state.descriptor, query) }
    val shareText = remember(state.descriptor) { exportText(state.descriptor) }

    BackHandler(enabled = searchOpen || prefsOpen || tocOpen || childRequest != null) {
        when {
            childRequest != null -> childRequest = null
            searchOpen -> searchOpen = false
            prefsOpen -> prefsOpen = false
            tocOpen -> tocOpen = false
        }
    }

    childRequest?.let { child ->
        PreviewHost(
            request = child,
            onClose = { childRequest = null },
            onOpenExternal = onOpenExternal,
        )
        return
    }

    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        val wide = maxWidth >= 840.dp
        val toc = tocOf(state.descriptor)
        Row(Modifier.fillMaxSize()) {
            if (wide && toc.isNotEmpty()) {
                TocRail(toc = toc, onSelect = { anchor -> tocAnchor = anchor })
            }
            Column(Modifier.weight(1f).fillMaxHeight()) {
            if (!compact) {
                PreviewTopBar(
                    title = state.fileName,
                    descriptor = state.descriptor,
                    degradeReason = state.degradeReason,
                    onBack = onClose,
                    onSearch = { searchOpen = true },
                    onToc = { tocOpen = true },
                    onPrefs = { prefsOpen = true },
                    onShare = shareText?.let { text -> { sharePlainText(context, text) } },
                    hasToc = toc.isNotEmpty(),
                    searchable = state.descriptor.isSearchable(),
                )
            }

            Box(Modifier.fillMaxSize()) {
                when (state.stage) {
                    Stage.Idle, Stage.Probing, Stage.Parsing, Stage.Rendering -> LoadingPane()
                    Stage.Ready -> {
                        val descriptor = state.descriptor
                        if (descriptor != null) {
                            DescriptorContent(
                                descriptor = descriptor,
                                source = controller.sourceForRender(),
                                uri = request.uri,
                                prefs = state.prefs,
                                query = query,
                                modifier = Modifier.fillMaxSize(),
                                scrollTo = tocAnchor,
                                onOpenEntry = { name ->
                                    scope.launch {
                                        val file = controller.extractEntry(name)
                                        if (file != null) {
                                            childRequest = PreviewRequest(
                                                uri = Uri.fromFile(file).toString(),
                                                displayName = name,
                                            )
                                        }
                                    }
                                },
                            )
                        }
                    }
                    Stage.Error -> ErrorPane(
                        reason = state.error ?: DegradeReason.Unsupported,
                        onRetry = { controller.retry() },
                        onOpenExternal = { onOpenExternal(request.uri) },
                    )
                }
            }

            if (!compact) {
                PreviewBottomBar(
                    state = state,
                    hits = hits.size,
                    onSearch = { searchOpen = true },
                    onToc = { tocOpen = true },
                    onPrefs = { prefsOpen = true },
                    hasToc = toc.isNotEmpty(),
                )
            }
            }
        }

        if (searchOpen) {
            SearchOverlay(
                query = query,
                hits = hits.size,
                onQuery = { query = it },
                onClose = { searchOpen = false; query = "" },
            )
        }
        if (prefsOpen) {
            PrefsSheet(
                prefs = state.prefs,
                onUpdate = { controller.updatePrefs { _ -> it } },
                onDismiss = { prefsOpen = false },
            )
        }
        if (tocOpen) {
            TocSheet(
                toc = toc,
                onDismiss = { tocOpen = false },
                onSelect = { anchor ->
                    tocAnchor = anchor
                    tocOpen = false
                },
            )
        }
    }
}

@Composable
private fun PreviewTopBar(
    title: String,
    descriptor: PreviewDescriptor?,
    degradeReason: DegradeReason?,
    onBack: () -> Unit,
    onSearch: () -> Unit,
    onToc: () -> Unit,
    onPrefs: () -> Unit,
    onShare: (() -> Unit)?,
    hasToc: Boolean,
    searchable: Boolean,
) {
    AbyssGlassSurface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResourceCompat(R.string.preview_close),
                )
            }
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = descriptorLabel(descriptor),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    if (degradeReason != null) {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResourceCompat(R.string.preview_degraded),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
            if (searchable) {
                IconButton(onClick = onSearch) {
                    Icon(Icons.Rounded.Search, contentDescription = stringResourceCompat(R.string.preview_search))
                }
            }
            if (onShare != null) {
                IconButton(onClick = onShare) {
                    Icon(Icons.Rounded.Share, contentDescription = stringResourceCompat(R.string.preview_share))
                }
            }
            if (hasToc) {
                IconButton(onClick = onToc) {
                    Icon(Icons.Rounded.Toc, contentDescription = stringResourceCompat(R.string.preview_toc))
                }
            }
            IconButton(onClick = onPrefs) {
                Icon(Icons.Rounded.Settings, contentDescription = stringResourceCompat(R.string.preview_prefs))
            }
        }
    }
}

@Composable
private fun PreviewBottomBar(
    state: PreviewUiState,
    hits: Int,
    onSearch: () -> Unit,
    onToc: () -> Unit,
    onPrefs: () -> Unit,
    hasToc: Boolean,
) {
    AbyssGlassSurface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AssistChip(
                onClick = onSearch,
                label = { Text(stringResourceCompat(R.string.preview_search) + if (hits > 0) " $hits" else "") },
            )
            if (hasToc) {
                AssistChip(onClick = onToc, label = { Text(stringResourceCompat(R.string.preview_toc)) })
            }
            AssistChip(onClick = onPrefs, label = { Text(stringResourceCompat(R.string.preview_prefs)) })
            Spacer(Modifier.weight(1f))
            if (state.fileSize > 0) {
                Text(
                    text = formatSizeCompat(state.fileSize),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun LoadingPane() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(
                modifier = Modifier.semantics { contentDescription = "loading" },
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = stringResourceCompat(R.string.preview_loading),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ErrorPane(
    reason: DegradeReason,
    onRetry: () -> Unit,
    onOpenExternal: () -> Unit,
) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = stringResourceCompat(reasonMessage(reason)),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TextButton(onClick = onRetry) { Text(stringResourceCompat(R.string.preview_retry)) }
                TextButton(onClick = onOpenExternal) { Text(stringResourceCompat(R.string.preview_open_external)) }
            }
        }
    }
}

@Composable
private fun SearchOverlay(
    query: String,
    hits: Int,
    onQuery: (String) -> Unit,
    onClose: () -> Unit,
) {
    AbyssGlassSurface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        shape = RoundedCornerShape(20.dp),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Rounded.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(8.dp))
            OutlinedTextField(
                value = query,
                onValueChange = onQuery,
                placeholder = { Text(stringResourceCompat(R.string.preview_search_hint)) },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = if (hits == 0) stringResourceCompat(R.string.preview_no_match) else "$hits",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp),
            )
            TextButton(onClick = onClose) { Text(stringResourceCompat(R.string.preview_close)) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PrefsSheet(
    prefs: ReaderPrefs,
    onUpdate: (ReaderPrefs) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
        ) {
            Text(stringResourceCompat(R.string.preview_prefs), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(12.dp))
            Text(stringResourceCompat(R.string.preview_theme), style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ThemeMode.entries.forEach { mode ->
                    FilterChip(
                        selected = prefs.theme == mode,
                        onClick = { onUpdate(prefs.copy(theme = mode)) },
                        label = { Text(themeLabel(mode)) },
                    )
                }
            }
            LabeledSlider(
                label = stringResourceCompat(R.string.preview_font_size),
                value = prefs.textScale,
                range = 0f..4f,
                onChange = { onUpdate(prefs.copy(textScale = it)) },
            )
            LabeledSlider(
                label = stringResourceCompat(R.string.preview_line_spacing),
                value = prefs.lineSpacing,
                range = 0f..2f,
                onChange = { onUpdate(prefs.copy(lineSpacing = it)) },
            )
            LabeledSlider(
                label = stringResourceCompat(R.string.preview_margin),
                value = prefs.margin,
                range = 0f..2f,
                onChange = { onUpdate(prefs.copy(margin = it)) },
            )
            SwitchRow(
                label = stringResourceCompat(R.string.preview_code_wrap),
                checked = prefs.codeWrap,
                onChange = { onUpdate(prefs.copy(codeWrap = it)) },
            )
            SwitchRow(
                label = stringResourceCompat(R.string.preview_line_numbers),
                checked = prefs.codeLineNumbers,
                onChange = { onUpdate(prefs.copy(codeLineNumbers = it)) },
            )
            SwitchRow(
                label = stringResourceCompat(R.string.preview_invert),
                checked = prefs.invert,
                onChange = { onUpdate(prefs.copy(invert = it, sepia = if (it) 0 else prefs.sepia)) },
            )
            LabeledSlider(
                label = stringResourceCompat(R.string.preview_sepia),
                value = prefs.sepia,
                range = 0f..100f,
                onChange = { onUpdate(prefs.copy(sepia = it, invert = false)) },
            )
            Text(stringResourceCompat(R.string.preview_page_mode), style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PageMode.entries.forEach { mode ->
                    FilterChip(
                        selected = prefs.pageMode == mode,
                        onClick = { onUpdate(prefs.copy(pageMode = mode)) },
                        label = { Text(pageModeLabel(mode)) },
                    )
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun LabeledSlider(label: String, value: Int, range: ClosedFloatingPointRange<Float>, onChange: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        Slider(
            value = value.toFloat(),
            onValueChange = { onChange(it.toInt()) },
            valueRange = range,
        )
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TocSheet(
    toc: List<com.abyss.tools.core.preview.contract.TocEntry>,
    onDismiss: () -> Unit,
    onSelect: (Int) -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
            Text(
                stringResourceCompat(R.string.preview_toc),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
            LazyColumn {
                items(toc) { entry ->
                    Text(
                        text = entry.title,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (entry.level <= 2) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(entry.anchor) }
                            .padding(start = (20 + (entry.level - 1) * 12).dp, top = 8.dp, bottom = 8.dp, end = 20.dp),
                    )
                }
            }
        }
    }
}

/** 大屏（≥840dp）常驻目录栏：与浮层目录共用同一份 TocEntry。 */
@Composable
private fun TocRail(
    toc: List<com.abyss.tools.core.preview.contract.TocEntry>,
    onSelect: (Int) -> Unit,
) {
    Column(
        Modifier
            .width(240.dp)
            .fillMaxHeight()
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(horizontal = 12.dp, vertical = 16.dp),
    ) {
        Text(
            text = stringResourceCompat(R.string.preview_toc),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(bottom = 8.dp),
        )
        LazyColumn {
            items(toc, key = { it.anchor }) { entry ->
                Text(
                    text = entry.title,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (entry.level <= 2) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelect(entry.anchor) }
                        .padding(start = ((entry.level - 1) * 12).dp, top = 8.dp, bottom = 8.dp),
                )
            }
        }
    }
}

private fun sharePlainText(context: android.content.Context, text: String) {
    runCatching {
        val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(android.content.Intent.EXTRA_TEXT, text.take(200_000))
        }
        context.startActivity(android.content.Intent.createChooser(intent, null))
    }
}

// ── 小工具 ─────────────────────────────────────────────────────────────

private fun PreviewDescriptor?.isSearchable(): Boolean = when (this) {
    is PreviewDescriptor.Text, is PreviewDescriptor.Code, is PreviewDescriptor.Markdown,
    is PreviewDescriptor.Structured, is PreviewDescriptor.Table, is PreviewDescriptor.Document,
    -> true
    else -> false
}

private fun tocOf(descriptor: PreviewDescriptor?): List<com.abyss.tools.core.preview.contract.TocEntry> =
    when (descriptor) {
        is PreviewDescriptor.Markdown -> descriptor.toc
        is PreviewDescriptor.Document -> descriptor.toc
        else -> emptyList()
    }

private fun descriptorLabel(descriptor: PreviewDescriptor?): String = when (descriptor) {
    null -> "…"
    is PreviewDescriptor.Text -> "TEXT"
    is PreviewDescriptor.Code -> "CODE"
    is PreviewDescriptor.Markdown -> "MARKDOWN"
    is PreviewDescriptor.Structured -> descriptor.format.name
    is PreviewDescriptor.Table -> "SHEET"
    is PreviewDescriptor.Pdf -> "PDF"
    is PreviewDescriptor.Image -> descriptor.format
    is PreviewDescriptor.Media -> "MEDIA"
    is PreviewDescriptor.Html -> "HTML"
    is PreviewDescriptor.Archive -> "ARCHIVE"
    is PreviewDescriptor.Apk -> "APK"
    is PreviewDescriptor.Font -> "FONT"
    is PreviewDescriptor.Binary -> "BINARY"
    is PreviewDescriptor.Document -> descriptor.kind.name
    is PreviewDescriptor.Vector -> "SVG"
}

internal fun reasonMessage(reason: DegradeReason): Int = when (reason) {
    DegradeReason.Unsupported -> R.string.preview_hint_unsupported
    DegradeReason.Encrypted -> R.string.preview_hint_encrypted
    DegradeReason.Corrupt -> R.string.preview_hint_corrupt
    DegradeReason.TooLarge -> R.string.preview_hint_too_large
    DegradeReason.Timeout -> R.string.preview_hint_timeout
    DegradeReason.NoPermission -> R.string.preview_hint_no_permission
    DegradeReason.IoError -> R.string.preview_hint_io
    DegradeReason.UnsafeArchive, DegradeReason.UnsafeXml -> R.string.preview_hint_unsafe
}

@Composable
private fun themeLabel(mode: ThemeMode): String = when (mode) {
    ThemeMode.System -> stringResourceCompat(R.string.preview_theme_system)
    ThemeMode.Light -> stringResourceCompat(R.string.preview_theme_light)
    ThemeMode.Dark -> stringResourceCompat(R.string.preview_theme_dark)
    ThemeMode.Sepia -> stringResourceCompat(R.string.preview_theme_sepia)
}

@Composable
private fun pageModeLabel(mode: PageMode): String = when (mode) {
    PageMode.Single -> stringResourceCompat(R.string.preview_page_single)
    PageMode.Continuous -> stringResourceCompat(R.string.preview_page_continuous)
    PageMode.Double -> stringResourceCompat(R.string.preview_page_double)
}

@Composable
private fun stringResourceCompat(id: Int): String = androidx.compose.ui.res.stringResource(id)

private fun formatSizeCompat(bytes: Long): String = when {
    bytes >= 1024L * 1024 -> "%.1f MB".format(bytes / 1048576.0)
    bytes >= 1024L -> "%.1f KB".format(bytes / 1024.0)
    else -> "$bytes B"
}
