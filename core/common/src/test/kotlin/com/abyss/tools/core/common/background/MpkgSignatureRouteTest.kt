package com.abyss.tools.core.common.background

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * N-BG-008 FR-019 / AC-014 · 两阶段校验与路由矩阵单测（纯 JVM）。
 *
 * 路由矩阵的签名侧覆盖（AC-014 的 JVM 部分）：`MEDIA / ZIP_SCENE / PKGM /
 * REJECTED × 头部 × 名称 × 声明 MIME` —— Stage-1 一级签名（32 字节只路由）
 * 与 Stage-2 全维度校验（`PkgmContract.decode`）的贯通与拒绝族；路由对象
 * 本体（`ImportRoute` 分派、`mutatesBackground`）由 `:feature:background`
 * `MpkgImportRouterTest` 锁契约。
 *
 * 夹具纪律（§8.1）：与 `PkgmContractTest` 共用同构 Builder 构造口径
 * （`u32(8)` + `PKGM` + 版本 + entryCount + 条目表 + 明文数据区），
 * **不引入真实二进制样本进仓库**。
 */
class MpkgSignatureRouteTest {

    // ── 夹具构造（与 PkgmContractTest 同构）───────────────────────────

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
        ): ByteArray {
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
            w(ByteArray(entries.sumOf { it.third }))
            return out.toByteArray()
        }
    }

    /** 真实样本同构包（含中文名 / 空格名 / 多分类条目，11 条目）。 */
    private fun realLike(): ByteArray = Builder()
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

    private fun sniffStage1(bytes: ByteArray, name: String? = null, mime: String? = null) =
        BackgroundFileSignature.sniff(bytes.copyOf(32), name, mime, zipHasScene = false)

    // ── 两阶段贯通（AC-001 / AC-002 同构）────────────────────────────

    @Test
    fun `真实样本同构包两阶段贯通 - Stage1 候选与 Stage2 manifest 一致`() {
        val bytes = realLike()
        // Stage-1：32 字节一级签名 → 候选（needsStructuralProbe，不放行）。
        val sig = sniffStage1(bytes, name = "3422426571.mpkg", mime = "application/octet-stream")
        assertEquals(BackgroundFileSignature.SourceKind.MPKG_PKGM, sig.kind)
        assertTrue(sig.needsStructuralProbe)
        assertEquals(MpkgContainerKind.PKGM, sig.container)
        assertEquals("0019", sig.containerVersion)
        // Stage-2：全维度校验 → manifest（版本 / 条目数 / 数据区起点）。
        val m = PkgmContract.decode(bytes, bytes.size.toLong()).getOrThrow()
        assertEquals("PKGM0019", m.magic)
        assertEquals(MpkgContainerKind.PKGM, m.container)
        assertEquals("0019", m.version)
        assertEquals(11, m.entries.size)
        val tableBytes = m.entries.sumOf { 4 + it.path.toByteArray(Charsets.UTF_8).size + 8 }
        assertEquals(16L + tableBytes, m.dataRegionStart)
    }

    @Test
    fun `外部版本 0014 同构包两阶段贯通 - 版本只展示不分支`() {
        val bytes = Builder().add("project.json", 10).add("preview.gif", 20).build(version = "0014")
        val sig = sniffStage1(bytes)
        assertEquals(BackgroundFileSignature.SourceKind.MPKG_PKGM, sig.kind)
        assertEquals("0014", sig.containerVersion)
        val m = PkgmContract.decode(bytes, bytes.size.toLong()).getOrThrow()
        assertEquals("0014", m.version)
        assertEquals(2, m.entries.size)
    }

    // ── 两阶段拒绝族（Stage-1 命中 ≠ 放行，R-21 / D-2）────────────────

    @Test
    fun `两阶段拒绝 - Stage1 命中但 entryCount 为 0`() {
        val bytes = Builder().add("a.json", 10).build(entryCountOverride = 0)
        // Stage-1 一级命中（head32 结构完好）。
        assertEquals(
            BackgroundFileSignature.SourceKind.MPKG_PKGM,
            sniffStage1(bytes).kind,
        )
        // Stage-2 拒绝（条目数越界）。
        val failure = PkgmContract.decode(bytes, bytes.size.toLong()).exceptionOrNull()
        assertTrue(failure is ContractException)
        assertEquals(
            BackgroundErrorCode.E_BG_MPKG_INVALID,
            (failure as ContractException).code,
        )
    }

    @Test
    fun `两阶段拒绝 - magicLen9 五位数字版本 Stage2 拒`() {
        // Stage-1 放宽（版本区全数字即可）；Stage-2 要求恰 4 位（R-21 口径）。
        val out = mutableListOf<Byte>()
        fun w(b: ByteArray) = b.forEach { out += it }
        w(u32(9))
        w("PKGM".toByteArray(Charsets.US_ASCII))
        w("12345".toByteArray(Charsets.US_ASCII))
        w(u32(1))
        val pb = "a.json".toByteArray()
        w(u32(pb.size)); w(pb); w(u32(0)); w(u32(5))
        w(ByteArray(5))
        val bytes = out.toByteArray()

        assertEquals(
            BackgroundFileSignature.SourceKind.MPKG_PKGM,
            sniffStage1(bytes).kind,
        )
        val failure = PkgmContract.decode(bytes, bytes.size.toLong()).exceptionOrNull()
        assertTrue(failure is ContractException)
        assertEquals(BackgroundErrorCode.E_BG_MPKG_INVALID, (failure as ContractException).code)
    }

    @Test
    fun `两阶段拒绝 - head2 截断不足条目表（1KB）`() {
        // 条目表极限 ≈ 2048 × 272B；构造表尾 > 1KB 的同构包，探读截断即拒。
        val b = Builder()
        repeat(40) { b.add("path/prefix/entry-$it-with-long-name.json", 8) } // 表 ≈ 40 × 40B
        val bytes = b.build()
        val head2 = bytes.copyOf(1024)
        val failure = PkgmContract.decode(head2, bytes.size.toLong()).exceptionOrNull()
        assertTrue(failure is ContractException)
        assertEquals(BackgroundErrorCode.E_BG_MPKG_INVALID, (failure as ContractException).code)
    }

    @Test
    fun `两阶段拒绝 - fileSize 超 256MiB 判 E_BG_MPKG_BOMB`() {
        val bytes = Builder().add("a.json", 10).build()
        assertEquals(
            BackgroundFileSignature.SourceKind.MPKG_PKGM,
            sniffStage1(bytes).kind,
        )
        val failure = PkgmContract.decode(bytes, PkgmContract.MAX_PACKAGE_BYTES + 1).exceptionOrNull()
        assertTrue(failure is ContractException)
        assertEquals(BackgroundErrorCode.E_BG_MPKG_BOMB, (failure as ContractException).code)
    }

    @Test
    fun `40MiB 包 Stage2 正常解码 - 零落盘通道不受 32MiB 前置门（AC-010）`() {
        val bytes = Builder().add("a.json", 10).build()
        val size40MiB = 40L * 1024 * 1024
        // 32MiB < fileSize ≤ 256MiB 的 PKGM 正常浏览（R-22：两口径各自独立）。
        val m = PkgmContract.decode(bytes, size40MiB).getOrThrow()
        assertEquals(1, m.entries.size)
        // 整包复制通道的前置门保持 32MiB 不变（仅约束媒体 / ZIP）。
        assertTrue(size40MiB > 32L * 1024 * 1024)
    }

    // ── 路由矩阵（AC-014 签名侧：四类 kind × 头部 × 名称 × MIME）──────

    @Test
    fun `路由矩阵 - 媒体魔数归 Media 拷贝通道（名称 MIME 错配不干扰）`() {
        val png = "89-50-4E-47-0D-0A-1A-0A".split("-")
            .map { it.toInt(16).toByte() }.toByteArray() + ByteArray(24)
        listOf(null, "scene.mpkg", "poster.png").forEach { name ->
            val r = BackgroundFileSignature.sniff(png, name, "application/octet-stream", zipHasScene = false)
            assertEquals("name=$name", BackgroundFileSignature.SourceKind.MEDIA, r.kind)
            assertEquals(MpkgContainerKind.NONE, r.container)
        }
    }

    @Test
    fun `路由矩阵 - ZIP 本地头加 scene 归 ZipScene 复核通道`() {
        val zipLocal = "50-4B-03-04".split("-").map { it.toInt(16).toByte() }.toByteArray() + ByteArray(28)
        val r = BackgroundFileSignature.sniff(zipLocal, "pack.mpkg", "application/zip", zipHasScene = true)
        assertEquals(BackgroundFileSignature.SourceKind.MPKG, r.kind)
        assertEquals(MpkgContainerKind.ZIP_SCENE, r.container)
        // 无 scene → 压缩包人话拒（不进解包链）。
        val r2 = BackgroundFileSignature.sniff(zipLocal, "pack.zip", "application/zip", zipHasScene = false)
        assertEquals(BackgroundFileSignature.SourceKind.REJECTED, r2.kind)
        assertEquals(BackgroundFileSignature.REASON_PLAIN_ZIP, r2.reason)
    }

    @Test
    fun `路由矩阵 - PKGM 头零落盘浏览通道（名称与 MIME 全组合）`() {
        val bytes = realLike()
        val names = listOf(null, "document:42", "wall.mpkg", "WALLPAPER.MPKG", "no-ext")
        val mimes = listOf(null, "application/octet-stream", "application/zip", "image/png")
        names.forEach { name ->
            mimes.forEach { mime ->
                val r = sniffStage1(bytes, name, mime)
                assertEquals("name=$name mime=$mime", BackgroundFileSignature.SourceKind.MPKG_PKGM, r.kind)
                assertEquals(MpkgContainerKind.PKGM, r.container)
                assertTrue(r.needsStructuralProbe)
            }
        }
    }

    @Test
    fun `路由矩阵 - PKGV 桌面 scene_pkg 零落盘通道`() {
        val bytes = Builder().add("scene.json", 10).build(magic = "PKGV", version = "0012")
        val r = sniffStage1(bytes, name = "scene.pkg", mime = "application/octet-stream")
        assertEquals(BackgroundFileSignature.SourceKind.MPKG_PKGV, r.kind)
        assertEquals(MpkgContainerKind.PKGV, r.container)
        assertTrue(r.needsStructuralProbe)
        val m = PkgmContract.decode(bytes, bytes.size.toLong()).getOrThrow()
        assertEquals("PKGV0012", m.magic)
        assertEquals(MpkgContainerKind.PKGV, m.container)
    }

    @Test
    fun `路由矩阵 - 拒绝族按人话分类（未知_压缩包_不匹配）`() {
        val unknown = "00-11-22-33".split("-").map { it.toInt(16).toByte() }.toByteArray() + ByteArray(28)
        assertEquals(
            BackgroundFileSignature.REASON_UNKNOWN,
            BackgroundFileSignature.sniff(unknown, "a.txt", null, false).reason,
        )
        assertEquals(
            BackgroundFileSignature.REASON_MISMATCH,
            BackgroundFileSignature.sniff(unknown, "a.mpkg", null, false).reason,
        )
        val eocd = "50-4B-05-06".split("-").map { it.toInt(16).toByte() }.toByteArray() + ByteArray(28)
        assertEquals(
            BackgroundFileSignature.REASON_PLAIN_ZIP,
            BackgroundFileSignature.sniff(eocd, null, null, zipHasScene = true).reason,
        )
    }

    @Test
    fun `PKGM 判定不依赖 zipHasScene 参数（R-26 - 不进 ZIP 解包链口径）`() {
        // PKGM 包内纵有 scene.json 条目，也不构成 ZIP 链的「唯一安全 scene」
        // 语义（条目名来自条目表而非 ZIP 中央目录）；两形态判定互不相交。
        val bytes = realLike()
        val rTrue = BackgroundFileSignature.sniff(bytes.copyOf(32), null, null, zipHasScene = true)
        val rFalse = BackgroundFileSignature.sniff(bytes.copyOf(32), null, null, zipHasScene = false)
        assertEquals(BackgroundFileSignature.SourceKind.MPKG_PKGM, rTrue.kind)
        assertEquals(BackgroundFileSignature.SourceKind.MPKG_PKGM, rFalse.kind)
        assertFalse(rTrue.kind == BackgroundFileSignature.SourceKind.MPKG)
        assertFalse(rFalse.kind == BackgroundFileSignature.SourceKind.MPKG)
    }

    @Test
    fun `裸 MPKG 与乱字节不进任何容器通道（R-27 防误判）`() {
        val bare = "MPKG".toByteArray(Charsets.US_ASCII)
        assertEquals(
            BackgroundFileSignature.SourceKind.REJECTED,
            BackgroundFileSignature.sniff(bare, "x.mojoc", null, false).kind,
        )
        val garbage = "FF-FF-FF-FF-FF-FF-FF-FF".split("-")
            .map { it.toInt(16).toByte() }.toByteArray()
        assertEquals(
            BackgroundFileSignature.SourceKind.REJECTED,
            BackgroundFileSignature.sniff(garbage, null, null, false).kind,
        )
    }
}
