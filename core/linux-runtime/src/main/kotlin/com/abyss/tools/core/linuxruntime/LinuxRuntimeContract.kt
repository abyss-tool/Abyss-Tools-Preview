package com.abyss.tools.core.linuxruntime

import android.content.pm.PackageInfo
import android.os.Build
import com.abyss.plugin.linux.runtime.SessionGrantData
import com.abyss.tools.core.plugin.SessionGrant
import java.security.MessageDigest

/** 宿主纯模型 grant → 契约 Parcelable（字段一一对应，不带宿主内部的 scope / requesterId）。 */
fun SessionGrant.toContract(): SessionGrantData = SessionGrantData(
    callerPackage = callerPackage,
    callerSignerSha256 = callerSignerSha256,
    capability = capability,
    sessionId = sessionId,
    nonce = nonce,
    issuedAtEpochMs = issuedAtEpochMs,
    expiryEpochMs = expiryEpochMs,
    hostSignature = hostSignature,
)

/**
 * 已安装包当前签名者证书的 SHA-256（64 位大写 hex）。
 *
 * 只认当前签名者，不采信签名历史；API 26/27 没有 signingInfo 字段，走 signatures
 * 旧字段（与 Linux 插件侧 HostCallerGuard 同一套分支，保证两侧算出的摘要可比）。
 * 读不到返回 null（调用方 fail-closed）。
 */
@Suppress("DEPRECATION")
fun PackageInfo.currentSignerSha256(): String? = runCatching {
    val current: List<ByteArray>? =
        if (Build.VERSION.SDK_INT >= 28) signingInfo?.apkContentsSigners?.map { it.toByteArray() } else null
    val bytes = if (!current.isNullOrEmpty()) current else signatures?.map { it.toByteArray() }.orEmpty()
    bytes.firstOrNull()?.let { cert ->
        MessageDigest.getInstance("SHA-256").digest(cert).joinToString("") { "%02X".format(it) }
    }
}.getOrNull()
