package com.abyss.tools.core.wallpaperbridge

/**
 * N-WP-008 v2.1 §6.2 · 只读网关契约（M0 仅签名，实现随 M1 / ADR-019 批准落地）。
 *
 * FR008-EXEMPT-02（v2.1 消除口径冲突后的统一口径）：
 *  - 对外仅输出 [WallpaperReadSnapshot]（元数据 + cacheKey + hasBitmapAsset）；
 *  - 公开签名不出现 `ParcelFileDescriptor` / `Bitmap`（§5.3 三条 lint 规则之一，
 *    规则本体随 M1 落 `tools/spec_lint.py`，A.2 第 2 项）；
 *  - 位图资产由实现内部「pfd → 解码 → 入 AppearanceImageCache → 立即 close」
 *    完成（即开即关，不跨越本模块边界）。
 */
fun interface SystemWallpaperReadGateway {

    /** 只读；which = WallpaperManager.FLAG_SYSTEM / FLAG_LOCK；实现必须非主线程调用。 */
    suspend fun read(which: Int): Result<WallpaperReadSnapshot>
}

/**
 * N-WP-008 v2.1 §6.2 · 只读快照（v2.1：原 WallpaperReadResult 更名并去 pfd 化）。
 *
 * @property wallpaperId 失效键（设置新壁纸分配新 ID —— 快照失效判定）。
 * @property isDefaultWallpaper 默认图 / 探针 V-3 误判即视为无用户壁纸（降级）。
 * @property isLive 动态壁纸：无位图资产，回 T0（§4.3 后处理）。
 * @property cacheKey AppearanceImageCache 键（`wallpaperId + which + sdk + 尺寸档`）；
 *   `hasBitmapAsset = false` 时无意义。
 * @property hasBitmapAsset false = 动态壁纸 / 默认图 / 解码失败 —— 按无位图资产降级。
 */
data class WallpaperReadSnapshot(
    val wallpaperId: Int,
    val isDefaultWallpaper: Boolean,
    val isLive: Boolean,
    val cacheKey: String,
    val hasBitmapAsset: Boolean,
) {
    companion object {
        /** 缓存键组装（§5.3「解码 / 缓存 / 渲染」：id 变化即失效）。 */
        fun cacheKeyOf(wallpaperId: Int, which: Int, sdkInt: Int, sizeBucket: Int): String =
            "wp-$wallpaperId-$which-$sdkInt-$sizeBucket"
    }
}

/**
 * N-WP-008 v2.1 §6.3 · 错误码（对齐 `BackgroundErrorCode` 风格）。
 *
 * M0 交付面：T0 自检失败（E_WP_TRANSPARENCY_FAILED / E_WP_UNSUPPORTED）
 * 与 T1 语义态；T2/T3 专属码随 M1/诊断附录落地时由实现填充。
 */
enum class WallpaperBridgeError(val code: String) {
    /** 本机 / 本系统不支持壁纸层映射。 */
    E_WP_UNSUPPORTED("E_WP_UNSUPPORTED"),

    /** T0 结构自检失败（OEM 裁剪 / 系统壁纸缺失 / 窗口 flag 拒绝）。 */
    E_WP_TRANSPARENCY_FAILED("E_WP_TRANSPARENCY_FAILED"),

    /** T2 仅取到默认系统壁纸（Android 13 静默默认图，V-3 识别）。 */
    E_WP_DEFAULT_ONLY("E_WP_DEFAULT_ONLY"),

    /** 读通道被系统拒绝（SecurityException —— 降级，绝不当作崩溃）。 */
    E_WP_SECURITY("E_WP_SECURITY"),

    /** 动态壁纸无位图资产（回 T0，不伪装静态帧）。 */
    E_WP_LIVE_WALLPAPER("E_WP_LIVE_WALLPAPER"),

    /** Shizuku 不可用（未安装 / 未运行 / 授权撤销）。 */
    E_WP_SHIZUKU_UNAVAILABLE("E_WP_SHIZUKU_UNAVAILABLE"),

    /** 位图解码失败。 */
    E_WP_DECODE_FAILED("E_WP_DECODE_FAILED"),

    /** 安全内容不可抓取（FLAG_SECURE，诊断附录约束）。 */
    E_WP_SECURE_CONTENT("E_WP_SECURE_CONTENT"),

    /** 解码 OOM（捕获即降级）。 */
    E_WP_OOM("E_WP_OOM"),
}
