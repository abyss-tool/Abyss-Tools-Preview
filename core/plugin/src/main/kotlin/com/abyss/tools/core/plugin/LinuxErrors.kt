package com.abyss.tools.core.plugin

/**
 * Linux 运行时出错 / 未就绪后的引导动作（错误码映射与状态归约共用同一套）。
 *
 * UI 只展示人话提示与本枚举对应的按钮，错误码只进诊断日志（DC-002/DC-102 纪律）。
 */
enum class LinuxRuntimeRemedy {
    /** 无需用户动作。 */
    NONE,
    /** 重试（重新绑定 / 重新自检）。 */
    RETRY,
    /** 去安装 Linux 运行环境插件。 */
    INSTALL,
    /** 打开 Linux 插件面板（下载组件 / 切换执行域 / 查看详情）。 */
    OPEN_PLUGIN,
    /** 启动 Shizuku。 */
    START_SHIZUKU,
    /** 前往 Shizuku 为 Linux 插件授权。 */
    AUTHORIZE_SHIZUKU,
    /** 重新打开会话。 */
    REOPEN_SESSION,
    /** 升级深渊工具主壳。 */
    UPGRADE_HOST,
}

/** 结构化的 Linux 运行时错误（人话提示 + 可恢复标记 + 引导动作）。 */
data class LinuxError(
    val code: String,
    val humanHint: String,
    val recoverable: Boolean,
    val remedy: LinuxRuntimeRemedy,
)

/**
 * Linux 运行时错误码表（宿主侧镜像）。
 *
 * 事实源是 abyss-plugin-linux `runtime-api` 的 `AbyssErrorCodes`（DC-102 §4）。跨进程
 * 错误只能以异常文本「[E_XXX] 人话提示」回传，宿主按**码前缀**路由而不是匹配人话。
 * 本表只用于三件事：表外码 fail-closed、recoverable 判定、引导动作映射；人话提示
 * 优先取插件回传的那一份。新增错误码必须两侧同步 —— 本表缺码时按未知错误处理，
 * 不会放行，也不会误报为可恢复。
 */
object LinuxErrors {
    const val UNKNOWN_CODE: String = "E_UNKNOWN"
    const val UNKNOWN_HINT: String = "出现未知错误，请导出诊断反馈"

    private data class Entry(
        val hint: String,
        val recoverable: Boolean,
        val remedy: LinuxRuntimeRemedy,
    )

    private val TABLE: Map<String, Entry> = mapOf(
        // ── 依赖 / 契约 ──
        "E_DEP_MISSING" to Entry("请先安装 Linux 插件（提供运行环境）", true, LinuxRuntimeRemedy.INSTALL),
        "E_DEP_VERSION" to Entry("Linux 插件需升级到指定版本以上", true, LinuxRuntimeRemedy.INSTALL),
        "E_DEPENDENCY_CYCLE" to Entry("插件依赖配置异常（依赖成环）", false, LinuxRuntimeRemedy.NONE),
        "E_CAPABILITY_MISMATCH" to Entry("能力版本不兼容", false, LinuxRuntimeRemedy.NONE),
        "E_HOST_API_TOO_LOW" to Entry("请升级深渊工具主壳到新版", true, LinuxRuntimeRemedy.UPGRADE_HOST),
        // ── 信任 / 令牌 ──
        "E_SIGNATURE_MISMATCH" to Entry("插件来源不可信（签名集/发布者指纹不符）", false, LinuxRuntimeRemedy.NONE),
        "E_GRANT_INVALID" to Entry("请重新打开应用（令牌缺失或非法）", true, LinuxRuntimeRemedy.REOPEN_SESSION),
        "E_GRANT_EXPIRED" to Entry("令牌已过期，重新申领后重试", true, LinuxRuntimeRemedy.RETRY),
        "E_GRANT_REPLAY" to Entry("令牌重放已被拒绝并记审计", false, LinuxRuntimeRemedy.NONE),
        "E_DIRECT_BIND_DENIED" to Entry("请通过插件中心启动（禁止无中介直连）", false, LinuxRuntimeRemedy.NONE),
        // ── 资产 ──
        "E_ASSET_INDEX_BAD" to Entry("组件清单异常", true, LinuxRuntimeRemedy.RETRY),
        "E_ASSET_URL_DENIED" to Entry("下载地址不被允许", false, LinuxRuntimeRemedy.NONE),
        "E_ASSET_VOLUME_HASH" to Entry("已重下该分卷（分卷校验失败）", true, LinuxRuntimeRemedy.RETRY),
        "E_ASSET_WHOLE_HASH" to Entry("组件校验失败（整像 sha256 不符）", true, LinuxRuntimeRemedy.RETRY),
        "E_ASSET_FORMAT" to Entry("组件格式不支持（魔数/格式/大小超限）", false, LinuxRuntimeRemedy.NONE),
        "E_STORAGE_INSUFFICIENT" to Entry("需释放存储空间（附所需空间）", true, LinuxRuntimeRemedy.OPEN_PLUGIN),
        "E_ASSET_MIN_PLUGIN" to Entry("请升级 Linux 插件（资产 minPlugin 不满足）", true, LinuxRuntimeRemedy.INSTALL),
        // ── 探测 / 平台 ──
        "E_PROBE_PTRACE_BLOCKED" to Entry("当前系统限制 ptrace（已知 ROM 清单 + 切域建议）", false, LinuxRuntimeRemedy.OPEN_PLUGIN),
        "E_PROBE_TIMEOUT" to Entry("环境检测超时", true, LinuxRuntimeRemedy.RETRY),
        "E_TOOLCHAIN_LIBC" to Entry("工具链不兼容（动态依赖不可解析）", false, LinuxRuntimeRemedy.NONE),
        "E_VM_RESOURCE" to Entry("建议降档或释放内存（内存/memlock 不足）", true, LinuxRuntimeRemedy.RETRY),
        "E_VM_TCG_UNAVAILABLE" to Entry("完整系统域不可用（TCG 不可用）", false, LinuxRuntimeRemedy.OPEN_PLUGIN),
        // ── 授权 ──
        "E_SHIZUKU_NOT_RUNNING" to Entry("请启动 Shizuku", true, LinuxRuntimeRemedy.START_SHIZUKU),
        "E_SHIZUKU_NOT_GRANTED" to Entry("请为 Linux 插件单独授权一次", true, LinuxRuntimeRemedy.AUTHORIZE_SHIZUKU),
        "E_SHIZUKU_REVOKED" to Entry("请重新授权（授权被撤销）", true, LinuxRuntimeRemedy.AUTHORIZE_SHIZUKU),
        // ── 会话 ──
        "E_SESSION_CLOSED" to Entry("请重新开始（会话已关闭）", true, LinuxRuntimeRemedy.REOPEN_SESSION),
        "E_CONCURRENT_LIMIT" to Entry("已有任务在跑（并发 exec 超限）", true, LinuxRuntimeRemedy.RETRY),
        "E_EXEC_TIMEOUT" to Entry("构建超时，可降档重试", true, LinuxRuntimeRemedy.RETRY),
        "E_EXEC_TRUNCATED" to Entry("日志不完整（输出被截断，如实标注）", false, LinuxRuntimeRemedy.NONE),
        "E_PATH_TRAVERSAL" to Entry("路径不合法（路径穿越被拒）", false, LinuxRuntimeRemedy.NONE),
        "E_FEATURE_UNSUPPORTED" to Entry("当前运行环境不支持该特性", false, LinuxRuntimeRemedy.OPEN_PLUGIN),
        "E_RUNTIME_UNAVAILABLE" to Entry("运行环境未就绪（Linux 插件未就绪）", true, LinuxRuntimeRemedy.RETRY),
        "E_RUNTIME_DEAD" to Entry("运行环境已退出（Binder 死亡）", true, LinuxRuntimeRemedy.RETRY),
        // ── 域级原语 ──
        "E_PTY_UNSUPPORTED" to Entry("当前执行域不支持终端（PTY）", false, LinuxRuntimeRemedy.OPEN_PLUGIN),
        "E_FILE_NOT_FOUND" to Entry("文件不存在（工作区内）", true, LinuxRuntimeRemedy.RETRY),
        "E_MOUNT_DENIED" to Entry("挂载被拒（白名单目录之外）", false, LinuxRuntimeRemedy.NONE),
        // ── 产物 / 安装 ──
        "E_ARTIFACT_EMPTY" to Entry("产物为空文件", false, LinuxRuntimeRemedy.NONE),
        "E_ARTIFACT_FORMAT" to Entry("产物格式异常（zip 魔数/中央目录不可解析）", false, LinuxRuntimeRemedy.NONE),
        "E_ARTIFACT_ALIGN" to Entry("产物对齐校验失败（zipalign）", false, LinuxRuntimeRemedy.NONE),
        "E_ARTIFACT_SIGN" to Entry("产物签名校验失败（apksigner）", false, LinuxRuntimeRemedy.NONE),
        "E_ARTIFACT_DIGEST" to Entry("产物 SHA-256 与构建记录不一致", false, LinuxRuntimeRemedy.NONE),
        "E_ARTIFACT_META" to Entry("产物元信息非法（包名/versionCode）", false, LinuxRuntimeRemedy.NONE),
        "E_INSTALL_TIMEOUT" to Entry("安装超时，可重试", true, LinuxRuntimeRemedy.RETRY),
        "E_INSTALL_REJECTED" to Entry("安装被拒（签名冲突或系统拦截）", false, LinuxRuntimeRemedy.NONE),
    )

    private val CODE_PREFIX = Regex("^\\[(E_[A-Z0-9_]+)]\\s*(.*)$")

    fun isRegistered(code: String): Boolean = TABLE.containsKey(code)

    /** 按码构造错误；表外码按未知错误处理（不猜、不放行）。 */
    fun of(code: String, hint: String = ""): LinuxError {
        val entry = TABLE[code]
        return if (entry == null) {
            LinuxError(code, UNKNOWN_HINT, recoverable = false, remedy = LinuxRuntimeRemedy.NONE)
        } else {
            LinuxError(code, hint.ifBlank { entry.hint }, entry.recoverable, entry.remedy)
        }
    }

    /**
     * 解析插件回传的异常文本「[E_XXX] 人话提示」；没有码前缀返回 null（调用方按
     * 未知异常处理）。人话提示为空时回退表内提示。
     */
    fun parse(message: String?): LinuxError? {
        if (message == null) return null
        val match = CODE_PREFIX.find(message.trim()) ?: return null
        val code = match.groupValues[1]
        return of(code, match.groupValues[2].trim())
    }

    /** 该错误是否意味着「Linux 后端当前不可用，终端应回退到内置 Shell」。 */
    fun forcesLocalFallback(code: String): Boolean = when (code) {
        UNKNOWN_CODE -> false
        "E_SESSION_CLOSED", "E_GRANT_EXPIRED", "E_GRANT_INVALID", "E_GRANT_REPLAY",
        "E_CONCURRENT_LIMIT", "E_EXEC_TIMEOUT", "E_EXEC_TRUNCATED", "E_FILE_NOT_FOUND",
        "E_PATH_TRAVERSAL", "E_MOUNT_DENIED",
        -> false
        else -> true
    }
}
