package com.abyss.tools.feature.scriptlab

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Surface
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.abyss.tools.core.designsystem.component.AbyssIcons
import com.abyss.tools.core.designsystem.component.AbyssLoadingIndicator
import com.abyss.tools.core.designsystem.component.EffectBadge
import com.abyss.tools.core.designsystem.component.EffectBadgeTone
import com.abyss.tools.core.designsystem.component.ChipTone
import com.abyss.tools.core.designsystem.component.EmptyState
import com.abyss.tools.core.designsystem.component.InfoRow
import com.abyss.tools.core.designsystem.component.SectionHeader
import com.abyss.tools.core.designsystem.component.StatusChip
import com.abyss.tools.core.common.UiState
import com.abyss.tools.core.shell.SessionLog
import com.abyss.tools.core.shell.SessionOutcome
import com.abyss.tools.core.shell.ShellGateway
import com.abyss.tools.core.shell.ShellResult
import com.abyss.tools.core.shell.ShizukuStatus
import com.abyss.tools.core.update.ScriptAssetStore
import com.abyss.tools.core.update.ScriptIndex
import com.abyss.tools.core.update.ScriptIndexItem
import com.abyss.tools.core.update.ScriptRepository
import com.abyss.tools.core.update.ScriptRiskLevel
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.abyss.tools.core.designsystem.component.ShizukuGateNotice

/**
 * 脚本实验室 —— v0.8.0「Python 插件内置化」的第一阶：
 * 编辑 + 保存 + 经 Shizuku（adb shell 上下文）执行 Shell 脚本；
 * Python 只做运行时能力探测（设备自带 CPython 才可用，无则诚实标注
 * 不可用 —— 完整 Python 引擎（Chaquopy）随主壳后续内置化路线推进）。
 *
 * 诚实边界（置顶卡原样告知）：
 *  - 脚本体不落临时文件：app 私有目录（/data/data/pkg）对 shell 用户
 *    （uid 2000）不可读，「写文件再执行」注定失败 —— 脚本体经
 *    [buildRunCommand] 的 printf 单引号管道送进解释器（stdin 路线）；
 *  - 无中断：单命令网关（ShellGateway）不支持取消，超时 30s 自动返回；
 *  - 脚本库 = filesDir/scripts（应用私有，卸载即清空，绝无外部共享）。
 *
 * 通道纪律同伪装四件套 / 内置终端：命令经 [gateway] 执行，stdout / stderr /
 * 退出码如实分色上屏；Shizuku 未授权时置顶引导卡（下方仍可浏览、可编辑、
 * 可保存，运行被禁用 —— 不静默假装可用）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScriptLabScreen(
    shizukuStatus: ShizukuStatus,
    gateway: ShellGateway,
    onRequestShizukuPermission: () -> Unit,
    onOpenShizuku: () -> Unit,
    onBack: () -> Unit,
    /** N-SCR-001：签名脚本仓库（app 壳注入；null = 未装配，仓库卡不渲染）。 */
    scriptRepository: ScriptRepository? = null,
    /** N-EXP-002 FR-008：脚本运行入账统一会话日志。 */
    sessionLog: SessionLog? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current

    val store = remember { ScriptStore(File(context.filesDir, SCRIPTS_DIR_NAME)) }
    val stampFormat = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }
    val rowTimeFormat = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }

    var scripts by remember { mutableStateOf(store.list()) }
    var lang by remember { mutableStateOf(ScriptLang.SHELL) }
    var scriptName by remember { mutableStateOf("") }
    var scriptBody by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var runReport by remember { mutableStateOf<RunReport?>(null) }
    var saveMessage by remember { mutableStateOf<String?>(null) }
    var saveFailed by remember { mutableStateOf(false) }

    // Python 运行时探测（只读）：版本 / 探测中 / Shizuku 通道未就绪 三态
    var pythonRuntime by remember { mutableStateOf<String?>(null) }
    var probing by remember { mutableStateOf(false) }
    var probeBlocked by remember { mutableStateOf(false) }

    // 覆盖式动作的确认挂起位（编辑器有内容 → 先问再做，绝不静默覆盖）
    var pendingTemplate by remember { mutableStateOf<ScriptTemplate?>(null) }
    var pendingLoad by remember { mutableStateOf<SavedScript?>(null) }

    // ── N-SCR-001：签名脚本仓库状态（默认不自动拉取，FR-007）────────
    val scriptAssetStore = remember { ScriptAssetStore(File(context.filesDir, "script-assets")) }
    var repoState by remember { mutableStateOf<UiState<ScriptIndex>?>(null) }
    var repoBusy by remember { mutableStateOf(false) }
    var previewItem by remember { mutableStateOf<ScriptIndexItem?>(null) }
    var previewBody by remember { mutableStateOf<String?>(null) }
    var repoMessage by remember { mutableStateOf<String?>(null) }
    var installedIds by remember { mutableStateOf(emptySet<String>()) }

    val runningStatus = shizukuStatus as? ShizukuStatus.Running
    val authorized = runningStatus?.authorized == true
    val nameValid = safeFileName(scriptName) != null
    val nameInvalid = scriptName.isNotEmpty() && !nameValid

    fun timeNow(): String = stampFormat.format(Date())

    /** 刷新签名脚本仓库（验签 → 解析 → 逐条校验；失败人话上屏）。 */
    fun refreshRepo() {
        val repository = scriptRepository ?: return
        if (repoBusy) return
        repoBusy = true
        repoMessage = null
        repoState = UiState.Loading
        scope.launch {
            val fetched = repository.fetchIndex(com.abyss.tools.core.common.AppInfo.version)
            val next = fetched.fold(
                onSuccess = { UiState.Data(it) },
                onFailure = { UiState.Error(it.message ?: it.javaClass.simpleName) },
            )
            repoState = next
            // 已安装态以本地资产目录为准（与索引无关，卸载后即时收缩）
            val items = (next as? UiState.Data)?.value?.items ?: emptyList()
            withContext(Dispatchers.IO) {
                installedIds = items.filter { scriptAssetStore.isInstalled(it.id) }
                    .map { it.id }
                    .toSet()
            }
            repoBusy = false
        }
    }

    /** 下载并安装一条仓库脚本（摘要门 + 补丁回滚在资产层）。 */
    fun downloadAsset(item: ScriptIndexItem) {
        val repository = scriptRepository ?: return
        if (repoBusy) return
        repoBusy = true
        repoMessage = null
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                repository.download(item, scriptAssetStore)
            }
            outcome
                .onSuccess {
                    installedIds = installedIds + item.id
                    repoMessage = "已安装 ${item.id} v${item.version}"
                }
                .onFailure { e ->
                    repoMessage = "安装失败：${e.message ?: e.javaClass.simpleName}"
                }
            repoBusy = false
        }
    }

    /** 卸载一条仓库脚本资产（目录清空验证在资产层，AC-006）。 */
    fun uninstallAsset(item: ScriptIndexItem) {
        if (repoBusy) return
        repoBusy = true
        scope.launch {
            val outcome = withContext(Dispatchers.IO) { scriptAssetStore.uninstall(item.id) }
            outcome
                .onSuccess {
                    installedIds = installedIds - item.id
                    if (previewItem?.id == item.id) previewBody = null
                    repoMessage = "已卸载 ${item.id}"
                }
                .onFailure { e -> repoMessage = "卸载失败：${e.message ?: e.javaClass.simpleName}" }
            repoBusy = false
        }
    }

    /** Python 运行时探测：stdout（空则 stderr 合看）首条版本命中；通道失败 → WARN 态。 */
    fun probePython() {
        if (probing) return
        probing = true
        probeBlocked = false
        scope.launch {
            gateway.exec(RunDetectors.PROBE_COMMAND)
                .onSuccess { result ->
                    pythonRuntime = RunDetectors.parseVersion(result.stdout.ifBlank { result.stderr })
                }
                .onFailure { probeBlocked = true }
            probing = false
        }
    }

    /** 结果如实分色：stdout→输出色 / stderr→错误色 / 截断→系统提示 / 末行 exit 码。 */
    fun renderShellResult(result: ShellResult): List<OutputLine> = buildList {
        result.stdout.lineSequence().forEach { add(OutputLine(it, LineKind.STDOUT)) }
        result.stderr.lineSequence().forEach { add(OutputLine(it, LineKind.STDERR)) }
        if (result.truncated) add(OutputLine(TRUNCATED_NOTE, LineKind.SYSTEM))
        if (result.timedOut) add(OutputLine(TIMEOUT_NOTE, LineKind.SYSTEM))
        if (result.streamAbandoned) add(OutputLine(STREAM_ABANDONED_NOTE, LineKind.SYSTEM))
        add(OutputLine("$EXIT_PREFIX ${result.exitCode}", LineKind.SYSTEM))
    }

    /** 一次 exec 的中间形态（通道失败 → ok=false 且 exitCode=null —— 人话上抛）。 */
    fun renderAttempt(result: Result<ShellResult>): RenderedResult = result.fold(
        onSuccess = { r ->
            RenderedResult(ok = r.isSuccess, exitCode = r.exitCode, lines = renderShellResult(r))
        },
        onFailure = { e ->
            val text = e.message ?: e.javaClass.simpleName
            RenderedResult(ok = false, exitCode = null, lines = listOf(OutputLine(text, LineKind.STDERR)))
        },
    )

    /**
     * 执行一段脚本体（source 标注来源 —— 「编辑器」或脚本文件名，输出卡如实显示）。
     * Python 失败时改试 python（老设备常只有 python 入口），两次输出都如实上屏。
     * N-EXP-002 FR-008：运行结果入统一会话日志（仓库脚本携带 id/version/sha256）。
     */
    fun startRun(
        source: String,
        runLang: ScriptLang,
        body: String,
        repoAsset: ScriptIndexItem? = null,
    ) {
        if (busy || !authorized || body.isBlank()) return
        val command = try {
            buildRunCommand(runLang, body)
        } catch (e: IllegalArgumentException) {
            // 16KB / NUL 门禁：就地给人话错误，绝不上通道半截执行
            runReport = RunReport(
                source = source,
                stamp = timeNow(),
                lines = listOf(OutputLine("无法运行：${e.message}", LineKind.STDERR)),
                ok = false,
                exitCode = null,
            )
            return
        }
        busy = true
        runReport = null
        val startedAt = System.currentTimeMillis()
        scope.launch {
            val first = renderAttempt(gateway.exec(command))
            var lines = first.lines
            // U3 收口：终局裁决取「末次尝试」（python 回退后以第二次为准）
            var finalAttempt = first
            if (runLang == ScriptLang.PYTHON && !first.ok) {
                val retryNote = OutputLine(
                    text = "python3 未成功（${first.exitCode?.let { "exit $it" } ?: "通道失败"}）—— 改试 python：",
                    kind = LineKind.SYSTEM,
                )
                val second = renderAttempt(gateway.exec(buildPythonFallbackCommand(body)))
                lines = first.lines + retryNote + second.lines
                finalAttempt = second
            }
            runReport = RunReport(
                source = source,
                stamp = timeNow(),
                lines = lines,
                ok = finalAttempt.ok,
                exitCode = finalAttempt.exitCode,
            )
            busy = false
            // FR-008：会话入账（id / version / sha256 / 结果 / 耗时）
            sessionLog?.let { log ->
                runCatching {
                    log.append(
                        log.newEvent(
                            actionId = if (repoAsset != null) "scriptlab.repo.${repoAsset.id}" else "scriptlab.run",
                            toolId = "scriptlab",
                            outcome = if (first.ok) SessionOutcome.APPLIED else SessionOutcome.BLOCKED,
                            note = buildString {
                                if (repoAsset != null) {
                                    append("仓库脚本 ${repoAsset.id} v${repoAsset.version}")
                                    append(" sha=${repoAsset.sha256.take(12)}…")
                                } else {
                                    append("脚本 $source")
                                }
                                append(
                                    " exit=${first.exitCode ?: "通道失败"}" +
                                        " 耗时=${System.currentTimeMillis() - startedAt}ms",
                                )
                            },
                        ),
                    )
                }
            }
        }
    }

    /** 保存当前编辑器内容（名字过门禁 + 体非空；Result 如实上屏）。 */
    fun saveCurrent() {
        if (busy || !nameValid || scriptBody.isBlank()) return
        busy = true
        val snapshotName = scriptName
        val snapshotLang = lang
        // NB-21：编辑器在 busy 期间仍可输入 —— body 必须与名字/语言同在点击
        // 时刻快照，否则 IO 线程读到的可能是点击后新敲的字符（保存内容与
        // 用户按下「保存」时所见不一致）。
        val snapshotBody = scriptBody
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                store.save(SavedScript(snapshotName, snapshotLang, snapshotBody, modifiedAt = 0L))
                    .map { store.list() }
            }
            outcome
                .onSuccess { fresh ->
                    scripts = fresh
                    saveMessage = "已保存 $snapshotName.${snapshotLang.ext}（应用私有目录）"
                    saveFailed = false
                }
                .onFailure { e ->
                    saveMessage = "保存失败：${e.message ?: e.javaClass.simpleName}"
                    saveFailed = true
                }
            busy = false
        }
    }

    /** 删除脚本（结果如实上屏 —— 删除失败也绝不静默当作成功）。 */
    fun deleteScript(script: SavedScript) {
        if (busy) return
        busy = true
        scope.launch {
            val (deleted, fresh) = withContext(Dispatchers.IO) {
                store.delete(script.name, script.lang) to store.list()
            }
            scripts = fresh
            if (deleted) {
                saveMessage = "已删除 ${script.name}.${script.lang.ext}"
                saveFailed = false
            } else {
                saveMessage = "删除失败（文件已不存在或不可删）"
                saveFailed = true
            }
            busy = false
        }
    }

    fun applyTemplate(template: ScriptTemplate) {
        lang = template.lang
        scriptBody = template.body
        saveMessage = null
    }

    fun applyLoad(script: SavedScript) {
        scriptName = script.name
        lang = script.lang
        scriptBody = script.body
        saveMessage = null
    }

    fun copyOutput() {
        runReport?.let { clipboard.setText(AnnotatedString(it.raw)) }
    }

    /** 进入页面即探测（Shizuku 未就绪 → WARN 态引导；授权后点「重新探测」）。 */
    LaunchedEffect(Unit) { probePython() }

    Column(
        modifier = Modifier
            .fillMaxSize()
    ) {
        ScriptLabHeader(shizukuStatus = shizukuStatus, onBack = onBack)
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // UI-001：能力边界说明卡移除

            // ── Shizuku 门禁（未授权置顶；下方仍可浏览 / 编辑 / 保存）─────
            if (!authorized) {
                item {
                    ShizukuGateCard(
                        shizukuStatus = shizukuStatus,
                        onRequestPermission = onRequestShizukuPermission,
                        onOpenShizuku = onOpenShizuku,
                    )
                }
            }

            // ── Python 运行时探测（只读，诚实三态）────────────────────────
            item {
                PythonRuntimeCard(
                    runtime = pythonRuntime,
                    probing = probing,
                    probeBlocked = probeBlocked,
                    canProbe = authorized && !probing && !busy,
                    onProbe = { probePython() },
                )
            }

            // ── 语言选择 ───────────────────────────────────────────────
            item {
                LanguageCard(
                    selected = lang,
                    pythonAvailable = pythonRuntime != null,
                    onSelect = { lang = it },
                )
            }

            // ── 编辑器 ─────────────────────────────────────────────────
            item {
                EditorCard(
                    lang = lang,
                    name = scriptName,
                    nameInvalid = nameInvalid,
                    body = scriptBody,
                    onNameChange = { scriptName = it },
                    onBodyChange = { scriptBody = it },
                    canSave = !busy && nameValid && scriptBody.isNotBlank(),
                    onSave = { saveCurrent() },
                    onPickTemplate = { template ->
                        if (scriptBody.isNotEmpty()) pendingTemplate = template else applyTemplate(template)
                    },
                    saveMessage = saveMessage,
                    saveFailed = saveFailed,
                )
            }

            // ── 运行 ───────────────────────────────────────────────────
            item {
                RunCard(
                    canRun = authorized && !busy && scriptBody.isNotBlank(),
                    running = busy,
                    onRun = { startRun(source = "编辑器", runLang = lang, body = scriptBody) },
                )
            }

            // ── 输出 ───────────────────────────────────────────────────
            item {
                OutputCard(
                    report = runReport,
                    running = busy,
                    onCopy = { copyOutput() },
                )
            }

            // ── N-SCR-001：签名脚本仓库（默认不自动拉取，FR-007）──────
            if (scriptRepository != null) {
                item {
                    SectionHeader(
                        title = "签名脚本仓库",
                    )
                }
                item {
                    ScriptRepoCard(
                        state = repoState,
                        busy = repoBusy,
                        message = repoMessage,
                        installedIds = installedIds,
                        onRefresh = { refreshRepo() },
                        onOpenItem = { item ->
                            previewItem = item
                            previewBody = null
                        },
                    )
                }
            }

            // ── 脚本库（rows 落在外层 LazyColumn —— 不嵌套懒布局）────────
            item {
                SectionHeader(
                    title = "脚本库",
                )
            }
            if (scripts.isEmpty()) {
                item {
                    EmptyState(
                        title = "暂无已保存脚本",
                        message = "写好脚本点「保存脚本」（文件落在应用私有目录）",
                    )
                }
            } else {
                items(scripts, key = { "${it.name}.${it.lang.ext}" }) { script ->
                    ScriptRow(
                        script = script,
                        timeFormat = rowTimeFormat,
                        canRun = authorized && !busy,
                        canDelete = !busy,
                        onLoad = {
                            if (scriptBody.isNotEmpty()) pendingLoad = script else applyLoad(script)
                        },
                        onDelete = { deleteScript(script) },
                        onDirectRun = {
                            startRun(
                                source = "${script.name}.${script.lang.ext}",
                                runLang = script.lang,
                                body = script.body,
                            )
                        },
                    )
                }
            }
        }
    }

    // ── 确认对话框（覆盖即破坏编辑器现有内容 —— 先问再做）──────────────
    pendingTemplate?.let { template ->
        AlertDialog(
            onDismissRequest = { pendingTemplate = null },
            title = { Text("覆盖当前脚本体？") },
            text = {
                Text(
                    text = "编辑器已有内容 —— 载入模板会把脚本体替换为「${template.label}」" +
                        "并把语言切到 ${template.lang.title}。",
                )
            },
            confirmButton = {
                TextButton(onClick = { applyTemplate(template); pendingTemplate = null }) { Text("覆盖载入") }
            },
            dismissButton = {
                TextButton(onClick = { pendingTemplate = null }) { Text("取消") }
            },
        )
    }
    pendingLoad?.let { script ->
        AlertDialog(
            onDismissRequest = { pendingLoad = null },
            title = { Text("载入「${script.name}」？") },
            text = { Text("编辑器当前有未保存内容 —— 载入会替换脚本名、语言与脚本体。") },
            confirmButton = {
                TextButton(onClick = { applyLoad(script); pendingLoad = null }) { Text("载入") }
            },
            dismissButton = {
                TextButton(onClick = { pendingLoad = null }) { Text("取消") }
            },
        )
    }

    // ── N-SCR-001：沙盒预演对话框（只读展示，绝不执行）────────────────
    previewItem?.let { item ->
        // 已安装 → 载入脚本体构造预演（IO 线程；失败如实入对话框态）
        LaunchedEffect(item.id, installedIds) {
            previewBody = if (item.id in installedIds) {
                withContext(Dispatchers.IO) {
                    scriptAssetStore.loadBody(item.id).getOrNull()
                }
            } else {
                null
            }
        }
        ScriptRepoPreviewDialog(
            item = item,
            installed = item.id in installedIds,
            body = previewBody,
            busy = repoBusy,
            canRun = authorized && !busy,
            onDownload = { downloadAsset(item) },
            onUninstall = { uninstallAsset(item) },
            onImport = { body ->
                if (body != null) {
                    scriptName = item.id
                    lang = when (item.kind.lowercase()) {
                        "python" -> ScriptLang.PYTHON
                        else -> ScriptLang.SHELL
                    }
                    scriptBody = body
                    saveMessage = "已导入仓库脚本（只读原样载入，运行前请再确认）"
                    saveFailed = false
                }
                previewItem = null
            },
            onRun = { body ->
                previewItem = null
                startRun(
                    source = "repo:${item.id}@${item.version}",
                    runLang = when (item.kind.lowercase()) {
                        "python" -> ScriptLang.PYTHON
                        else -> ScriptLang.SHELL
                    },
                    body = body,
                    repoAsset = item,
                )
            },
            onDismiss = { previewItem = null },
        )
    }
}

// ── 数据形态（本页私有：输出行 / 运行报告 / 模板）──────────────────────────

/** 快速模板（点填不执行 —— 用户看清了再点运行，防误触发系统级写操作）。 */
private data class ScriptTemplate(
    val label: String,
    val lang: ScriptLang,
    val body: String,
)

private val TEMPLATES = listOf(
    ScriptTemplate(
        label = "Hello Shell",
        lang = ScriptLang.SHELL,
        body = "echo hello from abyss tools\nuname -a\ndate",
    ),
    ScriptTemplate(
        label = "电池快照",
        lang = ScriptLang.SHELL,
        body = "dumpsys battery | head -20",
    ),
    ScriptTemplate(
        label = "存储盘点",
        lang = ScriptLang.SHELL,
        body = "df -h | head -12",
    ),
    ScriptTemplate(
        label = "CPU 信息",
        lang = ScriptLang.SHELL,
        body = "cat /proc/cpuinfo | head -24",
    ),
    ScriptTemplate(
        label = "内存快照",
        lang = ScriptLang.SHELL,
        body = "cat /proc/meminfo | head -18",
    ),
    ScriptTemplate(
        label = "温度监控",
        lang = ScriptLang.SHELL,
        body = "dumpsys thermalservice | head -24",
    ),
    ScriptTemplate(
        label = "网络接口",
        lang = ScriptLang.SHELL,
        body = "ip addr show | head -30",
    ),
    ScriptTemplate(
        label = "连接统计",
        lang = ScriptLang.SHELL,
        body = "cat /proc/net/tcp | head -16\ncat /proc/net/tcp6 | head -16",
    ),
    ScriptTemplate(
        label = "最近日志",
        lang = ScriptLang.SHELL,
        body = "logcat -d -t 80",
    ),
    ScriptTemplate(
        label = "设备属性",
        lang = ScriptLang.SHELL,
        body = "getprop ro.product.model\ngetprop ro.build.version.release\ngetprop ro.build.display.id",
    ),
    ScriptTemplate(
        label = "开发者选项",
        lang = ScriptLang.SHELL,
        body = "settings get global adb_enabled\nsettings get global development_settings_enabled",
    ),
    ScriptTemplate(
        label = "应用计数",
        lang = ScriptLang.SHELL,
        body = "echo \"全部: $(pm list packages | wc -l)\"\necho \"第三方: $(pm list packages -3 | wc -l)\"",
    ),
    ScriptTemplate(
        label = "Python Hello",
        lang = ScriptLang.PYTHON,
        body = "import sys\nprint(f\"hello from python\")\nprint(sys.version)",
    ),
    ScriptTemplate(
        label = "Python 平台",
        lang = ScriptLang.PYTHON,
        body = "import platform\nprint(platform.uname())\nprint(platform.python_version())",
    ),
    ScriptTemplate(
        label = "Python 哈希",
        lang = ScriptLang.PYTHON,
        body = "import hashlib\nprint(hashlib.sha256(b\"abyss tools\").hexdigest())",
    ),
)

/** 输出行类型（stdout / stderr / 系统提示行：exit 码、截断说明、回退标注）。 */
private enum class LineKind { STDOUT, STDERR, SYSTEM }

/** 输出的一行（渲染层按 kind 派生颜色，数据零渲染语义）。 */
private data class OutputLine(val text: String, val kind: LineKind)

/** 一次运行的完整报告（source = 「编辑器」或脚本文件名；raw 供复制 —— 全量）。 */
private data class RunReport(
    val source: String,
    val stamp: String,
    val lines: List<OutputLine>,
    /** 终局裁决：通道成功且 exit 0（重试后取末次尝试；U3 收口，徽章渲染用）。 */
    val ok: Boolean = false,
    /** 末次尝试退出码；null = 未上通道或通道失败（人话区分见输出行）。 */
    val exitCode: Int? = null,
) {
    val raw: String get() = lines.joinToString("\n") { it.text }
}

/** exec 结果的中间形态（通道失败 → exitCode=null，人话标注而非猜测）。 */
private data class RenderedResult(
    val ok: Boolean,
    val exitCode: Int?,
    val lines: List<OutputLine>,
)

/** 输出区展示窗口（最新 N 行 —— 大输出不把重组打爆；完整内容可复制，窗口只是渲染防线）。 */
private const val DISPLAY_LINE_CAP = 400

/** 单流截断的人话提示（ShellGateway 管道纪律的 UI 侧如实上报）。 */
private const val TRUNCATED_NOTE = "输出超限已截断（单流 1MB 上限）"
private const val TIMEOUT_NOTE = "命令超时被强杀（30s 硬超时）—— 退出码不可信"
private const val STREAM_ABANDONED_NOTE = "输出流未收尾（管道被继承），结果不完整"

/** exit 行前缀（非零退出码按失败色渲染 —— 见 [isNonZeroExitLine]）。 */
private const val EXIT_PREFIX = "exit:"

// ── 子组件 ───────────────────────────────────────────────────────────────

/** 页头：返回 + 标题 + Shizuku 状态徽章（DetailHeader 同构，徽章复用终端页语义）。 */
@Composable
private fun ScriptLabHeader(shizukuStatus: ShizukuStatus, onBack: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) {
            Icon(imageVector = Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
        }
        Text(
            text = "脚本实验室",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            // N-UI-002 FR-003：标题显式取色（onSurface）
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        StatusChip(text = shizukuChipText(shizukuStatus), tone = shizukuChipTone(shizukuStatus))
    }
}

private fun shizukuChipText(status: ShizukuStatus): String = when (status) {
    is ShizukuStatus.Running -> if (status.authorized) "Shizuku 已授权" else "Shizuku 未授权"
    ShizukuStatus.NotRunning -> "Shizuku 未运行"
}

private fun shizukuChipTone(status: ShizukuStatus): ChipTone = when (status) {
    is ShizukuStatus.Running -> if (status.authorized) ChipTone.OK else ChipTone.WARN
    ShizukuStatus.NotRunning -> ChipTone.ERROR
}

/** 模块统一卡片容器（surfaceVariant 半透明 —— 伪装 / 终端页同款视觉家族）。 */
@Composable
private fun LabCard(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
            .padding(16.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            // N-UI-002 FR-003：卡片标题显式取色（onSurface）
            color = MaterialTheme.colorScheme.onSurface,
        )
        if (subtitle != null) {
            Spacer(Modifier.size(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.size(8.dp))
        content()
    }
}

/**
 * Shizuku 门禁提示（v0.11.17）：未运行 / 未授权时在页面顶部显示**一行**中性
 * 提示，已授权不渲染。修复动作统一由「仪表盘 · 权限中心」承担 —— 本卡不再
 * 放按钮，避免 18 处「去授权 / 启动 Shizuku」各说一套。
 */
@Composable
private fun ShizukuGateCard(
    shizukuStatus: ShizukuStatus,
    @Suppress("UNUSED_PARAMETER") onRequestPermission: () -> Unit,
    @Suppress("UNUSED_PARAMETER") onOpenShizuku: () -> Unit,
) {
    val running = shizukuStatus as? ShizukuStatus.Running
    // v0.11.17 权限中心改造：授权动作统一收口到「仪表盘 · 权限中心」，
    // 功能页不再置顶棕色引导卡（用户反馈挡眼）—— 只留一行中性提示。
    // 签名保持不变 → 全部调用点零改动编译；两个回调由权限中心接管。
    ShizukuGateNotice(
        running = running != null,
        authorized = running?.authorized == true,
    )
}

/** Python 运行时探测卡：只读探测，诚实三态（可用 / 未检测到 / 通道未就绪）。 */
@Composable
private fun PythonRuntimeCard(
    runtime: String?,
    probing: Boolean,
    probeBlocked: Boolean,
    canProbe: Boolean,
    onProbe: () -> Unit,
) {
    LabCard(title = "Python 运行时探测") {
        when {
            probing -> StatusChip(text = "探测中…", tone = ChipTone.NEUTRAL)
            probeBlocked -> StatusChip(text = "探测需要 Shizuku（当前未就绪）", tone = ChipTone.WARN)
            runtime != null -> StatusChip(text = "Python $runtime 可用", tone = ChipTone.OK)
            else -> StatusChip(text = "未检测到系统 Python", tone = ChipTone.NEUTRAL)
        }
        Spacer(Modifier.size(8.dp))
        Text(
            text = "探测命令：${RunDetectors.PROBE_COMMAND}（经 Shizuku 执行，只读探测）",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.size(10.dp))
        OutlinedButton(onClick = onProbe, enabled = canProbe) { Text("重新探测") }
    }
}

/** 语言选择（SegmentedButton 单选；选 Python 且无运行时 → 诚实告警横幅）。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LanguageCard(
    selected: ScriptLang,
    pythonAvailable: Boolean,
    onSelect: (ScriptLang) -> Unit,
) {
    LabCard(title = "语言") {
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            ScriptLang.entries.forEachIndexed { index, option ->
                SegmentedButton(
                    selected = selected == option,
                    onClick = { onSelect(option) },
                    shape = SegmentedButtonDefaults.itemShape(
                        index = index,
                        count = ScriptLang.entries.size,
                    ),
                ) {
                    Text(option.title)
                }
            }
        }
        if (selected == ScriptLang.PYTHON && !pythonAvailable) {
            Spacer(Modifier.size(6.dp))
            WarnLine(text = "设备无系统 Python：运行将失败")
            // U3 收口（M3E 改版 §5）：无运行时的真实出口（不摆假按钮）——
            // ① 切 Shell（本机即可真实执行）；② 编辑保存 / 复制输出照常。
            // 「在 Linux 域运行」属底座插件真会话能力，就绪前不提供
            // （R1 禁死点击，能力边界明说）。
            TextButton(onClick = { onSelect(ScriptLang.SHELL) }) {
                Text("切到 Shell 运行")
            }
        }
    }
}

/** 语气化告警横幅（WARN 色系 —— ShizukuKit 同款 token，非手写色值）。 */
@Composable
private fun WarnLine(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = ChipTone.WARN.content,
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(ChipTone.WARN.container.copy(alpha = 0.45f))
            .padding(horizontal = 12.dp, vertical = 8.dp),
    )
}

/** 编辑器卡：名字（门禁实时校验）+ 脚本体（等宽多行）+ 快速模板 + 保存。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditorCard(
    lang: ScriptLang,
    name: String,
    nameInvalid: Boolean,
    body: String,
    onNameChange: (String) -> Unit,
    onBodyChange: (String) -> Unit,
    canSave: Boolean,
    onSave: () -> Unit,
    onPickTemplate: (ScriptTemplate) -> Unit,
    saveMessage: String?,
    saveFailed: Boolean,
) {
    LabCard(title = "脚本编辑器", subtitle = "当前语言 ${lang.title}，保存为 <脚本名>.${lang.ext}") {
        OutlinedTextField(
            value = name,
            onValueChange = onNameChange,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            isError = nameInvalid,
            label = { Text("脚本名") },
            supportingText = {
                Text(
                    text = if (nameInvalid) {
                        "非法名：仅字母/数字/./_/-，不能以点开头，长度 1..40"
                    } else {
                        "仅字母/数字/./_/-，不能以点开头，长度 1..40"
                    },
                )
            },
        )
        Spacer(Modifier.size(8.dp))
        TextField(
            value = body,
            onValueChange = onBodyChange,
            modifier = Modifier.fillMaxWidth(),
            minLines = 10,
            textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp),
            label = { Text("脚本体") },
            placeholder = { Text("Shell: 逐行真实执行\nPython: 需设备自带运行时") },
        )
        Spacer(Modifier.size(10.dp))
        Text(
            text = "快速模板（点填不执行，看清了再点运行）",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.size(4.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TEMPLATES.forEach { template ->
                AssistChip(
                    onClick = { onPickTemplate(template) },
                    label = { Text(template.label) },
                )
            }
        }
        Spacer(Modifier.size(10.dp))
        FilledTonalButton(onClick = onSave, enabled = canSave) {
            Text("保存脚本")
        }
        if (saveMessage != null) {
            Spacer(Modifier.size(6.dp))
            SaveFeedbackLine(message = saveMessage, failed = saveFailed)
        }
    }
}

/** 保存 / 删除结果反馈条（成功 OK 色系 / 失败 ERROR 色系 —— 诚实可见）。 */
@Composable
private fun SaveFeedbackLine(message: String, failed: Boolean) {
    Text(
        text = message,
        style = MaterialTheme.typography.bodySmall,
        fontWeight = FontWeight.SemiBold,
        color = if (failed) ChipTone.ERROR.content else ChipTone.OK.content,
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(
                (if (failed) ChipTone.ERROR.container else ChipTone.OK.container).copy(alpha = 0.45f),
            )
            .padding(horizontal = 12.dp, vertical = 8.dp),
    )
}

/** 运行卡：printf 管道路线的诚实说明 + 运行入口（未授权 / 执行中禁用）。 */
@Composable
private fun RunCard(
    canRun: Boolean,
    running: Boolean,
    onRun: () -> Unit,
) {
    LabCard(title = "运行", subtitle = "经 Shizuku（adb shell 上下文）执行当前编辑器内容") {
        FilledTonalButton(
            onClick = onRun,
            enabled = canRun,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(imageVector = Icons.Rounded.PlayArrow, contentDescription = null)
            Spacer(Modifier.size(6.dp))
            Text(if (running) "执行中…" else "运行脚本")
        }
        Spacer(Modifier.size(8.dp))
        // UI-001：执行通道说明段删除（16KB / 30s / 1MB 限额见 FEAT-014 规格）
    }
}

/** 输出卡：stdout/stderr/exit 行如实分色上屏 + 复制 + 运行时间戳。 */
@Composable
private fun OutputCard(
    report: RunReport?,
    running: Boolean,
    onCopy: () -> Unit,
) {
    LabCard(title = "执行输出") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = report?.let { "${it.source} · ${it.stamp}" } ?: "尚无运行",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onCopy, enabled = report != null) { Text("复制输出") }
        }
        Spacer(Modifier.size(4.dp))
        // U3 收口（M3E 改版 §5 脚本实验室行）：运行态四态徽章 —— 只映射
        // 语义干净的两种：exit 0 → APPLIED（读回一致）；未上通道 / 通道
        // 失败 → BLOCKED。exit≠0 是脚本自身失败，由输出行 errorContainer /
        // 警示图标表达（§7 禁令②：失败不用主色收尾，也不冒充四态）。
        if (!running && report != null) {
            when {
                report.ok -> EffectBadge(
                    tone = EffectBadgeTone.APPLIED,
                    honestLabel = "exit 0 · 会话已入账",
                )
                report.exitCode == null -> EffectBadge(
                    tone = EffectBadgeTone.BLOCKED,
                    honestLabel = "未上通道或通道失败（见输出行）",
                )
            }
            Spacer(Modifier.size(6.dp))
        }
        if (running) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // U2（M3E 改版 §5）：脚本执行短等待 → shape-morphing
                // LoadingIndicator（reduced motion 自动降级静态确定态）
                AbyssLoadingIndicator(modifier = Modifier.size(16.dp))
                Text(
                    text = "执行中（单命令网关暂不支持中断，超时 30s 自动返回）…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else if (report == null) {
            Text(
                text = "尚未执行（编辑脚本后点「运行脚本」或脚本库菜单「直接运行」）",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            OutputLines(report)
        }
    }
}

/** 输出行窗口（最新 [DISPLAY_LINE_CAP] 行；完整输出可复制 —— 窗口只是渲染防线）。 */
@Composable
private fun OutputLines(report: RunReport) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 360.dp)
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        if (report.lines.size > DISPLAY_LINE_CAP) {
            Text(
                text = "…（仅展示末 $DISPLAY_LINE_CAP 行，完整输出可复制）",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        report.lines.takeLast(DISPLAY_LINE_CAP).forEach { line ->
            OutputLineText(line = line)
        }
    }
}

/** 单行渲染（U3 收口，M3E 改版 §5 脚本实验室行）：stderr 与非零 exit 行
 *  不再只靠红字 —— errorContainer 容器 + 警示图标 + onErrorContainer 文字
 *  （色彩不单独表意：灰度 / 色觉异常下容器层次与图标仍可辨）。 */
@Composable
private fun OutputLineText(line: OutputLine) {
    val errorLine = line.kind == LineKind.STDERR || isNonZeroExitLine(line)
    if (errorLine) {
        Surface(
            color = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
            shape = MaterialTheme.shapes.extraSmall,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Icon(
                    imageVector = AbyssIcons.icon("warning"),
                    contentDescription = null, // 行文本自述语义，图标不重复朗读
                    modifier = Modifier.size(14.dp),
                )
                Spacer(Modifier.size(6.dp))
                Text(
                    text = line.text,
                    // N-UI-001 D-03：容器托管的错误行文本显式取色（Surface
                    // contentColor 同源，双保险 —— ui_contrast_lint 要求）
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp),
                )
            }
        }
        return
    }
    Text(
        text = line.text,
        color = when (line.kind) {
            LineKind.STDOUT -> MaterialTheme.colorScheme.onSurface
            LineKind.STDERR -> MaterialTheme.colorScheme.error
            LineKind.SYSTEM ->
                if (isNonZeroExitLine(line)) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
        },
        style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp),
        modifier = Modifier.fillMaxWidth(),
    )
}

/** 非零退出码 = 命令失败：exit 行从系统提示色升级为错误色（人话：红即失败）。 */
private fun isNonZeroExitLine(line: OutputLine): Boolean {
    if (line.kind != LineKind.SYSTEM) return false
    if (!line.text.startsWith(EXIT_PREFIX)) return false
    val code = line.text.removePrefix(EXIT_PREFIX).trim().toIntOrNull() ?: return false
    return code != 0
}

/** 脚本库行：名字 + 语言/修改时间 + 操作菜单（载入 / 删除 / 直接运行）。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ScriptRow(
    script: SavedScript,
    timeFormat: SimpleDateFormat,
    canRun: Boolean,
    canDelete: Boolean,
    onLoad: () -> Unit,
    onDelete: () -> Unit,
    onDirectRun: () -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    ListItem(
        modifier = Modifier
            .clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)),
        headlineContent = {
            Text(
                text = script.name,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        supportingContent = {
            Text(
                text = "${script.lang.title}（.${script.lang.ext}）· 修改 ${timeFormat.format(Date(script.modifiedAt))}",
            )
        },
        trailingContent = {
            Box {
                IconButton(onClick = { menuExpanded = true }) {
                    Icon(imageVector = Icons.Rounded.MoreVert, contentDescription = "脚本操作")
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                ) {
                    DropdownMenuItem(
                        text = { Text("载入编辑器") },
                        onClick = {
                            menuExpanded = false
                            onLoad()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("直接运行") },
                        onClick = {
                            menuExpanded = false
                            onDirectRun()
                        },
                        enabled = canRun,
                    )
                    DropdownMenuItem(
                        text = { Text("删除") },
                        onClick = {
                            menuExpanded = false
                            onDelete()
                        },
                        enabled = canDelete,
                    )
                }
            }
        },
    )
}

// ── N-SCR-001：签名脚本仓库卡 + 沙盒预演对话框 ───────────────────────────

/** 仓库卡：索引状态（未拉取 / 加载 / 错误 / 数据）+ 条目行 + 拒收行。 */
@Composable
private fun ScriptRepoCard(
    state: UiState<ScriptIndex>?,
    busy: Boolean,
    message: String?,
    installedIds: Set<String>,
    onRefresh: () -> Unit,
    onOpenItem: (ScriptIndexItem) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = "签名脚本仓库",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.size(2.dp))
                Text(
                    text = "清单经 .minisig 验签后解析，资产带 SHA-256 校验",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            OutlinedButton(enabled = !busy, onClick = onRefresh) {
                if (busy && state is UiState.Loading) {
                    // U2（M3E 改版 §5）：索引拉取短等待 → LoadingIndicator
                    AbyssLoadingIndicator(modifier = Modifier.size(16.dp))
                    Spacer(Modifier.size(6.dp))
                }
                Text("刷新仓库")
            }
        }
        message?.let { msg ->
            Spacer(Modifier.size(6.dp))
            Text(
                text = msg,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        when (val current = state) {
            null, is UiState.Loading -> if (current == null) {
                Spacer(Modifier.size(8.dp))
                Text(
                    text = "默认不自动拉取，点「刷新仓库」显式检查",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            is UiState.Error -> {
                Spacer(Modifier.size(8.dp))
                Text(
                    text = "仓库不可用：${current.message}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
                Text(
                    text = "验签失败或镜像未同步时整页如实报错，绝不渲染半截清单",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            is UiState.Data -> {
                Spacer(Modifier.size(10.dp))
                val index = current.value
                if (index.items.isEmpty() && index.rejected.isEmpty()) {
                    Text(
                        text = "仓库为空（暂无可信脚本）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                index.items.forEach { item ->
                    ScriptRepoRow(
                        item = item,
                        installed = item.id in installedIds,
                        onOpen = { onOpenItem(item) },
                    )
                }
                index.rejected.forEach { rejected ->
                    Spacer(Modifier.size(4.dp))
                    Text(
                        text = "拒收 ${rejected.id}：${rejected.reason}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** 仓库条目行（id + 版本 + 风险徽章 + 摘要 + 已安装态）。 */
@Composable
private fun ScriptRepoRow(
    item: ScriptIndexItem,
    installed: Boolean,
    onOpen: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onOpen)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = item.id,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.size(6.dp))
                Text(
                    text = "v${item.version}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.size(6.dp))
                if (installed) {
                    StatusChip(text = "已安装", tone = ChipTone.OK)
                } else {
                    StatusChip(text = "已签名", tone = ChipTone.INFO)
                }
            }
            if (item.summary.isNotBlank()) {
                Spacer(Modifier.size(2.dp))
                Text(
                    text = item.summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        StatusChip(text = riskLevelOf(item).chipLabel(), tone = riskTone(item))
    }
}

private fun riskTone(item: ScriptIndexItem): ChipTone = when (riskLevelOf(item)) {
    ScriptRiskLevel.LOW -> ChipTone.OK
    ScriptRiskLevel.MEDIUM -> ChipTone.INFO
    ScriptRiskLevel.HIGH -> ChipTone.WARN
}

/**
 * 沙盒预演对话框（FR-005：只读展示命令序列 + EffectScope 预估 + 扫描裁决，
 * 绝不下发命令 —— 唯一执行入口是用户显式点「运行」）。
 */
@Composable
private fun ScriptRepoPreviewDialog(
    item: ScriptIndexItem,
    installed: Boolean,
    body: String?,
    busy: Boolean,
    canRun: Boolean,
    onDownload: () -> Unit,
    onUninstall: () -> Unit,
    onImport: (String?) -> Unit,
    onRun: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val preview = remember(item.id, body) { body?.let { buildPreview(item, it) } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = "预演 · ${item.id}") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                InfoRow(label = "版本", value = "v${item.version}")
                InfoRow(label = "风险", value = riskLevelOf(item).chipLabel())
                InfoRow(label = "体积", value = humanizeAssetSize(item.sizeBytes))
                InfoRow(label = "SHA-256", value = item.sha256.take(16) + "…")
                when {
                    !installed -> {
                        Text(
                            text = "未安装：下载后校验 SHA-256 并以数据补丁落应用私有目录",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    preview == null -> {
                        Text(
                            text = "已安装但脚本体读取失败（资产目录可查诊断中心）",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    else -> {
                        Text(
                            text = "将执行的命令序列（${preview.commandLines.size} 行，预演不执行）：",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        preview.commandLines.take(30).forEach { line ->
                            Text(
                                text = line,
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (preview.commandLines.size > 30) {
                            Text(
                                text = "（其余 ${preview.commandLines.size - 30} 行省略）",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            text = "生效范围：${preview.effectScope.target}，${preview.effectScope.honestLabel}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (preview.scanViolations.isEmpty()) {
                            StatusChip(text = "静态扫描通过", tone = ChipTone.OK)
                        } else {
                            StatusChip(text = "扫描命中 ${preview.scanViolations.size} 条红线", tone = ChipTone.WARN)
                            preview.scanViolations.forEach { v ->
                                Text(
                                    text = "${v.rule} 第${v.lineNo}行：${v.humanMessage}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                        if (!preview.importable) {
                            Text(
                                text = "高危条目或扫描未过：仅可只读查看，不提供导入与运行",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                when {
                    !installed -> TextButton(enabled = !busy, onClick = onDownload) { Text("下载安装") }
                    preview != null && preview.importable -> {
                        TextButton(onClick = { onImport(body) }) { Text("导入编辑器") }
                        if (canRun) {
                            TextButton(onClick = { onRun(body ?: return@TextButton) }) { Text("运行") }
                        }
                    }
                    installed -> TextButton(enabled = !busy, onClick = onUninstall) { Text("卸载") }
                }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
    )
}
