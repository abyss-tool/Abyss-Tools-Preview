package com.abyss.tools.core.common.background

/**
 * N-BG-007 §5.2 / D-1 · 内容魔数决策表（纯 JVM，零 Android 依赖）；
 * N-BG-008 §5.2 增补 PKGM 一级签名与容器提示（双形态一等公民）。
 *
 * SAF Provider 声明的 MIME 不可信（R-01/R-02：OEM 把 GIF 报成泛型 image
 * 类型、MP4 报 `octet-stream`，旧实现按 MIME 字符串精确匹配整族误杀）；本对象
 * 以**内容魔数为唯一权威**，扩展名只做二次候选、声明 MIME 只做交叉线索：
 *
 * 仲裁顺序（N-BG-008 §5.2 六步，fail-closed）：
 *  1. `head` 为空 → `REJECTED("认不出这个文件")`；
 *  2. `head` 命中媒体魔数 → `MEDIA(mime, kind, ext)`（9 类决策表零改动）；
 *  3. 命中 [isPkgmHeader] / [isPkgvHeader] → `MPKG_PKGM` / `MPKG_PKGV`
 *     候选（**先于 ZIP 家族** —— 二者
 *     头字节不重叠，R-18；`needsStructuralProbe = true`，一级命中 ≠ 放行，
 *     全维度校验由 `PkgmContract.decode` 承担，D-2 两阶段）；
 *  4. ZIP 家族：`PK\x03\x04` + `zipHasScene == true` → `MPKG`
 *     （`container = ZIP_SCENE`）；否则 `REJECTED("这是压缩包，不是壁纸包")`
 *     （普通 zip / APK / docx 一律不进解包链，R-03）；
 *  5. 魔数不命中 → `displayName` 媒体扩展名二次候选（`extCandidate` 标记，
 *     须由后续解码探测确认）；名字以 `.mpkg` 结尾（大小写不敏感）→
 *     `REJECTED("文件类型不匹配")`（D-6 容器提示：比「认不出」更可行动，
 *     但**绝不因此放行**，fail-closed 不放宽）；
 *  6. `declaredMime` 永不单独放行（R-02）；其余 `REJECTED` + 人话分类。
 *
 * `zipHasSceneJson` 只看条目名（不解压不读内容）：包内**唯一**、路径安全
 * 的 `scene.json`（basename 精确相等，允许 `scenes/scene.json` 子目录，
 * R-04）；全量校验仍由 [MpkgContract.inspect] 承担（纵深防御）。
 *
 * R-27 防误判：裸 ASCII `MPKG`（Mojo 预编译包）无 u32 长度前缀，第 3 步
 * 即不命中；`PKGM` 必须位于偏移 4 且带 `magicLen ∈ [8,64]` 前缀。
 */
object BackgroundFileSignature {

    /**
     * 判定结果四类（D-2：ZIP 形态 = ZIP 结构 + 唯一安全 scene.json；
     * N-BG-008 D-1：`MPKG_PKGM` = PKGM 明文偏移容器候选，须 Stage-2
     * 结构校验通过才产出浏览路由）。`MPKG` 既有语义与断言零改动。
     */
    enum class SourceKind { MEDIA, MPKG, MPKG_PKGM, MPKG_PKGV, REJECTED }

    /**
     * 判定结果：MEDIA 携带归一 (mime, kind, ext)；`extCandidate = true`
     * 表示结论来自扩展名二次候选（魔数未命中），消费方必须以解码探测确认。
     *
     * N-BG-008 新增三字段（内部判定模型，带默认值保证二进制兼容，不序列化、
     * 不进 DC-014 清单）：
     *  - [container]：容器形态归一（MPKG → ZIP_SCENE / MPKG_PKGM → PKGM / 其余 NONE）；
     *  - [needsStructuralProbe]：PKGM 一级命中恒 true —— 32 字节只够路由，
     *    结构合法性由 Stage-2 ≤2MiB 头部 + `PkgmContract.decode` 复核（R-21）；
     *  - [containerVersion]：仅展示与脱敏诊断，**不做行为分支 / 白名单 /
     *    放行条件**（FR-021，含 `0014` / `0019` 等外部版本，§1.3 口径）。
     */
    data class SignatureResult(
        val kind: SourceKind,
        val mime: String?,
        val assetKind: String?,
        val ext: String?,
        val reason: String?,
        val extCandidate: Boolean = false,
        val container: MpkgContainerKind = MpkgContainerKind.NONE,
        val needsStructuralProbe: Boolean = false,
        val containerVersion: String? = null,
    )

    /** 拒绝理由（人话分类，UI 直出；UI-001 ≤18 字，无英文码）。 */
    const val REASON_PLAIN_ZIP = "这是压缩包，不是壁纸包"
    const val REASON_UNKNOWN = "认不出这个文件"
    const val REASON_MISMATCH = "文件类型不匹配"

    // ── 魔数决策表（数值即规格，§5.2 表）──────────────────────────

    /** HEIF 主要 brand 白名单（ftyp 之后 4 字节）。 */
    private val HEIF_BRANDS = setOf("heic", "heix", "hevc", "mif1", "msf1")

    /** MP4 主要 brand 白名单（isom 家族；MOV `qt  ` 不在视频白名单内）。 */
    private val MP4_BRANDS = setOf(
        "isom", "iso2", "mp41", "mp42", "avc1", "avc3", "3gp4", "3gp5", "dash", "msnv",
    )

    /** displayName 扩展名 → 二次候选 (mime, kind, ext)。 */
    private val EXT_CANDIDATES = mapOf(
        "jpg" to Triple("image/jpeg", "IMAGE", "jpg"),
        "jpeg" to Triple("image/jpeg", "IMAGE", "jpg"),
        "png" to Triple("image/png", "IMAGE", "png"),
        "webp" to Triple("image/webp", "IMAGE", "webp"),
        "heif" to Triple("image/heif", "IMAGE", "heif"),
        "heic" to Triple("image/heif", "IMAGE", "heif"),
        "gif" to Triple("image/gif", "ANIMATED_IMAGE", "gif"),
        "mp4" to Triple("video/mp4", "VIDEO", "mp4"),
        "m4v" to Triple("video/mp4", "VIDEO", "mp4"),
        "webm" to Triple("video/webm", "VIDEO", "webm"),
    )

    /** 判定主入口（纯函数；`zipHasScene` 由 Android 侧只枚举条目名得出）。 */
    fun sniff(
        head: ByteArray,
        displayName: String?,
        declaredMime: String?,
        zipHasScene: Boolean,
    ): SignatureResult {
        // ① 空文件：决策表无空行，直接拒绝（不落入扩展名猜测）。
        if (head.isEmpty()) {
            return rejected(REASON_UNKNOWN)
        }
        // ② 内容魔数为唯一权威（D-1）。命中媒体魔数的容器提示 / 名称一律让位
        //    （AC-005：内容 PNG + 名字 scene.mpkg → 仍按 PNG 媒体归一）。
        matchMedia(head)?.let { (mime, kind, ext) ->
            return SignatureResult(SourceKind.MEDIA, mime, kind, ext, reason = null)
        }
        // ③ N-BG-008 R-18/D-2：PKGM 一级签名（先于 ZIP 家族 —— PKGM 头部
        //    前 4 字节是 magicLen 小端 u32，与 PK\x03\x04 不重叠）。一级命中
        //    只产出「候选 + needsStructuralProbe」，绝不等价放行（R-21：
        //    32 字节不足以覆盖条目表，结构合法性交 Stage-2 复核）。
        pkgContainerFamily(head)?.let { family ->
            return SignatureResult(
                kind = if (family == MAGIC_PKGV) {
                    SourceKind.MPKG_PKGV
                } else {
                    SourceKind.MPKG_PKGM
                },
                mime = null,
                assetKind = null,
                ext = null,
                reason = null,
                extCandidate = false,
                container = if (family == MAGIC_PKGV) {
                    MpkgContainerKind.PKGV
                } else {
                    MpkgContainerKind.PKGM
                },
                needsStructuralProbe = true,
                containerVersion = pkgContainerVersion(head),
            )
        }
        // ④ ZIP 家族：结构 + 唯一安全 scene.json → MPKG（container = ZIP_SCENE）；
        //    否则按压缩包拒（R-03）。
        if (isZipLocalHeader(head) || isZipEndMarker(head)) {
            return if (zipHasScene && isZipLocalHeader(head)) {
                SignatureResult(
                    SourceKind.MPKG, null, null, null, reason = null,
                    container = MpkgContainerKind.ZIP_SCENE,
                )
            } else {
                rejected(REASON_PLAIN_ZIP)
            }
        }
        // ⑤ 魔数未命中：displayName 扩展名二次候选（须解码探测确认，FR-003）；
        //    名字像 `.mpkg`（容器提示，D-6）→ 文件类型不匹配 —— 比「认不出」
        //    更可行动，但绝不因此放行（FR-005：不进 EXT_CANDIDATES）。
        extCandidateOf(displayName)?.let { (mime, kind, ext) ->
            return SignatureResult(SourceKind.MEDIA, mime, kind, ext, reason = null, extCandidate = true)
        }
        if (isMpkgName(displayName)) {
            return rejected(REASON_MISMATCH)
        }
        // ⑥ declaredMime 永不单独放行；未知 fail-closed（人话分类）。
        return rejected(REASON_UNKNOWN)
    }

    /**
     * D-2：zip 内是否恰有**一个**路径安全的 `scene.json`（只看条目名）。
     * 双 scene / 穿越 scene / 无 scene 一律 false（fail-closed）。
     */
    fun zipHasSceneJson(entryNames: List<String>): Boolean =
        entryNames.count { MpkgContract.isSceneEntryName(it) } == 1

    // ── N-BG-008 §5.2 · PKGM 一级签名（数值即规格）──────────────────

    /**
     * PKGM 一级签名（32 字节即可判定；Stage-1 只路由、不放行）：
     *
     *  1. `head.size >= 4` 且小端 `u32(head, 0) ∈ [8, 64]`（与 PkgmContract
     *     同源的 magicLen 域；真实样本 = 8）；
     *  2. `head.size >= 4 + magicLen + 4`（能读到 `entryCount` 字段；
     *     数值合法性交 Stage-2）；
     *  3. 偏移 4 是 ASCII `PKGM`（50 4B 47 4D）；
     *  4. 版本区 `head[8 .. 4+magicLen)` 全为 ASCII 数字（**长度合法性由
     *     Stage-2 复核** —— PkgmContract 要求恰 4 位，本层放宽至数字即可，
     *     R-21 两阶段口径）。
     *
     * R-27 防误判：裸 `MPKG` 四字节（Mojo 预编译包，`4D 50 4B 47`）无长度
     * 前缀，第 1 步即不命中；`PKGM` 必须位于偏移 4 且带前缀。
     */
    fun isPkgmHeader(head: ByteArray): Boolean = pkgContainerFamily(head) == MAGIC_PKGM

    /** PKGV 一级签名（桌面端 `scene.pkg`；Stage-1 只路由、不放行）。 */
    fun isPkgvHeader(head: ByteArray): Boolean = pkgContainerFamily(head) == MAGIC_PKGV

    private fun pkgContainerFamily(head: ByteArray): String? {
        if (head.size < 4) return null
        val magicLen = u32At(head, 0)
        if (magicLen < 8 || magicLen > 64) return null
        val len = magicLen.toInt() // 已收窄至 [8,64]，可安全转 Int
        if (head.size < 4 + len + 4) return null
        val family = when {
            asciiEq(head, 4, MAGIC_PKGM) -> MAGIC_PKGM
            asciiEq(head, 4, MAGIC_PKGV) -> MAGIC_PKGV
            else -> return null
        }
        for (i in 8 until 4 + len) {
            val b = head[i]
            if (b < '0'.code.toByte() || b > '9'.code.toByte()) return null
        }
        return family
    }

    /** PKGM / PKGV 魔数（与 `PkgmContract` 同值；常量独立声明避免跨对象耦合）。 */
    private const val MAGIC_PKGM = "PKGM"
    private const val MAGIC_PKGV = "PKGV"

    // ── 魔数匹配 ──────────────────────────────────────────────────

    /** 命中媒体魔数 → 归一 (mime, kind, ext)；未命中 → null。 */
    internal fun matchMedia(head: ByteArray): Triple<String, String, String>? {
        // JPEG：FF D8 FF
        if (head.size >= 3 && head[0] == 0xFF.toByte() &&
            head[1] == 0xD8.toByte() && head[2] == 0xFF.toByte()
        ) {
            return Triple("image/jpeg", "IMAGE", "jpg")
        }
        // PNG：89 50 4E 47 0D 0A 1A 0A
        if (head.size >= 8 && head[0] == 0x89.toByte() && asciiEq(head, 1, "PNG") &&
            head[4] == 0x0D.toByte() && head[5] == 0x0A.toByte() &&
            head[6] == 0x1A.toByte() && head[7] == 0x0A.toByte()
        ) {
            return Triple("image/png", "IMAGE", "png")
        }
        // GIF：GIF87a / GIF89a
        if (head.size >= 6 && (asciiEq(head, 0, "GIF87a") || asciiEq(head, 0, "GIF89a"))) {
            return Triple("image/gif", "ANIMATED_IMAGE", "gif")
        }
        // WEBP：RIFF????WEBP（VP8X 的 ANIM 位区分动图，§5.2 表）
        if (head.size >= 12 && asciiEq(head, 0, "RIFF") && asciiEq(head, 8, "WEBP")) {
            val animated = head.size >= 21 && asciiEq(head, 12, "VP8X") &&
                (head[20].toInt() and 0x02) != 0
            return if (animated) {
                Triple("image/webp", "ANIMATED_IMAGE", "webp")
            } else {
                Triple("image/webp", "IMAGE", "webp")
            }
        }
        // ISO-BMFF：????ftyp + brand（HEIF 族 / MP4 族）
        if (head.size >= 12 && asciiEq(head, 4, "ftyp")) {
            val brand = String(head, 8, 4, Charsets.US_ASCII).lowercase()
            return when (brand) {
                in HEIF_BRANDS -> Triple("image/heif", "IMAGE", "heif")
                in MP4_BRANDS -> Triple("video/mp4", "VIDEO", "mp4")
                else -> null
            }
        }
        // WEBM / Matroska：EBML 魔数 1A 45 DF A3
        if (head.size >= 4 && head[0] == 0x1A.toByte() && head[1] == 0x45.toByte() &&
            head[2] == 0xDF.toByte() && head[3] == 0xA3.toByte()
        ) {
            return Triple("video/webm", "VIDEO", "webm")
        }
        return null
    }

    /** ZIP 本地文件头（PK\x03\x04）。 */
    internal fun isZipLocalHeader(head: ByteArray): Boolean =
        head.size >= 4 && head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte() &&
            head[2] == 0x03.toByte() && head[3] == 0x04.toByte()

    /** ZIP 结尾 / 分卷标记（PK\x05\x06 / PK\x07\x08）：空包 / 分卷一律拒。 */
    internal fun isZipEndMarker(head: ByteArray): Boolean =
        head.size >= 4 && head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte() &&
            ((head[2] == 0x05.toByte() && head[3] == 0x06.toByte()) ||
                (head[2] == 0x07.toByte() && head[3] == 0x08.toByte()))

    /** displayName 扩展名二次候选（小写；非媒体扩展名 → null）。 */
    internal fun extCandidateOf(displayName: String?): Triple<String, String, String>? {
        val name = displayName ?: return null
        val ext = name.substringAfterLast('.', "").lowercase()
        return EXT_CANDIDATES[ext]
    }

    /**
     * D-6 容器提示：名字以 `.mpkg` 结尾（大小写不敏感）。仅作回执分类
     * 线索 —— 魔数不命中时给人话「文件类型不匹配」，**绝不放行**（FR-005：
     * `mpkg` 不得进 [EXT_CANDIDATES]，扩展名不是判定权威）。
     */
    internal fun isMpkgName(displayName: String?): Boolean {
        val name = displayName ?: return false
        return name.length > 5 && name.endsWith(".mpkg", ignoreCase = true)
    }

    /**
     * PKGM 版本区前 ≤4 字节（如 "0019"；仅展示与脱敏诊断用，FR-021：
     * 版本号不做行为分支、白名单或放行条件 —— 外部生态另见 `0014`，同构
     * 仅版本字段不同，一律按 Stage-2 全维度校验说话）。
     */
    internal fun pkgmContainerVersion(head: ByteArray): String? =
        if (isPkgmHeader(head)) pkgContainerVersion(head) else null

    internal fun pkgContainerVersion(head: ByteArray): String? {
        if (pkgContainerFamily(head) == null) return null
        val magicLen = u32At(head, 0).toInt() // family 判定已收窄至 [8,64]
        val len = minOf(4, magicLen - 4)
        if (len <= 0) return null
        return String(head, 8, len, Charsets.US_ASCII)
    }

    /** 小端 u32 读取（越界由调用方的前置长度判定排除）。 */
    private fun u32At(head: ByteArray, offset: Int): Long =
        (head[offset].toLong() and 0xFF) or
            ((head[offset + 1].toLong() and 0xFF) shl 8) or
            ((head[offset + 2].toLong() and 0xFF) shl 16) or
            ((head[offset + 3].toLong() and 0xFF) shl 24)

    private fun rejected(reason: String) =
        SignatureResult(SourceKind.REJECTED, null, null, null, reason)

    /** ASCII 前缀比较（expect 起始、长度即 expect）。 */
    private fun asciiEq(head: ByteArray, from: Int, expect: String): Boolean {
        if (from + expect.length > head.size) return false
        for (i in expect.indices) {
            if (head[from + i] != expect[i].code.toByte()) return false
        }
        return true
    }
}
