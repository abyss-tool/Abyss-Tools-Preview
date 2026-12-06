package com.abyss.tools.core.preview.ui.content

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.abyss.tools.core.preview.contract.DocBlock
import com.abyss.tools.core.preview.contract.PreviewDescriptor
import com.abyss.tools.core.preview.contract.RichSpan
import com.abyss.tools.core.preview.ui.bodyFontSize
import com.abyss.tools.core.preview.ui.bodyLineHeight

/** Markdown 渲染。 */
@Composable
fun MarkdownContent(
    descriptor: PreviewDescriptor.Markdown,
    prefs: com.abyss.tools.core.preview.contract.ReaderPrefs,
    modifier: Modifier = Modifier,
    scrollTo: Int = -1,
) {
    val listState = rememberLazyListState()
    LaunchedEffect(scrollTo) {
        if (scrollTo >= 0 && scrollTo < descriptor.blocks.size) {
            listState.animateScrollToItem(scrollTo)
        }
    }
    LazyColumn(state = listState, modifier = modifier.fillMaxSize()) {
        itemsIndexed(descriptor.blocks) { _, block -> BlockView(block, prefs) }
    }
}

/** docx / pptx 渲染：复用同一套块渲染器。 */
@Composable
fun DocumentContent(
    descriptor: PreviewDescriptor.Document,
    prefs: com.abyss.tools.core.preview.contract.ReaderPrefs,
    modifier: Modifier = Modifier,
) {
    if (descriptor.blocks.isEmpty()) {
        Box(modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.Center) {
            Text(
                text = androidx.compose.ui.res.stringResource(com.abyss.tools.core.preview.R.string.preview_doc_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }
    LazyColumn(modifier = modifier.fillMaxSize()) {
        itemsIndexed(descriptor.blocks) { _, block -> BlockView(block, prefs) }
    }
}

@Composable
private fun BlockView(block: DocBlock, prefs: com.abyss.tools.core.preview.contract.ReaderPrefs) {
    val fontSize = bodyFontSize(prefs.textScale)
    val lineHeight = bodyLineHeight(prefs.lineSpacing)
    when (block) {
        is DocBlock.Heading -> {
            val style = when (block.level) {
                1 -> MaterialTheme.typography.headlineSmall
                2 -> MaterialTheme.typography.titleLarge
                3 -> MaterialTheme.typography.titleMedium
                else -> MaterialTheme.typography.titleSmall
            }
            Text(
                text = richText(block.inlines, codeBackground = MaterialTheme.colorScheme.surfaceContainerHigh),
                style = style.copy(color = MaterialTheme.colorScheme.onSurface),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        is DocBlock.Paragraph -> {
            if (block.inlines.isNotEmpty()) {
                Text(
                    text = richText(block.inlines, codeBackground = MaterialTheme.colorScheme.surfaceContainerHigh),
                    style = TextStyle(
                        fontSize = fontSize,
                        lineHeight = lineHeight,
                        color = MaterialTheme.colorScheme.onSurface,
                    ),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                )
            }
        }
        is DocBlock.Code -> {
            CodeBlock(block, fontSize, lineHeight)
        }
        is DocBlock.ListBlock -> {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                block.items.forEachIndexed { index, item ->
                    Row(Modifier.padding(vertical = 2.dp)) {
                        Text(
                            text = when {
                                item.checked == true -> "☑"
                                item.checked == false -> "☐"
                                block.ordered -> "${index + 1}."
                                else -> "•"
                            },
                            style = TextStyle(fontSize = fontSize, lineHeight = lineHeight),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(end = 8.dp),
                        )
                        Text(
                            text = richText(item.inlines, MaterialTheme.colorScheme.surfaceContainerHigh),
                            style = TextStyle(fontSize = fontSize, lineHeight = lineHeight),
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
        is DocBlock.Quote -> {
            Row(
                Modifier
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .fillMaxWidth(),
            ) {
                Box(
                    Modifier
                        .padding(end = 10.dp)
                        .fillMaxWidth(0.02f)
                        .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(2.dp)),
                )
                Text(
                    text = richText(block.inlines, MaterialTheme.colorScheme.surfaceContainerHigh),
                    style = TextStyle(
                        fontSize = fontSize,
                        lineHeight = lineHeight,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                    modifier = Modifier.weight(1f),
                )
            }
        }
        is DocBlock.Table -> {
            DocTable(block, fontSize)
        }
        DocBlock.Divider -> HorizontalDivider(Modifier.padding(vertical = 10.dp, horizontal = 16.dp))
        is DocBlock.Image -> {
            Row(
                Modifier
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .fillMaxWidth()
                    .border(
                        1.dp,
                        MaterialTheme.colorScheme.outlineVariant,
                        RoundedCornerShape(12.dp),
                    )
                    .padding(12.dp),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            ) {
                Text(
                    text = "[IMG] ${block.alt}",
                    style = TextStyle(fontSize = fontSize, lineHeight = lineHeight),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        is DocBlock.Slide -> {
            Column(
                Modifier
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .padding(16.dp),
            ) {
                Text(
                    text = "${block.index}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = richText(block.inlines, MaterialTheme.colorScheme.surfaceContainerHighest),
                    style = TextStyle(fontSize = fontSize, lineHeight = lineHeight),
                )
            }
        }
    }
}

@Composable
private fun CodeBlock(block: DocBlock.Code, fontSize: androidx.compose.ui.unit.TextUnit, lineHeight: androidx.compose.ui.unit.TextUnit) {
    Column(
        Modifier
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(12.dp),
    ) {
        if (!block.language.isNullOrBlank()) {
            Text(
                text = block.language,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(bottom = 4.dp),
            )
        }
        Text(
            text = block.code,
            style = TextStyle(
                fontSize = fontSize,
                lineHeight = lineHeight,
                fontFamily = FontFamily.Monospace,
            ),
        )
    }
}

@Composable
private fun DocTable(block: DocBlock.Table, fontSize: androidx.compose.ui.unit.TextUnit) {
    val scroll = rememberScrollState()
    Column(
        Modifier
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
            .horizontalScroll(scroll),
    ) {
        if (block.header.isNotEmpty()) {
            Row(Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
                block.header.forEach {
                    Text(
                        text = it,
                        style = TextStyle(
                            fontSize = fontSize,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        ),
                        modifier = Modifier
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                            .widthIn(min = 72.dp),
                    )
                }
            }
        }
        block.rows.forEach { row ->
            Row {
                row.forEach {
                    Text(
                        text = it,
                        style = TextStyle(fontSize = fontSize),
                        modifier = Modifier
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                            .widthIn(min = 72.dp),
                    )
                }
            }
        }
    }
}

private fun richText(spans: List<RichSpan>, codeBackground: androidx.compose.ui.graphics.Color): AnnotatedString =
    buildAnnotatedString {
        for (span in spans) {
            val style = SpanStyle(
                fontWeight = if (span.bold) FontWeight.Bold else null,
                fontStyle = if (span.italic) FontStyle.Italic else null,
                fontFamily = if (span.code) FontFamily.Monospace else null,
                background = if (span.code) codeBackground else androidx.compose.ui.graphics.Color.Unspecified,
                textDecoration = if (span.strike) TextDecoration.LineThrough else null,
            )
            pushStyle(style)
            append(span.text)
            pop()
        }
    }
