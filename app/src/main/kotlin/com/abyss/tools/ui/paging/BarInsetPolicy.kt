package com.abyss.tools.ui.paging

import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnLayout
import com.google.android.material.bottomnavigation.BottomNavigationView
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 底栏 inset 策略（N-UI-004 FR-018 / §10）：BNV 消费 navigationBars() +
 * ime() inset；页面内容 bottom padding = 栏高（含 nav inset）+ IME inset。
 *
 * edge-to-edge（enableEdgeToEdge + adjustResize）下 BNV 以 padding 让位
 * 系统栏与键盘；实测栏高经 [metrics] 发布给各 tab composition（Compose
 * 侧消费同一数值，N-ENG-007 大屏适配同口径）。
 */
class BarInsetPolicy(private val bottomNav: BottomNavigationView) {

    /** 栏几何快照（px；barHeight 已含 nav inset padding）。 */
    data class BarMetrics(
        val barHeightPx: Int,
        val imeInsetPx: Int,
    ) {
        val contentBottomPx: Int get() = barHeightPx + imeInsetPx
    }

    fun attach() {
        ViewCompat.setOnApplyWindowInsetsListener(bottomNav) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.navigationBars() or WindowInsetsCompat.Type.ime(),
            )
            view.setPadding(view.paddingLeft, view.paddingTop, view.paddingRight, bars.bottom)
            publish(imePx = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom)
            insets
        }
        // 首次布局后栏高才可用（0 → 实测高度）
        bottomNav.doOnLayout { publish() }
    }

    private fun publish(imePx: Int = _metrics.value.imeInsetPx) {
        _metrics.value = BarMetrics(
            barHeightPx = bottomNav.height,
            imeInsetPx = imePx,
        )
    }

    companion object {
        private val _metrics = MutableStateFlow(BarMetrics(barHeightPx = 0, imeInsetPx = 0))

        /** 订阅端：PagingTabContent 按当前栏几何下让内容（fail-closed 默认 0）。 */
        val metrics: StateFlow<BarMetrics> = _metrics.asStateFlow()

        /** 壳卸载时复位（0 = 不预留，避免旧壳/终态读到脏值）。 */
        fun reset() {
            _metrics.value = BarMetrics(barHeightPx = 0, imeInsetPx = 0)
        }
    }
}
