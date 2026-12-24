package com.moyue.reader.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val MoYueRicePaper = Color(0xFFFAF6EE)
val MoYueWarmCard = Color(0xFFF2EBDD)
val MoYueWarmCardElevated = Color(0xFFEAE1CE)
val MoYueDeepInk = Color(0xFF1F1D1A)
val MoYueMutedInk = Color(0xFF5C544B)
val MoYueCinnabarSeal = Color(0xFF9E342A)
val MoYueJade = Color(0xFF2F5D50)

private val MoYueLightColorScheme = lightColorScheme(
    primary = MoYueCinnabarSeal,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFF6DFDC),
    onPrimaryContainer = Color(0xFF6E1F18),
    secondary = MoYueJade,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFDCEAE4),
    onSecondaryContainer = Color(0xFF193A31),
    tertiary = Color(0xFF8C6239),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFF3E2CE),
    onTertiaryContainer = Color(0xFF4A3117),
    background = MoYueRicePaper,
    onBackground = MoYueDeepInk,
    surface = MoYueRicePaper,
    onSurface = MoYueDeepInk,
    surfaceVariant = MoYueWarmCard,
    onSurfaceVariant = MoYueMutedInk,
    surfaceContainerLowest = Color(0xFFFFFCF7),
    surfaceContainerLow = Color(0xFFF6F1E6),
    surfaceContainer = MoYueWarmCard,
    surfaceContainerHigh = MoYueWarmCardElevated,
    surfaceContainerHighest = Color(0xFFE2D7C2),
    outline = Color(0xFFD4C9B6),
    outlineVariant = Color(0xFFE6DEC9),
    error = Color(0xFFB3261E),
    onError = Color.White,
)

private val MoYueDarkColorScheme = darkColorScheme(
    primary = Color(0xFFD97267),
    onPrimary = Color(0xFF2F0C08),
    primaryContainer = Color(0xFF63231C),
    onPrimaryContainer = Color(0xFFFFDAD6),
    secondary = Color(0xFF72AD9B),
    onSecondary = Color(0xFF0E2921),
    secondaryContainer = Color(0xFF21463B),
    onSecondaryContainer = Color(0xFFCDE7DF),
    tertiary = Color(0xFFD4A777),
    onTertiary = Color(0xFF2D1C0B),
    tertiaryContainer = Color(0xFF4F361C),
    onTertiaryContainer = Color(0xFFF4E1CB),
    background = Color(0xFF141311),
    onBackground = Color(0xFFEBE4D8),
    surface = Color(0xFF141311),
    onSurface = Color(0xFFEBE4D8),
    surfaceVariant = Color(0xFF23201C),
    onSurfaceVariant = Color(0xFFB5AC9E),
    surfaceContainerLowest = Color(0xFF0F0E0D),
    surfaceContainerLow = Color(0xFF1B1916),
    surfaceContainer = Color(0xFF211E1A),
    surfaceContainerHigh = Color(0xFF2B2722),
    surfaceContainerHighest = Color(0xFF35302A),
    outline = Color(0xFF4B443B),
    outlineVariant = Color(0xFF332E28),
    error = Color(0xFFF2B8B5),
    onError = Color(0xFF601410),
)

private val MoYueTypography = Typography(
    headlineMedium = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 24.sp,
        lineHeight = 32.sp,
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 28.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 24.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 24.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 21.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
)

@Composable
fun MoYueTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) MoYueDarkColorScheme else MoYueLightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = MoYueTypography,
        content = content,
    )
}
