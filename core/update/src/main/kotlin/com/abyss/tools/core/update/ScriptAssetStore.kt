package com.abyss.tools.core.update

import java.io.File
import java.io.IOException

/**
 * 签名脚本资产落盘（N-SCR-001 FR-003 / FR-006）。
 *
 * 纪律（SEC-011：可执行内容 = DCL 同等等级）：
 *  - 只落**应用内部存储** `filesDir/scripts/<id>/`（外部存储一律拒绝，
 *    canonical 路径断言防穿越 —— FR-003 原文）；
 *  - 下载字节先过 SHA-256 与索引比对（不符即删除，零落盘，FR-003）；
 *  - 资产包 = abyss-patch-v1 数据补丁（备份 → 应用 → 失败回滚由
 *    [ZipPatchApplier] 承担，FR-006）；成功后清理备份区（无消费方）；
 *  - 卸载 = 整目录删除 + 验证不存在（AC-006）。
 *
 * 纯 JVM（java.io + PatchEngine），TemporaryFolder 可单测。
 */
class ScriptAssetStore(
    /** 脚本资产根目录（宿主：File(filesDir, "script-assets")—— 与本地脚本库分开）。 */
    private val root: File,
    private val patchApplier: PatchApplier = ZipPatchApplier(),
) {

    /** 条目资产目录（canonical 断言在 [installAsset] / [uninstall] 内做）。 */
    fun assetDir(id: String): File = File(root, requireSafeId(id))

    fun isInstalled(id: String): Boolean = assetDir(id).isDirectory

    /**
     * 安装 / 升级一条脚本资产（FR-006：备份 → 应用 → 失败回滚）。
     * [zipBytes] 为已通过摘要校验的补丁包字节。
     */
    fun installAsset(item: ScriptIndexItem, zipBytes: ByteArray): Result<File> = runCatching {
        // ① 摘要比对（不符即抛 —— 调用方保证零落盘：tmp 只在通过后写）
        val actual = Digests.sha256(zipBytes)
        if (!actual.equals(item.sha256.trim(), ignoreCase = true)) {
            throw IOException(
                "脚本资产摘要不符（索引 ${item.sha256.take(12)}… / 实际 ${actual.take(12)}…）—— 已拒绝，零落盘",
            )
        }
        // ② 内部存储断言：canonical 路径必须在 root 内（防穿越，FR-003）
        val target = assetDir(item.id)
        if (!root.isDirectory && !root.mkdirs()) {
            throw IOException("无法创建脚本资产根目录：${root.absolutePath}")
        }
        val canonical = target.canonicalFile
        val canonicalRoot = root.canonicalFile
        if (canonical != canonicalRoot && !canonical.path.startsWith(canonicalRoot.path + File.separator)) {
            throw IOException("资产路径越界（${canonical.path} 不在 ${canonicalRoot.path} 内）")
        }
        // ③ 补丁应用（tmp → apply → 成功清备份；失败引擎内部已回滚）
        val tmp = File(root, ".download-${System.currentTimeMillis()}.zip")
        try {
            tmp.writeBytes(zipBytes)
            val report = patchApplier.apply(tmp, target)
            // 成功路径：备份区无消费方（脚本资产小体积），就地清理
            if (report.backupDir.exists()) {
                runCatching { report.backupDir.deleteRecursively() }
            }
        } finally {
            if (tmp.exists()) tmp.delete()
        }
        target
    }

    /** 卸载并清目录（AC-006：卸载后目录必须不存在）。 */
    fun uninstall(id: String): Result<Unit> = runCatching {
        val target = assetDir(id)
        val canonical = target.canonicalFile
        val canonicalRoot = root.canonicalFile
        if (canonical != canonicalRoot && !canonical.path.startsWith(canonicalRoot.path + File.separator)) {
            throw IOException("卸载路径越界（${canonical.path}）")
        }
        if (target.exists() && !target.deleteRecursively()) {
            throw IOException("卸载失败（目录未清空）：${target.absolutePath}")
        }
        if (target.exists()) {
            throw IOException("卸载失败（目录仍存在）：${target.absolutePath}")
        }
    }

    /** 读取已安装资产的脚本体（单文件入口：目录内首个 .sh / .py）。 */
    fun loadBody(id: String): Result<String> = runCatching {
        val dir = assetDir(id)
        if (!dir.isDirectory) throw IOException("资产未安装：$id")
        val candidates = dir.listFiles { file -> file.isFile }
            ?: throw IOException("资产目录不可读：${dir.absolutePath}")
        val script = candidates
            .filter { it.extension == "sh" || it.extension == "py" }
            .minByOrNull { it.name }
            ?: throw IOException("资产内无脚本文件（.sh / .py）：$id")
        script.readText(Charsets.UTF_8)
    }

    private fun requireSafeId(id: String): String {
        require(id.matches(ID_PATTERN)) {
            "非法脚本资产 id：$id（仅小写字母/数字/中划线，1..64 位）"
        }
        return id
    }

    private companion object {
        val ID_PATTERN = Regex("^[a-z0-9][a-z0-9-]{0,63}$")
    }
}
