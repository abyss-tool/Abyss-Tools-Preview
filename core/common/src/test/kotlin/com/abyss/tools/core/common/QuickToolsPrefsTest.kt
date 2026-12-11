package com.abyss.tools.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * QuickToolsPrefs 归一化契约测试（N-UI-003 R08 / AC-011，纯 JVM）。
 *
 * 覆盖面：空值 / 空白 / 未知 id / 重复 / 超上限 / 全非法 / 默认值 /
 * 顺序保持 / trim —— 全部坏值 fail-closed 回默认表，绝不抛。
 */
class QuickToolsPrefsTest {

    private val catalog = ToolCatalog.allIds

    @Test
    fun `null 与空白回默认表`() {
        assertEquals(QuickToolsPrefs.DEFAULT, QuickToolsPrefs.normalize(null, catalog))
        assertEquals(QuickToolsPrefs.DEFAULT, QuickToolsPrefs.normalize("", catalog))
        assertEquals(QuickToolsPrefs.DEFAULT, QuickToolsPrefs.normalize("   ", catalog))
    }

    @Test
    fun `未知 id 静默丢弃，已知 id 保留`() {
        val raw = "${ToolCatalog.ID_TERMINAL},not-a-tool,${ToolCatalog.ID_MEDIA_LAB}"
        assertEquals(
            listOf(ToolCatalog.ID_TERMINAL, ToolCatalog.ID_MEDIA_LAB),
            QuickToolsPrefs.normalize(raw, catalog),
        )
    }

    @Test
    fun `重复 id 去重且保序`() {
        val raw = "${ToolCatalog.ID_SYS_CONTROL},${ToolCatalog.ID_TERMINAL},${ToolCatalog.ID_SYS_CONTROL}"
        assertEquals(
            listOf(ToolCatalog.ID_SYS_CONTROL, ToolCatalog.ID_TERMINAL),
            QuickToolsPrefs.normalize(raw, catalog),
        )
    }

    @Test
    fun `超上限截断到 8 条`() {
        val ids = ToolCatalog.tools.take(12).map { it.id }
        val result = QuickToolsPrefs.normalize(ids.joinToString(","), catalog)
        assertEquals(QuickToolsPrefs.MAX, result.size)
        assertEquals(ids.take(QuickToolsPrefs.MAX), result)
    }

    @Test
    fun `全非法回默认表不抛`() {
        assertEquals(
            QuickToolsPrefs.DEFAULT,
            QuickToolsPrefs.normalize("a,b,c,不存在的工具", catalog),
        )
    }

    @Test
    fun `默认表本身是合法且不超限的`() {
        assertEquals(4, QuickToolsPrefs.DEFAULT.size)
        assertTrue(QuickToolsPrefs.DEFAULT.all { it in catalog })
    }

    @Test
    fun `空段与空白项丢弃`() {
        val raw = " ,${ToolCatalog.ID_TERMINAL}, ,,"
        assertEquals(
            listOf(ToolCatalog.ID_TERMINAL),
            QuickToolsPrefs.normalize(raw, catalog),
        )
    }

    @Test
    fun `id 两侧空白 trim 后入列`() {
        assertEquals(
            listOf(ToolCatalog.ID_TERMINAL),
            QuickToolsPrefs.normalize("  ${ToolCatalog.ID_TERMINAL}  ", catalog),
        )
    }

    @Test
    fun `截断先到先得（后续未知与重复不影响已入列项）`() {
        val first = ToolCatalog.tools.take(8).map { it.id }
        val raw = first.joinToString(",") + ",ghost," + ToolCatalog.tools[8].id
        assertEquals(first, QuickToolsPrefs.normalize(raw, catalog))
    }
}
