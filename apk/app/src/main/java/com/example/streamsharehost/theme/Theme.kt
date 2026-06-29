package com.example.streamsharehost.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val DarkColorScheme = darkColorScheme(
    primary = PrimaryNeon,
    onPrimary = TextPrimary,
    primaryContainer = PrimaryNeonLight,
    onPrimaryContainer = TextPrimary,
    secondary = SecondaryTeal,
    onSecondary = TextPrimary,
    secondaryContainer = SecondaryTeal.copy(alpha = 0.15f),
    onSecondaryContainer = SecondaryTeal,
    tertiary = AccentEmerald,
    onTertiary = TextPrimary,
    background = DarkBackground,
    onBackground = TextPrimary,
    surface = DarkSurface,
    onSurface = TextPrimary,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = TextSecondary,
    error = ErrorRed,
    onError = TextPrimary,
    outline = CardBorder,
    outlineVariant = CardBorder.copy(alpha = 0.5f)
)

@Composable
fun StreamShareHostTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = DarkColorScheme,
        typography = Typography,
        content = content
    )
}
