package com.abyss.tools.privilege

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.accessibility.AccessibilityEvent
import com.abyss.tools.ServiceRegistry

/**
 * 深渊工具无障碍服务（ARC-011 FR-007 / FEAT-040 历史能力载体）。
 *
 * N-ACC-001（v0.12）：**兼容期只读残留**。原「手势代点」（tap / dispatchGesture）
 * 已按 Google Play 无障碍政策红线整段下线 —— 非无障碍用途不得用
 * AccessibilityService 自主发起 / 规划 / 执行操作；本服务只保留前台包名
 * 感知原语（typeWindowStateChanged → [lastForegroundPackage]），且：
 *  - 不读屏、不取窗口内容（canRetrieveWindowContent 从未申请）；
 *  - 不再执行手势（canPerformGestures 已从配置移除，全仓 dispatchGesture
 *    调用点归零，由 tools/verified_action_guard.py V4 红线守卫）；
 *  - 事件流不再驱动任何执行体（N-ICON-001 medium 模式的前台感知已迁移
 *    [UsageStatsForegroundSensor]）—— 本类只更新快照字段。
 *
 * 服务随时可被用户在系统设置中关闭 —— 关闭即 [onUnbind] 刷新能力快照。
 */
class AbyssAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        refreshPrivilege()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        // 自身与系统 UI 的窗口切换不算「前台应用」感知信号
        if (pkg == packageName || pkg in SYSTEM_UI_PACKAGES) return
        lastForegroundPackage = pkg
    }

    override fun onInterrupt() {
        // feedbackGeneric：无反馈通道，无需中断处理
    }

    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        val result = super.onUnbind(intent)
        refreshPrivilege()
        return result
    }

    override fun onDestroy() {
        instance = null
        refreshPrivilege()
        super.onDestroy()
    }

    companion object {
        /** 已绑定的服务实例（null = 未开启 / 已断开）。 */
        @Volatile
        var instance: AbyssAccessibilityService? = null
            private set

        /**
         * 最近一次前台应用包名（进程内只读残留快照，不持久化、不驱动执行）。
         * N-ACC-001 后无执行消费方 —— 前台感知的活跃通道是
         * [UsageStatsForegroundSensor]（需使用情况访问权限）。
         */
        @Volatile
        var lastForegroundPackage: String? = null
            private set

        private val SYSTEM_UI_PACKAGES = setOf("com.android.systemui", "com.android.launcher3")

        /** 当前服务是否真的在运行（已连接）—— 比设置项登记更严格的真值。 */
        val bound: Boolean get() = instance != null

        private fun refreshPrivilege() {
            runCatching { ServiceRegistry.privilegeRepository.refresh() }
        }
    }
}
