package com.music.spotui.echo.theme

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.music.spotui.R

/**
 * Nothing OS 5.0 Design System Tokens ported from Echo Music.
 * Uses locally bundled static Google Fonts (DotGothic16, Inter, JetBrains Mono, Outfit, Plus Jakarta Sans).
 */
object NothingTokens {
    val Red = Color(0xFFD71921)
    val RedSoft = Color(0xFFFF3B44)

    // OLED Dark
    val DarkBackground = Color(0xFF000000)
    val DarkSurface = Color(0xFF0D0D0D)
    val DarkSurfaceElevated = Color(0xFF161616)
    val DarkBorder = Color(0xFF262626)
    val DarkTextPrimary = Color(0xFFFFFFFF)
    val DarkTextSecondary = Color(0xFF9E9E9E)

    // Nothing Light
    val LightBackground = Color(0xFFF4F4F4)
    val LightSurface = Color(0xFFFFFFFF)
    val LightSurfaceElevated = Color(0xFFEBEBEB)
    val LightBorder = Color(0xFFD6D6D6)
    val LightTextPrimary = Color(0xFF111111)
    val LightTextSecondary = Color(0xFF5F5F5F)

    val DotMatrixFont: FontFamily = FontFamily(Font(R.font.dotgothic16, FontWeight.Normal))
    val InterFont: FontFamily = FontFamily(Font(R.font.inter, FontWeight.Normal))
    val JetBrainsMonoFont: FontFamily = FontFamily(Font(R.font.jetbrains_mono, FontWeight.Normal))
    val OutfitFont: FontFamily = FontFamily(Font(R.font.outfit, FontWeight.Normal))
    val PlusJakartaSansFont: FontFamily = FontFamily(Font(R.font.plus_jakarta_sans, FontWeight.Normal))
}

data class NothingThemeConfig(
    val enabled: Boolean = false,
    val isDark: Boolean = true,
) {
    val background: Color get() = if (isDark) NothingTokens.DarkBackground else NothingTokens.LightBackground
    val surface: Color get() = if (isDark) NothingTokens.DarkSurface else NothingTokens.LightSurface
    val surfaceElevated: Color get() = if (isDark) NothingTokens.DarkSurfaceElevated else NothingTokens.LightSurfaceElevated
    val border: Color get() = if (isDark) NothingTokens.DarkBorder else NothingTokens.LightBorder
    val textPrimary: Color get() = if (isDark) NothingTokens.DarkTextPrimary else NothingTokens.LightTextPrimary
    val textSecondary: Color get() = if (isDark) NothingTokens.DarkTextSecondary else NothingTokens.LightTextSecondary
    val accent: Color get() = NothingTokens.Red
}

val LocalNothingTheme = compositionLocalOf { NothingThemeConfig() }
