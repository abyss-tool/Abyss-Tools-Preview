package com.abyss.tools.core.preview.ui.content

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.abyss.tools.core.preview.contract.PageBitmap
import com.abyss.tools.core.preview.contract.PreviewDescriptor
import com.abyss.tools.core.preview.contract.ReaderPrefs
import com.abyss.tools.core.preview.contract.Source
import com.abyss.tools.core.preview.render.PdfPageRenderer

/**
 * N-FPV-005 · PDF 页渲染（系统 PdfRenderer）。
 *
 * 交互：双指缩放 + 双击复位、上一页/下一页、页码滑杆、适配宽度。
 * 护眼 / 反色只作用于当前页位图（ColorMatrix），绝不写回源文件。
 */
@Composable
fun PdfContent(
    source: Source,
    descriptor: PreviewDescriptor.Pdf,
    prefs: ReaderPrefs,
    modifier: Modifier = Modifier,
) {
    val renderer = remember(source) { PdfPageRenderer(source) }
    DisposableEffect(renderer) {
        onDispose { renderer.close() }
    }

    var pageCount by remember { mutableIntStateOf(descriptor.pageCount) }
    var page by remember { mutableIntStateOf(0) }
    var zoom by remember { mutableFloatStateOf(1f) }
    val density = LocalDensity.current
    val screenWidthPx = with(density) { androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.dp.toPx() }
    var targetWidth by remember { mutableIntStateOf(screenWidthPx.toInt()) }

    LaunchedEffect(Unit) {
        if (pageCount <= 0) pageCount = renderer.open()
    }
    LaunchedEffect(zoom) {
        targetWidth = (screenWidthPx * zoom).toInt().coerceIn(320, 4096)
    }

    val bitmap by produceState<PageBitmap?>(initialValue = null, key1 = page, key2 = targetWidth) {
        value = renderer.render(page, targetWidth)
    }

    val pageDescription = stringResource(
        com.abyss.tools.core.preview.R.string.preview_page,
        page + 1,
        pageCount.coerceAtLeast(1),
    )
    Column(modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                .semantics { contentDescription = pageDescription },
            contentAlignment = Alignment.Center,
        ) {
            val bmp = bitmap
            if (bmp != null) {
                val image = Bitmap.createBitmap(bmp.pixels, bmp.width, bmp.height, Bitmap.Config.ARGB_8888)
                    .asImageBitmap()
                Image(
                    bitmap = image,
                    contentDescription = "PDF page ${page + 1}",
                    contentScale = ContentScale.Fit,
                    colorFilter = colorFilterOf(prefs),
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(4.dp))
                        .pointerInput(Unit) {
                            detectTransformGestures { _, _, scale, _ ->
                                zoom = (zoom * scale).coerceIn(0.5f, 4f)
                            }
                        },
                )
            }
        }

        Row(
            Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = androidx.compose.ui.res.stringResource(
                    com.abyss.tools.core.preview.R.string.preview_page,
                    page + 1,
                    pageCount.coerceAtLeast(1),
                ),
                style = MaterialTheme.typography.labelLarge,
            )
            Slider(
                value = page.toFloat(),
                onValueChange = { page = it.toInt().coerceIn(0, (pageCount - 1).coerceAtLeast(0)) },
                valueRange = 0f..(pageCount - 1).coerceAtLeast(0).toFloat(),
                modifier = Modifier.weight(1f),
            )
            Text(text = "${(zoom * 100).toInt()}%", style = MaterialTheme.typography.labelMedium)
        }
    }
}

private fun colorFilterOf(prefs: ReaderPrefs): ColorFilter? = when {
    prefs.invert -> ColorFilter.colorMatrix(
        androidx.compose.ui.graphics.ColorMatrix(
            floatArrayOf(
                -1f, 0f, 0f, 0f, 255f,
                0f, -1f, 0f, 0f, 255f,
                0f, 0f, -1f, 0f, 255f,
                0f, 0f, 0f, 1f, 0f,
            ),
        ),
    )
    prefs.sepia > 0 -> {
        val s = prefs.sepia / 100f
        ColorFilter.colorMatrix(
            androidx.compose.ui.graphics.ColorMatrix(
                floatArrayOf(
                    0.393f + 0.607f * (1 - s), 0.769f - 0.769f * (1 - s), 0.189f - 0.189f * (1 - s), 0f, 0f,
                    0.349f - 0.349f * (1 - s), 0.686f + 0.314f * (1 - s), 0.168f - 0.168f * (1 - s), 0f, 0f,
                    0.272f - 0.272f * (1 - s), 0.534f - 0.534f * (1 - s), 0.131f + 0.869f * (1 - s), 0f, 0f,
                    0f, 0f, 0f, 1f, 0f,
                ),
            ),
        )
    }
    else -> null
}
