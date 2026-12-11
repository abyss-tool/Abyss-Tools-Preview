package com.abyss.tools.core.common.wallpaper

/**
 * N-WP-007（第七轮方案 §4.2）· 设备屏幕单一坐标系（P2b，纯 JVM）。
 *
 * ## 为什么需要它
 *
 * S2 根因：预览卡固定 16:9、设置页预览 `fillMaxWidth + min 200dp`、生效层
 * 按真实屏幕像素建场 —— 三处尺寸不同，`buildScene` 按各自 Canvas 尺寸生成
 * 光斑 → 半径 / 锚点各不相同，「预览即所得」只是口号。
 *
 * 本类把「一个屏幕」收敛为**唯一逻辑坐标系**：`DeviceScreenPreview` 布局、
 * `buildSceneForDevice` 建场、采样面缩放绘制全部消费同一 [DeviceScreenSpec]
 * 实例（FR-001：几何只来自这里，禁止各面按自身 Canvas 尺寸另算）。
 *
 * ## 字段口径
 *
 *  - `logicalW/H`：屏幕逻辑尺寸（dp 语义，来自 `LocalConfiguration`）——
 *    场景建场基准（`buildSceneForDevice`）与预览比例基准；
 *  - `statusBarDp / navBarDp`：系统栏高度（WindowInsets 实测）—— 预览示意
 *    条高度，非渲染参数；
 *  - `cornerDp`：屏幕圆角示意值（默认 16，非真实圆角 —— Display 圆角无
 *    公共 API，如实标注，不冒充）；
 *  - `hasCutout`：挖孔示意（`rootWindowInsets.displayCutout != null`，
 *    API < 28 恒 false）。
 *
 * 纯 JVM（不碰 android.*）：`fromBounds` 全字段 coerce 正数 fail-closed；
 * Compose 侧填充见 feature:wallpaper `rememberDeviceScreenSpec`。
 */
data class DeviceScreenSpec(
    val logicalW: Int,
    val logicalH: Int,
    val statusBarDp: Int = DEFAULT_STATUS_BAR_DP,
    val navBarDp: Int = DEFAULT_NAV_BAR_DP,
    val cornerDp: Int = DEFAULT_CORNER_DP,
    val hasCutout: Boolean = false,
) {
    /** 屏幕宽高比（W / H；预览容器 `aspectRatio` 消费）。 */
    val aspect: Float
        get() = if (logicalH > 0 && logicalW > 0) logicalW.toFloat() / logicalH.toFloat() else 1f

    init {
        require(logicalW > 0) { "logicalW 必须为正：$logicalW" }
        require(logicalH > 0) { "logicalH 必须为正：$logicalH" }
        require(statusBarDp >= 0) { "statusBarDp 非负：$statusBarDp" }
        require(navBarDp >= 0) { "navBarDp 非负：$navBarDp" }
        require(cornerDp > 0) { "cornerDp 必须为正：$cornerDp" }
    }

    companion object {
        /** 状态栏示意默认（Compose 侧 WindowInsets 实测优先；此值仅兜底）。 */
        const val DEFAULT_STATUS_BAR_DP = 24

        /** 导航栏示意默认（手势导航设备实测约 12~16；此值仅兜底）。 */
        const val DEFAULT_NAV_BAR_DP = 16

        /** 圆角示意默认 —— 非真实圆角（Display 无公共 API），如实标注。 */
        const val DEFAULT_CORNER_DP = 16

        /**
         * 预览兜底（20:9 级通用逻辑尺寸）：仅当 `LocalConfiguration` 读出
         * 非正值（异常窗口）时使用；正常设备永不触达。数值为工程示意，
         * 不冒充任何机型实测。
         */
        val FALLBACK = DeviceScreenSpec(logicalW = 412, logicalH = 916)

        /**
         * fail-closed 构造：非正 logicalW/H / 负系统栏 / 非正圆角回落
         * [FALLBACK]（预览永不因异常窗口尺寸崩溃 —— 与 BackgroundPolicy
         * 读取侧回落同构，FR-018 口径）。
         */
        fun fromBounds(
            logicalW: Int,
            logicalH: Int,
            statusBarDp: Int = DEFAULT_STATUS_BAR_DP,
            navBarDp: Int = DEFAULT_NAV_BAR_DP,
            cornerDp: Int = DEFAULT_CORNER_DP,
            hasCutout: Boolean = false,
        ): DeviceScreenSpec {
            if (logicalW <= 0 || logicalH <= 0 || statusBarDp < 0 || navBarDp < 0 || cornerDp <= 0) {
                return FALLBACK
            }
            return DeviceScreenSpec(
                logicalW = logicalW,
                logicalH = logicalH,
                statusBarDp = statusBarDp,
                navBarDp = navBarDp,
                cornerDp = cornerDp,
                hasCutout = hasCutout,
            )
        }
    }
}
