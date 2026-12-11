package com.abyss.tools.feature.downloader

import android.content.Context
import com.abyss.tools.core.common.AppInfo
import com.abyss.tools.feature.downloader.engine.DownloaderEngine
import com.abyss.tools.feature.downloader.engine.TaskSnapshot
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.StateFlow

/**
 * N-DL-001 —— 下载器仓储（进程级单例，`ARC-003` 手动 DI 形态：feature
 * 模块不反向依赖 :app，宿主与前台服务经 [get] 取同一实例）。
 *
 * 存储边界（FR-016）：`getExternalFilesDir(null)/downloads/`（外部不可用
 * 回退 `filesDir/downloads/`）—— 零新权限；完成后经 FileProvider 分享 /
 * 打开（`file_paths.xml` 已登记 downloads/ 映射）。
 */
class DownloaderRepository private constructor(context: Context) {

    val dataDir: File = context.getExternalFilesDir(null)
        ?.let { File(it, DIR_NAME) }
        ?: File(context.filesDir, DIR_NAME)

    val engine: DownloaderEngine = DownloaderEngine(
        transport = AndroidRangeTransport("Abyss-Tools/${AppInfo.VERSION_NAME}"),
        dataDir = dataDir,
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    )

    init {
        // 冷启重建任务清单（FR-001：控制文件是真值，PAUSED 起步不自动续跑）
        engine.restoreFromDisk()
    }

    /** 任务快照流（§5 契约：UI 唯一消费面）。 */
    val snapshots: StateFlow<List<TaskSnapshot>>
        get() = engine.snapshots

    fun submit(
        url: String,
        mirrors: List<String>,
        fileNameOverride: String?,
    ): TaskSnapshot = engine.submit(
        DownloaderEngine.TaskSpec(
            url = url,
            mirrors = mirrors,
            fileNameOverride = fileNameOverride?.takeIf { it.isNotBlank() },
        ),
    )

    fun pause(taskId: String): Boolean = engine.pause(taskId)

    fun resume(taskId: String): Boolean = engine.resume(taskId)

    fun cancel(taskId: String): Boolean = engine.cancel(taskId)

    fun delete(taskId: String): Boolean = engine.delete(taskId)

    fun completedFile(taskId: String): File? = engine.completedFile(taskId)

    companion object {
        private const val DIR_NAME = "downloads"

        @Volatile
        private var instance: DownloaderRepository? = null

        fun get(context: Context): DownloaderRepository =
            instance ?: synchronized(this) {
                instance ?: DownloaderRepository(context.applicationContext).also { instance = it }
            }
    }
}
