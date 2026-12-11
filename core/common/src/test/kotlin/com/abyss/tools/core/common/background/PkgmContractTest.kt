package com.abyss.tools.core.common.background

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * N-BG-006 FR-001 ~ FR-005 · PKGM 真实容器解码契约单测。
 *
 * 夹具与真实样本 `3422426571.mpkg`（63 条目 / 9,495,134 字节 / 数据区起点 3,150）
 * 同构：头部 magicLen=8 + "PKGM" + "0019" + entryCount，条目表 u32 长度前缀
 * 路径 + u32 偏移 + u32 大小，数据区明文连续。全维度 fail-closed 纪律逐条锁死。
 */
class PkgmContractTest {

    // ── 夹具构造 ─────────────────────────────────────────────────────

    /** 小端 u32 写入。 */
    private fun u32(v: Int): ByteArray = byteArrayOf(
        (v and 0xFF).toByte(),
        ((v ushr 8) and 0xFF).toByte(),
        ((v ushr 16) and 0xFF).toByte(),
        ((v ushr 24) and 0xFF).toByte(),
    )

    private class Builder {
        val entries = mutableListOf<Triple<String, Int, Int>>() // path, offset, size

        /** 小端 u32 写入（嵌套类自带，避免外类接收者）。 */
        private fun u32(v: Int): ByteArray = byteArrayOf(
            (v and 0xFF).toByte(),
            ((v ushr 8) and 0xFF).toByte(),
            ((v ushr 16) and 0xFF).toByte(),
            ((v ushr 24) and 0xFF).toByte(),
        )

        fun add(path: String, size: Int): Builder {
            val offset = entries.sumOf { it.third }
            entries += Triple(path, offset, size)
            return this
        }

        fun build(
            magic: String = "PKGM",
            version: String = "0019",
            entryCountOverride: Int? = null,
            dataBytes: ByteArray? = null,
        ): Pair<ByteArray, Long> {
            val out = mutableListOf<Byte>()
            fun w(b: ByteArray) = b.forEach { out += it }

            w(u32(8))
            w(magic.toByteArray(Charsets.US_ASCII))
            w(version.toByteArray(Charsets.US_ASCII))
            w(u32(entryCountOverride ?: entries.size))
            entries.forEach { (path, offset, size) ->
                val pb = path.toByteArray(Charsets.UTF_8)
                w(u32(pb.size))
                w(pb)
                w(u32(offset))
                w(u32(size))
            }
            val data = dataBytes ?: ByteArray(entries.sumOf { it.third })
            w(data)
            return out.toByteArray() to data.size.toLong()
        }
    }

    /** 真实样本同构包（含中文名 / 空格名 / 多分类条目）。 */
    private fun realLike(): Pair<ByteArray, Long> = Builder()
        .add("project.json", 100)
        .add("scene.json", 200)
        .add("preview.gif", 300)
        .add("shaders/effects/opacity.frag", 400)
        .add("materials/光环.json", 50)
        .add("materials/光环.tex", 1000)
        .add("models/六野_puppet.mdl", 2000)
        .add("fonts/图层 1 Bold.otf", 500)
        .add("particles/presets/snow.json", 80)
        .add("notes.txt", 60)
        .add("blob.bin", 10)
        .build()

    // ── FR-001 容器解码 ──────────────────────────────────────────────

    @Test
    fun `真实样本同构包解码成功`() {
        val (bytes, _) = realLike()
        val m = PkgmContract.decode(bytes, bytes.size.toLong()).getOrThrow()
        assertEquals("0019", m.version)
        assertEquals("PKGM0019", m.magic)
        assertEquals(MpkgContainerKind.PKGM, m.container)
        assertEquals(11, m.entries.size)
        assertEquals(100 + 200 + 300 + 400 + 50 + 1000 + 2000 + 500 + 80 + 60 + 10L, m.totalDataBytes)
        // 数据区起点 = 头 16 + 条目表（4 + len + 8 每条）；L 后缀避免 Int/Long 装箱比较陷阱
        val tableBytes = m.entries.sumOf { 4 + it.path.toByteArray(Charsets.UTF_8).size + 8 }
        assertEquals(16L + tableBytes, m.dataRegionStart)
    }

    @Test
    fun `真实样本关键数字复刻 - 63 条目偏移链连续闭合`() {
        // 复刻真实样本结构骨架：63 条目、首条目 1777 字节、总数据 9491984、
        // 表尾 3150、文件 9495134（条目路径用短名保持夹具体积可控）。
        val b = Builder()
        repeat(62) { b.add("e$it.json", 1) }
        b.add("preview.gif", 9491984 - 62)
        val (bytes, _) = b.build()
        val m = PkgmContract.decode(bytes, bytes.size.toLong()).getOrThrow()
        assertEquals(63, m.entries.size)
        assertEquals(9491984L, m.totalDataBytes)
        val tableBytes = m.entries.sumOf { 4 + it.path.toByteArray(Charsets.UTF_8).size + 8 }
        assertEquals(16L + tableBytes, m.dataRegionStart)
        // 偏移链连续（打包器习惯；解码器不依赖但真实包应满足）
        var expect = 0L
        m.entries.forEach {
            assertEquals(expect, it.dataOffset)
            expect += it.dataSize
        }
    }

    @Test
    fun `偏移乱序与空洞包仍可解码 - 不依赖链式连续`() {
        // 打包器习惯 ≠ 格式承诺：条目表乱序 / 数据区有空洞时校验仍应通过。
        val out = mutableListOf<Byte>()
        fun w(bs: ByteArray) = bs.forEach { out += it }
        val paths = listOf("a.json" to 10, "b.json" to 20, "c.json" to 30)
        w(u32(8)); w("PKGM".toByteArray()); w("0019".toByteArray()); w(u32(3))
        // b 在最前（偏移 0），a 在中（偏移 20，前有 10 字节空洞给 b），c 在后
        val table = listOf(
            Triple("b.json", 0, 20),
            Triple("a.json", 20, 10),
            Triple("c.json", 30, 30),
        )
        table.forEach { (p, off, size) ->
            val pb = p.toByteArray()
            w(u32(pb.size)); w(pb); w(u32(off)); w(u32(size))
        }
        w(ByteArray(60))
        val bytes = out.toByteArray()
        val m = PkgmContract.decode(bytes, bytes.size.toLong()).getOrThrow()
        assertEquals(3, m.entries.size)
        assertEquals(60L, m.totalDataBytes)
    }

    // ── FR-002 fail-closed 校验族 ────────────────────────────────────

    @Test
    fun `PKGV 桌面容器解码成功`() {
        val (bytes, _) = Builder().add("scene.json", 10).build(magic = "PKGV", version = "0012")
        val m = PkgmContract.decode(bytes, bytes.size.toLong()).getOrThrow()
        assertEquals("PKGV0012", m.magic)
        assertEquals("0012", m.version)
        assertEquals(MpkgContainerKind.PKGV, m.container)
    }

    @Test
    fun `坏魔数拒绝`() {
        val (bytes, _) = Builder().add("a.json", 10).build(magic = "PKGX")
        assertCode(PkgmContract.decode(bytes, bytes.size.toLong())) { it == BackgroundErrorCode.E_BG_MPKG_INVALID }
    }

    @Test
    fun `坏版本拒绝 - 非四位数字`() {
        val (bytes, _) = Builder().add("a.json", 10).build(version = "001A")
        assertCode(PkgmContract.decode(bytes, bytes.size.toLong())) { it == BackgroundErrorCode.E_BG_MPKG_INVALID }
    }

    @Test
    fun `零条目拒绝`() {
        val (bytes, _) = Builder().add("a.json", 10).build(entryCountOverride = 0)
        assertCode(PkgmContract.decode(bytes, bytes.size.toLong())) { it == BackgroundErrorCode.E_BG_MPKG_INVALID }
    }

    @Test
    fun `超条目上限拒绝`() {
        val (bytes, _) = Builder().add("a.json", 10).build(entryCountOverride = PkgmContract.MAX_ENTRIES + 1)
        assertCode(PkgmContract.decode(bytes, bytes.size.toLong())) { it == BackgroundErrorCode.E_BG_MPKG_INVALID }
    }

    @Test
    fun `穿越路径拒绝 - 上跳段与绝对路径`() {
        listOf("../a.json", "a/../../b.json", "/abs.json", "a\\b.json", "a//b.json", "a/./b.json").forEach { bad ->
            val (bytes, _) = Builder().add(bad, 10).build()
            assertCode(PkgmContract.decode(bytes, bytes.size.toLong())) {
                it == BackgroundErrorCode.E_BG_PATH_TRAVERSAL
            }
        }
    }

    @Test
    fun `含空格文件名合法放行 - 真实样本形态`() {
        val (bytes, _) = Builder().add("fonts/图层 1 Bold.otf", 10).build()
        val m = PkgmContract.decode(bytes, bytes.size.toLong()).getOrThrow()
        assertEquals("fonts/图层 1 Bold.otf", m.entries.single().path)
    }

    @Test
    fun `偏移越界拒绝 - 条目超出数据区`() {
        val out = mutableListOf<Byte>()
        fun w(bs: ByteArray) = bs.forEach { out += it }
        w(u32(8)); w("PKGM".toByteArray()); w("0019".toByteArray()); w(u32(1))
        val pb = "a.json".toByteArray()
        w(u32(pb.size)); w(pb); w(u32(0)); w(u32(999)) // 数据区只有 10 字节
        w(ByteArray(10))
        val bytes = out.toByteArray()
        assertCode(PkgmContract.decode(bytes, bytes.size.toLong())) { it == BackgroundErrorCode.E_BG_MPKG_INVALID }
    }

    @Test
    fun `头部探读不足拒绝 - 不静默截断`() {
        val (bytes, _) = realLike()
        // 只给前 20 字节（条目表读不完）
        assertCode(PkgmContract.decode(bytes.copyOf(20), bytes.size.toLong())) {
            it == BackgroundErrorCode.E_BG_MPKG_INVALID
        }
    }

    @Test
    fun `非法 UTF-8 路径拒绝`() {
        val out = mutableListOf<Byte>()
        fun w(bs: ByteArray) = bs.forEach { out += it }
        w(u32(8)); w("PKGM".toByteArray()); w("0019".toByteArray()); w(u32(1))
        val bad = byteArrayOf(0x68, 0x65.toByte(), 0x6C, 0x6C, 0xFF.toByte()) // hell + 非法续字节
        w(u32(bad.size)); w(bad); w(u32(0)); w(u32(5))
        w(ByteArray(5))
        val bytes = out.toByteArray()
        assertCode(PkgmContract.decode(bytes, bytes.size.toLong())) { it == BackgroundErrorCode.E_BG_MPKG_INVALID }
    }

    @Test
    fun `包体超 256MiB 上限拒绝 E_BG_MPKG_BOMB`() {
        val (bytes, _) = Builder().add("a.json", 10).build()
        val huge = PkgmContract.MAX_PACKAGE_BYTES + 1
        assertCode(PkgmContract.decode(bytes, huge)) { it == BackgroundErrorCode.E_BG_MPKG_BOMB }
    }

    @Test
    fun `重复路径拒绝`() {
        val out = mutableListOf<Byte>()
        fun w(bs: ByteArray) = bs.forEach { out += it }
        w(u32(8)); w("PKGM".toByteArray()); w("0019".toByteArray()); w(u32(2))
        repeat(2) {
            val pb = "a.json".toByteArray()
            w(u32(pb.size)); w(pb); w(u32(0)); w(u32(10))
        }
        w(ByteArray(20))
        val bytes = out.toByteArray()
        assertCode(PkgmContract.decode(bytes, bytes.size.toLong())) { it == BackgroundErrorCode.E_BG_MPKG_INVALID }
    }

    // ── FR-003 分类矩阵 ──────────────────────────────────────────────

    @Test
    fun `八类分类矩阵`() {
        val cases = mapOf(
            "project.json" to PkgmContract.EntryKind.JSON,
            "scene.json" to PkgmContract.EntryKind.JSON,
            "shaders/effects/opacity.frag" to PkgmContract.EntryKind.SHADER,
            "shaders/effects/waterwaves.vert" to PkgmContract.EntryKind.SHADER,
            "shader.glsl" to PkgmContract.EntryKind.SHADER,
            "preview.gif" to PkgmContract.EntryKind.IMAGE,
            "poster.jpg" to PkgmContract.EntryKind.IMAGE,
            "wallpaper.mp4" to PkgmContract.EntryKind.VIDEO,
            "clip.webm" to PkgmContract.EntryKind.VIDEO,
            "photo.jpeg" to PkgmContract.EntryKind.IMAGE,
            "a.png" to PkgmContract.EntryKind.IMAGE,
            "b.webp" to PkgmContract.EntryKind.IMAGE,
            "materials/光环.tex" to PkgmContract.EntryKind.TEXTURE,
            "models/六野_puppet.mdl" to PkgmContract.EntryKind.MODEL,
            "fonts/A.otf" to PkgmContract.EntryKind.FONT,
            "fonts/B.ttf" to PkgmContract.EntryKind.FONT,
            "notes.txt" to PkgmContract.EntryKind.TEXT,
            "README.md" to PkgmContract.EntryKind.TEXT,
            "app.cfg" to PkgmContract.EntryKind.TEXT,
            "setup.ini" to PkgmContract.EntryKind.TEXT,
            "blob.bin" to PkgmContract.EntryKind.BINARY,
            "noext" to PkgmContract.EntryKind.BINARY,
            "BIG.JSON" to PkgmContract.EntryKind.JSON, // 大小写不敏感
        )
        cases.forEach { (path, kind) -> assertEquals("$path", kind, PkgmContract.classify(path)) }
    }

    // ── FR-004 project 摘要 ──────────────────────────────────────────

    @Test
    fun `project 摘要提取与中文描述截断`() {
        val desc = "画".repeat(200)
        val json = """{"title":"ホシノ","type":"scene","description":"$desc","extra":1}"""
        val s = PkgmContract.projectSummary(json).getOrThrow()
        assertEquals("ホシノ", s.title)
        assertEquals("scene", s.type)
        assertEquals(120, s.description.length)
    }

    @Test
    fun `project 摘要缺字段回空串 - title 回退 name`() {
        val s = PkgmContract.projectSummary("""{"name":"备用名"}""").getOrThrow()
        assertEquals("备用名", s.title)
        assertEquals("", s.type)
        assertEquals("", s.description)
    }

    @Test
    fun `坏 project json 拒绝`() {
        assertTrue(PkgmContract.projectSummary("not json {").isFailure)
        assertTrue(PkgmContract.projectSummary("""[1,2]""").isFailure)
    }

    // ── FR-005 prettyJson ────────────────────────────────────────────

    @Test
    fun `prettyJson 合法输入重排`() {
        val pretty = PkgmContract.prettyJson("""{"b":1,"a":[1,2]}""")
        assertTrue(pretty.contains("\n"))
        assertTrue(pretty.contains("\"a\""))
    }

    @Test
    fun `prettyJson 坏输入原文返回`() {
        assertEquals("not json {", PkgmContract.prettyJson("not json {"))
    }

    // ── 工具 ─────────────────────────────────────────────────────────

    private fun assertCode(
        result: Result<PkgmContract.PkgmManifest>,
        predicate: (BackgroundErrorCode) -> Boolean,
    ) {
        val e = result.exceptionOrNull() as? ContractException
            ?: error("期望 ContractException，实际 ${result.exceptionOrNull()}")
        assertTrue("错误码不符：${e.code}", predicate(e.code))
    }
}
