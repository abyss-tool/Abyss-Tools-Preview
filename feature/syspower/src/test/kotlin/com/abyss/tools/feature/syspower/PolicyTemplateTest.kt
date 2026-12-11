package com.abyss.tools.feature.syspower

import com.abyss.tools.core.common.SemVer
import com.abyss.tools.core.shell.ActionRunner
import com.abyss.tools.core.shell.RollbackRegistry
import com.abyss.tools.core.shell.SessionLogHub
import com.abyss.tools.core.shell.ShellGateway
import com.abyss.tools.core.shell.ShellResult
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 权限策略模板单测（N-POL-001，纯 JVM）。
 *
 * 覆盖：模板契约校验矩阵（FR-001/002）/ 差异预览与实际下发指令逐条一致
 * （AC-001）/ 未知态跳过不猜 / VerifiedAction 读回断言与回滚（AC-002）/
 * 撤销接线（FR-007）/ 全链路零无障碍调用（AC-005 —— 命令层只走 pm/appops）。
 */
class PolicyTemplateTest {

    @After
    fun tearDown() {
        SessionLogHub.log = null
        RollbackRegistry.resetForTest()
    }

    // ── 契约校验（FR-001 / FR-002）────────────────────────────────

    @Test
    fun `内置三模板全部过校验`() {
        PolicyTemplates.BUILT_INS.forEach { t ->
            assertEquals("内置模板应合规：${t.id}", null, PolicyValidation.validate(t))
        }
        assertEquals(3, PolicyTemplates.BUILT_INS.size)
    }

    @Test
    fun `模板 JSON 往返解析与官方示例一致`() {
        val raw = """
            {"schema":"abyss-policy-v1","id":"payment-minimal","version":"1.0.0",
             "title":"支付最小化",
             "match":{"packages":["com.example.wallet"]},
             "runtimePermissions":{"grant":[],"revoke":["android.permission.CAMERA","android.permission.RECORD_AUDIO"]},
             "appOps":{"set":[{"op":"CAMERA","mode":"ignore"}]},
             "triggers":[{"type":"FOREGROUND_PACKAGE","value":"com.example.wallet","cooldownSec":60}],
             "effectScope":{"invalidatedBy":["REBOOT","ROM_REWRITE","REAUTHORIZE"],"needsGuard":false}}
        """.trimIndent()
        val parsed = PolicyParsers.parseTemplate(raw)
        assertNull(PolicyValidation.validate(parsed))
        assertEquals("payment-minimal", parsed.id)
        assertEquals(1, parsed.triggers.size)
        assertEquals(2, parsed.runtimePermissions.revoke.size)
    }

    @Test
    fun `校验矩阵逐项拒收并给人话`() {
        val base = PolicyTemplates.paymentMinimal()
        fun variant(mutate: (PolicyTemplate) -> PolicyTemplate): String? =
            PolicyValidation.validate(mutate(base))

        assertTrue(variant { it.copy(schema = "abyss-policy-v2") }!!.contains("schema"))
        assertTrue(variant { it.copy(id = "../x") }!!.contains("id"))
        assertTrue(variant { it.copy(version = "1.0") }!!.contains("SemVer"))
        assertTrue(variant { it.copy(match = PolicyMatch(packages = emptyList())) }!!.contains("packages 为空"))
        assertTrue(variant { it.copy(match = PolicyMatch(packages = listOf("com.*"))) }!!.contains("包名形态非法"))
        assertTrue(variant { it.copy(match = PolicyMatch(packages = listOf("single"))) }!!.contains("包名形态非法"))
        assertTrue(
            variant { it.copy(match = PolicyMatch(packages = listOf("com.a", "com.a"))) }!!.contains("重复"),
        )
        assertTrue(variant { it.copy(runtimePermissions = PolicyPerms(revoke = listOf("BAD PERM"))) }!!.contains("revoke"))
        assertTrue(
            variant {
                it.copy(
                    runtimePermissions = PolicyPerms(
                        grant = listOf("android.permission.CAMERA"),
                        revoke = listOf("android.permission.CAMERA"),
                    ),
                )
            }!!.contains("重叠"),
        )
        assertTrue(variant { it.copy(appOps = PolicyAppOpsSpec(set = listOf(PolicyAppOp("camera", "allow")))) }!!.contains("appop 名"))
        assertTrue(variant { it.copy(appOps = PolicyAppOpsSpec(set = listOf(PolicyAppOp("CAMERA", "toggle")))) }!!.contains("mode"))
        assertTrue(variant { it.copy(triggers = listOf(PolicyTrigger("SHAKE", "x"))) }!!.contains("触发器类型"))
        assertTrue(variant { it.copy(effectScope = PolicyEffectSpec(invalidatedBy = emptyList())) }!!.contains("invalidatedBy"))
    }

    // ── 差异预览（AC-001：预览与实际下发指令逐条一致）────────────────

    /** 内存假网关：命令 → 结果（可编程）；记录全部收到的命令。 */
    private class FakeGateway : ShellGateway {
        val commands = mutableListOf<String>()
        var responder: (String) -> ShellResult = { ShellResult(0, "", "") }

        override suspend fun exec(command: String): Result<ShellResult> {
            commands += command
            return runCatching { responder(command) }
        }
    }

    private fun grantedPerms(state: Map<String, Boolean>): (String, String) -> Boolean? = { _, perm ->
        state[perm]
    }

    private fun appOpModes(state: Map<String, String>): (String, String) -> String? = { _, op ->
        state[op]
    }

    @Test
    fun `预览操作序列与执行命令逐条一致（AC-001）`() {
        val template = PolicyTemplates.paymentMinimal()
        val plan = PolicyPlanner.plan(
            template,
            installedPackages = setOf("com.example.wallet"),
            grantedPerms = grantedPerms(
                mapOf(
                    "android.permission.CAMERA" to true,
                    "android.permission.RECORD_AUDIO" to true,
                ),
            ),
            appOpMode = appOpModes(mapOf("CAMERA" to "allow", "MICROPHONE" to "allow")),
        )

        // 差异：revoke 2 权限 + 2 个 appop（CAMERA/MICROPHONE → ignore）
        assertEquals(4, plan.operations.size)
        assertEquals(0, plan.skippedUnknown.size)
        assertEquals(0, plan.skippedPackages.size)

        // 预览命令 = 执行命令（同一 commandOf 单一事实源）
        val previewCommands = plan.operations.map { PolicyCommands.commandOf(it) }
        assertEquals(
            listOf(
                "pm revoke com.example.wallet android.permission.CAMERA",
                "pm revoke com.example.wallet android.permission.RECORD_AUDIO",
                "appops set com.example.wallet CAMERA ignore",
                "appops set com.example.wallet MICROPHONE ignore",
            ),
            previewCommands,
        )
    }

    @Test
    fun `已是目标态的操作不产生下发（差异预览语义）`() {
        val template = PolicyTemplates.socialBalance()
        val plan = PolicyPlanner.plan(
            template,
            installedPackages = setOf("com.example.chat"),
            grantedPerms = grantedPerms(mapOf("android.permission.ACCESS_FINE_LOCATION" to false)),
            appOpMode = appOpModes(mapOf("FINE_LOCATION" to "ignore")),
        )
        assertTrue("已达标 → 零操作", plan.operations.isEmpty())
    }

    @Test
    fun `未知态跳过并如实登记（不猜，spec 失败语义）`() {
        val template = PolicyTemplates.paymentMinimal()
        val plan = PolicyPlanner.plan(
            template,
            installedPackages = setOf("com.example.wallet"),
            grantedPerms = grantedPerms(emptyMap()), // 全未知
            appOpMode = appOpModes(emptyMap()),
        )
        assertTrue(plan.operations.isEmpty())
        assertEquals(4, plan.skippedUnknown.size)
        assertTrue(plan.skippedUnknown.all { it.contains("未知") })
    }

    @Test
    fun `未安装包跳过并登记（不猜默认）`() {
        val template = PolicyTemplates.gameFocus()
        val plan = PolicyPlanner.plan(
            template,
            installedPackages = emptySet(),
            grantedPerms = grantedPerms(emptyMap()),
            appOpMode = appOpModes(emptyMap()),
        )
        assertTrue(plan.operations.isEmpty())
        assertEquals(listOf("com.example.game"), plan.skippedPackages)
    }

    // ── VerifiedAction 读回断言与撤销（AC-002 / FR-007 / AC-005）────

    @Test
    fun `grant 走读回断言一致即 Applied 且命令只走 pm 通道（AC-005）`() = runTest {
        val gateway = FakeGateway()
        var cameraState = "false"
        gateway.responder = { command ->
            when {
                command.startsWith("pm grant") -> {
                    cameraState = "true"
                    ShellResult(0, "", "")
                }
                command.startsWith("pm check-permission") ->
                    ShellResult(0, "granted=$cameraState\n", "")
                else -> ShellResult(1, "", "unexpected: $command")
            }
        }
        val op = PolicyOperation.GrantPerm("com.example.wallet", "android.permission.CAMERA")
        val state = ActionRunner(verifyDelaysMs = listOf(1L)).run(PolicyVerifiedActions.forOperation(op, gateway))

        assertTrue(state is com.abyss.tools.core.shell.EffectState.Applied<*>)
        // 全链路零无障碍：只出现 pm 命令
        assertTrue(gateway.commands.all { it.startsWith("pm ") })
    }

    @Test
    fun `读回不一致触发 rollback 且最终状态一致（AC-002）`() = runTest {
        val gateway = FakeGateway()
        // apply 后系统回写丢状态 → check 恒 false → verify 不一致 → 回滚（revoke）
        gateway.responder = { command ->
            when {
                command.startsWith("pm grant") -> ShellResult(0, "", "")
                command.startsWith("pm revoke") -> ShellResult(0, "", "")
                command.startsWith("pm check-permission") -> ShellResult(0, "granted=false\n", "")
                else -> ShellResult(1, "", "unexpected")
            }
        }
        val op = PolicyOperation.GrantPerm("com.example.wallet", "android.permission.CAMERA")
        val state = ActionRunner(verifyDelaysMs = listOf(1L)).run(PolicyVerifiedActions.forOperation(op, gateway))

        assertTrue(state is com.abyss.tools.core.shell.EffectState.Reverted)
        // 回滚命令确实发出（pm revoke）
        assertTrue(gateway.commands.any { it.startsWith("pm revoke") })
    }

    @Test
    fun `declareUndoable 挂会话元数据并注册可消费的逆动作（FR-007）`() = runTest {
        val gateway = FakeGateway()
        var granted = false
        gateway.responder = { command ->
            when {
                command.startsWith("pm grant") -> { granted = true; ShellResult(0, "", "") }
                command.startsWith("pm revoke") -> { granted = false; ShellResult(0, "", "") }
                command.startsWith("pm check-permission") -> ShellResult(0, "granted=$granted\n", "")
                else -> ShellResult(1, "", "unexpected")
            }
        }
        val log = com.abyss.tools.core.shell.SessionLog(file = null)
        SessionLogHub.log = log

        val op = PolicyOperation.RevokePerm("com.example.wallet", "android.permission.CAMERA")
        granted = true
        val action = PolicyVerifiedActions.declareUndoable(op, gateway)
        val runner = ActionRunner(verifyDelaysMs = listOf(1L))
        val state = runner.run(action)

        assertTrue(state is com.abyss.tools.core.shell.EffectState.Applied<*>)
        // 会话事件：reversible + rollbackRef
        val event = log.events().single()
        assertTrue(event.reversible)
        assertEquals("syspower.policy.com.example.wallet.revoke.android.permission.CAMERA", event.rollbackRef)
        assertEquals("syspower", event.toolId)
        // 逆动作已注册且可消费（撤销走 grant + 读回断言）
        val ref = event.rollbackRef!!
        assertTrue(RollbackRegistry.isRegistered(ref))
        val undo = com.abyss.tools.core.shell.UndoCenter(log, runner).undo(event.id)
        assertTrue(undo is com.abyss.tools.core.shell.UndoOutcome.Done)
        // 撤销 Revoke = 逆操作 Grant → 读回断言通过后权限恢复授予态
        assertEquals(true, granted)
    }

    @Test
    fun `appops 操作读回断言与恢复默认通道`() = runTest {
        val gateway = FakeGateway()
        var mode = "allow"
        gateway.responder = { command ->
            when {
                command.startsWith("appops set") -> {
                    mode = command.substringAfterLast(" ")
                    ShellResult(0, "", "")
                }
                command.startsWith("appops get") -> ShellResult(0, "Camera app op: $mode\n", "")
                else -> ShellResult(1, "", "unexpected: $command")
            }
        }
        val op = PolicyOperation.SetAppOp("com.example.wallet", "CAMERA", "ignore")
        val state = ActionRunner(verifyDelaysMs = listOf(1L)).run(PolicyVerifiedActions.forOperation(op, gateway))

        assertTrue(state is com.abyss.tools.core.shell.EffectState.Applied<*>)
        assertEquals("ignore", mode)
        // 逆操作 = 恢复 default
        assertEquals("appops set com.example.wallet CAMERA default", PolicyCommands.commandOf(PolicyCommands.reverseOf(op)))
        // AC-005：零无障碍 —— 只走 appops 通道
        assertTrue(gateway.commands.all { it.startsWith("appops ") })
    }
}

// ── 夹具镜像（DC-010：src/test/resources/policy/policy-templates.json）───

/** 夹具外壳：templates[] 数组（与 tools/policy_contract_test.py 同源）。 */
@kotlinx.serialization.Serializable
private data class PolicyTemplatesFixture(
    val templates: List<PolicyTemplate> = emptyList(),
)

class PolicyTemplateFixtureTest {

    @Test
    fun `夹具三模板与内置模板逐字段一致且全部合规（DC-010 镜像）`() {
        val raw = javaClass.getResource("/policy/policy-templates.json")!!
            .readText(Charsets.UTF_8)
        val fixture = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
            .decodeFromString<PolicyTemplatesFixture>(raw)
        assertEquals(PolicyTemplates.BUILT_INS.size, fixture.templates.size)
        fixture.templates.forEach { t ->
            assertEquals("夹具模板应合规：${t.id}", null, PolicyValidation.validate(t))
            val builtIn = PolicyTemplates.BUILT_INS.first { it.id == t.id }
            assertEquals("夹具与内置模板漂移：${t.id}", builtIn, t)
        }
    }
}
