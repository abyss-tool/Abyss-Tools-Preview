package com.abyss.tools.core.preview.render

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import com.abyss.tools.core.preview.contract.PathCommand
import com.abyss.tools.core.preview.contract.SvgScene
import com.abyss.tools.core.preview.contract.SvgShape

/**
 * N-FPV-007 · SVG Canvas 绘制。
 *
 * 不用 WebView：几何场景直接映射到 Compose Canvas，离线且无脚本面。
 * 画布按 viewBox 等比缩放并居中，未指定 viewBox 时用 width/height。
 */
@Composable
fun SvgPreview(
    scene: SvgScene,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val vb = scene.viewBox
        val vw = (vb?.get(2) ?: scene.width).takeIf { it > 0f } ?: 100f
        val vh = (vb?.get(3) ?: scene.height).takeIf { it > 0f } ?: 100f
        val scale = minOf(size.width / vw, size.height / vh).coerceAtLeast(0.001f)
        val offsetX = (size.width - vw * scale) / 2f
        val offsetY = (size.height - vh * scale) / 2f
        withTransform({
            translate(offsetX, offsetY)
            scale(scale, scale, pivot = Offset.Zero)
        }) {
            for (shape in scene.shapes) drawShape(shape)
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawShape(shape: SvgShape) {
    val fill = shape.fill?.let { Color(it) }
    val stroke = shape.stroke?.let { Color(it) }
    val strokeWidth = shape.strokeWidth.coerceAtLeast(0.1f)
    val strokeStyle = Stroke(width = strokeWidth)

    fun fillOrStroke(drawFill: () -> Unit, drawStroke: () -> Unit) {
        if (fill != null) drawFill()
        if (stroke != null) drawStroke()
    }

    when (shape) {
        is SvgShape.Rect -> fillOrStroke(
            { drawRect(fill!!, topLeft = Offset(shape.x, shape.y), size = Size(shape.width, shape.height)) },
            {
                drawRect(
                    stroke!!,
                    topLeft = Offset(shape.x, shape.y),
                    size = Size(shape.width, shape.height),
                    style = strokeStyle,
                )
            },
        )
        is SvgShape.Circle -> fillOrStroke(
            { drawCircle(fill!!, radius = shape.r, center = Offset(shape.cx, shape.cy)) },
            { drawCircle(stroke!!, radius = shape.r, center = Offset(shape.cx, shape.cy), style = strokeStyle) },
        )
        is SvgShape.Ellipse -> fillOrStroke(
            {
                drawOval(
                    fill!!,
                    topLeft = Offset(shape.cx - shape.rx, shape.cy - shape.ry),
                    size = Size(shape.rx * 2, shape.ry * 2),
                )
            },
            {
                drawOval(
                    stroke!!,
                    topLeft = Offset(shape.cx - shape.rx, shape.cy - shape.ry),
                    size = Size(shape.rx * 2, shape.ry * 2),
                    style = strokeStyle,
                )
            },
        )
        is SvgShape.Line -> {
            if (stroke != null) {
                drawLine(
                    stroke,
                    start = Offset(shape.x1, shape.y1),
                    end = Offset(shape.x2, shape.y2),
                    strokeWidth = strokeWidth,
                )
            }
        }
        is SvgShape.Polyline -> {
            if (shape.points.size < 4) return
            val path = Path()
            path.moveTo(shape.points[0], shape.points[1])
            var i = 2
            while (i + 1 < shape.points.size) {
                path.lineTo(shape.points[i], shape.points[i + 1])
                i += 2
            }
            if (shape.closed) path.close()
            if (fill != null && shape.closed) drawPath(path, fill)
            if (stroke != null) drawPath(path, stroke, style = strokeStyle)
        }
        is SvgShape.Path -> {
            val path = toPath(shape.commands) ?: return
            if (fill != null) drawPath(path, fill)
            if (stroke != null) drawPath(path, stroke, style = strokeStyle)
        }
    }
}

private fun toPath(commands: List<PathCommand>): Path? {
    if (commands.isEmpty()) return null
    val path = Path()
    for (command in commands) {
        when (command) {
            is PathCommand.Move -> path.moveTo(command.x, command.y)
            is PathCommand.LineTo -> path.lineTo(command.x, command.y)
            is PathCommand.CurveTo -> path.cubicTo(
                command.x1,
                command.y1,
                command.x2,
                command.y2,
                command.x,
                command.y,
            )
            is PathCommand.QuadTo -> path.quadraticBezierTo(
                command.x1,
                command.y1,
                command.x,
                command.y,
            )
            PathCommand.Close -> path.close()
        }
    }
    return path
}
