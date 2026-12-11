package com.abyss.tools.core.common.background

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * N-BG-007 FR-003/FR-004 · 魔数决策表单测（§10.1 魔数族 + 拒绝族）。
 *
 * 判定优先级 = 魔数 > 扩展名 > 声明 MIME（D-1）；冲突与未知 fail-closed
 * 并给人话分类；zip 场景探测（zipHasSceneJson）只看条目名。
 */
class BackgroundFileSignatureTest {

    // ── 夹具构造 ──────────────────────────────────────────────

    /** 十六进制字节串 → ByteArray（决策表用例的可读形态）。 */
    private fun head(hex: String): ByteArray =
        hex.split("-").map { it.toInt(16).toByte() }.toByteArray()

    private fun jpeg() = head("FF-D8-FF-E0")
    private fun png() = head("89-50-4E-47-0D-0A-1A-0A")
    private fun gif89a() = "GIF89a".toByteArray(Charsets.US_ASCII) + head("2C")
    private fun gif87a() = "GIF87a".toByteArray(Charsets.US_ASCII)

    /** RIFF 容器（WEBP；chunk 由调用方给）。 */
    private fun riff(chunk: String, flagsByte: Int? = null): ByteArray {
        val bytes = mutableListOf<Byte>()
        "RIFF".forEach { bytes.add(it.code.toByte()) }
        bytes.add(0x24) // size 占位
        bytes.add(0x00); bytes.add(0x00); bytes.add(0x00)
        "WEBP".forEach { bytes.add(it.code.toByte()) }
        chunk.forEach { bytes.add(it.code.toByte()) }
        // 填到 32 字节（VP8X flags 在 offset 20 = 12 + 8）。
        while (bytes.size < 32) {
            val fill = if (flagsByte != null && bytes.size == 20) {
                flagsByte.toByte()
            } else {
                0x00.toByte()
            }
            bytes.add(fill)
        }
        return bytes.toByteArray()
    }

    /** ISO-BMFF（ftyp + major brand）。 */
    private fun ftyp(brand: String): ByteArray {
        val out = ByteArray(32)
        "ftyp".toByteArray(Charsets.US_ASCII).copyInto(out, 4)
        brand.toByteArray(Charsets.US_ASCII).copyInto(out, 8)
        return out
    }

    private fun webm() = head("1A-45-DF-A3")
    private fun zipLocal() = head("50-4B-03-04")
    private fun zipEocd() = head("50-4B-05-06")
    private fun zipSpanned() = head("50-4B-07-08")

    private fun sniff(
        head: ByteArray,
        name: String? = null,
        declared: String? = null,
        zipHasScene: Boolean = false,
    ) = BackgroundFileSignature.sniff(head, name, declared, zipHasScene)

    // ── 魔数决策表（≥20 组：9 类 × 名称 / MIME 交叉）────────────

    @Test
    fun `九类魔数全部命中且归一正确`() {
        val cases = listOf(
            Triple(jpeg(), "image/jpeg", "IMAGE"),
            Triple(png(), "image/png", "IMAGE"),
            Triple(riff("VP8 "), "image/webp", "IMAGE"),
            Triple(riff("VP8X", flagsByte = 0x02), "image/webp", "ANIMATED_IMAGE"),
            Triple(gif89a(), "image/gif", "ANIMATED_IMAGE"),
            Triple(gif87a(), "image/gif", "ANIMATED_IMAGE"),
            Triple(ftyp("heic"), "image/heif", "IMAGE"),
            Triple(ftyp("mif1"), "image/heif", "IMAGE"),
            Triple(ftyp("isom"), "video/mp4", "VIDEO"),
            Triple(ftyp("mp42"), "video/mp4", "VIDEO"),
            Triple(webm(), "video/webm", "VIDEO"),
        )
        cases.forEach { (head, mime, kind) ->
            val r = sniff(head)
            assertEquals("mime 应命中：$mime", BackgroundFileSignature.SourceKind.MEDIA, r.kind)
            assertEquals(mime, r.mime)
            assertEquals(kind, r.assetKind)
            assertNull(r.reason)
            assertFalse(r.extCandidate)
        }
    }

    @Test
    fun `魔数权威_扩展名与声明 MIME 错配不改变结论`() {
        // 内容 PNG + 扩展名 .mp4 + 声明 video/mp4 → 仍 PNG（D-1）。
        val r = sniff(png(), name = "wallpaper.mp4", declared = "video/mp4")
        assertEquals(BackgroundFileSignature.SourceKind.MEDIA, r.kind)
        assertEquals("image/png", r.mime)
        assertEquals("png", r.ext)

        // 内容 MP4 + 声明 image/png → 仍 MP4。
        val r2 = sniff(ftyp("isom"), name = "poster.png", declared = "image/png")
        assertEquals("video/mp4", r2.mime)
        assertEquals("mp4", r2.ext)
    }

    @Test
    fun `OEM 声明泛型 MIME 不再拦掉合法文件（R-01_R-02）`() {
        // GIF 声明成 image/* / octet-stream：魔数放行。
        listOf("image/*", "application/octet-stream", null).forEach { declared ->
            val r = sniff(gif89a(), name = null, declared = declared)
            assertEquals(BackgroundFileSignature.SourceKind.MEDIA, r.kind)
            assertEquals("image/gif", r.mime)
        }
        // MP4 声明成 x-matroska：魔数放行。
        val r = sniff(ftyp("isom"), declared = "video/x-matroska")
        assertEquals("video/mp4", r.mime)
    }

    @Test
    fun `扩展名二次候选须解码探测确认（extCandidate 标记）`() {
        // 魔数不命中 + 媒体扩展名 → MEDIA 候选（extCandidate = true）。
        val mp4 = sniff(head("00-11-22-33"), name = "clip.mp4")
        assertEquals(BackgroundFileSignature.SourceKind.MEDIA, mp4.kind)
        assertEquals("video/mp4", mp4.mime)
        assertTrue(mp4.extCandidate)

        val jpg = sniff(head("DE-AD-BE-EF"), name = "photo.jpeg")
        assertEquals("image/jpeg", jpg.mime)
        assertTrue(jpg.extCandidate)
    }

    // ── 拒绝族（fail-closed + 人话分类）─────────────────────────

    @Test
    fun `空文件直接拒绝不落入扩展名猜测`() {
        val r = sniff(ByteArray(0), name = "a.jpg", declared = "image/jpeg")
        assertEquals(BackgroundFileSignature.SourceKind.REJECTED, r.kind)
        assertEquals(BackgroundFileSignature.REASON_UNKNOWN, r.reason)
    }

    @Test
    fun `未知魔数且无媒体扩展名拒绝`() {
        val r = sniff(head("00-11-22-33"), name = "notes.txt")
        assertEquals(BackgroundFileSignature.SourceKind.REJECTED, r.kind)
        assertEquals(BackgroundFileSignature.REASON_UNKNOWN, r.reason)
    }

    @Test
    fun `声明 MIME 永不单独放行（R-02 核心断言）`() {
        val r = sniff(head("00-11-22-33"), name = null, declared = "image/gif")
        assertEquals(BackgroundFileSignature.SourceKind.REJECTED, r.kind)
    }

    @Test
    fun `无扩展名 MPKG 后缀非 zip 拒绝`() {
        // 名为 .mpkg 但内容不是 zip → 认不出（内容权威，不进解包链）。
        val r = sniff(head("00-11-22-33"), name = "scene.mpkg")
        assertEquals(BackgroundFileSignature.SourceKind.REJECTED, r.kind)
    }

    @Test
    fun `普通 zip 无 scene 拒绝为压缩包（不进解包链）`() {
        val r = sniff(zipLocal(), name = "pack.zip", declared = "application/zip")
        assertEquals(BackgroundFileSignature.SourceKind.REJECTED, r.kind)
        assertEquals(BackgroundFileSignature.REASON_PLAIN_ZIP, r.reason)
    }

    @Test
    fun `APK 是 zip 但无 scene 同样拒绝`() {
        // APK = zip 容器 + classes.dex 等条目 → zipHasSceneJson 为 false。
        val r = sniff(zipLocal(), zipHasScene = false)
        assertEquals(BackgroundFileSignature.SourceKind.REJECTED, r.kind)
        assertEquals(BackgroundFileSignature.REASON_PLAIN_ZIP, r.reason)
    }

    @Test
    fun `空 zip 与分卷 zip 拒绝（PK0506_PK0708）`() {
        listOf(zipEocd(), zipSpanned()).forEach { head ->
            val r = sniff(head, zipHasScene = true)
            assertEquals(BackgroundFileSignature.SourceKind.REJECTED, r.kind)
            assertEquals(BackgroundFileSignature.REASON_PLAIN_ZIP, r.reason)
        }
    }

    @Test
    fun `ZIP 加唯一 scene 判定为 MPKG（D-2）`() {
        val r = sniff(zipLocal(), zipHasScene = true)
        assertEquals(BackgroundFileSignature.SourceKind.MPKG, r.kind)
        assertNull(r.mime)
        assertNull(r.reason)
    }

    @Test
    fun `截断头不误判（短于魔数即未知）`() {
        val r = sniff("GI".toByteArray(Charsets.US_ASCII), name = "x.txt")
        assertEquals(BackgroundFileSignature.SourceKind.REJECTED, r.kind)
    }

    // ── zip 场景探测（zipHasSceneJson，只看条目名）───────────────

    @Test
    fun `唯一安全 scene_json 通过场景探测（含子目录）`() {
        assertTrue(
            BackgroundFileSignature.zipHasSceneJson(listOf("scene.json", "a.png")),
        )
        assertTrue(
            BackgroundFileSignature.zipHasSceneJson(listOf("scenes/scene.json", "media/bg.mp4")),
        )
    }

    @Test
    fun `双 scene 拒绝场景探测（fail-closed）`() {
        assertFalse(
            BackgroundFileSignature.zipHasSceneJson(
                listOf("scene.json", "meta/scene.json", "a.png"),
            ),
        )
    }

    @Test
    fun `穿越或不安全 scene 路径拒绝场景探测`() {
        listOf(
            "../scene.json",
            "/scene.json",
            "..\\scene.json",
            ".hidden/scene.json",
        ).forEach { name ->
            assertFalse("应拒绝：$name", BackgroundFileSignature.zipHasSceneJson(listOf(name)))
        }
    }

    @Test
    fun `无 scene 或同名变体不算场景`() {
        assertFalse(BackgroundFileSignature.zipHasSceneJson(emptyList()))
        assertFalse(BackgroundFileSignature.zipHasSceneJson(listOf("media/bg.mp4")))
        // basename 不是精确 scene.json → 不是场景条目。
        assertFalse(BackgroundFileSignature.zipHasSceneJson(listOf("scene.json.bak")))
        assertFalse(BackgroundFileSignature.zipHasSceneJson(listOf("my-scene.json")))
    }

    // ── N-BG-008 §8.1 · PKGM 一级签名决策表（FR-001~004 / 021）──────────

    /** 小端 u32 写入。 */
    private fun u32le(v: Int): ByteArray = byteArrayOf(
        (v and 0xFF).toByte(),
        ((v ushr 8) and 0xFF).toByte(),
        ((v ushr 16) and 0xFF).toByte(),
        ((v ushr 24) and 0xFF).toByte(),
    )

    /**
     * PKGM 头夹具（真实样本 `3422426571.mpkg` 同构：u32(8) + "PKGM" + 4 位
     * ASCII 版本 + u32 entryCount，补零到 32 字节 —— Stage-1 只需 head32）。
     */
    private fun pkgmHead(
        version: String = "0019",
        entryCount: Int = 63,
        family: String = "PKGM",
    ): ByteArray {
        val out = ByteArray(32)
        u32le(8).copyInto(out, 0)
        family.toByteArray(Charsets.US_ASCII).copyInto(out, 4)
        version.toByteArray(Charsets.US_ASCII).copyInto(out, 8)
        u32le(entryCount).copyInto(out, 12)
        return out
    }

    /** 宽 magicLen 夹具（版本区 = magicLen - 4 字节全数字；长度合法性归 Stage-2）。 */
    private fun pkgmHeadWide(magicLen: Int, entryCount: Int = 1): ByteArray {
        // 夹具安全纪律：数组宽度与版本区一律按合法域 [8,64] 夹紧 —— 非法
        // magicLen（0/4/7/65/超大 u32）在 isPkgmHeader 域判定即被拒、不触
        // 任何后续索引，夹具无需（也不得）为非法值构造真实宽度，杜绝夹具
        // 自身 OOM / Int 溢出（0x7FFFFFFF + 偏移会回绕成负下标）。
        val width = if (magicLen in 8..64) magicLen else 64
        val out = ByteArray(width + 12)
        u32le(magicLen).copyInto(out, 0)
        "PKGM".toByteArray(Charsets.US_ASCII).copyInto(out, 4)
        val versionLen = if (magicLen in 8..64) magicLen - 4 else 0
        "9".repeat(versionLen).toByteArray(Charsets.US_ASCII).copyInto(out, 8)
        if (4 + width + 4 <= out.size) {
            u32le(entryCount).copyInto(out, 4 + width)
        }
        return out
    }

    @Test
    fun `PKGM 一级签名命中真实样本形态`() {
        val r = sniff(pkgmHead(version = "0019", entryCount = 63), name = "3422426571.mpkg")
        assertEquals(BackgroundFileSignature.SourceKind.MPKG_PKGM, r.kind)
        assertTrue(r.needsStructuralProbe)
        assertEquals(MpkgContainerKind.PKGM, r.container)
        assertEquals("0019", r.containerVersion)
        assertNull(r.reason)
        assertFalse(r.extCandidate)
    }

    @Test
    fun `PKGM 外部版本 0014 与 0016 同样命中且只作展示`() {
        listOf("0014", "0016").forEach { v ->
            val r = sniff(pkgmHead(version = v))
            assertEquals(BackgroundFileSignature.SourceKind.MPKG_PKGM, r.kind)
            assertEquals(v, r.containerVersion)
        }
    }

    @Test
    fun `PKGM magicLen 域 9 至 64 一级签名均可命中`() {
        listOf(9, 12, 24, 64).forEach { len ->
            assertTrue("magicLen=$len 应命中", BackgroundFileSignature.isPkgmHeader(pkgmHeadWide(len)))
        }
        // magicLen=12 的 containerVersion 只取前 4 位（FR-021 展示口径）。
        val r = sniff(pkgmHeadWide(12))
        assertEquals("9999", r.containerVersion)
    }

    @Test
    fun `PKGM 声明 MIME 错配不改变结论（魔数权威）`() {
        listOf(
            "application/octet-stream", "application/zip",
            "image/png", "video/mp4", null,
        ).forEach { m ->
            val r = sniff(pkgmHead(), name = "wall.mpkg", declared = m)
            assertEquals(BackgroundFileSignature.SourceKind.MPKG_PKGM, r.kind)
        }
    }

    @Test
    fun `大写 MPKG 名称不影响 PKGM 判定（大小写不敏感）`() {
        val r = sniff(pkgmHead(), name = "WALLPAPER.MPKG")
        assertEquals(BackgroundFileSignature.SourceKind.MPKG_PKGM, r.kind)
    }

    // ── N-BG-008 §8.1 · PKGM 拒绝族（fail-closed + 防误判）──────────────

    @Test
    fun `坏 magicLen 域一级签名不命中（0_4_7_65_超大）`() {
        // 0 / 4 / 7 低于下限；65 / 0x7FFFFFFF 超上限。
        listOf(0, 4, 7, 65, 0x7FFFFFFF).forEach { len ->
            assertFalse(
                "magicLen=$len 不应命中",
                BackgroundFileSignature.isPkgmHeader(pkgmHeadWide(len)),
            )
        }
    }

    @Test
    fun `PKGV 桌面 scene_pkg 一级签名独立命中`() {
        val head = pkgmHead(version = "0012", family = "PKGV")
        assertFalse(BackgroundFileSignature.isPkgmHeader(head))
        assertTrue(BackgroundFileSignature.isPkgvHeader(head))
        val r = sniff(head, name = "scene.pkg")
        assertEquals(BackgroundFileSignature.SourceKind.MPKG_PKGV, r.kind)
        assertEquals(MpkgContainerKind.PKGV, r.container)
        assertEquals("0012", r.containerVersion)
        assertTrue(r.needsStructuralProbe)
    }

    @Test
    fun `坏魔数 PKGX 一级签名不命中`() {
        val head = pkgmHead(family = "PKGX")
        assertFalse(BackgroundFileSignature.isPkgmHeader(head))
        assertFalse(BackgroundFileSignature.isPkgvHeader(head))
        assertEquals(BackgroundFileSignature.SourceKind.REJECTED, sniff(head).kind)
    }

    @Test
    fun `版本含字母一级签名不命中`() {
        assertFalse(BackgroundFileSignature.isPkgmHeader(pkgmHead(version = "001A")))
    }

    @Test
    fun `头部截断不足 entryCount 字段不命中（8_12 字节）`() {
        val full = pkgmHead()
        listOf(8, 12).forEach { n ->
            assertFalse("$n 字节不应命中", BackgroundFileSignature.isPkgmHeader(full.copyOf(n)))
        }
        // 16 字节 = 4 + magicLen(8) + 4，恰能读到 entryCount → 命中（§5.2 公式）。
        assertTrue(BackgroundFileSignature.isPkgmHeader(full.copyOf(16)))
    }

    @Test
    fun `裸 MPKG 四字节不命中（Mojo 防误判 R-27）`() {
        val bare = "MPKG".toByteArray(Charsets.US_ASCII)
        assertFalse(BackgroundFileSignature.isPkgmHeader(bare))
        val r = sniff(bare, name = "mojoc.pkg")
        assertEquals(BackgroundFileSignature.SourceKind.REJECTED, r.kind)
        assertEquals(BackgroundFileSignature.REASON_UNKNOWN, r.reason)
    }

    @Test
    fun `PKGM 与 ZIP 家族头字节互不重叠（仲裁顺序不冲突）`() {
        // ZIP 本地头 `50 4B 03 04` 作为小端 u32 = 0x04034B50 > 64 → 不是合法
        // magicLen；PKGM 头前 4 字节是 `08 00 00 00` → 不是 PK 家族。
        assertEquals(BackgroundFileSignature.SourceKind.MPKG_PKGM, sniff(pkgmHead()).kind)
        assertEquals(BackgroundFileSignature.SourceKind.MPKG, sniff(zipLocal(), zipHasScene = true).kind)
        assertEquals(BackgroundFileSignature.SourceKind.REJECTED, sniff(zipLocal(), zipHasScene = false).kind)
    }

    // ── N-BG-008 §8.1 · 容器提示族（D-6：名字线索，绝不放行）────────────

    @Test
    fun `mpkg 名字加未知魔数回执文件类型不匹配`() {
        val r = sniff(head("00-11-22-33"), name = "notes.mpkg")
        assertEquals(BackgroundFileSignature.SourceKind.REJECTED, r.kind)
        assertEquals(BackgroundFileSignature.REASON_MISMATCH, r.reason)
        // 大小写不敏感（AC-005：大写 .MPKG）。
        val upper = sniff(head("00-11-22-33"), name = "WALLPAPER.MPKG")
        assertEquals(BackgroundFileSignature.REASON_MISMATCH, upper.reason)
    }

    @Test
    fun `内容 PNG 加 mpkg 名字仍按媒体归一（魔数权威 AC-005）`() {
        val r = sniff(png(), name = "scene.mpkg")
        assertEquals(BackgroundFileSignature.SourceKind.MEDIA, r.kind)
        assertEquals("image/png", r.mime)
        assertEquals(MpkgContainerKind.NONE, r.container)
    }

    @Test
    fun `无扩展名与 document 形态未知魔数按未知拒绝`() {
        assertEquals(
            BackgroundFileSignature.REASON_UNKNOWN,
            sniff(head("00-11-22-33"), name = "document:42").reason,
        )
        assertEquals(BackgroundFileSignature.REASON_UNKNOWN, sniff(head("00-11-22-33")).reason)
    }

    // ── N-BG-008 · container 归一与两阶段标记（D-1 / R-21）──────────────

    @Test
    fun `container 与 needsStructuralProbe 归一`() {
        assertEquals(MpkgContainerKind.NONE, sniff(jpeg()).container)
        assertEquals(MpkgContainerKind.NONE, sniff(head("00-11-22-33")).container)
        assertEquals(MpkgContainerKind.ZIP_SCENE, sniff(zipLocal(), zipHasScene = true).container)
        assertEquals(MpkgContainerKind.PKGM, sniff(pkgmHead()).container)
        assertEquals(
            MpkgContainerKind.PKGV,
            sniff(pkgmHead(version = "0012", family = "PKGV")).container,
        )
        // needsStructuralProbe 只对 PKG 候选为 true（R-21：一级命中 ≠ 放行）。
        assertTrue(sniff(pkgmHead()).needsStructuralProbe)
        assertFalse(sniff(zipLocal(), zipHasScene = true).needsStructuralProbe)
        assertFalse(sniff(jpeg()).needsStructuralProbe)
        assertFalse(sniff(head("00-11-22-33")).needsStructuralProbe)
    }

    @Test
    fun `PKG 一级命中不受 zipHasScene 参数影响（先于 ZIP 家族）`() {
        // 即便调用方误传 zipHasScene=true，PKG 头仍走对应容器分支。
        assertEquals(
            BackgroundFileSignature.SourceKind.MPKG_PKGM,
            sniff(pkgmHead(), zipHasScene = true).kind,
        )
        assertEquals(
            BackgroundFileSignature.SourceKind.MPKG_PKGV,
            sniff(pkgmHead(version = "0012", family = "PKGV"), zipHasScene = true).kind,
        )
    }
}
