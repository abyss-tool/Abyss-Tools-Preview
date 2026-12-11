package com.abyss.tools.feature.battery

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/**
 * 遥测采样 Worker（N-VIZ-001 FR-002）。
 *
 * Android 官方口径（兼容性排查 2026-12：WorkManager 2.12.0）：
 *  - 周期任务唯一命名 + [ExistingPeriodicWorkPolicy.KEEP]（重复开关幂等，
 *    官方「不重复排队」模式）；
 *  - 区间 30 分钟 ≥ 官方最小周期 15 分钟 —— Android 16 JobScheduler
 *    配额友好（AC-003：耗尽时系统自然延后，Worker 不自造重试风暴；
 *    硬失败走 [androidx.work.ListenableWorker.Result.failure]，交由
 *    WorkManager 默认指数退避）；
 *  - **不新建 FGS、不注册 BOOT_COMPLETED**（方案红线）：用户开启才
 *    enqueue，冷启动零作业（采样开关默认关）；
 *  - 采样失败写诊断（[TelemetryDiagnostics] 桥接，getStopReason 等系统
 *    原因经 app 壳转发 DiagnosticsLog —— feature 层不反向依赖 app）。
 *
 * 依赖注入：采样器经 [TelemetryHub] 全局挂点（[com.abyss.tools.core.shell.SessionLogHub]
 * 同构先例）；存储自建（filesDir 派生，纯 File 依赖）。
 */

/** 采样器挂点（app 壳 ServiceRegistry.init 装配真实实现；null = 未装配）。 */
object TelemetryHub {
    @Volatile
    var sampler: TelemetrySampler? = null

    fun resetForTest() {
        sampler = null
    }
}

fun interface TelemetrySampler {
    /**
     * 采集一条样本。字段不可读 → 该字段 null（绝不填 0）；
     * 整条不可采集 → 抛异常（Worker 记诊断并按失败处理）。
     */
    suspend fun sample(): TelemetrySample
}

/** 遥测诊断出口（feature 层零依赖 app 的桥接口，默认丢弃）。 */
fun interface TelemetryDiagnostics {
    fun note(message: String)

    companion object {
        @Volatile
        var sink: TelemetryDiagnostics = TelemetryDiagnostics {}

        val NOOP: TelemetryDiagnostics = TelemetryDiagnostics {}
    }
}

class TelemetryWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val store = TelemetryStore.create(applicationContext.filesDir)
        val sampler = TelemetryHub.sampler
            ?: return Result.failure() // 未装配 = 装配缺陷，诚实失败（不重试掩盖）
        val sample = try {
            sampler.sample()
        } catch (t: Throwable) {
            if (t is kotlinx.coroutines.CancellationException) throw t
            TelemetryDiagnostics.sink.note("遥测采样失败：${t.message ?: t.javaClass.simpleName}")
            return Result.retry()
        }
        val appended = store.append(sample)
        return if (appended.isSuccess) {
            Result.success()
        } else {
            // 磁盘写满（失败语义）：停止采样（取消周期任务）+ 记诊断 → UI Error
            TelemetryDiagnostics.sink.note("遥测写入失败，停止周期采样：${store.lastWriteError ?: "未知"}")
            WorkManager.getInstance(applicationContext)
                .cancelUniqueWork(TelemetryScheduler.UNIQUE_WORK_NAME)
            TelemetryPrefs.setEnabled(applicationContext, false)
            Result.failure()
        }
    }
}

/** 采样调度（默认关；开关持久化 + 唯一周期任务管理）。 */
object TelemetryScheduler {

    const val UNIQUE_WORK_NAME = "abyss-telemetry"
    /** ≥ 官方最小周期 15min；30min 对齐电池采样的合理粒度。 */
    const val INTERVAL_MINUTES = 30L

    /** 用户显式开启（UI 二次确认后调用）：幂等 KEEP。 */
    fun enable(context: Context) {
        val request = PeriodicWorkRequestBuilder<TelemetryWorker>(INTERVAL_MINUTES, TimeUnit.MINUTES).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            UNIQUE_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request,
        )
    }

    /** 关闭（取消周期任务；已落盘样本保留由清理入口显式处理）。 */
    fun disable(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_WORK_NAME)
    }
}

/** 采样开关持久化（SharedPreferences 极薄壳：单布尔位，默认 false）。 */
object TelemetryPrefs {
    private const val FILE = "telemetry"
    private const val KEY_ENABLED = "sampling_enabled"

    fun isEnabled(context: Context): Boolean =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, false)

    fun setEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_ENABLED, enabled).apply()
    }
}
