package com.abyss.tools.core.designsystem.component

import android.provider.Settings
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.test.platform.app.InstrumentationRegistry
import com.abyss.tools.core.designsystem.theme.AbyssTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * EffectBadge 四态语义 golden（U4 收口，M3E 改版 §10.3「截图基线」的
 * JVM 侧落地 + U2 退出判据「四态各有一条 golden + TalkBack 断言」）。
 *
 * **golden 形态的诚实边界**：Robolectric 无 GPU 管线，像素级截图（Paparazzi
 * / RNG 位图）不在本测试承载 —— 四通道中的颜色 role / 形状通道由
 * `tools/ui_state_matrix.py`（local_gate）静态守卫；本测试守卫
 * **语义通道（文案 M1 + 完整朗读 M4）在多配置下不退化**，这正是
 * 「灰度 / TalkBack / 大字号下四态仍可辨」的可自动化部分。
 *
 * 六组配置中四组在 JVM 落地：浅色 / 深色 / fontScale 200% / reduced
 * motion；动态取色与高对比度需真机（壁纸种子色与系统对比度设置），
 * 归 QA-003 真机回归 —— 如实标注，不假装覆盖。
 *
 * **执行纪律（CI 实证约束）**：Compose ui-test 同一 Rule 内 `setContent`
 * 只可调用一次（二次调用抛 `has already set content`，run #47935408349
 * 实证）—— 四态在同一合成中以 Column 同屏渲染，逐态断言，一次合成
 * 覆盖四 golden（比逐态重建更接近真实同屏四态并置的语义树形态）。
 *
 * **禁止静默更新 golden**：期望值以字面量写死在本文件（M1 状态词 +
 * M4 完整 contentDescription）。任何文案 / 语义变化都必须改这里的
 * 字面量 —— diff 即人工审批现场。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EffectBadgeGoldenTest {

    @get:Rule
    val compose = createComposeRule()

    private val honest = "全局真实生效 · 怕 ROM 回写"
    private val verifiedAt = "12:04:33"

    /** 四态 golden：状态词（M1）→ 完整朗读（M4，contentDescription 整体语义）。 */
    private val goldens: Map<EffectBadgeTone, Pair<String, String>> = mapOf(
        EffectBadgeTone.APPLIED to ("读回一致" to "读回一致 · $verifiedAt，$honest"),
        EffectBadgeTone.REVERTED to ("已回滚" to "已回滚 · $verifiedAt，$honest"),
        EffectBadgeTone.BLOCKED to ("被拦截" to "被拦截 · $verifiedAt，$honest"),
        EffectBadgeTone.PROFILE_ONLY to ("仅档案" to "仅档案 · $verifiedAt，$honest"),
    )

    /**
     * 四态同屏一次合成的 golden 断言。文字 / 朗读通道断言走 unmerged
     * 语义树 —— 徽章根节点 mergeDescendants 会吞并子 Text 节点，unmerged
     * 树才能逐字面量命中（M1 / M4 各自独立可查）。
     *
     * @param dark 深浅色档（AbyssTheme darkTheme 直传）。
     * @param fontScale 非 null 时按该 fontScale 渲染（大字号语义不丢）。
     * @param reducedMotion true 时先把系统 ANIMATOR_DURATION_SCALE 置 0
     *   再合成（rememberReducedMotion 直切路径真实生效，非摆设）。
     */
    private fun assertFourTones(dark: Boolean, fontScale: Float? = null, reducedMotion: Boolean = false) {
        if (reducedMotion) {
            val resolver = InstrumentationRegistry.getInstrumentation().targetContext.contentResolver
            Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        }
        compose.setContent {
            AbyssTheme(darkTheme = dark) {
                val badges: @Composable () -> Unit = {
                    Column {
                        goldens.forEach { (tone, _) ->
                            EffectBadge(
                                tone = tone,
                                honestLabel = honest,
                                verifiedAtText = verifiedAt,
                            )
                        }
                    }
                }
                if (fontScale != null) {
                    CompositionLocalProvider(
                        LocalDensity provides Density(density = 1f, fontScale = fontScale),
                    ) {
                        badges()
                    }
                } else {
                    badges()
                }
            }
        }
        try {
            goldens.forEach { (tone, golden) ->
                // M1 文案通道：状态词可见（substring 匹配「状态词 · 时刻」复合行）
                compose.onNodeWithText(golden.first, substring = true, useUnmergedTree = true).assertExists()
                // M4 完整语义朗读：状态 + 时刻 + 效力范围一体（不只读数字或颜色）
                compose.onNodeWithContentDescription(golden.second, useUnmergedTree = true).assertExists()
            }
            // M4 补充：诚实标签四态各一条（合并朗读根节点内可见）—— 数量
            // 金标准，任何一态丢标签直接红。
            assertEquals(
                4,
                compose.onAllNodesWithText(honest, useUnmergedTree = true).fetchSemanticsNodes().size,
            )
        } finally {
            if (reducedMotion) {
                val resolver = InstrumentationRegistry.getInstrumentation().targetContext.contentResolver
                Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
            }
        }
    }

    @Test
    fun `浅色档四态语义 golden`() = assertFourTones(dark = false)

    @Test
    fun `深色档四态语义 golden`() = assertFourTones(dark = true)

    /** fontScale 200%（§8：中文 Medium 语言高度 + 固定高度组件不截断 → 至少语义不丢）。 */
    @Test
    fun `fontScale 200 percent 四态语义 golden`() = assertFourTones(dark = false, fontScale = 2f)

    /** reduced motion（§7 禁令③：直切但状态文案与图标一个都不能少）。 */
    @Test
    fun `reduced motion 四态语义 golden`() = assertFourTones(dark = false, reducedMotion = true)
}
