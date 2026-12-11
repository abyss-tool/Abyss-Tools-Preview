package com.abyss.tools.core.common.background

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * N-BG-009 FR-015/016/017 · 扫描模型与索引契约单测
 * （指纹 / 去重合并 / 增量命中 / TTL / 序列化 fail-closed / 坏行跳过）。
 */
class MpkgScanModelsTest {

    private fun item(
        uri: String = "content://media/external/file/1",
        name: String = "3422426571.mpkg",
        size: Long = 9495134,
        mtime: Long = 1765000000000,
        fp: String = "fp-a",
        container: String = "PKGM",
        label: String? = "PKGM0019",
        channels: List<String> = listOf("MEDIASTORE"),
        verdict: String = MpkgScanVerdict.VALID.name,
        readable: Boolean = true,
        entryCount: Int? = null,
        needsFullDecode: Boolean = false,
    ) = MpkgScanItem(
        uri = uri,
        displayName = name,
        sizeBytes = size,
        lastModifiedMs = mtime,
        fingerprint = fp,
        container = container,
        containerLabel = label,
        entryCount = entryCount,
        sourceChannels = channels,
        verdict = verdict,
        readable = readable,
        needsFullDecode = needsFullDecode,
    )

    // ── 指纹 ─────────────────────────────────────────────────────────

    @Test
    fun `指纹确定且随头与大小变化`() {
        val head = ByteArray(32) { it.toByte() }
        val a = MpkgScanIndex.fingerprint(head, 100)
        assertEquals(a, MpkgScanIndex.fingerprint(head.copyOf(), 100))
        assertFalse(a == MpkgScanIndex.fingerprint(head, 101))
        val otherHead = head.copyOf().also { it[0] = 1 }
        assertFalse(a == MpkgScanIndex.fingerprint(otherHead, 100))
        assertEquals(64, a.length)
    }

    // ── 去重合并（FR-015）────────────────────────────────────────────

    @Test
    fun `同指纹跨通道去重并合并来源徽标`() {
        val a = item(uri = "content://media/external/file/9", channels = listOf("MEDIASTORE"))
        val b = item(
            uri = "content://com.android.providers/downloads/42",
            channels = listOf("TREE"),
        )
        val (merged, truncated) = MpkgScanIndex.merge(listOf(a, b))
        assertFalse(truncated)
        assertEquals(1, merged.size)
        assertEquals(setOf("MEDIASTORE", "TREE"), merged[0].sourceChannels.toSet())
        // 保留首个可读条目的 uri（不猜）。
        assertEquals(a.uri, merged[0].uri)
    }

    @Test
    fun `NEED_AUTH 条目按 uri 双键去重`() {
        val a = item(
            fp = "",
            container = MpkgContainerKind.NONE.name,
            label = null,
            verdict = MpkgScanVerdict.NEED_AUTH.name,
            readable = false,
            channels = listOf("MEDIASTORE"),
        )
        val b = a.copy(sourceChannels = listOf("TREE"))
        val (merged, _) = MpkgScanIndex.merge(listOf(a, b))
        assertEquals(1, merged.size)
        assertEquals(2, merged[0].sourceChannels.size)
    }

    @Test
    fun `结果超限截断并标记 truncated`() {
        val many = (1..10).map { item(uri = "u$it", fp = "fp$it") }
        val (merged, truncated) = MpkgScanIndex.merge(many, limit = 3)
        assertTrue(truncated)
        assertEquals(3, merged.size)
    }

    // ── 增量缓存（FR-016）────────────────────────────────────────────

    @Test
    fun `三元组未变命中缓存`() {
        val prev = listOf(item(uri = "u", size = 1, mtime = 2))
        assertNotNull(MpkgScanIndex.cacheHit(prev, "u", 1, 2))
    }

    @Test
    fun `size 或 mtime 变化不命中（须重探）`() {
        val prev = listOf(item(uri = "u", size = 1, mtime = 2))
        assertNull(MpkgScanIndex.cacheHit(prev, "u", 9, 2))
        assertNull(MpkgScanIndex.cacheHit(prev, "u", 1, 9))
        assertNull(MpkgScanIndex.cacheHit(prev, "other", 1, 2))
    }

    // ── TTL ──────────────────────────────────────────────────────────

    @Test
    fun `7 天 TTL 边界`() {
        val now = 1_767_225_600_000
        assertFalse(MpkgScanIndex.isExpired(now - 6L * 24 * 3600 * 1000, now))
        assertTrue(MpkgScanIndex.isExpired(now - 8L * 24 * 3600 * 1000, now))
    }

    // ── 序列化 fail-closed（FR-016 / §5.4 校验行）──────────────────

    @Test
    fun `索引往返无损`() {
        val data = MpkgScanIndex.IndexData(
            generatedAt = 1765123200000,
            items = listOf(item(), item(uri = "u2", fp = "fp-b", channels = listOf("TREE"))),
        )
        val back = MpkgScanIndex.deserialize(MpkgScanIndex.serialize(data))
        assertNotNull(back)
        assertEquals(2, back!!.items.size)
        assertEquals("PKGM0019", back.items[0].containerLabel)
        assertEquals("abyss-mpkg-scan-v1", back.schema)
    }

    @Test
    fun `schema 不符整份丢弃`() {
        assertNull(
            MpkgScanIndex.deserialize("""{"schema":"other-v1","generatedAt":1,"items":[]}"""),
        )
    }

    @Test
    fun `坏 JSON 与缺字段整份丢弃`() {
        assertNull(MpkgScanIndex.deserialize("not json at all"))
        assertNull(MpkgScanIndex.deserialize("""{"schema":"abyss-mpkg-scan-v1"}"""))
        assertNull(
            MpkgScanIndex.deserialize(
                """{"schema":"abyss-mpkg-scan-v1","generatedAt":"abc","items":[]}""",
            ),
        )
    }

    @Test
    fun `坏行跳过不整文件丢弃`() {
        val raw = """
            {"schema":"abyss-mpkg-scan-v1","generatedAt":100,"ttlDays":7,
             "items":[
               {"uri":"u1","displayName":"a.mpkg","sizeBytes":1,"lastModifiedMs":2,
                "fingerprint":"f1","container":"PKGM"},
               {"uri":"u2","displayName":"bad","sizeBytes":"not-a-long","lastModifiedMs":2},
               {"displayName":"missing-uri"}
             ]}
        """.trimIndent()
        val back = MpkgScanIndex.deserialize(raw)
        assertNotNull(back)
        assertEquals(1, back!!.items.size)
        assertEquals("u1", back.items[0].uri)
    }

    @Test
    fun `NEED_AUTH 与 PENDING 判定可往返`() {
        val pending = item(
            verdict = MpkgScanVerdict.PENDING.name,
            needsFullDecode = true,
            entryCount = null,
        )
        val needAuth = item(
            fp = "",
            container = MpkgContainerKind.NONE.name,
            label = null,
            verdict = MpkgScanVerdict.NEED_AUTH.name,
            readable = false,
        )
        val data = MpkgScanIndex.IndexData(generatedAt = 1, items = listOf(pending, needAuth))
        val back = MpkgScanIndex.deserialize(MpkgScanIndex.serialize(data))
        assertEquals(2, back!!.items.size)
        assertTrue(back.items[0].needsFullDecode)
        assertFalse(back.items[1].readable)
    }
}
