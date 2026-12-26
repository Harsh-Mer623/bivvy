package com.mcplocal.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider

/**
 * Follows the system light/dark setting; both are designed, neither is derived.
 * No dynamic (wallpaper) colour: the orange accent carries meaning (primary
 * action / selection) and must not drift to whatever the user's wallpaper is.
 */
@Composable
fun McpLocalTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    CompositionLocalProvider(
        LocalReducedMotion provides rememberSystemReducedMotion(),
        LocalAppExtras provides if (dark) DarkExtras else LightExtras,
    ) {
        MaterialTheme(
            colorScheme = if (dark) AppDarkColorScheme else AppLightColorScheme,
            typography = AppTypography,
            shapes = AppShapes,
            content = content,
        )
    }
}

/** Convenience accessor: `MaterialTheme.extras.success`. */
val MaterialTheme.extras: AppExtras
    @Composable get() = LocalAppExtras.current
