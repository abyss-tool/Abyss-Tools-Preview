package com.abyss.tools.feature.downloader.engine

import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import kotlin.coroutines.CoroutineContext
import kotlin.random.Random
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * N-DL-001 §10 —— 引擎端到端语义（伪传输 + 真实文件系统 + 真实时钟）：
 * 完成 / 取消续传 / 200 重下 / 416 源失效 / 长度准入 / 坏控制文件 /
 * 单连接降级 / 强校验失败不改名。
 *
 * 时钟口径：引擎内部混用真实 IO 调度器，虚拟时钟覆盖不了文件写盘 ——
 * 以轮询等待替代 runTest（超时 10s fail-closed）；退避基值注入 1ms
 * 加速失败路径。行为钩子按**请求序号**注入（probe 恒为第 1 个请求，
 * 首个分块请求为第 2 个 —— 与线程数 1 配套，杜绝误命中探测）。
 */
class DownloaderEngineTest {

    @get:Rule
    val tmp = TemporaryFolder()

    /** 可编程伪传输：默认按 Range 切片服务；行为可按请求序号注入。 */
    private open class FakeTransport(
        val data: ByteArray,
        val etag: String? = "\"v1\"",
    ) : HttpRangeTransport {

        override fun get(
            url: String,
            rangeStart: Long?,
            rangeEndInclusive: Long?,
            ifRange: String?,
        ): HttpRangeResponse = if (rangeStart == null) {
            response(
                200,
                data,
                mapOf(
                    "Content-Length" to data.size.toString(),
                    "ETag" to (etag ?: ""),
                    "Accept-Ranges" to "bytes",
                ),
            )
        } else {
            val start = rangeStart
            val end = minOf(rangeEndInclusive ?: (data.size - 1L), data.size - 1L)
            val slice = data.copyOfRange(start.toInt(), end.toInt() + 1)
            response(
                206,
                slice,
                mapOf(
                    "Content-Range" to "bytes $rangeStart-$end/${data.size}",
                    "ETag" to (etag ?: ""),
                    "Accept-Ranges" to "bytes",
                ),
            )
        }

        fun response(
            code: Int,
            body: ByteArray,
            headers: Map<String, String>,
        ): HttpRangeResponse {
            val headerMap = HashMap<String, List<String>>()
            headers.forEach { (k, v) -> headerMap[k.lowercase()] = listOf(v) }
            return HttpRangeResponse(code, headerMap, ByteArrayInputStream(body))
        }
    }

    /**
     * 门控传输：gated=true 时分块请求走「吐 firstBytes 后阻塞」的慢速流
     * （探测请求不读 body 不受门控影响）；gated=false 后恢复正常切片。
     */
    private class GatedTransport(
        private val data: ByteArray,
        private val firstBytes: Int,
    ) : HttpRangeTransport {
        @Volatile
        var gated = true

        override fun get(
            url: String,
            rangeStart: Long?,
            rangeEndInclusive: Long?,
            ifRange: String?,
        ): HttpRangeResponse {
            val start = rangeStart ?: 0L
            val end = minOf(rangeEndInclusive ?: (data.size - 1L), data.size - 1L)
            val headerMap = mapOf(
                "content-range" to listOf("bytes $start-$end/${data.size}"),
                "etag" to listOf("\"v1\""),
                "accept-ranges" to listOf("bytes"),
            )
            return if (rangeStart == null) {
                HttpRangeResponse(
                    200,
                    headerMap + ("content-length" to listOf(data.size.toString())),
                    ByteArrayInputStream(data),
                )
            } else if (gated) {
                HttpRangeResponse(
                    206,
                    headerMap,
                    GatedBody(data.copyOfRange(start.toInt(), end.toInt() + 1), firstBytes),
                )
            } else {
                HttpRangeResponse(
                    206,
                    headerMap,
                    ByteArrayInputStream(data.copyOfRange(start.toInt(), end.toInt() + 1)),
                )
            }
        }
    }

    /** 前 firstBytes 字节可读、之后阻塞直到 close 的响应体（取消语义）。 */
    private class GatedBody(private val data: ByteArray, private val firstBytes: Int) : InputStream() {
        private val gate = CountDownLatch(1)
        private var pos = 0

        override fun read(): Int {
            val buf = ByteArray(1)
            val n = read(buf, 0, 1)
            return if (n < 0) -1 else buf[0].toInt() and 0xFF
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (pos >= firstBytes) {
                gate.await()
                return -1
            }
            val n = minOf(len, firstBytes - pos)
            System.arraycopy(data, pos, b, off, n)
            pos += n
            return n
        }

        override fun close() {
            gate.countDown()
        }
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun newEngine(
        transport: HttpRangeTransport,
        dir: File,
        threads: Int = 1,
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    ): DownloaderEngine = DownloaderEngine(
        transport = transport,
        dataDir = dir,
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        config = DownloaderEngine.EngineConfig(
            threads = threads,
            backoffBaseMs = 1L,
        ),
        random = Random(42),
        ioDispatcher = ioDispatcher,
    )

    /**
     * 可调慢的 IO 调度器（竞态窗口拉宽器）：delayMs > 0 时每个进入的
     * dispatch 先睡 delayMs —— 把「CANCELED 相位发布 → 终态持久化完成」
     * 之间的收尾窗口拉宽到测试线程必然可观察的量级（150ms ≫ 调度抖动）。
     */
    private class SlowIODispatcher(
        private val delegate: CoroutineDispatcher = Dispatchers.IO,
    ) : CoroutineDispatcher() {
        @Volatile var delayMs = 0L
        override fun dispatch(context: CoroutineContext, block: Runnable) {
            val d = delayMs
            if (d > 0) Thread.sleep(d)
            delegate.dispatch(context, block)
        }
    }

    /** 轮询等待任务离开活跃态（快照泵节流 500ms；超时 10s fail-closed）。 */
    private fun awaitSettled(
        engine: DownloaderEngine,
        taskId: String,
        timeoutMs: Long = 10_000,
    ): TaskSnapshot {
        val start = System.currentTimeMillis()
        while (System.currentTimeMillis() - start < timeoutMs) {
            val snapshot = engine.snapshots.value.firstOrNull { it.taskId == taskId }
            if (snapshot != null && !snapshot.state.isActive) return snapshot
            Thread.sleep(20)
        }
        throw AssertionError("任务未在 ${timeoutMs}ms 内到达终态：${engine.snapshots.value}")
    }

    private fun awaitProgress(
        engine: DownloaderEngine,
        taskId: String,
        minBytes: Long,
        timeoutMs: Long = 10_000,
    ): TaskSnapshot {
        val start = System.currentTimeMillis()
        while (System.currentTimeMillis() - start < timeoutMs) {
            val snapshot = engine.snapshots.value.firstOrNull { it.taskId == taskId }
            if (snapshot != null && snapshot.receivedBytes >= minBytes) return snapshot
            Thread.sleep(20)
        }
        throw AssertionError("进度未推进到 $minBytes 字节")
    }

    /** 轮询等待快照 seq 越过旧值（resume / pause 生效的确定性闸门）。 */
    private fun awaitSeqBeyond(
        engine: DownloaderEngine,
        taskId: String,
        oldSeq: Long,
        timeoutMs: Long = 10_000,
    ): TaskSnapshot {
        val start = System.currentTimeMillis()
        while (System.currentTimeMillis() - start < timeoutMs) {
            val snapshot = engine.snapshots.value.firstOrNull { it.taskId == taskId }
            if (snapshot != null && snapshot.seq > oldSeq) return snapshot
            Thread.sleep(20)
        }
        throw AssertionError("快照 seq 未越过 $oldSeq（resume 未生效）")
    }

    // ── AC-001/010：多块完成 + 自洽校验回填 ───────────────────────────

    @Test
    fun `多块下载完成并回填整文件 SHA-256`() {
        val dir = tmp.newFolder()
        // 300 KiB：chunkSize = clamp(300K/(1×8), 256K, 8M) = 256K → 2 块
        val data = ByteArray(300 * 1024) { (it % 251).toByte() }
        val engine = newEngine(FakeTransport(data), dir, threads = 2)
        val snapshot = engine.submit(DownloaderEngine.TaskSpec("https://example.com/pkg.bin"))
        val done = awaitSettled(engine, snapshot.taskId)

        assertEquals(DownloadPhase.COMPLETED, done.state)
        assertEquals(VerifyState.SELF_CONSISTENT, done.verifyState)
        assertEquals(2, done.chunksTotal)
        assertEquals(2, done.chunksDone)

        val file = ControlFileStore.finalFile(dir, done.fileName)
        assertTrue("完成断言通过才改名", file.exists())
        assertEquals(data.size.toLong(), file.length())
        assertTrue("产物字节与源一致", file.readBytes().contentEquals(data))

        val control = ControlFileStore.load(ControlFileStore.controlFile(dir, done.fileName))
        assertEquals(sha256(data), control.wholeFileSha256)
        assertTrue(control.chunks.all { it.state == "verified" })
    }

    // ── AC-001：取消保留进度 + 块内续传收口 ───────────────────────────

    @Test
    fun `取消保留进度后继续下载到完成`() {
        val dir = tmp.newFolder()
        val data = ByteArray(1024 * 1024) { (it % 241).toByte() } // 1 MiB → 4 块
        val transport = GatedTransport(data, firstBytes = 100 * 1024)
        val engine = newEngine(transport, dir, threads = 1)
        val snapshot = engine.submit(DownloaderEngine.TaskSpec("https://example.com/big.bin"))

        // 首块吐出 100 KiB 后阻塞（慢速网络）→ 取消
        awaitProgress(engine, snapshot.taskId, 100 * 1024)
        assertTrue(engine.cancel(snapshot.taskId))
        val canceled = awaitSettled(engine, snapshot.taskId)
        assertEquals(DownloadPhase.CANCELED, canceled.state)

        val part = ControlFileStore.partFile(dir, canceled.fileName)
        assertTrue("取消保留 .part", part.exists())
        assertTrue("已写进度保留在块表", canceled.receivedBytes >= 100 * 1024)

        // 解除门控 → 继续 → 块内续传从 pos 收口 → 完成
        transport.gated = false
        assertTrue(engine.resume(snapshot.taskId))
        // 先等 resume 生效（seq 越过取消点）再判终态 —— 防止读到取消时的旧快照
        val resumed = awaitSeqBeyond(engine, snapshot.taskId, canceled.seq)
        val done = awaitSettled(engine, resumed.taskId)
        assertEquals(DownloadPhase.COMPLETED, done.state)
        assertTrue(
            "续传产物字节与源一致",
            ControlFileStore.finalFile(dir, done.fileName).readBytes().contentEquals(data),
        )
    }

    // ── N-DL-001 §0.3：取消收尾被慢速持久化拉宽时立即继续不被毒化 ──────

    /**
     * main CI #48252892785 实证 flaky 的确定性复现：CANCELED 相位发布后
     * 终态持久化还压在收尾窗口里，此刻 resume 会对旧 job 下 cancel ——
     * 旧 job 的 CancellationException 不得被 runCatching 吞成
     * failTask(FAILED) 毒化刚被重新拉起的续传任务（终态必为 COMPLETED）。
     */
    @Test
    fun `取消收尾被慢速持久化拉宽时立即继续不被取消异常毒化`() {
        val dir = tmp.newFolder()
        val data = ByteArray(1024 * 1024) { (it % 241).toByte() } // 1 MiB → 4 块
        val transport = GatedTransport(data, firstBytes = 100 * 1024)
        val slowIO = SlowIODispatcher()
        val engine = newEngine(transport, dir, threads = 1, ioDispatcher = slowIO)
        val snapshot = engine.submit(DownloaderEngine.TaskSpec("https://example.com/race.bin"))

        // 首块吐出 100 KiB 后阻塞（慢速网络）→ 拉宽收尾窗口再取消
        awaitProgress(engine, snapshot.taskId, 100 * 1024)
        slowIO.delayMs = 150
        assertTrue(engine.cancel(snapshot.taskId))
        val canceled = awaitSettled(engine, snapshot.taskId)
        assertEquals(DownloadPhase.CANCELED, canceled.state)

        // 不等收尾落定 —— 立即解除门控并 resume，最大化旧 job 在收尾窗口内
        // 被 cancel 的窗口（修复前：CancellationException 被吞 → FAILED）
        slowIO.delayMs = 0
        transport.gated = false
        assertTrue(engine.resume(snapshot.taskId))
        // resume 是异步 launch —— 快照里可能还留着旧 CANCELED 终态，先等
        // seq 越过取消点（新 job 相位落地）再判终态（原用例同款护栏）
        val resumed = awaitSeqBeyond(engine, snapshot.taskId, canceled.seq)
        val done = awaitSettled(engine, resumed.taskId)
        assertEquals(DownloadPhase.COMPLETED, done.state)
        assertTrue(
            "续传产物字节与源一致",
            ControlFileStore.finalFile(dir, done.fileName).readBytes().contentEquals(data),
        )
    }

    // ── AC-004：200 响应触发全量重下 ──────────────────────────────────

    @Test
    fun `服务端内容变更返回 200 时全量重下不拼接`() {
        val dir = tmp.newFolder()
        val data = ByteArray(300 * 1024) { (it % 251).toByte() }
        val base = FakeTransport(data)
        var count = 0
        val transport = object : HttpRangeTransport {
            override fun get(
                url: String,
                rangeStart: Long?,
                rangeEndInclusive: Long?,
                ifRange: String?,
            ): HttpRangeResponse {
                count += 1
                // 请求 1 = 探测（正常 206）；请求 2 = 首个分块 → 200（内容变更）
                if (count == 2 && rangeStart != null) {
                    return base.response(
                        200,
                        ByteArray(300 * 1024) { 9 },
                        mapOf("Content-Length" to (300 * 1024).toString(), "ETag" to "\"v2\""),
                    )
                }
                return base.get(url, rangeStart, rangeEndInclusive, ifRange)
            }
        }
        val engine = newEngine(transport, dir, threads = 1)
        val snapshot = engine.submit(DownloaderEngine.TaskSpec("https://example.com/pkg.bin"))
        val done = awaitSettled(engine, snapshot.taskId)

        assertEquals(DownloadPhase.COMPLETED, done.state)
        assertTrue("全量重下如实标注", done.degraded)
        assertTrue("200 分支不拼接新内容，重下走原源切片", count >= 4)
        assertTrue(
            ControlFileStore.finalFile(dir, done.fileName).readBytes().contentEquals(data),
        )
    }

    // ── AC-006：416 源立即失效 ────────────────────────────────────────

    @Test
    fun `416 源立即失效且不可重试`() {
        val dir = tmp.newFolder()
        val data = ByteArray(300 * 1024) { 7 }
        val base = FakeTransport(data)
        var count = 0
        val transport = object : HttpRangeTransport {
            override fun get(
                url: String,
                rangeStart: Long?,
                rangeEndInclusive: Long?,
                ifRange: String?,
            ): HttpRangeResponse {
                count += 1
                // 请求 1 = 探测；请求 2 = 首个分块 → 416
                if (count == 2 && rangeStart != null) {
                    return base.response(416, ByteArray(0), emptyMap())
                }
                return base.get(url, rangeStart, rangeEndInclusive, ifRange)
            }
        }
        val engine = newEngine(transport, dir, threads = 1)
        val snapshot = engine.submit(DownloaderEngine.TaskSpec("https://example.com/pkg.bin"))
        val failed = awaitSettled(engine, snapshot.taskId)

        assertEquals(DownloadPhase.FAILED, failed.state)
        assertNotNull(failed.error)
        assertTrue("源被标记失效", failed.sources.all { it.dead })
        // 416 不重试：探测 1 次 + 分块 1 次即终止
        assertEquals(2, count)
        assertTrue("失败保留 .part 供排查", ControlFileStore.partFile(dir, failed.fileName).exists())
    }

    // ── AC-009：多源长度不一致被忽略 ──────────────────────────────────

    @Test
    fun `长度不一致的镜像被拒绝并记录原因`() {
        val dir = tmp.newFolder()
        val data = ByteArray(300 * 1024) { (it % 251).toByte() }
        val base = FakeTransport(data)
        val transport = object : HttpRangeTransport {
            override fun get(
                url: String,
                rangeStart: Long?,
                rangeEndInclusive: Long?,
                ifRange: String?,
            ): HttpRangeResponse {
                // 镜像源宣称不同总长 → 准入拒绝（FR-003）
                if (url.contains("mirror")) {
                    return base.response(
                        206,
                        ByteArray(0),
                        mapOf("Content-Range" to "bytes 0-0/999999", "ETag" to "\"m1\""),
                    )
                }
                return base.get(url, rangeStart, rangeEndInclusive, ifRange)
            }
        }
        val engine = newEngine(transport, dir, threads = 1)
        val snapshot = engine.submit(
            DownloaderEngine.TaskSpec(
                url = "https://example.com/pkg.bin",
                mirrors = listOf("https://mirror.example.com/pkg.bin"),
            ),
        )
        val done = awaitSettled(engine, snapshot.taskId)

        assertEquals(DownloadPhase.COMPLETED, done.state)
        val mirror = done.sources.first { it.url.contains("mirror") }
        assertTrue("镜像被拒", mirror.dead)
        assertTrue(mirror.rejectReason!!.contains("长度不一致"))
        assertEquals(data.size.toLong(), ControlFileStore.finalFile(dir, done.fileName).length())
    }

    // ── AC-002：无 Range 支持降级单连接 ───────────────────────────────

    @Test
    fun `无 Range 支持的源降级单连接完成`() {
        val dir = tmp.newFolder()
        val data = ByteArray(300 * 1024) { (it % 251).toByte() }
        val transport = object : HttpRangeTransport {
            override fun get(
                url: String,
                rangeStart: Long?,
                rangeEndInclusive: Long?,
                ifRange: String?,
            ): HttpRangeResponse = HttpRangeResponse(
                statusCode = 200,
                headers = mapOf(
                    "content-length" to listOf(data.size.toString()),
                    "etag" to listOf("\"v1\""),
                ),
                body = ByteArrayInputStream(data),
            )
        }
        val engine = newEngine(transport, dir, threads = 4)
        val snapshot = engine.submit(DownloaderEngine.TaskSpec("https://example.com/flat.bin"))
        val done = awaitSettled(engine, snapshot.taskId)

        assertEquals(DownloadPhase.COMPLETED, done.state)
        assertFalse("rangesSupported 显式标注 false", done.rangesSupported)
        assertEquals(1, done.chunksTotal)
        assertEquals(data.size.toLong(), ControlFileStore.finalFile(dir, done.fileName).length())
    }

    // ── AC-003 / AC-008：坏控制文件冷启拒载 ──────────────────────────

    @Test
    fun `坏控制文件冷启扫描落失败占位不猜进度`() {
        val dir = tmp.newFolder()
        ControlFileStore.controlFile(dir, "broken.zip").writeText("{ not json")
        val engine = newEngine(FakeTransport(ByteArray(10)), dir)
        engine.restoreFromDisk()

        val broken = engine.snapshots.value.first { it.fileName == "broken.zip" }
        assertEquals(DownloadPhase.FAILED, broken.state)
        assertTrue(broken.error!!.contains("控制文件损坏"))
        // 删除可清理占位（控制文件 + 占位行一并移除）
        assertTrue(engine.delete(broken.taskId))
        assertTrue(engine.snapshots.value.none { it.fileName == "broken.zip" })
    }

    @Test
    fun `冷启后完成任务从控制文件重建且不再自动续跑`() {
        val dir = tmp.newFolder()
        val data = ByteArray(300 * 1024) { (it % 251).toByte() }
        val engine1 = newEngine(FakeTransport(data), dir)
        val snapshot = engine1.submit(DownloaderEngine.TaskSpec("https://example.com/pkg.bin"))
        val done = awaitSettled(engine1, snapshot.taskId)
        assertEquals(DownloadPhase.COMPLETED, done.state)

        // 新引擎实例（冷启）扫描同一目录：COMPLETED 落座、不自动续跑
        val engine2 = newEngine(FakeTransport(data), dir)
        engine2.restoreFromDisk()
        val restored = engine2.snapshots.value.first { it.taskId == snapshot.taskId }
        assertEquals(DownloadPhase.COMPLETED, restored.state)
        assertEquals(VerifyState.SELF_CONSISTENT, restored.verifyState)
        assertEquals(
            sha256(data),
            ControlFileStore.load(ControlFileStore.controlFile(dir, restored.fileName)).wholeFileSha256,
        )
        assertNotNull(engine2.completedFile(snapshot.taskId))
    }

    @Test
    fun `数据文件缺失的任务冷启降级全量重下`() {
        val dir = tmp.newFolder()
        val data = ByteArray(1024 * 1024) { (it % 241).toByte() }
        val transport = GatedTransport(data, firstBytes = 100 * 1024)
        val engine1 = newEngine(transport, dir, threads = 1)
        val snapshot = engine1.submit(DownloaderEngine.TaskSpec("https://example.com/big.bin"))
        awaitProgress(engine1, snapshot.taskId, 100 * 1024)
        engine1.cancel(snapshot.taskId)
        val canceled = awaitSettled(engine1, snapshot.taskId)
        assertEquals(DownloadPhase.CANCELED, canceled.state)

        // 人为删除 .part → 冷启后任务保留但块表清零 + degraded 告警（FR-004）
        ControlFileStore.partFile(dir, canceled.fileName).delete()

        val engine2 = newEngine(FakeTransport(data), dir)
        engine2.restoreFromDisk()
        val restored = engine2.snapshots.value.first { it.taskId == snapshot.taskId }
        assertEquals(DownloadPhase.PAUSED, restored.state)
        assertTrue(restored.degraded)
        assertEquals(0, restored.chunksDone)
    }

    // ── AC-007/008：强校验失败不改名不删 part ─────────────────────────

    @Test
    fun `强校验清单不符时任务失败且不改名`() {
        val dir = tmp.newFolder()
        val data = ByteArray(300 * 1024) { (it % 251).toByte() } // 2 块
        val wrongSha = List(2) { "0".repeat(64) }
        val engine = newEngine(FakeTransport(data), dir, threads = 1)
        val snapshot = engine.submit(
            DownloaderEngine.TaskSpec(
                url = "https://example.com/pkg.bin",
                chunkSha256s = wrongSha,
            ),
        )
        val failed = awaitSettled(engine, snapshot.taskId)

        assertEquals(DownloadPhase.FAILED, failed.state)
        assertNotNull("SHA 清单对齐但值不符 → 拒收", failed.error)
        assertFalse("不改名", ControlFileStore.finalFile(dir, failed.fileName).exists())
        assertTrue("不删 .part", ControlFileStore.partFile(dir, failed.fileName).exists())
    }

    @Test
    fun `SHA 清单与块边界不符时任务失败不落产物`() {
        val dir = tmp.newFolder()
        val engine = newEngine(FakeTransport(ByteArray(10)), dir)
        // 99 条清单对 1 块 → 探测落位时 fail-closed 拒收
        val snapshot = engine.submit(
            DownloaderEngine.TaskSpec(
                url = "https://example.com/pkg.bin",
                chunkSha256s = List(99) { "x" },
            ),
        )
        val failed = awaitSettled(engine, snapshot.taskId)
        assertEquals(DownloadPhase.FAILED, failed.state)
        assertTrue(failed.error!!.contains("清单"))
    }

    // ── AC-010：快照口径 ──────────────────────────────────────────────

    @Test
    fun `快照 seq 单调递增且终态速度归零`() {
        val dir = tmp.newFolder()
        val data = ByteArray(300 * 1024) { (it % 251).toByte() }
        val engine = newEngine(FakeTransport(data), dir)
        val snapshot = engine.submit(DownloaderEngine.TaskSpec("https://example.com/pkg.bin"))
        val done = awaitSettled(engine, snapshot.taskId)

        assertTrue("seq 随事件推进", done.seq >= snapshot.seq)
        assertEquals("终态速度归零", 0L, done.speedBps)
        assertEquals(data.size.toLong(), done.receivedBytes)
        assertTrue(done.sources.all { !it.dead })
    }
}
