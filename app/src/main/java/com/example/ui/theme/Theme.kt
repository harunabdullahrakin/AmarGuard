package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.example.data.AppThemeColor

@Composable
fun SelfGuardTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    themeColor: AppThemeColor = AppThemeColor.TANGERINE,
    content: @Composable () -> Unit
) {
    val isBrandWarm = themeColor == AppThemeColor.TANGERINE || themeColor == AppThemeColor.AMBER

    val colorScheme = if (darkTheme) {
        val spec = when (themeColor) {
            AppThemeColor.TANGERINE -> PaletteSpec(
                primary = ShieldTangerineBright,
                onPrimary = Color(0xFF381602),
                container = ShieldTangerineContainerDark,
                onContainer = Color(0xFFFFD8BD),
                secondary = ShieldApricot
            )
            AppThemeColor.EMERALD -> PaletteSpec(
                primary = ShieldEmerald,
                onPrimary = Color(0xFF042117),
                container = ShieldEmeraldContainerDark,
                onContainer = Color(0xFF8EF8CE),
                secondary = ShieldCyan
            )
            AppThemeColor.OCEAN -> PaletteSpec(
                primary = Color(0xFF38BDF8),
                onPrimary = Color(0xFF032338),
                container = Color(0xFF0B3552),
                onContainer = Color(0xFFBAE6FD),
                secondary = ShieldEmerald
            )
            AppThemeColor.VIOLET -> PaletteSpec(
                primary = Color(0xFFA855F7),
                onPrimary = Color(0xFF280547),
                container = Color(0xFF3B1361),
                onContainer = Color(0xFFE9D5FF),
                secondary = ShieldCyan
            )
            AppThemeColor.AMBER -> PaletteSpec(
                primary = Color(0xFFF59E0B),
                onPrimary = Color(0xFF2D1900),
                container = Color(0xFF472A03),
                onContainer = Color(0xFFFDE68A),
                secondary = ShieldTangerineBright
            )
            AppThemeColor.CRIMSON -> PaletteSpec(
                primary = Color(0xFFF43F5E),
                onPrimary = Color(0xFF3A0411),
                container = Color(0xFF540B1C),
                onContainer = Color(0xFFFFCCD5),
                secondary = ShieldAmber
            )
            AppThemeColor.INDIGO -> PaletteSpec(
                primary = Color(0xFF818CF8),
                onPrimary = Color(0xFF101347),
                container = Color(0xFF25296B),
                onContainer = Color(0xFFE0E7FF),
                secondary = ShieldCyan
            )
        }
        darkColorScheme(
            primary = spec.primary,
            onPrimary = spec.onPrimary,
            primaryContainer = spec.container,
            onPrimaryContainer = spec.onContainer,
            secondary = spec.secondary,
            onSecondary = Color(0xFF2D1606),
            tertiary = ShieldAmber,
            onTertiary = Color(0xFF2B1800),
            error = ShieldCrimson,
            onError = Color.White,
            errorContainer = ShieldCrimsonContainerDark,
            onErrorContainer = Color(0xFFFFDAD6),
            background = if (isBrandWarm) EspressoDarkBg else ObsidianBg,
            onBackground = if (isBrandWarm) Color(0xFFFFF1E7) else Color(0xFFEAF1FA),
            surface = if (isBrandWarm) EspressoDarkSurface else ObsidianSurface,
            onSurface = if (isBrandWarm) Color(0xFFFFF1E7) else Color(0xFFEAF1FA),
            surfaceContainer = if (isBrandWarm) EspressoDarkSurface else ObsidianSurface,
            surfaceContainerHigh = if (isBrandWarm) EspressoDarkSurfaceHigh else ObsidianSurfaceHigh,
            surfaceContainerHighest = if (isBrandWarm) EspressoDarkSurfaceHighest else ObsidianSurfaceHighest,
            onSurfaceVariant = if (isBrandWarm) Color(0xFFCBB19E) else Color(0xFF9FB0C7),
            outline = if (isBrandWarm) EspressoDarkOutline else ObsidianOutline,
            outlineVariant = if (isBrandWarm) EspressoDarkOutlineVariant else Color(0xFF1F2A3E)
        )
    } else {
        val spec = when (themeColor) {
            AppThemeColor.TANGERINE -> PaletteSpec(
                primary = ShieldTangerineDeep,
                onPrimary = Color.White,
                container = ShieldTangerineContainerLight,
                onContainer = Color(0xFF4A1B02),
                secondary = Color(0xFFF59E0B)
            )
            AppThemeColor.EMERALD -> PaletteSpec(
                primary = ShieldEmeraldDark,
                onPrimary = Color.White,
                container = ShieldEmeraldContainerLight,
                onContainer = Color(0xFF003824),
                secondary = Color(0xFF0284C7)
            )
            AppThemeColor.OCEAN -> PaletteSpec(
                primary = Color(0xFF0284C7),
                onPrimary = Color.White,
                container = Color(0xFFD6EFFF),
                onContainer = Color(0xFF06324E),
                secondary = ShieldEmeraldDark
            )
            AppThemeColor.VIOLET -> PaletteSpec(
                primary = Color(0xFF7E22CE),
                onPrimary = Color.White,
                container = Color(0xFFF1E2FF),
                onContainer = Color(0xFF360B5B),
                secondary = Color(0xFF0284C7)
            )
            AppThemeColor.AMBER -> PaletteSpec(
                primary = Color(0xFFD97706),
                onPrimary = Color.White,
                container = Color(0xFFFEF3C7),
                onContainer = Color(0xFF451A03),
                secondary = ShieldTangerineDeep
            )
            AppThemeColor.CRIMSON -> PaletteSpec(
                primary = Color(0xFFE11D48),
                onPrimary = Color.White,
                container = Color(0xFFFFE4E6),
                onContainer = Color(0xFF4C0519),
                secondary = Color(0xFFD97706)
            )
            AppThemeColor.INDIGO -> PaletteSpec(
                primary = Color(0xFF4F46E5),
                onPrimary = Color.White,
                container = Color(0xFFE0E7FF),
                onContainer = Color(0xFF1E1B4B),
                secondary = Color(0xFF0284C7)
            )
        }
        lightColorScheme(
            primary = spec.primary,
            onPrimary = Color.White,
            primaryContainer = spec.container,
            onPrimaryContainer = spec.onContainer,
            secondary = spec.secondary,
            onSecondary = Color.White,
            tertiary = Color(0xFFD97706),
            onTertiary = Color.White,
            error = Color(0xFFDC2626),
            onError = Color.White,
            errorContainer = Color(0xFFFEE2E2),
            onErrorContainer = Color(0xFF7F1D1D),
            background = if (isBrandWarm) WarmCreamBg else SlateLightBg,
            onBackground = if (isBrandWarm) EspressoInk else InkDark,
            surface = if (isBrandWarm) WarmCreamSurface else SlateLightSurface,
            onSurface = if (isBrandWarm) EspressoInk else InkDark,
            surfaceContainer = if (isBrandWarm) WarmCreamSurface else SlateLightSurface,
            surfaceContainerHigh = if (isBrandWarm) WarmCreamSurfaceHigh else SlateLightSurfaceHigh,
            surfaceContainerHighest = if (isBrandWarm) WarmCreamSurfaceHighest else Color(0xFFDCE4EF),
            onSurfaceVariant = if (isBrandWarm) EspressoInkMuted else InkMuted,
            outline = if (isBrandWarm) WarmCreamOutline else SlateLightOutline,
            outlineVariant = if (isBrandWarm) WarmCreamOutlineVariant else Color(0xFFE2E8F0)
        )
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = AppTypography,
        content = content
    )
}

private data class PaletteSpec(
    val primary: Color,
    val onPrimary: Color,
    val container: Color,
    val onContainer: Color,
    val secondary: Color
)
