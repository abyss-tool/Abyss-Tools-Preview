package com.abyss.tools.ui.paging

import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.viewpager2.adapter.FragmentStateAdapter

/**
 * 分页适配器（N-UI-004 §5.1 / D7）：FragmentStateAdapter 挂 Activity 的
 * FragmentManager 与 lifecycle（FragmentActivity 即 ComponentActivity 子类，
 * setContent / enableEdgeToEdge / OnBackPressedDispatcher 语义零变化）。
 *
 * itemId 用默认 position 语义（四 tab 恒定，进程重建后 Fragment 原位重挂）。
 */
class AbyssPagerAdapter(
    activity: FragmentActivity,
    private val tabs: List<PagerTabContract>,
) : FragmentStateAdapter(activity) {

    override fun getItemCount(): Int = tabs.size

    override fun createFragment(position: Int): Fragment =
        ComposeTabFragment.newInstance(position)
}
