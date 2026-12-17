package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.sip.AudioCodec
import com.example.sip.OpusCodecAvailability
import com.example.sip.SipAccountConfig
import com.example.sip.SipTransport

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountEditorSheet(
    initial: SipAccountConfig?,
    onDismiss: () -> Unit,
    onSaveAndRegister: (SipAccountConfig) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val defaultCodec = if (OpusCodecAvailability.isSupported) AudioCodec.OPUS else AudioCodec.PCMU

    var label by remember(initial) { mutableStateOf(initial?.label ?: "") }
    var username by remember(initial) { mutableStateOf(initial?.username ?: "") }
    var password by remember(initial) { mutableStateOf(initial?.password ?: "") }
    var domain by remember(initial) { mutableStateOf(initial?.domain ?: "") }
    var portStr by remember(initial) { mutableStateOf((initial?.port ?: 5060).toString()) }
    var transport by remember(initial) { mutableStateOf(initial?.transport ?: SipTransport.UDP) }

    var showPassword by remember { mutableStateOf(false) }
    var showAdvanced by remember { mutableStateOf(false) }
    var authUsername by remember(initial) { mutableStateOf(initial?.authUsername ?: "") }
    var outboundProxy by remember(initial) { mutableStateOf(initial?.outboundProxy ?: "") }
    var stunServer by remember(initial) { mutableStateOf(initial?.stunServer ?: "stun.l.google.com:19302") }
    var expiryStr by remember(initial) { mutableStateOf((initial?.registerExpirySec ?: 300).toString()) }
    var codec by remember(initial) { mutableStateOf(initial?.preferredCodec ?: defaultCodec) }

    var validationError by remember { mutableStateOf<String?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = if (initial != null && initial.id != 0L) "Edit SIP Account" else "SIP Account Login",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Configure your VoIP carrier or IP-PBX line for RM Caller.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            OutlinedTextField(
                value = label,
                onValueChange = { label = it },
                label = { Text("Account Name / Label") },
                placeholder = { Text("e.g. Office PBX or Home Line") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("account_label_input")
            )

            OutlinedTextField(
                value = username,
                onValueChange = { username = it; validationError = null },
                label = { Text("SIP Username / Extension *") },
                placeholder = { Text("e.g. 1001 or alice") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("account_username_input")
            )

            OutlinedTextField(
                value = password,
                onValueChange = { password = it; validationError = null },
                label = { Text("SIP Password") },
                singleLine = true,
                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = { showPassword = !showPassword }) {
                        Icon(
                            imageVector = if (showPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                            contentDescription = if (showPassword) "Hide password" else "Show password",
                            modifier = Modifier.size(20.dp)
                        )
                    }
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth().testTag("account_password_input")
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedTextField(
                    value = domain,
                    onValueChange = { domain = it; validationError = null },
                    label = { Text("SIP Domain / Server IP *") },
                    placeholder = { Text("sip.example.com") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.weight(1f).testTag("account_domain_input")
                )
                OutlinedTextField(
                    value = portStr,
                    onValueChange = { input ->
                        portStr = input.filter { it.isDigit() }.take(5)
                        validationError = null
                    },
                    label = { Text("Port") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.width(102.dp).testTag("account_port_input")
                )
            }

            Column {
                Text("Transport Protocol", style = MaterialTheme.typography.labelLarge)
                Spacer(modifier = Modifier.height(6.dp))
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    SipTransport.entries.forEachIndexed { idx, item ->
                        SegmentedButton(
                            selected = transport == item,
                            onClick = {
                                transport = item
                                if (portStr == "5060" && item == SipTransport.TLS) portStr = "5061"
                                if (portStr == "5061" && item != SipTransport.TLS) portStr = "5060"
                            },
                            shape = SegmentedButtonDefaults.itemShape(idx, SipTransport.entries.size),
                            modifier = Modifier.testTag("transport_${item.name.lowercase()}")
                        ) {
                            Text(item.label)
                        }
                    }
                }
            }

            TextButton(
                onClick = { showAdvanced = !showAdvanced },
                modifier = Modifier.align(Alignment.Start)
            ) {
                Text("Advanced Network & Audio Codec")
                Spacer(modifier = Modifier.width(4.dp))
                Icon(
                    imageVector = if (showAdvanced) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
            }

            AnimatedVisibility(visible = showAdvanced) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = authUsername,
                        onValueChange = { authUsername = it },
                        label = { Text("Auth ID (if different from Username)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = outboundProxy,
                        onValueChange = { outboundProxy = it },
                        label = { Text("Outbound Proxy (host:port)") },
                        placeholder = { Text("Optional") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        OutlinedTextField(
                            value = stunServer,
                            onValueChange = { stunServer = it },
                            label = { Text("STUN Server") },
                            placeholder = { Text("stun.l.google.com:19302") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = expiryStr,
                            onValueChange = { expiryStr = it.filter { c -> c.isDigit() }.take(5) },
                            label = { Text("Expiry (s)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.width(108.dp)
                        )
                    }
                    Column {
                        Text("Preferred Audio Codec (AEC + NS Enabled)", style = MaterialTheme.typography.labelLarge)
                        Spacer(modifier = Modifier.height(6.dp))
                        val codecs = AudioCodec.entries
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            codecs.forEachIndexed { idx, item ->
                                SegmentedButton(
                                    selected = codec == item,
                                    onClick = { codec = item },
                                    shape = SegmentedButtonDefaults.itemShape(idx, codecs.size)
                                ) {
                                    Text(if (item == AudioCodec.OPUS) "Opus HD" else item.name)
                                }
                            }
                        }
                    }
                }
            }

            if (validationError != null) {
                Text(
                    text = validationError!!,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium
                )
            }

            Spacer(modifier = Modifier.height(4.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.action_cancel))
                }
                Button(
                    onClick = {
                        val parsedPort = portStr.toIntOrNull()
                        val parsedExpiry = expiryStr.toIntOrNull()?.coerceIn(30, 3600) ?: 300
                        when {
                            username.isBlank() -> validationError = "SIP username is required."
                            domain.isBlank() -> validationError = "SIP server domain or IP is required."
                            parsedPort == null || parsedPort !in 1..65535 -> {
                                validationError = "Port must be between 1 and 65535."
                            }
                            else -> {
                                onSaveAndRegister(
                                    SipAccountConfig(
                                        id = initial?.id ?: 0L,
                                        label = label.trim().ifBlank { "${username.trim()}@${domain.trim()}" },
                                        username = username.trim(),
                                        authUsername = authUsername.trim(),
                                        password = password,
                                        domain = domain.trim(),
                                        port = parsedPort,
                                        transport = transport,
                                        outboundProxy = outboundProxy.trim(),
                                        stunServer = stunServer.trim(),
                                        registerExpirySec = parsedExpiry,
                                        preferredCodec = codec,
                                        isActive = true
                                    )
                                )
                            }
                        }
                    },
                    modifier = Modifier
                        .weight(1.4f)
                        .testTag("save_account_button")
                ) {
                    Text(stringResource(R.string.action_save_register))
                }
            }
        }
    }
}
