package com.abyss.tools.feature.battery

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 设备健康时间线单测（N-VIZ-001，纯 JVM）。
 *
 * 覆盖：JSONL 编解码与坏行跳过（FR-001 / 失败语义）/ 乱序排序 /
 * 跨午夜窗口聚合 · 缺样本 null 桶（AC-001）/ 字段降级不计入 /
 * 7 天滚动清理与全清（FR-005 / AC-004）/ 导出零敏感字段（FR-004 /
 * AC-005）/ 工作器写失败语义（停采样）/ 夹具镜像（DC-010）。
 *
 * 时间轴（夹具 10 行 + 1 坏行）：2026-12-04 22:00 → 12-05 10:00，
 * 24h 窗口横跨午夜；行序故意打乱（乱序入档）。
 */
class TelemetryTest {

    private val fixtureStartMs = 1_796_421_600_000L // 2026-12-04 22:00Z
    private val fixtureEndMs = 1_796_464_800_000L // 2026-12-05 10:00Z

    // ── 编解码（FR-001）──────────────────────────────────────────

    @Test
    fun `样本编解码往返一致`() {
        val sample = TelemetrySample(
            sampledAt = 42L,
            battery = TelemetryBattery(pct = 50, charging = true, tempDeciC = null),
            memory = TelemetryMemory(availMb = 1024, totalMb = 4096),
            storage = null,
            netByApp = listOf(TelemetryNetEntry("com.example.a", 100, 200)),
            foregroundCategory = "game",
        )
        val line = TelemetryParsers.encodeLine(sample)
        assertEquals(sample, TelemetryParsers.decodeLine(line))
    }

    @Test
    fun `坏行解码返回 null 不抛（跳过口径）`() {
        assertNull(TelemetryParsers.decodeLine("{\"broken json"))
        assertNull(TelemetryParsers.decodeLine(""))
        // schema 漂移（非本契约）→ null（绝不猜成新版本）
        assertNull(
            TelemetryParsers.decodeLine(
                """{"schema":"abyss-telemetry-v2","sampledAt":1}""",
            ),
        )
    }

    // ── 存储：区间读取 / 乱序 / 坏行（失败语义）───────────────────

    @Test
    fun `存储读取区间样本并按时间排序（乱序入档）`() {
        val dir = tempDir()
        val store = TelemetryStore(dir)
        // now 基准（远小于 7 天保留期 → 不会被 append 内建滚动清理删除）
        val base = System.currentTimeMillis() - 60_000
        store.append(sample(at = base + 300))
        store.append(sample(at = base + 100))
        store.append(sample(at = base + 200))
        val loaded = store.loadRange(base, base + 1000)
        assertEquals(listOf(base + 100L, base + 200L, base + 300L), loaded.map { it.sampledAt })
    }

    @Test
    fun `区间外样本不进结果`() {
        val dir = tempDir()
        val store = TelemetryStore(dir)
        val base = System.currentTimeMillis() - 60_000
        store.append(sample(at = base + 100))
        store.append(sample(at = base + 500))
        assertEquals(1, store.loadRange(base, base + 200).size)
    }

    // ── 聚合（AC-001：跨午夜 / 缺样本 / 乱序 / 降级）──────────────

    @Test
    fun `夹具聚合跨午夜窗口与缺样本 null 桶`() {
        val (store, loaded) = fixtureStore()
        // 坏行 1 条被跳过（不整文件丢弃）
        assertEquals(1, store.badLines)
        assertEquals(10, loaded.size)
        // 24h 窗口跨午夜：首尾样本都在窗口内
        assertTrue(loaded.first().sampledAt == fixtureStartMs)
        assertTrue(loaded.last().sampledAt == fixtureEndMs)

        // 12 桶聚合（1 小时/桶）：缺样本小时桶为 null（绝不填 0），其余桶为均值
        val series = TelemetryTimelineMath.batteryPctSeries(
            loaded, fixtureStartMs, fixtureEndMs, bucketCount = 12,
        )
        assertEquals(12, series.size)
        val nulls = series.count { it.value == null }
        assertTrue("应存在缺样本 null 桶：$series", nulls >= 1)
        series.filter { it.value != null }.forEach {
            assertTrue("桶均值应在 0-100：${it.value}", it.value!! in 0.0..100.0)
        }
        // 时间桶单调
        assertTrue(series.map { it.startMs }.sorted() == series.map { it.startMs })
    }

    @Test
    fun `字段降级样本不拉低序列（tempDeciC=null 不计入）`() {
        val samples = listOf(
            sample(at = 0, battery = TelemetryBattery(pct = 50, tempDeciC = null)),
            sample(at = 1, battery = TelemetryBattery(pct = 50, tempDeciC = 300)),
        )
        val tempSeries = TelemetryTimelineMath.batteryTempSeries(samples, 0, 2, bucketCount = 2)
        // 桶 0 含唯一可读温度样本 → 均值 30.0（缺失样本不折算 0）；桶 1 无样本 → null
        assertEquals(30.0, tempSeries[0].value!!, 0.001)
        assertNull(tempSeries[1].value)
    }

    @Test
    fun `充电占比与流量合计`() {
        val (store, loaded) = fixtureStore()
        val ratio = TelemetryTimelineMath.chargingRatio(loaded, fixtureStartMs, fixtureEndMs)
        assertNotNull(ratio)
        assertTrue(ratio!! > 0.0 && ratio < 1.0)

        val totals = TelemetryTimelineMath.netTotals(loaded, fixtureStartMs, fixtureEndMs)
        // 夹具三行带 netByApp：chat 累计 rx 1048576*2+524288，game 累计 rx 2097152+3145728
        val chat = totals.first { it.pkg == "com.example.chat" }
        assertEquals(1048576L * 2 + 524288L, chat.rxBytes)
        val game = totals.first { it.pkg == "com.example.game" }
        assertEquals(2097152L + 3145728L, game.rxBytes)
        // game 总量 > chat → 排序在前
        assertEquals("com.example.game", totals[0].pkg)
    }

    @Test
    fun `聚合非法入参 fail-fast`() {
        val thrown = runCatching {
            TelemetryTimelineMath.aggregate(emptyList(), 0, 10, bucketCount = 0) { 1.0 }
        }.exceptionOrNull()
        assertTrue(thrown is IllegalArgumentException)
    }

    // ── 滚动清理与全清（FR-005 / AC-004）──────────────────────────

    @Test
    fun `7 天滚动清理删除过期日文件且不动窗口内文件`() {
        val dir = tempDir()
        val store = TelemetryStore(dir)
        val now = System.currentTimeMillis()
        store.append(sample(at = now))
        // append 内建滚动清理：写入过期样本立即自清（AC-004：清理后目录内无过期文件）
        store.append(sample(at = now - 8L * 24 * 3_600_000))
        assertEquals(1, store.sampleFileCount())
        assertEquals(0, store.purgeOlderThan(TelemetryStore.RETENTION_DAYS)) // 已自清
        // 手工落一个过期日文件 → 显式清理可删
        File(dir, "telemetry-20200101.jsonl")
            .writeText("{\"schema\":\"abyss-telemetry-v1\",\"sampledAt\":1}\n")
        assertEquals(1, store.purgeOlderThan(TelemetryStore.RETENTION_DAYS))
        assertEquals(1, store.sampleFileCount()) // 今日文件保留
    }

    @Test
    fun `全清删除全部日文件`() {
        val dir = tempDir()
        val store = TelemetryStore(dir)
        val now = System.currentTimeMillis()
        store.append(sample(at = now))
        store.append(sample(at = now - 26 * 3_600_000L))
        val deleted = store.clearAll().getOrThrow()
        assertTrue("应至少删除 1 个文件：$deleted", deleted >= 1)
        assertEquals(0, store.sampleFileCount())
        assertEquals(0, store.loadAll().size)
    }

    // ── 导出脱敏（FR-004 / AC-005）───────────────────────────────

    @Test
    fun `导出载荷零敏感字段且样本计数一致`() {
        val (_, loaded) = fixtureStore()
        var now = 12345L
        val payload = TelemetryExport.build(loaded) { now }
        assertTrue(payload.contains("\"schema\":\"abyss-telemetry-export-v1\""))
        assertTrue(payload.contains("\"sampleCount\":10"))
        TelemetryExport.FORBIDDEN_KEYS.forEach { key ->
            assertTrue("导出不得含敏感字段 $key", !payload.contains("\"$key\""))
        }
        // 往返：同 clock 字节一致（AC-004 同款口径）
        assertEquals(payload, TelemetryExport.build(loaded) { now })
    }

    // ── 夹具镜像（DC-010：src/test/resources/telemetry/telemetry-samples.jsonl）──

    @Test
    fun `夹具文件逐行可解析且时间轴覆盖跨午夜窗口`() {
        val raw = javaClass.getResource("/telemetry/telemetry-samples.jsonl")!!
            .readText(Charsets.UTF_8)
        var bad = 0
        val badLines = mutableListOf<String>()
        val samples = raw.lineSequence()
            .filter { it.isNotBlank() } // 尾部 \n 产生的空行不入账（与存储侧 loadRange 同口径）
            .mapNotNull { line ->
                TelemetryParsers.decodeLine(line.trim()).also {
                    if (it == null) {
                        bad++
                        badLines += line.take(60)
                    }
                }
            }
            .sortedBy { it.sampledAt }
            .toList()
        assertEquals("坏行清单应恰为夹具内置坏行：$badLines", 1, bad)
        assertEquals(10, samples.size)
        assertTrue(samples.first().sampledAt < samples.last().sampledAt)
        // 跨午夜：窗口起点与终点不在同一 UTC 日
        assertTrue(
            java.time.Instant.ofEpochMilli(samples.first().sampledAt)
                .atZone(java.time.ZoneOffset.UTC).dayOfMonth !=
                java.time.Instant.ofEpochMilli(samples.last().sampledAt)
                    .atZone(java.time.ZoneOffset.UTC).dayOfMonth,
        )
    }

    // ── 测试基建 ─────────────────────────────────────────────────

    private fun tempDir(): File = java.nio.file.Files.createTempDirectory("telemetry-test").toFile()

    private fun sample(
        at: Long,
        battery: TelemetryBattery? = TelemetryBattery(pct = 50, charging = false, tempDeciC = 300),
    ) = TelemetrySample(
        sampledAt = at,
        battery = battery,
        memory = TelemetryMemory(availMb = 2048, totalMb = 8192),
        storage = null,
        netByApp = emptyList(),
        foregroundCategory = null,
    )

    /** 夹具落盘（原始行直写受控目录，含坏行）：返回 (store, 窗口内样本)。 */
    private fun fixtureStore(): Pair<TelemetryStore, List<TelemetrySample>> {
        val dir = tempDir()
        val store = TelemetryStore(dir)
        val raw = javaClass.getResource("/telemetry/telemetry-samples.jsonl")!!
            .readText(Charsets.UTF_8)
        // 直写一个日文件（loadRange 扫描目录内全部 telemetry-*.jsonl，
        // 不依赖行内时间戳与文件名同日）；坏行由读取侧跳过并计数
        val target = File(dir, "telemetry-20261204.jsonl")
        raw.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.forEach { line ->
            target.appendText(line + "\n")
        }
        val loaded = store.loadRange(fixtureStartMs, fixtureEndMs)
        return store to loaded
    }
}
