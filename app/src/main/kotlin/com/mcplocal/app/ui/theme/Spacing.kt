package com.mcplocal.app.ui.theme

import androidx.compose.ui.unit.dp

/**
 * The 8-point grid, as one source of truth. Every spacing value in the app
 * should come from here instead of a hand-picked `12.dp`/`14.dp` — the
 * design skill's rule: all spacing divisible by 8 or 4, related elements
 * closer together, unrelated elements further apart by roughly a 2x jump.
 */
object AppSpacing {
    val xs = 4.dp // tight, within a tightly related pair (icon-to-label)
    val sm = 8.dp // related elements (a row's internal gap)
    val md = 16.dp // standard content padding, most common gap
    val lg = 24.dp // between related groups within a card
    val xl = 32.dp // between unrelated sections
    val xxl = 48.dp // major section breaks
}

/** Standard animation durations, so every micro-interaction feels part of the same family. */
object AppMotion {
    const val QUICK_MS = 150
    const val STANDARD_MS = 300
    const val SLOW_MS = 600
}
