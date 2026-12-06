package com.abyss.tools.core.preview.ui.content

import android.graphics.Typeface
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.abyss.tools.core.preview.contract.PreviewDescriptor
import com.abyss.tools.core.preview.contract.ReaderPrefs
import com.abyss.tools.core.preview.contract.Source
import com.abyss.tools.core.preview.render.HtmlSandbox
import com.abyss.tools.core.preview.render.MediaPreview
import com.abyss.tools.core.preview.render.SvgPreview
import com.abyss.tools.core.preview.ui.bodyFontSize

/** 压缩包目录：条目可点击，宿主负责解包并嵌套预览。 */
@Composable
fun ArchiveContent(
    descriptor: PreviewDescriptor.Archive,
    prefs: ReaderPrefs,
    modifier: Modifier = Modifier,
    onOpenEntry: (String) -> Unit = {},
) {
    if (descriptor.entries.isEmpty()) {
        EmptyMessage(com.abyss.tools.core.preview.R.string.preview_archive_empty, modifier)
        return
    }
    LazyColumn(modifier.fillMaxSize()) {
        items(descriptor.entries) { entry ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(enabled = !entry.directory) { onOpenEntry(entry.name) }
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            ) {
                Text(
                    text = if (entry.directory) "[DIR]" else "[FILE]",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(end = 10.dp),
                )
                Text(
                    text = entry.name,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = formatSize(entry.size),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** APK 元信息。 */
@Composable
fun ApkContent(
    descriptor: PreviewDescriptor.Apk,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
    ) {
        MetaRow(stringResource(com.abyss.tools.core.preview.R.string.preview_apk_package), descriptor.meta.packageName)
        MetaRow(
            stringResource(com.abyss.tools.core.preview.R.string.preview_apk_version),
            descriptor.meta.versionName ?: "-",
        )
        MetaRow(
            stringResource(com.abyss.tools.core.preview.R.string.preview_apk_sdk),
            "min ${descriptor.meta.minSdk ?: "-"} / target ${descriptor.meta.targetSdk ?: "-"}",
        )
        Text(
            text = stringResource(com.abyss.tools.core.preview.R.string.preview_apk_perms),
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
        )
        descriptor.meta.permissions.forEach {
            Text(
                text = "• $it",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            text = stringResource(com.abyss.tools.core.preview.R.string.preview_apk_certs),
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
        )
        descriptor.meta.certs.forEach { cert ->
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .padding(12.dp),
            ) {
                Text(cert.subject, style = MaterialTheme.typography.bodySmall)
                Text(
                    "SHA-256 ${cert.sha256.take(32)}…",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** 字体试排：从私有副本创建 Typeface，绝不安装到系统。 */
@Composable
fun FontContent(
    source: Source,
    descriptor: PreviewDescriptor.Font,
    prefs: ReaderPrefs,
    modifier: Modifier = Modifier,
) {
    val typeface by produceState<Typeface?>(initialValue = null, source) {
        value = runCatching {
            source.localFile()?.let { Typeface.createFromFile(it) }
        }.getOrNull()
    }
    val defaultSample = stringResource(com.abyss.tools.core.preview.R.string.preview_font_sample_default)
    var sample by remember { mutableStateOf(defaultSample) }

    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
    ) {
        MetaRow(stringResource(com.abyss.tools.core.preview.R.string.preview_font_family), descriptor.family ?: "-")
        MetaRow(stringResource(com.abyss.tools.core.preview.R.string.preview_font_style), descriptor.style ?: "-")
        MetaRow(
            stringResource(com.abyss.tools.core.preview.R.string.preview_font_glyphs),
            descriptor.glyphCount?.toString() ?: "-",
        )
        OutlinedTextField(
            value = sample,
            onValueChange = { sample = it },
            label = { Text(stringResource(com.abyss.tools.core.preview.R.string.preview_font_sample)) },
            placeholder = { Text(stringResource(com.abyss.tools.core.preview.R.string.preview_font_sample_hint)) },
            modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
        )
        Text(
            text = sample,
            style = TextStyle(
                fontSize = bodyFontSize(prefs.textScale),
                fontFamily = typeface?.let { FontFamily(it) } ?: FontFamily.Default,
                lineHeight = 36.sp,
            ),
            modifier = Modifier.padding(top = 16.dp),
        )
    }
}

@Composable
fun HtmlContent(html: String, modifier: Modifier = Modifier) {
    HtmlSandbox(html = html, modifier = modifier)
}

@Composable
fun SvgContent(scene: com.abyss.tools.core.preview.contract.SvgScene, modifier: Modifier = Modifier) {
    SvgPreview(scene = scene, modifier = modifier)
}

@Composable
fun MediaContent(uri: String, modifier: Modifier = Modifier) {
    MediaPreview(uri = uri, modifier = modifier)
}

@Composable
private fun EmptyMessage(textRes: Int, modifier: Modifier = Modifier) {
    Column(
        modifier
            .fillMaxSize()
            .padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
    ) {
        Text(
            text = stringResource(textRes),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

internal fun formatSize(bytes: Long): String = when {
    bytes >= 1024L * 1024 * 1024 -> "%.1f GB".format(bytes / 1073741824.0)
    bytes >= 1024L * 1024 -> "%.1f MB".format(bytes / 1048576.0)
    bytes >= 1024L -> "%.1f KB".format(bytes / 1024.0)
    else -> "$bytes B"
}
