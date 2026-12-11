package com.abyss.tools.core.common.background

/**
 * N-BG-007 §5.6 · 统一人话回执（FR-012 / R-07）。
 *
 * 全链路失败经本扩展收敛为人话：UI 不出现 `E_BG_*` 英文码；`detail`
 * 分类只进诊断日志（脱敏），不进 UI。文案口径 = DC-014 §5（≤18 字）。
 *
 * 消费纪律：链路内抛错一律 `IllegalStateException(人话)` 或
 * [ContractException]（code 自带 userMessage）；裸 IO 异常（流中断 /
 * 磁盘故障）由本映射兜底「导入失败」，不透出原始英文消息。
 */
fun Throwable.toHumanMessage(): String = when (this) {
    is ContractException -> code.userMessage
    is IllegalStateException -> message ?: "导入失败"
    else -> "导入失败"
}
