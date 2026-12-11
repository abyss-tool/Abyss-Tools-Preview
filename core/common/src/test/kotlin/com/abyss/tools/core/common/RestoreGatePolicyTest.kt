package com.abyss.tools.core.common

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * RestoreGatePolicy 闸门决策测试（N-ICON-001 FR-005 / SEC-010，C-09）。
 *
 * 纯 JVM 零 Android 依赖：深链 abyss://restore 可被任意第三方 App 拉起
 * （exported + BROWSABLE 是功能前提），闸门必须保证「未隐匿不动档位、
 * 已隐匿必须确认」两条边界。
 */
class RestoreGatePolicyTest {

    @Test
    fun `未隐匿时深链无意义 —— NO_OP 不动图标档位`() {
        assertEquals(
            RestoreGateDecision.NO_OP_NOT_HIDDEN,
            RestoreGatePolicy.resolve(hidden = false),
        )
    }

    @Test
    fun `已隐匿时恢复必须经用户确认 —— CONFIRM_REQUIRED`() {
        assertEquals(
            RestoreGateDecision.CONFIRM_REQUIRED,
            RestoreGatePolicy.resolve(hidden = true),
        )
    }

    @Test
    fun `决策完备性 —— 两种输入恰好覆盖两种决策，无第三态`() {
        val all = setOf(RestoreGatePolicy.resolve(false), RestoreGatePolicy.resolve(true))
        assertEquals(setOf(RestoreGateDecision.NO_OP_NOT_HIDDEN, RestoreGateDecision.CONFIRM_REQUIRED), all)
    }
}
