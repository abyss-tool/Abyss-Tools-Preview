package com.abyss.tools.core.preview.parser

import com.abyss.tools.core.preview.contract.DegradeReason
import com.abyss.tools.core.preview.contract.FallbackKind
import com.abyss.tools.core.preview.contract.FormatSignal
import com.abyss.tools.core.preview.contract.ParserRegistry
import com.abyss.tools.core.preview.contract.PreviewDescriptor
import com.abyss.tools.core.preview.contract.PreviewException
import com.abyss.tools.core.preview.contract.PreviewRequest
import com.abyss.tools.core.preview.contract.PreviewResult
import com.abyss.tools.core.preview.contract.Source
import com.abyss.tools.core.preview.route.ExtensionTable
import com.abyss.tools.core.preview.route.MagicTable
import com.abyss.tools.core.preview.route.PreviewRouter
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout

/**
 * N-FPV-001 · 解析编排器（路由 → 解析 → 四级降级）。
 *
 * 降级链固定：
 *  1. 精渲失败 → 同格式浅渲染（由具体解析器内部决定）；
 *  2. 浅渲染失败 → 纯文本抽取；
 *  3. 文本抽取失败 → Binary 页（魔数 + SHA-256 + hex）；
 *  4. Binary 页提供「用其他应用打开」。
 *
 * 每一级都带 [DegradeReason]，绝不静默当作成功。
 */
class PreviewParser(
    private val registry: ParserRegistry = ParserRegistry(BuiltinParsers.all),
) {

    suspend fun parse(source: Source, request: PreviewRequest): PreviewResult {
        if (source.size > request.options.maxBytes) {
            return PreviewResult.Failed(DegradeReason.TooLarge, FallbackKind.Metadata)
        }
        val head = try {
            source.readAt(0, HEAD_BYTES)
        } catch (e: Exception) {
            return PreviewResult.Failed(reasonOf(e), FallbackKind.Metadata)
        }
        val magic = MagicTable.match(head)
        val probe = TextCodec.probe(head)
        val signal = FormatSignal(
            head = head,
            magic = magic,
            mime = request.mimeType,
            extension = ExtensionTable.extensionOf(request.displayName ?: request.uri),
            textProbe = probe,
            fileName = request.displayName,
        )

        val router = PreviewRouter(registry)
        val decision = router.resolve(signal, request.hint)
        val parser = decision.key?.let { registry.byKey(it) }
            ?: return fallback(source, request, signal, DegradeReason.Unsupported)

        return try {
            withTimeout(request.options.parseTimeoutMs) {
                parser.parse(source, request)
            }
        } catch (e: TimeoutCancellationException) {
            fallback(source, request, signal, DegradeReason.Timeout)
        } catch (e: PreviewException) {
            fallback(source, request, signal, e.reason)
        } catch (e: Exception) {
            fallback(source, request, signal, DegradeReason.Corrupt)
        }
    }

    /** 降级链：纯文本 → Binary。 */
    private suspend fun fallback(
        source: Source,
        request: PreviewRequest,
        signal: FormatSignal,
        reason: DegradeReason,
    ): PreviewResult {
        if (reason == DegradeReason.TooLarge || reason == DegradeReason.NoPermission) {
            return PreviewResult.Failed(reason, FallbackKind.Metadata)
        }
        if (signal.textProbe?.decodable == true) {
            val text = runCatching {
                TextParser().parse(source, request).descriptorOrNull()
            }.getOrNull()
            if (text != null) return PreviewResult.Degraded(text, reason)
        }
        val binary = runCatching {
            BinaryParser().parse(source, request).descriptorOrNull()
        }.getOrNull()
        return if (binary != null) {
            PreviewResult.Degraded(binary, reason)
        } else {
            PreviewResult.Failed(reason, FallbackKind.HexDump)
        }
    }

    private fun PreviewResult.descriptorOrNull(): PreviewDescriptor? = when (this) {
        is PreviewResult.Ok -> descriptor
        is PreviewResult.Degraded -> descriptor
        is PreviewResult.Failed -> null
    }

    private fun reasonOf(e: Exception): DegradeReason = when (e) {
        is PreviewException -> e.reason
        is SecurityException -> DegradeReason.NoPermission
        else -> DegradeReason.IoError
    }

    companion object {
        /** 探测只读前 64KB（魔数 + 编码 + 文本启发式）。 */
        const val HEAD_BYTES: Int = 64 * 1024
    }
}
