package com.abyss.tools.core.common.background

/**
 * N-BG-009 §5.3.1 通道 C · `find` 输出纯解析器（纯 JVM，零 Android 依赖）。
 *
 * 通道 C（Shizuku 只读发现，可选、默认关）的固定命令模板
 * `find /sdcard -type f -iname '*.mpkg'` 输出**每行一个路径**；本对象
 * 只做数据解析：
 *  - 空行 / 超 [MAX_PATH_CHARS] 行 / 含控制字符的行 → 丢弃；
 *  - 非 `.mpkg` 后缀行 → 丢弃（与命令模板口径互为纵深）；
 *  - 去重 + [MAX_PATHS] 截断；
 *  - **绝不执行、绝不拼接任何输出内容为命令**（SEC-003：注入样字符串
 *    仅作数据处理）。
 *
 * 结果只作「路径线索」（NEED_AUTH），不绕过系统权限（FR-013）。
 */
object MpkgFindOutputParser {

    /** 与扫描结果上限同口径（FR-015）。 */
    const val MAX_PATHS = 2000

    /** 路径字符上限（Linux PATH_MAX 4096 同口径）。 */
    const val MAX_PATH_CHARS = 4096

    /**
     * 解析 find 输出（含空格 / 中文 / 换行路径均按整行处理；
     * `maxPaths` 可注入供单测缩放）。
     */
    fun parsePaths(output: String, maxPaths: Int = MAX_PATHS): List<String> {
        val seen = LinkedHashSet<String>()
        for (rawLine in output.lineSequence()) {
            val line = rawLine.removeSuffix("\r")
            if (line.isEmpty()) continue
            if (line.length > MAX_PATH_CHARS) continue
            if (line.any { it.code < 0x20 }) continue
            if (!line.endsWith(".mpkg", ignoreCase = true)) continue
            if (!seen.add(line)) continue
            if (seen.size >= maxPaths) break
        }
        return seen.toList()
    }
}
