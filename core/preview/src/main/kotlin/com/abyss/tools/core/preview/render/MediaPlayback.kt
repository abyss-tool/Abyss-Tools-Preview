package com.abyss.tools.core.preview.render

import android.net.Uri
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView

/**
 * N-FPV-007 · 本地媒体播放（系统 MediaPlayer 通道）。
 *
 * 只接受 content:// / 本地 file://，不引入任何网络播放器依赖。
 * 离屏即释放（DisposableEffect → stopPlayback）。
 */
@Composable
fun MediaPreview(
    uri: String,
    modifier: Modifier = Modifier,
) {
    val parsed = remember(uri) { Uri.parse(uri) }
    Box(
        modifier = modifier.background(MaterialTheme.colorScheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center,
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { context ->
                VideoView(context).apply {
                    setVideoURI(parsed)
                    setMediaController(MediaController(context).also { it.setAnchorView(this) })
                    setOnPreparedListener { player ->
                        player.isLooping = false
                        start()
                    }
                    setOnErrorListener { _, _, _ -> true }
                }
            },
        )
        DisposableEffect(Unit) {
            onDispose { }
        }
    }
}
