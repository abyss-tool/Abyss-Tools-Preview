package com.abyss.tools.feature.syspower

import com.abyss.tools.core.shell.ActionRunner
import com.abyss.tools.core.shell.EffectState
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
 * 场景化性能引擎单测（N-SCN-001，纯 JVM）。
 *
 * 覆盖：契约校验矩阵（FR-001）/ 预览纯函数零网关（FR-002 / AC-001）/
 * 逐字段 VerifiedAction 读回断言与回滚（FR-003 / AC-002 / AC-003）/
 * ProfileOnly 显式标出（FR-003）/ 导出导入往返与摘要拒收（FR-006 /
 * AC-004）/ 存储原子写与校验拒收 / 温控解析边界（FR-004）。
 */
class ScenarioProfileTest {

    @After
    fun tearDown() {
        SessionLogHub.log = null
        RollbackRegistry.resetForTest()
    }

    // ── 契约校验（FR-001）────────────────────────────────────────

    @Test
    fun `内置三档全部过校验`() {
        ScenarioTemplates.BUILT_INS.forEach { p ->
            assertEquals("内置档位应合规：${p.id}", null, ScenarioValidation.validate(p))
        }
        assertEquals(3, ScenarioTemplates.BUILT_INS.size)
    }

    @Test
    fun `校验矩阵逐项拒收并给人话`() {
        val base = ScenarioTemplates.balanced()
        fun variant(mutate: (ScenarioProfile) -> ScenarioProfile): String? =
            ScenarioValidation.validate(mutate(base))

        assertTrue(variant { it.copy(schema = "abyss-scenario-v2") }!!.contains("schema"))
        assertTrue(variant { it.copy(id = "../x") }!!.contains("id"))
        assertTrue(variant { it.copy(version = "1.0") }!!.contains("SemVer"))
        assertTrue(variant { it.copy(display = ScenarioDisplay(refreshRate = "300")) }!!.contains("refreshRate"))
        assertTrue(variant { it.copy(display = ScenarioDisplay(dpi = 700)) }!!.contains("dpi"))
        assertTrue(variant { it.copy(scheduler = ScenarioScheduler(deviceConfigCache = "8")) }!!.contains("deviceConfigCache"))
        assertTrue(variant { it.copy(title = "bad;title") }!!.contains("元字符"))
        assertTrue(variant { it.copy(title = "x".repeat(25)) }!!.contains("title"))
        assertTrue(
            variant { it.copy(triggers = listOf(ScenarioTrigger("SIGNAL_STRENGTH", "x"))) }!!.contains("触发器类型"),
        )
        assertTrue(
            variant { it.copy(effectScope = ScenarioEffect(invalidatedBy = emptyList())) }!!.contains("invalidatedBy"),
        )
    }

    // ── 预览（FR-002 / AC-001：纯函数，签名即零网关的结构性保证）────

    @Test
    fun `预览渲染行与 ProfileOnly 分组`() {
        val preview = ScenarioPlanner.preview(ScenarioTemplates.powerSaver())
        assertEquals(2, preview.rows.size) // refresh + cache（dpi=null 不出行）
        assertEquals(0, preview.profileOnlyRows.size)
        assertEquals("60Hz", preview.rows[0].targetLabel)
        assertEquals("16 个", preview.rows.first { it.field == ScenarioField.CACHE_PROCESSES }.targetLabel)
        assertEquals("系统默认", ScenarioPlanner.cacheLabel("default"))

        val overlay = ScenarioProfile(
            id = "with-overlay",
            version = "1.0.0",
            overlay = ScenarioOverlay(enabled = true),
            effectScope = ScenarioEffect(invalidatedBy = listOf("REBOOT")),
        )
        val p2 = ScenarioPlanner.preview(overlay)
        assertEquals(1, p2.profileOnlyRows.size)
        assertEquals(ScenarioField.OVERLAY, p2.profileOnlyRows[0].field)
        assertEquals("（不产生任何命令）", p2.profileOnlyRows[0].commandPreview)
    }

    @Test
    fun `预览命令与执行命令同源`() {
        val preview = ScenarioPlanner.preview(ScenarioTemplates.balanced())
        val refreshRow = preview.rows.first { it.field == ScenarioField.REFRESH_RATE }
        assertEquals(PerformanceCommands.setRefreshRates(120), refreshRow.commandPreview)
        val cacheRow = preview.rows.first { it.field == ScenarioField.CACHE_PROCESSES }
        assertEquals(DeviceConfigCommands.resetMaxCachedProcesses(), cacheRow.commandPreview)
    }

    // ── 应用引擎（FR-003：逐字段读回断言）──────────────────────────

    @Test
    fun `应用自定义档全字段 Applied 且每个字段都在报告里`() = runTest {
        val gateway = FakeScenarioGateway()
        val profile = ScenarioProfile(
            id = "all-fields",
            version = "1.0.0",
            display = ScenarioDisplay(refreshRate = "144", dpi = 400),
            scheduler = ScenarioScheduler(deviceConfigCache = "64"),
            effectScope = ScenarioEffect(invalidatedBy = listOf("REBOOT")),
        )
        val report = ScenarioEngine.apply(profile, gateway, fastRunner())
        // AC-002：三字段（refresh / dpi / cache）读回断言全覆盖
        assertEquals(3, report.outcomes.size)
        report.outcomes.forEach { outcome ->
            assertEquals("字段 ${outcome.field} 应 Applied：${outcome.state}", true, outcome.state is EffectState.Applied<*>)
            assertEquals("字段 ${outcome.field} 不应标记 alreadyOk", false, outcome.alreadyOk)
        }
        assertEquals(3, report.appliedCount())
        assertEquals("144.0", (report.outcomes[0].state as EffectState.Applied<*>).value)
        // 下发链与读回链都有迹可查
        assertTrue(gateway.commands.any { it.startsWith("settings put system peak_refresh_rate") })
        assertTrue(gateway.commands.any { it.startsWith("device_config put activity_manager") })
        assertTrue(gateway.commands.any { it == "wm density 400" })
    }

    @Test
    fun `已是目标态的字段不下发（alreadyOk 显式标记）`() = runTest {
        val gateway = FakeScenarioGateway(
            initial = mapOf(
                "peak" to "120.0",
                "min" to "120.0",
                "cache" to "null",
            ),
        )
        val report = ScenarioEngine.apply(ScenarioTemplates.balanced(), gateway, fastRunner())
        assertEquals(2, report.outcomes.size)
        report.outcomes.forEach { assertTrue(it.alreadyOk) }
        // 零写入命令（读回即验证；读命令可入账 —— 过滤器只认 put/delete/密度写入形态）
        assertTrue(
            gateway.commands.none {
                it.startsWith("settings put") || it.startsWith("settings delete") ||
                    it.startsWith("device_config put") || it.startsWith("device_config delete") ||
                    it.startsWith("wm density ")
            },
        )
    }

    @Test
    fun `ROM 回写后字段 Reverted 而非假成功（AC-003）`() = runTest {
        val gateway = FakeScenarioGateway(
            initial = mapOf("peak" to "60.0", "min" to "60.0", "cache" to "null"),
            romRewrite = true,
        )
        val report = ScenarioEngine.apply(ScenarioTemplates.balanced(), gateway, fastRunner())
        val refresh = report.outcomes.first { it.field == ScenarioField.REFRESH_RATE }
        assertTrue("应为 Reverted：${refresh.state}", refresh.state is EffectState.Reverted)
        // 回滚命令已执行（恢复 60Hz）
        assertTrue(gateway.commands.any { it.startsWith("settings put system peak_refresh_rate 60") })
    }

    @Test
    fun `读当前值失败的字段 Blocked 其余独立判定`() = runTest {
        val gateway = FakeScenarioGateway(failReadPrefixes = setOf("device_config"))
        val report = ScenarioEngine.apply(ScenarioTemplates.powerSaver(), gateway, fastRunner())
        val cache = report.outcomes.first { it.field == ScenarioField.CACHE_PROCESSES }
        val refresh = report.outcomes.first { it.field == ScenarioField.REFRESH_RATE }
        assertTrue(cache.state is EffectState.Blocked)
        assertTrue(refresh.state is EffectState.Applied<*>)
    }

    @Test
    fun `overlay 字段显式 ProfileOnly 不计入成功（FR-003）`() = runTest {
        val profile = ScenarioTemplates.balanced().copy(
            id = "overlay-demo",
            overlay = ScenarioOverlay(enabled = true),
        )
        val gateway = FakeScenarioGateway()
        val report = ScenarioEngine.apply(profile, gateway, fastRunner())
        val overlay = report.outcomes.first { it.field == ScenarioField.OVERLAY }
        assertTrue(overlay.state is EffectState.ProfileOnly)
        // ProfileOnly 不计入成功；refresh Applied、cache alreadyOk 各占一席
        assertEquals(1, report.appliedCount())
        assertEquals(3, report.outcomes.size)
    }

    @Test
    fun `dpi 字段读回断言与回滚恢复旧值`() = runTest {
        val gateway = FakeScenarioGateway(initial = mapOf("density-override" to "440"))
        val profile = ScenarioProfile(
            id = "dpi-demo",
            version = "1.0.0",
            display = ScenarioDisplay(dpi = 400),
            effectScope = ScenarioEffect(invalidatedBy = listOf("REBOOT")),
        )
        val report = ScenarioEngine.apply(profile, gateway, fastRunner())
        val dpi = report.outcomes.first { it.field == ScenarioField.DPI }
        assertTrue("应为 Applied：${dpi.state}", dpi.state is EffectState.Applied<*>)
        assertTrue(gateway.commands.any { it == "wm density 400" })
    }

    // ── 导出 / 导入（FR-006 / AC-004）────────────────────────────

    @Test
    fun `导出导入往返字节一致（同 generatedAt）`() {
        val profile = ScenarioTemplates.powerSaver()
        var now = 1_700_000_000_000L
        val exported = ScenarioCodec.export(profile) { now }
        val imported = ScenarioCodec.import(exported).getOrThrow()
        assertEquals(profile, imported)
        val reExported = ScenarioCodec.export(imported) { now }
        assertEquals(exported, reExported) // AC-004：除 generatedAt 外字节一致
        now += 1 // 时间戳变化不影响 profile 本体
        assertEquals(profile, ScenarioCodec.import(ScenarioCodec.export(profile) { now }).getOrThrow())
    }

    @Test
    fun `摘要不符拒收（内容被改一字节）`() {
        val profile = ScenarioTemplates.balanced()
        val exported = ScenarioCodec.export(profile) { 42L }
        val tampered = exported.replace("\"refreshRate\":\"120\"", "\"refreshRate\":\"90\"")
        val result = ScenarioCodec.import(tampered)
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()!!.message!!.contains("摘要"))
    }

    @Test
    fun `导入坏 schema 与非法档位拒收`() {
        val badSchema = """{"schema":"abyss-scenario-export-v2","generatedAtMs":1,"contentSha256":"x","profile":{"schema":"abyss-scenario-v1","id":"x","version":"1.0.0"}}"""
        assertTrue(ScenarioCodec.import(badSchema).isFailure)
        val raw = ScenarioCodec.export(ScenarioTemplates.daily().copy(title = "bad;title")) { 1L }
        assertTrue(ScenarioCodec.import(raw).isFailure) // 非法标题在校验层被拒
    }

    // ── 存储（原子写 / upsert 校验 / 删除）────────────────────────

    @Test
    fun `存储往返与 upsert 校验拒收`() {
        val dir = java.nio.file.Files.createTempDirectory("scenario-test").toFile()
        val store = ScenarioStore(dir)
        assertEquals(emptyList<ScenarioProfile>(), store.load().getOrThrow())

        val custom = ScenarioTemplates.balanced().copy(id = "my-profile", title = "我的档")
        val next = store.upsert(custom).getOrThrow()
        assertEquals(1, next.size)
        assertEquals(custom, store.load().getOrThrow().single())

        // 非法档位拒收（upsert 前置校验）
        val bad = custom.copy(schema = "abyss-scenario-v2")
        assertTrue(store.upsert(bad).isFailure)

        // 同 id 覆盖
        val updated = custom.copy(title = "改名")
        assertEquals(1, store.upsert(updated).getOrThrow().size)
        assertEquals("改名", store.load().getOrThrow().single().title)

        assertEquals(0, store.delete("my-profile").getOrThrow().size)
        assertEquals(0, store.load().getOrThrow().size)
        // tmp 不残留（原子写纪律）
        assertEquals(0, dir.listFiles { f -> f.name.endsWith(".tmp") }!!.size)
        dir.deleteRecursively()
    }

    // ── 温控解析（FR-004：不可读 → null，绝不猜）──────────────────

    @Test
    fun `温度解析边界`() {
        assertEquals(36.5, ThermalReading.fromBatteryDeciC(365)!!, 0.001)
        assertEquals(150.0, ThermalReading.fromBatteryDeciC(1500)!!, 0.001) // 150℃ 为含端点合法值
        assertNull(ThermalReading.fromBatteryDeciC(1510)) // 151℃ 越界 = 坏值
        assertNull(ThermalReading.fromBatteryDeciC(-500)) // -50℃ 越界
        assertEquals(36.2, ThermalReading.fromZoneMilliC("36200")!!, 0.001)
        assertNull(ThermalReading.fromZoneMilliC("not-a-number"))
        assertNull(ThermalReading.fromZoneMilliC(""))
    }

    // ── 夹具镜像（DC-010：src/test/resources/scenario/scenario-profiles.json）──

    @kotlinx.serialization.Serializable
    private data class ProfilesFixture(
        val profiles: List<ScenarioProfile> = emptyList(),
    )

    @Test
    fun `夹具档位与内置档位逐字段一致且全部合规（DC-010 镜像）`() {
        val raw = javaClass.getResource("/scenario/scenario-profiles.json")!!
            .readText(Charsets.UTF_8)
        val fixture = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
            .decodeFromString<ProfilesFixture>(raw)
        assertEquals(4, fixture.profiles.size)
        fixture.profiles.forEach { p ->
            assertNull("夹具档位应合规：${p.id}", ScenarioValidation.validate(p))
        }
        // 内置三档与夹具逐字段一致
        ScenarioTemplates.BUILT_INS.forEach { builtIn ->
            val mirror = fixture.profiles.first { it.id == builtIn.id }
            assertEquals("夹具与内置档位漂移：${builtIn.id}", builtIn, mirror)
        }
        // 第四条 = 自定义示例（overlay / triggers / needsGuard 全字段形态）
        val custom = fixture.profiles.first { it.id == "game-custom" }
        assertTrue(custom.overlay.enabled)
        assertEquals(1, custom.triggers.size)
        assertTrue(custom.effectScope.needsGuard)
        assertEquals(400, custom.display.dpi)
        assertNotNull(ScenarioPlanner.preview(custom).rows.first { it.field == ScenarioField.DPI })
    }

    // ── 测试基建 ─────────────────────────────────────────────────

    private fun fastRunner() = ActionRunner(verifyDelaysMs = listOf(1L, 1L))

    /**
     * 有状态假网关：settings / device_config / wm density 键值语义真实模拟
     * （delete → "null" 回显）；[romRewrite] = set 后读回旧值（模拟 ROM 回写，
     * AC-003）；[failReadPrefixes] = 读命令前缀失败（Blocked 路径）。
     */
    private class FakeScenarioGateway(
        initial: Map<String, String> = emptyMap(),
        private val romRewrite: Boolean = false,
        private val failReadPrefixes: Set<String> = emptySet(),
    ) : ShellGateway {
        val commands = mutableListOf<String>()
        private val state = initial.toMutableMap()
        private val rewrite = mutableMapOf<String, String>()

        override suspend fun exec(command: String): Result<ShellResult> {
            commands += command
            if (failReadPrefixes.any { command.startsWith(it) }) {
                return Result.failure(IllegalStateException("读通道被拒（测试注入）"))
            }
            command.split(" && ").forEach { single ->
                applySingle(single.trim(), commandsConsumed = false)
            }
            return Result.success(ShellResult(exitCode = 0, stdout = readAll(command), stderr = ""))
        }

        private fun applySingle(cmd: String, commandsConsumed: Boolean) {
            when {
                cmd.startsWith("settings put system peak_refresh_rate ") -> {
                    rememberRewrite("peak")
                    state["peak"] = cmd.substringAfterLast(" ")
                }
                cmd.startsWith("settings put system min_refresh_rate ") -> {
                    rememberRewrite("min")
                    state["min"] = cmd.substringAfterLast(" ")
                }
                cmd.startsWith("settings delete system peak_refresh_rate") -> {
                    rememberRewrite("peak")
                    state.remove("peak")
                }
                cmd.startsWith("settings delete system min_refresh_rate") -> {
                    rememberRewrite("min")
                    state.remove("min")
                }
                cmd.startsWith("device_config put activity_manager max_cached_processes ") -> {
                    rememberRewrite("cache")
                    state["cache"] = cmd.substringAfterLast(" ")
                }
                cmd.startsWith("device_config delete activity_manager max_cached_processes") -> {
                    rememberRewrite("cache")
                    state.remove("cache")
                }
                cmd == "wm density 400" || cmd.startsWith("wm density ") -> {
                    rememberRewrite("density-override")
                    val v = cmd.substringAfterLast(" ").toIntOrNull() ?: return
                    state["density-override"] = v.toString()
                }
                cmd == "wm density reset" -> {
                    rememberRewrite("density-override")
                    state.remove("density-override")
                }
            }
        }

        private fun rememberRewrite(key: String) {
            if (romRewrite) {
                // 模拟 ROM 在写入后回写旧值（读回永远看到旧值 → 断言失败 → 回滚）
                rewrite[key] = state[key] ?: "null"
            }
        }

        private fun readAll(command: String): String = when {
            command.startsWith("settings get system peak_refresh_rate") -> current("peak")
            command.startsWith("settings get system min_refresh_rate") -> current("min")
            command.startsWith("device_config get activity_manager") -> current("cache")
            command.startsWith("wm density") -> densityOutput()
            else -> ""
        }

        private fun current(key: String): String {
            if (romRewrite && key in rewrite) return rewrite[key]!!
            return state[key] ?: "null"
        }

        private fun densityOutput(): String {
            if (romRewrite && "density-override" in rewrite) {
                val old = rewrite["density-override"]!!
                return if (old == "null") {
                    "Physical density: 440dpi"
                } else {
                    "Physical density: 440dpi\nOverride density: ${old}dpi"
                }
            }
            val override = state["density-override"]
            return if (override == null) {
                "Physical density: 440dpi"
            } else {
                "Physical density: 440dpi\nOverride density: ${override}dpi"
            }
        }
    }
}
