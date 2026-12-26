package com.example.test1.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

/**
 * The D6 look is fixed: a dark, gold-lit tabletop. No dynamic color —
 * every device should feel like the same night under the same lamp.
 */
private val D6ColorScheme = darkColorScheme(
    primary = Gold,
    onPrimary = Ink,
    primaryContainer = GoldContainer,
    onPrimaryContainer = GoldBright,
    secondary = ParchmentDark,
    onSecondary = Ink,
    secondaryContainer = ParchmentContainer,
    onSecondaryContainer = Parchment,
    tertiary = MoonBlue,
    onTertiary = CharcoalBlack,
    tertiaryContainer = MoonBlueContainer,
    onTertiaryContainer = MoonBlueText,
    background = CharcoalBlack,
    onBackground = TextWarmWhite,
    surface = Charcoal,
    onSurface = TextWarmWhite,
    surfaceVariant = Slate,
    onSurfaceVariant = TextMuted,
    outline = OutlineGray,
    outlineVariant = OutlineFaint,
    error = ErrorRed,
    onError = CharcoalBlack,
    errorContainer = ErrorContainer,
    onErrorContainer = OnErrorContainer,
    inverseSurface = Parchment,
    inverseOnSurface = Ink,
    inversePrimary = GoldDeep,
)

@Composable
fun Test1Theme(
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = D6ColorScheme,
        typography = Typography,
        content = content,
    )
}