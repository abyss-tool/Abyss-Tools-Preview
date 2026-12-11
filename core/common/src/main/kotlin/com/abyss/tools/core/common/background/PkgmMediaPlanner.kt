package com.abyss.tools.core.common.background

/**
 * N-BG-011 · PKG media candidate planner (pure JVM).
 *
 * Container parsing stays in [PkgmContract]; this object only ranks already
 * validated entries. Video candidates always precede image candidates because
 * an imported video preserves the wallpaper's animation. Within each family
 * the ranking favours area, encoded format quality and art-like paths, while
 * masks / effects / previews / UI overlays are heavily penalised.
 *
 * The heuristic is adapted from the MIT-licensed `mpkg-convert` ImageRanker
 * (https://github.com/piaomiaozhishang/mpkg-convert).
 */
object PkgmMediaPlanner {

    sealed interface Candidate {
        val entry: PkgmContract.PkgmEntry
        val path: String get() = entry.path
    }

    data class DirectVideo(override val entry: PkgmContract.PkgmEntry) : Candidate
    data class TexVideo(
        override val entry: PkgmContract.PkgmEntry,
        val header: WallpaperTexDecoder.TexHeader,
    ) : Candidate
    data class TexImage(
        override val entry: PkgmContract.PkgmEntry,
        val header: WallpaperTexDecoder.TexHeader,
    ) : Candidate
    data class PlainImage(override val entry: PkgmContract.PkgmEntry) : Candidate

    private val DIRECT_VIDEO_EXTENSIONS = setOf("mp4", "m4v", "webm")
    private val PLAIN_IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif")

    private val PATH_PENALTY = Regex(
        """(^|[\\/])(masks?|effects?)([\\/]|$)|[\\/]workshop[\\/]|_mask|mask_|normal|depth|""" +
            """ripple|foliagesway|cloudmotion|shake|pulse|xray|opacity|lens|cursor|flow|grad|""" +
            """noise|particle|vignette|blur|sync|_anim|frame|seq|preview|thumb""",
        RegexOption.IGNORE_CASE,
    )

    private val UI_PENALTY = Regex(
        """提示框|赞助|水印|按钮|图标|边框|弹窗|文字|角标|鼠标|指针|网盘|箭头|""" +
            """prompt|text_|button|icon|logo|dialog|input|chat|badge|bubble|tooltip|border|""" +
            """sponsor|watermark|topbar|titlebar|headbar|notify|hud|overlay|panel|label|""" +
            """cursor|pointer|drive|arrow|hand""",
        RegexOption.IGNORE_CASE,
    )

    /**
     * Build a deterministic fallback order. Callers try each candidate until a
     * media probe succeeds; a broken preview therefore never blocks a later
     * valid asset.
     */
    fun plan(
        entries: List<PkgmContract.PkgmEntry>,
        texHeaders: Map<String, WallpaperTexDecoder.TexHeader>,
    ): List<Candidate> {
        val videos = ArrayList<Pair<Candidate, Double>>()
        val texImages = ArrayList<Pair<Candidate, Double>>()
        val plainImages = ArrayList<Pair<Candidate, Double>>()

        for (entry in entries) {
            val ext = extensionOf(entry.path)
            when {
                ext in DIRECT_VIDEO_EXTENSIONS && entry.dataSize > 0 -> {
                    videos += DirectVideo(entry) to
                        (entry.dataSize.toDouble() * pathPenalty(entry.path))
                }
                ext == "tex" -> {
                    val header = texHeaders[entry.path] ?: continue
                    if (header.isVideo) {
                        val size = if (header.decompressedSize > 0) {
                            header.decompressedSize
                        } else {
                            entry.dataSize
                        }
                        videos += TexVideo(entry, header) to
                            (size.toDouble() * pathPenalty(entry.path))
                    } else {
                        val area = header.width.toDouble() * header.height.toDouble()
                        val factor = texFormatFactor(header)
                        val aspect = aspectPenalty(header.width, header.height)
                        texImages += TexImage(entry, header) to
                            (area * factor * aspect * pathPenalty(entry.path))
                    }
                }
                ext in PLAIN_IMAGE_EXTENSIONS && entry.dataSize > 0 -> {
                    // Plain images have no decoded dimensions until probe time;
                    // byte size is a coarse proxy and is only used as fallback
                    // after real TEX candidates.
                    plainImages += PlainImage(entry) to
                        (entry.dataSize.toDouble() * pathPenalty(entry.path))
                }
            }
        }

        return videos.sortedByDescending { it.second }.map { it.first } +
            texImages.sortedByDescending { it.second }.map { it.first } +
            plainImages.sortedByDescending { it.second }.map { it.first }
    }

    fun extensionOf(path: String): String =
        path.substringAfterLast('.', "").lowercase()

    private fun texFormatFactor(header: WallpaperTexDecoder.TexHeader): Double {
        if (header.imageFormat >= 0) {
            return when (header.imageFormat) {
                2, 13 -> 1.0 // JPEG / PNG
                25 -> 0.6 // GIF
                else -> 0.5
            }
        }
        return when (header.texFormat) {
            0 -> 1.0 // RGBA8888
            WallpaperTexDecoder.TEX_FORMAT_ETC2_EAC -> 0.8
            4, 6, 7 -> 0.5 // DXT5 / DXT3 / DXT1
            8, 9 -> 0.01 // RG88 / R8 are usually helper masks
            else -> 0.2
        }
    }

    private fun aspectPenalty(width: Int, height: Int): Double {
        if (width <= 0 || height <= 0) return 0.01
        val ratio = width.toDouble() / height.toDouble()
        return when {
            ratio in 0.45..3.0 -> 1.0
            ratio in 0.25..4.0 -> 0.25
            else -> 0.02
        }
    }

    private fun pathPenalty(path: String): Double {
        var p = if (PATH_PENALTY.containsMatchIn(path)) 0.02 else 1.0
        if (UI_PENALTY.containsMatchIn(path)) p *= 0.02
        return p
    }
}
