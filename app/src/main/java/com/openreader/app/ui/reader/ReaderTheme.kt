package com.openreader.app.ui.reader

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import com.openreader.app.data.ReaderSettings

/** 阅读页配色（主题与 App 主色独立，按设计稿四种主题固定色板）。 */
data class ReaderColors(
    val bg: Color,
    val text: Color,
    val secondary: Color,
    val highlight: Color,
    val barBg: Color,
    val barText: Color,
    val dark: Boolean
)

object ReaderThemes {
    fun colors(theme: String): ReaderColors = when (theme) {
        ReaderSettings.THEME_PARCHMENT -> ReaderColors(
            bg = Color(0xFFF3E7CF), text = Color(0xFF4A3B28), secondary = Color(0xFF8A7657),
            highlight = Color(0xFFE8D08A), barBg = Color(0xFFE9DAB8), barText = Color(0xFF4A3B28), dark = false
        )
        ReaderSettings.THEME_GREEN -> ReaderColors(
            bg = Color(0xFFDCE8D5), text = Color(0xFF22301F), secondary = Color(0xFF5B6E55),
            highlight = Color(0xFFB9D6A8), barBg = Color(0xFFC9D9C0), barText = Color(0xFF22301F), dark = false
        )
        ReaderSettings.THEME_NIGHT -> ReaderColors(
            bg = Color(0xFF14171C), text = Color(0xFFC9CDD4), secondary = Color(0xFF8A909B),
            highlight = Color(0xFF3A3F55), barBg = Color(0xFF1E232B), barText = Color(0xFFC9CDD4), dark = true
        )
        else -> ReaderColors(
            bg = Color(0xFFF7F3EA), text = Color(0xFF2B2B2B), secondary = Color(0xFF7A756B),
            highlight = Color(0xFFF1E0A6), barBg = Color(0xFFEDE7DA), barText = Color(0xFF2B2B2B), dark = false
        )
    }

    fun fontFamily(name: String): FontFamily = when (name) {
        ReaderSettings.FONT_SERIF -> FontFamily.Serif
        ReaderSettings.FONT_SANS -> FontFamily.SansSerif
        else -> FontFamily.Default
    }

    fun themeLabel(theme: String): String = when (theme) {
        ReaderSettings.THEME_PARCHMENT -> "羊皮"
        ReaderSettings.THEME_GREEN -> "护眼绿"
        ReaderSettings.THEME_NIGHT -> "夜间"
        else -> "纸白"
    }

    fun fontLabel(font: String): String = when (font) {
        ReaderSettings.FONT_SERIF -> "衬线"
        ReaderSettings.FONT_SANS -> "无衬线"
        else -> "默认"
    }
}
