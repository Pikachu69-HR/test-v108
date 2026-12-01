package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@Immutable
data class ClayPalette(
    val canvas: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val outerShadow: Color,
    val innerHighlight: Color,
    val isDark: Boolean
)

val LocalClayPalette = staticCompositionLocalOf {
    ClayPalette(
        canvas = ClayCanvasLight,
        surface = ClaySurfaceLight,
        surfaceElevated = ClaySurfaceElevated,
        outerShadow = ClayShadowLight,
        innerHighlight = ClayHighlightLight,
        isDark = false
    )
}

private val LightColorScheme = lightColorScheme(
    primary = AuraViolet,
    onPrimary = Color.White,
    primaryContainer = AuraVioletSoft,
    onPrimaryContainer = AuraVioletDark,
    secondary = AuraSakuraAccent,
    onSecondary = Color.White,
    secondaryContainer = AuraSakuraSoft,
    onSecondaryContainer = Color(0xFF7B1E42),
    tertiary = AuraMintAccent,
    onTertiary = Color.White,
    tertiaryContainer = AuraMintSoft,
    onTertiaryContainer = Color(0xFF0E5C42),
    background = ClayCanvasLight,
    onBackground = InkPrimaryLight,
    surface = ClaySurfaceLight,
    onSurface = InkPrimaryLight,
    surfaceVariant = Color(0xFFEBE4F8),
    onSurfaceVariant = InkSecondaryLight,
    outline = Color(0xFFD1C6E6),
    error = ClayError,
    onError = Color.White
)

private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFF9E87FF),
    onPrimary = Color(0xFF1A103D),
    primaryContainer = Color(0xFF392B6B),
    onPrimaryContainer = Color(0xFFE7E0FF),
    secondary = Color(0xFFFF8DB6),
    onSecondary = Color(0xFF3D0A20),
    secondaryContainer = Color(0xFF59253C),
    onSecondaryContainer = Color(0xFFFFD9E5),
    tertiary = Color(0xFF5EE0B2),
    onTertiary = Color(0xFF063827),
    tertiaryContainer = Color(0xFF1A4F3E),
    onTertiaryContainer = Color(0xFFD0FBE9),
    background = ClayCanvasDark,
    onBackground = InkPrimaryDark,
    surface = ClaySurfaceDark,
    onSurface = InkPrimaryDark,
    surfaceVariant = ClaySurfaceElevatedDark,
    onSurfaceVariant = InkSecondaryDark,
    outline = Color(0xFF47406B),
    error = Color(0xFFFF7A94),
    onError = Color(0xFF450A18)
)

val MeoShapes = Shapes(
    small = RoundedCornerShape(16.dp),
    medium = RoundedCornerShape(24.dp),
    large = RoundedCornerShape(30.dp),
    extraLarge = RoundedCornerShape(36.dp)
)

@Composable
fun MeoTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val clayPalette = if (darkTheme) {
        ClayPalette(
            canvas = ClayCanvasDark,
            surface = ClaySurfaceDark,
            surfaceElevated = ClaySurfaceElevatedDark,
            outerShadow = ClayShadowDark,
            innerHighlight = ClayHighlightDark,
            isDark = true
        )
    } else {
        ClayPalette(
            canvas = ClayCanvasLight,
            surface = ClaySurfaceLight,
            surfaceElevated = ClaySurfaceElevated,
            outerShadow = ClayShadowLight,
            innerHighlight = ClayHighlightLight,
            isDark = false
        )
    }

    CompositionLocalProvider(LocalClayPalette provides clayPalette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = MeoTypography,
            shapes = MeoShapes,
            content = content
        )
    }
}
