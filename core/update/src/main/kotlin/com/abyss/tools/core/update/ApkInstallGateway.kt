package com.abyss.tools.core.update

import java.io.File
import java.io.IOException

/**
 * 安装期望门禁违约（v0.11.92 P0 硬卡死修复）：通道清单声明的
 * versionCode 与 APK 实际 versionCode 不一致 —— 门禁 0 抛出。
 *
 * 类型化的意义：该失败**可自动回退整包**（同一清单的整包资产与声明
 * 恒一致，回退即自救），区别于签名 / 降级等不可回退违约 —— 调用方
 * （SettingsScreen 自更新流）按类型捕获后转 [UpdateManager.downloadVerifiedApk]，
 * 绝不让用户停在无出路的死胡同（v0.11.89 → v0.11.91 跨版本链首跳
 * 中间产物被拒且无回退的事故复盘）。
 */
class InstallExpectationViolation(message: String) : IOException(message)

/**
 * APK 安装网关 —— Android 侧（:app）实现的注入点。
 *
 * 放在 core:update 而非 core:plugin 的原因：这是「下载完成的 APK 如何进入
 * 系统」的通用问题 —— 宿主自更新与 APK 插件安装共用同一条 PackageInstaller
 * 通道（含同签名门禁）。core:plugin 经 api 依赖本模块直接复用；core:update
 * 保持纯 JVM（可单测），Android 依赖全部隔离在网关后面。
 *
 * 实现纪律：
 *  - [install] 为阻塞调用（等待系统安装结果广播），调用方必须切出主线程；
 *  - 已安装包的升级必须校验签名一致（换签名覆盖一律 fail-closed）；
 *  - 返回 kotlin.Result，失败信息为人话（不带堆栈）。
 */
interface ApkInstallGateway {

    /** 提交 APK 给系统安装器并等待最终结果。 */
    fun install(apk: File): Result<Unit>

    /**
     * 带期望门禁的安装（v0.7.8：自更新专用；v0.9.18 B-06/B-18 扩展至
     * 深渊agent）：通道清单声明与实际 APK 必须对得上号，不符即拒
     * （fail-closed）。默认实现忽略门禁直接转发（插件安装等无清单
     * 期望的调用方零感知）；Android 实现覆写收紧。
     */
    fun install(apk: File, expectation: InstallExpectation): Result<Unit> = install(apk)
}

/**
 * 安装期望（v0.7.8 自更新；v0.9.18 B-06/B-18 深渊agent 复用）：
 * 下载完成的 APK 必须与通道清单一致才允许提交安装。镜像错位 / 通道
 * 未滚动 / 资产指错版本等「清单与资产漂移」在进入系统安装器之前
 * 就地拦截，不再依赖系统返回难懂的 INSTALL_FAILED_* 错误码。
 */
data class InstallExpectation(
    /** 通道清单声明的 versionCode（下载的 APK 必须严格相等）。 */
    val expectedVersionCode: Long,
    /**
     * 通道清单声明的 APK 签名证书 SHA-256 指纹（64 位小写十六进制；
     * B-18：深渊agent 通道必填）。null = 无指纹期望（自更新走
     * PublisherSignatures 常量锚，不在此字段表达）。
     */
    val expectedSigningCertSha256: String? = null,
)
