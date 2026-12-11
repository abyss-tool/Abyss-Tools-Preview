package com.abyss.tools.core.common

/**
 * 启动器图标档位（FEAT-036）。
 *
 * 纯 JVM 类型源（零 Android 依赖）；偏好只存字符串（[storageValue]），
 * 不存 ordinal / 类名。真实图标态由 activity-alias 组件启停承载（Android
 * 侧 [LauncherIconGateway] 实现），偏好仅作 UI 显示缓存。
 *
 * N-ICON-002（2026-12-10）档位精简：**五个条目全部保留**（gateway 互斥启停
 * 的单一事实源 —— apply/hide/reconcile 仍需遍历全部 alias；manifest 别名
 * 同样全保留为升级安全网：曾显式切换旧档的用户升级后桌面图标不消失），
 * 但 UI 只展示 [selectable] 档（唯一 = GIRL「少女」）。少年 / 碧眼 / 绯眼 /
 * 隐眼四档为 legacy：`from()` 对其存储值 fail-closed 回退 [DEFAULT]，启动
 * 自愈线程会把组件态停在这四档的用户迁回默认档。
 */
enum class LauncherIcon(
    val storageValue: String,
    /** manifest 中 activity-alias 的简单类名（:app 实现拼 ComponentName）。 */
    val aliasComponent: String,
    /** UI 文案。 */
    val label: String,
    /** N-ICON-002：UI 可选档（唯一 = 少女）；false = legacy 档（仅组件互斥收敛用）。 */
    val selectable: Boolean = true,
) {
    GIRL("girl", "LauncherGirl", "少女", selectable = true),
    BOY("boy", "LauncherBoy", "少年", selectable = false),
    CYAN("cyan", "LauncherCyan", "碧眼", selectable = false),
    RED("red", "LauncherRed", "绯眼", selectable = false),
    BLUE("blue", "LauncherBlue", "隐眼", selectable = false),
    ;

    companion object {

        /** 默认档 = 键缺失 = 主图标（v0.11.x 起为「少女」角色款）。 */
        val DEFAULT = GIRL

        /**
         * fail-closed 解析：null / 空串 / 未知值一律回退 [DEFAULT]，不抛、
         * 不写回覆盖用户原值（下次读仍回退）。
         *
         * N-ICON-002：legacy 四档存储值（boy / cyan / red / blue）同样回退
         * [DEFAULT] —— UI 已下线旧档，显示缓存不得再回显 legacy 档；组件态
         * 由启动自愈线程迁回默认档（AbyssApplication）。
         */
        fun from(raw: String?): LauncherIcon = when (raw) {
            GIRL.storageValue -> GIRL
            else -> DEFAULT
        }
    }
}

/**
 * 启动器图标切换网关（FEAT-036）：Android 侧依赖隔离在接口后面
 * （AGENTS.md 纪律 #5 同构）—— core:common 只见本接口，实现在 :app
 * 经 ServiceRegistry 注入（PackageManager component enabled state）。
 */
interface LauncherIconGateway {

    /** 当前生效图标（读组件启停态推导；无法判定时回退 [LauncherIcon.DEFAULT]）。 */
    fun current(): LauncherIcon

    /**
     * 切换到目标图标：目标别名 ENABLED、其余别名 DISABLED（互斥），
     * MainActivity 组件恒 enabled 永不禁用。阻塞调用（PackageManager
     * Binder + Launcher 刷新），调用方切 IO 线程；失败给人话错误不抛。
     */
    fun apply(icon: LauncherIcon): Result<Unit>

    /**
     * 组件态自愈（档位扩容的升级路径）：确保「恰一个别名 enabled」。
     *
     * 为什么需要：manifest 里 alias 的默认启停态只在组件「从未被显式设置」
     * 时生效 —— 老用户升级后，若其曾显式切换过图标，新增档位会按 manifest
     * 默认再多开一枚，桌面上出现两个图标。此处仅在 enabled 数 ≠ 1 时按
     * [preferred] 收敛；恰好一枚时尊重现状（显示真值以组件态为准）。
     *
     * 幂等、失败静默（不阻断启动）；阻塞调用，调用方自行切后台线程。
     */
    fun reconcile(preferred: LauncherIcon): Boolean

    /**
     * N-ICON-001 隐匿模式：全部别名 DISABLED —— 桌面图标消失（MainActivity
     * 本体恒 enabled，深链 [恢复入口] 仍可达）。阻塞调用，失败给人话错误。
     *
     * N-ICON-002：自定义图片模式复用本态（隐匿 + 钉快捷方式）。
     */
    fun hide(): Result<Unit>

    /** 隐匿真值：全部别名 DISABLED（与 [current] 的回退语义区分开）。 */
    fun currentHidden(): Boolean

    /**
     * N-ICON-001 FR-004 一键恢复：恢复默认档别名（其余 DISABLED），失败
     * 透传系统错误（人话不抛）。隐匿状态的反操作，也是深链恢复页的动作本体。
     */
    fun restore(): Result<Unit>
}
