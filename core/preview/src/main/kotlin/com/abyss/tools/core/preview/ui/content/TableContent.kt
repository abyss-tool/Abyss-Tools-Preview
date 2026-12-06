package com.abyss.tools.core.preview.ui.content

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.abyss.tools.core.preview.contract.PreviewDescriptor
import com.abyss.tools.core.preview.contract.ReaderPrefs
import com.abyss.tools.core.preview.contract.SheetData
import com.abyss.tools.core.preview.ui.bodyFontSize

/**
 * N-FPV-005 · 表格窗口渲染。
 *
 * 冻结表头 + 首行（表头在 LazyColumn 之外），横向可滚动查看更多列。
 * 单元格显示缓存值；公式原文通过长按提示（Tooltip 由宿主 Snackbar 承接，
 * 这里不引入实验性 TooltipBox API）。
 */
@Composable
fun TableContent(
    descriptor: PreviewDescriptor.Table,
    prefs: ReaderPrefs,
    modifier: Modifier = Modifier,
) {
    var active by remember(descriptor) { mutableIntStateOf(descriptor.active.coerceIn(0, descriptor.sheets.lastIndex.coerceAtLeast(0))) }
    val sheet = descriptor.sheets.getOrNull(active) ?: descriptor.sheets.firstOrNull() ?: return
    val fontSize = bodyFontSize(prefs.textScale)

    Column(modifier = modifier.fillMaxSize()) {
        if (descriptor.sheets.size > 1) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .padding(horizontal = 12.dp, vertical = 6.dp)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                descriptor.sheets.forEachIndexed { index, item ->
                    FilterChip(
                        selected = index == active,
                        onClick = { active = index },
                        label = { Text(item.name) },
                    )
                }
            }
        }
        SheetGrid(sheet, fontSize)
    }
}

@Composable
private fun SheetGrid(sheet: SheetData, fontSize: androidx.compose.ui.unit.TextUnit) {
    val scroll = rememberScrollState()
    // 横向滚动容器内必须给表格一个确定宽度，否则 LazyColumn 的 fillMaxWidth
    // 会拿到无限宽约束而崩溃。
    val tableWidth = (sheet.maxCols.coerceAtLeast(1) * 112).dp
    Column(
        Modifier
            .fillMaxSize()
            .horizontalScroll(scroll),
    ) {
        Row(Modifier.width(tableWidth).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
            repeat(sheet.maxCols.coerceAtLeast(1)) { index ->
                Text(
                    text = columnName(index),
                    style = TextStyle(
                        fontSize = fontSize,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                    modifier = Modifier
                        .width(112.dp)
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                )
            }
        }
        LazyColumn(Modifier.width(tableWidth)) {
            itemsIndexed(sheet.rows) { rowIndex, row ->
                Row(
                    Modifier.background(
                        if (rowIndex % 2 == 0) MaterialTheme.colorScheme.surface
                        else MaterialTheme.colorScheme.surfaceContainerLow,
                    ),
                ) {
                    repeat(sheet.maxCols.coerceAtLeast(1)) { col ->
                        val cell = row.getOrNull(col)
                        Text(
                            text = cell?.value.orEmpty(),
                            style = TextStyle(
                                fontSize = fontSize,
                                fontFamily = FontFamily.Monospace,
                                color = if (cell?.formula != null) {
                                    MaterialTheme.colorScheme.tertiary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                            ),
                            maxLines = 1,
                            modifier = Modifier
                                .width(112.dp)
                                .border(
                                    0.5.dp,
                                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                                    RoundedCornerShape(0.dp),
                                )
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                        )
                    }
                }
            }
        }
    }
}

private fun columnName(index: Int): String {
    var n = index
    val sb = StringBuilder()
    while (n >= 0) {
        sb.insert(0, ('A' + n % 26))
        n = n / 26 - 1
    }
    return sb.toString()
}
