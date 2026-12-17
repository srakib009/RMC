package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CallMerge
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AddIcCall
import androidx.compose.material.icons.rounded.BluetoothAudio
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Dialpad
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhoneInTalk
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.SwapCalls
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.DevicePhoneContact
import com.example.data.SipContactEntity
import com.example.sip.ActiveCallState
import com.example.sip.AudioOutputRoute
import com.example.sip.AudioRouteState
import com.example.sip.CallPhase
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalVoxSipColors
import com.example.ui.theme.SpaceGroteskFontFamily

@Composable
fun ActiveCallOverlay(
    calls: List<ActiveCallState>,
    isConferenceMode: Boolean,
    isRecording: Boolean,
    recordingSeconds: Long,
    audioRouteState: AudioRouteState,
    hasBluetoothPermission: Boolean,
    contacts: List<SipContactEntity>,
    phoneContacts: List<DevicePhoneContact>,
    onAnswer: (String) -> Unit,
    onDecline: (String) -> Unit,
    onEndCall: (String) -> Unit,
    onEndAllCalls: () -> Unit,
    onToggleMute: () -> Unit,
    onSelectAudioRoute: (AudioOutputRoute) -> Unit,
    onRequestBluetoothPermission: () -> Unit,
    onToggleHold: (String) -> Unit,
    onSwapToCall: (String) -> Unit,
    onMergeConference: () -> Unit,
    onToggleRecording: () -> Unit,
    onBeginAddCall: () -> Unit,
    onCancelAddCall: () -> Unit,
    onAddCall: (String) -> Unit,
    onSendDtmf: (Char) -> Unit,
    modifier: Modifier = Modifier
) {
    if (calls.isEmpty()) return
    val semantic = LocalVoxSipColors.current
    var showInCallDtmf by remember { mutableStateOf(false) }
    var showAddCallSheet by remember { mutableStateOf(false) }
    var showAudioRoutePicker by remember { mutableStateOf(false) }

    val primaryCall = calls.firstOrNull { it.phase == CallPhase.ACTIVE }
        ?: calls.firstOrNull { it.phase == CallPhase.OUTGOING_DIALING || it.phase == CallPhase.OUTGOING_RINGING }
        ?: calls.first()

    val incomingWaiting = calls.firstOrNull { it.phase == CallPhase.INCOMING_RINGING && it.callId != primaryCall.callId }
        ?: if (calls.size == 1 && calls.first().phase == CallPhase.INCOMING_RINGING) calls.first() else null

    val hasMultipleLegs = calls.size >= 2
    val canMerge = !isConferenceMode && calls.count { it.phase == CallPhase.ACTIVE || it.phase == CallPhase.ON_HOLD } >= 2

    val pulse = rememberInfiniteTransition(label = "call_pulse")
    val ringScale by pulse.animateFloat(
        initialValue = 1f,
        targetValue = 1.16f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "call_ring_scale"
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(semantic.callHeroGradientTop, semantic.callHeroGradientBottom)
                )
            )
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 480.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Top Telemetry + Audio Optimization + Recording Status
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = CircleShape,
                        color = Color.White.copy(alpha = 0.08f),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f))
                    ) {
                        val aecTag = if (primaryCall.echoCancellationActive) " • AEC" else ""
                        val nsTag = if (primaryCall.noiseSuppressionActive) " • NS" else ""
                        Text(
                            text = "${primaryCall.codec.name} • ${primaryCall.transport.label}$aecTag$nsTag",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = Color(0xFFCBD5E1),
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                    if (audioRouteState.activeRoute == AudioOutputRoute.BLUETOOTH) {
                        Surface(
                            shape = CircleShape,
                            color = semantic.signalCyan.copy(alpha = 0.2f),
                            border = BorderStroke(1.dp, semantic.signalCyan.copy(alpha = 0.7f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.BluetoothAudio,
                                    contentDescription = null,
                                    tint = semantic.signalCyan,
                                    modifier = Modifier.size(12.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = audioRouteState.bluetoothDeviceName ?: "Bluetooth",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                    if (isRecording) {
                        Surface(
                            shape = CircleShape,
                            color = semantic.signalRed.copy(alpha = 0.22f),
                            border = BorderStroke(1.dp, semantic.signalRed)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.FiberManualRecord,
                                    contentDescription = null,
                                    tint = semantic.signalRed,
                                    modifier = Modifier.size(10.dp)
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = "REC ${formatCallTimer(recordingSeconds)}",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = JetBrainsMonoFontFamily,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = Color.White
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(20.dp))

                // Avatar / Conference Badge
                Box(contentAlignment = Alignment.Center) {
                    val isRinging = primaryCall.phase == CallPhase.INCOMING_RINGING ||
                        primaryCall.phase == CallPhase.OUTGOING_RINGING ||
                        primaryCall.phase == CallPhase.OUTGOING_DIALING
                    if (isRinging) {
                        Box(
                            modifier = Modifier
                                .size(110.dp)
                                .scale(ringScale)
                                .clip(CircleShape)
                                .background(semantic.signalCyan.copy(alpha = 0.18f))
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(90.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.linearGradient(listOf(semantic.signalCyan, semantic.signalGreen))
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        if (isConferenceMode) {
                            Icon(
                                imageVector = Icons.Rounded.Groups,
                                contentDescription = "Conference Call",
                                tint = Color.White,
                                modifier = Modifier.size(42.dp)
                            )
                        } else {
                            Text(
                                text = primaryCall.peerDisplayName.take(2).uppercase(),
                                style = MaterialTheme.typography.headlineMedium.copy(fontFamily = SpaceGroteskFontFamily),
                                color = Color.White,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = if (isConferenceMode) "Conference (${calls.size} Active)" else primaryCall.peerDisplayName,
                    style = MaterialTheme.typography.displayMedium.copy(
                        fontFamily = SpaceGroteskFontFamily,
                        fontSize = 28.sp
                    ),
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = if (isConferenceMode) {
                        calls.joinToString(" • ") { it.peerDisplayName }
                    } else {
                        primaryCall.peerUri
                    },
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 12.sp
                    ),
                    color = Color(0xFF94A3B8),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = when (primaryCall.phase) {
                        CallPhase.ACTIVE -> formatCallTimer(primaryCall.durationSeconds)
                        CallPhase.ON_HOLD -> "On Hold • ${formatCallTimer(primaryCall.durationSeconds)}"
                        else -> primaryCall.statusNote
                    },
                    style = MaterialTheme.typography.titleLarge.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = if (primaryCall.phase == CallPhase.ACTIVE) semantic.signalGreen else semantic.signalCyan
                )
            }

            // Multi-call Switcher / Incoming Call Waiting Card
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (incomingWaiting != null && calls.size > 1) {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = Color.White.copy(alpha = 0.12f),
                        border = BorderStroke(1.dp, semantic.signalGreen),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Incoming Call Waiting",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = semantic.signalGreen
                                )
                                Text(
                                    text = incomingWaiting.peerDisplayName,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = Color.White,
                                    maxLines = 1
                                )
                            }
                            IconButton(onClick = { onDecline(incomingWaiting.callId) }) {
                                Icon(Icons.Rounded.CallEnd, contentDescription = "Decline waiting", tint = semantic.signalRed)
                            }
                            IconButton(onClick = { onAnswer(incomingWaiting.callId) }) {
                                Icon(Icons.Rounded.Call, contentDescription = "Hold & Answer", tint = semantic.signalGreen)
                            }
                        }
                    }
                }

                if (hasMultipleLegs) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        calls.filter { it.phase != CallPhase.INCOMING_RINGING }.forEach { leg ->
                            Surface(
                                onClick = { if (!isConferenceMode && leg.isHeld) onSwapToCall(leg.callId) },
                                shape = MaterialTheme.shapes.small,
                                color = if (!leg.isHeld) Color.White.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.06f),
                                border = BorderStroke(
                                    1.dp,
                                    if (!leg.isHeld) semantic.signalGreen.copy(alpha = 0.7f) else Color.White.copy(alpha = 0.15f)
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = leg.peerDisplayName,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = Color.White,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = if (isConferenceMode) "In Conference" else if (leg.isHeld) "On Hold (Tap to Swap)" else "Active",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (!leg.isHeld) semantic.signalGreen else semantic.signalAmber
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    IconButton(onClick = { onEndCall(leg.callId) }) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = "Drop ${leg.peerDisplayName}",
                                            tint = semantic.signalRed,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Optional In-Call DTMF Pad
            AnimatedVisibility(visible = showInCallDtmf && !(calls.size == 1 && primaryCall.phase == CallPhase.INCOMING_RINGING)) {
                InCallDtmfGrid(onSendDtmf = onSendDtmf)
            }

            // Bottom Controls
            if (calls.size == 1 && primaryCall.phase == CallPhase.INCOMING_RINGING) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 24.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Surface(
                            onClick = { onDecline(primaryCall.callId) },
                            shape = CircleShape,
                            color = semantic.signalRed,
                            modifier = Modifier.size(74.dp).testTag("decline_call_button")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.CallEnd, contentDescription = stringResource(R.string.action_decline), tint = Color.White, modifier = Modifier.size(32.dp))
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(stringResource(R.string.action_decline), color = Color.White)
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Surface(
                            onClick = { onAnswer(primaryCall.callId) },
                            shape = CircleShape,
                            color = semantic.signalGreen,
                            modifier = Modifier.size(74.dp).testTag("answer_call_button")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.Call, contentDescription = stringResource(R.string.action_answer), tint = Color.White, modifier = Modifier.size(32.dp))
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(stringResource(R.string.action_answer), color = Color.White)
                    }
                }
            } else {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.padding(bottom = 12.dp)
                ) {
                    if (canMerge) {
                        Button(
                            onClick = onMergeConference,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = semantic.signalCyan,
                                contentColor = Color(0xFF031A26)
                            ),
                            shape = CircleShape,
                            modifier = Modifier.testTag("merge_conference_button")
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.CallMerge, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.action_merge_calls), fontWeight = FontWeight.Bold)
                        }
                    }

                    // Row 1: Mute, Keypad, Audio Output (Earpiece / Speaker / Bluetooth)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        CallControlPill(
                            icon = if (primaryCall.isMuted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                            label = if (primaryCall.isMuted) stringResource(R.string.action_unmute) else stringResource(R.string.action_mute),
                            active = primaryCall.isMuted,
                            onClick = onToggleMute,
                            testTag = "mute_call_button"
                        )
                        CallControlPill(
                            icon = Icons.Rounded.Dialpad,
                            label = stringResource(R.string.action_keypad),
                            active = showInCallDtmf,
                            onClick = { showInCallDtmf = !showInCallDtmf },
                            testTag = "dtmf_toggle_button"
                        )
                        val routeIcon = when (audioRouteState.activeRoute) {
                            AudioOutputRoute.BLUETOOTH -> Icons.Rounded.BluetoothAudio
                            AudioOutputRoute.SPEAKER -> Icons.AutoMirrored.Rounded.VolumeUp
                            AudioOutputRoute.EARPIECE -> Icons.Rounded.PhoneInTalk
                        }
                        val routeLabel = when (audioRouteState.activeRoute) {
                            AudioOutputRoute.BLUETOOTH -> audioRouteState.bluetoothDeviceName?.take(10)
                                ?: stringResource(R.string.action_bluetooth)
                            AudioOutputRoute.SPEAKER -> stringResource(R.string.action_speaker)
                            AudioOutputRoute.EARPIECE -> stringResource(R.string.action_earpiece)
                        }
                        CallControlPill(
                            icon = routeIcon,
                            label = routeLabel,
                            active = audioRouteState.activeRoute != AudioOutputRoute.EARPIECE,
                            activeColor = if (audioRouteState.activeRoute == AudioOutputRoute.BLUETOOTH) semantic.signalCyan else Color.White,
                            activeIconTint = if (audioRouteState.activeRoute == AudioOutputRoute.BLUETOOTH) Color(0xFF031A26) else Color(0xFF0F172A),
                            onClick = { showAudioRoutePicker = true },
                            testTag = "audio_route_button"
                        )
                    }

                    // Row 2: Hold/Swap, Record, Add Call
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        if (hasMultipleLegs && !isConferenceMode) {
                            val heldCall = calls.firstOrNull { it.isHeld }
                            CallControlPill(
                                icon = Icons.Rounded.SwapCalls,
                                label = stringResource(R.string.action_swap_calls),
                                active = false,
                                onClick = { heldCall?.let { onSwapToCall(it.callId) } },
                                testTag = "swap_call_button"
                            )
                        } else {
                            CallControlPill(
                                icon = if (primaryCall.isHeld) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                                label = if (primaryCall.isHeld) stringResource(R.string.action_resume) else stringResource(R.string.action_hold),
                                active = primaryCall.isHeld,
                                onClick = { onToggleHold(primaryCall.callId) },
                                testTag = "hold_call_button"
                            )
                        }

                        CallControlPill(
                            icon = if (isRecording) Icons.Rounded.Stop else Icons.Rounded.FiberManualRecord,
                            label = if (isRecording) stringResource(R.string.action_stop_record) else stringResource(R.string.action_record),
                            active = isRecording,
                            activeColor = semantic.signalRed,
                            activeIconTint = Color.White,
                            onClick = onToggleRecording,
                            testTag = "record_call_button"
                        )

                        CallControlPill(
                            icon = Icons.Rounded.AddIcCall,
                            label = stringResource(R.string.action_add_call),
                            active = showAddCallSheet,
                            onClick = {
                                onBeginAddCall()
                                showAddCallSheet = true
                            },
                            testTag = "add_call_button"
                        )
                    }

                    Surface(
                        onClick = { if (calls.size > 1) onEndAllCalls() else onEndCall(primaryCall.callId) },
                        shape = CircleShape,
                        color = semantic.signalRed,
                        modifier = Modifier.size(68.dp).testTag("end_call_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.CallEnd,
                                contentDescription = stringResource(R.string.action_end_call),
                                tint = Color.White,
                                modifier = Modifier.size(30.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    if (showAudioRoutePicker) {
        AudioOutputPickerDialog(
            audioRouteState = audioRouteState,
            hasBluetoothPermission = hasBluetoothPermission,
            onSelectRoute = onSelectAudioRoute,
            onRequestBluetoothPermission = onRequestBluetoothPermission,
            onDismiss = { showAudioRoutePicker = false }
        )
    }

    if (showAddCallSheet) {
        AddCallSheet(
            sipContacts = contacts,
            phoneContacts = phoneContacts,
            onDismiss = {
                showAddCallSheet = false
                onCancelAddCall()
            },
            onDial = { target ->
                showAddCallSheet = false
                onAddCall(target)
            }
        )
    }
}

@Composable
private fun CallControlPill(
    icon: ImageVector,
    label: String,
    active: Boolean,
    activeColor: Color = Color.White,
    activeIconTint: Color = Color(0xFF0F172A),
    onClick: () -> Unit,
    testTag: String
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Surface(
            onClick = onClick,
            shape = CircleShape,
            color = if (active) activeColor else Color.White.copy(alpha = 0.11f),
            border = BorderStroke(1.dp, if (active) activeColor else Color.White.copy(alpha = 0.18f)),
            modifier = Modifier.size(56.dp).testTag(testTag)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = if (active) activeIconTint else Color.White,
                    modifier = Modifier.size(24.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(5.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = Color(0xFFCBD5E1)
        )
    }
}

@Composable
private fun InCallDtmfGrid(onSendDtmf: (Char) -> Unit) {
    val rows = listOf(
        listOf('1', '2', '3'),
        listOf('4', '5', '6'),
        listOf('7', '8', '9'),
        listOf('*', '0', '#')
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                row.forEach { ch ->
                    Surface(
                        onClick = { onSendDtmf(ch) },
                        shape = CircleShape,
                        color = Color.White.copy(alpha = 0.12f),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.18f)),
                        modifier = Modifier.size(52.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = ch.toString(),
                                style = MaterialTheme.typography.titleLarge.copy(fontFamily = SpaceGroteskFontFamily),
                                color = Color.White
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun formatCallTimer(seconds: Long): String {
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    val s = seconds % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}
