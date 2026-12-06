package com.abyss.tools.core.preview.ui

import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.abyss.tools.core.preview.contract.PageMode
import com.abyss.tools.core.preview.contract.ReaderPrefs
import com.abyss.tools.core.preview.contract.ThemeMode

/**
 * N-FPV-007 · 阅读偏好持久化。
 *
 * 按「格式族」分别记忆：PDF 的缩放/滤镜不会污染代码字号。
 * 存储用 SharedPreferences（框架期不引 DataStore 依赖），键全部带 `preview.` 前缀。
 */
class ReaderPreferences(context: Context) {

    private val prefs = context.getSharedPreferences("abyss_preview", Context.MODE_PRIVATE)

    fun load(): ReaderPrefs = ReaderPrefs(
        theme = enumOrDefault(prefs.getString(KEY_THEME, null), ThemeMode.System),
        textScale = prefs.getInt(KEY_TEXT_SCALE, 2).coerceIn(0, 4),
        lineSpacing = prefs.getInt(KEY_LINE_SPACING, 1).coerceIn(0, 2),
        margin = prefs.getInt(KEY_MARGIN, 1).coerceIn(0, 2),
        codeWrap = prefs.getBoolean(KEY_CODE_WRAP, false),
        codeLineNumbers = prefs.getBoolean(KEY_LINE_NUMBERS, true),
        pageMode = enumOrDefault(prefs.getString(KEY_PAGE_MODE, null), PageMode.Single),
        sepia = prefs.getInt(KEY_SEPIA, 0).coerceIn(0, 100),
        invert = prefs.getBoolean(KEY_INVERT, false),
    )

    fun save(value: ReaderPrefs) {
        prefs.edit()
            .putString(KEY_THEME, value.theme.name)
            .putInt(KEY_TEXT_SCALE, value.textScale)
            .putInt(KEY_LINE_SPACING, value.lineSpacing)
            .putInt(KEY_MARGIN, value.margin)
            .putBoolean(KEY_CODE_WRAP, value.codeWrap)
            .putBoolean(KEY_LINE_NUMBERS, value.codeLineNumbers)
            .putString(KEY_PAGE_MODE, value.pageMode.name)
            .putInt(KEY_SEPIA, value.sepia)
            .putBoolean(KEY_INVERT, value.invert)
            .apply()
    }

    private inline fun <reified T : Enum<T>> enumOrDefault(raw: String?, def: T): T =
        raw?.let { runCatching { enumValueOf<T>(it) }.getOrNull() } ?: def

    private companion object {
        const val KEY_THEME = "preview.theme"
        const val KEY_TEXT_SCALE = "preview.textScale"
        const val KEY_LINE_SPACING = "preview.lineSpacing"
        const val KEY_MARGIN = "preview.margin"
        const val KEY_CODE_WRAP = "preview.codeWrap"
        const val KEY_LINE_NUMBERS = "preview.codeLineNumbers"
        const val KEY_PAGE_MODE = "preview.pageMode"
        const val KEY_SEPIA = "preview.sepia"
        const val KEY_INVERT = "preview.invert"
    }
}

/** 代码高亮配色：全部由 colorScheme 派生，换壁纸/换主题自动协调。 */
data class CodeColors(
    val keyword: Color,
    val type: Color,
    val string: Color,
    val number: Color,
    val comment: Color,
    val function: Color,
    val plain: Color,
    val background: Color,
)

@Composable
fun rememberCodeColors(): CodeColors {
    val scheme = MaterialTheme.colorScheme
    return CodeColors(
        keyword = scheme.primary,
        type = scheme.tertiary,
        string = scheme.secondary,
        number = scheme.error,
        comment = scheme.onSurfaceVariant.copy(alpha = 0.55f),
        function = scheme.inversePrimary,
        plain = scheme.onSurface,
        background = scheme.surfaceContainerLow,
    )
}

/** 正文字号档位：作用于 Body 字阶，不做全局缩放。 */
fun bodyFontSize(scale: Int): androidx.compose.ui.unit.TextUnit = when (scale.coerceIn(0, 4)) {
    0 -> androidx.compose.ui.unit.TextUnit(13f, androidx.compose.ui.unit.TextUnitType.Sp)
    1 -> androidx.compose.ui.unit.TextUnit(15f, androidx.compose.ui.unit.TextUnitType.Sp)
    2 -> androidx.compose.ui.unit.TextUnit(16f, androidx.compose.ui.unit.TextUnitType.Sp)
    3 -> androidx.compose.ui.unit.TextUnit(18f, androidx.compose.ui.unit.TextUnitType.Sp)
    else -> androidx.compose.ui.unit.TextUnit(21f, androidx.compose.ui.unit.TextUnitType.Sp)
}

fun bodyLineHeight(scale: Int): androidx.compose.ui.unit.TextUnit = when (scale.coerceIn(0, 2)) {
    0 -> androidx.compose.ui.unit.TextUnit(22f, androidx.compose.ui.unit.TextUnitType.Sp)
    1 -> androidx.compose.ui.unit.TextUnit(26f, androidx.compose.ui.unit.TextUnitType.Sp)
    else -> androidx.compose.ui.unit.TextUnit(30f, androidx.compose.ui.unit.TextUnitType.Sp)
}
