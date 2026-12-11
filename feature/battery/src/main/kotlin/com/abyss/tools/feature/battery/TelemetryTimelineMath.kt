package com.abyss.tools.feature.battery

/**
 * 时间线聚合内核（N-VIZ-001 FR-003）——「引力场」同款纪律：零 Android
 * 依赖、零 Compose 依赖的纯 Kotlin 计算对象，JUnit 可单测（AC-001：
 * 跨午夜 / 缺样本 / 乱序）。
 *
 * 口径（失败语义的数学面）：
 *  - **缺样本 → null 桶**：某时间桶内没有任何有效样本 → 该桶为 null
 *    （绝不填 0 —— 与「不可读字段不得填 0」同一纪律在聚合层的投影）；
 *  - **乱序**：输入先按 sampledAt 排序（存储层已排，防御性再排）；
 *  - **跨午夜**：窗口是纯毫秒区间 [fromMs, toMs]，24h 窗口自然跨日，
 *    桶边界按区间等分，与日历日无关；
 *  - **字段降级**：selector 返回 null 的样本不计入该序列（温度不可读的
 *    样本不拉低电量曲线）。
 */
object TelemetryTimelineMath {

    /** 一个聚合桶：区间起点 + 均值（null = 该桶无有效样本）。 */
    data class Bucket(val startMs: Long, val value: Double?)

    /**
     * 通用聚合：把 [fromMs, toMs] 等分为 [bucketCount] 桶，桶值为桶内
     * [selector] 非空值的算术平均（电量 / 温度 / 内存共用）。
     */
    fun aggregate(
        samples: List<TelemetrySample>,
        fromMs: Long,
        toMs: Long,
        bucketCount: Int,
        selector: (TelemetrySample) -> Double?,
    ): List<Bucket> {
        require(bucketCount > 0) { "bucketCount 必须为正：$bucketCount" }
        require(toMs > fromMs) { "窗口非法：from=$fromMs to=$toMs" }
        val width = (toMs - fromMs) / bucketCount + 1
        val ordered = samples.sortedBy { it.sampledAt }
        val sums = arrayOfNulls<Double>(bucketCount)
        val counts = IntArray(bucketCount)
        for (s in ordered) {
            if (s.sampledAt !in fromMs..toMs) continue
            val v = selector(s) ?: continue // 字段降级：null 不计入
            val idx = (((s.sampledAt - fromMs) / width).toInt()).coerceIn(0, bucketCount - 1)
            sums[idx] = (sums[idx] ?: 0.0) + v
            counts[idx]++
        }
        return (0 until bucketCount).map { i ->
            Bucket(startMs = fromMs + i.toLong() * width, value = sums[i]?.let { it / counts[i] })
        }
    }

    /** 电量百分比序列（0-100）。 */
    fun batteryPctSeries(samples: List<TelemetrySample>, fromMs: Long, toMs: Long, bucketCount: Int): List<Bucket> =
        aggregate(samples, fromMs, toMs, bucketCount) { it.battery?.pct?.toDouble() }

    /** 电池温度序列（℃；deci-C ÷ 10）。 */
    fun batteryTempSeries(samples: List<TelemetrySample>, fromMs: Long, toMs: Long, bucketCount: Int): List<Bucket> =
        aggregate(samples, fromMs, toMs, bucketCount) { it.battery?.tempDeciC?.let { d -> d / 10.0 } }

    /** 可用内存序列（MB）。 */
    fun memoryAvailSeries(samples: List<TelemetrySample>, fromMs: Long, toMs: Long, bucketCount: Int): List<Bucket> =
        aggregate(samples, fromMs, toMs, bucketCount) { it.memory?.availMb?.toDouble() }

    /** 充电样本占比（0.0-1.0；无充电态样本 → null）。 */
    fun chargingRatio(samples: List<TelemetrySample>, fromMs: Long, toMs: Long): Double? {
        val charging = samples.count { it.sampledAt in fromMs..toMs && it.battery?.charging == true }
        val known = samples.count { it.sampledAt in fromMs..toMs && it.battery?.charging != null }
        return if (known == 0) null else charging.toDouble() / known
    }

    /** 按应用流量合计（区间内累加；返回按总量降序的清单）。 */
    data class NetTotal(val pkg: String, val rxBytes: Long, val txBytes: Long) {
        val totalBytes: Long get() = rxBytes + txBytes
    }

    fun netTotals(samples: List<TelemetrySample>, fromMs: Long, toMs: Long, top: Int = 8): List<NetTotal> {
        val acc = LinkedHashMap<String, LongArray>() // pkg → [rx, tx]
        for (s in samples) {
            if (s.sampledAt !in fromMs..toMs) continue
            for (entry in s.netByApp) {
                val slot = acc.getOrPut(entry.pkg) { LongArray(2) }
                slot[0] += entry.rxBytes
                slot[1] += entry.txBytes
            }
        }
        return acc.map { (pkg, v) -> NetTotal(pkg, v[0], v[1]) }
            .sortedByDescending { it.totalBytes }
            .take(top)
    }

    /** 窗口档（FR-003：24h / 7d 两档）。 */
    enum class Window(val label: String, val hours: Long) {
        H24("24 小时", 24),
        D7("7 天", 24 * 7),
    }
}
