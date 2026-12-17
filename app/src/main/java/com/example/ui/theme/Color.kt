package com.example.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

// Dark Glassmorphism Telecom Palette
val DarkBackground = Color(0xFF060B14)
val DarkSurface = Color(0xFF0D1524)
val DarkSurfaceVariant = Color(0xFF152035)
val DarkSurfaceContainerHigh = Color(0xFF1D2B44)
val DarkOutline = Color(0xFF2C3E5C)

val CyanPrimaryDark = Color(0xFF38BDF8)
val OnCyanDark = Color(0xFF031A26)
val CyanContainerDark = Color(0xFF0C4A6E)
val OnCyanContainerDark = Color(0xFFE0F2FE)

val EmeraldSecondaryDark = Color(0xFF10B981)
val OnEmeraldDark = Color(0xFF022C22)
val EmeraldContainerDark = Color(0xFF064E3B)
val OnEmeraldContainerDark = Color(0xFFD1FAE5)

val IndigoTertiaryDark = Color(0xFF818CF8)
val ErrorCrimsonDark = Color(0xFFEF4444)

// Light Glassmorphism Telecom Palette
val LightBackground = Color(0xFFEEF4FB)
val LightSurface = Color(0xFFF8FBFF)
val LightSurfaceVariant = Color(0xFFE2ECF8)
val LightSurfaceContainerHigh = Color(0xFFD3E1F4)
val LightOutline = Color(0xFFBBD0E8)

val CyanPrimaryLight = Color(0xFF0284C7)
val OnCyanLight = Color(0xFFFFFFFF)
val CyanContainerLight = Color(0xFFE0F2FE)
val OnCyanContainerLight = Color(0xFF0C4A6E)

val EmeraldSecondaryLight = Color(0xFF059669)
val OnEmeraldLight = Color(0xFFFFFFFF)
val EmeraldContainerLight = Color(0xFFD1FAE5)
val OnEmeraldContainerLight = Color(0xFF064E3B)

val IndigoTertiaryLight = Color(0xFF4F46E5)
val ErrorCrimsonLight = Color(0xFFDC2626)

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
    val meshGlowIndigo: Color
)

val DarkSemanticColors = VoxSipSemanticColors(
    signalGreen = Color(0xFF10B981),
    signalAmber = Color(0xFFF59E0B),
    signalRed = Color(0xFFEF4444),
    signalCyan = Color(0xFF38BDF8),
    cardBorder = Color(0x2EFFFFFF),
    dialpadKeyBg = Color(0x1CFFFFFF),
    callHeroGradientTop = Color(0xFF0A1628),
    callHeroGradientBottom = Color(0xFF04070E),
    glassSurface = Color(0x16FFFFFF),
    glassSurfaceElevated = Color(0x24FFFFFF),
    glassBorderStart = Color(0x42FFFFFF),
    glassBorderEnd = Color(0x10FFFFFF),
    meshBgTop = Color(0xFF060B14),
    meshBgBottom = Color(0xFF0B1424),
    meshGlowCyan = Color(0x3038BDF8),
    meshGlowIndigo = Color(0x2A6366F1)
)

val LightSemanticColors = VoxSipSemanticColors(
    signalGreen = Color(0xFF059669),
    signalAmber = Color(0xFFD97706),
    signalRed = Color(0xFFDC2626),
    signalCyan = Color(0xFF0284C7),
    cardBorder = Color(0x99FFFFFF),
    dialpadKeyBg = Color(0xCCFFFFFF),
    callHeroGradientTop = Color(0xFF0B172A),
    callHeroGradientBottom = Color(0xFF132238),
    glassSurface = Color(0xA6FFFFFF),
    glassSurfaceElevated = Color(0xD9FFFFFF),
    glassBorderStart = Color(0xFFFFFFFF),
    glassBorderEnd = Color(0x5594A3B8),
    meshBgTop = Color(0xFFEAF2FC),
    meshBgBottom = Color(0xFFF4F8FF),
    meshGlowCyan = Color(0x3338BDF8),
    meshGlowIndigo = Color(0x24818CF8)
)

val LocalVoxSipColors = staticCompositionLocalOf { DarkSemanticColors }
