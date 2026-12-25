package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.sip.AudioLevels

/**
 * Two thick, glowing voice meters for the call screen:
 * top = the other party's voice, bottom = my voice (microphone).
 */
@Composable
fun AudioLevelBars(
    modifier: Modifier = Modifier,
    otherLabel: String = "Other party",
    myLabel: String = "You"
) {
    val speaker = AudioLevels.speaker.collectAsState()
    val mic = AudioLevels.mic.collectAsState()
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        LevelRow(
            label = otherLabel,
            icon = Icons.AutoMirrored.Rounded.VolumeUp,
            level = speaker,
            from = Color(0xFF6EA8FF),
            to = Color(0xFF4DE1FF)
        )
        LevelRow(
            label = myLabel,
            icon = Icons.Rounded.Mic,
            level = mic,
            from = Color(0xFF2FD36B),
            to = Color(0xFFB6F24A)
        )
    }
}

@Composable
private fun LevelRow(
    label: String,
    icon: ImageVector,
    level: State<Float>,
    from: Color,
    to: Color
) {
    val track = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(from.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = from,
                modifier = Modifier.size(20.dp)
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(5.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(14.dp)
                    .drawBehind {
                        // Level is read while drawing: only this bar redraws, no recomposition.
                        val v = level.value.coerceIn(0f, 1f)
                        val radius = CornerRadius(size.height / 2f)
                        drawRoundRect(color = track, cornerRadius = radius)
                        if (v > 0.02f) {
                            val w = maxOf(size.height, size.width * v)
                            val hot = v > 0.92f
                            val c1 = if (hot) Color(0xFFFFB300) else from
                            val c2 = if (hot) Color(0xFFFF6D00) else to
                            val gx = 2.dp.toPx()
                            val gy = 3.dp.toPx()
                            // soft glow behind the fill
                            drawRoundRect(
                                color = c2.copy(alpha = 0.22f),
                                topLeft = Offset(-gx, -gy),
                                size = Size(w + gx * 2, size.height + gy * 2),
                                cornerRadius = CornerRadius((size.height + gy * 2) / 2f)
                            )
                            drawRoundRect(
                                brush = Brush.horizontalGradient(
                                    colors = listOf(c1, c2),
                                    startX = 0f,
                                    endX = w
                                ),
                                size = Size(w, size.height),
                                cornerRadius = radius
                            )
                        }
                    }
            )
        }
    }
}

/**
 * Card that shows which codec is in use and which voice-cleaning features are active.
 * Pass the values the call screen already has, for example:
 * CallAudioInfoCard(
 *     codec = primaryCall.codec.name,
 *     transport = primaryCall.transport.label,
 *     echoCancel = primaryCall.echoCancellationActive,
 *     noiseCancel = primaryCall.noiseSuppressionActive
 * )
 */
@Composable
fun CallAudioInfoCard(
    codec: String,
    transport: String,
    echoCancel: Boolean,
    noiseCancel: Boolean,
    modifier: Modifier = Modifier,
    voiceBoost: Boolean = true,
    hissFilter: Boolean = true,
    isActive: Boolean = true
) {
    val (title, detail) = codecDetail(codec)
    val onSurface = MaterialTheme.colorScheme.onSurface
    val primary = MaterialTheme.colorScheme.primary
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = onSurface.copy(alpha = 0.06f),
        border = BorderStroke(1.dp, onSurface.copy(alpha = 0.08f))
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(primary.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = null,
                        tint = primary,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = onSurface
                    )
                    Text(
                        text = listOf(codec, detail, transport).filter { it.isNotBlank() }.joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (isActive) ActiveBadge()
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FeaturePill(Icons.Rounded.GraphicEq, "Echo cancel", echoCancel, Modifier.weight(1f))
                FeaturePill(Icons.Rounded.VerifiedUser, "Noise cancel", noiseCancel, Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FeaturePill(Icons.Rounded.Bolt, "Voice boost", voiceBoost, Modifier.weight(1f))
                FeaturePill(Icons.Rounded.BarChart, "Hiss filter", hissFilter, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun ActiveBadge() {
    val green = Color(0xFF34C759)
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(green.copy(alpha = 0.14f))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(green)
        )
        Text(
            text = "Active",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = green
        )
    }
}

@Composable
private fun FeaturePill(icon: ImageVector, text: String, on: Boolean, modifier: Modifier = Modifier) {
    val onSurface = MaterialTheme.colorScheme.onSurface
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(onSurface.copy(alpha = 0.07f))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (on) Color(0xFF34C759) else onSurface.copy(alpha = 0.35f),
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = if (on) onSurface else onSurface.copy(alpha = 0.5f)
        )
    }
}

private fun codecDetail(codec: String): Pair<String, String> = when (codec.uppercase()) {
    "PCMA" -> "G.711 A-law" to "8 kHz"
    "PCMU" -> "G.711 µ-law" to "8 kHz"
    "OPUS" -> "Opus HD" to "Wideband"
    else -> codec to ""
}
