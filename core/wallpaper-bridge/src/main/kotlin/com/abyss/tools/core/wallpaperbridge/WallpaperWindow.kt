package com.abyss.tools.core.wallpaperbridge

import android.app.WallpaperManager
import android.content.Context
import android.view.Window

/**
 * N-WP-008 v2.1 §5.1 · T0 结构自检（M0 口径）。
 *
 * 「探测与降级」纪律：一次性判定，失败即落 T1 + 现有链（T4），不反复
 * 重试（§5.1 探测与降级段）；像素级「窗口底部采样与壁纸色直方图比对」
 * 属真机矩阵项（§10），M0 交付结构性自检：
 *  - 系统壁纸在位（动态壁纸组件存在，或静态壁纸有效 id 非零）；
 *  - 无「壁纸不可用」类系统级拒绝。
 * 自检结果由调用方 remember 缓存（进程内一次），失效事件（onResume /
 * 壁纸 id 变化 / 用户重开开关）时才重跑 —— 与 §4.3 失效事件清单同源。
 */
object TransparencyProbe {

    /** @return 探针通过 = T0 可挂（渲染层透传生效仍需窗口侧 flag 同步）。 */
    fun probe(context: Context): Boolean = runCatching {
        val wm = WallpaperManager.getInstance(context)
        when {
            // 动态壁纸组件在位（Engine 持续产帧，透传天然成立）。
            wm.wallpaperInfo != null -> true
            // 静态壁纸：有效 id 非零（默认 0 = 无壁纸 → T0 无内容可透）。
            // getWallpaperId 为 API 22+，minSdk 26 恒可用，无需 SDK_INT 分支。
            else -> wm.getWallpaperId(WallpaperManager.FLAG_SYSTEM) != 0
        }
    }.getOrDefault(false)
}

/**
 * N-WP-008 v2.1 §5.1 改动点 1/2 · 窗口侧透传同步（Activity 级，非 Compose 级）。
 *
 * FLAG_SHOW_WALLPAPER 的两条件（§3.1）：窗口背景透明 + flag 挂上；补丁
 * 三轮补齐第三条件：窗口 format 半透明（官方文档原话「The window surface
 * must be translucent」）。M0 采用**运行时动态切换**（不换 Activity 主题、
 * 不挂 Manifest —— 冷启动近黑背景零变化，§5.1.1 冷启动门禁「无白/黑闪」）：
 *  - 透传开：setFormat(TRANSLUCENT) + setBackgroundDrawable(透明) +
 *    addFlags(FLAG_SHOW_WALLPAPER) → WMS 把系统壁纸窗口（含动态壁纸实时
 *    帧）合成到本窗口背后，渲染器按半透明窗口逐帧清屏（见 apply 注释）；
 *  - 透传关：clearFlags + 恢复调用方传入的回退底色 + 恢复原 format
 *    （窗口再不透明，语义与改动前逐字一致）。
 *
 * `setWallpaperOffsets`（§5.1 改动点 2 后半）M0 不接 —— 附录 B-6 遗留项：
 * 非 Launcher 窗口的翻页跟随实际效果待真机验证后再评估接入。
 */
object WallpaperWindowController {

    /**
     * 幂等去重（N-WP-008 补丁二轮，用户反馈「切界面时背景变白 / 拖动抖动」）：
     * 调用点挂在 Compose [SideEffect] 上，每次重组都会执行 —— 旧实现每次
     * new 一个 ColorDrawable 再 setBackgroundDrawable，DecorView 判「背景
     * 已变化」→ 每帧重组都触发一次窗口背景重置 + requestLayout 抖动（切页 /
     * 拖动期重组风暴下尤为密集）。同窗口同状态（active + fallbackColor 一致）
     * 直接跳过，窗口侧零调用；状态翻转才真正落笔。
     * WeakReference 防泄漏：窗口销毁后旧引用可回收，新窗口重新落笔。
     */
    private var lastWindow: java.lang.ref.WeakReference<Window>? = null
    private var lastActive: Boolean = false
    private var lastFallbackColor: Int = 0

    /**
     * 本窗口未被本控制器改写前的原 format（Activity 重建 = 新窗口 → 重新
     * 快照；窗口内存期间首次触碰时 attributes.format 尚为主题原值）。
     */
    private var lastOriginalFormat: Int = android.graphics.PixelFormat.OPAQUE

    /**
     * 幂等同步（与 MainActivity secureScreen 的 SideEffect 同款模式）：
     * 状态与上次一致 → 零系统调用；否则按目标态落笔并记录。
     *
     * ## N-WP-008 补丁三轮 · format 同步（透传态残影根治）
     *
     * 用户三轮反馈「切界面互相遮挡 / 拖影叠加 / 滑后台再打开才正常」的
     * 根因：窗口以不透明 format（Theme.Abyss 默认，无 windowIsTranslucent）
     * 创建 → ViewRootImpl 在窗口挂载时以 `attrs.format == OPAQUE` 判定
     * 「不透明」→ ThreadedRenderer 以 translucent=false 创建 →
     * `HardwareRenderer.setOpaque(true)`。AOSP 文档原话：不透明渲染器下
     * 「it is the app's responsibility to ensure that the content renders
     * to every pixel of the Surface, **otherwise corruption may result**」
     * （保留缓冲区 + 脏区渲染，不清屏）；而 translucent 渲染器
     * 「will **clear to transparent at the start of every frame**」。
     * 透传态 T0 恰恰大量像素故意不画（根 Box 零底色 / 半透容器 / 详情页
     * 让位）→ 没画的像素永久保留上一帧内容：切页旧屏残影盖新屏（互相
     * 遮挡）、液滴拖动每帧留一份旧像（拖影叠加）、滑后台重建 Surface 才
     * 清零（「再打开才正常」）。
     *
     * 修法：透传开 → `setFormat(TRANSLUCENT)`。MainActivity 冷启预热在
     * setContent 之前调 apply → format 先于窗口挂载落位（PhoneWindow.
     * generateLayout 不回写 format，Window.setFormat 以 mHaveWindowFormat
     * 固化，relayout 前不会被覆盖）→ 渲染器直接以 translucent 创建，
     * 逐帧清屏从根上成立（冷开桥会话 = 主路径全覆盖）。运行中开桥时
     * 渲染器 opacity 已定 → 由 AbyssRoot 根 Box 的显式清屏修饰符兜底
     * （透传态首笔 BlendMode.Clear，见 AbyssRoot 补丁三轮注释）。
     *
     * 透传关 → 恢复原 format：窗口回到不透明渲染语义，与改动前逐字一致。
     */
    fun apply(window: Window, active: Boolean, fallbackColor: Int) {
        val sameWindow = lastWindow?.get() === window
        if (sameWindow && lastActive == active && lastFallbackColor == fallbackColor) {
            return
        }
        // 新窗口首次触碰 → 先快照原 format（此刻尚未被本控制器改写），
        // 关桥时原样归还（OEM 差异下原值未必是 OPAQUE，不猜测、记什么还什么）。
        if (!sameWindow) {
            lastOriginalFormat = window.attributes.format
        }
        if (active) {
            window.setFormat(android.graphics.PixelFormat.TRANSLUCENT)
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
            window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
        } else {
            window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
            window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(fallbackColor))
            window.setFormat(lastOriginalFormat)
        }
        lastWindow = java.lang.ref.WeakReference(window)
        lastActive = active
        lastFallbackColor = fallbackColor
    }
}
