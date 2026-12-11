package com.abyss.tools.core.shell

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

/**
 * ShizuPosed 探测（Android 侧接线；判定逻辑全部在 [ShizuposedStatusReducer]）。
 *
 * 三个探测面，全部来自项目 README 的公开描述，不依赖任何未文档化的列契约：
 *  1. 包管理器里是否有管理器（需要清单 `<queries>` 声明该包名，Android 11+ 包可见性）；
 *  2. 状态 Provider authority 能否解析（需要清单 `<queries>` 声明该 authority）；
 *  3. 当前进程里是否有 `ShizuPosed-` 前缀的工作线程（进程内启发式，仅对本应用被
 *     ShizuPosed 启动的情况有效）。
 *
 * 假设（未在真机验证）：Provider「能解析到」等价于管理器已安装且进程可被拉起；
 * 它不代表框架已对本应用生效。
 */
class ShizuposedProbe(
    private val context: Context,
    /** Shizuku 是否在运行（宿主注入，避免本类依赖 Shizuku API 的初始化时序）。 */
    private val shizukuRunning: () -> Boolean,
) {
    fun probe(): ShizuposedStatus {
        val pm = context.packageManager
        val installed = runCatching { pm.getPackageInfo(ShizuposedFacts.MANAGER_PACKAGE, 0) }.getOrNull()
        val providerReachable = if (installed == null) {
            false
        } else {
            runCatching {
                context.contentResolver
                    .acquireContentProviderClient(ShizuposedFacts.STATUS_PROVIDER_AUTHORITY)
                    ?.use { true }
                    ?: false
            }.getOrDefault(false)
        }
        val hooked = Thread.getAllStackTraces().keys.any { it.name.startsWith(ShizuposedFacts.THREAD_PREFIX) }
        return ShizuposedStatusReducer.reduce(
            installed = installed != null,
            managerVersion = installed?.versionName,
            statusProviderReachable = providerReachable,
            hostProcessHooked = hooked,
            shizukuRunning = runCatching(shizukuRunning).getOrDefault(false),
            sdkInt = Build.VERSION.SDK_INT,
        )
    }
}
