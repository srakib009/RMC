package com.example.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CallMade
import androidx.compose.material.icons.automirrored.rounded.CallMissed
import androidx.compose.material.icons.automirrored.rounded.CallReceived
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.CallLogEntity
import com.example.data.CallRecordingEntity
import com.example.sip.CallDirection
import com.example.ui.CallHistoryFilter
import com.example.ui.RecordingPlaybackState
import com.example.ui.theme.LocalVoxSipColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun RecentsScreen(
    logs: List<CallLogEntity>,
    recordings: List<CallRecordingEntity>,
    playbackState: RecordingPlaybackState,
    activeFilter: CallHistoryFilter,
    onSelectFilter: (CallHistoryFilter) -> Unit,
    onCallPeer: (String) -> Unit,
    onAddContact: (name: String, uri: String) -> Unit,
    onClearAll: () -> Unit,
    onPlayPauseRecording: (CallRecordingEntity) -> Unit,
    onSeekRecording: (Int) -> Unit,
    onDeleteRecording: (CallRecordingEntity) -> Unit,
    modifier: Modifier = Modifier,
    nameFor: (String) -> String = { it }
) {
    val semantic = LocalVoxSipColors.current
    var selectedSection by remember { mutableIntStateOf(0) } // 0 = Calls, 1 = Recordings

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 600.dp)
                .fillMaxSize()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = if (selectedSection == 0) "Recents" else "Recordings",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onBackground
                )
                if (selectedSection == 0 && logs.isNotEmpty()) {
                    IconButton(
                        onClick = onClearAll,
                        modifier = Modifier.testTag("clear_recents_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteSweep,
                            contentDescription = "Clear call history",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = selectedSection == 0,
                    onClick = { selectedSection = 0 },
                    shape = SegmentedButtonDefaults.itemShape(0, 2),
                    modifier = Modifier.testTag("recents_tab_calls")
                ) {
                    Text("Calls (${logs.size})")
                }
                SegmentedButton(
                    selected = selectedSection == 1,
                    onClick = { selectedSection = 1 },
                    shape = SegmentedButtonDefaults.itemShape(1, 2),
                    modifier = Modifier.testTag("recents_tab_recordings")
                ) {
                    Text("Recordings (${recordings.size})")
                }
            }

            AnimatedContent(
                targetState = selectedSection,
                transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(150)) },
                label = "recents_section",
                modifier = Modifier.weight(1f)
            ) { section ->
                if (section == 0) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(vertical = 10.dp)
                        ) {
                            items(CallHistoryFilter.entries) { filter ->
                                FilterChip(
                                    selected = activeFilter == filter,
                                    onClick = { onSelectFilter(filter) },
                                    shape = CircleShape,
                                    label = { Text(filter.label) },
                                    modifier = Modifier.testTag("recent_filter_${filter.name.lowercase()}")
                                )
                            }
                        }

                        if (logs.isEmpty()) {
                            EmptyRecentsPlaceholder(
                                icon = Icons.Rounded.History,
                                title = "No recent calls",
                                subtitle = "Your incoming and outgoing SIP calls will appear here."
                            )
                        } else {
                            LazyColumn(
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                contentPadding = PaddingValues(bottom = 24.dp)
                            ) {
                                items(logs, key = { it.id }) { log ->
                                    CallLogItemCard(
                                        log = log,
                                        signalGreen = semantic.signalGreen,
                                        signalRed = semantic.signalRed,
                                        accentBlue = MaterialTheme.colorScheme.primary,
                                        nameFor = nameFor,
                                        onCall = { onCallPeer(log.peerUri) },
                                        onSaveContact = { onAddContact(log.peerName, log.peerUri) }
                                    )
                                }
                            }
                        }
                    }
                } else {
                    Column(modifier = Modifier.fillMaxSize()) {
                        Spacer(modifier = Modifier.height(12.dp))
                        if (recordings.isEmpty()) {
                            EmptyRecentsPlaceholder(
                                icon = Icons.Rounded.GraphicEq,
                                title = "No recordings yet",
                                subtitle = "Tap Record during a call to save audio locally on your phone."
                            )
                        } else {
                            LazyColumn(
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                contentPadding = PaddingValues(bottom = 24.dp)
                            ) {
                                items(recordings, key = { it.id }) { rec ->
                                    val isCurrent = playbackState.playingId == rec.id
                                    RecordingItemCard(
                                        recording = rec,
                                        isPlayingThis = isCurrent && playbackState.isPlaying,
                                        isActiveTrack = isCurrent,
                                        positionMs = if (isCurrent) playbackState.positionMs else 0,
                                        durationMs = if (isCurrent && playbackState.durationMs > 0) {
                                            playbackState.durationMs
                                        } else {
                                            (rec.durationSeconds * 1000).toInt().coerceAtLeast(1)
                                        },
                                        nameFor = nameFor,
                                        onPlayPause = { onPlayPauseRecording(rec) },
                                        onSeek = onSeekRecording,
                                        onDelete = { onDeleteRecording(rec) }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyRecentsPlaceholder(
    icon: ImageVector,
    title: String,
    subtitle: String
) {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(32.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(30.dp)
                )
            }
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun CallLogItemCard(
    log: CallLogEntity,
    signalGreen: Color,
    signalRed: Color,
    accentBlue: Color,
    nameFor: (String) -> String,
    onCall: () -> Unit,
    onSaveContact: () -> Unit
) {
    val semantic = LocalVoxSipColors.current
    val resolvedFromUri = nameFor(log.peerUri).takeIf { it != log.peerUri }
    val resolvedFromName = nameFor(log.peerName).takeIf { it != log.peerName }
    val savedName = resolvedFromUri ?: resolvedFromName
    val hasSavedContact = savedName != null
    val titleText = savedName ?: log.peerName.ifBlank { log.peerUri }

    val isOutgoing = log.direction == CallDirection.OUTGOING.name
    val icon = when {
        log.isMissed -> Icons.AutoMirrored.Rounded.CallMissed
        isOutgoing -> Icons.AutoMirrored.Rounded.CallMade
        else -> Icons.AutoMirrored.Rounded.CallReceived
    }
    val iconTint = when {
        log.isMissed -> signalRed
        isOutgoing -> accentBlue
        else -> signalGreen
    }

    Surface(
        onClick = onCall,
        shape = RoundedCornerShape(18.dp),
        color = semantic.glassSurface,
        border = BorderStroke(0.6.dp, semantic.cardBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(iconTint.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = if (log.isMissed) "Missed call" else if (isOutgoing) "Outgoing call" else "Incoming call",
                    tint = iconTint,
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = titleText,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (log.isMissed) signalRed else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = log.peerUri,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = buildString {
                        append(formatTimestamp(log.timestampMs))
                        if (log.durationSeconds > 0) {
                            append(" · ")
                            append(formatDuration(log.durationSeconds))
                        }
                        if (log.statusCode != null) {
                            append(" · SIP ${log.statusCode}")
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (!hasSavedContact) {
                IconButton(onClick = onSaveContact) {
                    Icon(
                        imageVector = Icons.Rounded.PersonAdd,
                        contentDescription = "Save to contacts",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            IconButton(onClick = onCall) {
                Icon(
                    imageVector = Icons.Rounded.Call,
                    contentDescription = "Call $titleText",
                    tint = signalGreen,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

@Composable
private fun RecordingItemCard(
    recording: CallRecordingEntity,
    isPlayingThis: Boolean,
    isActiveTrack: Boolean,
    positionMs: Int,
    durationMs: Int,
    nameFor: (String) -> String,
    onPlayPause: () -> Unit,
    onSeek: (Int) -> Unit,
    onDelete: () -> Unit
) {
    val semantic = LocalVoxSipColors.current
    val resolvedFromUri = nameFor(recording.peerUri).takeIf { it != recording.peerUri }
    val resolvedFromName = nameFor(recording.peerName).takeIf { it != recording.peerName }
    val savedName = resolvedFromUri ?: resolvedFromName
    val titleText = savedName ?: recording.peerName.ifBlank { recording.peerUri }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = if (isActiveTrack) semantic.glassSurfaceElevated else semantic.glassSurface,
        border = BorderStroke(
            if (isActiveTrack) 1.dp else 0.6.dp,
            if (isActiveTrack) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f) else semantic.cardBorder
        ),
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(animationSpec = tween(220))
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onPlayPause,
                    modifier = Modifier.testTag("play_recording_${recording.id}")
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isPlayingThis) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (isPlayingThis) "Pause recording" else "Play recording",
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.width(6.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = titleText,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (savedName != null) {
                        Text(
                            text = recording.peerUri,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = "${formatTimestamp(recording.timestampMs)} · ${formatDuration(recording.durationSeconds)} · ${formatSize(recording.fileSizeBytes)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.testTag("delete_recording_${recording.id}")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Delete recording",
                        tint = semantic.signalRed,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            if (isActiveTrack) {
                Slider(
                    value = positionMs.toFloat().coerceIn(0f, durationMs.toFloat()),
                    onValueChange = { onSeek(it.toInt()) },
                    valueRange = 0f..durationMs.toFloat(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp)
                )
            }
        }
    }
}

private fun formatTimestamp(ms: Long): String =
    SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(ms))

private fun formatDuration(seconds: Long): String {
    val m = seconds / 60
    val s = seconds % 60
    return if (m > 0) "${m}m ${s}s" else "${s}s"
}

private fun formatSize(bytes: Long): String {
    return if (bytes < 1024 * 1024) "${(bytes / 1024).coerceAtLeast(1)} KB"
    else "%.1f MB".format(bytes / (1024f * 1024f))
}
