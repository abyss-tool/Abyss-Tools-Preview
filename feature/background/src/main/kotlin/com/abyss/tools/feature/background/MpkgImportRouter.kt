package com.abyss.tools.feature.background

import android.content.Context
import android.net.Uri
import com.abyss.tools.core.common.background.BackgroundErrorCode
import com.abyss.tools.core.common.background.BackgroundFileSignature
import com.abyss.tools.core.common.background.PkgmContract
import com.abyss.tools.core.common.background.toHumanMessage

/**
 * N-BG-008 §5.3 · 统一导入路由器（双形态一等公民 + 两阶段校验 + 单路由分派，
 * D-2 / D-3 / D-4）。两个 SAF 入口（导入 / 浏览）共用本入口，消掉两套
 * 识别逻辑（R-20）；能力边界不扩张（D-5）：PKGM 只读浏览、零落盘、零清单
 * 写入、不执行任何条目内容。
 *
 * Stage 0 · 局部探测（URI 只打开一次，R-24）：`SourceResolver.probe` 一次
 * `AssetFileDescriptor` 产出 head32 / fileSize / DISPLAY_NAME / 声明 MIME；
 * `afd` 贯穿三个分支（媒体 / ZIP 复用同描述符整包搬运，PKGM 继续局部探读）。
 *
 * Stage 1 · 签名路由（魔数唯一权威，D-1/D-6）：`BackgroundFileSignature.sniff`
 * 决策表零改动复用 —— MEDIA → 整包搬运（`resolveFrom`）；ZIP 本地头先按
 * 「待复核的 MPKG」放行到搬运、复制完成后 `zipHasScene(file)` 复核一次
 * （Stage-0 只有 32 字节无法枚举条目，§5.3 注；复核沿用 N-BG-007 FR-004
 * 口径，不改变最终判定结论）；`MPKG_PKGM` / `MPKG_PKGV` 候选进 Stage 2（**不调用任何
 * `resolve*()`、不整包复制、不受 32MiB 前置门约束**，FR-008 / R-22）；
 * REJECTED → 人话。
 *
 * Stage 2 · PKG（PKGM / PKGV）结构校验（同一 `afd` 局部读 ≤2MiB，fail-closed，FR-009）：
 * `PkgmContract.decode` 全维度校验通过才产出 [ImportRoute.PkgmPackage]；
 * 失败按既有错误码人话（`E_BG_MPKG_INVALID` / `E_BG_MPKG_BOMB` /
 * `E_BG_PATH_TRAVERSAL`），**绝不降级成「认得出但打不开」**。Provider 不支持
 * 同一描述符二次 `createInputStream`（B 级风险，R-24）时降级为
 * `PkgmPackageDecoder.open` 独立局部打开一次（FR-010：最多两次局部打开，
 * 仍不复制整包）。
 *
 * 失败语义（fail-closed，§5.8）：失败后 `.incoming/` 无半份产物、清单
 * `revision` 不变、`afd` 全路径关闭（FR-016）。
 */
sealed interface ImportRoute {

    /** 是否改变动态背景状态（决定静态让位与成功文案口径，FR-013 / R-25）。 */
    val mutatesBackground: Boolean

    /** 媒体导入（整包已搬运至私有临时区，交 SafBackgroundAssetGateway 零改动收口）。 */
    data class Media(
        val snapshot: SourceResolver.SourceSnapshot,
        val signature: BackgroundFileSignature.SignatureResult,
    ) : ImportRoute {
        override val mutatesBackground = true
    }

    /** ZIP 场景包（N-BG-005 解包链零改动收口；`MpkgExtractor` 不感知 PKGM，R-26）。 */
    data class ZipScene(
        val snapshot: SourceResolver.SourceSnapshot,
        val signature: BackgroundFileSignature.SignatureResult,
    ) : ImportRoute {
        override val mutatesBackground = true
    }

    /** N-BG-011 可导入包：Stage-2 校验已通过；导入分支提取媒体，浏览分支只打开浏览器。 */
    data class PkgmPackage(val opened: PkgmPackageDecoder.OpenedPackage) : ImportRoute {
        override val mutatesBackground = true
    }

    /** 拒收（人话直出，无 `E_BG_*` 英文码，FR-014）。 */
    data class Rejected(val human: String) : ImportRoute {
        override val mutatesBackground = false
    }
}

/**
 * N-BG-008 §5.3 单路由器（D-4）：`importMedia` 与 `browsePkg` 两个 SAF 入口
 * 的唯一判定出口。Android 侧协调归本对象（D-8）；纯 JVM 判定内核在
 * `:core:common`（`BackgroundFileSignature` / `PkgmContract`，零改动复用）。
 */
object MpkgImportRouter {

    /** 路由总入口（IO 阻塞 —— 调用方走 Dispatchers.IO）。 */
    fun resolve(context: Context, uri: Uri, repo: BackgroundRepository): Result<ImportRoute> =
        runCatching {
            // ── Stage 0 · 局部探测（一次 AssetFileDescriptor，R-24）─────────
            val probe = SourceResolver.probe(context, uri).getOrElse { original ->
                // 探测失败（描述符打不开 / 长度未知 / 头读断流）统一 E_BG_URI_REVOKED
                // 人话（fail-closed，不透出原始 IO 消息；真机口径见 AC-011）。
                throw IllegalStateException(
                    SafBackgroundAssetGateway.errorText(BackgroundErrorCode.E_BG_URI_REVOKED),
                )
            }
            // fd 所有权：本对象全分支负责关闭（use{}；降级路径显式先关再独立打开）。
            probe.afd.use {
                // ── Stage 1 · 签名路由（魔数唯一权威）─────────────────────────
                val signature = BackgroundFileSignature.sniff(
                    head = probe.head,
                    displayName = probe.displayName,
                    declaredMime = probe.declaredMime,
                    // §5.3 注：Stage-0 只有 32 字节、无法枚举 ZIP 条目 —— ZIP 本地
                    // 头先按「待复核」放行到整包搬运，复制后由 zipHasScene(file)
                    // 复核（N-BG-007 FR-004 口径，判定结论不变：scene → ZipScene，
                    // 无 scene → 压缩包人话拒收）；PKGM / 媒体 / 未知魔数不受此参影响。
                    zipHasScene = true,
                )
                when (signature.kind) {
                    BackgroundFileSignature.SourceKind.MEDIA ->
                        ImportRoute.Media(copyFrom(context, uri, probe, repo), signature)

                    BackgroundFileSignature.SourceKind.MPKG -> {
                        // ZIP 形态：同一描述符整包搬运一次 → 复核唯一安全 scene.json。
                        val snapshot = copyFrom(context, uri, probe, repo)
                        if (SourceResolver.zipHasScene(snapshot.file)) {
                            ImportRoute.ZipScene(snapshot, signature)
                        } else {
                            // 复核不通过：普通 zip / APK —— 不进解包链（R-26），
                            // 搬运产物即弃（FR-016：.incoming/ 无半份残留）。
                            runCatching { snapshot.file.delete() }
                            ImportRoute.Rejected(BackgroundFileSignature.REASON_PLAIN_ZIP)
                        }
                    }

                    BackgroundFileSignature.SourceKind.MPKG_PKGM,
                    BackgroundFileSignature.SourceKind.MPKG_PKGV ->
                        // 不调用任何 resolve*()、不整包复制、不受 32MiB 前置门
                        // 约束（FR-008 / R-22：256MiB 上限由 PkgmContract 独立承担）。
                        stage2(context, uri, probe)

                    BackgroundFileSignature.SourceKind.REJECTED ->
                        ImportRoute.Rejected(
                            signature.reason
                                ?: SafBackgroundAssetGateway.errorText(
                                    BackgroundErrorCode.E_BG_UNSUPPORTED_MIME,
                                ),
                        )
                }
            }
        }

    // ── Stage 2 · PKG（PKGM / PKGV）结构校验（同一 afd 局部读 ≤2MiB，fail-closed）──────

    private fun stage2(
        context: Context,
        uri: Uri,
        probe: SourceResolver.ProbeSnapshot,
    ): ImportRoute {
        // ① 包体上限（§5.8）：>256MiB 即 E_BG_MPKG_BOMB 人话，不读 2MiB 之外字节。
        if (probe.fileSize > PkgmContract.MAX_PACKAGE_BYTES) {
            return ImportRoute.Rejected(
                SafBackgroundAssetGateway.errorText(BackgroundErrorCode.E_BG_MPKG_BOMB),
            )
        }
        val decoder = PkgmPackageDecoder()
        val want = minOf(PkgmContract.HEAD_PROBE_BYTES.toLong(), probe.fileSize).toInt()
        // ② 正常路径：同一描述符二次 createInputStream 局部读 ≤2MiB（FR-009：
        //    不整包进内存，条目表极限 ≈557KB，2MiB 覆盖头部 + 条目表）。
        //    短读（read < head2）→ E_BG_URI_REVOKED；首 32 字节与 Stage-0 不一致
        //    → 判定二次流位置漂移（B 级），走降级 —— 两条都算「二次流不可用」。
        val head2: ByteArray? = try {
            val h = SourceResolver.readHead(probe.afd, want)
            when {
                h.size < want ->
                    throw IllegalStateException(
                        SafBackgroundAssetGateway.errorText(BackgroundErrorCode.E_BG_URI_REVOKED),
                    )
                headPrefixMatches(h, probe.head) -> h
                else -> null
            }
        } catch (_: Throwable) {
            null
        }
        if (head2 != null) {
            // 同一校验与错误映射归口 decodeHead（FR-011：杜绝两套 decode 口径漂移）。
            return decoder.decodeHead(head2, probe.fileSize, uri).fold(
                onSuccess = { ImportRoute.PkgmPackage(it) },
                onFailure = { ImportRoute.Rejected(it.toHumanMessage()) },
            )
        }
        // ③ 降级（FR-010）：关闭 fd，PkgmPackageDecoder.open 独立打开一次完成
        //    2MiB 探读（最多两次局部打开，仍不复制整包）；两次都失败 → 人话。
        runCatching { probe.afd.close() }
        return decoder.open(context, uri).fold(
            onSuccess = { ImportRoute.PkgmPackage(it) },
            onFailure = { ImportRoute.Rejected(it.toHumanMessage()) },
        )
    }

    // ── 媒体 / ZIP 分支的整包搬运（同描述符优先 + 唯一降级路径）────────────

    private fun copyFrom(
        context: Context,
        uri: Uri,
        probe: SourceResolver.ProbeSnapshot,
        repo: BackgroundRepository,
    ): SourceResolver.SourceSnapshot {
        // 正常路径：同一描述符二次流整包搬运一次（D-3 / R-24：URI 只打开一次）。
        val snapshot = SourceResolver
            .resolveFrom(probe.afd, probe.displayName, probe.declaredMime, repo)
            .getOrNull()
        if (snapshot != null && headPrefixMatches(snapshot.head, probe.head)) {
            return snapshot
        }
        // 二次流位置漂移的半份产物清场（FR-016：.incoming/ 无残留）。
        snapshot?.let { runCatching { it.file.delete() } }
        // 复制通道 32MiB 前置门（仅此通道，R-22）：元数据口径已超限 → 复制注定
        // 失败，直接以 E_BG_RANGE 人话拒收，不再二次搬运整份字节。
        if (snapshot == null && probe.fileSize > SourceResolver.MAX_INCOMING_BYTES) {
            throw IllegalStateException(
                SafBackgroundAssetGateway.errorText(BackgroundErrorCode.E_BG_RANGE),
            )
        }
        // 唯一降级路径（§5.3 注 / R-24 B 级风险）：Provider 不支持同一描述符
        // 二次流 / 流断 → 关闭 fd 后走既有 resolve()（第二次打开）；不重复搬运
        // —— 漂移半份已删、失败路径无产物。
        runCatching { probe.afd.close() }
        return SourceResolver.resolve(context, uri, repo).getOrThrow()
    }

    /** 二次流首部与 Stage-0 head32 的一致性（防位置漂移误当合法搬运）。 */
    private fun headPrefixMatches(streamHead: ByteArray, probeHead: ByteArray): Boolean {
        val n = minOf(streamHead.size, probeHead.size)
        if (n == 0) return streamHead.size == probeHead.size
        return streamHead.copyOfRange(0, n).contentEquals(probeHead.copyOfRange(0, n))
    }
}
