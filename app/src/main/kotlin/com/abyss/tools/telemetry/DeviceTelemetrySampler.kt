package com.abyss.tools.telemetry

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.os.BatteryManager
import android.os.StatFs
import com.abyss.tools.core.shell.ShellGateway
import com.abyss.tools.core.shell.ShizukuStatus
import com.abyss.tools.feature.battery.TelemetryBattery
import com.abyss.tools.feature.battery.TelemetryMemory
import com.abyss.tools.feature.battery.TelemetryNetEntry
import com.abyss.tools.feature.battery.TelemetrySample
import com.abyss.tools.feature.battery.TelemetrySampler
import com.abyss.tools.feature.battery.TelemetryStorage
import com.abyss.tools.privilege.UsageStatsForegroundSensor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 真机采样器（N-VIZ-001，app 壳装配 —— feature:battery 保持纯业务）。
 *
 * 采集口径（全部本地 API，零网络 —— AC-002 结构性保证）：
 *  - 电量 / 充电态 / 电池温度：BatteryManager 粘性广播（官方 API，无权限）；
 *  - 内存：ActivityManager.MemoryInfo；
 *  - 存储：StatFs（数据分区）；
 *  - 前台应用类别：UsageStatsForegroundSensor（未授「使用情况访问」→ null 降级）；
 *  - 按应用流量：Shizuku 授权时 `dumpsys netstats` 尽力而为解析（未授权 /
 *    解析失败 → 空列表降级，不猜）。
 *
 * 失败语义：任一节点不可读 → 该字段 null（UI「不可用」，绝不填 0）；
 * 整条采样抛异常 → Worker 记诊断并按失败处理。
 */
class DeviceTelemetrySampler(
    private val context: Context,
    private val gateway: ShellGateway,
) : TelemetrySampler {

    override suspend fun sample(): TelemetrySample = withContext(Dispatchers.IO) {
        TelemetrySample(
            sampledAt = System.currentTimeMillis(),
            battery = readBattery(),
            memory = readMemory(),
            storage = readStorage(),
            netByApp = readNetByApp(),
            foregroundCategory = readForegroundCategory(),
        )
    }

    private fun readBattery(): TelemetryBattery? {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            ?: return null
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        val pct = if (level >= 0 && scale > 0) (level * 100 / scale) else null
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val charging = if (status == -1) null else status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        val tempDeciC = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
            .takeIf { it != Int.MIN_VALUE }
        return TelemetryBattery(pct = pct, charging = charging, tempDeciC = tempDeciC)
    }

    private fun readMemory(): TelemetryMemory? = runCatching {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            ?: return@runCatching null
        val info = ActivityManager.MemoryInfo()
        am.getMemoryInfo(info)
        TelemetryMemory(availMb = info.availMem / (1024L * 1024L), totalMb = info.totalMem / (1024L * 1024L))
    }.getOrNull()

    private fun readStorage(): TelemetryStorage? = runCatching {
        val stat = StatFs(context.filesDir.absolutePath)
        TelemetryStorage(
            availBytes = stat.availableBytes,
            totalBytes = stat.totalBytes,
        )
    }.getOrNull()

    /** 前台应用类别（未授权使用情况访问 → null，fail-closed 不猜）。 */
    private fun readForegroundCategory(): String? = runCatching {
        val pkg = UsageStatsForegroundSensor.latestForeground(context) ?: return@runCatching null
        val category = context.packageManager.getApplicationInfo(pkg, 0).category
        categoryLabel(category)
    }.getOrNull()

    /**
     * 按应用流量（Shizuku 授权时尽力而为）：`dumpsys netstats` 的 dev
     * 累计段按 uid 聚合（rx/tx），映射包名取 Top 8。未授权 / 输出截断 /
     * 解析失败 → 空列表（降级不猜，Worker 照常落其余字段）。
     */
    private suspend fun readNetByApp(): List<TelemetryNetEntry> = runCatching {
        val result = gateway.exec(DUMPSYS_NETSTATS).getOrNull() ?: return@runCatching emptyList()
        if (!result.isSuccess) return@runCatching emptyList()
        parseNetByApp(result.stdout)
    }.getOrDefault(emptyList())

    private fun parseNetByApp(dump: String): List<TelemetryNetEntry> {
        // 口径：interfaceLines 的 dev 段「ident=... rxBytes txBytes」行按 uid 汇总
        val acc = HashMap<Int, LongArray>()
        dump.lineSequence().forEach { raw ->
            val line = raw.trim()
            if (!line.startsWith("ident=")) return@forEach
            val parts = line.split(Regex("\\s+"))
            if (parts.size < 6) return@forEach
            val identPart = parts[0].removePrefix("ident=")
            val uid = identPart.substringAfterLast("u").substringBefore(",").toIntOrNull() ?: return@forEach
            val rx = parts[parts.size - 4].toLongOrNull() ?: return@forEach
            val tx = parts[parts.size - 3].toLongOrNull() ?: return@forEach
            val slot = acc.getOrPut(uid) { LongArray(2) }
            slot[0] += rx
            slot[1] += tx
        }
        return acc.entries
            .mapNotNull { (uid, v) ->
                val pkg = packageNameOf(uid) ?: return@mapNotNull null
                TelemetryNetEntry(pkg = pkg, rxBytes = v[0], txBytes = v[1])
            }
            .sortedByDescending { it.rxBytes + it.txBytes }
            .take(8)
    }

    private fun packageNameOf(uid: Int): String? = runCatching {
        context.packageManager.getPackagesForUid(uid)?.firstOrNull()
    }.getOrNull()

    private fun categoryLabel(category: Int): String = when (category) {
        ApplicationInfo.CATEGORY_GAME -> "game"
        ApplicationInfo.CATEGORY_SOCIAL -> "social"
        ApplicationInfo.CATEGORY_PRODUCTIVITY -> "productivity"
        ApplicationInfo.CATEGORY_VIDEO -> "video"
        ApplicationInfo.CATEGORY_AUDIO -> "audio"
        ApplicationInfo.CATEGORY_IMAGE -> "image"
        ApplicationInfo.CATEGORY_NEWS -> "news"
        ApplicationInfo.CATEGORY_MAPS -> "maps"
        else -> "other"
    }

    companion object {
        private const val DUMPSYS_NETSTATS = "dumpsys netstats"

        /** 授权探测（Shizuku Running+authorized 才尝试 netstats 通道）。 */
        fun netstatsAvailable(shizukuStatus: ShizukuStatus): Boolean =
            (shizukuStatus as? ShizukuStatus.Running)?.authorized == true
    }
}
