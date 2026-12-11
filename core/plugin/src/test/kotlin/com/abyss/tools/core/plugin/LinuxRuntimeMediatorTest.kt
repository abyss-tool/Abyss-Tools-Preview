package com.abyss.tools.core.plugin

import com.abyss.tools.core.common.SemVer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 错误码映射：按码前缀路由、表外码 fail-closed、回退判定。 */
class LinuxErrorsTest {

    @Test
    fun `按码前缀解析插件回传的异常文本`() {
        val error = LinuxErrors.parse("[E_GRANT_EXPIRED] grant 已过期（TTL ≤ 300s），请向宿主重新申领")
        assertNotNull(error)
        assertEquals("E_GRANT_EXPIRED", error!!.code)
        // 人话提示以插件回传的为准
        assertTrue(error.humanHint.startsWith("grant 已过期"))
        assertTrue(error.recoverable)
        assertEquals(LinuxRuntimeRemedy.RETRY, error.remedy)
    }

    @Test
    fun `提示为空时回退表内人话`() {
        val error = LinuxErrors.parse("[E_SHIZUKU_NOT_GRANTED]")!!
        assertEquals("请为 Linux 插件单独授权一次", error.humanHint)
        assertEquals(LinuxRuntimeRemedy.AUTHORIZE_SHIZUKU, error.remedy)
    }

    @Test
    fun `无码前缀返回 null`() {
        assertNull(LinuxErrors.parse("普通异常"))
        assertNull(LinuxErrors.parse(null))
        assertNull(LinuxErrors.parse("[E_] 形态不完整"))
    }

    @Test
    fun `表外码按未知错误处理且不可恢复`() {
        val error = LinuxErrors.parse("[E_NOT_IN_TABLE] 随便写的码")!!
        assertEquals("E_NOT_IN_TABLE", error.code)
        assertEquals(LinuxErrors.UNKNOWN_HINT, error.humanHint)
        assertFalse(error.recoverable)
        assertEquals(LinuxRuntimeRemedy.NONE, error.remedy)
    }

    @Test
    fun `授权与运行环境类错误迫使终端回退，会话内瞬时错误不回退`() {
        assertTrue(LinuxErrors.forcesLocalFallback("E_PTY_UNSUPPORTED"))
        assertTrue(LinuxErrors.forcesLocalFallback("E_RUNTIME_DEAD"))
        assertTrue(LinuxErrors.forcesLocalFallback("E_SHIZUKU_NOT_GRANTED"))
        assertFalse(LinuxErrors.forcesLocalFallback("E_EXEC_TIMEOUT"))
        assertFalse(LinuxErrors.forcesLocalFallback("E_CONCURRENT_LIMIT"))
        assertFalse(LinuxErrors.forcesLocalFallback(LinuxErrors.UNKNOWN_CODE))
    }
}

/** 状态归约：安装 → 连接 → 宿主版本 → 资产 → 自检结论，逐级 fail-closed。 */
class LinuxRuntimeStatusReducerTest {

    private val installed: SemVer = SemVer.parse("0.4.0")!!

    private fun snapshot(
        shizukuState: String = "GRANTED",
        assetsReady: Boolean = true,
        probeSummary: String = "SANDBOX:app_sandbox:OK",
        hostApi: Int = 2,
    ) = LinuxRuntimeSnapshot(
        pluginVersion = "0.4.0",
        hostApi = hostApi,
        domains = listOf("PROOT_USERLAND", "QEMU_VM"),
        assetsReady = assetsReady,
        shizukuState = shizukuState,
        probeSummary = probeSummary,
        engineVersions = mapOf("proot" to "5.1.0"),
    )

    @Test
    fun `未安装即引导安装`() {
        val status = LinuxRuntimeStatusReducer.reduce(null, snapshot())
        assertEquals(LinuxRuntimePhase.NOT_INSTALLED, status.phase)
        assertEquals(LinuxRuntimeRemedy.INSTALL, status.remedy)
        assertFalse(status.isReady)
    }

    @Test
    fun `已安装但连不上按未运行处理并保留失败原因`() {
        val status = LinuxRuntimeStatusReducer.reduce(installed, null, "连接超时")
        assertEquals(LinuxRuntimePhase.NOT_RUNNING, status.phase)
        assertEquals("连接超时", status.reason)
        assertEquals(installed, status.installedVersion)
        assertEquals(LinuxRuntimeRemedy.RETRY, status.remedy)
    }

    @Test
    fun `插件要求的宿主 API 更高时引导升级主壳`() {
        val status = LinuxRuntimeStatusReducer.reduce(installed, snapshot(hostApi = 3), hostApiVersion = 2)
        assertEquals(LinuxRuntimePhase.NOT_READY, status.phase)
        assertEquals(LinuxRuntimeRemedy.UPGRADE_HOST, status.remedy)
    }

    @Test
    fun `资产未就绪引导打开 Linux 插件`() {
        val status = LinuxRuntimeStatusReducer.reduce(installed, snapshot(assetsReady = false))
        assertEquals(LinuxRuntimeRemedy.OPEN_PLUGIN, status.remedy)
        assertFalse(status.assetsReady)
        assertFalse(status.isReady)
    }

    @Test
    fun `尚未自检不判为不可用而是放行首次会话`() {
        for (raw in listOf("NOT_RUN", "")) {
            val status = LinuxRuntimeStatusReducer.reduce(installed, snapshot(probeSummary = raw))
            assertTrue(status.isReady)
            assertTrue(status.ptySupported)
            assertEquals(LinuxRuntimeStatusReducer.HOST_TYPE_UNKNOWN, status.hostType)
        }
    }

    @Test
    fun `应用沙箱自检通过即就绪且不依赖 Shizuku`() {
        val status = LinuxRuntimeStatusReducer.reduce(installed, snapshot(shizukuState = "NOT_INSTALLED"))
        assertTrue(status.isReady)
        assertTrue(status.ptySupported)
        assertEquals(LinuxRuntimeStatusReducer.HOST_TYPE_APP_SANDBOX, status.hostType)
        assertEquals(LinuxRuntimeRemedy.NONE, status.remedy)
        assertEquals("0.4.0", status.pluginVersion)
        assertEquals(listOf("PROOT_USERLAND", "QEMU_VM"), status.domains)
    }

    @Test
    fun `Shizuku 宿主就绪但不支持交互终端`() {
        val status = LinuxRuntimeStatusReducer.reduce(installed, snapshot(probeSummary = "SHELL:uid2000:OK"))
        assertTrue(status.isReady)
        assertFalse(status.ptySupported)
        assertEquals(LinuxRuntimeStatusReducer.HOST_TYPE_SHIZUKU, status.hostType)
    }

    @Test
    fun `Shizuku 宿主授权被撤销时引导重新授权`() {
        val status = LinuxRuntimeStatusReducer.reduce(
            installed,
            snapshot(shizukuState = "REVOKED", probeSummary = "SHELL:uid2000:OK"),
        )
        assertEquals(LinuxRuntimePhase.NOT_READY, status.phase)
        assertEquals(LinuxRuntimeRemedy.AUTHORIZE_SHIZUKU, status.remedy)
    }

    @Test
    fun `沙箱被拦且 Shizuku 未运行引导启动 Shizuku`() {
        val status = LinuxRuntimeStatusReducer.reduce(
            installed,
            snapshot(shizukuState = "NOT_RUNNING", probeSummary = "BLOCKED::E_SHIZUKU_NOT_RUNNING"),
        )
        assertEquals(LinuxRuntimePhase.NOT_READY, status.phase)
        assertEquals(LinuxRuntimeRemedy.START_SHIZUKU, status.remedy)
    }

    @Test
    fun `沙箱被拦且未授权引导授权`() {
        val status = LinuxRuntimeStatusReducer.reduce(
            installed,
            snapshot(shizukuState = "NOT_GRANTED", probeSummary = "BLOCKED::E_SHIZUKU_NOT_GRANTED"),
        )
        assertEquals(LinuxRuntimeRemedy.AUTHORIZE_SHIZUKU, status.remedy)
    }

    @Test
    fun `其它拦截原因归约为降级`() {
        val status = LinuxRuntimeStatusReducer.reduce(
            installed,
            snapshot(probeSummary = "BLOCKED::E_PROBE_PTRACE_BLOCKED"),
        )
        assertEquals(LinuxRuntimePhase.DEGRADED, status.phase)
        assertEquals(LinuxRuntimeRemedy.OPEN_PLUGIN, status.remedy)
    }

    @Test
    fun `未识别的自检结论不猜为可用`() {
        val status = LinuxRuntimeStatusReducer.reduce(installed, snapshot(probeSummary = "WEIRD:xyz:OK"))
        assertEquals(LinuxRuntimePhase.NOT_READY, status.phase)
        assertEquals(LinuxRuntimeRemedy.RETRY, status.remedy)
    }

    @Test
    fun `宿主类型与 Shizuku 文案由取值推断`() {
        assertEquals(LinuxRuntimeStatusReducer.HOST_TYPE_APP_SANDBOX, LinuxRuntimeStatusReducer.hostTypeOf("SANDBOX:app_sandbox:OK"))
        assertEquals(LinuxRuntimeStatusReducer.HOST_TYPE_SHIZUKU, LinuxRuntimeStatusReducer.hostTypeOf("SHELL:uid2000:OK"))
        assertEquals(LinuxRuntimeStatusReducer.HOST_TYPE_UNKNOWN, LinuxRuntimeStatusReducer.hostTypeOf("NOT_RUN"))
        assertEquals("已授权", LinuxRuntimeStatusReducer.shizukuLabel("GRANTED"))
        assertEquals("未知", LinuxRuntimeStatusReducer.shizukuLabel("SOMETHING_NEW"))
    }
}

/** 会话账本：登记签发、临近过期续签、按 driver 回收、全量释放。 */
class LinuxSessionRegistryTest {

    private var now = 1_000L
    private val signer = "A".repeat(64)
    private val issuer = SessionGrantIssuer(clock = { now }, hostIdentity = "test-host")
    private val registry = LinuxSessionRegistry(issuer, clock = { now })

    private val hostDriver = LinuxSessionRegistry.Driver(
        callerPackage = "com.abyss.tools",
        callerSignerSha256 = signer,
        owner = LinuxSessionRegistry.Owner.HOST_INTERNAL,
        requesterId = "internal:terminal",
    )
    private val consumerDriver = LinuxSessionRegistry.Driver(
        callerPackage = "com.abyss.plugin.appbuilder",
        callerSignerSha256 = signer,
        owner = LinuxSessionRegistry.Owner.CONSUMER_PLUGIN,
    )

    @Test
    fun `内部会话登记即签发 INTERNAL 令牌（TTL 60 秒）`() {
        val grant = registry.register("s-host", hostDriver)
        assertEquals(GrantScope.INTERNAL, grant.scope)
        assertEquals("s-host", grant.sessionId)
        assertEquals("internal:terminal", grant.requesterId)
        assertEquals(SessionGrantIssuer.INTERNAL_GRANT_TTL_SEC * 1000L, grant.expiryEpochMs - grant.issuedAtEpochMs)
    }

    @Test
    fun `消费方会话令牌的 caller 是消费方插件而不是主壳`() {
        val grant = registry.register("s-consumer", consumerDriver)
        assertEquals(GrantScope.PLUGIN, grant.scope)
        assertEquals("com.abyss.plugin.appbuilder", grant.callerPackage)
        assertEquals(com.abyss.tools.plugin.api.PluginContract.GRANT_TTL_MAX_SEC * 1000L, grant.expiryEpochMs - grant.issuedAtEpochMs)
    }

    @Test
    fun `未临近过期时复用同一份 grant`() {
        val first = registry.register("s-1", hostDriver)
        now += 10_000L
        val again = registry.grantFor("s-1") as LinuxSessionRegistry.Lookup.Granted
        assertEquals(first.nonce, again.grant.nonce)
    }

    @Test
    fun `临近过期为同一会话续签：身份与会话不变，nonce 更新`() {
        val first = registry.register("s-1", hostDriver)
        now += SessionGrantIssuer.INTERNAL_GRANT_TTL_SEC * 1000L - LinuxSessionRegistry.REFRESH_LEAD_MS
        val renewed = (registry.grantFor("s-1") as LinuxSessionRegistry.Lookup.Granted).grant
        assertNotEquals(first.nonce, renewed.nonce)
        assertEquals(first.sessionId, renewed.sessionId)
        assertEquals(first.callerPackage, renewed.callerPackage)
        assertEquals(first.callerSignerSha256, renewed.callerSignerSha256)
        assertTrue(renewed.expiryEpochMs > first.expiryEpochMs)
    }

    @Test
    fun `未登记或已关闭的会话取不到 grant`() {
        assertTrue(registry.grantFor("nope") is LinuxSessionRegistry.Lookup.Rejected)
        registry.register("s-2", consumerDriver)
        registry.release("s-2")
        assertTrue(registry.grantFor("s-2") is LinuxSessionRegistry.Lookup.Rejected)
        assertNull(registry.driverOf("s-2"))
    }

    @Test
    fun `消费方进程死亡时按 driver 包名批量关闭`() {
        registry.register("c-1", consumerDriver)
        registry.register("c-2", consumerDriver)
        registry.register("h-1", hostDriver)
        assertEquals(2, registry.releaseByDriver("com.abyss.plugin.appbuilder"))
        assertEquals(1, registry.active().size)
        assertEquals("h-1", registry.active().single().sessionId)
    }

    @Test
    fun `主壳退出时全量释放`() {
        registry.register("c-1", consumerDriver)
        registry.register("h-1", hostDriver)
        assertEquals(2, registry.releaseAll())
        assertTrue(registry.active().isEmpty())
        assertTrue(registry.grantFor("c-1") is LinuxSessionRegistry.Lookup.Rejected)
    }

    @Test
    fun `插件签名校验：命中发布者指纹才放行`() {
        // 形态不合法的摘要一律拒绝（fail-closed），不做冒号剔除之类的猜测
        assertNotNull(PluginSignerGuard.verify("76:03:78", "760378"))
        assertNotNull(PluginSignerGuard.verify("B".repeat(64), "760378"))
        assertNull(PluginSignerGuard.verify(signer.lowercase(), signer))
        assertNotNull(PluginSignerGuard.verify("B".repeat(64), signer))
        assertNotNull(PluginSignerGuard.verify(null, signer))
    }
}
