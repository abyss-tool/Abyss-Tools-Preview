package com.abyss.tools.core.common.background

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * N-BG-005 FR-001~FR-004 · `.mpkg` 解包契约单测（解压炸弹防护）。
 *
 * 条目数 / 总字节 / 压缩比 / 路径穿越 / 非白名单扩展名全部拒绝，
 * 无文件落盘语义由 Android 侧 MpkgExtractor 承担（本测只锁校验纪律）。
 */
class MpkgContractTest {

    private fun entry(
        name: String,
        size: Long = 1024,
        compressed: Long = 512,
        dir: Boolean = false,
    ) = MpkgContract.ZipEntryInfo(name, size, compressed, dir)

    private fun goodEntries() = listOf(
        entry("scene.json", 256, 128),
        entry("media/scene.webm", 1_048_576, 524_288),
        entry("media/poster.png", 2048, 1024),
    )

    @Test
    fun `合法清单通过并回填元数据`() {
        val m = MpkgContract.inspect(goodEntries()).getOrThrow()
        assertEquals(2, m.mediaEntries.size)
        assertEquals("scene.json", m.sceneEntry?.name)
        assertEquals(256 + 1_048_576 + 2048, m.totalUnpackedBytes)
        assertTrue(m.maxRatio in 1..MpkgContract.MAX_RATIO)
    }

    @Test
    fun `条目数超 64 拒绝 E_BG_MPKG_BOMB`() {
        val bomb = (1..65).map { entry("f$it.png") }
        assertCode(MpkgContract.inspect(bomb)) { it == BackgroundErrorCode.E_BG_MPKG_BOMB }
    }

    @Test
    fun `解压总量超 64MiB 拒绝`() {
        val big = listOf(
            entry("scene.json", 256, 128),
            entry("media/giant.webm", 65L * 1024 * 1024, 1024),
        )
        assertCode(MpkgContract.inspect(big)) { it == BackgroundErrorCode.E_BG_MPKG_BOMB }
    }

    @Test
    fun `单条压缩比超 64 拒绝`() {
        val bomb = listOf(
            entry("scene.json", 256, 128),
            entry("media/zipbomb.png", 1024 * 1024, 1024), // 1024:1
        )
        assertCode(MpkgContract.inspect(bomb)) { it == BackgroundErrorCode.E_BG_MPKG_BOMB }
    }

    @Test
    fun `零压缩尺寸的炸弹条目拒绝`() {
        // compressedSize = 0 且 size > 0 → 比例视作无穷 → 拒绝。
        val bomb = listOf(
            entry("scene.json", 256, 128),
            entry("media/zero.webm", 1_048_576, 0),
        )
        assertCode(MpkgContract.inspect(bomb)) { it == BackgroundErrorCode.E_BG_MPKG_BOMB }
    }

    @Test
    fun `路径穿越拒绝 E_BG_MPKG_INVALID`() {
        val traversal = listOf(
            "../evil.png",
            "a/../../evil.png",
            "/abs/evil.png",
            "..\\evil.png",
        )
        traversal.forEach { name ->
            val entries = listOf(entry("scene.json"), entry(name))
            assertCode(MpkgContract.inspect(entries)) {
                it == BackgroundErrorCode.E_BG_MPKG_INVALID || it == BackgroundErrorCode.E_BG_PATH_TRAVERSAL ||
                    it == BackgroundErrorCode.E_BG_UNSUPPORTED_MIME
            }
        }
    }

    @Test
    fun `非白名单扩展名拒绝（脚本条目不进解包链路）`() {
        val scripts = listOf("run.js", "lib.so", "payload.dex", "page.html", "scene.sh")
        scripts.forEach { name ->
            val entries = listOf(entry("scene.json"), entry(name))
            assertCode(MpkgContract.inspect(entries)) { it == BackgroundErrorCode.E_BG_MPKG_INVALID }
        }
    }

    @Test
    fun `缺 scene_json 拒绝`() {
        val entries = listOf(entry("media/only.png"))
        assertCode(MpkgContract.inspect(entries)) { it == BackgroundErrorCode.E_BG_MPKG_INVALID }
    }

    @Test
    fun `目录条目不占媒体位不计压缩比`() {
        val entries = goodEntries() + entry("media/", dir = true)
        val m = MpkgContract.inspect(entries).getOrThrow()
        assertEquals(2, m.mediaEntries.size)
    }

    // ── N-BG-007 FR-005：子目录 scene / 唯一性 / 归属校验 ─────────────

    @Test
    fun `子目录 scene_json 识别并按原路径回填`() {
        val entries = listOf(
            entry("scenes/scene.json", 256, 128),
            entry("media/bg.mp4", 1_048_576, 524_288),
        )
        val m = MpkgContract.inspect(entries).getOrThrow()
        assertEquals("scenes/scene.json", m.sceneEntry?.name)
        assertEquals(1, m.mediaEntries.size)
    }

    @Test
    fun `双 scene_json 拒绝 E_BG_MPKG_INVALID`() {
        val entries = listOf(
            entry("scene.json"),
            entry("meta/scene.json"),
            entry("a.png"),
        )
        assertCode(MpkgContract.inspect(entries)) { it == BackgroundErrorCode.E_BG_MPKG_INVALID }
    }

    @Test
    fun `isSceneEntryName 精确 basename 且路径安全`() {
        assertTrue(MpkgContract.isSceneEntryName("scene.json"))
        assertTrue(MpkgContract.isSceneEntryName("scenes/scene.json"))
        assertFalse(MpkgContract.isSceneEntryName("scene.json.bak"))
        assertFalse(MpkgContract.isSceneEntryName("../scene.json"))
        assertFalse(MpkgContract.isSceneEntryName("/scene.json"))
        assertFalse(MpkgContract.isSceneEntryName(".hidden/scene.json"))
    }

    @Test
    fun `mediaEntryOf 主媒体归属校验`() {
        val manifest = MpkgContract.inspect(goodEntries()).getOrThrow()
        val scene = MpkgContract.parseScene(
            "{\"schema\":\"abyss-scene-v1\",\"mediaFile\":\"media/scene.webm\"}",
        ).getOrThrow()
        // 属于白名单媒体条目 → 返回条目。
        assertEquals("media/scene.webm", MpkgContract.mediaEntryOf(scene, manifest)?.name)
        // 不在清单内（或非白名单路径）→ null。
        val stranger = MpkgContract.parseScene(
            "{\"schema\":\"abyss-scene-v1\",\"mediaFile\":\"media/other.mp4\"}",
        ).getOrThrow()
        assertTrue(MpkgContract.mediaEntryOf(stranger, manifest) == null)
    }

    @Test
    fun `坏 schema 拒绝 E_BG_SCENE_BAD_SCHEMA`() {
        val bad = """{"schema":"weird-scene","mediaFile":"a.mp4"}"""
        assertCode(MpkgContract.parseScene(bad)) { it == BackgroundErrorCode.E_BG_SCENE_BAD_SCHEMA }
    }

    @Test
    fun `坏 mediaFile 拒绝路径穿越`() {
        val bad = """{"schema":"abyss-scene-v1","mediaFile":"../evil.mp4"}"""
        assertCode(MpkgContract.parseScene(bad)) { it == BackgroundErrorCode.E_BG_PATH_TRAVERSAL }
    }

    @Test
    fun `坏扩展名媒体拒绝`() {
        val bad = """{"schema":"abyss-scene-v1","mediaFile":"a.js"}"""
        assertCode(MpkgContract.parseScene(bad)) { it == BackgroundErrorCode.E_BG_UNSUPPORTED_MIME }
    }

    @Test
    fun `越界视差拒绝 E_BG_RANGE`() {
        val bad = """{"schema":"abyss-scene-v1","mediaFile":"a.mp4","parallaxFactor":0.9}"""
        assertCode(MpkgContract.parseScene(bad)) { it == BackgroundErrorCode.E_BG_RANGE }
    }

    @Test
    fun `AUDIO 互动拒绝 E_BG_INTERACTION_DENIED`() {
        val bad =
            """{"schema":"abyss-scene-v1","mediaFile":"a.mp4","interaction":{"kinds":["AUDIO"]}}"""
        assertCode(MpkgContract.parseScene(bad)) { it == BackgroundErrorCode.E_BG_INTERACTION_DENIED }
    }

    @Test
    fun `好场景解析成功往返`() {
        val raw =
            """{"schema":"abyss-scene-v1","mediaFile":"media/scene.webm","loop":true}"""
        val scene = MpkgContract.parseScene(raw).getOrThrow()
        assertEquals("media/scene.webm", scene.mediaFile)
        assertTrue(scene.loop)
        assertEquals(
            listOf("TOUCH", "TIME_OF_DAY", "POWER_STATE"),
            scene.interaction.kinds,
        )
    }

    private fun assertCode(
        result: Result<*>,
        predicate: (BackgroundErrorCode) -> Boolean,
    ) {
        assertTrue("坏夹具必须被拒绝", result.isFailure)
        val cause = result.exceptionOrNull() as? ContractException
            ?: throw AssertionError("异常须为 ContractException")
        assertTrue(
            "错误码 ${cause.code} 与预期不符",
            predicate(cause.code),
        )
    }
}
