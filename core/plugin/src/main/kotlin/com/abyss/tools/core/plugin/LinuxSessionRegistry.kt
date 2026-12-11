package com.abyss.tools.core.plugin

import com.abyss.tools.plugin.api.PluginContract
import java.util.concurrent.ConcurrentHashMap

/**
 * Linux 会话账本（纯 JVM）：会话与 grant 的生命周期由主壳统一管理。
 *
 * 为什么需要它：插件侧在每个会话方法上都会校验 grant 的时效（TTL ≤300s，内部通道
 * ≤60s），而一个终端会话可能开着几十分钟。续签不能「延长旧令牌」—— 必须为同一个
 * sessionId 重新签发一个新 nonce 的 grant，且调用方身份（包名 + 签名）保持不变：
 * 插件在 openSession 时把 grant 的 caller 字段钉成会话的 driver，之后逐次比对。
 *
 * 职责：
 *  - [register]：会话建立时登记 driver 并签发首个 grant；
 *  - [grantFor]：取当前可用 grant，临近过期自动续签；
 *  - [release] / [releaseByDriver] / [releaseAll]：会话关闭、消费方进程死亡、主壳退出时
 *    收缩账本并撤销令牌。
 *
 * 线程模型：运行在 Binder 池线程 + 主壳协程，全部表为 ConcurrentHashMap。
 */
class LinuxSessionRegistry(
    private val issuer: SessionGrantIssuer,
    private val clock: () -> Long = System::currentTimeMillis,
) {

    /** 会话由谁驱动（决定 grant 作用域与 TTL）。 */
    enum class Owner { HOST_INTERNAL, CONSUMER_PLUGIN }

    /** 会话 driver：grant 的 caller 五元组里属于调用方的两个字段。 */
    data class Driver(
        val callerPackage: String,
        val callerSignerSha256: String,
        val owner: Owner,
        /** 内部会话的审计分账标识（形如 `internal:terminal`）。 */
        val requesterId: String? = null,
    )

    data class ActiveSession(val sessionId: String, val driver: Driver)

    sealed interface Lookup {
        data class Granted(val grant: SessionGrant) : Lookup
        data class Rejected(val code: String, val humanReason: String) : Lookup
    }

    private val drivers = ConcurrentHashMap<String, Driver>()
    private val latest = ConcurrentHashMap<String, SessionGrant>()

    /** 登记会话并签发首个 grant（同一 sessionId 重复登记以后者为准）。 */
    fun register(sessionId: String, driver: Driver): SessionGrant {
        drivers[sessionId] = driver
        return issue(sessionId, driver)
    }

    /**
     * 取当前可用 grant：缓存的一份尚未临近过期则原样复用；否则为同一会话重新签发
     * （新 nonce，身份与 sessionId 不变）。并发续签可能各拿到一份不同 nonce 的 grant，
     * 二者都有效 —— 插件只做形态与钉定校验，不消耗 nonce。
     */
    fun grantFor(sessionId: String, refreshLeadMs: Long = REFRESH_LEAD_MS): Lookup {
        val driver = drivers[sessionId]
            ?: return Lookup.Rejected("E_SESSION_CLOSED", "会话未登记或已关闭")
        val now = clock()
        val cached = latest[sessionId]
        if (cached != null && !cached.isExpired(now) && now < cached.expiryEpochMs - refreshLeadMs) {
            return Lookup.Granted(cached)
        }
        return Lookup.Granted(issue(sessionId, driver))
    }

    fun driverOf(sessionId: String): Driver? = drivers[sessionId]

    /** 关闭单个会话：收缩账本并撤销其全部令牌。返回是否确有此会话。 */
    fun release(sessionId: String): Boolean {
        val removed = drivers.remove(sessionId) != null
        latest.remove(sessionId)
        issuer.revoke(sessionId)
        return removed
    }

    /** 某一方（消费方插件进程死亡 / 宿主内部模块退出）名下的会话全部关闭，返回关闭数。 */
    fun releaseByDriver(callerPackage: String): Int {
        val ids = drivers.filterValues { it.callerPackage == callerPackage }.keys.toList()
        ids.forEach { release(it) }
        return ids.size
    }

    /** 全量释放（主壳退出）。 */
    fun releaseAll(): Int {
        val ids = drivers.keys.toList()
        ids.forEach { release(it) }
        return ids.size
    }

    fun active(): List<ActiveSession> = drivers.map { (id, driver) -> ActiveSession(id, driver) }

    private fun issue(sessionId: String, driver: Driver): SessionGrant {
        val grant = when (driver.owner) {
            // requesterId 缺失时用固定审计标识兜底，绝不因审计字段为空让签发抛异常
            Owner.HOST_INTERNAL -> issuer.issueInternal(
                callerPackage = driver.callerPackage,
                callerSignerSha256 = driver.callerSignerSha256,
                capability = PluginContract.CAPABILITY_LINUX_RUNTIME_V1,
                sessionId = sessionId,
                requesterId = driver.requesterId ?: FALLBACK_REQUESTER_ID,
            )
            Owner.CONSUMER_PLUGIN -> issuer.issue(
                callerPackage = driver.callerPackage,
                callerSignerSha256 = driver.callerSignerSha256,
                capability = PluginContract.CAPABILITY_LINUX_RUNTIME_V1,
                sessionId = sessionId,
            )
        }
        latest[sessionId] = grant
        return grant
    }

    companion object {
        /** 续签提前量：距过期不足该值即重新签发，避免在途调用撞上过期。 */
        const val REFRESH_LEAD_MS: Long = 10_000L
        private const val FALLBACK_REQUESTER_ID: String = "internal:linux-runtime"
    }
}

/**
 * Linux 插件 APK 的签名校验（绑定前的第一道门）。
 *
 * 主壳只绑定签名证书命中发布者指纹（[com.abyss.tools.install.PublisherSignatures.PINNED_SHA256]）
 * 的 Linux 插件：插件服务是 exported 的，若有人装了同包名的仿冒 APK，主壳不能把宿主
 * 身份的 grant 交给它。读不到签名同样拒绝（fail-closed）。
 */
object PluginSignerGuard {

    /** @return null = 通过；否则为人话原因。 */
    fun verify(pluginSignerSha256: String?, pinnedPublisherSha256: String): String? {
        val pinned = PluginBroker.normalizeSha256(pinnedPublisherSha256)
            ?: return "发布者指纹常量配置错误，无法校验 Linux 插件来源"
        val actual = PluginBroker.normalizeSha256(pluginSignerSha256)
            ?: return "无法读取 Linux 插件的签名证书，已拒绝连接"
        return if (actual == pinned) null else "Linux 插件签名与发布者指纹不符，已拒绝连接"
    }
}
