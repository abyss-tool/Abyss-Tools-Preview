package com.abyss.tools.feature.background

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.abyss.tools.core.common.background.BackgroundContract
import com.abyss.tools.core.common.background.BackgroundSpec
import com.abyss.tools.core.common.background.ContractException
import java.io.File

/**
 * N-BG-001 FR-003 / DC-014 FR-007 · 动态背景资产库（清单单一事实源）。
 *
 * - 清单 = `filesDir/backgrounds/background_manifest.json`（DC-014）；
 * - 原子写复用 ZipPatchApplier 语义（UPD-008）：写临时 → 校验 → 备份旧
 *   清单 → 替换 → 失败回滚，任何一步失败不产生半份清单；
 * - 坏清单 fail-closed：parse 失败回落默认（动态背景关闭，静态链路
 *   不受影响），旧清单保留待人工修复，绝不静默当作「成功」；
 * - Compose state 扇出：AbyssRoot / 设置页读同一实例即时重组。
 */
class BackgroundRepository(context: Context) {

    private val dir: File = File(context.filesDir, "backgrounds").apply {
        if (!exists()) mkdirs()
    }
    private val manifestFile = File(dir, MANIFEST_NAME)
    private val tmpFile = File(dir, "$MANIFEST_NAME.tmp")
    private val backupFile = File(dir, "$MANIFEST_NAME.bak")

    /** 当前契约快照（Compose state：写入即扇出）。 */
    var spec: BackgroundSpec by mutableStateOf(load())
        private set

    /** 当前生效资产（activeId → assets 查找；未启用返回 null）。 */
    val activeAsset: com.abyss.tools.core.common.background.BackgroundAsset?
        get() = if (!spec.enabled) null else spec.assets.firstOrNull { it.id == spec.activeId }

    /**
     * 原子更新：transform 产出新契约 → 全量校验 → 原子落盘 → 内存刷新。
     * 校验失败返回 [ContractException]（调用方给人话回执），清单不动。
     */
    fun update(transform: (BackgroundSpec) -> BackgroundSpec): Result<BackgroundSpec> {
        val next = transform(spec)
        return writeAtomic(next)
    }

    /** 开启动态背景（记录写入时刻闸门快照，LIVE 需闸门全 true）。 */
    fun enable(activeId: String, gate: Boolean): Result<BackgroundSpec> =
        update { current ->
            val gateDto = if (gate) {
                current.playbackGate
            } else {
                current.playbackGate.copy(powerOk = false)
            }
            val mode = if (gate) "LIVE" else "POSTER"
            current.copy(
                enabled = true,
                activeId = activeId,
                playback = current.playback.copy(mode = mode),
                playbackGate = gateDto,
            )
        }

    /** 关闭动态背景（回滚零成本：静态链路 / 纯色原样恢复）。 */
    fun disable(): Result<BackgroundSpec> = update { it.copy(enabled = false) }

    fun removeAsset(id: String): Result<BackgroundSpec> = update { current ->
        val assets = current.assets.filterNot { it.id == id }
        val playlistIds = current.playlist.ids.filterNot { it == id }
        val byTime = current.playlist.byTimeOfDay.filterNot { it.id == id }
        current.copy(
            assets = assets,
            activeId = if (current.activeId == id) assets.firstOrNull()?.id else current.activeId,
            playlist = current.playlist.copy(ids = playlistIds, byTimeOfDay = byTime),
        )
    }

    // ── 加载与原子写 ────────────────────────────────────────────────

    private fun load(): BackgroundSpec {
        // fail-closed：坏清单回落默认（动态背景关闭），旧文件保留待修复。
        val parsed = runCatching {
            manifestFile.takeIf { it.isFile }?.readText()
                ?.let(BackgroundContract::parse)
                ?.getOrThrow()
        }.getOrNull()
        return parsed ?: BackgroundSpec()
    }

    private fun writeAtomic(next: BackgroundSpec): Result<BackgroundSpec> {
        BackgroundContract.validate(next)
            .onFailure { return Result.failure(it) }
        return runCatching {
            // ① 写临时文件（半份产物只可能出现在 .tmp，正式清单永不残缺）。
            tmpFile.writeText(BackgroundContract.encode(next))
            // ② 校验刚写入的字节（防写入过程截断 / 编码漂移）。
            BackgroundContract.parse(tmpFile.readText()).getOrThrow()
            // ③ 备份旧清单 → 替换 → 删除备份；任何失败回滚到旧清单。
            if (manifestFile.exists()) {
                if (backupFile.exists()) backupFile.delete()
                if (!manifestFile.renameTo(backupFile)) {
                    throw IllegalStateException("备份旧清单失败")
                }
            }
            if (!tmpFile.renameTo(manifestFile)) {
                // 回滚：旧清单从备份还原。
                if (backupFile.exists() && !manifestFile.exists()) {
                    backupFile.renameTo(manifestFile)
                }
                throw IllegalStateException("清单替换失败")
            }
            backupFile.delete()
            spec = next
            next
        }
    }

    /** 资产绝对路径（file 字段 = `backgrounds/<sha256>.<ext>` 相对路径）。 */
    fun assetFile(relPath: String): File = File(dir, relPath.removePrefix("backgrounds/"))

    /** 资产目录（SAF 复制 / `.mpkg` 解包落点；导入网关共享）。 */
    fun dirForAssets(): File = dir

    companion object {
        const val MANIFEST_NAME = "background_manifest.json"
    }
}
