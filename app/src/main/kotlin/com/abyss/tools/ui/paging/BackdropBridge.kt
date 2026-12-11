package com.abyss.tools.ui.paging

import com.abyss.tools.core.designsystem.glass.GlassProfile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 玻璃采样桥（N-UI-004 §5.5 / D3 / FR-016）：全局背景 composition
 * （AbyssBackdropHost）与各 tab composition 之间的**纯状态**通道。
 *
 * 只发布采样描述（背景平面是否激活 / 玻璃降级档），不发布任何 View /
 * Fragment / LayerBackdrop 对象 —— 跨 composition 共享对象引用会把
 * 生命周期钉死在发布方，而 Compose CompositionLocal（LocalMonoTheme /
 * motionScheme）仍由 AbyssTheme 在每个 composition 内独立提供。
 *
 * 过渡态玻璃按 GlassProfile.PAGING_BRIDGE 降级（静态 tint、无实时
 * lens / blur），采样单点 —— 不得出现每页一份 RenderEffect（AC-043）。
 */
object BackdropBridge {

    /** 采样描述快照（纯数据，零 View 引用）。 */
    data class BackdropState(
        /** 背景平面激活（静态壁纸 / 应用内壁纸 / 动态背景任一生效）。 */
        val active: Boolean,
        /** 玻璃降级档（PAGING_BRIDGE / SAFE，见 GlassProfile）。 */
        val profile: GlassProfile,
    )

    private val _state = MutableStateFlow(BackdropState(active = false, profile = GlassProfile.PAGING_BRIDGE))

    /** 订阅端：ComposeTabFragment 各 composition collectAsState 消费。 */
    val state: StateFlow<BackdropState> = _state.asStateFlow()

    /** 发布端：仅 AbyssBackdropHost（全局背景 composition）调用。 */
    fun publish(active: Boolean, profile: GlassProfile) {
        _state.value = BackdropState(active = active, profile = profile)
    }

    /** 壳卸载时复位（fail-closed：复位即全部玻璃件回落 Frosted 静态档）。 */
    fun reset() {
        _state.value = BackdropState(active = false, profile = GlassProfile.PAGING_BRIDGE)
    }
}
