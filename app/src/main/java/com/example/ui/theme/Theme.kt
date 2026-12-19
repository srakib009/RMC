package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val DarkColorScheme = darkColorScheme(
    primary = BluePrimaryDark,
    onPrimary = OnBlueDark,
    primaryContainer = BlueContainerDark,
    onPrimaryContainer = OnBlueContainerDark,
    secondary = GreenSecondaryDark,
    onSecondary = OnGreenDark,
    secondaryContainer = GreenContainerDark,
    onSecondaryContainer = OnGreenContainerDark,
    tertiary = IndigoTertiaryDark,
    background = DarkBackground,
    onBackground = Color(0xFFE8EAED),
    surface = DarkSurface,
    onSurface = Color(0xFFE8EAED),
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = Color(0xFF9AA0A6),
    surfaceContainerLow = Color(0xFF18191B),
    surfaceContainer = Color(0xFF1C1D20),
    surfaceContainerHigh = DarkSurfaceContainerHigh,
    surfaceContainerHighest = Color(0xFF35363A),
    outline = DarkOutline,
    outlineVariant = Color(0xFF2C2D30),
    error = ErrorRedDark,
    onError = Color(0xFF601410)
)

private val LightColorScheme = lightColorScheme(
    primary = BluePrimaryLight,
    onPrimary = OnBlueLight,
    primaryContainer = BlueContainerLight,
    onPrimaryContainer = OnBlueContainerLight,
    secondary = GreenSecondaryLight,
    onSecondary = OnGreenLight,
    secondaryContainer = GreenContainerLight,
    onSecondaryContainer = OnGreenContainerLight,
    tertiary = IndigoTertiaryLight,
    background = LightBackground,
    onBackground = Color(0xFF1F1F1F),
    surface = LightSurface,
    onSurface = Color(0xFF1F1F1F),
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = Color(0xFF5F6368),
    surfaceContainerLow = Color(0xFFF8F9FA),
    surfaceContainer = Color(0xFFF3F5F8),
    surfaceContainerHigh = LightSurfaceContainerHigh,
    surfaceContainerHighest = Color(0xFFDDE0E4),
    outline = LightOutline,
    outlineVariant = Color(0xFFE4E7EB),
    error = ErrorRedLight,
    onError = Color.White
)

private val VoxSipShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun VoxSipTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val semanticColors = if (darkTheme) DarkSemanticColors else LightSemanticColors

    CompositionLocalProvider(LocalVoxSipColors provides semanticColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            shapes = VoxSipShapes,
            content = content
        )
    }
}
