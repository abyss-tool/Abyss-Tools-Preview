package com.abyss.tools.feature.settings

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.drawable.Icon
import com.abyss.tools.core.common.AdaptiveIconCrop
import java.io.File

/**
 * N-ICON-002 自定义图标钉图器（Android 侧接线，UI 侧只调本对象）。
 *
 * 三件事（FR-004）：
 *  1. [decodeAndSave]：SAF URI → 采样解码（[AdaptiveIconCrop.sampleSize]）
 *     → 居中裁方（[AdaptiveIconCrop.cropRect]）→ 超上限再缩放 → PNG 落盘
 *     filesDir（跨升级存活，恢复 / 重钉共用）；
 *  2. [loadSaved]：读回已存图（设置卡预览 + 重钉）；
 *  3. [requestPin]：ShortcutManager.requestPinShortcut（固定 shortcut id
 *     [SHORTCUT_ID]，同 id 重钉 = 桌面侧原位更新图标）。
 *
 * 纪律：
 *  - intent 显式直指 `MainActivity`（快捷方式经系统侧拉起，非导出 Activity
 *    可达；别名不可用 —— 自定义态下全部别名 DISABLED）；
 *  - [isSupported] 为 false 的桌面不假装可用（FR-006，UI 人话回执）；
 *  - 全程 Result / 人话错误不抛（与 LauncherIconGateway 同纪律）；
 *  - [decodeAndSave] 阻塞（含解码 / 落盘），调用方切 IO 线程；
 *    [requestPin] 轻量（弹系统确认框），主线程调用。
 */
object CustomIconPinner {

    /** 桌面快捷方式固定 id（同 id 重钉 = 原位换图，不产生第二枚图标）。 */
    const val SHORTCUT_ID = "abyss.custom.icon"

    /** 落盘文件名（filesDir 根，跨升级存活）。 */
    private const val FILE_NAME = "custom_launcher_icon.png"

    /** 当前桌面是否支持钉快捷方式（不支持 → UI 禁点 + 人话回执）。 */
    fun isSupported(context: Context): Boolean = runCatching {
        shortcutManager(context)?.isRequestPinShortcutSupported == true
    }.getOrDefault(false)

    /**
     * 解码所选图片：采样 → 居中裁方 →（超限）等比缩放 → PNG 落盘。
     * 成功返回裁方后的预览位图；失败给人话错误（不抛）。
     */
    fun decodeAndSave(context: Context, uri: android.net.Uri): Result<Bitmap> = runCatching {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            ?: throw IllegalStateException("这张图片无法读取，请换一张")
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw IllegalStateException("所选文件不是有效图片")
        }
        val sample = AdaptiveIconCrop.sampleSize(bounds.outWidth, bounds.outHeight)
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val sampled = resolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, opts)
        } ?: throw IllegalStateException("这张图片无法读取，请换一张")

        val rect = AdaptiveIconCrop.cropRect(sampled.width, sampled.height)
        val side = rect[2] - rect[0]
        val square = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        Canvas(square).drawBitmap(
            sampled,
            Rect(rect[0], rect[1], rect[2], rect[3]),
            Rect(0, 0, side, side),
            null,
        )
        // 裁方后仍超上限 → 等比缩到上限内（adaptive 满铺 108dp 画布足够）
        val final = if (side > AdaptiveIconCrop.MAX_EDGE) {
            Bitmap.createScaledBitmap(
                square,
                AdaptiveIconCrop.MAX_EDGE,
                AdaptiveIconCrop.MAX_EDGE,
                true,
            )
        } else {
            square
        }

        savedIconFile(context).outputStream().use { out ->
            if (!final.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                throw IllegalStateException("图片落盘失败")
            }
        }
        final
    }

    /** 读回已存图（无 / 坏文件 → null，fail-closed 不抛）。 */
    fun loadSaved(context: Context): Bitmap? = runCatching {
        val file = savedIconFile(context)
        if (!file.exists()) return null
        BitmapFactory.decodeFile(file.absolutePath)
    }.getOrNull()

    /** 已存图文件（预览与落盘共用路径）。 */
    fun savedIconFile(context: Context): File = File(context.filesDir, FILE_NAME)

    /**
     * 请求把已存图钉到桌面（系统确认弹窗，用户添加后才上屏）。
     * 前置：[decodeAndSave] 已落盘；未落盘 → 人话错误。
     */
    fun requestPin(context: Context): Result<Unit> = runCatching {
        val bitmap = loadSaved(context)
            ?: throw IllegalStateException("尚未选择自定义图片")
        val sm = shortcutManager(context)
            ?: throw IllegalStateException("当前桌面不支持添加快捷图标")
        if (!sm.isRequestPinShortcutSupported) {
            throw IllegalStateException("当前桌面不支持添加快捷图标")
        }
        val label = runCatching {
            context.packageManager.getApplicationLabel(context.applicationInfo).toString()
        }.getOrDefault("深渊工具")
        // 快捷方式必须带 action（ShortcutInfo 契约）；显式组件直指主入口
        // —— 自定义态下别名全 DISABLED，只有 Activity 本体可达。
        val intent = Intent(Intent.ACTION_MAIN).setComponent(
            ComponentName(context.packageName, "${context.packageName}.MainActivity"),
        )
        val info = ShortcutInfo.Builder(context, SHORTCUT_ID)
            .setShortLabel(label)
            .setIcon(Icon.createWithAdaptiveBitmap(bitmap))
            .setIntent(intent)
            .build()
        if (!sm.requestPinShortcut(info, null)) {
            throw IllegalStateException("桌面拒绝了本次添加请求")
        }
    }.recoverCatching { e ->
        throw IllegalStateException("钉图标失败：${e.message ?: "系统拒绝"}")
    }

    private fun shortcutManager(context: Context): ShortcutManager? =
        context.getSystemService(ShortcutManager::class.java)
}
