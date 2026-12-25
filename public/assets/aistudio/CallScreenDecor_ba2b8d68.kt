package com.example.ui.components

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.example.sip.AudioLevels

/**
 * Always-dark look for the in-call screen, whatever the app theme is.
 * Wrap the whole call screen in this. It also switches the status bar icons to light
 * while the call screen is visible and restores them afterwards.
 */
@Composable
fun CallScreenTheme(content: @Composable () -> Unit) {
    val view = LocalView.current
    DisposableEffect(Unit) {
        val window = view.context.findActivity()?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        val prevStatus = controller?.isAppearanceLightStatusBars
        val prevNav = controller?.isAppearanceLightNavigationBars
        controller?.isAppearanceLightStatusBars = false
        controller?.isAppearanceLightNavigationBars = false
        onDispose {
            if (controller != null && prevStatus != null) controller.isAppearanceLightStatusBars = prevStatus
            if (controller != null && prevNav != null) controller.isAppearanceLightNavigationBars = prevNav
        }
    }
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Color(0xFF8AB4F8),
            onPrimary = Color(0xFF0B1220),
            surface = Color(0xFF0E1A2B),
            onSurface = Color(0xFFE8ECF4),
            surfaceVariant = Color(0xFF1B2638),
            onSurfaceVariant = Color(0xFFA9B3C4),
            background = Color(0xFF0B1220),
            onBackground = Color(0xFFE8ECF4)
        ),
        typography = MaterialTheme.typography,
        shapes = MaterialTheme.shapes,
        content = content
    )
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** Deep navy gradient with a soft glow at the top and gentle waves at the bottom. */
@Composable
fun CallBackground(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF0C1626), Color(0xFF0E1A2B), Color(0xFF09111C))
                )
            )
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val glowCenter = Offset(w * 0.5f, h * 0.10f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0x2E4C7DFF), Color.Transparent),
                    center = glowCenter,
                    radius = w * 0.85f
                ),
                radius = w * 0.85f,
                center = glowCenter
            )
            val wave1 = Path().apply {
                moveTo(0f, h * 0.87f)
                cubicTo(w * 0.25f, h * 0.81f, w * 0.55f, h * 0.94f, w, h * 0.85f)
                lineTo(w, h)
                lineTo(0f, h)
                close()
            }
            drawPath(
                wave1,
                Brush.verticalGradient(
                    colors = listOf(Color(0x2A2A6BC4), Color(0x0A2A6BC4)),
                    startY = h * 0.8f,
                    endY = h
                )
            )
            val wave2 = Path().apply {
                moveTo(0f, h * 0.92f)
                cubicTo(w * 0.30f, h * 0.88f, w * 0.65f, h * 0.99f, w, h * 0.91f)
                lineTo(w, h)
                lineTo(0f, h)
                close()
            }
            drawPath(
                wave2,
                Brush.verticalGradient(
                    colors = listOf(Color(0x1F3FA7C9), Color(0x083FA7C9)),
                    startY = h * 0.85f,
                    endY = h
                )
            )
        }
        content()
    }
}

/**
 * Avatar with a glowing ring. The small equalizers beside it move live:
 * left = the other party's voice, right = my voice.
 */
@Composable
fun CallAvatar(initials: String, modifier: Modifier = Modifier) {
    val speaker = AudioLevels.speaker.collectAsState()
    val mic = AudioLevels.mic.collectAsState()
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        SideEqualizer(speaker, Color(0xFF6EA8FF))
        Box(modifier = Modifier.size(116.dp), contentAlignment = Alignment.Center) {
            Box(
                modifier = Modifier
                    .size(116.dp)
                    .drawBehind {
                        drawCircle(
                            brush = Brush.radialGradient(
                                listOf(Color(0x406EA8FF), Color.Transparent)
                            ),
                            radius = size.minDimension * 0.62f
                        )
                    }
            )
            Box(
                modifier = Modifier
                    .size(96.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.linearGradient(listOf(Color(0xFF2B3C58), Color(0xFF162338)))
                    )
                    .border(
                        width = 3.dp,
                        brush = Brush.linearGradient(listOf(Color(0xFF9CBCE8), Color(0xFF3B5A86))),
                        shape = CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = initials,
                    fontSize = 34.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
            }
        }
        SideEqualizer(mic, Color(0xFF2FD36B))
    }
}

@Composable
private fun SideEqualizer(level: State<Float>, color: Color) {
    val pattern = floatArrayOf(0.45f, 0.8f, 1f, 0.7f, 0.4f)
    Canvas(modifier = Modifier.size(width = 30.dp, height = 48.dp)) {
        val v = level.value.coerceIn(0f, 1f)
        val barW = 3.dp.toPx()
        val gap = (size.width - barW * pattern.size) / (pattern.size - 1)
        pattern.forEachIndexed { i, p ->
            val barH = size.height * p * (0.22f + 0.78f * v)
            drawRoundRect(
                color = color.copy(alpha = 0.35f + 0.6f * v),
                topLeft = Offset(i * (barW + gap), (size.height - barH) / 2f),
                size = Size(barW, barH),
                cornerRadius = CornerRadius(barW / 2f)
            )
        }
    }
}

/** Green timer pill with a clock icon, like "( 00:04 )". */
@Composable
fun CallTimerPill(text: String, modifier: Modifier = Modifier) {
    val green = Color(0xFF34C759)
    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(green.copy(alpha = 0.12f))
            .border(1.dp, green.copy(alpha = 0.45f), CircleShape)
            .padding(horizontal = 16.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = Icons.Rounded.Schedule,
            contentDescription = null,
            tint = green,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = text,
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
            color = green
        )
    }
}
