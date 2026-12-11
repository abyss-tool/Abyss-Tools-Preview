package com.abyss.tools.plugin.broker

import android.os.IBinder
import android.os.Parcelable
import com.abyss.plugin.linux.runtime.SessionGrantData
import kotlinx.parcelize.Parcelize

/**
 * openSession 回给消费方的会话包：会话 Binder（Linux 插件的 ILinuxSession）+ 首个 grant。
 * 消费方之后直接拿这两个值调用会话方法；grant 过期后经 `ILinuxRuntimeBroker.refreshGrant`
 * 为同一会话重新申领。
 */
@Parcelize
data class LinuxSessionBundleData(
    val sessionId: String,
    val session: IBinder,
    val grant: SessionGrantData,
) : Parcelable
