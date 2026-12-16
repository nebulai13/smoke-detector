package org.smokedetector.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// The colours of docs/BRAND.md, light and dark, used as the web client uses them (web/src/ui/tokens.css, where the
// contrast is worked out): white text on --air is only 3.3:1, so filled buttons and links use --air-deep in light mode
// (5.3:1); in dark mode --air with --cloud text. A problem is marked neutral (--problem), never red: Dex never shames.

private val Light = lightColorScheme(
    primary = Color(0xFF0B7A5E), // --air-deep: actions and links
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE3F5EF), // --mint-soft
    onPrimaryContainer = Color(0xFF0B7A5E),
    secondary = Color(0xFF12A07C), // --air: progress, the big "+1"
    onSecondary = Color(0xFF1C2A33),
    tertiary = Color(0xFF1C97DC), // --focus, from --sky
    background = Color(0xFFF5FBF9), // --cloud
    onBackground = Color(0xFF1C2A33), // --ink
    surface = Color.White,
    onSurface = Color(0xFF1C2A33),
    surfaceVariant = Color(0xFFEEF2F4), // --notice-bg
    onSurfaceVariant = Color(0xFF4A5A63), // --ink-soft
    outline = Color(0xFF82929D), // --line
    error = Color(0xFF64747F), // --problem: neutral, never red
    onError = Color.White,
    errorContainer = Color(0xFFEEF2F4),
    onErrorContainer = Color(0xFF1C2A33),
).inTheBrandsColours()

private val Dark = darkColorScheme(
    primary = Color(0xFF3DD4AC), // --air
    onPrimary = Color(0xFF0E191E),
    primaryContainer = Color(0xFF173A33), // --mint-soft
    onPrimaryContainer = Color(0xFF7BE6C8),
    secondary = Color(0xFF3DD4AC),
    onSecondary = Color(0xFF0E191E),
    tertiary = Color(0xFF6CC4F2), // --sky
    onTertiary = Color(0xFF0E191E),
    background = Color(0xFF0E191E), // --cloud
    onBackground = Color(0xFFE8F1F0), // --ink
    surface = Color(0xFF15242A),
    onSurface = Color(0xFFE8F1F0),
    surfaceVariant = Color(0xFF1B2D34),
    onSurfaceVariant = Color(0xFFA9BCBF), // --ink-soft
    outline = Color(0xFF606F78), // --line
    error = Color(0xFF7A8A94), // --problem = --neutral-over
    onError = Color(0xFF0E191E),
    errorContainer = Color(0xFF1B2D34),
    onErrorContainer = Color(0xFFE8F1F0),
).inTheBrandsColours()

/**
 * The roles that have no name of their own above, from those that do. Left out, each would get Material's own colour,
 * a shade of purple: dialogs, chosen chips, the track of a progress bar and the edge of a button were
 * (`ThemeTest` finds every role, also one that a later Material adds).
 */
private fun ColorScheme.inTheBrandsColours(): ColorScheme = copy(
    // Chosen chips and the track of a progress bar.
    secondaryContainer = primaryContainer, onSecondaryContainer = onPrimaryContainer,
    tertiaryContainer = surfaceVariant, onTertiaryContainer = onSurface,
    // The edge of a button.
    outlineVariant = outline,
    // Dialogs (containerHigh) are --surface, as on the web; a switch that is off (containerHighest) is --notice-bg.
    surfaceDim = surface, surfaceBright = surface, surfaceContainerLowest = surface, surfaceContainerLow = surface,
    surfaceContainer = surface, surfaceContainerHigh = surface, surfaceContainerHighest = surfaceVariant,
    inverseSurface = onSurface, inverseOnSurface = surface, inversePrimary = primaryContainer,
    primaryFixed = primaryContainer, primaryFixedDim = primaryContainer,
    onPrimaryFixed = onPrimaryContainer, onPrimaryFixedVariant = onPrimaryContainer,
    secondaryFixed = primaryContainer, secondaryFixedDim = primaryContainer,
    onSecondaryFixed = onPrimaryContainer, onSecondaryFixedVariant = onPrimaryContainer,
    tertiaryFixed = surfaceVariant, tertiaryFixedDim = surfaceVariant,
    onTertiaryFixed = onSurface, onTertiaryFixedVariant = onSurface,
)

@Composable
fun SmokeDetectorTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, content = content)
}

/** `--gold` of docs/BRAND.md (XP, levels, badges): the edge of an earned badge, which only adds to its words. */
@Composable
fun gold(): Color = if (isSystemInDarkTheme()) Color(0xFFFFD36E) else Color(0xFFFFC23D)
