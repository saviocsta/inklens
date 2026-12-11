package com.saviocsta.inklens.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkColorScheme = darkColorScheme(
    primary = InkSkyPrimary,
    onPrimary = InkOnPrimaryDark,
    primaryContainer = InkPrimaryContainerDark,
    onPrimaryContainer = Color(0xFFE0F2FE),
    secondary = InkEmeraldSecondary,
    onSecondary = Color(0xFF042F2E),
    tertiary = InkIndigoTertiary,
    background = InkDarkBg,
    onBackground = Color(0xFFF1F5F9),
    surface = InkDarkSurface,
    onSurface = Color(0xFFF1F5F9),
    surfaceVariant = InkDarkSurfaceVariant,
    onSurfaceVariant = Color(0xFF94A3B8),
    outline = Color(0xFF334155)
)

private val LightColorScheme = lightColorScheme(
    primary = InkSkyPrimaryLight,
    onPrimary = Color.White,
    primaryContainer = InkPrimaryContainerLight,
    onPrimaryContainer = Color(0xFF0C4A6E),
    secondary = InkEmeraldSecondaryLight,
    onSecondary = Color.White,
    tertiary = InkIndigoTertiaryLight,
    background = InkLightBg,
    onBackground = Color(0xFF0F172A),
    surface = InkLightSurface,
    onSurface = Color(0xFF0F172A),
    surfaceVariant = InkLightSurfaceVariant,
    onSurfaceVariant = Color(0xFF475569),
    outline = Color(0xFFCBD5E1)
)

@Composable
fun InkLensTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}
