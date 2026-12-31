package com.example.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

// Clean Material 3 / Google Phone — Dark Neutral Palette (#121212 grey, not blue-black)
val DarkBackground = Color(0xFF111214)
val DarkSurface = Color(0xFF111214)
val DarkSurfaceVariant = Color(0xFF1C1D20)
val DarkSurfaceContainerHigh = Color(0xFF2C2D30)
val DarkOutline = Color(0xFF3C4043)

val BluePrimaryDark = Color(0xFFA8C7FA)
val OnBlueDark = Color(0xFF062E6F)
val BlueContainerDark = Color(0xFF1F3B66)
val OnBlueContainerDark = Color(0xFFD3E3FD)

val GreenSecondaryDark = Color(0xFF81C995)
val OnGreenDark = Color(0xFF073B1A)
val GreenContainerDark = Color(0xFF163D24)
val OnGreenContainerDark = Color(0xFFC4EED0)

val IndigoTertiaryDark = Color(0xFFA8C7FA)
val ErrorRedDark = Color(0xFFF28B82)

// Clean Material 3 / Google Phone — Light Soft Neutral Palette
val LightBackground = Color(0xFFF4F6F8)
val LightSurface = Color(0xFFF4F6F8)
val LightSurfaceVariant = Color(0xFFECEFF3)
val LightSurfaceContainerHigh = Color(0xFFE8ECF0)
val LightOutline = Color(0xFFD5DBE2)

val BluePrimaryLight = Color(0xFF0B57D0)
val OnBlueLight = Color(0xFFFFFFFF)
val BlueContainerLight = Color(0xFFD3E3FD)
val OnBlueContainerLight = Color(0xFF041E49)

val GreenSecondaryLight = Color(0xFF147A5A)
val OnGreenLight = Color(0xFFFFFFFF)
val GreenContainerLight = Color(0xFFD0ECE2)
val OnGreenContainerLight = Color(0xFF0A4A36)

val IndigoTertiaryLight = Color(0xFF0B57D0)
val ErrorRedLight = Color(0xFFD93025)

@Immutable
data class VoxSipSemanticColors(
    val signalGreen: Color,
    val signalAmber: Color,
    val signalRed: Color,
    val signalCyan: Color,
    val cardBorder: Color,
    val dialpadKeyBg: Color,
    val callHeroGradientTop: Color,
    val callHeroGradientBottom: Color,
    val glassSurface: Color,
    val glassSurfaceElevated: Color,
    val glassBorderStart: Color,
    val glassBorderEnd: Color,
    val meshBgTop: Color,
    val meshBgBottom: Color,
    val meshGlowCyan: Color,
    val meshGlowIndigo: Color,
    val dialpadKeySubLabel: Color = Color(0xFF9AA0A6).copy(alpha = 0.72f),
    val isDark: Boolean = true,
    /** Deep forest green used for the primary call action and the active-tab indicator. */
    val accentGreen: Color = Color(0xFF1B6B3A)
)

val DarkSemanticColors = VoxSipSemanticColors(
    signalGreen = Color(0xFF2EA043),
    signalAmber = Color(0xFFE3B341),
    signalRed = Color(0xFFE5484D),
    signalCyan = Color(0xFFA8C7FA),
    cardBorder = Color(0xFF2A2B2F),
    dialpadKeyBg = Color(0xFF1C1D20),
    callHeroGradientTop = Color(0xFF111214),
    callHeroGradientBottom = Color(0xFF111214),
    glassSurface = Color(0xFF1C1D20),
    glassSurfaceElevated = Color(0xFF17181B),
    glassBorderStart = Color(0xFF2A2B2F),
    glassBorderEnd = Color(0xFF2A2B2F),
    meshBgTop = Color(0xFF111214),
    meshBgBottom = Color(0xFF111214),
    meshGlowCyan = Color.Transparent,
    meshGlowIndigo = Color.Transparent,
    dialpadKeySubLabel = Color(0xFF9AA0A6).copy(alpha = 0.72f),
    isDark = true
)

val LightSemanticColors = VoxSipSemanticColors(
    signalGreen = Color(0xFF1E8E3E),
    signalAmber = Color(0xFF9A5700),
    signalRed = Color(0xFFD93025),
    signalCyan = Color(0xFF0B57D0),
    cardBorder = Color(0xFFE1E5EA),
    dialpadKeyBg = Color(0xFFE8ECF0),
    callHeroGradientTop = Color(0xFFF4F6F8),
    callHeroGradientBottom = Color(0xFFF4F6F8),
    glassSurface = Color(0xFFFFFFFF),
    glassSurfaceElevated = Color(0xFFEEF1F5),
    glassBorderStart = Color(0xFFE1E5EA),
    glassBorderEnd = Color(0xFFE1E5EA),
    meshBgTop = Color(0xFFF4F6F8),
    meshBgBottom = Color(0xFFF4F6F8),
    meshGlowCyan = Color.Transparent,
    meshGlowIndigo = Color.Transparent,
    dialpadKeySubLabel = Color(0xFF6B7580),
    isDark = false,
    accentGreen = Color(0xFF1E8E3E)
)

val LocalVoxSipColors = staticCompositionLocalOf { LightSemanticColors }
