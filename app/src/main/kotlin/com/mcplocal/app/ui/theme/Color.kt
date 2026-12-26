package com.mcplocal.app.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/*
 * Palette: black ink on white, and soft white on black at night. There is no accent colour:
 * the thing to act on is marked by ink weight, underline or a filled button, not by hue.
 * The only colours left are the small status words (green, amber, red), so problems stay visible.
 * The launcher icon keeps its own colours.
 *
 * These are the only raw colour values in the app. Screens read roles from
 * MaterialTheme.colorScheme (or AppExtras below).
 */

val AppDarkColorScheme: ColorScheme = darkColorScheme(
    primary = Color(0xFFE6E6E6),
    onPrimary = Color(0xFF0E0E0E),
    primaryContainer = Color(0xFF202020),
    onPrimaryContainer = Color(0xFFE6E6E6),
    secondary = Color(0xFF9C9C9C),
    onSecondary = Color(0xFF0E0E0E),
    secondaryContainer = Color(0xFF202020),
    onSecondaryContainer = Color(0xFFE6E6E6),
    tertiary = Color(0xFFE6C35A),
    onTertiary = Color(0xFF3A2D00),
    tertiaryContainer = Color(0xFF4A3A00),
    onTertiaryContainer = Color(0xFFFFE58F),
    background = Color(0xFF0E0E0E),
    onBackground = Color(0xFFE6E6E6),
    surface = Color(0xFF0E0E0E),
    onSurface = Color(0xFFE6E6E6),
    surfaceVariant = Color(0xFF191919),
    onSurfaceVariant = Color(0xFF9C9C9C),
    surfaceDim = Color(0xFF0A0A0A),
    surfaceBright = Color(0xFF282828),
    surfaceContainerLowest = Color(0xFF0E0E0E),
    surfaceContainerLow = Color(0xFF141414),
    surfaceContainer = Color(0xFF191919),
    surfaceContainerHigh = Color(0xFF202020),
    surfaceContainerHighest = Color(0xFF282828),
    outline = Color(0xFF6E6E6E),
    outlineVariant = Color(0xFF2C2C2C),
    error = Color(0xFFFF7C86),
    onError = Color(0xFF4A0A15),
    errorContainer = Color(0xFF4D1A23),
    onErrorContainer = Color(0xFFFFB3BD),
    inverseSurface = Color(0xFFE6E6E6),
    inverseOnSurface = Color(0xFF0E0E0E),
    inversePrimary = Color(0xFF0E0E0E),
    scrim = Color.Black,
)

val AppLightColorScheme: ColorScheme = lightColorScheme(
    primary = Color(0xFF161616),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFEEEEEE),
    onPrimaryContainer = Color(0xFF161616),
    secondary = Color(0xFF666666),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFEEEEEE),
    onSecondaryContainer = Color(0xFF161616),
    tertiary = Color(0xFF7A5200),
    onTertiary = Color(0xFFFFF8EE),
    tertiaryContainer = Color(0xFFF2DFA8),
    onTertiaryContainer = Color(0xFF2E1F00),
    background = Color(0xFFFFFFFF),
    onBackground = Color(0xFF161616),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF161616),
    surfaceVariant = Color(0xFFF4F4F4),
    onSurfaceVariant = Color(0xFF666666),
    surfaceDim = Color(0xFFE8E8E8),
    surfaceBright = Color(0xFFFFFFFF),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF8F8F8),
    surfaceContainer = Color(0xFFF4F4F4),
    surfaceContainerHigh = Color(0xFFEEEEEE),
    surfaceContainerHighest = Color(0xFFE8E8E8),
    outline = Color(0xFF8A8A8A),
    outlineVariant = Color(0xFFE0E0E0),
    error = Color(0xFFA8122F),
    onError = Color(0xFFFFF8EE),
    errorContainer = Color(0xFFF6D0D5),
    onErrorContainer = Color(0xFF40000F),
    inverseSurface = Color(0xFF161616),
    inverseOnSurface = Color(0xFFFFFFFF),
    inversePrimary = Color(0xFFFFFFFF),
    scrim = Color.Black,
)

/**
 * Meaning-carrying colours that Material's scheme has no slot for. Always pair
 * with an icon or text — colour is never the only signal.
 */
@Immutable
data class AppExtras(
    /** "Connected", "Ready". Green, deliberately not the orange accent: accent == "act here", green == "all good". */
    val success: Color,
    /** Needs attention but isn't broken (reconnecting, large download). */
    val warning: Color,
    /**
     * Darker variants for *text and icons* drawn on the tinted pill/notice fills: the base
     * success/warning/error hues are 3.7-4.4:1 there in light theme, below the 4.5:1 minimum.
     */
    val successText: Color = success,
    val warningText: Color = warning,
    val errorText: Color = Color.Unspecified,
)

val DarkExtras = AppExtras(
    success = Color(0xFF8CCB8F),
    warning = Color(0xFFE6C35A),
    errorText = Color(0xFFFF7C86),
)
val LightExtras = AppExtras(
    success = Color(0xFF2E6B3A),
    warning = Color(0xFF7A5200),
    successText = Color(0xFF2E6B3A),
    warningText = Color(0xFF7A5200),
    errorText = Color(0xFFA8122F),
)

val LocalAppExtras = staticCompositionLocalOf { DarkExtras }
