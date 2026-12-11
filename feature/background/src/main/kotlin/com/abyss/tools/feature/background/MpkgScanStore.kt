package com.abyss.tools.feature.background

import com.abyss.tools.core.common.background.MpkgScanIndex
import com.abyss.tools.core.common.background.MpkgScanItem
import java.io.File

/**
 * N-BG-009 §5.4 / D-4 · 扫描索引仓储（`filesDir/mpkg_scan/index.json`）。
 *
 * `abyss-mpkg-scan-v1` 是**发现层缓存**，与 DC-014 资产清单严格分界：
 *  - 不写 `BackgroundRepository`、不递增 `revision`、不登记资产；
 *  - 不进诊断导出（本类只读写私有目录单文件）；
 *  - 7 天 TTL（过期即弃，冷启自动剔除）；一键清理删除文件即无痕；
 *  - 读取 fail-closed：schema 不符 / 坏 JSON → 整份丢弃重扫；
 *    坏行在反序列化层跳过（[MpkgScanIndex.deserialize]）。
 *
 * 写入原子性：临时文件 + rename（不产生半份索引）。
 */
class MpkgScanStore(private val file: File) {

    /** 读上轮索引（不存在 / 过期 / 坏文件 → null = 全量重扫）。 */
    fun load(nowMs: Long = System.currentTimeMillis()): List<MpkgScanItem>? {
        if (!file.exists()) return null
        val raw = runCatching { file.readText() }.getOrNull() ?: return null
        val data = MpkgScanIndex.deserialize(raw) ?: return null
        if (MpkgScanIndex.isExpired(data.generatedAt, nowMs)) return null
        return data.items
    }

    /** 落盘本轮扫描结果（原子替换；失败静默 —— 缓存缺失只影响增量速度）。 */
    fun save(items: List<MpkgScanItem>, nowMs: Long = System.currentTimeMillis()) {
        runCatching {
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(
                MpkgScanIndex.serialize(
                    MpkgScanIndex.IndexData(generatedAt = nowMs, items = items),
                ),
            )
            if (!tmp.renameTo(file)) {
                file.delete()
                if (!tmp.renameTo(file)) tmp.delete()
            }
        }
    }

    /** 一键清理（设置页二次确认后调用；删除即无痕）。 */
    fun clear() {
        runCatching { file.delete() }
        runCatching { File(file.parentFile, file.name + ".tmp").delete() }
    }
}
