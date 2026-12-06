package com.abyss.tools.core.preview.ui.content

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.abyss.tools.core.preview.contract.PreviewDescriptor
import com.abyss.tools.core.preview.contract.ReaderPrefs
import com.abyss.tools.core.preview.parser.HexDump
import com.abyss.tools.core.preview.ui.bodyFontSize

/**
 * N-FPV-008 · 未知二进制兜底页。
 *
 * 元信息 + 魔数 + SHA-256 + 前 4KB hex dump。hex 只渲染一页（256 行），
 * 绝不整文件读取；偏移列用 tertiary 强调。
 */
@Composable
fun BinaryContent(
    descriptor: PreviewDescriptor.Binary,
    prefs: ReaderPrefs,
    modifier: Modifier = Modifier,
) {
    val rows = HexDump.rows(descriptor.head)
    val fontSize = bodyFontSize(prefs.textScale)

    LazyColumn(modifier = modifier.fillMaxSize()) {
        item {
            Column(Modifier.padding(16.dp)) {
                MetaRow(stringResource(com.abyss.tools.core.preview.R.string.preview_file_size), "${descriptor.size}")
                MetaRow(
                    stringResource(com.abyss.tools.core.preview.R.string.preview_magic),
                    descriptor.magic?.name ?: "-",
                )
                MetaRow(
                    stringResource(com.abyss.tools.core.preview.R.string.preview_sha256),
                    descriptor.sha256.take(32) + "…",
                )
                Text(
                    text = stringResource(com.abyss.tools.core.preview.R.string.preview_binary_head),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 16.dp, bottom = 8.dp),
                )
            }
        }
        item {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text(
                    text = stringResource(com.abyss.tools.core.preview.R.string.preview_hex_offset),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(end = 16.dp).weight(0.24f),
                )
                Text(
                    text = "0 1 2 3 4 5 6 7  8 9 A B C D E F",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(0.5f),
                )
                Text(
                    text = stringResource(com.abyss.tools.core.preview.R.string.preview_hex_ascii),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(0.26f),
                )
            }
        }
        items(rows) { row ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 1.dp),
            ) {
                Text(
                    text = row.offset.toString(16).padStart(8, '0'),
                    style = TextStyle(
                        fontSize = (fontSize.value - 2).sp,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.tertiary,
                    ),
                    modifier = Modifier.padding(end = 12.dp).weight(0.24f),
                )
                Text(
                    text = row.hex,
                    style = TextStyle(
                        fontSize = (fontSize.value - 2).sp,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurface,
                    ),
                    modifier = Modifier.weight(0.5f),
                )
                Text(
                    text = row.ascii,
                    style = TextStyle(
                        fontSize = (fontSize.value - 2).sp,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                    modifier = Modifier.weight(0.26f),
                )
            }
        }
    }
}

@Composable
internal fun MetaRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.34f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(0.66f),
        )
    }
}
