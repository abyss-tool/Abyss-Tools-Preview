package com.abyss.tools.feature.scriptlab

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 签名脚本仓库纯逻辑单测（N-SCR-001 FR-005 / AC-004）。
 *
 * AC-004 的形态证明：[buildPreview] 是纯函数（零网关 / 零 IO 参数），
 * 预演态在类型层面就不可能产生 gateway.exec 调用 —— 真正执行只能回到
 * [buildRunCommand]（用户显式点「运行」）。
 */
class ScriptRepoSharedTest {

    private fun item(
        riskLevel: String = "low",
        kind: String = "shell",
    ) = com.abyss.tools.core.update.ScriptIndexItem(
        id = "clean-cache-lite",
        version = "1.0.0",
        minApp = "0.11.39",
        kind = kind,
        riskLevel = riskLevel,
        capabilities = listOf("SHIZUKU_SHELL"),
        url = "https://raw.githubusercontent.com/abyss-tool/Abyss-Tools-Release/main/scripts/assets/clean-cache-lite.zip",
        sizeBytes = 4096,
        sha256 = "a".repeat(64),
    )

    @Test
    fun `预演产出命令序列与生效范围预估且不执行`() {
        val preview = buildPreview(item(), "echo start\nls /sdcard\n\necho done\n")
        assertEquals(listOf("echo start", "ls /sdcard", "echo done"), preview.commandLines)
        assertTrue(preview.effectScope.honestLabel.contains("未下发任何命令"))
        assertTrue(preview.scanViolations.isEmpty())
        assertTrue(preview.importable)
    }

    @Test
    fun `扫描命中红线的预演不可导入（只读查看）`() {
        val preview = buildPreview(item(), "su -c id\n")
        assertEquals(1, preview.scanViolations.size)
        assertFalse(preview.importable)
    }

    @Test
    fun `高危条目默认不可导入（FR 失败语义）`() {
        val preview = buildPreview(item(riskLevel = "high"), "echo hi\n")
        assertTrue(preview.scanViolations.isEmpty())
        assertFalse(preview.importable)
    }

    @Test
    fun `S2 自身包名豁免他包命中（与 core 层扫描器同口径）`() {
        val own = buildPreview(item(), "cat /data/data/com.abyss.tools/files/x")
        assertTrue(own.scanViolations.isEmpty())
        val other = buildPreview(item(), "cat /data/data/com.example.app/x")
        assertEquals(1, other.scanViolations.size)
        assertEquals("S2", other.scanViolations.single().rule)
    }

    @Test
    fun `风险档位解析非法值兜底为 MEDIUM`() {
        assertEquals(
            com.abyss.tools.core.update.ScriptRiskLevel.LOW,
            riskLevelOf(item(riskLevel = "low")),
        )
        assertEquals(
            com.abyss.tools.core.update.ScriptRiskLevel.MEDIUM,
            riskLevelOf(item(riskLevel = "weird")),
        )
    }

    @Test
    fun `体积人话化三档`() {
        assertEquals("512 B", humanizeAssetSize(512))
        assertEquals("4 KB", humanizeAssetSize(4096))
        assertEquals("1.5 MB", humanizeAssetSize(1024L * 1024 + 512 * 1024))
    }
}
