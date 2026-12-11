package com.abyss.tools.core.common.background

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/**
 * N-BG-007 FR-012 · 统一人话回执单测（§10.1 错误映射族）。
 *
 * 15 个错误码 + IllegalStateException + 未知异常全部人话、无英文码；
 * 裸 IO 异常不透出原始英文消息（「导入失败」兜底）。
 */
class BackgroundErrorsTest {

    @Test
    fun `15 个错误码全部映射为人话`() {
        BackgroundErrorCode.entries.forEach { code ->
            val human = ContractException(code).toHumanMessage()
            assertEquals(code.userMessage, human)
            assertFalse("不得出现英文码：$human", human.contains("E_BG"))
            assertTrue("人话非空：$code", human.isNotBlank())
            assertTrue("≤18 字（UI-001）：$human", human.length <= 18)
        }
    }

    @Test
    fun `ContractException 的 detail 不进 UI`() {
        val e = ContractException(BackgroundErrorCode.E_BG_MPKG_INVALID, "some-internal-detail")
        assertEquals("壁纸包打不开", e.toHumanMessage())
    }

    @Test
    fun `IllegalStateException 携带人话时直出`() {
        assertEquals(
            "这是压缩包，不是壁纸包",
            IllegalStateException("这是压缩包，不是壁纸包").toHumanMessage(),
        )
        assertEquals("认不出这个文件", IllegalStateException("认不出这个文件").toHumanMessage())
    }

    @Test
    fun `IllegalStateException 无消息回落导入失败`() {
        assertEquals("导入失败", IllegalStateException().toHumanMessage())
    }

    @Test
    fun `裸 IO 异常不透出原始英文消息`() {
        assertEquals("导入失败", IOException("read failed: /storage/x").toHumanMessage())
    }

    @Test
    fun `未知异常兜底导入失败`() {
        assertEquals("导入失败", RuntimeException("boom").toHumanMessage())
        assertEquals("导入失败", NullPointerException().toHumanMessage())
    }
}
