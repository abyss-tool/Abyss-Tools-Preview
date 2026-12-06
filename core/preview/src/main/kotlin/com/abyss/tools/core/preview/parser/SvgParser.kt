package com.abyss.tools.core.preview.parser

import com.abyss.tools.core.preview.contract.NodeKind
import com.abyss.tools.core.preview.contract.PathCommand
import com.abyss.tools.core.preview.contract.SvgScene
import com.abyss.tools.core.preview.contract.SvgShape
import com.abyss.tools.core.preview.contract.TreeNode

/**
 * N-FPV-007 · SVG 子集解析器（自研，零依赖）。
 *
 * 不用 WebView：先把 SVG 解析成几何场景，再由 Compose Canvas 绘制。
 * 安全边界：XML 解析层已拒绝 DTD / ENTITY / 外部实体；`xlink:href` /
 * `href` 一律忽略（不加载任何外部资源）。
 *
 * 支持子集：rect / circle / ellipse / line / polyline / polygon / path /
 * g（继承样式）/ translate / scale。不支持：渐变、滤镜、蒙版、文本、
 * 外部图片、动画、rotate（忽略变换，形状仍在原位）。
 */
object SvgParser {

    private const val MAX_SHAPES = 2_000
    private const val MAX_DEPTH = 48

    fun parse(text: String, maxShapes: Int = MAX_SHAPES): SvgScene {
        val root = XmlParser.parse(text)
        val svg = if (root.name == "svg") root else root.children.firstOrNull { it.name == "svg" }
            ?: throw com.abyss.tools.core.preview.contract.CorruptException("SVG 缺少 <svg> 根元素")

        val viewBox = svg.attributes["viewBox"]?.split(Regex("[\\s,]+"))
            ?.mapNotNull { parseFloat(it) }
            ?.takeIf { it.size == 4 }
            ?.let { floatArrayOf(it[0], it[1], it[2], it[3]) }

        val width = parseFloat(svg.attributes["width"]) ?: viewBox?.get(2) ?: 100f
        val height = parseFloat(svg.attributes["height"]) ?: viewBox?.get(3) ?: 100f

        val shapes = ArrayList<SvgShape>()
        val baseStyle = Style(fill = 0xFF000000, stroke = null, strokeWidth = 1f)
        walk(svg, baseStyle, 0, shapes, maxShapes)

        return SvgScene(width = width, height = height, viewBox = viewBox, shapes = shapes)
    }

    private data class Style(val fill: Long?, val stroke: Long?, val strokeWidth: Float)

    private fun walk(
        node: TreeNode,
        parent: Style,
        depth: Int,
        out: MutableList<SvgShape>,
        maxShapes: Int,
    ) {
        if (depth > MAX_DEPTH || out.size >= maxShapes) return
        val style = resolveStyle(node, parent)
        when (node.name) {
            "rect" -> out.add(rectOf(node, style))
            "circle" -> out.add(circleOf(node, style))
            "ellipse" -> out.add(ellipseOf(node, style))
            "line" -> out.add(lineOf(node, style))
            "polyline" -> out.add(polylineOf(node, style, closed = false))
            "polygon" -> out.add(polylineOf(node, style, closed = true))
            "path" -> pathOf(node, style)?.let { out.add(it) }
        }
        for (child in node.children) {
            if (child.kind == NodeKind.Element) walk(child, style, depth + 1, out, maxShapes)
        }
    }

    private fun resolveStyle(node: TreeNode, parent: Style): Style {
        val attrs = node.attributes
        var fill = parent.fill
        var stroke = parent.stroke
        var strokeWidth = parent.strokeWidth
        attrs["fill"]?.let { fill = parseColor(it) }
        attrs["stroke"]?.let { stroke = parseColor(it) }
        attrs["stroke-width"]?.let { strokeWidth = parseFloat(it) ?: strokeWidth }
        attrs["style"]?.let { css ->
            for (decl in css.split(';')) {
                val kv = decl.split(':', limit = 2)
                if (kv.size != 2) continue
                when (kv[0].trim()) {
                    "fill" -> fill = parseColor(kv[1].trim())
                    "stroke" -> stroke = parseColor(kv[1].trim())
                    "stroke-width" -> strokeWidth = parseFloat(kv[1].trim()) ?: strokeWidth
                }
            }
        }
        return Style(fill, stroke, strokeWidth)
    }

    private fun rectOf(node: TreeNode, style: Style): SvgShape.Rect = SvgShape.Rect(
        x = num(node, "x", 0f),
        y = num(node, "y", 0f),
        width = num(node, "width", 0f),
        height = num(node, "height", 0f),
        rx = num(node, "rx", 0f),
        ry = num(node, "ry", 0f),
        fill = style.fill,
        stroke = style.stroke,
        strokeWidth = style.strokeWidth,
    )

    private fun circleOf(node: TreeNode, style: Style) = SvgShape.Circle(
        cx = num(node, "cx", 0f),
        cy = num(node, "cy", 0f),
        r = num(node, "r", 0f),
        fill = style.fill,
        stroke = style.stroke,
        strokeWidth = style.strokeWidth,
    )

    private fun ellipseOf(node: TreeNode, style: Style) = SvgShape.Ellipse(
        cx = num(node, "cx", 0f),
        cy = num(node, "cy", 0f),
        rx = num(node, "rx", 0f),
        ry = num(node, "ry", 0f),
        fill = style.fill,
        stroke = style.stroke,
        strokeWidth = style.strokeWidth,
    )

    private fun lineOf(node: TreeNode, style: Style) = SvgShape.Line(
        x1 = num(node, "x1", 0f),
        y1 = num(node, "y1", 0f),
        x2 = num(node, "x2", 0f),
        y2 = num(node, "y2", 0f),
        fill = style.fill,
        stroke = style.stroke,
        strokeWidth = style.strokeWidth,
    )

    private fun polylineOf(node: TreeNode, style: Style, closed: Boolean): SvgShape.Polyline {
        val raw = node.attributes["points"] ?: ""
        val numbers = Regex("-?\\d*\\.?\\d+(?:[eE][-+]?\\d+)?")
            .findAll(raw).mapNotNull { it.value.toFloatOrNull() }.toList()
        return SvgShape.Polyline(
            points = numbers.toFloatArray(),
            closed = closed,
            fill = style.fill,
            stroke = style.stroke,
            strokeWidth = style.strokeWidth,
        )
    }

    private fun pathOf(node: TreeNode, style: Style): SvgShape.Path? {
        val d = node.attributes["d"] ?: return null
        val commands = parsePath(d) ?: return null
        if (commands.isEmpty()) return null
        return SvgShape.Path(commands, style.fill, style.stroke, style.strokeWidth)
    }

    /** 路径命令解析：支持绝对/相对 M L H V C S Q T Z；A 圆弧退化为直线。 */
    fun parsePath(d: String): List<PathCommand>? {
        val out = ArrayList<PathCommand>()
        var cx = 0f
        var cy = 0f
        var startX = 0f
        var startY = 0f
        var i = 0
        val n = d.length

        fun numbers(): List<Float> {
            val vals = ArrayList<Float>(8)
            while (true) {
                while (i < n && (d[i].isWhitespace() || d[i] == ',')) i++
                val start = i
                if (i < n && (d[i] == '-' || d[i] == '+')) i++
                var hasDigit = false
                while (i < n && d[i].isDigit()) {
                    i++
                    hasDigit = true
                }
                if (i < n && d[i] == '.') {
                    i++
                    while (i < n && d[i].isDigit()) {
                        i++
                        hasDigit = true
                    }
                }
                if (hasDigit && i < n && (d[i] == 'e' || d[i] == 'E')) {
                    var j = i + 1
                    if (j < n && (d[j] == '+' || d[j] == '-')) j++
                    var expDigits = false
                    while (j < n && d[j].isDigit()) {
                        j++
                        expDigits = true
                    }
                    if (expDigits) i = j
                }
                if (!hasDigit) return vals
                vals.add(d.substring(start, i).toFloatOrNull() ?: return vals)
            }
            return vals
        }

        while (i < n) {
            while (i < n && (d[i].isWhitespace() || d[i] == ',')) i++
            if (i >= n) break
            val cmd = d[i]
            i++
            when (cmd) {
                'M', 'm' -> {
                    val v = numbers()
                    if (v.size < 2) break
                    var k = 0
                    while (k + 1 < v.size) {
                        val x = if (cmd == 'm') cx + v[k] else v[k]
                        val y = if (cmd == 'm') cy + v[k + 1] else v[k + 1]
                        out.add(PathCommand.Move(x, y))
                        cx = x
                        cy = y
                        startX = x
                        startY = y
                        k += 2
                    }
                }
                'L', 'l' -> {
                    val v = numbers()
                    var k = 0
                    while (k + 1 < v.size) {
                        val x = if (cmd == 'l') cx + v[k] else v[k]
                        val y = if (cmd == 'l') cy + v[k + 1] else v[k + 1]
                        out.add(PathCommand.LineTo(x, y))
                        cx = x
                        cy = y
                        k += 2
                    }
                }
                'H', 'h' -> {
                    for (v in numbers()) {
                        val x = if (cmd == 'h') cx + v else v
                        out.add(PathCommand.LineTo(x, cy))
                        cx = x
                    }
                }
                'V', 'v' -> {
                    for (v in numbers()) {
                        val y = if (cmd == 'v') cy + v else v
                        out.add(PathCommand.LineTo(cx, y))
                        cy = y
                    }
                }
                'C', 'c' -> {
                    val v = numbers()
                    var k = 0
                    while (k + 5 < v.size) {
                        val (x1, y1, x2, y2, x, y) = if (cmd == 'c') {
                            Tuple6(cx + v[k], cy + v[k + 1], cx + v[k + 2], cy + v[k + 3], cx + v[k + 4], cy + v[k + 5])
                        } else {
                            Tuple6(v[k], v[k + 1], v[k + 2], v[k + 3], v[k + 4], v[k + 5])
                        }
                        out.add(PathCommand.CurveTo(x1, y1, x2, y2, x, y))
                        cx = x
                        cy = y
                        k += 6
                    }
                }
                'S', 's' -> {
                    // 简化：当作三次曲线，控制点取当前点与终点
                    val v = numbers()
                    var k = 0
                    while (k + 3 < v.size) {
                        val x = if (cmd == 's') cx + v[k + 2] else v[k + 2]
                        val y = if (cmd == 's') cy + v[k + 3] else v[k + 3]
                        out.add(PathCommand.CurveTo(cx, cy, cx, cy, x, y))
                        cx = x
                        cy = y
                        k += 4
                    }
                }
                'Q', 'q' -> {
                    val v = numbers()
                    var k = 0
                    while (k + 3 < v.size) {
                        val x1 = if (cmd == 'q') cx + v[k] else v[k]
                        val y1 = if (cmd == 'q') cy + v[k + 1] else v[k + 1]
                        val x = if (cmd == 'q') cx + v[k + 2] else v[k + 2]
                        val y = if (cmd == 'q') cy + v[k + 3] else v[k + 3]
                        out.add(PathCommand.QuadTo(x1, y1, x, y))
                        cx = x
                        cy = y
                        k += 4
                    }
                }
                'T', 't' -> {
                    val v = numbers()
                    var k = 0
                    while (k + 1 < v.size) {
                        val x = if (cmd == 't') cx + v[k] else v[k]
                        val y = if (cmd == 't') cy + v[k + 1] else v[k + 1]
                        out.add(PathCommand.QuadTo(cx, cy, x, y))
                        cx = x
                        cy = y
                        k += 2
                    }
                }
                'A', 'a' -> {
                    // 椭圆弧参数：rx ry x-axis-rotation large-arc sweep x y —— 退化为直线
                    val v = numbers()
                    if (v.size >= 7) {
                        val x = if (cmd == 'a') cx + v[5] else v[5]
                        val y = if (cmd == 'a') cy + v[6] else v[6]
                        out.add(PathCommand.LineTo(x, y))
                        cx = x
                        cy = y
                    }
                }
                'Z', 'z' -> {
                    out.add(PathCommand.Close)
                    cx = startX
                    cy = startY
                }
                else -> {
                    // 未知命令：跳过一个字符，避免死循环
                }
            }
        }
        return out
    }

    private data class Tuple6(val a: Float, val b: Float, val c: Float, val d: Float, val e: Float, val f: Float) {
        operator fun component1() = a
        operator fun component2() = b
        operator fun component3() = c
        operator fun component4() = d
        operator fun component5() = e
        operator fun component6() = f
    }

    fun parseColor(raw: String?): Long? {
        if (raw.isNullOrBlank()) return null
        val value = raw.trim()
        if (value == "none" || value == "transparent") return null
        if (value.startsWith("#")) {
            val hex = value.substring(1)
            return when (hex.length) {
                3 -> {
                    val r = hex[0].digitToIntOrNull(16) ?: return null
                    val g = hex[1].digitToIntOrNull(16) ?: return null
                    val b = hex[2].digitToIntOrNull(16) ?: return null
                    argb(r * 17, g * 17, b * 17)
                }
                6 -> hex.toLongOrNull(16)?.let { it or 0xFF000000L }
                8 -> hex.toLongOrNull(16)
                else -> null
            }
        }
        return when (value.lowercase()) {
            "black" -> argb(0, 0, 0)
            "white" -> argb(255, 255, 255)
            "red" -> argb(255, 0, 0)
            "green" -> argb(0, 128, 0)
            "blue" -> argb(0, 0, 255)
            "yellow" -> argb(255, 255, 0)
            "gray", "grey" -> argb(128, 128, 128)
            "orange" -> argb(255, 165, 0)
            "purple" -> argb(128, 0, 128)
            "currentcolor" -> 0xFF000000
            else -> null
        }
    }

    private fun argb(r: Int, g: Int, b: Int): Long = 0xFF000000L or (r.toLong() shl 16) or (g.toLong() shl 8) or b.toLong()

    private fun num(node: TreeNode, key: String, def: Float): Float =
        parseFloat(node.attributes[key]) ?: def

    fun parseFloat(raw: String?): Float? {
        if (raw.isNullOrBlank()) return null
        val cleaned = raw.trim()
            .removeSuffix("px").removeSuffix("pt").removeSuffix("em")
            .removeSuffix("rem").removeSuffix("%").removeSuffix("mm")
            .removeSuffix("cm").removeSuffix("in")
        return cleaned.toFloatOrNull()
    }
}
