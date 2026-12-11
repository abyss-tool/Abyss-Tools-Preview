package com.abyss.tools.ui.paging

import androidx.compose.runtime.Composable
import com.abyss.tools.R
import com.abyss.tools.ui.Screen

/**
 * 过渡壳 tab 契约（N-UI-004 §5.1 / FR-023）：feature 模块进入过渡壳的唯一
 * 入口 —— 页面只通过 [content] 提供 Composable，不持有 / 不引用 BNV、VP2、
 * Fragment 或桥接层类型（dcl_guard R6 复核，插件侧同边界）。
 *
 * 四 tab 与 FEAT-034 逐字对齐（§5.2）：仪表盘 / 功能 / 插件 / 设置，
 * 索引精确映射 0/1/2/3；claimsHorizontalGesture 顶层四页均为 false
 * （终端 VT / 代码编辑器 / 大输出是详情页，由 PagingTabContent 在子栈
 * 深度 > 1 时关闭 VP2 横滑并经 nestedScrollInterop 让页面自身接管横向）。
 */
interface PagerTabContract {
    val index: Int
    val menuId: Int
    val label: String
    val rootScreen: Screen

    /** 页面自身横向滚动 / 文本选择优先（终端 / 代码编辑器 / 大输出 = true）。 */
    val claimsHorizontalGesture: Boolean

    /** 声明可刷新（插件中心索引 / 仪表盘版本更新卡 = true，D5 裁决输入）。 */
    val refreshable: Boolean

    /** tab 内容（含本 tab 子栈的完整渲染，PagingTabContent 承载）。 */
    fun content(): @Composable () -> Unit
}

/** 四 tab 定义（§5.2 映射表逐字对齐）。 */
object PagerTabs {

    /** 依赖快照由 PagingShellController 提供（每 tab 同一份，见 PagingTabContent）。 */
    fun all(): List<PagerTabContract> = listOf(
        object : PagerTabContract {
            override val index = 0
            override val menuId = R.id.tab_dashboard
            override val label = "仪表盘"
            override val rootScreen = Screen.Dashboard
            override val claimsHorizontalGesture = false
            override val refreshable = true // 版本更新卡（§5.2）
            override fun content(): @Composable () -> Unit = { PagingTabContentHost(tabIndex = 0) }
        },
        object : PagerTabContract {
            override val index = 1
            override val menuId = R.id.tab_features
            override val label = "功能"
            override val rootScreen = Screen.NavHub
            override val claimsHorizontalGesture = false
            override val refreshable = false
            override fun content(): @Composable () -> Unit = { PagingTabContentHost(tabIndex = 1) }
        },
        object : PagerTabContract {
            override val index = 2
            override val menuId = R.id.tab_plugins
            override val label = "插件"
            override val rootScreen = Screen.PluginHub
            override val claimsHorizontalGesture = false
            override val refreshable = true // 插件索引拉取（§5.2）
            override fun content(): @Composable () -> Unit = { PagingTabContentHost(tabIndex = 2) }
        },
        object : PagerTabContract {
            override val index = 3
            override val menuId = R.id.tab_settings
            override val label = "设置"
            override val rootScreen = Screen.Settings
            override val claimsHorizontalGesture = false
            override val refreshable = false
            override fun content(): @Composable () -> Unit = { PagingTabContentHost(tabIndex = 3) }
        },
    )

    /** 非法索引 fail-closed（FR-003）：不猜测、不静默换页，返回 null。 */
    fun byIndex(index: Int): PagerTabContract? = all().firstOrNull { it.index == index }
}
