package com.abyss.tools.ui.paging

import android.os.Bundle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.viewpager2.widget.ViewPager2
import com.abyss.tools.core.common.PagingMotionTokens
import com.abyss.tools.ui.AbyssBackStack

/**
 * BNV ↔ VP2 双向联动（N-UI-004 §6.1 / FR-003/004）：
 *
 * ```
 * IDLE
 *  ├─ BNV OnItemSelectedListener（不同 index 才响应，返回 true）
 *  │    → syncing = true → VP2.setCurrentItem(i, smooth)
 *  ├─ VP2 onPageSelected(position)
 *  │    → if (syncing) { syncing = false; 仅更新状态 } else 回写 BNV.selectedItemId
 *  ├─ onPageScrolled(position, offset, pixels) → 只读连续量（不改栈）
 *  └─ onPageScrollStateChanged(state)
 *       DRAGGING → 暂停顶部弹性（横向手势单一消费方）
 *       IDLE     → 提交 tabIndex / 恢复弹性
 * ```
 *
 * `syncing` 是唯一防递归卫语句（§6.1：禁止用「比较 selectedItemId 后 return」
 * 这类隐式判定）；BNV listener 必须返回 true（返回 false 会吞掉选中）。
 *
 * 同时持有四个 tab 的 [AbyssBackStack] 子栈（FR-005）—— 栈序列化只经
 * [saveState] 落 Activity Bundle（§5.3 双层归属单一），页面内表单态归
 * Fragment SavedStateRegistry。
 */
class NavLinkController(
    val pager: ViewPager2,
    private val bottomNav: com.google.android.material.bottomnavigation.BottomNavigationView,
    private val tabs: List<PagerTabContract>,
    savedState: Bundle? = null,
    private val motionGate: () -> Boolean = { true },
    private val onTabSettled: (Int) -> Unit = {},
    private val onDragStateChanged: (Boolean) -> Unit = {},
) {

    /** 防递归卫语句（唯一手段，§6.1）。 */
    private var syncing = false

    /** 当前 tab 索引（compose 状态：PagingTabContent 的 BackHandler 消费）。 */
    var currentTabIndex by mutableStateOf(0)
        private set

    /** 四个子栈（restore fail-closed：越界 tabIndex → 0，未知 token 丢弃）。 */
    private val tabStacks: List<AbyssBackStack> = restoreStacks(savedState)

    /** 进程重建的 tabIndex（build 期消费：VP2/BNV 原位恢复，§6.2）。 */
    val restoredTabIndex: Int = restoreTabIndex(savedState)

    /** 横滑总闸快照（§6.2 paging:input；详情页 / 降级档由控制器另写）。 */
    private var userInputEnabledSaved: Boolean = savedState?.getBoolean(KEY_INPUT, true) ?: true

    init {
        bottomNav.setOnItemSelectedListener { item ->
            val index = tabs.indexOfFirst { it.menuId == item.itemId }
            if (index < 0) {
                // 未知菜单项 fail-closed：拒绝选中（不猜）
                return@setOnItemSelectedListener false
            }
            if (index != pager.currentItem) {
                // 用户点选 → 源头标记，目标页回调跳过 BNV 回写
                syncing = true
                pager.setCurrentItem(index, motionGate())
            }
            // 必须返回 true（§6.1：false 会吞掉选中态）
            true
        }
        pager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                if (syncing) {
                    // 源头是 BNV 点选 / 程序化 selectTab：BNV 已就位，仅更新状态
                    syncing = false
                } else {
                    // 源头是横滑：回写 BNV 选中态与指示器
                    tabs.getOrNull(position)?.let { bottomNav.selectedItemId = it.menuId }
                }
                currentTabIndex = position
                onTabSettled(position)
            }

            override fun onPageScrollStateChanged(state: Int) {
                when (state) {
                    ViewPager2.SCROLL_STATE_DRAGGING -> onDragStateChanged(true)
                    ViewPager2.SCROLL_STATE_IDLE -> onDragStateChanged(false)
                    else -> Unit
                }
            }
        })
    }

    /** 子栈读取（越界 fail-closed 返回 null，不猜）。 */
    fun stack(index: Int): AbyssBackStack? = tabStacks.getOrNull(index)

    /**
     * 程序化切页（深链 / 返回键回 tab 0 / ToolScreen 空插件 id 直达，FR-026）：
     * BNV 先就位（程序化 set 会再触发 listener，同 index 判定挡住二次跳转），
     * VP2 随后滚动；非法索引 fail-closed 直接 return（FR-003）。
     */
    fun selectTab(index: Int, smooth: Boolean) {
        val tab = tabs.getOrNull(index) ?: return
        if (index == pager.currentItem) {
            bottomNav.selectedItemId = tab.menuId
            currentTabIndex = index
            onTabSettled(index)
            return
        }
        syncing = true
        bottomNav.selectedItemId = tab.menuId
        pager.setCurrentItem(index, smooth && motionGate())
    }

    /** 横滑总闸（FR-006 / §6.4）。 */
    fun setUserInputEnabled(enabled: Boolean) {
        pager.isUserInputEnabled = enabled
    }

    /** 恢复横滑总闸快照（build 期一次；详情页态随后由 onCurrentTabStateChanged 覆写）。 */
    fun applyRestoredInputState() {
        pager.isUserInputEnabled = userInputEnabledSaved
    }

    /** 状态保存（§6.2：key 前缀 paging:，与既有 token 不冲突）。 */
    fun saveState(out: Bundle) {
        out.putInt(KEY_TAB, pager.currentItem.coerceIn(0, tabs.size - 1))
        tabStacks.forEachIndexed { index, stack ->
            out.putStringArrayList("$KEY_STACKS_PREFIX$index", ArrayList(stack.serialize()))
        }
        out.putBoolean(KEY_INPUT, pager.isUserInputEnabled)
    }

    /** tab 标签（无障碍播报「第 n 页，共 4 页 · {tab 名}」，FR-022）。 */
    fun tabLabel(index: Int): String = tabs.getOrNull(index)?.label ?: ""

    private fun restoreTabIndex(saved: Bundle?): Int {
        val raw = saved?.getInt(KEY_TAB, 0) ?: 0
        return if (raw in tabs.indices) raw else 0
    }

    private fun restoreStacks(saved: Bundle?): List<AbyssBackStack> {
        if (saved == null) {
            return tabs.map { AbyssBackStack(listOf(it.rootScreen)) }
        }
        return tabs.mapIndexed { index, tab ->
            val tokens = saved.getStringArrayList("$KEY_STACKS_PREFIX$index").orEmpty()
            // 空 token 列表回该 tab rootScreen（fail-closed）；非空列表走既有
            // AbyssBackStack.restore（未知 token 整条丢弃，token 语义零改动）
            if (tokens.isEmpty()) {
                AbyssBackStack(listOf(tab.rootScreen))
            } else {
                AbyssBackStack.restore(tokens)
            }
        }
    }

    companion object {
        private const val KEY_TAB = "paging:tab"
        private const val KEY_STACKS_PREFIX = "paging:stacks:"
        private const val KEY_INPUT = "paging:input"

        /** 计算平移时长（§7.2：自定义 LinearLayoutManager 覆写参考值）。 */
        fun flatScrollDurationMs(): Int = PagingMotionTokens.FLAT_SCROLL_DURATION_MS
    }
}
