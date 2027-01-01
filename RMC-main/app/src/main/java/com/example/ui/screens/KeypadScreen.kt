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
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.rounded.Person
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
import androidx.compose.ui.draw.shadow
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
import com.example.ui.FrequentNumber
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
    modifier: Modifier = Modifier,
    frequentNumbers: List<FrequentNumber> = emptyList(),
    isRedialNumber: Boolean = false
) {
    val semantic = LocalVoxSipColors.current
    val isRegistered = registrationStatus.state == RegistrationState.REGISTERED

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 18.dp),
        contentAlignment = Alignment.TopCenter
    ) {
        val hintOverhead = if (hasAccounts && !isRegistered) 24.dp else 0.dp
        val minTopZone = if (!hasAccounts || !hasMicPermission) 120.dp else 92.dp
        val middleZoneHeight = 72.dp
        val rowSpacing = if (maxHeight < 580.dp) 9.dp else 12.dp
        val colSpacing = if (maxWidth < 350.dp) 14.dp else 20.dp
        val callButtonSize = if (maxHeight < 580.dp) 58.dp else 64.dp
        val bottomChrome = (rowSpacing * 3) + 14.dp + callButtonSize + hintOverhead + 12.dp

        val maxKeyFromHeight = (maxHeight - minTopZone - middleZoneHeight - bottomChrome) / 4f
        val maxKeyFromWidth = (maxWidth.coerceAtMost(420.dp) - (colSpacing * 2) - 8.dp) / 3f
        val keySize = minOf(maxKeyFromHeight, maxKeyFromWidth).coerceIn(50.dp, 68.dp)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 420.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // A) TOP zone: takes all leftover space — "Frequent" section (+ permission/onboarding banners)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(top = 6.dp, bottom = 6.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                AnimatedVisibility(
                    visible = !hasMicPermission,
                    enter = fadeIn(tween(200)),
                    exit = fadeOut(tween(160))
                ) {
                    MicrophonePermissionBanner(onRequestPermission = onRequestMicPermission)
                }

                AnimatedVisibility(
                    visible = !hasAccounts,
                    enter = fadeIn(tween(200)),
                    exit = fadeOut(tween(160))
                ) {
                    SipOnboardingCard(onAddAccount = onOpenAccountLogin)
                }

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Frequent",
                        style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 0.6.sp),
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                        modifier = Modifier.padding(start = 2.dp, top = 2.dp)
                    )

                    if (frequentNumbers.isEmpty()) {
                        Text(
                            text = "Your most called numbers will appear here",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(
                                alpha = if (semantic.isDark) 0.6f else 0.85f
                            ),
                            modifier = Modifier.padding(start = 2.dp, top = 2.dp)
                        )
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            frequentNumbers.take(3).forEachIndexed { index, item ->
                                FrequentNumberCard(
                                    item = item,
                                    onClick = { onDialInputChange(item.number) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("frequent_number_card_$index")
                                )
                            }
                            repeat((3 - frequentNumbers.size).coerceAtLeast(0)) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }

            // B) MIDDLE zone: fixed height borderless number display directly above the keypad
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(middleZoneHeight),
                contentAlignment = Alignment.Center
            ) {
                AnimatedContent(
                    targetState = isUriMode,
                    transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(140)) },
                    label = "dial_input_mode"
                ) { uriMode ->
                    if (uriMode) {
                        OutlinedTextField(
                            value = dialInput,
                            onValueChange = onDialInputChange,
                            placeholder = { Text("SIP URI or extension") },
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
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = onToggleUriMode,
                                modifier = Modifier.testTag("toggle_uri_keyboard_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AlternateEmail,
                                    contentDescription = "Enter SIP URI",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(
                                        alpha = if (semantic.isDark) 0.65f else 0.88f
                                    ),
                                    modifier = Modifier.size(19.dp)
                                )
                            }

                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(horizontal = 4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                if (isRedialNumber && dialInput.isNotEmpty()) {
                                    Text(
                                        text = "LAST DIALED",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 10.sp,
                                            letterSpacing = 1.4.sp
                                        ),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                        modifier = Modifier.testTag("last_dialed_caption")
                                    )
                                }
                                Text(
                                    text = dialInput,
                                    style = MaterialTheme.typography.headlineLarge.copy(
                                        fontSize = when {
                                            dialInput.length > 15 -> 24.sp
                                            dialInput.length > 11 -> 29.sp
                                            else -> 36.sp
                                        },
                                        fontWeight = FontWeight.Normal,
                                        fontFeatureSettings = "tnum",
                                        letterSpacing = 0.6.sp
                                    ),
                                    color = MaterialTheme.colorScheme.onBackground,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.testTag("dial_number_display")
                                )
                            }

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
            }

            Spacer(modifier = Modifier.height(4.dp))

            // C) BOTTOM zone: fixed-size 4x3 keypad + round green call button anchored above nav bar
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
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

                Spacer(modifier = Modifier.height(14.dp))

                if (!hasAccounts) {
                    Button(
                        onClick = onOpenAccountLogin,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = semantic.accentGreen,
                            contentColor = Color.White
                        ),
                        modifier = Modifier
                            .height(50.dp)
                            .widthIn(min = 192.dp)
                            .testTag("call_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Login,
                            contentDescription = null,
                            modifier = Modifier.size(19.dp)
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
                        targetValue = if (isCallPressed) 0.92f else 1f,
                        animationSpec = tween(90),
                        label = "call_btn_scale"
                    )
                    val callEnabled = dialInput.isNotBlank() && isRegistered

                    Surface(
                        onClick = onCallClick,
                        enabled = callEnabled,
                        shape = CircleShape,
                        color = if (callEnabled) semantic.accentGreen else semantic.accentGreen.copy(alpha = 0.30f),
                        contentColor = Color.White,
                        shadowElevation = if (callEnabled) 5.dp else 0.dp,
                        interactionSource = callInteraction,
                        modifier = Modifier
                            .size(callButtonSize)
                            .scale(callScale)
                            .testTag("call_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Call,
                                contentDescription = stringResource(R.string.action_call),
                                tint = if (callEnabled) Color.White else Color.White.copy(alpha = 0.6f),
                                modifier = Modifier.size(27.dp)
                            )
                        }
                    }

                    if (!isRegistered) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Connect your SIP line above to place calls",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FrequentNumberCard(
    item: FrequentNumber,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val semantic = LocalVoxSipColors.current
    val isName = item.title != item.number && item.title.any { it.isLetter() }
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.96f else 1f,
        animationSpec = tween(100),
        label = "freq_card_scale"
    )

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = semantic.glassSurface,
        border = BorderStroke(0.6.dp, semantic.cardBorder),
        interactionSource = interactionSource,
        modifier = modifier.scale(scale)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 9.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(semantic.accentGreen.copy(alpha = 0.28f)),
                contentAlignment = Alignment.Center
            ) {
                if (isName) {
                    Text(
                        text = item.title.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Person,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = item.title,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
            if (isName) {
                Spacer(modifier = Modifier.height(1.dp))
                Text(
                    text = item.number,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.5.sp,
                        fontFeatureSettings = "tnum"
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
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
        targetValue = if (isPressed) 0.93f else 1f,
        animationSpec = tween(80),
        label = "dial_key_scale_$digit"
    )
    val digitFontSize = if (keySize < 56.dp) 22.sp else 26.sp

    Box(
        modifier = Modifier
            .size(keySize)
            .scale(scale)
            .shadow(if (semantic.isDark) 1.dp else 2.dp, CircleShape, clip = false)
            .clip(CircleShape)
            .background(semantic.dialpadKeyBg)
            .border(0.6.dp, semantic.cardBorder, CircleShape)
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
                style = MaterialTheme.typography.titleLarge.copy(
                    fontWeight = FontWeight.Normal,
                    fontSize = digitFontSize,
                    lineHeight = digitFontSize
                ),
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subLabel.ifEmpty { " " },
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 9.sp,
                    letterSpacing = 1.2.sp,
                    lineHeight = 10.sp
                ),
                color = semantic.dialpadKeySubLabel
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
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
        border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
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
