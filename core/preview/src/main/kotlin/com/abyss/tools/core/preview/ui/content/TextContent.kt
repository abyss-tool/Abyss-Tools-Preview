package com.abyss.tools.core.preview.ui.content

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.abyss.tools.core.preview.contract.PreviewDescriptor
import com.abyss.tools.core.preview.contract.ReaderPrefs
import com.abyss.tools.core.preview.parser.CodeLexer
import com.abyss.tools.core.preview.parser.TokenType
import com.abyss.tools.core.preview.ui.bodyFontSize
import com.abyss.tools.core.preview.ui.bodyLineHeight
import com.abyss.tools.core.preview.ui.rememberCodeColors

/** 纯文本 / 日志渲染：行号可选、超长行截断或换行、查找高亮。 */
@Composable
fun TextContent(
    descriptor: PreviewDescriptor.Text,
    prefs: ReaderPrefs,
    query: String,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    val colors = rememberCodeColors()
    val fontSize = bodyFontSize(prefs.textScale)
    val lineHeight = bodyLineHeight(prefs.lineSpacing)
    val needle = query.trim()

    LaunchedEffect(needle) {
        if (needle.isEmpty()) return@LaunchedEffect
        val index = descriptor.lines.indexOfFirst { it.contains(needle, ignoreCase = true) }
        if (index >= 0) listState.animateScrollToItem(index.coerceAtMost(descriptor.lines.size - 1))
    }

    LazyColumn(state = listState, modifier = modifier.fillMaxSize()) {
        itemsIndexed(descriptor.lines) { index, line ->
            val hit = needle.isNotEmpty() && line.contains(needle, ignoreCase = true)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(if (hit) MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.35f) else MaterialTheme.colorScheme.surface)
                    .padding(horizontal = 16.dp, vertical = 2.dp)
                    // TalkBack：一行代码合并为单条语义，避免逐 token 朗读
                    .semantics(mergeDescendants = true) { },
            ) {
                if (prefs.codeLineNumbers) {
                    Text(
                        text = (index + 1).toString(),
                        style = TextStyle(
                            fontSize = fontSize,
                            lineHeight = lineHeight,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                        ),
                        modifier = Modifier.padding(end = 12.dp),
                    )
                }
                Text(
                    text = line.ifEmpty { " " },
                    style = TextStyle(
                        fontSize = fontSize,
                        lineHeight = lineHeight,
                        fontFamily = FontFamily.Monospace,
                        color = colors.plain,
                    ),
                    maxLines = if (prefs.codeWrap) Int.MAX_VALUE else 1,
                        overflow = if (prefs.codeWrap) TextOverflow.Clip else TextOverflow.Ellipsis,
                    softWrap = prefs.codeWrap,
                )
            }
        }
    }
}

/** 代码渲染：逐行分词（懒计算），关键字/类型/字符串/数字/注释/函数六类着色。 */
@Composable
fun CodeContent(
    descriptor: PreviewDescriptor.Code,
    prefs: ReaderPrefs,
    query: String,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    val colors = rememberCodeColors()
    val fontSize = bodyFontSize(prefs.textScale)
    val lineHeight = bodyLineHeight(prefs.lineSpacing)
    val needle = query.trim()

    LaunchedEffect(needle) {
        if (needle.isEmpty()) return@LaunchedEffect
        val index = descriptor.lines.indexOfFirst { it.contains(needle, ignoreCase = true) }
        if (index >= 0) listState.animateScrollToItem(index.coerceAtMost(descriptor.lines.size - 1))
    }

    LazyColumn(state = listState, modifier = modifier.fillMaxSize()) {
        itemsIndexed(descriptor.lines) { index, line ->
            val tokens = remember(line) { CodeLexer.lex(line, descriptor.language).firstOrNull().orEmpty() }
            val annotated = remember(tokens) { buildCode(tokens, colors) }
            val hit = needle.isNotEmpty() && line.contains(needle, ignoreCase = true)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(if (hit) MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.35f) else colors.background)
                    .padding(horizontal = 12.dp, vertical = 1.dp)
                    .semantics(mergeDescendants = true) { },
            ) {
                if (prefs.codeLineNumbers) {
                    Text(
                        text = (index + 1).toString(),
                        style = TextStyle(
                            fontSize = fontSize,
                            lineHeight = lineHeight,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                        ),
                        modifier = Modifier.padding(end = 10.dp),
                    )
                }
                if (prefs.codeWrap) {
                    Text(
                        text = annotated,
                        style = TextStyle(
                            fontSize = fontSize,
                            lineHeight = lineHeight,
                            fontFamily = FontFamily.Monospace,
                        ),
                    )
                } else {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                        Text(
                            text = annotated,
                            style = TextStyle(
                                fontSize = fontSize,
                                lineHeight = lineHeight,
                                fontFamily = FontFamily.Monospace,
                            ),
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
        }
    }
}

private fun buildCode(
    tokens: List<com.abyss.tools.core.preview.parser.Token>,
    colors: com.abyss.tools.core.preview.ui.CodeColors,
): AnnotatedString = buildAnnotatedString {
    for (token in tokens) {
        val style = when (token.type) {
            TokenType.Keyword -> SpanStyle(color = colors.keyword, fontWeight = FontWeight.SemiBold)
            TokenType.Type -> SpanStyle(color = colors.type)
            TokenType.String -> SpanStyle(color = colors.string)
            TokenType.Number -> SpanStyle(color = colors.number)
            TokenType.Comment -> SpanStyle(color = colors.comment)
            TokenType.Function -> SpanStyle(color = colors.function)
            TokenType.Identifier, TokenType.Plain -> SpanStyle(color = colors.plain)
        }
        pushStyle(style)
        append(token.text)
        pop()
    }
    if (length == 0) append(" ")
}
