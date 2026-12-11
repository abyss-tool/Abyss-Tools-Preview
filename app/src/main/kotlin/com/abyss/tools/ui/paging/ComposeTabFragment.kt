package com.abyss.tools.ui.paging

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.rememberNestedScrollInteropConnection
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import com.abyss.tools.ServiceRegistry
import com.abyss.tools.core.common.diagnostics.DiagnosticsLog
import com.abyss.tools.core.designsystem.theme.AbyssTheme
import com.abyss.tools.core.designsystem.theme.CyberpunkAccent

/**
 * tab 宿主 Fragment（N-UI-004 §4.4 / §8.3 / FR-023）：每 tab 一个
 * ComposeView（透明根，不自涂不透明底色 —— N-WP-003 防叠影裁决沿用），
 * 经 fragment-ktx 的 ViewTreeLifecycleOwner / ViewTreeViewModelStoreOwner /
 * ViewTreeSavedStateRegistryOwner 注入（Fragment 1.3+ 自动接线，
 * AC-023 仪器化测试必测项）。
 *
 * 根包装层挂 [rememberNestedScrollInteropConnection]（只在过渡壳的 tab
 * 内容包装层添加，不改 26 个 feature 页的 Modifier，§8.3）：Compose 页
 * overscroll 上抛 View 父容器（ElasticOverScrollLayout），页面自身横向
 * 滚动 / 文本选择（claimsHorizontalGesture 语义）在手势中自动
 * requestDisallowInterceptTouchEvent，不被 VP2 抢走（FR-014 / AC-036）。
 *
 * 玻璃采样（D3）：BackdropBridge 只读消费 —— 背景/采样源由全局
 * AbyssBackdropHost 单 composition 产出，tab 不各自起 RenderEffect
 * （AC-043；过渡壳玻璃降级档见 GlassProfile.PAGING_BRIDGE）。
 */
class ComposeTabFragment : Fragment() {

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        val tabIndex = arguments?.getInt(KEY_TAB, -1) ?: -1
        return ComposeView(requireContext()).apply {
            setContent {
                AbyssTheme(
                    dynamicColor = ServiceRegistry.settings.dynamicColor,
                    mono = ServiceRegistry.settings.monoTheme,
                    // ARC-014 D-3：赛博档同构接线（tab 与全局背景 host 同档）。
                    cyberpunk = ServiceRegistry.settings.cyberpunkTheme,
                    // ARC-014 M3 D-13：强调色子档同构接线。
                    cyberpunkAccent = ServiceRegistry.settings.cyberpunkAccent,
                ) {
                    if (tabIndex !in 0..3) {
                        // 非法索引 fail-closed：空内容 + 诊断（FR-003，不猜不闪退）
                        DiagnosticsLog.warn(
                            DiagnosticsLog.Kind.GENERAL,
                            subject = "paging-shell",
                            message = "ComposeTabFragment 收到非法 tabIndex=$tabIndex（fail-closed 渲染空页）",
                        )
                        Box(Modifier.fillMaxSize())
                        return@AbyssTheme
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            // 嵌套滚动互操作：Compose overscroll 上抛 View 弹性层（§8.3）
                            .nestedScroll(rememberNestedScrollInteropConnection()),
                    ) {
                        PagingTabContentHost(tabIndex = tabIndex)
                    }
                }
            }
        }
    }

    companion object {
        private const val KEY_TAB = "abyss:tab"

        fun newInstance(tabIndex: Int): ComposeTabFragment = ComposeTabFragment().apply {
            arguments = bundleOf(KEY_TAB to tabIndex)
        }
    }
}
