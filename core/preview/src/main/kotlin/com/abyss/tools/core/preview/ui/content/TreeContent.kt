package com.abyss.tools.core.preview.ui.content

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.abyss.tools.core.preview.contract.NodeKind
import com.abyss.tools.core.preview.contract.PreviewDescriptor
import com.abyss.tools.core.preview.contract.ReaderPrefs
import com.abyss.tools.core.preview.contract.TreeNode
import com.abyss.tools.core.preview.ui.bodyFontSize
import com.abyss.tools.core.preview.ui.bodyLineHeight

/**
 * N-FPV-004 · JSON / XML / YAML 懒树。
 *
 * 只展开可见层：[flatten] 按展开集合把树压平成行，LazyColumn 只物化屏幕内的行。
 * 深层级由解析器的 64 层硬闸兜底，这里不再二次限制。
 */
@Composable
fun TreeContent(
    descriptor: PreviewDescriptor.Structured,
    prefs: ReaderPrefs,
    modifier: Modifier = Modifier,
) {
    var expanded by remember(descriptor) { mutableStateOf(setOf("0")) }
    val rows = remember(descriptor, expanded) { flatten(descriptor.root, expanded) }
    val fontSize = bodyFontSize(prefs.textScale)
    val lineHeight = bodyLineHeight(prefs.lineSpacing)

    LazyColumn(modifier = modifier.fillMaxSize()) {
        items(rows) { row ->
            val node = row.node
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = node.childCount > 0) {
                        expanded = if (row.path in expanded) expanded - row.path else expanded + row.path
                    }
                    .padding(start = (12 + row.depth * 14).dp, top = 3.dp, bottom = 3.dp, end = 12.dp),
            ) {
                if (node.childCount > 0) {
                    Text(
                        text = if (row.path in expanded) "▾ " else "▸ ",
                        style = TextStyle(fontSize = fontSize, lineHeight = lineHeight),
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Text(
                    text = labelOf(node),
                    style = TextStyle(
                        fontSize = fontSize,
                        lineHeight = lineHeight,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                )
                val value = valueOf(node)
                if (value != null) {
                    Text(
                        text = ": ",
                        style = TextStyle(fontSize = fontSize, lineHeight = lineHeight),
                    )
                    Text(
                        text = value,
                        style = TextStyle(
                            fontSize = fontSize,
                            lineHeight = lineHeight,
                            fontFamily = FontFamily.Monospace,
                            color = if (node.kind == NodeKind.String) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
                        ),
                    )
                }
                if (node.childCount > 0 && row.path !in expanded) {
                    Text(
                        text = " … ${node.childCount}",
                        style = TextStyle(
                            fontSize = fontSize,
                            lineHeight = lineHeight,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                    )
                }
            }
        }
    }
}

private data class TreeRow(val node: TreeNode, val depth: Int, val path: String)

private fun flatten(root: TreeNode, expanded: Set<String>): List<TreeRow> {
    val out = ArrayList<TreeRow>(256)
    fun walk(node: TreeNode, depth: Int, path: String) {
        out.add(TreeRow(node, depth, path))
        if (path !in expanded && path != "0") return
        if (path == "0" && "0" !in expanded) return
        node.children.forEachIndexed { index, child -> walk(child, depth + 1, "$path/$index") }
    }
    walk(root, 0, "0")
    return out
}

private fun labelOf(node: TreeNode): String = when (node.kind) {
    NodeKind.Object -> node.name ?: "{…}"
    NodeKind.Array -> node.name ?: "[…]"
    NodeKind.Element -> node.name ?: "element"
    else -> node.name ?: ""
}

private fun valueOf(node: TreeNode): String? = when (node.kind) {
    NodeKind.Object, NodeKind.Array, NodeKind.Element -> null
    NodeKind.Null -> "null"
    else -> node.value
}
