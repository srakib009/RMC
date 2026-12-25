package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.layout.layout
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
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
import kotlin.math.roundToInt
import com.example.R
import com.example.data.DevicePhoneContact
import com.example.data.SipContactEntity
import com.example.sip.ActiveCallState
import com.example.sip.AudioOutputRoute
import com.example.sip.AudioRouteState
import com.example.sip.CallPhase
import com.example.ui.components.AudioLevelBars
import com.example.ui.components.CallAudioInfoCard
import com.example.ui.components.CallAvatar
import com.example.ui.components.CallBackground
import com.example.ui.components.CallScreenTheme
import com.example.ui.components.CallTimerPill

private enum class CallControlTint { NEUTRAL, BLUE, RED }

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
    val isSingleIncoming = calls.size == 1 && primaryCall.phase == CallPhase.INCOMING_RINGING

    val signalGreen = Color(0xFF34C759)
    val signalAmber = Color(0xFFE3B341)
    val signalRed = Color(0xFFFF5A5F)
    val mutedBlue = Color(0xFF8AB4F8)
    val mutedText = Color(0xFFA9B3C4)

    CallScreenTheme {
        CallBackground(modifier = modifier) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(top = 12.dp, bottom = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 460.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // Top area: optional Bluetooth / REC chips + Avatar + Name + URI + Pill
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(horizontal = 20.dp)
                    ) {
                        val showTopChips = audioRouteState.activeRoute == AudioOutputRoute.BLUETOOTH || isRecording
                        if (showTopChips) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (audioRouteState.activeRoute == AudioOutputRoute.BLUETOOTH) {
                                    Surface(
                                        shape = CircleShape,
                                        color = mutedBlue.copy(alpha = 0.16f),
                                        border = BorderStroke(1.dp, mutedBlue.copy(alpha = 0.35f))
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.BluetoothAudio,
                                                contentDescription = null,
                                                tint = mutedBlue,
                                                modifier = Modifier.size(13.dp)
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(
                                                text = audioRouteState.bluetoothDeviceName ?: "Bluetooth",
                                                style = MaterialTheme.typography.labelSmall,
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
                                        color = signalRed.copy(alpha = 0.16f),
                                        border = BorderStroke(1.dp, signalRed.copy(alpha = 0.4f))
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.FiberManualRecord,
                                                contentDescription = null,
                                                tint = signalRed,
                                                modifier = Modifier.size(10.dp)
                                            )
                                            Spacer(modifier = Modifier.width(5.dp))
                                            Text(
                                                text = "REC ${formatCallTimer(recordingSeconds)}",
                                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                                fontWeight = FontWeight.SemiBold,
                                                color = Color(0xFFFFB4B7)
                                            )
                                        }
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                        } else {
                            Spacer(modifier = Modifier.height(8.dp))
                        }

                        CallAvatar(
                            initials = if (isConferenceMode) "CF" else avatarInitials(primaryDisplayName)
                        )

                        Spacer(modifier = Modifier.height(10.dp))

                        Text(
                            text = if (isConferenceMode) "Conference (${calls.size} active)" else primaryDisplayName,
                            fontSize = 28.sp,
                            fontWeight = FontWeight.Medium,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )

                        Spacer(modifier = Modifier.height(2.dp))

                        Text(
                            text = if (isConferenceMode) {
                                calls.joinToString(" · ") { resolveCallDisplayName(it, nameFor) }
                            } else {
                                primaryCall.peerUri
                            },
                            fontSize = 13.sp,
                            color = mutedText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )

                        Spacer(modifier = Modifier.height(10.dp))

                        when (primaryCall.phase) {
                            CallPhase.ACTIVE -> {
                                CallTimerPill(text = formatCallTimer(primaryCall.durationSeconds))
                            }
                            CallPhase.ON_HOLD -> {
                                StatusPillBadge(
                                    text = "On hold · ${formatCallTimer(primaryCall.durationSeconds)}",
                                    tint = signalAmber
                                )
                            }
                            else -> {
                                StatusPillBadge(
                                    text = primaryCall.statusNote.ifBlank {
                                        when (primaryCall.phase) {
                                            CallPhase.INCOMING_RINGING -> "Incoming call..."
                                            CallPhase.OUTGOING_DIALING -> "Calling..."
                                            CallPhase.OUTGOING_RINGING -> "Ringing..."
                                            else -> ""
                                        }
                                    },
                                    tint = mutedBlue
                                )
                            }
                        }
                    }

                    // Middle area: scrollable only if space is tight; keeps top and bottom fixed
                    BoxWithConstraints(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    ) {
                    // Height left for meters + codec card after the paddings below
                    val cardAreaHeight = maxHeight - 16.dp
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        if (incomingWaiting != null && calls.size > 1) {
                            val waitingDisplayName = resolveCallDisplayName(incomingWaiting, nameFor)
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = Color.White.copy(alpha = 0.08f),
                                border = BorderStroke(1.dp, signalGreen.copy(alpha = 0.45f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 24.dp, vertical = 4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Incoming call waiting",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = signalGreen
                                        )
                                        Text(
                                            text = waitingDisplayName,
                                            style = MaterialTheme.typography.titleMedium,
                                            color = Color.White,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (waitingDisplayName != incomingWaiting.peerUri) {
                                            Text(
                                                text = incomingWaiting.peerUri,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = mutedText,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    IconButton(onClick = { onDecline(incomingWaiting.callId) }) {
                                        Icon(Icons.Rounded.CallEnd, contentDescription = "Decline waiting", tint = signalRed)
                                    }
                                    IconButton(onClick = { onAnswer(incomingWaiting.callId) }) {
                                        Icon(Icons.Rounded.Call, contentDescription = "Hold & Answer", tint = signalGreen)
                                    }
                                }
                            }
                        }

                        if (hasMultipleLegs) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 24.dp, vertical = 4.dp)
                            ) {
                                calls.filter { it.phase != CallPhase.INCOMING_RINGING }.forEach { leg ->
                                    val legDisplayName = resolveCallDisplayName(leg, nameFor)
                                    Surface(
                                        onClick = { if (!isConferenceMode && leg.isHeld) onSwapToCall(leg.callId) },
                                        shape = RoundedCornerShape(16.dp),
                                        color = if (!leg.isHeld) Color.White.copy(alpha = 0.10f) else Color.White.copy(alpha = 0.05f),
                                        border = BorderStroke(
                                            0.8.dp,
                                            if (!leg.isHeld) signalGreen.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.10f)
                                        ),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = legDisplayName,
                                                    style = MaterialTheme.typography.labelLarge,
                                                    color = Color.White,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                if (legDisplayName != leg.peerUri) {
                                                    Text(
                                                        text = leg.peerUri,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = mutedText,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                            }
                                            Text(
                                                text = if (isConferenceMode) "In conference" else if (leg.isHeld) "On hold · Tap to swap" else "Active",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (!leg.isHeld) signalGreen else signalAmber
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            IconButton(onClick = { onEndCall(leg.callId) }) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Close,
                                                    contentDescription = "Drop $legDisplayName",
                                                    tint = signalRed,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Active call live meters + audio info card (hidden while dialing, ringing, on hold, or DTMF)
                        AnimatedVisibility(
                            visible = primaryCall.phase == CallPhase.ACTIVE && !showInCallDtmf,
                            enter = fadeIn(tween(240)) + slideInVertically(tween(240)) { it / 8 },
                            exit = fadeOut(tween(160)) + shrinkVertically(tween(180))
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp)
                                    .shrinkToFit(cardAreaHeight),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                AudioLevelBars(Modifier.padding(horizontal = 24.dp))
                                Spacer(modifier = Modifier.height(8.dp))
                                CallAudioInfoCard(
                                    codec = primaryCall.codec.name,
                                    transport = primaryCall.transport.label,
                                    echoCancel = primaryCall.echoCancellationActive,
                                    noiseCancel = primaryCall.noiseSuppressionActive,
                                    modifier = Modifier.padding(horizontal = 24.dp)
                                )
                            }
                        }

                        // Optional In-Call DTMF Pad
                        AnimatedVisibility(
                            visible = showInCallDtmf && !isSingleIncoming,
                            enter = fadeIn(tween(200)) + expandVertically(tween(220)),
                            exit = fadeOut(tween(150)) + shrinkVertically(tween(180))
                        ) {
                            InCallDtmfGrid(onSendDtmf = onSendDtmf)
                        }
                    }
                    }

                    // Bottom Controls: fixed at bottom
                    if (isSingleIncoming) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp, vertical = 18.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                RedGlowCallButton(
                                    icon = Icons.Rounded.CallEnd,
                                    contentDescription = stringResource(R.string.action_decline),
                                    onClick = { onDecline(primaryCall.callId) },
                                    testTag = "decline_call_button"
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = stringResource(R.string.action_decline),
                                    fontSize = 13.sp,
                                    color = Color(0xFFDDE4F0)
                                )
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                GreenAnswerCallButton(
                                    icon = Icons.Rounded.Call,
                                    contentDescription = stringResource(R.string.action_answer),
                                    onClick = { onAnswer(primaryCall.callId) },
                                    testTag = "answer_call_button"
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = stringResource(R.string.action_answer),
                                    fontSize = 13.sp,
                                    color = Color(0xFFDDE4F0)
                                )
                            }
                        }
                    } else {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp)
                                .padding(bottom = 8.dp)
                        ) {
                            if (canMerge) {
                                Button(
                                    onClick = onMergeConference,
                                    shape = CircleShape,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = mutedBlue.copy(alpha = 0.22f),
                                        contentColor = Color.White
                                    ),
                                    border = BorderStroke(1.dp, mutedBlue.copy(alpha = 0.45f)),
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
                                CallControlGlassButton(
                                    icon = if (primaryCall.isMuted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                                    label = if (primaryCall.isMuted) stringResource(R.string.action_unmute) else stringResource(R.string.action_mute),
                                    active = primaryCall.isMuted,
                                    activeTint = CallControlTint.RED,
                                    onClick = onToggleMute,
                                    testTag = "mute_call_button"
                                )
                                CallControlGlassButton(
                                    icon = Icons.Rounded.Dialpad,
                                    label = stringResource(R.string.action_keypad),
                                    active = showInCallDtmf,
                                    activeTint = CallControlTint.BLUE,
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
                                CallControlGlassButton(
                                    icon = routeIcon,
                                    label = routeLabel,
                                    active = audioRouteState.activeRoute != AudioOutputRoute.EARPIECE,
                                    activeTint = CallControlTint.BLUE,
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
                                    CallControlGlassButton(
                                        icon = Icons.Rounded.SwapCalls,
                                        label = stringResource(R.string.action_swap_calls),
                                        active = false,
                                        activeTint = CallControlTint.BLUE,
                                        onClick = { heldCall?.let { onSwapToCall(it.callId) } },
                                        testTag = "swap_call_button"
                                    )
                                } else {
                                    CallControlGlassButton(
                                        icon = if (primaryCall.isHeld) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                                        label = if (primaryCall.isHeld) stringResource(R.string.action_resume) else stringResource(R.string.action_hold),
                                        active = primaryCall.isHeld,
                                        activeTint = CallControlTint.BLUE,
                                        onClick = { onToggleHold(primaryCall.callId) },
                                        testTag = "hold_call_button"
                                    )
                                }

                                CallControlGlassButton(
                                    icon = if (isRecording) Icons.Rounded.Stop else Icons.Rounded.FiberManualRecord,
                                    label = if (isRecording) stringResource(R.string.action_stop_record) else stringResource(R.string.action_record),
                                    active = isRecording,
                                    activeTint = CallControlTint.RED,
                                    iconTintOverride = if (!isRecording) signalRed else Color.White,
                                    onClick = onToggleRecording,
                                    testTag = "record_call_button"
                                )

                                CallControlGlassButton(
                                    icon = Icons.Rounded.AddIcCall,
                                    label = stringResource(R.string.action_add_call),
                                    active = showAddCallSheet,
                                    activeTint = CallControlTint.BLUE,
                                    onClick = {
                                        onBeginAddCall()
                                        showAddCallSheet = true
                                    },
                                    testTag = "add_call_button"
                                )
                            }

                            Spacer(modifier = Modifier.height(4.dp))

                            RedGlowCallButton(
                                icon = Icons.Rounded.CallEnd,
                                contentDescription = stringResource(R.string.action_end_call),
                                onClick = { if (calls.size > 1) onEndAllCalls() else onEndCall(primaryCall.callId) },
                                testTag = "end_call_button"
                            )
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
    }
}

/** Scales content down (never below 75%) so it fits in [maxHeight] instead of being clipped. */
private fun Modifier.shrinkToFit(maxHeight: Dp): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
    val limit = maxHeight.roundToPx().coerceAtLeast(0)
    val factor = if (placeable.height > limit) {
        (limit.toFloat() / placeable.height).coerceAtLeast(0.75f)
    } else 1f
    layout(placeable.width, (placeable.height * factor).roundToInt()) {
        placeable.placeWithLayer(0, 0) {
            scaleX = factor
            scaleY = factor
            transformOrigin = TransformOrigin(0.5f, 0f)
        }
    }
}

@Composable
private fun StatusPillBadge(
    text: String,
    tint: Color,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(tint.copy(alpha = 0.14f))
            .border(1.dp, tint.copy(alpha = 0.42f), CircleShape)
            .padding(horizontal = 16.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(tint)
        )
        Text(
            text = text,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            color = tint
        )
    }
}

@Composable
private fun CallControlGlassButton(
    icon: ImageVector,
    label: String,
    active: Boolean,
    activeTint: CallControlTint,
    onClick: () -> Unit,
    testTag: String,
    iconTintOverride: Color? = null
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.93f else 1f,
        animationSpec = tween(100),
        label = "call_ctrl_scale_$testTag"
    )

    val fillBrush = when {
        active && activeTint == CallControlTint.RED -> Brush.verticalGradient(
            listOf(Color(0xFF9E333E), Color(0xFF6B1E27))
        )
        active && activeTint == CallControlTint.BLUE -> Brush.verticalGradient(
            listOf(Color(0xFF335B9E), Color(0xFF1F3B6E))
        )
        else -> Brush.verticalGradient(
            listOf(Color(0xFF223049), Color(0xFF17223A))
        )
    }

    val borderColor = when {
        active && activeTint == CallControlTint.RED -> Color(0xFFFF6B6B).copy(alpha = 0.55f)
        active && activeTint == CallControlTint.BLUE -> Color(0xFF6EA8FF).copy(alpha = 0.55f)
        else -> Color.White.copy(alpha = 0.10f)
    }

    val iconColor = iconTintOverride ?: Color.White

    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .size(60.dp)
                .scale(scale)
                .clip(CircleShape)
                .background(fillBrush)
                .border(1.dp, borderColor, CircleShape)
                .clickable(
                    interactionSource = interactionSource,
                    indication = ripple(bounded = true, color = Color.White),
                    onClick = onClick
                )
                .testTag(testTag),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = iconColor,
                modifier = Modifier.size(26.dp)
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = label,
            fontSize = 13.sp,
            color = Color(0xFFDCE3EF),
            maxLines = 1
        )
    }
}

@Composable
private fun RedGlowCallButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    testTag: String
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.93f else 1f,
        animationSpec = tween(100),
        label = "red_call_scale_$testTag"
    )

    Box(
        modifier = Modifier
            .size(76.dp)
            .scale(scale)
            .shadow(
                elevation = 16.dp,
                shape = CircleShape,
                ambientColor = Color(0xFFFF4D4F),
                spotColor = Color(0xFFFF3B3E)
            )
            .clip(CircleShape)
            .background(
                Brush.verticalGradient(listOf(Color(0xFFFF6B6B), Color(0xFFE5383B)))
            )
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(bounded = true, color = Color.White),
                onClick = onClick
            )
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = Color.White,
            modifier = Modifier.size(32.dp)
        )
    }
}

@Composable
private fun GreenAnswerCallButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    testTag: String
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.93f else 1f,
        animationSpec = tween(100),
        label = "green_call_scale_$testTag"
    )

    Box(
        modifier = Modifier
            .size(76.dp)
            .scale(scale)
            .shadow(
                elevation = 16.dp,
                shape = CircleShape,
                ambientColor = Color(0xFF34C759),
                spotColor = Color(0xFF28B44C)
            )
            .clip(CircleShape)
            .background(
                Brush.verticalGradient(listOf(Color(0xFF43D96B), Color(0xFF20A546)))
            )
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(bounded = true, color = Color.White),
                onClick = onClick
            )
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = Color.White,
            modifier = Modifier.size(32.dp)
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
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        rows.forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                row.forEach { ch ->
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.verticalGradient(listOf(Color(0xFF223049), Color(0xFF17223A)))
                            )
                            .border(1.dp, Color.White.copy(alpha = 0.10f), CircleShape)
                            .clickable(onClick = { onSendDtmf(ch) }),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = ch.toString(),
                            style = MaterialTheme.typography.titleLarge,
                            color = Color.White
                        )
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
