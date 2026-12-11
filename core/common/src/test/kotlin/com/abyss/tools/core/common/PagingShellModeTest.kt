package com.abyss.tools.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * N-UI-004 §5.1 / FR-002~003 · 双壳派发判定与状态快照契约单测（纯 JVM）。
 *
 * - mode_matrix：flag 关 / 宽屏 / 详情页 → 一律旧壳（AC-001/002/004）；
 * - nav_state：tabIndex 0..3 可构造、越界 fail-closed（FR-003 / AC-024）；
 * - depth：detailDepth ≥ 1 语义（顶层 = 1）。
 */
class PagingShellModeTest {

    @Test // FR-002 / §6.4 / §6.5 · 双壳派发判定矩阵
    fun `flag 关闭时恒走旧壳`() {
        // flag 关：宽窄屏、任意深度都不改变结论（AC-001 逐字零回归）
        assertEquals(PagingShellMode.COMPOSE_LEGACY, pagingShellMode(flagEnabled = false, compactWidth = true, detailDepth = 1))
        assertEquals(PagingShellMode.COMPOSE_LEGACY, pagingShellMode(flagEnabled = false, compactWidth = false, detailDepth = 3))
    }

    @Test
    fun `flag 开启时仅窄屏顶层启用过渡壳`() {
        assertEquals(PagingShellMode.VIEW_PAGING, pagingShellMode(flagEnabled = true, compactWidth = true, detailDepth = 1))
        // 宽屏（≥600dp）：不启用，沿用 NavigationSuiteScaffold（§6.5）
        assertEquals(PagingShellMode.COMPOSE_LEGACY, pagingShellMode(flagEnabled = true, compactWidth = false, detailDepth = 1))
        // 详情页：回落旧壳分支，不双套并存（FR-002 / AC-002）
        assertEquals(PagingShellMode.COMPOSE_LEGACY, pagingShellMode(flagEnabled = true, compactWidth = true, detailDepth = 2))
    }

    @Test // FR-003 / AC-024 · tabIndex fail-closed
    fun `tabIndex 越界不得构造`() {
        (0..3).forEach { i ->
            val state = PagingNavState(tabIndex = i, detailDepth = 1, userInputEnabled = true, motionEnabled = true)
            assertEquals(i, state.tabIndex)
        }
        listOf(-1, 4, Int.MAX_VALUE).forEach { bad ->
            val e = assertThrows(IllegalArgumentException::class.java) {
                PagingNavState(tabIndex = bad, detailDepth = 1, userInputEnabled = true, motionEnabled = true)
            }
            assertTrue(e.message!!.contains("tabIndex"))
        }
    }

    @Test // 顶层深度语义：detailDepth ≥ 1，0 为非法
    fun `detailDepth 至少为顶层`() {
        val state = PagingNavState(tabIndex = 2, detailDepth = 3, userInputEnabled = false, motionEnabled = false)
        assertEquals(3, state.detailDepth)
        assertEquals(false, state.userInputEnabled)
        assertEquals(false, state.motionEnabled)
        assertThrows(IllegalArgumentException::class.java) {
            PagingNavState(tabIndex = 0, detailDepth = 0, userInputEnabled = true, motionEnabled = true)
        }
        assertThrows(IllegalArgumentException::class.java) {
            pagingShellMode(flagEnabled = true, compactWidth = true, detailDepth = 0)
        }
    }
}
