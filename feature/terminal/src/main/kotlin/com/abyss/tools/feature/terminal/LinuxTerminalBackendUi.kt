package com.abyss.tools.feature.terminal

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.abyss.tools.core.designsystem.component.ChipTone
import com.abyss.tools.core.designsystem.component.StatusChip
import com.abyss.tools.core.linuxruntime.LinuxShell
import com.abyss.tools.core.linuxruntime.LinuxTerminalBackend
import com.abyss.tools.core.linuxruntime.LinuxUnavailableException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException

/** 当前生效的终端后端：Linux 环境的交互式 shell，或原有的内置单命令 Shell。 */
internal enum class TerminalBackend { LINUX, LOCAL }

/** 由控制台区域像素尺寸和字号估算 PTY 的列数与行数（等宽字宽约 0.6em，行高约 1.35em）。 */
internal fun terminalGrid(widthPx: Int, heightPx: Int, fontPx: Float): Pair<Int, Int> {
    val cols = if (fontPx <= 0f) 80f else widthPx / (fontPx * 0.6f)
    val rows = if (fontPx <= 0f) 24f else heightPx / (fontPx * 1.35f)
    return cols.toInt().coerceIn(2, 1024) to rows.toInt().coerceIn(2, 1024)
}

/** PTY Ctrl-C 与 Ctrl-D 的控制字符（ASCII ETX / EOT）。 */
internal object TerminalControl {
    const val INTR: Int = 3
    const val EOF: Int = 4
}

/**
 * Linux PTY 驱动：后台线程读主端描述符，按行回调给界面；写入即发送到 shell。
 *
 * 已知限制：按 UTF-8 解码时多字节字符若恰好跨读取边界会出现乱码，本版不做缓冲拼接。
 */
internal class LinuxPtyDriver(
    private val shell: LinuxShell,
    scope: CoroutineScope,
    onLines: (List<String>) -> Unit,
    onEof: (String) -> Unit,
) {
    private val input = FileInputStream(shell.fd.fileDescriptor)
    private val output = FileOutputStream(shell.fd.fileDescriptor)
    private val pending = StringBuilder()
    private val lock = Any()

    init {
        scope.launch(Dispatchers.IO) {
            try {
                val buffer = ByteArray(4096)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    val complete = synchronized(lock) {
                        pending.append(String(buffer, 0, count, Charsets.UTF_8))
                        drainCompletedLines()
                    }
                    if (complete.isNotEmpty()) onLines(complete)
                }
            } catch (_: IOException) {
                // 描述符已关闭：属于正常退出路径
            } finally {
                runCatching { shell.close() }
                onEof("Linux 会话已结束")
            }
        }
    }

    /** 取走已到达的完整行（以 \n 或单独 \r 结尾），不完整的尾巴留在缓冲区。 */
    private fun drainCompletedLines(): List<String> {
        val lines = mutableListOf<String>()
        while (true) {
            val index = indexOfLineBreak(pending)
            if (index < 0) break
            lines += pending.substring(0, index)
            val crlf = pending[index] == '\r' && index + 1 < pending.length && pending[index + 1] == '\n'
            pending.delete(0, if (crlf) index + 2 else index + 1)
        }
        return lines
    }

    private fun indexOfLineBreak(text: StringBuilder): Int {
        val lf = text.indexOf("\n")
        val cr = text.indexOf("\r")
        return when {
            lf < 0 -> cr
            cr < 0 -> lf
            else -> minOf(lf, cr)
        }
    }

    /** 取走缓冲区里尚未成行的尾巴（回显刚输入的命令时用）。 */
    fun takePending(): String = synchronized(lock) {
        pending.toString().also { pending.setLength(0) }
    }

    fun send(text: String): Boolean = runCatching {
        output.write(text.toByteArray(Charsets.UTF_8))
        output.flush()
        true
    }.getOrDefault(false)

    fun sendControl(code: Int): Boolean = send(byteArrayOf(code.toByte()).toString(Charsets.ISO_8859_1))

    fun resize(cols: Int, rows: Int): Boolean = shell.resize(cols, rows)

    fun close() {
        runCatching { output.close() }
        shell.close()
    }
}

/**
 * 终端的 Linux 后端控制器：打开一条 PTY 会话，失败时如实报告原因并回退内置 Shell。
 * 会话结束（EOF）后允许再次尝试连接。
 */
internal class LinuxTerminalController(private val backend: LinuxTerminalBackend?) {

    @Volatile private var driver: LinuxPtyDriver? = null
    @Volatile private var opening = false

    suspend fun ensure(
        scope: CoroutineScope,
        cols: Int,
        rows: Int,
        onLines: (List<String>) -> Unit,
        onState: (TerminalBackend, String, String) -> Unit,
    ) {
        if (backend == null || driver != null || opening) return
        opening = true
        try {
            onState(TerminalBackend.LINUX, "正在连接 Linux 环境", backend.status.value.hostType)
            backend.openShell(cols, rows).fold(
                onSuccess = { shell ->
                    driver = LinuxPtyDriver(shell, scope, onLines) { reason ->
                        driver = null
                        onState(TerminalBackend.LOCAL, reason, backend.status.value.hostType)
                    }
                    val latest = backend.status.value
                    onState(TerminalBackend.LINUX, "已连接 Linux 会话", latest.hostType)
                },
                onFailure = { error ->
                    val reason = (error as? LinuxUnavailableException)?.reason
                        ?: (error.message ?: "Linux 环境不可用")
                    onState(TerminalBackend.LOCAL, reason, backend.status.value.hostType)
                },
            )
        } finally {
            opening = false
        }
    }

    /** 返回 false 表示当前没有可用的 Linux 会话，调用方走内置 Shell。 */
    fun send(text: String): Boolean = driver?.send(text) ?: false

    fun control(code: Int): Boolean = driver?.sendControl(code) ?: false

    fun flushPending(emit: (String) -> Unit) {
        driver?.takePending()?.takeIf { it.isNotEmpty() }?.let(emit)
    }

    fun close() {
        driver?.close()
        driver = null
    }
}

@Composable
internal fun LinuxBackendBanner(
    backend: TerminalBackend,
    reason: String,
    hostType: String,
    onRetry: (() -> Unit)?,
) {
    val (text, tone) = when (backend) {
        TerminalBackend.LINUX -> "后端：Linux 环境（$hostType）" to ChipTone.OK
        TerminalBackend.LOCAL -> "后端：内置 Shell（Shizuku 单命令），原因：$reason" to ChipTone.WARN
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        StatusChip(text = text, tone = tone, modifier = Modifier.weight(1f))
        if (onRetry != null) {
            TextButton(onClick = onRetry) { Text("重试") }
        }
    }
}

@Composable
internal fun LinuxControlRow(onControl: (Int) -> Unit, onExit: () -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        TextButton(onClick = { onControl(TerminalControl.INTR) }) { Text("Ctrl-C 中断") }
        TextButton(onClick = { onControl(TerminalControl.EOF) }) { Text("Ctrl-D EOF") }
        TextButton(onClick = onExit) { Text("退出 Linux 会话") }
    }
}
