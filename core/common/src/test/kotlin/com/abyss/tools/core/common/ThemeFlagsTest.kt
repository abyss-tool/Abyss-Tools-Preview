package com.abyss.tools.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ARC-014 D-1 · 主题档互斥裁决单测（纯 JVM，fail-closed）。
 *
 * - legal_matrix：三合法态（默认 / Mono / 赛博）`isLegal` 恒真，
 *   `(true, true)` 非法组合必须被拒（AC：非法组合不静默成功）；
 * - toggle_matrix：任意输入态（含外部写入的非法态）经任意一次写入后
 *   必然收敛到合法态 —— 「后开者胜」语义逐值钉死；
 * - idempotence：重复开启 / 关闭不改变结论，关闭不产生连带效应。
 */
class ThemeFlagsTest {

    @Test // 三合法态 + 非法组合拒绝
    fun `三合法态通过 isLegal 非法组合被拒`() {
        assertTrue(ThemeFlags(mono = false, cyberpunk = false).isLegal) // 默认 M3E 玻璃
        assertTrue(ThemeFlags(mono = true, cyberpunk = false).isLegal) // Mono
        assertTrue(ThemeFlags(mono = false, cyberpunk = true).isLegal) // 赛博
        // (true, true) 非法 —— fail-closed：两个布尔开关理论上存在的第四
        // 种组合必须被裁决层拒绝，绝不静默放行。
        assertFalse(ThemeFlags(mono = true, cyberpunk = true).isLegal)
    }

    @Test // 后开者胜：开一档强制关另一档
    fun `开启一档自动关闭另一档（后开者胜）`() {
        // Mono 开 → 赛博关（即便赛博此前开着）
        assertEquals(
            ThemeFlags(mono = true, cyberpunk = false),
            ThemeFlags(mono = false, cyberpunk = false).withMono(true),
        )
        assertEquals(
            ThemeFlags(mono = true, cyberpunk = false),
            ThemeFlags(mono = false, cyberpunk = true).withMono(true),
        )
        // 赛博开 → Mono 关（即便 Mono 此前开着）
        assertEquals(
            ThemeFlags(mono = false, cyberpunk = true),
            ThemeFlags(mono = false, cyberpunk = false).withCyberpunk(true),
        )
        assertEquals(
            ThemeFlags(mono = false, cyberpunk = true),
            ThemeFlags(mono = true, cyberpunk = false).withCyberpunk(true),
        )
    }

    @Test // 关闭不产生连带效应：关一档另一档保持不动
    fun `关闭一档不动另一档`() {
        // 关 Mono：赛博态保持（互相切换的回滚路径）
        assertEquals(
            ThemeFlags(mono = false, cyberpunk = true),
            ThemeFlags(mono = false, cyberpunk = true).withMono(false),
        )
        // 关赛博：Mono 态保持
        assertEquals(
            ThemeFlags(mono = true, cyberpunk = false),
            ThemeFlags(mono = true, cyberpunk = false).withCyberpunk(false),
        )
        // 默认态下关任意一档：仍默认态
        assertEquals(
            ThemeFlags(mono = false, cyberpunk = false),
            ThemeFlags(mono = false, cyberpunk = false).withMono(false),
        )
        assertEquals(
            ThemeFlags(mono = false, cyberpunk = false),
            ThemeFlags(mono = false, cyberpunk = false).withCyberpunk(false),
        )
    }

    @Test // 防御性收敛：非法输入态经任意一次写入后必然回到合法态
    fun `非法输入态经一次写入收敛到合法态`() {
        val corrupted = ThemeFlags(mono = true, cyberpunk = true) // 外部写入的坏值
        // 后开者胜：mono 后开 → mono 生效
        assertEquals(
            ThemeFlags(mono = true, cyberpunk = false),
            corrupted.withMono(true),
        )
        // 后开者胜：cyberpunk 后开 → 赛博生效
        assertEquals(
            ThemeFlags(mono = false, cyberpunk = true),
            corrupted.withCyberpunk(true),
        )
        // 关闭 mono → 只剩赛博（确定性档位，不残留非法态）
        assertEquals(
            ThemeFlags(mono = false, cyberpunk = true),
            corrupted.withMono(false),
        )
        // 全部输出态合法
        assertTrue(corrupted.withMono(true).isLegal)
        assertTrue(corrupted.withCyberpunk(true).isLegal)
        assertTrue(corrupted.withMono(false).isLegal)
    }

    @Test // 幂等：重复开启 / 重复关闭结论不变
    fun `重复开关幂等`() {
        val monoOn = ThemeFlags(mono = false, cyberpunk = false).withMono(true)
        assertEquals(monoOn, monoOn.withMono(true))
        assertEquals(monoOn, monoOn.withCyberpunk(false))
        val cyberOn = monoOn.withCyberpunk(true)
        assertEquals(
            ThemeFlags(mono = false, cyberpunk = true),
            cyberOn,
        )
        assertEquals(cyberOn, cyberOn.withCyberpunk(true))
    }
}
