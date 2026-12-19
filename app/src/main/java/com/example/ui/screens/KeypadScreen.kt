package com.example.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.rounded.AlternateEmail
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Dialpad
import androidx.compose.material.icons.rounded.PhoneInTalk
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.sip.RegistrationState
import com.example.sip.SipRegistrationStatus
import com.example.ui.components.MicrophonePermissionBanner
import com.example.ui.theme.LocalVoxSipColors

private data class DialKey(val digit: Char, val sub: String)

private val DIAL_KEYS = listOf(
    listOf(DialKey('1', ""), DialKey('2', "ABC"), DialKey('3', "DEF")),
    listOf(DialKey('4', "GHI"), DialKey('5', "JKL"), DialKey('6', "MNO")),
    listOf(DialKey('7', "PQRS"), DialKey('8', "TUV"), DialKey('9', "WXYZ")),
    listOf(DialKey('*', ""), DialKey('0', "+"), DialKey('#', ""))
)

@Composable
fun KeypadScreen(
    dialInput: String,
    isUriMode: Boolean,
    hasAccounts: Boolean,
    registrationStatus: SipRegistrationStatus,
    hasMicPermission: Boolean,
    onRequestMicPermission: () -> Unit,
    onAppendChar: (Char) -> Unit,
    onBackspace: () -> Unit,
    onClear: () -> Unit,
    onDialInputChange: (String) -> Unit,
    onToggleUriMode: () -> Unit,
    onCallClick: () -> Unit,
    onOpenAccountLogin: () -> Unit,
    modifier: Modifier = Modifier
) {
    val semantic = LocalVoxSipColors.current
    val isRegistered = registrationStatus.state == RegistrationState.REGISTERED

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp),
        contentAlignment = Alignment.Center
    ) {
        val bannerOverhead =
            (if (!hasMicPermission) 92.dp else 0.dp) +
                (if (!hasAccounts) 168.dp else 0.dp)
        val hintOverhead = if (hasAccounts && !isRegistered) 26.dp else 0.dp
        val availableForDialer = maxHeight - bannerOverhead - 20.dp
        val dialerChrome = 54.dp + 18.dp + (14.dp * 3) + 20.dp + 66.dp + hintOverhead

        val maxKeyFromHeight = (availableForDialer - dialerChrome) / 4f
        val maxKeyFromWidth = (maxWidth.coerceAtMost(420.dp) - 32.dp) / 3f
        val keySize = minOf(maxKeyFromHeight, maxKeyFromWidth).coerceIn(56.dp, 70.dp)
        val isCompact = keySize < 62.dp
        val rowSpacing = if (isCompact) 11.dp else 14.dp
        val colSpacing = if (isCompact) 14.dp else 16.dp
        val needsScroll = availableForDialer < (keySize * 4 + rowSpacing * 3 + 150.dp)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 420.dp)
                .then(if (needsScroll) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                .padding(vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            AnimatedVisibility(
                visible = !hasMicPermission,
                enter = fadeIn(tween(200)),
                exit = fadeOut(tween(160))
            ) {
                MicrophonePermissionBanner(
                    onRequestPermission = onRequestMicPermission,
                    modifier = Modifier.padding(bottom = 10.dp)
                )
            }

            AnimatedVisibility(
                visible = !hasAccounts,
                enter = fadeIn(tween(200)),
                exit = fadeOut(tween(160))
            ) {
                SipOnboardingCard(
                    onAddAccount = onOpenAccountLogin,
                    modifier = Modifier.padding(bottom = 10.dp)
                )
            }

            // Push the dialer block smoothly into the center-to-lower zone
            if (!needsScroll) {
                Spacer(modifier = Modifier.weight(1f))
            } else {
                Spacer(modifier = Modifier.height(8.dp))
            }

            // Borderless number display with subtle '@' toggle (left) and backspace (right)
            AnimatedContent(
                targetState = isUriMode,
                transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(140)) },
                label = "dial_input_mode"
            ) { uriMode ->
                if (uriMode) {
                    OutlinedTextField(
                        value = dialInput,
                        onValueChange = onDialInputChange,
                        label = { Text("SIP URI or Extension") },
                        placeholder = { Text("e.g. 1002 or alice@sip.linphone.org") },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        textStyle = MaterialTheme.typography.titleMedium,
                        trailingIcon = {
                            IconButton(onClick = onToggleUriMode) {
                                Icon(
                                    imageVector = Icons.Rounded.Dialpad,
                                    contentDescription = "Switch to numeric keypad",
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Uri,
                            imeAction = ImeAction.Go
                        ),
                        keyboardActions = KeyboardActions(onGo = { onCallClick() }),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("sip_uri_input")
                    )
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = onToggleUriMode,
                            modifier = Modifier.testTag("toggle_uri_keyboard_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AlternateEmail,
                                contentDescription = "Enter SIP URI",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                                modifier = Modifier.size(19.dp)
                            )
                        }

                        Text(
                            text = dialInput,
                            style = MaterialTheme.typography.headlineLarge.copy(
                                fontSize = when {
                                    dialInput.length > 15 -> 22.sp
                                    dialInput.length > 11 -> 26.sp
                                    else -> 32.sp
                                },
                                fontWeight = FontWeight.Normal,
                                fontFeatureSettings = "tnum",
                                letterSpacing = 0.5.sp
                            ),
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 4.dp)
                        )

                        Box(
                            modifier = Modifier.size(48.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            androidx.compose.animation.AnimatedVisibility(
                                visible = dialInput.isNotEmpty(),
                                enter = fadeIn(tween(140)),
                                exit = fadeOut(tween(110))
                            ) {
                                DialBackspaceButton(
                                    onBackspace = onBackspace,
                                    onClear = onClear
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(if (isCompact) 12.dp else 18.dp))

            // Compact 3x4 round tonal keypad
            Column(
                verticalArrangement = Arrangement.spacedBy(rowSpacing),
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth()
            ) {
                DIAL_KEYS.forEach { row ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(colSpacing, Alignment.CenterHorizontally),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        row.forEach { key ->
                            DialPadKeyButton(
                                digit = key.digit,
                                subLabel = key.sub,
                                keySize = keySize,
                                onClick = { onAppendChar(key.digit) },
                                onLongClick = if (key.digit == '0') {
                                    { onAppendChar('+') }
                                } else null
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(if (isCompact) 16.dp else 22.dp))

            if (!hasAccounts) {
                Button(
                    onClick = onOpenAccountLogin,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier
                        .height(52.dp)
                        .widthIn(min = 192.dp)
                        .testTag("call_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Login,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Login SIP Account",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            } else {
                val callInteraction = remember { MutableInteractionSource() }
                val isCallPressed by callInteraction.collectIsPressedAsState()
                val callScale by animateFloatAsState(
                    targetValue = if (isCallPressed) 0.95f else 1f,
                    animationSpec = tween(100),
                    label = "call_btn_scale"
                )
                val callEnabled = dialInput.isNotBlank() && isRegistered

                Surface(
                    onClick = onCallClick,
                    enabled = callEnabled,
                    shape = CircleShape,
                    color = if (callEnabled) semantic.signalGreen else semantic.signalGreen.copy(alpha = 0.32f),
                    contentColor = Color.White,
                    shadowElevation = if (callEnabled) 2.dp else 0.dp,
                    interactionSource = callInteraction,
                    modifier = Modifier
                        .size(66.dp)
                        .scale(callScale)
                        .testTag("call_button")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Call,
                            contentDescription = stringResource(R.string.action_call),
                            tint = if (callEnabled) Color.White else Color.White.copy(alpha = 0.65f),
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }

                if (!isRegistered) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Connect your SIP line above to place calls",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            }

            if (!needsScroll) {
                Spacer(modifier = Modifier.weight(0.28f))
            } else {
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DialPadKeyButton(
    digit: Char,
    subLabel: String,
    keySize: Dp,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null
) {
    val semantic = LocalVoxSipColors.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.95f else 1f,
        animationSpec = tween(100),
        label = "dial_key_scale_$digit"
    )
    val digitFontSize = if (keySize < 62.dp) 23.sp else 26.sp

    Box(
        modifier = Modifier
            .size(keySize)
            .scale(scale)
            .clip(CircleShape)
            .background(semantic.dialpadKeyBg)
            .combinedClickable(
                interactionSource = interactionSource,
                indication = ripple(bounded = true),
                onClick = onClick,
                onLongClick = onLongClick
            )
            .testTag("dial_key_$digit"),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = digit.toString(),
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontWeight = FontWeight.Normal,
                    fontSize = digitFontSize,
                    lineHeight = digitFontSize
                ),
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subLabel.ifEmpty { " " },
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.sp,
                    letterSpacing = 1.sp,
                    lineHeight = 11.sp
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DialBackspaceButton(
    onBackspace: () -> Unit,
    onClear: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(bounded = true),
                onClick = onBackspace,
                onLongClick = onClear
            )
            .testTag("dial_backspace_button"),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.Backspace,
            contentDescription = "Backspace (hold to clear)",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun SipOnboardingCard(
    onAddAccount: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
        border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PhoneInTalk,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = "Welcome to RM Caller",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Add your SIP server credentials to make and receive VoIP calls. Your regular SIM calls stay separate.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(10.dp))
            Button(
                onClick = onAddAccount,
                shape = CircleShape,
                modifier = Modifier.testTag("onboarding_login_sip_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Login,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Add SIP Account")
            }
        }
    }
}
