package com.abyss.tools.core.linuxruntime

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.Looper
import android.os.RemoteException
import com.abyss.plugin.linux.runtime.ILinuxRuntime
import com.abyss.tools.core.plugin.LinuxError
import com.abyss.tools.core.plugin.LinuxErrors
import com.abyss.tools.core.plugin.LinuxRuntimeRemedy
import com.abyss.tools.core.plugin.PluginSignerGuard
import com.abyss.tools.plugin.api.PluginContract
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Linux 插件与已知消费方插件的包名。
 *
 * 假设：插件索引条目不带包名，宿主侧只能静态登记「消费方包名 → 插件 id」；
 * 新增消费方插件时必须在此登记，否则 [com.abyss.tools.core.plugin.CapabilityBinder] 拒绝授权。
 */
object LinuxPluginPackages {
    const val LINUX_PACKAGE: String = "com.abyss.plugin.linux"
    val CONSUMER_PACKAGES: Map<String, String> = mapOf(
        "com.abyss.plugin.appbuilder" to "abyss-plugin-app-builder",
    )
}

/** 一次 Binder 调用的结果：成功带值，失败带类型化错误（错误码见 LinuxErrors）。 */
sealed interface LinuxCall<out T> {
    data class Ok<T>(val value: T) : LinuxCall<T>
    data class Err(val error: LinuxError) : LinuxCall<Nothing>
}

/**
 * 把插件抛出的「[E_XXX] 人话提示」异常翻译成 [LinuxCall.Err]；
 * 跨进程断连记为 E_RUNTIME_DEAD，其余按错误码表归并，表外码不猜语义。
 */
inline fun <T> linuxCall(block: () -> T): LinuxCall<T> = try {
    LinuxCall.Ok(block())
} catch (e: RemoteException) {
    LinuxCall.Err(LinuxError("E_RUNTIME_DEAD", "Linux 运行环境连接已断开，请重试", true, LinuxRuntimeRemedy.RETRY))
} catch (e: Exception) {
    LinuxCall.Err(
        LinuxErrors.parse(e.message)
            ?: LinuxError(LinuxErrors.UNKNOWN_CODE, e.message ?: e.javaClass.simpleName, false, LinuxRuntimeRemedy.RETRY),
    )
}

/**
 * Linux 插件运行时客户端：按「包名 + 动作串」绑定 LinuxRuntimeService。
 *
 * 绑定前先校验插件签名是否命中发布者指纹（不匹配直接拒绝，不发起绑定）；
 * 插件进程死亡、绑定失效时清空本地引用并回调 [onRuntimeDied]，由上层回收会话。
 * bind() 内部会等待连接结果，禁止在主线程调用（主线程调用直接返回失败）。
 */
class LinuxRuntimeClient(
    private val context: Context,
    private val pluginPackage: String,
    private val publisherSha256: String,
    private val onRuntimeDied: () -> Unit = {},
) {
    sealed interface State {
        data class Bound(val runtime: ILinuxRuntime) : State
        data class Failed(val code: String, val humanReason: String) : State
    }

    private val lock = Any()
    @Volatile private var runtime: ILinuxRuntime? = null
    private var connection: ServiceConnection? = null
    private var deathRecipient: IBinder.DeathRecipient? = null

    fun current(): ILinuxRuntime? = runtime

    @Suppress("DEPRECATION")
    fun bind(timeoutMs: Long = BIND_TIMEOUT_MS): State {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            return State.Failed(CODE_RUNTIME_UNAVAILABLE, "Linux 运行环境绑定必须在后台线程执行")
        }
        synchronized(lock) {
            runtime?.let { return State.Bound(it) }
            connection?.let { stale ->
                connection = null
                runCatching { context.unbindService(stale) }
            }
            val signer = runCatching {
                context.packageManager
                    .getPackageInfo(pluginPackage, PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_SIGNATURES)
                    .currentSignerSha256()
            }.getOrNull()
            PluginSignerGuard.verify(signer, publisherSha256)?.let { reason ->
                return State.Failed(CODE_SIGNATURE_MISMATCH, reason)
            }
            val intent = Intent(PluginContract.ACTION_LINUX_RUNTIME).setPackage(pluginPackage)
            val latch = CountDownLatch(1)
            val received = arrayOfNulls<IBinder>(1)
            var nullBinding = false
            val serviceConnection = object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                    received[0] = service
                    latch.countDown()
                }

                override fun onServiceDisconnected(name: ComponentName?) = handleDeath()

                override fun onBindingDied(name: ComponentName?) = handleDeath()

                override fun onNullBinding(name: ComponentName?) {
                    nullBinding = true
                    latch.countDown()
                }
            }
            val started = runCatching {
                context.bindService(intent, serviceConnection, Context.BIND_AUTO_CREATE)
            }.getOrDefault(false)
            if (!started) {
                return State.Failed(CODE_RUNTIME_UNAVAILABLE, "未找到 Linux 运行环境服务（插件未安装或已被系统停用）")
            }
            val connected = latch.await(timeoutMs, TimeUnit.MILLISECONDS)
            val binder = received[0]
            if (!connected || nullBinding || binder == null) {
                runCatching { context.unbindService(serviceConnection) }
                return State.Failed(CODE_RUNTIME_UNAVAILABLE, "连接 Linux 运行环境失败或超时，请重试")
            }
            connection = serviceConnection
            val death = IBinder.DeathRecipient { handleDeath() }
            runCatching { binder.linkToDeath(death, 0) }
            deathRecipient = death
            val local = ILinuxRuntime.Stub.asInterface(binder)
            runtime = local
            return State.Bound(local)
        }
    }

    fun unbind() {
        synchronized(lock) {
            val conn = connection
            connection = null
            runtime = null
            deathRecipient = null
            conn?.let { runCatching { context.unbindService(it) } }
        }
    }

    private fun handleDeath() {
        synchronized(lock) {
            runtime = null
            deathRecipient = null
        }
        onRuntimeDied()
    }

    companion object {
        const val BIND_TIMEOUT_MS: Long = 5_000L
        const val CODE_RUNTIME_UNAVAILABLE: String = "E_RUNTIME_UNAVAILABLE"
        const val CODE_SIGNATURE_MISMATCH: String = "E_SIGNATURE_MISMATCH"
    }
}
