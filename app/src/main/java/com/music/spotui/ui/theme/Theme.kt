package com.music.spotui.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

private val ExpressiveShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(26.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

/** App-level Material 3 host driven by Theme Studio and accessibility preferences. */
@Composable
fun SpotuiTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val themeRevision by com.music.spotui.data.preferences.uiSettingsUpdates.collectAsState()
    val spec = remember(themeRevision) { ThemePreferences.currentSpec(context) }
    val highContrast = remember(themeRevision) { ThemePreferences.highContrast(context) }
    val textScale = remember(themeRevision) { ThemePreferences.textScale(context) }
    val useSystem = dynamicColor && spec.preset == ExpressiveThemePreset.SYSTEM && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val colorScheme = when {
        useSystem && (spec.dark || darkTheme) -> dynamicDarkColorScheme(context)
        useSystem -> dynamicLightColorScheme(context)
        spec.dark -> expressiveDarkScheme(spec)
        else -> expressiveLightScheme(spec)
    }.let { scheme -> if (highContrast) highContrastScheme(scheme) else scheme }

    val density = LocalDensity.current
    val scaledDensity = remember(density, textScale) {
        Density(density = density.density, fontScale = density.fontScale * textScale)
    }
    val view = LocalView.current
    if (!view.isInEditMode) {
        LaunchedEffect(colorScheme, spec.dark) {
            PaletteBridge.apply(
                accentColor = colorScheme.primary,
                backgroundColor = colorScheme.background,
                surfaceColor = colorScheme.surface,
                secondaryColor = colorScheme.secondary,
                tertiaryColor = colorScheme.tertiary,
            )
            val activity = generateSequence(view.context) { (it as? android.content.ContextWrapper)?.baseContext }
                .filterIsInstance<Activity>()
                .firstOrNull()
            activity?.window?.let { window ->
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                    @Suppress("DEPRECATION")
                    window.statusBarColor = Color.Transparent.toArgb()
                    @Suppress("DEPRECATION")
                    window.navigationBarColor = Color.Transparent.toArgb()
                }
                WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = !spec.dark
                    isAppearanceLightNavigationBars = !spec.dark
                }
            }
        }
    }

    val isNothing = spec.preset == ExpressiveThemePreset.NOTHING_DARK || spec.preset == ExpressiveThemePreset.NOTHING_LIGHT
    val nothingConfig = remember(isNothing, spec.dark) {
        com.music.spotui.echo.theme.NothingThemeConfig(enabled = isNothing, isDark = spec.dark)
    }
    val glassConfig = remember(themeRevision) {
        com.music.spotui.echo.theme.GlassPreferences.load(context)
    }
    val chosenFont = remember(themeRevision, isNothing) {
        if (isNothing) com.music.spotui.echo.theme.NothingTokens.InterFont
        else com.music.spotui.echo.theme.EchoFontPreferences.currentFont(context).fontFamily
    }
    val activeTypography = remember(chosenFont, isNothing) {
        val displayFam = if (isNothing) com.music.spotui.echo.theme.NothingTokens.DotMatrixFont else chosenFont
        Typography.copy(
            displayLarge = Typography.displayLarge.copy(fontFamily = displayFam),
            displayMedium = Typography.displayMedium.copy(fontFamily = displayFam),
            displaySmall = Typography.displaySmall.copy(fontFamily = displayFam),
            headlineLarge = Typography.headlineLarge.copy(fontFamily = displayFam),
            headlineMedium = Typography.headlineMedium.copy(fontFamily = displayFam),
            headlineSmall = Typography.headlineSmall.copy(fontFamily = displayFam),
            titleLarge = Typography.titleLarge.copy(fontFamily = chosenFont),
            titleMedium = Typography.titleMedium.copy(fontFamily = chosenFont),
            titleSmall = Typography.titleSmall.copy(fontFamily = chosenFont),
            bodyLarge = Typography.bodyLarge.copy(fontFamily = chosenFont),
            bodyMedium = Typography.bodyMedium.copy(fontFamily = chosenFont),
            bodySmall = Typography.bodySmall.copy(fontFamily = chosenFont),
            labelLarge = Typography.labelLarge.copy(fontFamily = chosenFont),
            labelMedium = Typography.labelMedium.copy(fontFamily = chosenFont),
            labelSmall = Typography.labelSmall.copy(fontFamily = chosenFont),
        )
    }

    CompositionLocalProvider(
        LocalDensity provides scaledDensity,
        com.music.spotui.echo.theme.LocalNothingTheme provides nothingConfig,
        com.music.spotui.echo.theme.LocalGlassConfig provides glassConfig,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            shapes = ExpressiveShapes,
            typography = activeTypography,
        ) {
            ProvideTextStyle(
                value = androidx.compose.material3.LocalTextStyle.current.copy(
                    fontFamily = chosenFont,
                    letterSpacing = (-0.2).sp,
                ),
                content = content,
            )
        }
    }
}

private fun tintContainer(base: Color, tint: Color, alpha: Float): Color = Color(
    red = (base.red * (1f - alpha) + tint.red * alpha).coerceIn(0f, 1f),
    green = (base.green * (1f - alpha) + tint.green * alpha).coerceIn(0f, 1f),
    blue = (base.blue * (1f - alpha) + tint.blue * alpha).coerceIn(0f, 1f),
    alpha = 1f,
)

private fun expressiveDarkScheme(spec: SpotuiThemeSpec): ColorScheme {
    val primary = Color(spec.primaryArgb)
    val bg = Color(spec.backgroundArgb)
    val surf = Color(spec.surfaceArgb)
    return darkColorScheme(
        primary = primary,
        onPrimary = Color(spec.onPrimaryArgb),
        primaryContainer = Color(spec.secondaryArgb).copy(alpha = 0.28f),
        onPrimaryContainer = Color.White,
        secondary = Color(spec.secondaryArgb),
        onSecondary = contrastFor(Color(spec.secondaryArgb)),
        secondaryContainer = Color(spec.secondaryArgb).copy(alpha = 0.20f),
        onSecondaryContainer = Color.White,
        tertiary = Color(spec.tertiaryArgb),
        onTertiary = contrastFor(Color(spec.tertiaryArgb)),
        tertiaryContainer = Color(spec.tertiaryArgb).copy(alpha = 0.22f),
        onTertiaryContainer = Color.White,
        background = bg,
        onBackground = Color(spec.onBackgroundArgb),
        surface = surf,
        onSurface = Color(spec.onBackgroundArgb),
        surfaceVariant = tintContainer(surf, primary, 0.08f),
        surfaceContainerLowest = tintContainer(bg, Color.Black, 0.35f),
        surfaceContainerLow = tintContainer(bg, primary, 0.04f),
        surfaceContainer = tintContainer(surf, primary, 0.06f),
        surfaceContainerHigh = tintContainer(surf, primary, 0.11f),
        surfaceContainerHighest = tintContainer(surf, primary, 0.16f),
        outline = Color(spec.secondaryArgb).copy(alpha = 0.65f),
        outlineVariant = Color.White.copy(alpha = 0.14f),
    )
}

private fun expressiveLightScheme(spec: SpotuiThemeSpec): ColorScheme = lightColorScheme(
    primary = Color(spec.primaryArgb),
    onPrimary = Color(spec.onPrimaryArgb),
    primaryContainer = Color(spec.secondaryArgb).copy(alpha = 0.26f),
    onPrimaryContainer = contrastFor(Color(spec.secondaryArgb)),
    secondary = Color(spec.secondaryArgb),
    onSecondary = contrastFor(Color(spec.secondaryArgb)),
    secondaryContainer = Color(spec.secondaryArgb).copy(alpha = 0.18f),
    tertiary = Color(spec.tertiaryArgb),
    onTertiary = contrastFor(Color(spec.tertiaryArgb)),
    tertiaryContainer = Color(spec.tertiaryArgb).copy(alpha = 0.18f),
    background = Color(spec.backgroundArgb),
    onBackground = Color(spec.onBackgroundArgb),
    surface = Color(spec.surfaceArgb),
    onSurface = Color(spec.onBackgroundArgb),
    surfaceVariant = Color(spec.surfaceArgb).copy(alpha = 0.90f),
    outline = Color(spec.primaryArgb).copy(alpha = 0.58f),
)

private fun highContrastScheme(scheme: ColorScheme): ColorScheme = scheme.copy(
    onBackground = if (luma(scheme.background) > 0.50) Color.Black else Color.White,
    onSurface = if (luma(scheme.surface) > 0.50) Color.Black else Color.White,
    outline = scheme.primary.copy(alpha = 0.95f),
    surfaceVariant = if (luma(scheme.surface) > 0.50) Color(0xFFE5E7EB) else Color(0xFF1F2937),
)

private fun contrastFor(color: Color): Color = if (luma(color) > 0.58) Color.Black else Color.White
private fun luma(color: Color): Float = (0.2126f * color.red) + (0.7152f * color.green) + (0.0722f * color.blue)
