package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.foundation.shape.RoundedCornerShape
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
import com.example.ui.theme.LocalVoxSipColors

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
    modifier: Modifier = Modifier,
    nameFor: (String) -> String = { it }
) {
    if (calls.isEmpty()) return
    val semantic = LocalVoxSipColors.current
    var showInCallDtmf by remember { mutableStateOf(false) }
    var showAddCallSheet by remember { mutableStateOf(false) }
    var showAudioRoutePicker by remember { mutableStateOf(false) }

    val primaryCall = calls.firstOrNull { it.phase == CallPhase.ACTIVE }
        ?: calls.firstOrNull { it.phase == CallPhase.OUTGOING_DIALING || it.phase == CallPhase.OUTGOING_RINGING }
        ?: calls.first()
    val primaryDisplayName = resolveCallDisplayName(primaryCall, nameFor)

    val incomingWaiting = calls.firstOrNull { it.phase == CallPhase.INCOMING_RINGING && it.callId != primaryCall.callId }
        ?: if (calls.size == 1 && calls.first().phase == CallPhase.INCOMING_RINGING) calls.first() else null

    val hasMultipleLegs = calls.size >= 2
    val canMerge = !isConferenceMode && calls.count { it.phase == CallPhase.ACTIVE || it.phase == CallPhase.ON_HOLD } >= 2

    val pulse = rememberInfiniteTransition(label = "call_pulse")
    val ringScale by pulse.animateFloat(
        initialValue = 1f,
        targetValue = 1.14f,
        animationSpec = infiniteRepeatable(tween(950), RepeatMode.Reverse),
        label = "call_ring_scale"
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 460.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Top call status chips + avatar + caller info
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        val aecTag = if (primaryCall.echoCancellationActive) " · AEC" else ""
                        val nsTag = if (primaryCall.noiseSuppressionActive) " · NS" else ""
                        Text(
                            text = "${primaryCall.codec.name} · ${primaryCall.transport.label}$aecTag$nsTag",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                    if (audioRouteState.activeRoute == AudioOutputRoute.BLUETOOTH) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.BluetoothAudio,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(13.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = audioRouteState.bluetoothDeviceName ?: "Bluetooth",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                    if (isRecording) {
                        Surface(
                            shape = CircleShape,
                            color = semantic.signalRed.copy(alpha = 0.14f)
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
                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                    fontWeight = FontWeight.SemiBold,
                                    color = semantic.signalRed
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(28.dp))

                // Clean tonal avatar with gentle pulse while ringing
                Box(contentAlignment = Alignment.Center) {
                    val isRinging = primaryCall.phase == CallPhase.INCOMING_RINGING ||
                        primaryCall.phase == CallPhase.OUTGOING_RINGING ||
                        primaryCall.phase == CallPhase.OUTGOING_DIALING
                    if (isRinging) {
                        Box(
                            modifier = Modifier
                                .size(116.dp)
                                .scale(ringScale)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f))
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(96.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        if (isConferenceMode) {
                            Icon(
                                imageVector = Icons.Rounded.Groups,
                                contentDescription = "Conference Call",
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(44.dp)
                            )
                        } else {
                            Text(
                                text = avatarInitials(primaryDisplayName),
                                style = MaterialTheme.typography.headlineMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))

                Text(
                    text = if (isConferenceMode) "Conference (${calls.size} active)" else primaryDisplayName,
                    style = MaterialTheme.typography.displayMedium.copy(fontSize = 28.sp),
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = if (isConferenceMode) {
                        calls.joinToString(" · ") { resolveCallDisplayName(it, nameFor) }
                    } else {
                        primaryCall.peerUri
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = when (primaryCall.phase) {
                        CallPhase.ACTIVE -> formatCallTimer(primaryCall.durationSeconds)
                        CallPhase.ON_HOLD -> "On hold · ${formatCallTimer(primaryCall.durationSeconds)}"
                        else -> primaryCall.statusNote
                    },
                    style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
                    color = when (primaryCall.phase) {
                        CallPhase.ACTIVE -> semantic.signalGreen
                        CallPhase.ON_HOLD -> semantic.signalAmber
                        else -> MaterialTheme.colorScheme.primary
                    }
                )
            }

            // Multi-call Switcher / Incoming Call Waiting Card
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (incomingWaiting != null && calls.size > 1) {
                    val waitingDisplayName = resolveCallDisplayName(incomingWaiting, nameFor)
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        border = BorderStroke(1.dp, semantic.signalGreen.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Incoming call waiting",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = semantic.signalGreen
                                )
                                Text(
                                    text = waitingDisplayName,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (waitingDisplayName != incomingWaiting.peerUri) {
                                    Text(
                                        text = incomingWaiting.peerUri,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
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
                            val legDisplayName = resolveCallDisplayName(leg, nameFor)
                            Surface(
                                onClick = { if (!isConferenceMode && leg.isHeld) onSwapToCall(leg.callId) },
                                shape = RoundedCornerShape(16.dp),
                                color = if (!leg.isHeld) MaterialTheme.colorScheme.surfaceContainerHigh else semantic.glassSurface,
                                border = BorderStroke(
                                    0.8.dp,
                                    if (!leg.isHeld) semantic.signalGreen.copy(alpha = 0.5f) else semantic.cardBorder
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = legDisplayName,
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (legDisplayName != leg.peerUri) {
                                            Text(
                                                text = leg.peerUri,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    Text(
                                        text = if (isConferenceMode) "In conference" else if (leg.isHeld) "On hold · Tap to swap" else "Active",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (!leg.isHeld) semantic.signalGreen else semantic.signalAmber
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    IconButton(onClick = { onEndCall(leg.callId) }) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = "Drop $legDisplayName",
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
            AnimatedVisibility(
                visible = showInCallDtmf && !(calls.size == 1 && primaryCall.phase == CallPhase.INCOMING_RINGING),
                enter = fadeIn(tween(200)) + expandVertically(tween(220)),
                exit = fadeOut(tween(150)) + shrinkVertically(tween(180))
            ) {
                InCallDtmfGrid(onSendDtmf = onSendDtmf)
            }

            // Bottom Controls
            if (calls.size == 1 && primaryCall.phase == CallPhase.INCOMING_RINGING) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 28.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Surface(
                            onClick = { onDecline(primaryCall.callId) },
                            shape = CircleShape,
                            color = semantic.signalRed,
                            shadowElevation = 2.dp,
                            modifier = Modifier.size(72.dp).testTag("decline_call_button")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.CallEnd,
                                    contentDescription = stringResource(R.string.action_decline),
                                    tint = Color.White,
                                    modifier = Modifier.size(30.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = stringResource(R.string.action_decline),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Surface(
                            onClick = { onAnswer(primaryCall.callId) },
                            shape = CircleShape,
                            color = semantic.signalGreen,
                            shadowElevation = 2.dp,
                            modifier = Modifier.size(72.dp).testTag("answer_call_button")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Call,
                                    contentDescription = stringResource(R.string.action_answer),
                                    tint = Color.White,
                                    modifier = Modifier.size(30.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = stringResource(R.string.action_answer),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                    }
                }
            } else {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                    modifier = Modifier.padding(bottom = 16.dp)
                ) {
                    if (canMerge) {
                        Button(
                            onClick = onMergeConference,
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            modifier = Modifier.testTag("merge_conference_button")
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.CallMerge, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.action_merge_calls))
                        }
                    }

                    // Row 1: Mute, Keypad, Audio Output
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
                            activeColor = MaterialTheme.colorScheme.primaryContainer,
                            activeIconTint = MaterialTheme.colorScheme.onPrimaryContainer,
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

                    val endInteraction = remember { MutableInteractionSource() }
                    val isEndPressed by endInteraction.collectIsPressedAsState()
                    val endScale by animateFloatAsState(
                        targetValue = if (isEndPressed) 0.94f else 1f,
                        animationSpec = tween(120),
                        label = "end_btn_scale"
                    )

                    Surface(
                        onClick = { if (calls.size > 1) onEndAllCalls() else onEndCall(primaryCall.callId) },
                        shape = CircleShape,
                        color = semantic.signalRed,
                        shadowElevation = 2.dp,
                        interactionSource = endInteraction,
                        modifier = Modifier
                            .size(72.dp)
                            .scale(endScale)
                            .testTag("end_call_button")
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
    activeColor: Color = MaterialTheme.colorScheme.primaryContainer,
    activeIconTint: Color = MaterialTheme.colorScheme.onPrimaryContainer,
    onClick: () -> Unit,
    testTag: String
) {
    val bgColor by animateColorAsState(
        targetValue = if (active) activeColor else MaterialTheme.colorScheme.surfaceVariant,
        animationSpec = tween(200),
        label = "call_ctrl_bg_$testTag"
    )
    val iconColor by animateColorAsState(
        targetValue = if (active) activeIconTint else MaterialTheme.colorScheme.onSurface,
        animationSpec = tween(200),
        label = "call_ctrl_fg_$testTag"
    )

    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Surface(
            onClick = onClick,
            shape = CircleShape,
            color = bgColor,
            modifier = Modifier.size(58.dp).testTag(testTag)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = iconColor,
                    modifier = Modifier.size(24.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
    }
}

@Composable
private fun InCallDtmfGrid(onSendDtmf: (Char) -> Unit) {
    val semantic = LocalVoxSipColors.current
    val rows = listOf(
        listOf('1', '2', '3'),
        listOf('4', '5', '6'),
        listOf('7', '8', '9'),
        listOf('*', '0', '#')
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                row.forEach { ch ->
                    Surface(
                        onClick = { onSendDtmf(ch) },
                        shape = CircleShape,
                        color = semantic.dialpadKeyBg,
                        modifier = Modifier.size(54.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = ch.toString(),
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun resolveCallDisplayName(call: ActiveCallState, nameFor: (String) -> String): String {
    val byUri = nameFor(call.peerUri).takeIf { it != call.peerUri }
    val byDisplay = nameFor(call.peerDisplayName).takeIf { it != call.peerDisplayName }
    return byUri ?: byDisplay ?: call.peerDisplayName.ifBlank { call.peerUri }
}

private fun avatarInitials(name: String): String {
    val parts = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    return when {
        parts.size >= 2 -> "${parts[0].first()}${parts[1].first()}".uppercase()
        parts.size == 1 -> parts[0].take(2).uppercase()
        else -> "?"
    }
}

private fun formatCallTimer(seconds: Long): String {
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    val s = seconds % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}
