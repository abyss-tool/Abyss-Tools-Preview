package com.abyss.tools.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 工具目录搜索（N-SRCH-001）单元测试 —— 纯 JVM，与 ToolCatalog 同源。
 *
 * 断言基线（目录会增删，选稳定断言）：
 *  - 空白关键词 = 浏览态全量；
 *  - 中文标题 / 英文 id / 插件 id / 分类命中；
 *  - 大小写不敏感 + 首尾空白容忍；
 *  - 结果保持目录注册序（目录序即语义，不按相关性重排）。
 */
class ToolSearchTest {

    @Test
    fun `空关键词返回全量目录`() {
        assertEquals(ToolCatalog.tools, ToolCatalog.search(""))
    }

    @Test
    fun `纯空白关键词视为浏览态返回全量`() {
        assertEquals(ToolCatalog.tools.size, ToolCatalog.search("   ").size)
    }

    @Test
    fun `中文标题命中`() {
        val ids = ToolCatalog.search("二维码").map { it.id }
        assertEquals(listOf(ToolCatalog.ID_QR_CRAFT), ids)
    }

    @Test
    fun `英文 id 命中且大小写不敏感`() {
        val ids = ToolCatalog.search("APP-MANAGER").map { it.id }
        assertEquals(listOf(ToolCatalog.ID_APP_MANAGER), ids)
    }

    @Test
    fun `插件 id 命中`() {
        val ids = ToolCatalog.search("abyss-plugin-linux").map { it.id }
        assertTrue("应命中 Linux 运行环境", "linux-runtime" in ids)
    }

    @Test
    fun `大写插件 id 同样命中`() {
        val ids = ToolCatalog.search("ABYSS-PLUGIN-LINUX").map { it.id }
        assertTrue("搜索应大小写不敏感", "linux-runtime" in ids)
    }

    @Test
    fun `关键词首尾空白不干扰匹配`() {
        val ids = ToolCatalog.search("  二维码  ").map { it.id }
        assertEquals(listOf(ToolCatalog.ID_QR_CRAFT), ids)
    }

    @Test
    fun `分类标题命中该分类工具`() {
        // 「伪装」命中伪装与隐私分类：四件套 + 隐私守卫（无跨类误伤）
        val ids = ToolCatalog.search("伪装").map { it.id }
        assertEquals(
            listOf(
                ToolCatalog.ID_BATTERY_DISGUISE,
                ToolCatalog.ID_LOCATION_DISGUISE,
                ToolCatalog.ID_SIGNAL_DISGUISE,
                ToolCatalog.ID_MODEL_DISGUISE,
                ToolCatalog.ID_PRIVACY_GUARD,
            ),
            ids,
        )
    }

    @Test
    fun `无命中返回空列表`() {
        assertTrue(ToolCatalog.search("NoSuchToolXYZ").isEmpty())
    }

    @Test
    fun `结果保持目录注册序`() {
        // 目录序即语义：跨分类命中也不重排（不按相关性排序）
        val results = ToolCatalog.search("guard")
        assertTrue(ToolCatalog.tools.containsAll(results))
        assertEquals(
            results,
            results.sortedBy { ToolCatalog.tools.indexOf(it) },
        )
    }

    @Test
    fun `搜索不产生目录外条目`() {
        // 防御未来实现漂移：搜索结果必须是全量目录的子集
        val results = ToolCatalog.search("终端")
        assertTrue(ToolCatalog.tools.containsAll(results))
        assertTrue(ToolCatalog.ID_TERMINAL in results.map { it.id })
    }
}
