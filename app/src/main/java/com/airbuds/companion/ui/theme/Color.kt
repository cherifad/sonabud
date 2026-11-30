package com.airbuds.companion.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * Warm, light-first palette.
 *
 * Amber is split into two roles: [AmberInk] is dark enough to carry text and
 * button labels, while [Amber] is the vivid decorative accent used for fills,
 * dots and glows. Pure white and pure black are avoided on purpose.
 */
val Amber = Color(0xFFD98324)
val AmberInk = Color(0xFFA85E17)
val AmberSoft = Color(0xFFF6DDBE)
val Espresso = Color(0xFF201B15)
val Bone = Color(0xFFF6F1E8)
val Cream = Color(0xFFFFFCF7)
val Sage = Color(0xFF5F6B57)
val Success = Color(0xFF4E7A4B)
val Brick = Color(0xFFB3412E)

internal val SchemeLight = androidx.compose.material3.lightColorScheme(
    primary = AmberInk,
    onPrimary = Color(0xFFFFF8EE),
    primaryContainer = AmberSoft,
    onPrimaryContainer = Color(0xFF3A2408),
    secondary = Sage,
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE3E8DC),
    onSecondaryContainer = Color(0xFF1E2419),
    tertiary = Amber,
    onTertiary = Color(0xFF2B1A05),
    tertiaryContainer = Color(0xFFFBE7CB),
    onTertiaryContainer = Color(0xFF3A2408),
    background = Bone,
    onBackground = Espresso,
    surface = Cream,
    onSurface = Espresso,
    surfaceVariant = Color(0xFFEDE6DA),
    onSurfaceVariant = Color(0xFF6B6154),
    surfaceContainerLowest = Color(0xFFFFFCF7),
    surfaceContainerLow = Color(0xFFFAF5EC),
    surfaceContainer = Color(0xFFF3ECE0),
    surfaceContainerHigh = Color(0xFFEDE4D5),
    surfaceContainerHighest = Color(0xFFE6DBC9),
    outline = Color(0xFFD8CDBC),
    outlineVariant = Color(0xFFE7DECD),
    error = Brick,
    onError = Color(0xFFFFFFFF),
    inverseSurface = Espresso,
    inverseOnSurface = Bone,
    inversePrimary = Color(0xFFF0A94A),
)

internal val SchemeDark = androidx.compose.material3.darkColorScheme(
    primary = Color(0xFFF0A94A),
    onPrimary = Color(0xFF3A2408),
    primaryContainer = Color(0xFF5A3A12),
    onPrimaryContainer = Color(0xFFFFE0B8),
    secondary = Color(0xFF9BAE90),
    onSecondary = Color(0xFF1E2419),
    secondaryContainer = Color(0xFF37412F),
    onSecondaryContainer = Color(0xFFDCE6D2),
    tertiary = Amber,
    onTertiary = Color(0xFF2B1A05),
    tertiaryContainer = Color(0xFF4A2F10),
    onTertiaryContainer = Color(0xFFFFE0B8),
    background = Color(0xFF15120F),
    onBackground = Color(0xFFF3EDE3),
    surface = Color(0xFF1E1A15),
    onSurface = Color(0xFFF3EDE3),
    surfaceVariant = Color(0xFF2A241D),
    onSurfaceVariant = Color(0xFFB3A897),
    surfaceContainerLowest = Color(0xFF12100D),
    surfaceContainerLow = Color(0xFF1A1712),
    surfaceContainer = Color(0xFF221D17),
    surfaceContainerHigh = Color(0xFF2A241D),
    surfaceContainerHighest = Color(0xFF332C24),
    outline = Color(0xFF4A4238),
    outlineVariant = Color(0xFF3A332A),
    error = Color(0xFFF08A78),
    onError = Color(0xFF3B0905),
    inverseSurface = Color(0xFFF3EDE3),
    inverseOnSurface = Color(0xFF201B15),
    inversePrimary = AmberInk,
)

// Compatibility aliases for the components written before the warm palette.
val AccentBlue = AmberInk
val AccentGreen = Success
val AccentAmber = Amber
val AccentRed = Brick
