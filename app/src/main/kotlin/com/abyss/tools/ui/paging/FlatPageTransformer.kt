package com.abyss.tools.ui.paging

import android.view.View
import androidx.core.view.ViewCompat
import androidx.viewpager2.widget.ViewPager2
import com.abyss.tools.core.common.PagingMotionTokens

/**
 * Flat Paging 页面变换器（N-UI-004 §7.1 / FR-008）：所有页面同一 z 层、
 * 仅水平平移 —— alpha / scale / translationZ / rotation 全程恒定，
 * 无景深、无视差（FLAT_PARALLAX = 0）、无淡入淡出。
 *
 * 有且仅有这一个 PageTransformer（AC-013）：二次 setPageTransformer 视为
 * 违规（ui_token_lint + 代码走查）；禁止 DepthPageTransformer /
 * ZoomOutPageTransformer 等任何自定义 fade。
 */
class FlatPageTransformer : ViewPager2.PageTransformer {

    override fun transformPage(page: View, position: Float) {
        // RTL（§7.6）：平移方向取反，BNV menu 顺序与契约索引不受影响。
        val rtl = ViewCompat.getLayoutDirection(page) == ViewCompat.LAYOUT_DIRECTION_RTL
        val direction = if (rtl) -1f else 1f
        // 视差默认禁用（FLAT_PARALLAX = 0f → 1f 系数；token 化防手滑改值）
        val parallaxFactor = 1f - PagingMotionTokens.FLAT_PARALLAX
        page.translationX = direction * -position * page.width * parallaxFactor
        // 恒定量全部来自 DC-020 A 组锁死 token（validate 的 frozen-flat 检查钉死）
        page.alpha = PagingMotionTokens.FLAT_ALPHA
        page.scaleX = PagingMotionTokens.FLAT_SCALE
        page.scaleY = PagingMotionTokens.FLAT_SCALE
        page.translationZ = PagingMotionTokens.FLAT_TRANSLATION_Z
        page.rotation = 0f
        page.rotationY = 0f
    }
}
