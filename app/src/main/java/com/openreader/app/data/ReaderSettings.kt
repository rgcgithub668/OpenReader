package com.openreader.app.data

/** 阅读排版设置（持久化在 DataStore 的 reader_settings_json）。 */
data class ReaderSettings(
    val fontSize: Float = 18f,          // 14–28 sp
    val lineHeight: Float = 1.8f,       // 1.4–2.2 倍
    val paragraphSpacing: Float = 12f,  // 0–24 dp
    val horizontalPadding: Float = 18f, // 8–32 dp
    val fontFamily: String = FONT_DEFAULT,
    val theme: String = THEME_PAPER,
    val pageMode: String = MODE_SCROLL,
    val brightness: Float = -1f        // -1 跟随系统；0.02–1.0 为覆盖值
) {
    fun sanitized(): ReaderSettings = copy(
        fontSize = fontSize.coerceIn(14f, 28f),
        lineHeight = lineHeight.coerceIn(1.4f, 2.2f),
        paragraphSpacing = paragraphSpacing.coerceIn(0f, 24f),
        horizontalPadding = horizontalPadding.coerceIn(8f, 32f),
        fontFamily = if (fontFamily in FONT_FAMILIES) fontFamily else FONT_DEFAULT,
        theme = if (theme in THEMES) theme else THEME_PAPER,
        pageMode = if (pageMode == MODE_PAGED) MODE_PAGED else MODE_SCROLL,
        brightness = if (brightness < 0f) -1f else brightness.coerceIn(0.02f, 1f)
    )

    companion object {
        const val FONT_DEFAULT = "DEFAULT"
        const val FONT_SERIF = "SERIF"
        const val FONT_SANS = "SANS"
        val FONT_FAMILIES = setOf(FONT_DEFAULT, FONT_SERIF, FONT_SANS)

        const val THEME_PAPER = "PAPER"
        const val THEME_PARCHMENT = "PARCHMENT"
        const val THEME_GREEN = "GREEN"
        const val THEME_NIGHT = "NIGHT"
        val THEMES = setOf(THEME_PAPER, THEME_PARCHMENT, THEME_GREEN, THEME_NIGHT)

        const val MODE_SCROLL = "SCROLL"
        const val MODE_PAGED = "PAGED"
    }
}
