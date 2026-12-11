package com.abyss.tools.core.common.background

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * DC-014 · abyss-background-v1 契约单测（夹具即契约镜像，DC-010）。
 *
 * 好夹具（`background_manifest.json`）必须往返一致；坏夹具族
 * （`background_manifest_bad_*.json`）必须被 parse 拒绝且返回对应
 * 错误码 —— fail-closed，绝不静默降级成「成功」。
 */
class BackgroundContractTest {

    private fun goodAsset(
        id: String = DIGEST,
        kind: String = "VIDEO",
        source: String = "LOCAL_SAF",
        mime: String = "video/mp4",
        file: String = "backgrounds/$DIGEST.mp4",
        sizeBytes: Long = 1048576L,
    ) = BackgroundAsset(
        id = id,
        kind = kind,
        source = source,
        file = file,
        posterFile = if (kind == "VIDEO" || kind == "ANIMATED_IMAGE") "backgrounds/$DIGEST.webp" else null,
        mime = mime,
        sha256 = DIGEST,
        width = 1080,
        height = 1920,
        sizeBytes = sizeBytes,
        durationMs = 8000L,
        importedAt = "2026-12-07T02:41:00+08:00",
        uriRef = "saf:doc-7f31",
    )

    private fun goodSpec() = BackgroundSpec(
        enabled = true,
        activeId = DIGEST,
        assets = listOf(goodAsset()),
        playlist = PlaylistConfig(enabled = false, ids = listOf(DIGEST)),
    )

    @Test
    fun `好夹具解析成功且往返一致`() {
        val raw = this::class.java.classLoader
            .getResourceAsStream("background_manifest.json")!!
            .readBytes().decodeToString()
        val parsed = BackgroundContract.parse(raw).getOrThrow()
        assertEquals(DIGEST, parsed.activeId)
        // AC-002：parse(encode(spec)) == spec 往返一致。
        val encoded = BackgroundContract.encode(parsed)
        val reparsed = BackgroundContract.parse(encoded).getOrThrow()
        assertEquals(parsed, reparsed)
    }

    @Test
    fun `默认模板通过校验（LIVE + 全 true 闸门 + SAMPLE_1FPS）`() {
        BackgroundContract.validate(BackgroundSpec()).getOrThrow()
        assertTrue(BackgroundContract.validate(goodSpec()).isSuccess)
    }

    @Test
    fun `坏 schema 拒绝 E_BG_BAD_SCHEMA`() {
        val bad = goodSpec().copy(schema = "abyss-background-v2")
        assertErrorCode(bad) { it == BackgroundErrorCode.E_BG_BAD_SCHEMA }
    }

    @Test
    fun `未知 kind 拒绝 E_BG_UNKNOWN_ENUM`() {
        val bad = goodSpec().copy(assets = listOf(goodAsset(kind = "HOLOGRAM")))
        assertErrorCode(bad) { it == BackgroundErrorCode.E_BG_UNKNOWN_ENUM }
    }

    @Test
    fun `REMOTE 来源拒绝（零出站请求，FR-008）`() {
        val bad = goodSpec().copy(assets = listOf(goodAsset(source = "REMOTE")))
        assertErrorCode(bad) { it == BackgroundErrorCode.E_BG_UNKNOWN_ENUM }
    }

    @Test
    fun `坏 sha256 拒绝 E_BG_BAD_DIGEST`() {
        val bad = goodSpec().copy(
            assets = listOf(goodAsset().copy(sha256 = "not-a-digest")),
        )
        assertErrorCode(bad) { it == BackgroundErrorCode.E_BG_BAD_DIGEST }
    }

    @Test
    fun `digest 与 id 不一致拒绝（单一事实源）`() {
        val asset = goodAsset().copy(id = OTHER_DIGEST)
        val bad = goodSpec().copy(activeId = OTHER_DIGEST, assets = listOf(asset))
        assertErrorCode(bad) { it == BackgroundErrorCode.E_BG_BAD_DIGEST }
    }

    @Test
    fun `路径穿越拒绝 E_BG_PATH_TRAVERSAL`() {
        val traversal = listOf(
            "backgrounds/../../etc/passwd.mp4",
            "/abs/path.mp4",
            "backgrounds/../evil.mp4",
            "other/file.mp4",
            "backgrounds/noext",
        )
        traversal.forEach { ref ->
            assertEquals("应拒绝：$ref", false, BackgroundContract.validateFileRef(ref))
        }
        val bad = goodSpec().copy(
            assets = listOf(goodAsset(file = "backgrounds/../../etc/passwd.mp4")),
        )
        assertErrorCode(bad) { it == BackgroundErrorCode.E_BG_PATH_TRAVERSAL }
    }

    @Test
    fun `非白名单扩展名拒绝`() {
        assertEquals(false, BackgroundContract.validateFileRef("backgrounds/x.js"))
        assertEquals(false, BackgroundContract.validateFileRef("backgrounds/x.dex"))
        assertEquals(true, BackgroundContract.validateFileRef("backgrounds/alpha-hash.webp"))
    }

    @Test
    fun `超大资产拒绝 E_BG_RANGE`() {
        val bad = goodSpec().copy(
            assets = listOf(goodAsset(sizeBytes = 25L * 1024 * 1024)),
        )
        assertErrorCode(bad) { it == BackgroundErrorCode.E_BG_RANGE }
    }

    @Test
    fun `包内提取媒体使用独立上限，直接 SAF 仍保持 20MiB`() {
        val localPkg = goodSpec().copy(
            assets = listOf(
                goodAsset(
                    sizeBytes = 25L * 1024 * 1024,
                    source = "LOCAL_MPKG",
                ),
            ),
        )
        assertTrue(BackgroundContract.validate(localPkg).isSuccess)
        val directSaf = goodSpec().copy(
            assets = listOf(goodAsset(sizeBytes = 25L * 1024 * 1024)),
        )
        assertErrorCode(directSaf) { it == BackgroundErrorCode.E_BG_RANGE }
    }

    @Test
    fun `资产超上限 24 条拒绝`() {
        val tooMany = (1..25).map { goodAsset() }
        val bad = goodSpec().copy(assets = tooMany)
        assertErrorCode(bad) { it == BackgroundErrorCode.E_BG_RANGE }
    }

    @Test
    fun `LIVE 缺闸门拒绝 E_BG_PLAYBACK_GATE_DENIED（不静默改写 POSTER）`() {
        val bad = goodSpec().copy(
            playbackGate = PlaybackGateDto(apiOk = false),
        )
        assertErrorCode(bad) { it == BackgroundErrorCode.E_BG_PLAYBACK_GATE_DENIED }
    }

    @Test
    fun `SAMPLE_4FPS 缺闸门拒绝（FR-014）`() {
        val bad = goodSpec().copy(samplePolicy = "SAMPLE_4FPS")
        // 默认闸门全 true → 合法；关掉 visible 才违规。
        assertTrue(BackgroundContract.validate(bad).isSuccess)
        val denied = bad.copy(playbackGate = PlaybackGateDto(visible = false))
        assertErrorCode(denied) { it == BackgroundErrorCode.E_BG_PLAYBACK_GATE_DENIED }
    }

    @Test
    fun `muted 为常量 true，写 false 拒绝（FR-011）`() {
        val bad = goodSpec().copy(playback = PlaybackConfig(mode = "LIVE", muted = false))
        assertErrorCode(bad) { it == BackgroundErrorCode.E_BG_RANGE }
    }

    @Test
    fun `AUDIO 互动拒绝 E_BG_INTERACTION_DENIED（FR-012）`() {
        val bad = goodSpec().copy(
            interaction = InteractionConfig(kinds = listOf("TOUCH", "AUDIO")),
        )
        assertErrorCode(bad) { it == BackgroundErrorCode.E_BG_INTERACTION_DENIED }
    }

    @Test
    fun `解压炸弹元数据拒绝 E_BG_MPKG_BOMB`() {
        val bad = goodSpec().copy(
            pkg = PackageConfig(format = "MPKG", entryCount = 100),
        )
        assertErrorCode(bad) { it == BackgroundErrorCode.E_BG_MPKG_BOMB }
    }

    @Test
    fun `activeId 不在资产内拒绝`() {
        val bad = goodSpec().copy(activeId = OTHER_DIGEST)
        assertErrorCode(bad) { it == BackgroundErrorCode.E_BG_RANGE }
    }

    @Test
    fun `scrim 越界 0_55 拒绝`() {
        val bad = goodSpec().copy(render = RenderConfig(scrim = 0.8f))
        assertErrorCode(bad) { it == BackgroundErrorCode.E_BG_RANGE }
    }

    @Test
    fun `播放列表坏模式拒绝 E_BG_UNKNOWN_ENUM`() {
        val bad = goodSpec().copy(
            playlist = PlaylistConfig(enabled = true, mode = "SHUFFLE", ids = listOf(DIGEST)),
        )
        assertErrorCode(bad) { it == BackgroundErrorCode.E_BG_UNKNOWN_ENUM }
    }

    @Test
    fun `播放列表引用未知资产拒绝`() {
        val bad = goodSpec().copy(
            playlist = PlaylistConfig(enabled = true, ids = listOf(OTHER_DIGEST)),
        )
        assertErrorCode(bad) { it == BackgroundErrorCode.E_BG_RANGE }
    }

    @Test
    fun `intervalMin 零拒绝（FR-005）`() {
        val bad = goodSpec().copy(
            playlist = PlaylistConfig(enabled = true, intervalMin = 0, ids = listOf(DIGEST)),
        )
        assertErrorCode(bad) { it == BackgroundErrorCode.E_BG_RANGE }
    }

    @Test
    fun `坏 JSON 解析失败不崩（fail-closed）`() {
        val result = BackgroundContract.parse("""{"schema": 123}""")
        assertTrue(result.isFailure)
    }

    @Test
    fun `坏夹具族文件全部被拒绝`() {
        val bads = listOf(
            "background_manifest_bad_schema.json",
            "background_manifest_bad_enum.json",
            "background_manifest_bad_path.json",
            "background_manifest_bad_gate.json",
        )
        bads.forEach { name ->
            val raw = this::class.java.classLoader.getResourceAsStream(name)
                ?.readBytes()?.decodeToString()
                ?: error("夹具缺失：$name")
            val result = BackgroundContract.parse(raw)
            assertTrue("坏夹具必须被拒绝：$name", result.isFailure)
        }
    }

    // ── N-BG-007：sceneFile 专属校验口径（R-17）与旧清单兼容（AC-013）──

    @Test
    fun `MPKG sceneFile 合法路径通过（R-17 回归）`() {
        // 旧实现把 sceneFile 按媒体扩展名口径校验（json 不在 EXT_WHITELIST）
        // —— 每次合法 .mpkg 登记必拒 E_BG_PATH_TRAVERSAL。
        val good = goodSpec().copy(
            pkg = PackageConfig(
                format = "MPKG",
                sourceSha256 = DIGEST,
                dir = "backgrounds/packages/$DIGEST",
                entryCount = 3,
                unpackedBytes = 1048576L,
                maxRatio = 2,
                sceneFile = "backgrounds/packages/$DIGEST/scene.json",
            ),
        )
        BackgroundContract.validate(good).getOrThrow()
    }

    @Test
    fun `MPKG 子目录 sceneFile 同样通过（FR-005）`() {
        val good = goodSpec().copy(
            pkg = PackageConfig(
                format = "MPKG",
                sceneFile = "backgrounds/packages/$DIGEST/scenes/scene.json",
            ),
        )
        BackgroundContract.validate(good).getOrThrow()
    }

    @Test
    fun `sceneFile 非 scene_json 文件名或穿越拒绝`() {
        listOf(
            "backgrounds/packages/$DIGEST/other.json",
            "backgrounds/packages/$DIGEST/scene.txt",
            "backgrounds/../../scene.json",
            "other/scene.json",
        ).forEach { ref ->
            val bad = goodSpec().copy(
                pkg = PackageConfig(format = "MPKG", sceneFile = ref),
            )
            assertErrorCode(bad) { it == BackgroundErrorCode.E_BG_PATH_TRAVERSAL }
        }
    }

    @Test
    fun `旧清单 MPKG_MEDIA 资产兼容解析并按 mime 分派（AC-013）`() {
        val raw = this::class.java.classLoader
            .getResourceAsStream("background_manifest_legacy_mpkg.json")!!
            .readBytes().decodeToString()
        val parsed = BackgroundContract.parse(raw).getOrThrow()
        val legacy = parsed.assets.single()
        assertEquals("MPKG_MEDIA", legacy.kind)
        assertEquals("video/mp4", legacy.mime)
        // R-06 修复核心断言：旧资产按归一 mime 走视频抽帧。
        assertEquals(
            AssetNormalizer.PosterRoute.VIDEO_FRAME,
            AssetNormalizer.posterRoute(legacy.kind, legacy.mime),
        )
        // 旧清单 pkg.sceneFile（子目录形态）同样通过新口径。
        assertEquals(
            "backgrounds/packages/$OTHER_DIGEST/scenes/scene.json",
            parsed.pkg.sceneFile,
        )
    }

    private fun assertErrorCode(
        spec: BackgroundSpec,
        predicate: (BackgroundErrorCode) -> Boolean,
    ) {
        val result = BackgroundContract.validate(spec)
        assertTrue("坏夹具必须被拒绝", result.isFailure)
        val cause = result.exceptionOrNull() as? ContractException
            ?: throw AssertionError("异常须为 ContractException")
        assertTrue(
            "错误码 ${cause.code} 与预期不符",
            predicate(cause.code),
        )
    }

    companion object {
        /** 64 位小写十六进制测试摘要（固定值，夹具可逐字比对）。 */
        const val DIGEST =
            "b7f3c2a1d4e5f60718293a4b5c6d7e8f90112233445566778899aabbccddeeff"
        const val OTHER_DIGEST =
            "11f3c2a1d4e5f60718293a4b5c6d7e8f90112233445566778899aabbccddeeff"
    }
}
