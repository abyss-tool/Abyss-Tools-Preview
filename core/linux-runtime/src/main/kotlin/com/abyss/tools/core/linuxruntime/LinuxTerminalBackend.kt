package com.abyss.tools.core.linuxruntime

import android.os.ParcelFileDescriptor
import com.abyss.tools.core.plugin.LinuxRuntimeRemedy
import com.abyss.tools.core.plugin.LinuxRuntimeStatus
import kotlinx.coroutines.flow.StateFlow

/** Linux 会话不可用（未安装、未就绪、被拒绝或 PTY 不受支持），[reason] 是可直接展示的人话原因。 */
class LinuxUnavailableException(val code: String, val reason: String, val remedy: LinuxRuntimeRemedy) : Exception(reason)

/**
 * 一条已打开的 Linux 交互式 shell（PTY 主端描述符）。
 *
 * 已知契约缺口：插件的 openPtyFd 只回传主端描述符，不回传 ptyId，因此宿主无法按 id
 * 调用 resizePty / closePty；窗口尺寸只在打开时生效，关闭靠关闭描述符与 close()。
 */
class LinuxShell internal constructor(
    val fd: ParcelFileDescriptor,
    val ptyId: String?,
    val sessionId: String,
    private val handle: LinuxSessionHandle,
) {
    val isClosed: Boolean get() = handle.isClosed

    fun resize(cols: Int, rows: Int): Boolean {
        val id = ptyId ?: return false
        return handle.resizePty(id, cols, rows) is LinuxCall.Ok
    }

    fun close() {
        runCatching { fd.close() }
        handle.close("terminal:closed")
    }
}

/** 终端可用的 Linux 后端：暴露运行环境状态，并在可用时打开一条 PTY 会话。 */
interface LinuxTerminalBackend {
    val status: StateFlow<LinuxRuntimeStatus>

    suspend fun openShell(cols: Int, rows: Int): Result<LinuxShell>
}

/** 宿主内置终端使用的后端：走内部通道（requesterId = internal:terminal）。 */
class HostLinuxTerminalBackend(private val gateway: LinuxRuntimeGateway) : LinuxTerminalBackend {
    override val status: StateFlow<LinuxRuntimeStatus> get() = gateway.status

    override suspend fun openShell(cols: Int, rows: Int): Result<LinuxShell> {
        val outcome = gateway.openInternalSession(LinuxRuntimeGateway.REQUESTER_TERMINAL)
        return when (outcome) {
            is LinuxRuntimeGateway.LinuxSessionOutcome.Rejected -> Result.failure(
                LinuxUnavailableException(outcome.code, outcome.humanReason, outcome.remedy),
            )
            is LinuxRuntimeGateway.LinuxSessionOutcome.Opened -> {
                val handle = outcome.handle
                when (val call = handle.openPtyFd(cols.coerceIn(2, 1024), rows.coerceIn(2, 1024))) {
                    is LinuxCall.Err -> {
                        handle.close("pty:open-failed")
                        gateway.refresh()
                        Result.failure(
                            LinuxUnavailableException(call.error.code, call.error.humanHint, call.error.remedy),
                        )
                    }
                    is LinuxCall.Ok -> {
                        val fd = call.value
                        if (fd == null) {
                            handle.close("pty:no-fd")
                            Result.failure(
                                LinuxUnavailableException(
                                    CODE_PTY_FAILED,
                                    "Linux 运行环境未返回终端描述符",
                                    LinuxRuntimeRemedy.RETRY,
                                ),
                            )
                        } else {
                            Result.success(LinuxShell(fd, null, handle.sessionId, handle))
                        }
                    }
                }
            }
        }
    }

    private companion object {
        const val CODE_PTY_FAILED: String = "E_PTY_FAILED"
    }
}
