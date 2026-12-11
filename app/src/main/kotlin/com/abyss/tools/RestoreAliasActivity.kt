package com.abyss.tools

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.widget.Toast
import com.abyss.tools.core.common.LauncherIcon
import com.abyss.tools.core.common.LauncherIconGateway
import com.abyss.tools.core.common.RestoreGateDecision
import com.abyss.tools.core.common.RestoreGatePolicy
import com.abyss.tools.core.common.diagnostics.DiagnosticsLog

/**
 * N-ICON-001 隐匿模式的恢复入口（FR-004 一键恢复默认 alias / FR-005 闸门）。
 *
 * 为什么是一个「无图标」的普通 Activity 而不是别名：桌面图标隐匿后，
 * 全部 LAUNCHER 别名都 DISABLED，唯一可达入口必须是不依赖 alias 的
 * 深链 —— `abyss://restore`（自定义 scheme，intent-filter 见 Manifest，
 * exported + BROWSABLE：从浏览器 / 笔记链接可拉起）。
 *
 * C-09 / SEC-010 闸门（2026-12-08）：exported + BROWSABLE 意味着**任意
 * 第三方 App 都能随时拉起本页**，旧实现「拉起即恢复」等于给隐匿模式
 * 留了一个可被静默击穿的后门。现在经 [RestoreGatePolicy] 两道闸：
 *
 *  1. 未隐匿 → 深链仅在隐匿态有意义：人话提示后结束，**不动图标档位**
 *     （第三方乱发深链也不再能重置用户已选的 boy/cyan/red/blue 档）；
 *  2. 已隐匿 → 恢复 = 去隐匿化（SEC-010 高危动作）：必须用户在确认页
 *     点「恢复」才执行 —— 后台静默拉起只得到一个可取消的确认页。
 *
 * 行为：确认后恢复默认图标（girl）→ 写回偏好 → Toast 回执 → finish。
 * 失败透传系统错误（Toast 人话），绝不静默（FR-004 / fail-closed）。
 */
class RestoreAliasActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 网关未就绪的极端场景（Application 初始化竞态）给人话兜底 ——
        // 深链是唯一恢复入口，绝不吞。
        if (!ServiceRegistry.ready) {
            audit("gateway not ready (application init race)")
            finishWith("图标网关不可用（应用初始化未完成）")
            return
        }
        val gateway = ServiceRegistry.launcherIconGateway
        when (RestoreGatePolicy.resolve(gateway.currentHidden())) {
            RestoreGateDecision.NO_OP_NOT_HIDDEN -> {
                // 闸门一：未隐匿 —— 深链无意义，人话结束，不动组件状态。
                audit("deep-link while not hidden -> no-op")
                finishWith("当前未隐匿，无需恢复")
            }

            RestoreGateDecision.CONFIRM_REQUIRED -> {
                // 闸门二：恢复 = 去隐匿化（SEC-010 高危动作确认）。
                AlertDialog.Builder(this)
                    .setTitle("恢复桌面图标？")
                    .setMessage(
                        "通过 abyss://restore 恢复入口拉起。恢复将重新启用默认图标（少女），" +
                            "桌面图标重新可见。",
                    )
                    .setPositiveButton("恢复") { _, _ -> performRestore(gateway) }
                    .setNegativeButton("取消") { _, _ ->
                        audit("restore declined by user")
                        finish()
                    }
                    .setOnCancelListener { finish() }
                    .show()
            }
        }
    }

    private fun performRestore(gateway: LauncherIconGateway) {
        // restore() 返回 Result 不抛（人话在 Result 里）。
        val outcome: Result<Unit> = gateway.restore()
        // N-ICON-002：恢复 = 三入口共用反操作 —— 自定义模式意图标记一并清零
        //（真值以组件态为准；桌面已钉的自定义图标由用户长按手动删除）。
        if (outcome.isSuccess) {
            runCatching { ServiceRegistry.settings.iconCustomMode = false }
        }
        audit(
            if (outcome.isSuccess) "hidden -> ${LauncherIcon.DEFAULT.storageValue} (user confirmed)"
            else "hidden restore FAILED (user confirmed)",
        )
        finishWith(
            outcome.fold(
                onSuccess = { "桌面图标已恢复（默认档·少女），稍后刷新" },
                onFailure = { it.message ?: "恢复失败：系统拒绝组件状态变更" },
            ),
        )
    }

    private fun finishWith(message: String) {
        Toast.makeText(applicationContext, message, Toast.LENGTH_LONG).show()
        finish()
    }

    private fun audit(detail: String) {
        // 诊断留痕（本地环形日志，零外传）：谁动了图标，可追溯（N-EXP-002）。
        runCatching {
            DiagnosticsLog.info(DiagnosticsLog.Kind.GENERAL, "restore-alias", detail)
        }
    }
}
