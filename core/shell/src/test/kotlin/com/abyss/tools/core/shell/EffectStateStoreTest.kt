package com.abyss.tools.core.shell

import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * EffectStateStore 单测（U3，M3E 改版 §6.1）：
 *  - 覆盖语义（同 actionId 后写覆盖先写 —— 概览要「现在的状态」）；
 *  - counts 四分类（缺席类别计 0，不抛键缺失）；
 *  - ActionRunner 三种裁决路径（Applied / Blocked / Reverted）的就地登记。
 *
 * 单测隔离：每个用例前后 reset（object 登记簿是全局态，与 DiagnosticsLog
 * 同构 —— 失败断言不因残留状态误报）。
 */
class EffectStateStoreTest {

    @After
    fun tearDown() {
        EffectStateStore.reset()
    }

    private fun scope() = EffectScope(
        target = "测试目标",
        visibleTo = "测试可见范围",
        invalidatedBy = setOf("重启"),
        needsGuard = false,
        honestLabel = "测试诚实标注",
    )

    @Test
    fun `同 actionId 后写覆盖先写`() {
        EffectStateStore.record("battery.level", EffectStateStore.Outcome.APPLIED, 1_000L)
        EffectStateStore.record("battery.level", EffectStateStore.Outcome.REVERTED, 2_000L)

        val entry = EffectStateStore.entries.value["battery.level"]
        assertEquals(EffectStateStore.Outcome.REVERTED, entry?.outcome)
        assertEquals(2_000L, entry?.atMs)
    }

    @Test
    fun `counts 四分类缺席计零`() {
        EffectStateStore.record("a", EffectStateStore.Outcome.APPLIED, 1L)
        EffectStateStore.record("b", EffectStateStore.Outcome.BLOCKED, 2L)

        val counts = EffectStateStore.counts()
        assertEquals(1, counts[EffectStateStore.Outcome.APPLIED])
        assertEquals(0, counts[EffectStateStore.Outcome.REVERTED])
        assertEquals(1, counts[EffectStateStore.Outcome.BLOCKED])
        assertEquals(0, counts[EffectStateStore.Outcome.PROFILE_ONLY])
    }

    @Test
    fun `reset 清空全部登记`() {
        EffectStateStore.record("a", EffectStateStore.Outcome.APPLIED, 1L)
        EffectStateStore.reset()
        assertTrue(EffectStateStore.entries.value.isEmpty())
    }

    @Test
    fun `runner 裁决 Applied 就地登记`() = runTest {
        val action = VerifiedAction(
            id = "store.applied",
            scope = scope(),
            apply = { "ok" },
            verify = { "ok" },
            rollback = { },
        )
        ActionRunner(verifyDelaysMs = listOf(1L)).run(action)

        assertEquals(
            EffectStateStore.Outcome.APPLIED,
            EffectStateStore.entries.value["store.applied"]?.outcome,
        )
    }

    @Test
    fun `runner 裁决 Blocked 就地登记`() = runTest {
        val action = VerifiedAction(
            id = "store.blocked",
            scope = scope(),
            apply = { throw IllegalStateException("未就绪") },
            verify = { "never" },
            rollback = { },
        )
        ActionRunner(verifyDelaysMs = listOf(1L)).run(action)

        assertEquals(
            EffectStateStore.Outcome.BLOCKED,
            EffectStateStore.entries.value["store.blocked"]?.outcome,
        )
    }

    @Test
    fun `runner 裁决 Reverted 就地登记`() = runTest {
        val action = VerifiedAction(
            id = "store.reverted",
            scope = scope(),
            apply = { "ok" },
            verify = { "mismatch" },
            expect = { it == "ok" },  // 读回不一致 → 回滚路径（expect 默认恒真）
            rollback = { },
        )
        ActionRunner(verifyDelaysMs = listOf(1L)).run(action)

        assertEquals(
            EffectStateStore.Outcome.REVERTED,
            EffectStateStore.entries.value["store.reverted"]?.outcome,
        )
    }
}
