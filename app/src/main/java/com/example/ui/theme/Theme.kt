package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkColorScheme = darkColorScheme(
    primary = ShieldEmerald,
    onPrimary = Color(0xFF042117),
    primaryContainer = ShieldEmeraldContainerDark,
    onPrimaryContainer = Color(0xFF8EF8CE),
    secondary = ShieldCyan,
    onSecondary = Color(0xFF062030),
    tertiary = ShieldAmber,
    onTertiary = Color(0xFF2B1800),
    error = ShieldCrimson,
    onError = Color.White,
    errorContainer = ShieldCrimsonContainerDark,
    onErrorContainer = Color(0xFFFFDAD6),
    background = ObsidianBg,
    onBackground = Color(0xFFEAF1FA),
    surface = ObsidianSurface,
    onSurface = Color(0xFFEAF1FA),
    surfaceContainer = ObsidianSurface,
    surfaceContainerHigh = ObsidianSurfaceHigh,
    surfaceContainerHighest = ObsidianSurfaceHighest,
    onSurfaceVariant = Color(0xFF9FB0C7),
    outline = ObsidianOutline,
    outlineVariant = Color(0xFF1F2A3E)
)

private val LightColorScheme = lightColorScheme(
    primary = ShieldEmeraldDark,
    onPrimary = Color.White,
    primaryContainer = ShieldEmeraldContainerLight,
    onPrimaryContainer = Color(0xFF003824),
    secondary = Color(0xFF0284C7),
    onSecondary = Color.White,
    tertiary = Color(0xFFD97706),
    onTertiary = Color.White,
    error = Color(0xFFDC2626),
    onError = Color.White,
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF7F1D1D),
    background = SlateLightBg,
    onBackground = InkDark,
    surface = SlateLightSurface,
    onSurface = InkDark,
    surfaceContainer = SlateLightSurface,
    surfaceContainerHigh = SlateLightSurfaceHigh,
    surfaceContainerHighest = Color(0xFFDCE4EF),
    onSurfaceVariant = InkMuted,
    outline = SlateLightOutline,
    outlineVariant = Color(0xFFE2E8F0)
)

@Composable
fun SelfGuardTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = AppTypography,
        content = content
    )
}
