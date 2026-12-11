package com.abyss.tools.feature.background

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * N-WP-001 · 通道 A 可见性决策单测（纯 JVM）。
 *
 * 钉住 [mediaStoreChannelVisible] 的决策表 —— 这张表是「本机扫描恒空」
 * 缺陷（R-03）的修复闸门：API ≥ 29 且用户授权 READ_EXTERNAL_STORAGE
 * 才放行 MediaStore.Files 查询，其余组合一律跳过（不空转、不误判）。
 */
class MediaStoreChannelGateTest {

    @Test
    fun `API 29 及以上 授权才放行`() {
        for (sdk in listOf(29, 30, 33, 34, 35, 36, 37)) {
            assertTrue("sdk=$sdk 已授权应放行", mediaStoreChannelVisible(sdk, true))
            assertFalse("sdk=$sdk 未授权应跳过", mediaStoreChannelVisible(sdk, false))
        }
    }

    @Test
    fun `API 26 到 28 恒不放行 无 Files 表由通道 B 兜底`() {
        for (sdk in 26..28) {
            assertFalse("sdk=$sdk 未授权", mediaStoreChannelVisible(sdk, false))
            // MediaStore.Files 表在 API 29 才存在：即便运行时权限在手
            // （targetSdk 28 的 legacy 路径），低版本也无可查询的表。
            assertFalse("sdk=$sdk 已授权也不查（无表）", mediaStoreChannelVisible(sdk, true))
        }
    }

    @Test
    fun `边界对齐 API 29`() {
        assertFalse(mediaStoreChannelVisible(28, true))
        assertFalse(mediaStoreChannelVisible(29, false))
        assertTrue(mediaStoreChannelVisible(29, true))
    }
}
