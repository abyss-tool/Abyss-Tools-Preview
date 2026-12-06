package com.abyss.tools.core.preview.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.abyss.tools.core.preview.contract.DegradeReason
import com.abyss.tools.core.preview.contract.PreviewDescriptor
import com.abyss.tools.core.preview.contract.PreviewRequest
import com.abyss.tools.core.preview.contract.PreviewResult
import com.abyss.tools.core.preview.contract.PreviewUiState
import com.abyss.tools.core.preview.contract.ReaderPrefs
import com.abyss.tools.core.preview.contract.Source
import com.abyss.tools.core.preview.contract.Stage
import com.abyss.tools.core.preview.parser.PreviewParser
import com.abyss.tools.core.preview.parser.Sha256
import com.abyss.tools.core.preview.render.AndroidSources
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * N-FPV-001 · 预览控制器。
 *
 * 单向数据流：open() → IO 解析 → UiState 快照 → Compose 渲染。
 * 解析并发上限 1（预览页同一时刻只解析一个文件），超时由 PreviewParser 熔断。
 */
class PreviewController(context: Context) {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val parser = PreviewParser()
    private val preferences = ReaderPreferences(appContext)

    private var job: Job? = null
    private var source: Source? = null
    private var lastRequest: PreviewRequest? = null

    var state: PreviewUiState by mutableStateOf(
        PreviewUiState(prefs = preferences.load()),
    )
        private set

    fun open(request: PreviewRequest) {
        job?.cancel()
        closeSource()
        lastRequest = request
        val src = runCatching {
            AndroidSources.from(appContext, request.uri, request.displayName)
        }.getOrElse {
            state = state.copy(stage = Stage.Error, error = DegradeReason.NoPermission)
            return
        }
        source = src
        state = PreviewUiState(
            stage = Stage.Probing,
            prefs = state.prefs,
            fileName = displayName(request),
            fileSize = src.size,
        )
        job = scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { parser.parse(src, request) }.getOrElse { e ->
                    PreviewResult.Failed(
                        if (e is SecurityException) DegradeReason.NoPermission else DegradeReason.IoError,
                        com.abyss.tools.core.preview.contract.FallbackKind.Metadata,
                    )
                }
            }
            apply(result)
        }
    }

    /** 供 UI 层按需渲染（PDF 页 / 图片解码）使用；不暴露可变引用。 */
    fun sourceForRender(): Source? = source

    fun retry() {
        lastRequest?.let { open(it) }
    }

    fun updatePrefs(transform: (ReaderPrefs) -> ReaderPrefs) {
        val next = transform(state.prefs)
        preferences.save(next)
        state = state.copy(prefs = next)
    }

    fun close() {
        job?.cancel()
        job = null
        closeSource()
    }

    /**
     * 解出压缩包内的单个条目到私有临时文件（受单条目 32MB 上限约束），
     * 供嵌套预览使用；失败返回 null，由 UI 提示。
     */
    suspend fun extractEntry(name: String): java.io.File? = withContext(Dispatchers.IO) {
        val src = source ?: return@withContext null
        val zipFile = src.localFile() ?: return@withContext null
        val inspector = com.abyss.tools.core.preview.parser.ArchiveInspector(
            com.abyss.tools.core.preview.parser.ArchiveLimits(maxEntryBytes = 32L * 1024 * 1024),
        )
        val bytes = runCatching { inspector.readEntry(zipFile, name) }.getOrNull() ?: return@withContext null
        val target = java.io.File(appContext.cacheDir, "preview/tmp/${java.util.UUID.randomUUID()}.entry")
        target.parentFile?.mkdirs()
        runCatching { target.writeBytes(bytes) }.getOrNull()
        target
    }

    private fun apply(result: PreviewResult) {
        when (result) {
            is PreviewResult.Ok -> {
                val descriptor = result.descriptor
                val sha = if (descriptor is PreviewDescriptor.Binary) {
                    descriptor.sha256
                } else {
                    val src = source
                    if (src == null) null else runCatching { Sha256.of(src) }.getOrNull()
                }
                state = state.copy(
                    stage = Stage.Ready,
                    descriptor = descriptor,
                    error = null,
                    degradeReason = null,
                    sha256 = sha,
                )
            }
            is PreviewResult.Degraded -> {
                state = state.copy(
                    stage = Stage.Ready,
                    descriptor = result.descriptor,
                    error = null,
                    degradeReason = result.reason,
                )
            }
            is PreviewResult.Failed -> {
                state = state.copy(
                    stage = Stage.Error,
                    descriptor = null,
                    error = result.reason,
                )
            }
        }
    }

    private fun closeSource() {
        source?.let { runCatching { it.close() } }
        source = null
    }

    private fun displayName(request: PreviewRequest): String =
        request.displayName ?: request.uri.substringAfterLast('/').ifBlank { "preview" }
}
