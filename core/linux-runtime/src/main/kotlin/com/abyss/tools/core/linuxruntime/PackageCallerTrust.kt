package com.abyss.tools.core.linuxruntime

import android.content.Context
import com.abyss.tools.core.common.SemVer
import com.abyss.tools.core.plugin.CapabilityBinder

/**
 * 基于 Android 包管理与静态登记表的调用方信任源。
 *
 * 只有登记在 [LinuxPluginPackages.CONSUMER_PACKAGES] 且对应插件已安装的包才算消费方插件；
 * 发布者指纹统一使用主壳钉死的组织发布者指纹（签名不一致由 CapabilityBinder 拒绝）。
 */
class PackageCallerTrust(
    context: Context,
    publisherSha256: String,
    private val installed: () -> Map<String, SemVer>,
) : CapabilityBinder.CallerTrust {

    private val fingerprint: String = publisherSha256.trim().replace(":", "").uppercase()

    override fun isConsumerPlugin(packageName: String): Boolean {
        val pluginId = LinuxPluginPackages.CONSUMER_PACKAGES[packageName] ?: return false
        return installed().containsKey(pluginId)
    }

    override fun publisherFingerprint(packageName: String): String? =
        if (LinuxPluginPackages.CONSUMER_PACKAGES.containsKey(packageName)) fingerprint else null

    override fun pluginIdOf(packageName: String): String? = LinuxPluginPackages.CONSUMER_PACKAGES[packageName]
}
