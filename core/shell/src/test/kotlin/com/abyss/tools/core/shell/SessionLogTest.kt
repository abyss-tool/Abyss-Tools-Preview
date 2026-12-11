package com.abyss.tools.core.shell

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * 统一会话日志与撤销中心单测（N-EXP-002，纯 JVM）。
 *
 * 覆盖：JSONL 编解码往返 / 坏行跳过（AC-003）/ 追加与裁剪 / purge 留痕
 * （FR-006）/ declare 富元数据一次性消费 / ActionRunner 终态自动入账
 * （FR-002）/ 撤销链读回断言与拒绝语义（FR-003）。
 */
class SessionLogTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun scope() = EffectScope(
        target = "测试目标",
        visibleTo = "测试可见范围",
        invalidatedBy = setOf("重启", "ROM 回写"),
        needsGuard = false,
        honestLabel = "测试诚实标注",
    )

    private fun event(
        actionId: String = "syspower.test.grant",
        outcome: SessionOutcome = SessionOutcome.APPLIED,
        reversible: Boolean = false,
        rollbackRef: String? = null,
        actor: SessionActor = SessionActor.USER,
    ) = SessionEvent(
        id = "id-${System.nanoTime()}",
        actionId = actionId,
        toolId = "syspower",
        atMs = 1_700_000_000_000L,
        outcome = outcome,
        note = "单测事件",
        actor = actor,
        reversible = reversible,
        rollbackRef = rollbackRef,
    )

    // ── 编解码（AC-003 前置：往返保真）────────────────────────────────

    @Test
    fun `编解码往返字段逐项一致（含转义字符）`() {
        val origin = event(
            actionId = "disguise.battery-spoof",
            outcome = SessionOutcome.REVERTED,
            reversible = true,
            rollbackRef = "ref-1",
            actor = SessionActor.UNDO,
        ).let { it.copy(note = "带\"引号\"与\\反斜杠\n换行\t制表") }
        val decoded = SessionLogCodec.decode(SessionLogCodec.encode(origin))
        assertNotNull(decoded)
        assertEquals(origin, decoded)
    }

    @Test
    fun `坏 JSON 行返回 null 且不抛异常`() {
        assertNull(SessionLogCodec.decode(""))
        assertNull(SessionLogCodec.decode("not json"))
        assertNull(SessionLogCodec.decode("{\"id\":}"))
        assertNull(SessionLogCodec.decode("{\"id\":\"a\",\"actionId\":\"b\",\"toolId\":\"c\",\"atMs\":1}"))
        // 缺 outcome 枚举 / 未知枚举值 → null（fail-closed）
        assertNull(
            SessionLogCodec.decode(
                "{\"id\":\"a\",\"actionId\":\"b\",\"toolId\":\"c\",\"atMs\":1," +
                    "\"outcome\":\"NOPE\",\"note\":\"n\",\"reversible\":false}",
            ),
        )
        // 非法转义 → null
        assertNull(
            SessionLogCodec.decode(
                "{\"id\":\"a\\q\",\"actionId\":\"b\",\"toolId\":\"c\",\"atMs\":1," +
                    "\"outcome\":\"APPLIED\",\"note\":\"n\",\"reversible\":false}",
            ),
        )
    }

    @Test
    fun `rollbackRef null 与字符串两种形态都可解码`() {
        val withNull = event().copy(rollbackRef = null)
        val withRef = event().copy(rollbackRef = "ref-x")
        assertNull(SessionLogCodec.decode(SessionLogCodec.encode(withNull))!!.rollbackRef)
        assertEquals("ref-x", SessionLogCodec.decode(SessionLogCodec.encode(withRef))!!.rollbackRef)
    }

    // ── SessionLog 本体 ─────────────────────────────────────────────

    @Test
    fun `append 落盘后 load 完整回放且坏行跳过计数`() {
        val file = tmp.newFile("session-log.jsonl")
        val log = SessionLog(file = file)
        val good = event(actionId = "a.one")
        val good2 = event(actionId = "a.two")
        log.append(good)
        log.append(good2)
        // 手工塞一行坏 JSON（模拟外部篡改）
        file.appendText("{\"broken\": \n", Charsets.UTF_8)

        val reloaded = SessionLog(file = file)
        reloaded.load().getOrThrow()
        assertEquals(2, reloaded.events().size)
        assertEquals(1, reloaded.badLines)
        assertEquals("a.one", reloaded.events().first().actionId)
    }

    @Test
    fun `内存条数超上限即裁剪最旧（默认 500）`() {
        val log = SessionLog(file = null, maxEntries = 3)
        repeat(5) { n -> log.append(event(actionId = "a.$n")) }
        assertEquals(3, log.events().size)
        assertEquals("a.2", log.events().first().actionId)
        assertEquals("a.4", log.events().last().actionId)
    }

    @Test
    fun `purge 清空全部事件并留下 PURGED 留痕（FR-006）`() {
        val file = tmp.newFile("session-log.jsonl")
        val log = SessionLog(file = file)
        log.append(event())
        log.append(event())
        val marker = log.purge().getOrThrow()

        assertEquals(1, log.events().size)
        assertEquals(SessionOutcome.PURGED, log.events().single().outcome)
        assertEquals(SessionOutcome.PURGED, marker.outcome)

        // 落盘同样只剩留痕行
        val reloaded = SessionLog(file = file)
        reloaded.load().getOrThrow()
        assertEquals(1, reloaded.events().size)
        assertEquals(SessionOutcome.PURGED, reloaded.events().single().outcome)
    }

    @Test
    fun `append 落盘失败保留内存态并暴露 lastWriteError`() {
        // 用一个「目录当文件」的路径制造写失败
        val dir = tmp.newFolder("not-a-file")
        val log = SessionLog(file = dir)
        val result = log.append(event())
        assertTrue(result.isFailure)
        assertEquals(1, log.events().size)
        assertNotNull(log.lastWriteError)
    }

    // ── ActionRunner 终态自动入账（FR-002）──────────────────────────

    @Test
    fun `ActionRunner 终态经 SessionLogHub 自动入账且 declare 一次性消费`() = runTest {
        val log = SessionLog(file = null)
        SessionLogHub.log = log
        try {
            val action = VerifiedAction(
                id = "syspower.policy.grant",
                scope = scope(),
                apply = {},
                verify = { "granted" },
                rollback = {},
            )
            SessionLogHub.declare(
                action.id,
                SessionDeclaration(
                    toolId = "syspower",
                    reversible = true,
                    rollbackRef = "rb-1",
                ),
            )
            val state = ActionRunner(verifyDelaysMs = listOf(1L)).run(action)

            assertTrue(state is EffectState.Applied<*>)
            val events = log.events()
            assertEquals(1, events.size)
            val ev = events.single()
            assertEquals("syspower.policy.grant", ev.actionId)
            assertEquals("syspower", ev.toolId)
            assertEquals(SessionOutcome.APPLIED, ev.outcome)
            assertTrue(ev.reversible)
            assertEquals("rb-1", ev.rollbackRef)
        } finally {
            SessionLogHub.log = null
        }
    }

    @Test
    fun `未 declare 的动作按 actionId 前缀推导 toolId 且不可撤销`() = runTest {
        val log = SessionLog(file = null)
        SessionLogHub.log = log
        try {
            val action = VerifiedAction(
                id = "disguise.battery-spoof",
                scope = scope(),
                apply = { throw IllegalStateException("Shizuku 未就绪") },
                verify = { "x" },
                rollback = {},
            )
            ActionRunner(verifyDelaysMs = listOf(1L)).run(action)

            val ev = log.events().single()
            assertEquals(SessionOutcome.BLOCKED, ev.outcome)
            assertEquals("disguise", ev.toolId)
            assertFalse(ev.reversible)
            assertNull(ev.rollbackRef)
            assertTrue(ev.note.contains("命令下发失败"))
        } finally {
            SessionLogHub.log = null
        }
    }

    // ── 撤销中心（FR-003 / AC-001 / AC-004）─────────────────────────

    @Test
    fun `撤销走 verify 读回断言且撤销事件 actor=UNDO`() = runTest {
        RollbackRegistry.resetForTest()
        val log = SessionLog(file = null)
        val undoCenter = UndoCenter(log = log, runner = ActionRunner(verifyDelaysMs = listOf(1L)))
        SessionLogHub.log = log
        try {
            // ① 正向动作（可撤销，注册逆动作）
            var current = "granted"
            val forward = VerifiedAction(
                id = "syspower.policy.grant",
                scope = scope(),
                apply = { current = "granted" },
                verify = { current },
                rollback = { current = "default" },
            )
            log.declare(
                forward.id,
                SessionDeclaration(toolId = "syspower", reversible = true, rollbackRef = "rb-grant"),
            )
            val applied = ActionRunner(verifyDelaysMs = listOf(1L)).run(forward)
            assertTrue(applied is EffectState.Applied<*>)
            undoCenter.register("rb-grant") {
                VerifiedAction(
                    id = "undo.rb-grant",
                    scope = scope(),
                    apply = { current = "default" },
                    verify = { if (current == "default") Unit else null },
                    rollback = { current = "granted" },
                )
            }
            val originalEvent = log.events().single { it.reversible }

            // ② 撤销：逆动作 apply+verify 读回通过
            val outcome = undoCenter.undo(originalEvent.id)
            assertTrue(outcome is UndoOutcome.Done)
            assertEquals("default", current)

            // ③ 撤销事件入账：actor=UNDO，不可再撤销（防乒乓）
            val undoEvent = log.events().last { it.actionId == "undo.rb-grant" }
            assertEquals(SessionActor.UNDO, undoEvent.actor)
            assertFalse(undoEvent.reversible)
        } finally {
            SessionLogHub.log = null
            RollbackRegistry.resetForTest()
        }
    }

    @Test
    fun `回滚读回不一致撤销失败且不假装已撤销`() = runTest {
        RollbackRegistry.resetForTest()
        val log = SessionLog(file = null)
        val undoCenter = UndoCenter(log = log, runner = ActionRunner(verifyDelaysMs = listOf(1L)))
        var current = "granted"
        val forward = event(actionId = "syspower.policy.grant", reversible = true, rollbackRef = "rb-x")
        log.append(forward)
        undoCenter.register("rb-x") {
            VerifiedAction(
                id = "undo.rb-x",
                scope = scope(),
                apply = { current = "default" },
                verify = { null }, // 读回不一致（读不到）→ Reverted → Failed
                rollback = { current = "granted" },
            )
        }
        val outcome = undoCenter.undo(forward.id)
        assertTrue(outcome is UndoOutcome.Failed)
        // 原事件保留（仍可从日志看到）
        assertTrue(log.events().any { it.id == forward.id })
    }

    @Test
    fun `不可撤销事件与过期引用均拒绝且给出原因（AC-004）`() = runTest {
        RollbackRegistry.resetForTest()
        val log = SessionLog(file = null)
        val undoCenter = UndoCenter(log = log, runner = ActionRunner(verifyDelaysMs = listOf(1L)))

        // ① reversible=false → 拒绝
        val nonReversible = event()
        log.append(nonReversible)
        val refused1 = undoCenter.undo(nonReversible.id)
        assertTrue(refused1 is UndoOutcome.Refused)

        // ② 引用未注册（进程重启后形态）→ 拒绝
        val expired = event(reversible = true, rollbackRef = "rb-gone")
        log.append(expired)
        val refused2 = undoCenter.undo(expired.id)
        assertTrue(refused2 is UndoOutcome.Refused)
        assertTrue((refused2 as UndoOutcome.Refused).reason.contains("过期"))

        // ③ 事件不存在 → 拒绝
        val refused3 = undoCenter.undo("no-such-id")
        assertTrue(refused3 is UndoOutcome.Refused)
    }

    @Test
    fun `人话出口映射三类撤销结果`() {
        val ev = event()
        val appliedStub = EffectState.Applied<Any?>(
            value = null,
            verifiedAtMs = 0L,
            scope = scope(),
        )
        assertTrue(UndoOutcome.Done(ev, appliedStub).humanMessage().contains("已撤销"))
        assertTrue(UndoOutcome.Refused("原因").humanMessage().contains("无法撤销"))
        assertTrue(UndoOutcome.Failed(ev, "失败原因").humanMessage().contains("撤销失败"))
    }
}
