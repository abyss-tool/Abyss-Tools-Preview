package com.abyss.tools.core.shell

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** ShizuPosed 状态归约：只输出能证实的结论，不猜「已激活」。 */
class ShizuposedStatusReducerTest {

    private fun reduce(
        installed: Boolean = true,
        provider: Boolean = true,
        hooked: Boolean = false,
        shizuku: Boolean = true,
        sdk: Int = 34,
    ) = ShizuposedStatusReducer.reduce(
        installed = installed,
        managerVersion = if (installed) "1.5.1" else null,
        statusProviderReachable = provider,
        hostProcessHooked = hooked,
        shizukuRunning = shizuku,
        sdkInt = sdk,
    )

    @Test
    fun `未安装引导打开项目页`() {
        val status = reduce(installed = false)
        assertEquals(ShizuposedPhase.NOT_INSTALLED, status.phase)
        assertEquals(ShizuposedAction.OPEN_PROJECT, status.action)
        assertNull(status.managerVersion)
    }

    @Test
    fun `系统版本过低如实报不支持`() {
        val status = reduce(sdk = 28)
        assertEquals(ShizuposedPhase.UNSUPPORTED, status.phase)
        assertEquals(ShizuposedAction.NONE, status.action)
    }

    @Test
    fun `已安装但 Shizuku 未运行时引导启动 Shizuku`() {
        val status = reduce(shizuku = false)
        assertEquals(ShizuposedPhase.SHIZUKU_DOWN, status.phase)
        assertEquals(ShizuposedAction.OPEN_SHIZUKU, status.action)
        assertEquals("1.5.1", status.managerVersion)
    }

    @Test
    fun `管理器在线时不宣称已激活`() {
        val status = reduce()
        assertEquals(ShizuposedPhase.MANAGER_READY, status.phase)
        assertEquals(ShizuposedAction.OPEN_MANAGER, status.action)
        assertEquals(false, status.summary.contains("已激活"))
    }

    @Test
    fun `状态 Provider 不可读时如实说明`() {
        val status = reduce(provider = false)
        assertEquals(ShizuposedPhase.MANAGER_READY, status.phase)
        assertEquals(true, status.summary.contains("状态不可读"))
    }

    @Test
    fun `进程内启发式命中时报告已注入`() {
        val status = reduce(hooked = true, shizuku = false)
        assertEquals(ShizuposedPhase.HOOKED, status.phase)
        assertEquals(ShizuposedAction.NONE, status.action)
    }

    @Test
    fun `事实常量与来源页面一致`() {
        assertEquals("com.shizuposed.manager", ShizuposedFacts.MANAGER_PACKAGE)
        assertEquals("com.shizuposed.manager.status", ShizuposedFacts.STATUS_PROVIDER_AUTHORITY)
        assertEquals(29, ShizuposedFacts.MIN_SDK)
    }
}
