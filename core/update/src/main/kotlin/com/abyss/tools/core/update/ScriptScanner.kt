package com.abyss.tools.core.update

/**
 * 脚本静态扫描（N-SCR-001 FR-004，SEC-011 可执行内容红线）。
 *
 * 导入前的第一道闸：六类红线逐行扫描（AC-003），命中即拒绝执行 ——
 * 该脚本仅可「只读查看」，绝不带上通道。规则全部纯函数可单测；
 * 诚实边界：这是**启发式防线不是沙箱**（脚本经 uid 2000 shell 执行，
 * 能力边界由 Shizuku 通道本身决定），红线的职责是把「一眼恶意」挡在
 * 预演之前，而不是证明脚本无害。
 *
 * 六类红线（编号即诊断归档键）：
 *  - S1 su 提权（su / /system/bin/su / su -c）
 *  - S2 跨应用私有目录访问（/data/data|/data/user/<n>/ 下非自身包）
 *  - S3 静默安装（pm install / cmd package install —— SEC-010 高危）
 *  - S4 网络外传（curl / wget / nc —— 原始输出出端，SEC-009 红线）
 *  - S5 系统日志导出（logcat -f / dumpsys dropbox 落盘外传前置）
 *  - S6 secure/global 设置改写（settings put secure|global —— 高危面）
 */
object ScriptScanner {

    /** 诊断行截断长度（超长行只保留前缀 —— 可读性，不吞证据）。 */
    const val MAX_LINE_SNIPPET = 96

    /** 单条红线命中（人话 + 行号 + 原行截断，诊断中心可直接归档）。 */
    data class Violation(
        val rule: String,
        val lineNo: Int,
        val line: String,
        val humanMessage: String,
    ) {
        init {
            require(line.length <= MAX_LINE_SNIPPET) {
                "Violation.line 必须由 scan 截断后构造（当前 ${line.length}）"
            }
        }
    }

    private data class Rule(
        val code: String,
        val pattern: Regex,
        val message: String,
    )

    private val RULES: List<Rule> = listOf(
        Rule(
            "S1",
            Regex("""/system/bin/su\b|\bsu\s+-[a-zA-Z]|(^|[;&|])\s*su\s*$"""),
            "提权命令 su（脚本不得请求 root）",
        ),
        Rule(
            "S3",
            Regex("""\b(pm|cmd\s+package)\s+install\b"""),
            "静默安装（安装必须经用户确认页，SEC-010）",
        ),
        Rule(
            "S4",
            Regex("""(^|[;&|\s])(curl|wget|nc|busybox)\b"""),
            "网络外传原始输出（脚本一律不出端，SEC-009）",
        ),
        Rule(
            "S5",
            Regex("""\blogcat\b[^&|]*\s-f\s|dumpsys\s+dropbox"""),
            "系统日志导出落盘（敏感数据出端前置动作）",
        ),
        Rule(
            "S6",
            Regex("""\bsettings\s+put\s+(secure|global)\b"""),
            "secure/global 设置改写（高危面，需 VerifiedAction 通道）",
        ),
    )

    private val DATA_PREFIX = Regex("""(/data/data/|/data/user/\d+/)([A-Za-z0-9._]+)""")

    /**
     * 扫描脚本体（[selfPackage] 豁免 S2 自身目录访问）。
     * 逐行 + 逐规则；返回全部命中（空 = 通过）。
     */
    fun scan(body: String, selfPackage: String = "com.abyss.tools"): List<Violation> {
        val violations = mutableListOf<Violation>()
        body.lineSequence().forEachIndexed { index, rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty()) return@forEachIndexed
            val lineNo = index + 1
            for (rule in RULES) {
                if (rule.pattern.containsMatchIn(line)) {
                    violations += Violation(rule.code, lineNo, line.take(MAX_LINE_SNIPPET), rule.message)
                }
            }
            // S2：/data/data|/data/user/<n>/ 后跟非自身包名 → 命中
            DATA_PREFIX.find(line)?.let { match ->
                val pkg = match.groupValues[2]
                if (pkg.isNotEmpty() && pkg != selfPackage) {
                    violations += Violation(
                        "S2",
                        lineNo,
                        line.take(MAX_LINE_SNIPPET),
                        "跨应用私有目录访问（$pkg 非本应用目录）",
                    )
                }
            }
        }
        return violations
    }

    /** 扫描通过判定（AC-003 用例入口）。 */
    fun passes(body: String, selfPackage: String = "com.abyss.tools"): Boolean =
        scan(body, selfPackage).isEmpty()
}
