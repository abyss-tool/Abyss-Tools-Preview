package com.abyss.tools.core.shell

import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * 统一会话日志与撤销中心（N-EXP-002，P1 · M2）。
 *
 * 把 AppMgr / SysPower / ShizukuKit / Disguise / PluginBroker 各自为政的
 * 历史记录收敛成一条带 [EffectState] 终态的会话日志，并支持「撤销最近一次
 * 可撤销动作」—— 撤销本身也是一条 SessionEvent，且必须再次走
 * [ActionRunner] 的 verify 读回断言（FR-003）。
 *
 * 分层（对齐 EffectStateStore / DiagnosticsLog 先例）：
 *  - 本文件纯 JVM 零 Android 依赖（AGENTS.md 模块纪律），JUnit 可单测；
 *  - [SessionLogHub] 是全局挂点（[ActionRunner] 每次裁决就地上报），
 *    app 壳在 ServiceRegistry.init 把唯一实例挂上去；
 *  - 持久化 = 应用私有目录 `session/session-log.jsonl`（JSONL 追加写，
 *    坏行跳过不整档丢弃 —— AC-003；filesDir 本身即 0700 应用私有，文件
 *    权限最小化由此承担，FR-005 的加密存储仍按原计划留给 N-EXP-005）；
 *  - [UndoCenter] 只做编排：回滚动作由执行方注册（进程内注册表，
 *    rollbackRef 过期即拒 —— 撤销按钮置灰并说明原因，FR 失败语义）。
 *
 * 日志只增不改（FR-006）：清理是显式动作且留下 [SessionOutcome.PURGED]
 * 记录；写失败不阻断主动作（append 返回 failure，由 UI 标注「本次操作
 * 未记入会话日志」—— FR 失败语义原文）。
 */

/** 会话终态口径（与 EffectStateStore.Outcome 同源 + PURGE 清理标记）。 */
enum class SessionOutcome(val label: String) {
    APPLIED("已生效"),
    REVERTED("已回滚"),
    BLOCKED("被拦截"),
    PROFILE_ONLY("仅档案"),
    PURGED("已清空"),
}

/** 动作发起方（FR-001 actor 字段：用户主动 vs 撤销链）。 */
enum class SessionActor(val label: String) {
    USER("用户"),
    UNDO("撤销"),
}

/** 一条统一会话事件（JSONL 落盘形态即本类逐字段镜像）。 */
data class SessionEvent(
    /** 稳定唯一 id（UUID —— 撤销按钮按 id 定位）。 */
    val id: String,
    /** 动作 id（与 ActionRunner / VerifiedAction.id 同源）。 */
    val actionId: String,
    /** 归属工具域（展示用，如 disguise / syspower / scriptlab）。 */
    val toolId: String,
    val atMs: Long,
    val outcome: SessionOutcome,
    /** 人话终态说明（Reverted.reason / Blocked.humanMessage / 成功摘要）。 */
    val note: String,
    val actor: SessionActor,
    /** 是否可撤销（false 的动作不展示撤销入口，FR-001）。 */
    val reversible: Boolean,
    /** 撤销引用（进程内 UndoCenter 注册表键；重启后失效 = 按钮置灰）。 */
    val rollbackRef: String? = null,
)

/**
 * 全局会话日志挂点（N-EXP-002 FR-002）：app 壳 init 时把 [log] 指向唯一
 * 实例 —— 既有 / 未来的全部 [ActionRunner]（伪装四件套、策略模板、撤销
 * 链）零改动自动入账；feature 层经 [declare] / [RollbackRegistry] 挂
 * 富元数据与撤销提供方（与 EffectStateStore 的 object 先例同构）。
 * log = null = 单测 / 纯内核场景（上报丢弃）。
 */
object SessionLogHub {
    @Volatile
    var log: SessionLog? = null

    /** ActionRunner 终态上报入口。 */
    fun recordOutcome(actionId: String, state: EffectState<*>) {
        log?.recordOutcome(actionId, state)
    }

    /** 执行方预声明（富元数据随终态一次性消费）。 */
    fun declare(actionId: String, declaration: SessionDeclaration) {
        log?.declare(actionId, declaration)
    }
}

/**
 * 撤销提供方注册表（进程内全局，N-EXP-002 FR-003 / N-POL-001 撤销接线）：
 * 执行方在动作下发前注册 rollbackRef → 逆动作工厂；[UndoCenter] 消费即
 * 取出（一次性）。跨模块（feature:syspower → app 的 UndoCenter）经全局
 * 注册表解耦 —— 与 SessionLogHub 同构。
 */
object RollbackRegistry {
    private val providers = ConcurrentHashMap<String, UndoCenter.RollbackProvider>()

    fun register(rollbackRef: String, provider: UndoCenter.RollbackProvider) {
        require(rollbackRef.isNotBlank()) { "rollbackRef 不能为空" }
        providers[rollbackRef] = provider
    }

    fun isRegistered(rollbackRef: String): Boolean = providers.containsKey(rollbackRef)

    /** 取出并移除（一次性消费 —— 撤销后引用即失效）。 */
    internal fun take(rollbackRef: String): UndoCenter.RollbackProvider? = providers.remove(rollbackRef)

    /** 单测隔离用（生产代码禁用）。 */
    fun resetForTest() = providers.clear()
}

/** 执行方对即将运行的动作预声明富元数据（撤销位 / 归属域 / 发起方）。 */
data class SessionDeclaration(
    val toolId: String? = null,
    val actor: SessionActor = SessionActor.USER,
    val reversible: Boolean = false,
    val rollbackRef: String? = null,
)

/**
 * 会话日志本体：内存快照 + JSONL 追加写（同 id 幂等去重由调用方保证，
 * 本类只管顺序追加）。线程安全（app 桥接可能来自任意协程线程）。
 */
class SessionLog(
    /** null = 纯内存模式（单测 / bridge 未接文件系统）。 */
    private val file: File? = null,
    private val clock: () -> Long = System::currentTimeMillis,
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
) {
    private val lock = Any()
    private val events = ArrayDeque<SessionEvent>()
    private val declarations = ConcurrentHashMap<String, SessionDeclaration>()
    private val seq = AtomicLong(0L)

    /** 载入时被跳过的坏行数（诊断口径：坏行跳过，不整档丢弃）。 */
    var badLines: Int = 0
        private set

    /** 最近一次 append 的落盘失败原因（UI「未记入会话日志」标注依据）。 */
    @Volatile
    var lastWriteError: String? = null
        private set

    // ── 生命周期 ─────────────────────────────────────────────────────

    /** 读档：逐行解析，坏行跳过并计数；无档 / 读失败 → 保留内存态。 */
    fun load(): Result<Unit> = runCatching {
        val target = file ?: return@runCatching
        synchronized(lock) {
            events.clear()
            badLines = 0
            if (!target.isFile) return@runCatching
            target.readLines(Charsets.UTF_8).forEach { line ->
                if (line.isBlank()) return@forEach
                val parsed = SessionLogCodec.decode(line)
                if (parsed == null) badLines++ else appendLocked(parsed)
            }
            trimLocked()
        }
    }

    /** 追加一条事件：内存 + 落盘。落盘失败不回滚内存（日志尽力而为，
     *  UI 由 [lastWriteError] 标注 —— FR 失败语义原文）。
     *  内存触顶裁剪时改走全量重写（否则文件与内存上限脱钩、无界增长）。 */
    fun append(event: SessionEvent): Result<Unit> {
        var trimmed = false
        synchronized(lock) {
            appendLocked(event)
            val before = events.size
            trimLocked()
            trimmed = events.size != before
        }
        val result = if (trimmed) rewriteFile() else persistOne(event)
        result.onFailure { lastWriteError = it.message }
        return result
    }

    /**
     * ActionRunner 终态 → 会话事件（app 桥接的唯一入口）：
     * 富元数据来自 [declare]（一次性消费 —— 同一动作只入账一次）。
     */
    fun recordOutcome(actionId: String, state: EffectState<*>) {
        val declaration = declarations.remove(actionId) ?: SessionDeclaration()
        val event = when (state) {
            is EffectState.Applied<*> -> SessionEvent(
                id = newId(),
                actionId = actionId,
                toolId = declaration.toolId ?: deriveToolId(actionId),
                atMs = clock(),
                outcome = SessionOutcome.APPLIED,
                note = "已生效（读回一致 · ${state.scope.honestLabel}）",
                actor = declaration.actor,
                reversible = declaration.reversible,
                rollbackRef = declaration.rollbackRef,
            )
            is EffectState.Reverted -> SessionEvent(
                id = newId(),
                actionId = actionId,
                toolId = declaration.toolId ?: deriveToolId(actionId),
                atMs = clock(),
                outcome = SessionOutcome.REVERTED,
                note = state.reason,
                actor = declaration.actor,
                reversible = false,
                rollbackRef = null,
            )
            is EffectState.Blocked -> SessionEvent(
                id = newId(),
                actionId = actionId,
                toolId = declaration.toolId ?: deriveToolId(actionId),
                atMs = clock(),
                outcome = SessionOutcome.BLOCKED,
                note = state.error.humanMessage,
                actor = declaration.actor,
                reversible = false,
                rollbackRef = null,
            )
            is EffectState.ProfileOnly -> SessionEvent(
                id = newId(),
                actionId = actionId,
                toolId = declaration.toolId ?: deriveToolId(actionId),
                atMs = clock(),
                outcome = SessionOutcome.PROFILE_ONLY,
                note = state.note,
                actor = declaration.actor,
                reversible = false,
                rollbackRef = null,
            )
        }
        append(event).onFailure { lastWriteError = it.message }
    }

    /** 执行方预声明（一次性消费；reversible 动作必须同时给 rollbackRef）。 */
    fun declare(actionId: String, declaration: SessionDeclaration) {
        if (declaration.reversible) {
            require(!declaration.rollbackRef.isNullOrBlank()) {
                "可撤销动作必须携带 rollbackRef（N-EXP-002 FR-001）"
            }
        }
        declarations[actionId] = declaration
    }

    /**
     * 非 EffectState 来源的事件工厂（PluginBroker 审计等直挂通道）：
     * id / atMs 由本类统一生成（调用方只填语义字段）。
     */
    fun newEvent(
        actionId: String,
        toolId: String,
        outcome: SessionOutcome,
        note: String,
        reversible: Boolean = false,
        rollbackRef: String? = null,
        actor: SessionActor = SessionActor.USER,
    ): SessionEvent = SessionEvent(
        id = newId(),
        actionId = actionId,
        toolId = toolId,
        atMs = clock(),
        outcome = outcome,
        note = note,
        actor = actor,
        reversible = reversible,
        rollbackRef = rollbackRef,
    )

    /** 事件快照（时间正序；UI 倒序渲染由展示层决定）。 */
    fun events(): List<SessionEvent> = synchronized(lock) { events.toList() }

    /**
     * 显式清理（FR-006）：清空全部事件并留下一条 PURGED 记录。
     * 清空 = 全量重写（这是唯一允许「改」日志的操作，且动作本身留痕）。
     */
    fun purge(): Result<SessionEvent> {
        val marker = SessionEvent(
            id = newId(),
            actionId = "session.purge",
            toolId = "session",
            atMs = clock(),
            outcome = SessionOutcome.PURGED,
            note = "会话日志已清空（本条为清理留痕）",
            actor = SessionActor.USER,
            reversible = false,
        )
        synchronized(lock) {
            events.clear()
            appendLocked(marker)
        }
        val write = rewriteFile()
        return if (write.isSuccess) Result.success(marker) else write.map { marker }
    }

    /** 单测隔离用（生产代码禁用）。 */
    fun resetForTest() {
        synchronized(lock) {
            events.clear()
            badLines = 0
        }
        declarations.clear()
        lastWriteError = null
        file?.delete()
    }

    // ── 内部 ─────────────────────────────────────────────────────────

    private fun appendLocked(event: SessionEvent) {
        events.addLast(event)
    }

    private fun trimLocked() {
        while (events.size > maxEntries) events.removeFirst()
    }

    private fun newId(): String = "${clock()}-${seq.incrementAndGet()}-${UUID.randomUUID()}"

    private fun persistOne(event: SessionEvent): Result<Unit> = runCatching {
        val target = file ?: return@runCatching
        target.parentFile?.takeIf { !it.exists() }?.let { parent ->
            if (!parent.mkdirs()) throw IOException("无法创建会话日志目录：${parent.absolutePath}")
        }
        if (target.exists() && !target.isFile) {
            throw IOException("会话日志路径不是普通文件：${target.absolutePath}")
        }
        target.appendText(SessionLogCodec.encode(event) + "\n", Charsets.UTF_8)
    }

    private fun rewriteFile(): Result<Unit> = runCatching {
        val target = file ?: return@runCatching
        val snapshot = synchronized(lock) { events.toList() }
        target.parentFile?.takeIf { !it.exists() }?.let { parent ->
            if (!parent.mkdirs()) throw IOException("无法创建会话日志目录：${parent.absolutePath}")
        }
        val tmp = File(target.parentFile, target.name + ".tmp")
        try {
            tmp.writeText(snapshot.joinToString("") { SessionLogCodec.encode(it) + "\n" }, Charsets.UTF_8)
            if (target.exists() && !target.delete()) {
                throw IOException("无法替换会话日志：${target.absolutePath}")
            }
            if (!tmp.renameTo(target)) {
                throw IOException("会话日志改名失败：${target.absolutePath}")
            }
        } finally {
            if (tmp.exists()) tmp.delete()
        }
    }

    private fun deriveToolId(actionId: String): String =
        actionId.substringBefore('.').ifBlank { "unknown" }

    companion object {
        /** 内存 / 落盘条数上限（UI-001 精神：日志是撤销面不是审计湖）。 */
        const val DEFAULT_MAX_ENTRIES: Int = 500
    }
}

/**
 * 撤销中心：rollbackRef → 回滚动作工厂的进程内注册表 + 编排执行。
 *
 * 失败语义（spec 原文）：撤销失败 → [UndoOutcome.Failed] 且保留原事件
 * （绝不「假装已撤销」）；rollbackRef 缺失 / 无注册（重启后失效）→
 * [UndoOutcome.Refused]（撤销按钮置灰的原因即此）；撤销动作本身再次走
 * ActionRunner（apply → verify 读回 → rollback），终态经
 * [SessionLogHub] 自动入账（actor=UNDO，见 [SessionLog.declare]）。
 */
class UndoCenter(
    private val log: SessionLog,
    private val runner: ActionRunner = ActionRunner(),
) {
    /** 回滚动作工厂：返回一条完整的 VerifiedAction（自带 verify / rollback）。 */
    fun interface RollbackProvider {
        suspend fun inverse(): VerifiedAction<*>
    }

    /** 注册 / 覆盖一个回滚引用（[RollbackRegistry] 全局表的便捷入口）。 */
    fun register(rollbackRef: String, provider: RollbackProvider) {
        RollbackRegistry.register(rollbackRef, provider)
    }

    /** 注册表是否仍持有该引用（UI 撤销按钮可用性判据之一）。 */
    fun isRegistered(rollbackRef: String): Boolean = RollbackRegistry.isRegistered(rollbackRef)

    suspend fun undo(eventId: String): UndoOutcome {
        val event = log.events().firstOrNull { it.id == eventId }
            ?: return UndoOutcome.Refused("会话中找不到该事件（可能已被清理）")
        if (!event.reversible) return UndoOutcome.Refused("该动作不可撤销")
        val rollbackRef = event.rollbackRef
            ?: return UndoOutcome.Refused("该事件未携带撤销引用")
        val provider = RollbackRegistry.take(rollbackRef)
            ?: return UndoOutcome.Refused("撤销引用已过期（应用重启后失效），请用页面内恢复入口")
        val action = runCatching { provider.inverse() }
            .getOrElse {
                return UndoOutcome.Failed(
                    event,
                    "回滚动作构造失败：${it.message ?: it.javaClass.simpleName}",
                )
            }
        // 撤销链入账：actor=UNDO，撤销动作不可再撤销（防乒乓）
        log.declare(
            action.id,
            SessionDeclaration(
                toolId = event.toolId,
                actor = SessionActor.UNDO,
                reversible = false,
            ),
        )
        return when (val state = runner.run(action)) {
            is EffectState.Applied<*> -> UndoOutcome.Done(event, state)
            is EffectState.Reverted -> UndoOutcome.Failed(event, "系统未接受回滚，已再次回滚并保留原状态")
            is EffectState.Blocked -> UndoOutcome.Failed(event, "回滚被拦截：${state.error.humanMessage}")
            is EffectState.ProfileOnly -> UndoOutcome.Failed(event, "回滚仅产出档案（${state.note}），原状态保留")
        }
    }

}

/** 撤销编排结果（人话出口，不抛异常穿透 UI）。 */
sealed interface UndoOutcome {
    /** 撤销成功（读回断言通过）。 */
    data class Done(val original: SessionEvent, val state: EffectState<*>) : UndoOutcome

    /** 拒绝撤销（事件缺失 / 不可撤销 / 引用过期）。 */
    data class Refused(val reason: String) : UndoOutcome

    /** 撤销执行失败（原事件保留，绝不假装已撤销）。 */
    data class Failed(val original: SessionEvent?, val reason: String) : UndoOutcome
}

/** 人话映射（设置页会话分区直接消费）。 */
fun UndoOutcome.humanMessage(): String = when (this) {
    is UndoOutcome.Done -> "已撤销「${original.note}」"
    is UndoOutcome.Refused -> "无法撤销：$reason"
    is UndoOutcome.Failed -> "撤销失败：$reason"
}

/**
 * JSONL 编解码（扁平对象：String / Long / Boolean / null）。
 * 手写而非引 kotlinx-serialization —— core:shell 维持零 serialization
 * 插件面（AGENTS.md「CI 编译面最小」纪律）；编码 / 解码全覆盖单测，
 * 坏行返回 null 由调用方跳过（AC-003）。
 */
internal object SessionLogCodec {

    fun encode(event: SessionEvent): String = buildString {
        append('{')
        field("id", event.id)
        append(',')
        field("actionId", event.actionId)
        append(',')
        field("toolId", event.toolId)
        append(',')
        field("atMs", event.atMs)
        append(',')
        field("outcome", event.outcome.name)
        append(',')
        field("note", event.note)
        append(',')
        field("actor", event.actor.name)
        append(',')
        field("reversible", event.reversible)
        append(',')
        field("rollbackRef", event.rollbackRef)
        append('}')
    }

    fun decode(line: String): SessionEvent? {
        val tokens = tokenizeObject(line) ?: return null
        fun str(key: String): String? = (tokens[key] as? Token.StringToken)?.value
        fun long(key: String): Long? = (tokens[key] as? Token.NumberToken)?.value?.toLongOrNull()
        fun bool(key: String): Boolean? = (tokens[key] as? Token.BoolToken)?.value
        val id = str("id") ?: return null
        val actionId = str("actionId") ?: return null
        val toolId = str("toolId") ?: return null
        val atMs = long("atMs") ?: return null
        val outcome = str("outcome")?.let { runCatching { SessionOutcome.valueOf(it) }.getOrNull() } ?: return null
        val note = str("note") ?: return null
        val actor = str("actor")?.let { runCatching { SessionActor.valueOf(it) }.getOrNull() } ?: SessionActor.USER
        val reversible = bool("reversible") ?: return null
        val rollbackRef = (tokens["rollbackRef"] as? Token.StringToken)?.value
        if (id.isBlank() || actionId.isBlank()) return null
        return SessionEvent(
            id = id,
            actionId = actionId,
            toolId = toolId,
            atMs = atMs,
            outcome = outcome,
            note = note,
            actor = actor,
            reversible = reversible,
            rollbackRef = rollbackRef,
        )
    }

    private fun StringBuilder.field(name: String, value: String?) {
        append('"').append(escape(name)).append("\":")
        if (value == null) append("null") else append('"').append(escape(value)).append('"')
    }

    private fun StringBuilder.field(name: String, value: Long) {
        append('"').append(escape(name)).append("\":").append(value)
    }

    private fun StringBuilder.field(name: String, value: Boolean) {
        append('"').append(escape(name)).append("\":").append(value)
    }

    private fun escape(raw: String): String = buildString(raw.length + 8) {
        for (ch in raw) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                '\b' -> append("\\b")
                else -> if (ch < ' ') append("\\u%04x".format(ch.code)) else append(ch)
            }
        }
    }

    private sealed interface Token {
        data class StringToken(val value: String) : Token
        data class NumberToken(val value: String) : Token
        data class BoolToken(val value: Boolean) : Token
        data object NullToken : Token
    }

    /** 可变游标（扁平解析器的共享下标）。 */
    private class Cursor(var i: Int)

    /** 极简扁平 JSON 对象解析：任何结构异常 → null（fail-closed）。 */
    private fun tokenizeObject(line: String): Map<String, Token>? {
        val cur = Cursor(0)
        val out = linkedMapOf<String, Token>()
        fun skipWhitespace() {
            while (cur.i < line.length && line[cur.i].isWhitespace()) cur.i++
        }
        skipWhitespace()
        if (cur.i >= line.length || line[cur.i] != '{') return null
        cur.i++
        skipWhitespace()
        if (cur.i < line.length && line[cur.i] == '}') return out
        while (true) {
            skipWhitespace()
            if (cur.i >= line.length || line[cur.i] != '"') return null
            val key = parseString(line, cur) ?: return null
            skipWhitespace()
            if (cur.i >= line.length || line[cur.i] != ':') return null
            cur.i++
            skipWhitespace()
            if (cur.i >= line.length) return null
            val value: Token = when (line[cur.i]) {
                '"' -> Token.StringToken(parseString(line, cur) ?: return null)
                't' -> {
                    if (!line.startsWith("true", cur.i)) return null
                    cur.i += 4
                    Token.BoolToken(true)
                }
                'f' -> {
                    if (!line.startsWith("false", cur.i)) return null
                    cur.i += 5
                    Token.BoolToken(false)
                }
                'n' -> {
                    if (!line.startsWith("null", cur.i)) return null
                    cur.i += 4
                    Token.NullToken
                }
                else -> {
                    val start = cur.i
                    while (cur.i < line.length && (line[cur.i].isDigit() || line[cur.i] == '-')) cur.i++
                    if (cur.i == start) return null
                    Token.NumberToken(line.substring(start, cur.i))
                }
            }
            out[key] = value
            skipWhitespace()
            if (cur.i >= line.length) return null
            when (line[cur.i]) {
                ',' -> {
                    cur.i++
                    continue
                }
                '}' -> return out
                else -> return null
            }
        }
    }

    /** 从游标（指向开引号）解析字符串；成功时游标停在闭引号后。 */
    private fun parseString(line: String, cur: Cursor): String? {
        if (cur.i >= line.length || line[cur.i] != '"') return null
        cur.i++
        val sb = StringBuilder()
        while (cur.i < line.length) {
            when (val ch = line[cur.i]) {
                '"' -> {
                    cur.i++
                    return sb.toString()
                }
                '\\' -> {
                    cur.i++
                    if (cur.i >= line.length) return null
                    when (val esc = line[cur.i]) {
                        '\\' -> sb.append('\\')
                        '"' -> sb.append('"')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'b' -> sb.append('\b')
                        'u' -> {
                            if (cur.i + 4 >= line.length) return null
                            val hex = line.substring(cur.i + 1, cur.i + 5)
                            val code = hex.toIntOrNull(16) ?: return null
                            sb.append(code.toChar())
                            cur.i += 4
                        }
                        else -> return null
                    }
                    cur.i++
                }
                else -> {
                    if (ch < ' ') return null
                    sb.append(ch)
                    cur.i++
                }
            }
        }
        return null
    }
}
