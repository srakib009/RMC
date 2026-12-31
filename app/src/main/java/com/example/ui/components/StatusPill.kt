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
import com.example.ui.theme.LocalVoxSipColors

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
        animationSpec = tween(220),
        label = "sip_dot_color"
    )

    val pulse = rememberInfiniteTransition(label = "sip_pulse")
    val pulseAlpha by pulse.animateFloat(
        initialValue = 1f,
        targetValue = if (status.state == RegistrationState.REGISTERING) 0.4f else 1f,
        animationSpec = infiniteRepeatable(tween(700), RepeatMode.Reverse),
        label = "sip_pulse_alpha"
    )

    val statusText = when (status.state) {
        RegistrationState.REGISTERED -> status.accountLabel.ifBlank {
            stringResource(R.string.status_registered)
        }
        RegistrationState.REGISTERING -> stringResource(R.string.status_registering)
        RegistrationState.UNREGISTERING -> "Disconnecting…"
        RegistrationState.ERROR -> stringResource(R.string.status_error)
        RegistrationState.OFFLINE -> status.accountLabel.ifBlank { "Offline" }
    }

    val balanceIconTint = when {
        amarIpBalance.isLoggedIn && !amarIpBalance.balanceText.isNullOrBlank() -> semantic.signalGreen
        amarIpBalance.isRefreshing -> semantic.signalGreen
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Simple account status chip
        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.CenterStart
        ) {
            Surface(
                onClick = onOpenAccountLogin,
                shape = RoundedCornerShape(14.dp),
                color = semantic.glassSurface,
                border = BorderStroke(0.6.dp, semantic.cardBorder),
                modifier = Modifier
                    .heightIn(min = 36.dp)
                    .testTag("status_pill_button")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .alpha(pulseAlpha)
                            .clip(CircleShape)
                            .background(dotColor)
                    )
                    Spacer(modifier = Modifier.width(7.dp))
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        color = when (status.state) {
                            RegistrationState.REGISTERED -> MaterialTheme.colorScheme.onSurface
                            RegistrationState.ERROR -> semantic.signalRed
                            else -> MaterialTheme.colorScheme.onSurface
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Simple balance chip
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = semantic.glassSurface,
            border = BorderStroke(0.6.dp, semantic.cardBorder),
            modifier = Modifier
                .heightIn(min = 36.dp)
                .clip(RoundedCornerShape(14.dp))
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
                modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (amarIpBalance.isRefreshing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 2.dp,
                        color = semantic.signalGreen
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.AccountBalanceWallet,
                        contentDescription = null,
                        tint = balanceIconTint,
                        modifier = Modifier.size(15.dp)
                    )
                }
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = amarIpBalance.displayPillText,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontFeatureSettings = "tnum"
                    ),
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1
                )
            }
        }

        // Clean console icon button
        IconButton(
            onClick = onOpenConsole,
            modifier = Modifier
                .size(40.dp)
                .testTag("open_sip_console_button")
        ) {
            Icon(
                imageVector = Icons.Rounded.Terminal,
                contentDescription = "SIP protocol logs",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
fun MicrophonePermissionBanner(
    onRequestPermission: () -> Unit,
    modifier: Modifier = Modifier
) {
    val semantic = LocalVoxSipColors.current
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(0.8.dp, semantic.cardBorder),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Mic,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.permission_mic_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = stringResource(R.string.permission_mic_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.width(10.dp))
            Button(
                onClick = onRequestPermission,
                shape = CircleShape,
                modifier = Modifier.testTag("grant_mic_button")
            ) {
                Text(stringResource(R.string.permission_grant))
            }
        }
    }
}
