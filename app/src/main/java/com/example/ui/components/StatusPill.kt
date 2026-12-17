package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.AmarIpBalanceState
import com.example.sip.RegistrationState
import com.example.sip.SipRegistrationStatus
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalVoxSipColors
import com.example.ui.theme.SpaceGroteskFontFamily

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SipStatusTopBar(
    status: SipRegistrationStatus,
    amarIpBalance: AmarIpBalanceState,
    onOpenAccountLogin: () -> Unit,
    onBalanceClick: () -> Unit,
    onBalanceLongClick: () -> Unit,
    onOpenConsole: () -> Unit,
    modifier: Modifier = Modifier
) {
    val semantic = LocalVoxSipColors.current
    val dotColor by animateColorAsState(
        targetValue = when (status.state) {
            RegistrationState.REGISTERED -> semantic.signalGreen
            RegistrationState.REGISTERING, RegistrationState.UNREGISTERING -> semantic.signalAmber
            RegistrationState.ERROR -> semantic.signalRed
            RegistrationState.OFFLINE -> MaterialTheme.colorScheme.onSurfaceVariant
        },
        label = "sip_dot_color"
    )

    val pulse = rememberInfiniteTransition(label = "sip_pulse")
    val pulseAlpha by pulse.animateFloat(
        initialValue = 1f,
        targetValue = if (status.state == RegistrationState.REGISTERING) 0.35f else 1f,
        animationSpec = infiniteRepeatable(tween(650), RepeatMode.Reverse),
        label = "sip_pulse_alpha"
    )

    val balanceAccent = when {
        amarIpBalance.isLoggedIn && !amarIpBalance.balanceText.isNullOrBlank() -> semantic.signalGreen
        amarIpBalance.isRefreshing -> semantic.signalCyan
        else -> semantic.signalAmber
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        GlassCard(
            onClick = onOpenAccountLogin,
            shape = RoundedCornerShape(50),
            elevated = true,
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .testTag("status_pill_button")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(9.dp)
                        .alpha(pulseAlpha)
                        .clip(CircleShape)
                        .background(dotColor)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontFamily = SpaceGroteskFontFamily,
                                fontWeight = FontWeight.Bold
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1
                        )
                        Text(
                            text = " • ",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = when (status.state) {
                                RegistrationState.REGISTERED -> status.accountLabel.ifBlank {
                                    stringResource(R.string.status_registered)
                                }
                                RegistrationState.REGISTERING -> stringResource(R.string.status_registering)
                                RegistrationState.UNREGISTERING -> "Disconnecting…"
                                RegistrationState.ERROR -> stringResource(R.string.status_error)
                                RegistrationState.OFFLINE -> if (status.accountLabel.isNotBlank()) {
                                    status.accountLabel
                                } else {
                                    "SIP Login"
                                }
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = when (status.state) {
                                RegistrationState.REGISTERED -> semantic.signalGreen
                                RegistrationState.ERROR -> semantic.signalRed
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (status.sipAor.isNotBlank()) {
                        Text(
                            text = if (status.state == RegistrationState.ERROR) status.message else status.sipAor,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = if (status.state == RegistrationState.ERROR) semantic.signalRed else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.width(6.dp))

        Surface(
            shape = RoundedCornerShape(50),
            color = semantic.glassSurfaceElevated,
            border = BorderStroke(
                1.dp,
                Brush.linearGradient(
                    listOf(
                        balanceAccent.copy(alpha = 0.75f),
                        balanceAccent.copy(alpha = 0.25f)
                    )
                )
            ),
            modifier = Modifier
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(50))
                .combinedClickable(
                    onClick = onBalanceClick,
                    onLongClick = onBalanceLongClick
                )
                .semantics {
                    contentDescription = if (amarIpBalance.isLoggedIn) {
                        "AmarIP balance ${amarIpBalance.displayPillText}. Tap to refresh or hold to open portal."
                    } else {
                        "AmarIP login required. Tap to open AmarIP portal."
                    }
                }
                .testTag("amarip_balance_badge")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 11.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (amarIpBalance.isRefreshing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 2.dp,
                        color = balanceAccent
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.AccountBalanceWallet,
                        contentDescription = null,
                        tint = balanceAccent,
                        modifier = Modifier.size(15.dp)
                    )
                }
                Spacer(modifier = Modifier.width(5.dp))
                Text(
                    text = amarIpBalance.displayPillText,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.Bold
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1
                )
            }
        }

        Spacer(modifier = Modifier.width(6.dp))

        GlassCard(
            shape = CircleShape,
            elevated = false,
            modifier = Modifier.size(48.dp)
        ) {
            IconButton(
                onClick = onOpenConsole,
                modifier = Modifier.testTag("open_sip_console_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Terminal,
                    contentDescription = "SIP protocol logs",
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
fun MicrophonePermissionBanner(
    onRequestPermission: () -> Unit,
    modifier: Modifier = Modifier
) {
    val semantic = LocalVoxSipColors.current
    GlassCard(
        modifier = modifier.fillMaxWidth(),
        elevated = true,
        accentBorderColor = semantic.signalAmber
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(semantic.signalAmber.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Mic,
                    contentDescription = null,
                    tint = semantic.signalAmber,
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.permission_mic_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = stringResource(R.string.permission_mic_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Button(
                onClick = onRequestPermission,
                modifier = Modifier.testTag("grant_mic_button")
            ) {
                Text(stringResource(R.string.permission_grant))
            }
        }
    }
}
