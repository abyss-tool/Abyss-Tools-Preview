package com.abyss.tools.linux

import android.app.Service
import android.content.Intent
import android.os.Binder
import android.os.IBinder
import com.abyss.plugin.linux.runtime.RuntimeInfoData
import com.abyss.plugin.linux.runtime.SessionGrantData
import com.abyss.plugin.linux.runtime.SessionSpecData
import com.abyss.tools.ServiceRegistry
import com.abyss.tools.core.linuxruntime.LinuxPluginPackages
import com.abyss.tools.core.linuxruntime.LinuxRuntimeGateway
import com.abyss.tools.plugin.broker.ILinuxRuntimeBroker
import com.abyss.tools.plugin.broker.LinuxSessionBundleData

/**
 * 面向消费方插件的 Linux 能力中介服务（导出，动作串 LINUX_RUNTIME_BROKER）。
 *
 * 每个事务都先用 Binder 调用方 uid 反查身份，再交给 [LinuxRuntimeGateway]：
 * getRuntimeInfo 只做身份识别；openSession 走 CapabilityBinder 四重校验；
 * refreshGrant / close / registerCallback 只对该会话的 driver（消费方自己）生效。
 * 拒绝一律抛「[E_XXX] 人话提示」，与 Linux 插件的错误约定保持一致。
 */
class LinuxRuntimeBrokerService : Service() {

    private val stub = object : ILinuxRuntimeBroker.Stub() {

        private fun gateway(): LinuxRuntimeGateway = ServiceRegistry.linuxRuntime

        /** 调用方身份只取自 Binder（不可伪造）；只放行主壳自身与已登记的消费方插件包名。 */
        private fun requireCaller(): Pair<String, String> {
            val caller = gateway().identifyCaller(Binder.getCallingUid())
                ?: throw SecurityException(
                    "[E_DIRECT_BIND_DENIED] 无法识别调用方身份，请通过主壳插件中心建立 Linux 会话",
                )
            val hostPackage = this@LinuxRuntimeBrokerService.packageName
            if (caller.first != hostPackage && !LinuxPluginPackages.CONSUMER_PACKAGES.containsKey(caller.first)) {
                throw SecurityException("[E_DIRECT_BIND_DENIED] 当前应用不是已登记的 Linux 能力消费方插件")
            }
            return caller
        }

        override fun getRuntimeInfo(): RuntimeInfoData {
            requireCaller()
            return gateway().runtimeInfoForConsumer()
                ?: throw IllegalStateException(
                    "[E_RUNTIME_UNAVAILABLE] Linux 运行环境未就绪，请先在主壳插件中心完成自检",
                )
        }

        override fun openSession(spec: SessionSpecData?): LinuxSessionBundleData {
            val (callerPackage, signer) = requireCaller()
            if (spec == null) throw IllegalArgumentException("[E_CAPABILITY_MISMATCH] 缺少会话规格 spec")
            return when (val opened = gateway().openConsumerSession(callerPackage, signer, spec)) {
                is LinuxRuntimeGateway.ConsumerOpen.Opened ->
                    LinuxSessionBundleData(opened.sessionId, opened.sessionBinder, opened.grant)
                is LinuxRuntimeGateway.ConsumerOpen.Rejected ->
                    throw SecurityException("[${opened.code}] ${opened.humanReason}")
            }
        }

        override fun refreshGrant(sessionId: String?): SessionGrantData {
            val (callerPackage, _) = requireCaller()
            val id = sessionId ?: throw IllegalArgumentException("[E_GRANT_INVALID] 缺少会话标识 sessionId")
            return gateway().refreshConsumerGrant(callerPackage, id)
                ?: throw SecurityException("[E_GRANT_INVALID] 会话不存在、已关闭或不属于当前调用方")
        }

        override fun close(sessionId: String?) {
            val (callerPackage, _) = requireCaller()
            if (sessionId == null) return
            gateway().closeByConsumer(callerPackage, sessionId)
        }

        override fun registerCallback(sessionId: String?, callback: IBinder?) {
            val (callerPackage, _) = requireCaller()
            val id = sessionId ?: throw IllegalArgumentException("[E_GRANT_INVALID] 缺少会话标识 sessionId")
            val cb = callback ?: throw IllegalArgumentException("[E_GRANT_INVALID] 缺少回调 Binder")
            gateway().linkConsumerCallback(callerPackage, id, cb)
        }
    }

    override fun onBind(intent: Intent?): IBinder? =
        if (intent?.action == LinuxRuntimeGateway.ACTION_LINUX_RUNTIME_BROKER) stub else null
}
