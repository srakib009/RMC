package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.AmarIpBalanceState
import com.example.data.AppThemeMode
import com.example.data.VoxSipSettings
import com.example.sip.RegistrationState
import com.example.sip.SipAccountConfig
import com.example.sip.SipRegistrationStatus
import com.example.ui.components.GlassCard
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalVoxSipColors

@Composable
fun AccountsScreen(
    accounts: List<SipAccountConfig>,
    registrationStatus: SipRegistrationStatus,
    amarIpBalance: AmarIpBalanceState,
    settings: VoxSipSettings,
    onAddAccount: () -> Unit,
    onEditAccount: (SipAccountConfig) -> Unit,
    onActivateAccount: (SipAccountConfig) -> Unit,
    onDisconnectAccount: () -> Unit,
    onDeleteAccount: (Long) -> Unit,
    onOpenSipConsole: () -> Unit,
    onRefreshAmarIpBalance: () -> Unit,
    onOpenAmarIpPortal: () -> Unit,
    onThemeModeChange: (AppThemeMode) -> Unit,
    onDtmfTonesChange: (Boolean) -> Unit,
    onAutoRegisterChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val semantic = LocalVoxSipColors.current

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 600.dp)
                .fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(top = 4.dp, bottom = 28.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "SIP Accounts",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Button(
                        onClick = onAddAccount,
                        modifier = Modifier.testTag("add_account_button")
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Add Line")
                    }
                }
            }

            // Glass SIP Line Hero Card
            item {
                GlassCard(
                    shape = MaterialTheme.shapes.large,
                    elevated = true,
                    accentBorderColor = if (registrationStatus.state == RegistrationState.REGISTERED) semantic.signalGreen else null,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(modifier = Modifier.fillMaxWidth()) {
                        Image(
                            painter = painterResource(id = R.drawable.img_sip_network_hero_1797502750215),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.matchParentSize()
                        )
                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(Color(0xD90A101D), Color(0xF0080D18))
                                    )
                                )
                        )
                        Column(modifier = Modifier.padding(16.dp)) {
                            val badgeColor = when (registrationStatus.state) {
                                RegistrationState.REGISTERED -> semantic.signalGreen
                                RegistrationState.REGISTERING, RegistrationState.UNREGISTERING -> semantic.signalAmber
                                RegistrationState.ERROR -> semantic.signalRed
                                RegistrationState.OFFLINE -> Color(0xFF94A3B8)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(badgeColor)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "RM Caller • ${registrationStatus.state.name}",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = badgeColor
                                )
                                Spacer(modifier = Modifier.weight(1f))
                                if (registrationStatus.expiresRemainingSec > 0 && registrationStatus.state == RegistrationState.REGISTERED) {
                                    Text(
                                        text = "TTL ${registrationStatus.expiresRemainingSec}s",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                        color = Color(0xFF94A3B8)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = registrationStatus.sipAor.ifBlank { "No Active SIP Line" },
                                style = MaterialTheme.typography.titleLarge,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = registrationStatus.message,
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color(0xFFCBD5E1)
                            )
                            if (!registrationStatus.mappedEndpoint.isNullOrBlank()) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "STUN NAT: ${registrationStatus.mappedEndpoint}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                    color = semantic.signalCyan
                                )
                            }
                            Spacer(modifier = Modifier.height(12.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                if (registrationStatus.state == RegistrationState.REGISTERED ||
                                    registrationStatus.state == RegistrationState.REGISTERING
                                ) {
                                    OutlinedButton(
                                        onClick = onDisconnectAccount,
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                                        border = BorderStroke(1.dp, Color(0xFF475569)),
                                        modifier = Modifier.testTag("disconnect_sip_button")
                                    ) {
                                        Icon(Icons.Rounded.LinkOff, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(stringResource(R.string.action_unregister))
                                    }
                                } else if (accounts.isNotEmpty()) {
                                    val target = accounts.firstOrNull { it.isActive } ?: accounts.first()
                                    Button(
                                        onClick = { onActivateAccount(target) },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = semantic.signalGreen,
                                            contentColor = Color.White
                                        ),
                                        modifier = Modifier.testTag("reconnect_sip_button")
                                    ) {
                                        Icon(Icons.Rounded.Link, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Connect ${target.label}")
                                    }
                                }

                                OutlinedButton(
                                    onClick = onOpenSipConsole,
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = semantic.signalCyan),
                                    border = BorderStroke(1.dp, semantic.signalCyan.copy(alpha = 0.5f)),
                                    modifier = Modifier.testTag("accounts_console_button")
                                ) {
                                    Icon(Icons.Rounded.Terminal, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("SIP Trace")
                                }
                            }
                        }
                    }
                }
            }

            // AmarIP Balance & Recharge Card
            item {
                val accentColor = if (amarIpBalance.isLoggedIn && !amarIpBalance.balanceText.isNullOrBlank()) {
                    semantic.signalGreen
                } else {
                    semantic.signalCyan
                }
                GlassCard(
                    elevated = true,
                    accentBorderColor = accentColor.copy(alpha = 0.7f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(CircleShape)
                                        .background(accentColor.copy(alpha = 0.16f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.AccountBalanceWallet,
                                        contentDescription = null,
                                        tint = accentColor,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(10.dp))
                                Column {
                                    Text(
                                        text = "AmarIP Wallet",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = if (amarIpBalance.isLoggedIn) {
                                            amarIpBalance.statusNote.ifBlank { "Session active" }
                                        } else {
                                            "Sign in once to auto-sync BDT balance"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Text(
                                text = amarIpBalance.displayPillText,
                                style = MaterialTheme.typography.titleLarge.copy(
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = accentColor
                            )
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(
                                onClick = onRefreshAmarIpBalance,
                                enabled = !amarIpBalance.isRefreshing,
                                modifier = Modifier.testTag("refresh_amarip_balance_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(if (amarIpBalance.isRefreshing) "Syncing…" else "Refresh")
                            }

                            Button(
                                onClick = onOpenAmarIpPortal,
                                modifier = Modifier.testTag("open_amarip_portal_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.OpenInBrowser,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(if (amarIpBalance.isLoggedIn) "Portal / Recharge" else "Login AmarIP")
                            }
                        }
                    }
                }
            }

            // Accounts list
            if (accounts.isEmpty()) {
                item {
                    GlassCard(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Router,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(32.dp)
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "No SIP Credentials Added",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Add your SIP server domain, username, and password to register over UDP, TCP, or TLS. RM Caller stays strictly isolated from SIM calls.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                items(accounts, key = { it.id }) { account ->
                    val isCurrent = registrationStatus.accountId == account.id
                    val isRegistered = isCurrent && registrationStatus.state == RegistrationState.REGISTERED
                    GlassCard(
                        onClick = { onActivateAccount(account) },
                        elevated = isRegistered,
                        accentBorderColor = if (isRegistered) semantic.signalGreen else null,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (isRegistered) semantic.signalGreen.copy(alpha = 0.16f)
                                        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (isRegistered) Icons.Rounded.CheckCircle else Icons.Rounded.Router,
                                    contentDescription = null,
                                    tint = if (isRegistered) semantic.signalGreen else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = account.label,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${account.sipAor}:${account.port} (${account.transport.label})",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "Codec: ${account.preferredCodec.label} • Auth: ${account.effectiveAuthUsername}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = { onEditAccount(account) }) {
                                Icon(
                                    imageVector = Icons.Rounded.Edit,
                                    contentDescription = "Edit ${account.label}",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            IconButton(onClick = { onDeleteAccount(account.id) }) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "Delete ${account.label}",
                                    tint = semantic.signalRed,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }

            item {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Preferences",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }

            item {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Column {
                            Text("Appearance", style = MaterialTheme.typography.titleMedium)
                            Spacer(modifier = Modifier.height(8.dp))
                            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                AppThemeMode.entries.forEachIndexed { idx, mode ->
                                    SegmentedButton(
                                        selected = settings.themeMode == mode,
                                        onClick = { onThemeModeChange(mode) },
                                        shape = SegmentedButtonDefaults.itemShape(idx, AppThemeMode.entries.size)
                                    ) {
                                        Text(mode.label)
                                    }
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Dialpad DTMF Tones", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "Play keypad feedback tones on tap",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = settings.dtmfTonesEnabled,
                                onCheckedChange = onDtmfTonesChange
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Auto-Register on Launch", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "Connect active SIP line inside RM Caller",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = settings.autoRegisterOnLaunch,
                                onCheckedChange = onAutoRegisterChange
                            )
                        }
                    }
                }
            }
        }
    }
}
