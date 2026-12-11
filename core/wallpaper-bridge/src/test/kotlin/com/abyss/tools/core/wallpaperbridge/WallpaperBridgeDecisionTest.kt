package com.abyss.tools.core.wallpaperbridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * N-WP-008 v2.1 §10 · 纯 JVM 单测：决策树全分支（§4.3）+ P-02 后处理 +
 * P-07 四探针收紧 + 颜色→scrim 映射（§5.2）+ 快照失效（id 变化）+
 * 错误码全覆盖（§6.3）+ EffectScope.invalidatedBy 非空断言（SHL-009）。
 */
class WallpaperBridgeDecisionTest {

    private fun caps(
        sdkInt: Int = 33,
        wallpaperSupported: Boolean = true,
        transparencyProbeOk: Boolean = false,
        colorsAvailable: Boolean = true,
        isLiveWallpaper: Boolean = false,
        wallpaperId: Int = 7,
        monoTheme: Boolean = false,
        userOptIn: Boolean = false,
        captureEnabled: Boolean = false,
        probeShellPermPass: Boolean = false,
        probeTransactReflectPass: Boolean = false,
        probeDefaultDetectPass: Boolean = false,
        oemWhitelisted: Boolean = false,
        userSelectedInApp: Boolean = false,
        inAppWallpaperEnabled: Boolean = false,
    ) = WallpaperCaps(
        sdkInt = sdkInt,
        wallpaperSupported = wallpaperSupported,
        transparencyProbeOk = transparencyProbeOk,
        colorsAvailable = colorsAvailable,
        isLiveWallpaper = isLiveWallpaper,
        wallpaperId = wallpaperId,
        shizukuReady = false,
        readGatewayOk = false,
        monoTheme = monoTheme,
        userOptIn = userOptIn,
        captureEnabled = captureEnabled,
        probeShellPermPass = probeShellPermPass,
        probeTransactReflectPass = probeTransactReflectPass,
        probeDefaultDetectPass = probeDefaultDetectPass,
        oemWhitelisted = oemWhitelisted,
        userSelectedInApp = userSelectedInApp,
        inAppWallpaperEnabled = inAppWallpaperEnabled,
    )

    // ── §4.3 决策树全分支 ─────────────────────────────────────────

    @Test
    fun `line0 用户显式选应用内源 → IN_APP_SCENE（保留用户主动选择）`() {
        assertEquals(
            WallpaperSource.IN_APP_SCENE,
            resolveWallpaperSource(caps(userSelectedInApp = true, transparencyProbeOk = true)),
        )
    }

    @Test
    fun `line1 T0 自检通过 → SYSTEM_TRANSPARENCY`() {
        assertEquals(
            WallpaperSource.SYSTEM_TRANSPARENCY,
            resolveWallpaperSource(caps(transparencyProbeOk = true)),
        )
    }

    @Test
    fun `line1 动态壁纸不影响 T0（isLive 不是前置条件，P-02 注）`() {
        assertEquals(
            WallpaperSource.SYSTEM_TRANSPARENCY,
            resolveWallpaperSource(caps(transparencyProbeOk = true, isLiveWallpaper = true)),
        )
    }

    @Test
    fun `line1 Mono 零色相 → T0 关（ARC-012 D-8）`() {
        assertEquals(
            WallpaperSource.SOLID_COLOR,
            resolveWallpaperSource(caps(transparencyProbeOk = true, monoTheme = true, colorsAvailable = false)),
        )
        // Mono + 光斑开 → 落应用内（光斑自身受 mono 闸门管，bridge 只管让位）。
        assertEquals(
            WallpaperSource.IN_APP_SCENE,
            resolveWallpaperSource(
                caps(transparencyProbeOk = true, monoTheme = true, colorsAvailable = false, inAppWallpaperEnabled = true),
            ),
        )
    }

    @Test
    fun `line1 壁纸服务不可用 → 落 T1`() {
        assertEquals(
            WallpaperSource.SEMANTIC_COLORS,
            resolveWallpaperSource(caps(transparencyProbeOk = true, wallpaperSupported = false)),
        )
    }

    @Test
    fun `line2 颜色可用 → SEMANTIC_COLORS（T0 失败时兜底）`() {
        assertEquals(
            WallpaperSource.SEMANTIC_COLORS,
            resolveWallpaperSource(caps(transparencyProbeOk = false, colorsAvailable = true)),
        )
    }

    @Test
    fun `line3 T2 四探针全过 + opt-in → BITMAP_MIRROR（P-07 收紧条件）`() {
        assertEquals(
            WallpaperSource.BITMAP_MIRROR,
            resolveWallpaperSource(
                caps(
                    transparencyProbeOk = false, colorsAvailable = false,
                    userOptIn = true,
                    probeShellPermPass = true,
                    probeTransactReflectPass = true,
                    probeDefaultDetectPass = true,
                    oemWhitelisted = true,
                ),
            ),
        )
    }

    @Test
    fun `line3 四探针任一缺席 → 不得进 T2（M0 全 false，分支不可达）`() {
        val base = caps(
            transparencyProbeOk = false, colorsAvailable = false,
            userOptIn = true, inAppWallpaperEnabled = true,
        )
        // 缺 V-1。
        assertEquals(
            WallpaperSource.IN_APP_SCENE,
            resolveWallpaperSource(
                base.copy(probeTransactReflectPass = true, probeDefaultDetectPass = true, oemWhitelisted = true),
            ),
        )
        // 全缺（M0 现实态）。
        assertEquals(WallpaperSource.IN_APP_SCENE, resolveWallpaperSource(base))
        // 缺 V-4 白名单。
        assertEquals(
            WallpaperSource.IN_APP_SCENE,
            resolveWallpaperSource(
                base.copy(
                    probeShellPermPass = true,
                    probeTransactReflectPass = true,
                    probeDefaultDetectPass = true,
                ),
            ),
        )
    }

    @Test
    fun `line4 T3 仅诊断中心入口（optIn + captureEnabled）→ FRAME_CAPTURE`() {
        assertEquals(
            WallpaperSource.FRAME_CAPTURE,
            resolveWallpaperSource(
                caps(
                    transparencyProbeOk = false, colorsAvailable = false,
                    userOptIn = true, captureEnabled = true,
                ),
            ),
        )
        // 无 opt-in 不可达（诊断开关不能单独生效）。
        assertEquals(
            WallpaperSource.SOLID_COLOR,
            resolveWallpaperSource(caps(transparencyProbeOk = false, colorsAvailable = false, captureEnabled = true)),
        )
    }

    @Test
    fun `line5 应用内光斑兜底 + line6 纯色`() {
        assertEquals(
            WallpaperSource.IN_APP_SCENE,
            resolveWallpaperSource(caps(transparencyProbeOk = false, colorsAvailable = false, inAppWallpaperEnabled = true)),
        )
        assertEquals(
            WallpaperSource.SOLID_COLOR,
            resolveWallpaperSource(caps(transparencyProbeOk = false, colorsAvailable = false)),
        )
    }

    // ── P-02 后处理（树外）：动态壁纸不伪装静态帧 ──────────────────

    @Test
    fun `postResolve BITMAP_MIRROR + isLive → 强制回 SYSTEM_TRANSPARENCY`() {
        val live = caps(isLiveWallpaper = true)
        assertEquals(
            WallpaperSource.SYSTEM_TRANSPARENCY,
            postResolve(WallpaperSource.BITMAP_MIRROR, live),
        )
        // 非 isLive 不改判。
        assertEquals(
            WallpaperSource.BITMAP_MIRROR,
            postResolve(WallpaperSource.BITMAP_MIRROR, caps(isLiveWallpaper = false)),
        )
        // 其他态直通。
        assertEquals(
            WallpaperSource.SEMANTIC_COLORS,
            postResolve(WallpaperSource.SEMANTIC_COLORS, live),
        )
    }

    // ── §5.2 颜色→scrim 映射 ──────────────────────────────────────

    @Test
    fun `scrim HINT 优先于主题明度`() {
        val darkHint = themeOf(colorHints = WallpaperThemeSnapshot.HINT_SUPPORTS_DARK_THEME)
        // 主题浅色 + 壁纸偏暗 → 深色轻蒙层。
        assertEquals(WALLPAPER_SCRIM_DARK, wallpaperScrimOf(darkHint, darkTheme = false), 0f)
        // 主题深色 + 壁纸偏亮（无 hint，亮主色）→ 可调浅蒙层。
        assertEquals(
            WALLPAPER_SCRIM_LIGHT_DEFAULT,
            wallpaperScrimOf(themeOf(colorHints = 0, primary = 0xFFFFFFFF.toInt()), darkTheme = true),
            0f,
        )
    }

    @Test
    fun `scrim 无快照回落主题明度 + 浅蒙层可调值域`() {
        assertEquals(WALLPAPER_SCRIM_DARK, wallpaperScrimOf(null, darkTheme = true), 0f)
        assertEquals(WALLPAPER_SCRIM_LIGHT_DEFAULT, wallpaperScrimOf(null, darkTheme = false), 0f)
        // 越界收敛（DC-019 值域 0..0.75）。
        assertEquals(0.75f, wallpaperScrimOf(null, darkTheme = false, lightScrim = 0.9f), 0f)
        assertEquals(0f, wallpaperScrimOf(null, darkTheme = false, lightScrim = -0.5f), 0f)
    }

    @Test
    fun `scrim 主色亮度兜底判定（hint 缺席）`() {
        // 深红主色（BT.601 < 0.5）判暗。
        assertEquals(WALLPAPER_SCRIM_DARK, wallpaperScrimOf(themeOf(colorHints = 0, primary = 0xFF802010.toInt()), darkTheme = false), 0f)
        // 纯白主色判亮。
        assertEquals(
            WALLPAPER_SCRIM_LIGHT_DEFAULT,
            wallpaperScrimOf(themeOf(colorHints = 0, primary = 0xFFFFFFFF.toInt()), darkTheme = false),
            0f,
        )
    }

    // ── N-WP-008 补丁 · DARK_TEXT 极性修正（用户反馈「颜色失真 / 太暗」）──

    @Test
    fun `scrim DARK_TEXT 语义修正 —— 暗字可读即亮壁纸，走白纱口径`() {
        // HINT_SUPPORTS_DARK_TEXT = 暗字可读 = 壁纸偏亮：旧实现误判为暗壁纸
        // 命中黑纱（深色主题下亮壁纸被整片压暗失真），修正为浅蒙层。
        val darkTextHint = themeOf(colorHints = WallpaperThemeSnapshot.HINT_SUPPORTS_DARK_TEXT)
        assertEquals(
            WALLPAPER_SCRIM_LIGHT_DEFAULT,
            wallpaperScrimOf(darkTextHint, darkTheme = true),
            0f,
        )
        // 纱色判定口径同步：亮壁纸 false（白纱）/ 暗壁纸 true（黑纱）。
        org.junit.Assert.assertFalse(wallpaperScrimIsDark(darkTextHint, darkTheme = true))
        assertTrue(
            wallpaperScrimIsDark(
                themeOf(colorHints = WallpaperThemeSnapshot.HINT_SUPPORTS_DARK_THEME),
                darkTheme = false,
            ),
        )
        // 透明度与纱色共用单一口径：DARK_THEME hint 仍为深色轻蒙层。
        assertEquals(
            WALLPAPER_SCRIM_DARK,
            wallpaperScrimOf(themeOf(colorHints = WallpaperThemeSnapshot.HINT_SUPPORTS_DARK_THEME), darkTheme = false),
            0f,
        )
    }

    // ── §6.2 契约：cacheKey 组装 + 快照失效（id 变化）─────────────

    @Test
    fun `cacheKey 组装稳定且 id 变化即失效键变化`() {
        val a = WallpaperReadSnapshot.cacheKeyOf(wallpaperId = 7, which = 1, sdkInt = 33, sizeBucket = 2)
        val b = WallpaperReadSnapshot.cacheKeyOf(wallpaperId = 7, which = 1, sdkInt = 33, sizeBucket = 2)
        assertEquals(a, b)
        assertNotEquals(a, WallpaperReadSnapshot.cacheKeyOf(wallpaperId = 8, which = 1, sdkInt = 33, sizeBucket = 2))
        assertNotEquals(a, WallpaperReadSnapshot.cacheKeyOf(wallpaperId = 7, which = 2, sdkInt = 33, sizeBucket = 2))
    }

    @Test
    fun `读快照契约语义 —— isDefault 与 isLive 时无位图资产`() {
        val live = WallpaperReadSnapshot(wallpaperId = 3, isDefaultWallpaper = false, isLive = true, cacheKey = "k", hasBitmapAsset = false)
        assertTrue(!live.hasBitmapAsset)
        val default = WallpaperReadSnapshot(wallpaperId = 0, isDefaultWallpaper = true, isLive = false, cacheKey = "k", hasBitmapAsset = false)
        assertTrue(default.isDefaultWallpaper && !default.hasBitmapAsset)
    }

    // ── §6.1 快照：honestLabel / invalidatedBy 非空（SHL-009）────

    @Test
    fun `invalidatedBy 每态非空断言`() {
        WallpaperSource.entries.forEach { source ->
            assertTrue(
                "invalidatedBy 必须非空：$source",
                wallpaperInvalidatorsOf(source).isNotEmpty(),
            )
            val snap = buildWallpaperSnapshot(source, null, capturedAtMs = 0L)
            assertTrue(snap.honestLabel.isNotBlank())
            assertTrue(snap.invalidatedBy.isNotEmpty())
        }
    }

    @Test
    fun `快照失效（id 变化）—— 新 id 生成新快照`() {
        val s1 = buildWallpaperSnapshot(
            WallpaperSource.SEMANTIC_COLORS,
            themeOf(wallpaperId = 7, primary = 0xFF102030.toInt()),
            capturedAtMs = 100L,
        )
        val s2 = buildWallpaperSnapshot(
            WallpaperSource.SEMANTIC_COLORS,
            themeOf(wallpaperId = 8, primary = 0xFF102030.toInt()),
            capturedAtMs = 100L,
        )
        assertNotEquals(s1.wallpaperId, s2.wallpaperId)
        assertNotEquals(s1, s2)
    }

    // ── §6.3 错误码全覆盖 ─────────────────────────────────────────

    @Test
    fun `错误码九枚齐备且码值唯一`() {
        val all = WallpaperBridgeError.entries.map { it.code }
        assertEquals(9, all.size)
        assertEquals(all.size, all.toSet().size)
        assertTrue(all.all { it.startsWith("E_WP_") })
    }

    private fun themeOf(
        wallpaperId: Int = 7,
        primary: Int? = null,
        colorHints: Int = 0,
    ) = WallpaperThemeSnapshot(
        wallpaperId = wallpaperId,
        isLive = false,
        primaryColor = primary,
        secondaryColor = null,
        tertiaryColor = null,
        colorHints = colorHints,
        capturedAtMs = 0L,
    )
}
