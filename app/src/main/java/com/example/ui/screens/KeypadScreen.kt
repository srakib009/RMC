package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.rounded.AlternateEmail
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Dialpad
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.sip.RegistrationState
import com.example.sip.SipRegistrationStatus
import com.example.ui.components.GlassCard
import com.example.ui.components.MicrophonePermissionBanner
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalVoxSipColors
import com.example.ui.theme.SpaceGroteskFontFamily

private data class DialKey(val digit: Char, val sub: String)

private val DIAL_KEYS = listOf(
    listOf(DialKey('1', " "), DialKey('2', "ABC"), DialKey('3', "DEF")),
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

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 520.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (!hasMicPermission) {
                MicrophonePermissionBanner(
                    onRequestPermission = onRequestMicPermission,
                    modifier = Modifier.padding(bottom = 12.dp)
                )
            }

            if (!hasAccounts) {
                SipOnboardingCard(
                    onAddAccount = onOpenAccountLogin,
                    modifier = Modifier.padding(bottom = 12.dp)
                )
            }

            // Glass Dial Input Display
            if (isUriMode) {
                GlassCard(elevated = true, modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = dialInput,
                        onValueChange = onDialInputChange,
                        label = { Text("SIP URI or Extension") },
                        placeholder = { Text("e.g. 1002 or alice@sip.linphone.org") },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.titleMedium.copy(
                            fontFamily = JetBrainsMonoFontFamily
                        ),
                        trailingIcon = {
                            IconButton(onClick = onToggleUriMode) {
                                Icon(
                                    imageVector = Icons.Rounded.Dialpad,
                                    contentDescription = "Switch to numeric keypad",
                                    modifier = Modifier.size(22.dp)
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
                            .padding(8.dp)
                            .testTag("sip_uri_input")
                    )
                }
                Spacer(modifier = Modifier.height(18.dp))
            } else {
                GlassCard(
                    elevated = true,
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        IconButton(
                            onClick = onToggleUriMode,
                            modifier = Modifier.testTag("toggle_uri_keyboard_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AlternateEmail,
                                contentDescription = "Enter SIP URI",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp)
                            )
                        }

                        Text(
                            text = dialInput.ifEmpty { "Enter number or SIP" },
                            style = MaterialTheme.typography.displayMedium.copy(
                                fontFamily = SpaceGroteskFontFamily,
                                fontSize = if (dialInput.length > 13) 22.sp else 32.sp
                            ),
                            color = if (dialInput.isEmpty()) {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 6.dp)
                        )

                        Box(modifier = Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                            if (dialInput.isNotEmpty()) {
                                DialBackspaceButton(
                                    onBackspace = onBackspace,
                                    onClear = onClear
                                )
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
            }

            // 3x4 Glass Dialpad
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth()
            ) {
                DIAL_KEYS.forEach { row ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterHorizontally),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        row.forEach { key ->
                            DialPadKeyButton(
                                digit = key.digit,
                                subLabel = key.sub,
                                onClick = { onAppendChar(key.digit) },
                                onLongClick = if (key.digit == '0') {
                                    { onAppendChar('+') }
                                } else null
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(22.dp))

            Button(
                onClick = {
                    if (!isRegistered && !hasAccounts) {
                        onOpenAccountLogin()
                    } else {
                        onCallClick()
                    }
                },
                enabled = (dialInput.isNotBlank() && isRegistered) || !hasAccounts,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = semantic.signalGreen,
                    contentColor = Color.White,
                    disabledContainerColor = semantic.signalGreen.copy(alpha = 0.28f),
                    disabledContentColor = Color.White.copy(alpha = 0.5f)
                ),
                modifier = Modifier
                    .height(62.dp)
                    .widthIn(min = 190.dp)
                    .testTag("call_button")
            ) {
                Icon(
                    imageVector = if (!hasAccounts) Icons.AutoMirrored.Rounded.Login else Icons.Rounded.Call,
                    contentDescription = null,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = when {
                        !hasAccounts -> "Login SIP Account"
                        !isRegistered -> "Offline • Connect SIP"
                        else -> stringResource(R.string.action_call)
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }

            if (hasAccounts && !isRegistered) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Register your SIP line above to place IP calls.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DialPadKeyButton(
    digit: Char,
    subLabel: String,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null
) {
    val semantic = LocalVoxSipColors.current
    Surface(
        shape = CircleShape,
        color = semantic.dialpadKeyBg,
        border = BorderStroke(
            width = 1.dp,
            brush = Brush.linearGradient(listOf(semantic.glassBorderStart, semantic.glassBorderEnd))
        ),
        modifier = Modifier
            .size(76.dp)
            .clip(CircleShape)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .testTag("dial_key_$digit")
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = digit.toString(),
                style = MaterialTheme.typography.headlineMedium.copy(
                    fontFamily = SpaceGroteskFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 28.sp
                ),
                color = MaterialTheme.colorScheme.onSurface
            )
            if (subLabel.isNotEmpty()) {
                Text(
                    text = subLabel,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.sp,
                        letterSpacing = 1.4.sp
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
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
            modifier = Modifier.size(22.dp)
        )
    }
}

@Composable
private fun SipOnboardingCard(
    onAddAccount: () -> Unit,
    modifier: Modifier = Modifier
) {
    val semantic = LocalVoxSipColors.current
    GlassCard(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        elevated = true,
        accentBorderColor = semantic.signalCyan
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Image(
                painter = painterResource(id = R.drawable.img_sip_network_hero_1797502750215),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .matchParentSize()
                    .clip(MaterialTheme.shapes.large)
            )
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(Color(0xE6080E1A), Color(0xCC0C1628), Color(0x99080E1A))
                        )
                    )
            )
            Column(modifier = Modifier.padding(18.dp)) {
                Text(
                    text = "Welcome to RM Caller",
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Standalone VoIP dialer. Sign in with your SIP server credentials—never touches your SIM calls.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFFCBD5E1)
                )
                Spacer(modifier = Modifier.height(12.dp))
                Button(
                    onClick = onAddAccount,
                    modifier = Modifier.testTag("onboarding_login_sip_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Login,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("SIP Account Login")
                }
            }
        }
    }
}
