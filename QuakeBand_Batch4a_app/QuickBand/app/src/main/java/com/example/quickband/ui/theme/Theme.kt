package com.example.quickband.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RippleConfiguration
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color

// The app is dark only (Batch 2), so it looks the same whatever the phone setting is.
private val QuickBandColors = darkColorScheme(
    primary = QbRed,
    onPrimary = Color.White,
    primaryContainer = QbRedTint,
    onPrimaryContainer = QbRedText,
    inversePrimary = QbRedText,
    secondary = QbRedText,
    onSecondary = QbBg,
    secondaryContainer = QbRaise,
    onSecondaryContainer = QbInk,
    tertiary = QbRaise,                 // "Responder Login" and other secondary buttons
    onTertiary = QbInk,
    tertiaryContainer = QbRaise,
    onTertiaryContainer = QbInk,
    background = QbBg,
    onBackground = QbInk,
    surface = QbBg,
    onSurface = QbInk,
    surfaceVariant = QbRaise,
    onSurfaceVariant = QbMuted,
    surfaceBright = QbRaise,
    surfaceDim = QbBg,
    surfaceContainerLowest = QbBg,
    surfaceContainerLow = QbSurface,
    surfaceContainer = QbSurface,
    surfaceContainerHigh = QbRaise,
    surfaceContainerHighest = QbRaise,
    surfaceTint = Color.Transparent,
    inverseSurface = QbInk,
    inverseOnSurface = QbBg,
    error = QbRedText,
    onError = QbBg,
    errorContainer = QbRedTint,
    onErrorContainer = QbRedText,
    outline = QbLine,
    outlineVariant = QbLine,
    scrim = Color.Black,
)

private val QuickBandShapes = Shapes(
    extraSmall = RoundedCornerShape(CornerRadius.small),
    small = RoundedCornerShape(CornerRadius.small),
    medium = RoundedCornerShape(CornerRadius.medium),
    large = RoundedCornerShape(CornerRadius.large),
    extraLarge = RoundedCornerShape(CornerRadius.large),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickBandTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = QuickBandColors,
        typography = QuickBandTypography,
        shapes = QuickBandShapes,
    ) {
        CompositionLocalProvider(
            LocalRippleConfiguration provides RippleConfiguration(color = QbRedText),
            content = content,
        )
    }
}
