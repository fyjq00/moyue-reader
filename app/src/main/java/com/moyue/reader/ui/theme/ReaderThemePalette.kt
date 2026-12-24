package com.moyue.reader.ui.theme

import androidx.compose.ui.graphics.Color
import com.moyue.reader.domain.model.ReaderTheme

data class ReaderThemePalette(
    val theme: ReaderTheme,
    val background: Color,
    val text: Color,
    val mutedText: Color,
    val surface: Color,
    val divider: Color,
    val accent: Color,
    val highlightBackground: Color,
    val highlightText: Color,
    val isDark: Boolean,
) {
    companion object {
        val PAPER = ReaderThemePalette(
            theme = ReaderTheme.PAPER,
            background = Color(0xFFF5EFE0),
            text = Color(0xFF2B251F),
            mutedText = Color(0xFF8C7A65),
            surface = Color(0xFFEDE4CE),
            divider = Color(0xFFDDD1BA),
            accent = Color(0xFF9E342A),
            highlightBackground = Color(0xFFFFD54F),
            highlightText = Color(0xFF1F1D1A),
            isDark = false,
        )

        val LIGHT = ReaderThemePalette(
            theme = ReaderTheme.LIGHT,
            background = Color(0xFFFFFFFF),
            text = Color(0xFF1E1E1E),
            mutedText = Color(0xFF757575),
            surface = Color(0xFFF5F5F5),
            divider = Color(0xFFE5E5E5),
            accent = Color(0xFF9E342A),
            highlightBackground = Color(0xFFFFEE58),
            highlightText = Color(0xFF1E1E1E),
            isDark = false,
        )

        val EYE_GREEN = ReaderThemePalette(
            theme = ReaderTheme.EYE_GREEN,
            background = Color(0xFFD8E8D4),
            text = Color(0xFF203022),
            mutedText = Color(0xFF5A705D),
            surface = Color(0xFFCBE0C6),
            divider = Color(0xFFB7CEB2),
            accent = Color(0xFF2F5D50),
            highlightBackground = Color(0xFFFFD54F),
            highlightText = Color(0xFF203022),
            isDark = false,
        )

        val NIGHT = ReaderThemePalette(
            theme = ReaderTheme.NIGHT,
            background = Color(0xFF121417),
            text = Color(0xFFC7CDD4),
            mutedText = Color(0xFF7A828C),
            surface = Color(0xFF1C1F24),
            divider = Color(0xFF2A2F37),
            accent = Color(0xFFD97267),
            highlightBackground = Color(0xFF7A5900),
            highlightText = Color(0xFFFFE082),
            isDark = true,
        )

        fun forTheme(theme: ReaderTheme): ReaderThemePalette = when (theme) {
            ReaderTheme.PAPER -> PAPER
            ReaderTheme.LIGHT -> LIGHT
            ReaderTheme.EYE_GREEN -> EYE_GREEN
            ReaderTheme.NIGHT -> NIGHT
        }
    }
}
