package com.abyss.tools.core.linuxruntime

import android.os.ParcelFileDescriptor
import com.abyss.plugin.linux.runtime.ExecCommandData
import com.abyss.plugin.linux.runtime.ExecResultData
import com.abyss.plugin.linux.runtime.ILinuxSession
import com.abyss.plugin.linux.runtime.IOutputSink
import com.abyss.plugin.linux.runtime.SessionGrantData
import com.abyss.tools.core.plugin.LinuxRuntimeRemedy
import com.abyss.tools.core.plugin.LinuxSessionRegistry
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 一个已打开的 Linux 会话句柄（宿主内部使用）。
 *
 * 每次调用都从 [LinuxSessionRegistry] 取当前有效 grant：临近过期自动续签
 * （同一 sessionId、同一调用方身份、新 nonce），会话已回收则抛 [LinuxUnavailableException]。
 */
class LinuxSessionHandle internal constructor(
    val sessionId: String,
    internal val session: ILinuxSession,
    private val registry: LinuxSessionRegistry,
) {
    private val closed = AtomicBoolean(false)

    val isClosed: Boolean get() = closed.get()

    private fun grantData(): SessionGrantData = when (val lookup = registry.grantFor(sessionId)) {
        is LinuxSessionRegistry.Lookup.Granted -> lookup.grant.toContract()
        is LinuxSessionRegistry.Lookup.Rejected -> {
            throw LinuxUnavailableException(lookup.code, lookup.humanReason, LinuxRuntimeRemedy.REOPEN_SESSION)
        }
    }

    fun openPtyFd(cols: Int, rows: Int): LinuxCall<ParcelFileDescriptor> =
        linuxCall { session.openPtyFd(cols, rows, grantData()) }

    fun exec(command: ExecCommandData, sink: IOutputSink?): LinuxCall<ExecResultData> =
        linuxCall { session.exec(command, grantData(), sink) }

    fun resizePty(ptyId: String, cols: Int, rows: Int): LinuxCall<Unit> =
        linuxCall { session.resizePty(ptyId, cols, rows, grantData()) }

    fun closePty(ptyId: String): LinuxCall<Unit> = linuxCall { session.closePty(ptyId, grantData()) }

    fun readFile(relativePath: String): LinuxCall<ParcelFileDescriptor> =
        linuxCall { session.readFile(relativePath, grantData()) }

    fun writeFile(relativePath: String, fd: ParcelFileDescriptor): LinuxCall<Unit> =
        linuxCall { session.writeFile(relativePath, fd, grantData()) }

    /** 幂等关闭：先通知插件释放会话，再注销本地 grant。 */
    fun close(reason: String) {
        if (!closed.compareAndSet(false, true)) return
        runCatching { session.close(reason, grantData()) }
        registry.release(sessionId)
    }
}
