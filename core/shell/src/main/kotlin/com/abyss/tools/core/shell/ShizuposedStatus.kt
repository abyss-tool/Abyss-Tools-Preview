package com.abyss.tools.core.shell

/**
 * ShizuPosed 相关事实常量。
 *
 * 来源（2026-12-06 实际打开的页面，详见 docs/LINUX_RUNTIME_HOST.md §6）：
 *  - 项目仓库 README：https://github.com/Sharif-bot-cmd/ShizuPosed
 *  - 发布帖：https://xdaforums.com/t/xposed-no-root-shizuposed-xposed-via-shizuku.4795160
 *
 * 注意：管理器支持「Hide ShizuPosed app」（把包名改成随机同名长度并重签名），启用后
 * 下列包名 / authority 都可能探测不到 —— 这是设计如此，主壳不尝试绕过。
 */
object ShizuposedFacts {
    /** 管理器包名（未启用隐藏时的默认值）。 */
    const val MANAGER_PACKAGE: String = "com.shizuposed.manager"

    /** 状态 ContentProvider authority（README 给出的唯一公开状态查询面）。 */
    const val STATUS_PROVIDER_AUTHORITY: String = "com.shizuposed.manager.status"

    /** README 声明的最低 Shizuku 版本。 */
    const val MIN_SHIZUKU_VERSION: String = "13.1.1"

    /** README 声明的最低系统版本（Android 10）。 */
    const val MIN_SDK: Int = 29

    /** 进程内启发式：README 把 `ShizuPosed-*` 线程名列为可探测面之一。 */
    const val THREAD_PREFIX: String = "ShizuPosed-"

    const val PROJECT_URL: String = "https://github.com/Sharif-bot-cmd/ShizuPosed"
    const val THREAD_URL: String = "https://xdaforums.com/t/xposed-no-root-shizuposed-xposed-via-shizuku.4795160"
}

/** ShizuPosed 的可得阶段。 */
enum class ShizuposedPhase {
    /** 未检测到管理器（未安装，或已启用隐藏）。 */
    NOT_INSTALLED,
    /** 已安装，但本机系统版本低于框架要求。 */
    UNSUPPORTED,
    /** 已安装，但 Shizuku 未运行 —— 框架依赖 Shizuku 的 shell uid 起进程。 */
    SHIZUKU_DOWN,
    /** 管理器在线；是否对本应用生效以其模块作用域与「Activated」显示为准。 */
    MANAGER_READY,
    /** 当前进程由 ShizuPosed 启动（进程内启发式命中）。 */
    HOOKED,
}

/** 状态卡上的一键动作。 */
enum class ShizuposedAction { OPEN_PROJECT, OPEN_SHIZUKU, OPEN_MANAGER, NONE }

/** ShizuPosed 状态快照（纯数据，UI 直出 [summary]）。 */
data class ShizuposedStatus(
    val phase: ShizuposedPhase,
    val managerVersion: String? = null,
    val summary: String = "",
    val action: ShizuposedAction = ShizuposedAction.NONE,
)

/**
 * ShizuPosed 状态归约（纯 JVM 可单测）。
 *
 * 诚实边界：主壳自己不是 Xposed 模块，拿不到模块视角的 `isModuleActive` 结果；
 * 状态 Provider 的列契约在公开资料里没有文档，主壳只用「能否解析到该 Provider」
 * 判断管理器是否在线，**不**猜测其返回列的含义。因此这里不会输出「已激活」这种
 * 无法证实的结论。
 */
object ShizuposedStatusReducer {

    fun reduce(
        installed: Boolean,
        managerVersion: String?,
        statusProviderReachable: Boolean,
        hostProcessHooked: Boolean,
        shizukuRunning: Boolean,
        sdkInt: Int,
    ): ShizuposedStatus {
        if (hostProcessHooked) {
            return ShizuposedStatus(
                phase = ShizuposedPhase.HOOKED,
                managerVersion = managerVersion,
                summary = "当前进程由 ShizuPosed 启动，模块已注入本应用",
                action = ShizuposedAction.NONE,
            )
        }
        if (!installed) {
            return ShizuposedStatus(
                phase = ShizuposedPhase.NOT_INSTALLED,
                summary = "未检测到 ShizuPosed（未安装，或已在管理器中启用隐藏）",
                action = ShizuposedAction.OPEN_PROJECT,
            )
        }
        val version = managerVersion?.takeIf { it.isNotBlank() }
        if (sdkInt < ShizuposedFacts.MIN_SDK) {
            return ShizuposedStatus(
                phase = ShizuposedPhase.UNSUPPORTED,
                managerVersion = version,
                summary = "ShizuPosed 需要 Android ${ShizuposedFacts.MIN_SDK} 及以上，当前系统不受支持",
                action = ShizuposedAction.NONE,
            )
        }
        if (!shizukuRunning) {
            return ShizuposedStatus(
                phase = ShizuposedPhase.SHIZUKU_DOWN,
                managerVersion = version,
                summary = "已安装 ShizuPosed，但 Shizuku 未运行，框架无法启动",
                action = ShizuposedAction.OPEN_SHIZUKU,
            )
        }
        return ShizuposedStatus(
            phase = ShizuposedPhase.MANAGER_READY,
            managerVersion = version,
            summary = if (statusProviderReachable) {
                "ShizuPosed 管理器在线；是否对本应用生效请以管理器内的作用域与激活状态为准"
            } else {
                "已安装 ShizuPosed 且 Shizuku 已运行；管理器状态不可读，请打开管理器确认"
            },
            action = ShizuposedAction.OPEN_MANAGER,
        )
    }
}
