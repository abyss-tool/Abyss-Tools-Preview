package com.abyss.tools.core.preview.parser

import com.abyss.tools.core.preview.contract.ApkMeta
import com.abyss.tools.core.preview.contract.CertInfo
import com.abyss.tools.core.preview.contract.CorruptException
import java.io.ByteArrayInputStream
import java.io.File
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.util.zip.ZipFile

/**
 * N-FPV-008 · APK 只读巡检。
 *
 * 只读取三样东西：二进制 AndroidManifest.xml（AXML）、META-INF 签名块、条目目录。
 * 不解包全量、不安装、不校验信任链 —— 预览只呈现事实，不下「可信」结论。
 *
 * AXML 解析：手工解析 string pool + start element，零依赖。只取预览需要的
 * 属性（package / versionCode / versionName / minSdk / targetSdk / label / icon /
 * uses-permission），不构建完整资源表（resources.arsc 不解析，label 取字面值，
 * 取不到时回退包名）。
 */
object ApkInspector {

    private const val RES_STRING_POOL_TYPE = 0x0001
    private const val RES_XML_START_ELEMENT_TYPE = 0x0102
    private const val RES_XML_END_ELEMENT_TYPE = 0x0103
    private const val RES_XML_TYPE = 0x0003
    private const val UTF8_FLAG = 1 shl 8

    data class AxNode(
        val name: String,
        val attributes: Map<String, String> = emptyMap(),
        val children: MutableList<AxNode> = ArrayList(),
    ) {
        fun attr(name: String): String? = attributes[name]
        fun child(name: String): AxNode? = children.firstOrNull { it.name == name }
        fun childrenOf(name: String): List<AxNode> = children.filter { it.name == name }
    }

    fun inspect(file: File, inspector: ArchiveInspector): ApkMeta {
        val manifestBytes = inspector.readEntry(file, "AndroidManifest.xml", maxBytes = 4L * 1024 * 1024)
        val root = parseAxml(manifestBytes) ?: throw CorruptException("APK AndroidManifest.xml 无法解析")
        val manifest = root.children.firstOrNull { it.name == "manifest" } ?: root

        val sdk = manifest.child("uses-sdk")
        val app = manifest.child("application")
        val permissions = manifest.childrenOf("uses-permission")
            .mapNotNull { it.attr("name") }
            .distinct()

        return ApkMeta(
            packageName = manifest.attr("package") ?: "unknown",
            versionName = manifest.attr("versionName"),
            versionCode = manifest.attr("versionCode")?.toLongOrNull()
                ?: manifest.attr("versionCodeMajor")?.toLongOrNull()?.shl(32),
            minSdk = sdk?.attr("minSdkVersion")?.toIntOrNull(),
            targetSdk = sdk?.attr("targetSdkVersion")?.toIntOrNull(),
            label = app?.attr("label")?.takeIf { it.isNotBlank() },
            iconPath = app?.attr("icon")?.takeIf { it.isNotBlank() && !it.startsWith("@") },
            permissions = permissions,
            certs = readCerts(file, inspector),
        )
    }

    // ── AXML ─────────────────────────────────────────────────────────────

    fun parseAxml(bytes: ByteArray): AxNode? {
        if (bytes.size < 8) return null
        val type = u16(bytes, 0)
        if (type != RES_XML_TYPE) return null
        var offset = u16(bytes, 2) // headerSize
        var strings: List<String> = emptyList()
        val stack = ArrayDeque<AxNode>()
        var root: AxNode? = null

        while (offset + 8 <= bytes.size) {
            val chunkType = u16(bytes, offset)
            val headerSize = u16(bytes, offset + 2)
            val chunkSize = u32(bytes, offset + 4)
            if (chunkSize <= 0 || offset + chunkSize > bytes.size) break

            when (chunkType) {
                RES_STRING_POOL_TYPE -> strings = parseStringPool(bytes, offset, headerSize)
                RES_XML_START_ELEMENT_TYPE -> {
                    val node = parseStartElement(bytes, offset, headerSize, strings) ?: break
                    if (stack.isEmpty()) {
                        root = node
                    } else {
                        stack.last().children.add(node)
                    }
                    stack.addLast(node)
                }
                RES_XML_END_ELEMENT_TYPE -> {
                    if (stack.isNotEmpty()) stack.removeLast()
                }
                else -> Unit
            }
            offset += chunkSize
        }
        return root
    }

    private fun parseStringPool(bytes: ByteArray, offset: Int, headerSize: Int): List<String> {
        if (offset + headerSize + 20 > bytes.size) return emptyList()
        val stringCount = u32(bytes, offset + 8)
        val flags = u32(bytes, offset + 16)
        val stringsStart = u32(bytes, offset + 20)
        val utf8 = flags and UTF8_FLAG != 0
        val offsetsStart = offset + headerSize
        val out = ArrayList<String>(stringCount)
        for (i in 0 until stringCount) {
            val strOffsetPos = offsetsStart + i * 4
            if (strOffsetPos + 4 > bytes.size) break
            val strOffset = u32(bytes, strOffsetPos)
            val pos = offset + stringsStart + strOffset
            if (pos >= bytes.size) {
                out.add("")
                continue
            }
            out.add(if (utf8) readUtf8(bytes, pos) else readUtf16(bytes, pos))
        }
        return out
    }

    private fun readUtf8(bytes: ByteArray, start: Int): String {
        var p = start
        val len1 = bytes[p++].toInt() and 0xFF
        var length = len1
        if (len1 and 0x80 != 0) {
            length = ((len1 and 0x7F) shl 8) or (bytes[p++].toInt() and 0xFF)
        }
        val len2 = bytes[p++].toInt() and 0xFF
        var byteLength = len2
        if (len2 and 0x80 != 0) {
            byteLength = ((len2 and 0x7F) shl 8) or (bytes[p++].toInt() and 0xFF)
        }
        val end = minOf(bytes.size, p + byteLength)
        return String(bytes, p, end - p, Charsets.UTF_8)
    }

    private fun readUtf16(bytes: ByteArray, start: Int): String {
        var p = start
        val len1 = u16(bytes, p)
        p += 2
        var length = len1
        if (len1 and 0x8000 != 0) {
            length = ((len1 and 0x7FFF) shl 16) or u16(bytes, p)
            p += 2
        }
        val end = minOf(bytes.size, p + length * 2)
        val chars = CharArray((end - p) / 2)
        for (i in chars.indices) {
            chars[i] = (u16(bytes, p + i * 2)).toChar()
        }
        return String(chars)
    }

    private fun parseStartElement(
        bytes: ByteArray,
        offset: Int,
        headerSize: Int,
        strings: List<String>,
    ): AxNode? {
        // ResXMLTree_node: header(8) + lineNumber(4) + comment(4) = 16
        // ResXMLTree_attrExt: ns(4) name(4) attrStart(2) attrSize(2) attrCount(2) id(2) class(2) style(2)
        val ext = offset + 16
        if (ext + 20 > bytes.size) return null
        val nameIdx = u32(bytes, ext + 4)
        val attrStart = u16(bytes, ext + 8)
        val attrSize = u16(bytes, ext + 10)
        val attrCount = u16(bytes, ext + 12)
        val name = strings.getOrNull(nameIdx.toInt()) ?: return null
        val attrs = LinkedHashMap<String, String>()
        val attrBase = offset + headerSize + attrStart
        for (i in 0 until attrCount) {
            val pos = attrBase + i * attrSize
            if (pos + 20 > bytes.size) break
            val attrNameIdx = u32(bytes, pos + 4)
            val rawIdx = u32(bytes, pos + 8)
            val dataType = bytes[pos + 15].toInt() and 0xFF
            val data = u32(bytes, pos + 16)
            val attrName = strings.getOrNull(attrNameIdx.toInt()) ?: continue
            val value: String? = when {
                rawIdx != 0xFFFFFFFF.toInt() -> strings.getOrNull(rawIdx.toInt())
                dataType == 0x03 -> strings.getOrNull(data.toInt())
                dataType == 0x10 -> data.toString()
                dataType == 0x12 -> if (data != 0) "true" else "false"
                dataType == 0x01 -> "@0x${Integer.toHexString(data)}"
                else -> null
            }
            if (value != null) attrs[attrName] = value
        }
        return AxNode(name, attrs)
    }

    private fun u16(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8)

    private fun u32(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 3].toInt() and 0xFF) shl 24)

    // ── 签名证书 ─────────────────────────────────────────────────────────

    private fun readCerts(file: File, inspector: ArchiveInspector): List<CertInfo> {
        val names = inspector.listEntries(file, "META-INF/", limit = 200)
            .filter { it.endsWith(".RSA", true) || it.endsWith(".DSA", true) || it.endsWith(".EC", true) }
        if (names.isEmpty()) return emptyList()
        val out = ArrayList<CertInfo>()
        val factory = CertificateFactory.getInstance("X.509")
        for (name in names) {
            val bytes = runCatching { inspector.readEntry(file, name, maxBytes = 1L * 1024 * 1024) }
                .getOrNull() ?: continue
            val certs = runCatching {
                factory.generateCertificates(ByteArrayInputStream(bytes))
            }.getOrNull() ?: continue
            for (cert in certs) {
                val x509 = cert as? java.security.cert.X509Certificate
                out.add(
                    CertInfo(
                        subject = x509?.subjectX500Principal?.name ?: cert.type,
                        serial = x509?.serialNumber?.toString(16) ?: "-",
                        algorithm = x509?.sigAlgName ?: cert.type,
                        sha256 = MessageDigest.getInstance("SHA-256").digest(cert.encoded).toHex(),
                    ),
                )
            }
        }
        return out
    }

    private fun ByteArray.toHex(): String {
        val sb = StringBuilder(size * 2)
        for (b in this) {
            val v = b.toInt() and 0xFF
            sb.append("0123456789abcdef"[v ushr 4]).append("0123456789abcdef"[v and 0x0F])
        }
        return sb.toString()
    }
}
