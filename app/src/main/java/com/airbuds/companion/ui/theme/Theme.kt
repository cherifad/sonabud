package com.airbuds.companion.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val BudsShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(26.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

/**
 * Sonabud theme.
 *
 * Light is the reference design (warm bone canvas); dark is a warm charcoal
 * variant rather than an OLED black. Material 3 dynamic colour is deliberately
 * not used: the amber brand accent is the identity.
 */
@Composable
fun BudsTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) SchemeDark else SchemeLight,
        typography = BudsTypography,
        shapes = BudsShapes,
        content = content,
    )
}
