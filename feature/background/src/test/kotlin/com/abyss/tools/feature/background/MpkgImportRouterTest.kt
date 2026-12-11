package com.abyss.tools.feature.background

import com.abyss.tools.core.common.background.BackgroundFileSignature
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * N-BG-008 FR-013 / AC-014 · 路由模型契约单测（纯 JVM 部分）。
 *
 * `ImportRoute` 的 `mutatesBackground` 是静态让位与成功文案口径的唯一依据
 * （R-25：PKGM 浏览不得触发状态变更）；sealed 分支完备性由穷尽 `when`
 * 锁定（漏分支无法编译）。`PkgmPackage` 携带 `android.net.Uri`
 * （`OpenedPackage.source`），纯 JVM 夹具不构造、不引入 Robolectric
 * （§9 #12 口径：优先纯函数抽离；浏览链 IO / 降级语义由真机矩阵
 * AC-001/010/011 覆盖）。
 */
class MpkgImportRouterTest {

    private fun snapshot() = SourceResolver.SourceSnapshot(
        file = File("fixture-not-touched.tmp"),
        head = ByteArray(0),
        displayName = "a.mpkg",
        declaredMime = null,
        sizeBytes = 1L,
        sha256 = "00",
    )

    private fun signature(kind: BackgroundFileSignature.SourceKind) =
        BackgroundFileSignature.SignatureResult(kind, null, null, null, reason = null)

    @Test
    fun `mutatesBackground 契约 - 媒体与 ZIP 场景导入变更背景（FR-013）`() {
        assertTrue(
            ImportRoute.Media(
                snapshot(),
                signature(BackgroundFileSignature.SourceKind.MEDIA),
            ).mutatesBackground,
        )
        assertTrue(
            ImportRoute.ZipScene(
                snapshot(),
                signature(BackgroundFileSignature.SourceKind.MPKG),
            ).mutatesBackground,
        )
    }

    @Test
    fun `mutatesBackground 契约 - 拒收零状态变更（FR-013）`() {
        assertFalse(ImportRoute.Rejected("认不出这个文件").mutatesBackground)
    }

    @Test
    fun `拒收回执人话透传（FR-014 - UI 无英文码）`() {
        val route = ImportRoute.Rejected(BackgroundFileSignature.REASON_PLAIN_ZIP)
        assertEquals("这是压缩包，不是壁纸包", route.human)
    }

    @Test
    fun `路由模型四分支穷尽（sealed when 编译期锁死 - AC-014 模型侧）`() {
        // 消费方 when 必须覆盖 Media / ZipScene / PkgmPackage / Rejected 四分支，
        // 漏分支无法编译 —— 本用例把穷尽语义钉进测试面。
        val routes: List<ImportRoute> = listOf(
            ImportRoute.Media(snapshot(), signature(BackgroundFileSignature.SourceKind.MEDIA)),
            ImportRoute.ZipScene(snapshot(), signature(BackgroundFileSignature.SourceKind.MPKG)),
            ImportRoute.Rejected("x"),
        )
        routes.forEach { route ->
            val described: String = when (route) {
                is ImportRoute.Media -> "media"
                is ImportRoute.ZipScene -> "zip"
                is ImportRoute.Rejected -> "rejected"
                is ImportRoute.PkgmPackage -> "pkgm"
            }
            assertTrue(described.isNotEmpty())
        }
    }
}
