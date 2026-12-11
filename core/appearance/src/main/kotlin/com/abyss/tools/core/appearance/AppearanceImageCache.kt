package com.abyss.tools.core.appearance

import android.content.Context
import android.net.Uri
import java.io.File

/**
 * 背景图片私有缓存（ARC-013 §5.4 ⑤ / §5.9）：选择图片时把原始字节复制到
 * 应用私有目录 files/appearance/bg.<ext>（覆盖式单文件，LRU 上限 1 张），
 * 运行期渲染只读私有缓存 —— 原始 URI 授权被撤销也不影响已选背景；
 * 清除设置时整目录删除。
 *
 * 隐私与安全（§5.9）：
 *  - 不申请任何存储权限（SAF / Photo Picker 自带一次性授权）；
 *  - 图片只落应用私有目录，不上传、不写日志、不进备份包（BackupEngine
 *    的 zip 根白名单不含 appearance/，天然排除）；
 *  - MIME 白名单 {png, jpeg, webp}，拒绝 SVG / 网络 URI / 非 content://。
 */
object AppearanceImageCache {

    private const val DIR_NAME = "appearance"
    private const val FILE_BASE = "bg"

    /** 单图字节上限（32MB）：拒绝超大原图（OOM 防线之一，§5.8）。 */
    const val MAX_BYTES = 32L * 1024 * 1024

    val ALLOWED_MIME = setOf("image/png", "image/jpeg", "image/webp")

    /** N-WP-003：字节直存扩展名白名单（MIME 白名单的字节面等价物，含 GIF 首帧）。 */
    val ALLOWED_EXTENSIONS = setOf("png", "jpg", "webp", "gif")

    fun dir(context: Context): File = File(context.filesDir, DIR_NAME)

    /** 当前缓存文件（目录内唯一 bg.* 文件；无则 null）。 */
    fun cachedFile(context: Context): File? =
        dir(context).listFiles()?.firstOrNull { it.isFile && it.name.startsWith(FILE_BASE) }

    /**
     * 复制所选图片到私有缓存（原子替换：tmp + rename）。
     * fail-closed：非 content:// / 非白名单 MIME / 空流 / 超限 →
     * Result.failure（人话 message），调用方给用户提示并保持原设置（ADR-007）。
     */
    fun copyFromUri(context: Context, uri: Uri): Result<File> = runCatching {
        require(uri.scheme == "content") { "仅支持本地相册图片（content://），不支持：${uri.scheme}" }
        val mime = context.contentResolver.getType(uri)
        require(mime in ALLOWED_MIME) { "不支持的图片格式：$mime（仅 PNG / JPEG / WebP）" }
        val cacheDir = dir(context).apply { mkdirs() }
        val ext = when (mime) {
            "image/png" -> "png"
            "image/webp" -> "webp"
            else -> "jpg"
        }
        val tmp = File(cacheDir, "$FILE_BASE.tmp")
        val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
            tmp.outputStream().use { output -> input.copyTo(output) }
        } ?: error("无法读取所选图片（来源已拒绝授权或已删除）")
        if (bytes <= 0L) {
            tmp.delete()
            error("所选图片为空文件")
        }
        if (bytes > MAX_BYTES) {
            tmp.delete()
            error("图片过大（${bytes / 1024 / 1024} MB，上限 ${MAX_BYTES / 1024 / 1024} MB）")
        }
        promoteTmp(cacheDir, ext)
    }

    /** 清空缓存（清除设置 / 恢复默认时调用）。 */
    fun clear(context: Context) {
        dir(context).listFiles()?.forEach { it.delete() }
    }

    /**
     * N-WP-003 变更记录 0.2 · tmp 落位（原子替换时序修复）。
     *
     * 缺陷形态（v0.11.66 必现「缓存写入失败，请重试」）：旧时序为
     * 「写 tmp → [clear] 清空**整个目录** → rename」—— [clear] 连刚写好的
     * `bg.tmp` 一并删除，rename 源文件已不存在，`renameTo` 恒 false。
     * 设置页自定义背景（ARC-013）与壁纸包图片直存（N-WP-003）同坏同时序。
     *
     * 正确时序：只删除**其余**旧背景文件（bg.* 且非 tmp 本身）→ rename
     * 落位。换扩展名时旧 bg.<旧ext> 被清、新 bg.<新ext> 原子落位；
     * 写 tmp 阶段失败时旧背景原样保留（fail-closed 不丢用户设置）。
     */
    internal fun promoteTmp(cacheDir: File, ext: String): File {
        val tmp = File(cacheDir, "$FILE_BASE.tmp")
        cacheDir.listFiles()?.forEach { stale ->
            if (stale.isFile && stale.name != tmp.name) stale.delete()
        }
        val dst = File(cacheDir, "$FILE_BASE.$ext")
        if (!tmp.renameTo(dst)) {
            tmp.delete()
            error("缓存写入失败，请重试")
        }
        return dst
    }

    /**
     * N-WP-003 §3.2 · 字节直存（壁纸包内图片提取专用）。
     *
     * 字节来自本仓 PKGM 解码器（非外部 URI），MIME 白名单等价收口为
     * 扩展名白名单；其余纪律与 [copyFromUri] 完全一致：空字节 / 超限
     * fail-closed、tmp + rename 原子替换（[promoteTmp]）、覆盖式单文件。
     */
    fun saveBytes(context: Context, bytes: ByteArray, extension: String): Result<File> = runCatching {
        val ext = extension.lowercase()
        require(ext in ALLOWED_EXTENSIONS) { "不支持的图片格式：$extension" }
        require(bytes.isNotEmpty()) { "图片数据为空" }
        require(bytes.size <= MAX_BYTES) {
            "图片过大（${bytes.size / 1024 / 1024} MB，上限 ${MAX_BYTES / 1024 / 1024} MB）"
        }
        val cacheDir = dir(context).apply { mkdirs() }
        val tmp = File(cacheDir, "$FILE_BASE.tmp")
        tmp.writeBytes(bytes)
        promoteTmp(cacheDir, ext)
    }
}
