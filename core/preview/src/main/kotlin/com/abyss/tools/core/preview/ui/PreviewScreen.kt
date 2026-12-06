package com.abyss.tools.core.preview.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.abyss.tools.core.designsystem.glass.AbyssGlassSurface
import com.abyss.tools.core.preview.R
import com.abyss.tools.core.preview.contract.PreviewRequest

/**
 * N-FPV-001 · 文件预览入口页（工具 tab 内的一等入口）。
 *
 * 三种进入方式：SAF 选择器 / 内置示例 / 最近预览。
 * 选中即进入全屏 [PreviewHost]，返回键先退预览再退本页。
 */
@Composable
fun PreviewScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var current by remember { mutableStateOf<PreviewRequest?>(null) }
    var recent by remember { mutableStateOf<List<PreviewRequest>>(emptyList()) }

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
            val request = PreviewRequest(
                uri = uri.toString(),
                displayName = uri.lastPathSegment?.substringAfterLast('/'),
            )
            recent = listOf(request) + recent.filter { it.uri != request.uri }
            current = request
        }
    }

    current?.let { request ->
        PreviewHost(
            request = request,
            onClose = { current = null },
            onOpenExternal = { openExternal(context, it) },
        )
        return
    }

    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = androidx.compose.ui.res.stringResource(R.string.preview_close),
                )
            }
            Text(
                text = androidx.compose.ui.res.stringResource(R.string.preview_title),
                style = MaterialTheme.typography.headlineSmall,
            )
        }
        Spacer(Modifier.height(8.dp))
        Button(onClick = { picker.launch(arrayOf("*/*")) }) {
            Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.size(8.dp))
            Text(androidx.compose.ui.res.stringResource(R.string.preview_pick_file))
        }

        Spacer(Modifier.height(20.dp))
        Text(
            text = androidx.compose.ui.res.stringResource(R.string.preview_samples),
            style = MaterialTheme.typography.titleSmall,
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SampleChip(R.string.preview_sample_markdown) {
                current = sample(context, "demo.md", R.raw.sample_markdown, "text/markdown")
            }
            SampleChip(R.string.preview_sample_json) {
                current = sample(context, "demo.json", R.raw.sample_json, "application/json")
            }
            SampleChip(R.string.preview_sample_csv) {
                current = sample(context, "demo.csv", R.raw.sample_csv, "text/csv")
            }
        }
        Spacer(Modifier.height(8.dp))
        SampleChip(R.string.preview_sample_code) {
            current = sample(context, "Demo.kt", R.raw.sample_kotlin, "text/x-kotlin")
        }

        if (recent.isNotEmpty()) {
            Spacer(Modifier.height(20.dp))
            Text(
                text = androidx.compose.ui.res.stringResource(R.string.preview_recent),
                style = MaterialTheme.typography.titleSmall,
            )
            Spacer(Modifier.height(8.dp))
            recent.take(5).forEach { item ->
                AbyssGlassSurface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .clickable { current = item },
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Text(
                        text = item.displayName ?: item.uri,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(16.dp),
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun SampleChip(labelRes: Int, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Text(
            text = androidx.compose.ui.res.stringResource(labelRes),
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
        )
    }
}

private fun sample(
    context: android.content.Context,
    name: String,
    rawRes: Int,
    mime: String,
): PreviewRequest {
    val dir = java.io.File(context.cacheDir, "preview/samples").apply { mkdirs() }
    val file = java.io.File(dir, name)
    context.resources.openRawResource(rawRes).use { input ->
        file.outputStream().use { output -> input.copyTo(output) }
    }
    return PreviewRequest(
        uri = Uri.fromFile(file).toString(),
        displayName = name,
        mimeType = mime,
    )
}

private fun openExternal(context: android.content.Context, uri: String) {
    runCatching {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.parse(uri), "*/*")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, null))
    }
}
