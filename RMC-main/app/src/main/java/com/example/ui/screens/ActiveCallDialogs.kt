package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AlternateEmail
import androidx.compose.material.icons.rounded.BluetoothAudio
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Dialpad
import androidx.compose.material.icons.rounded.PhoneInTalk
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.DevicePhoneContact
import com.example.data.SipContactEntity
import com.example.sip.AudioOutputRoute
import com.example.sip.AudioRouteState
import com.example.ui.theme.LocalVoxSipColors

@Composable
fun AudioOutputPickerDialog(
    audioRouteState: AudioRouteState,
    hasBluetoothPermission: Boolean,
    onSelectRoute: (AudioOutputRoute) -> Unit,
    onRequestBluetoothPermission: () -> Unit,
    onDismiss: () -> Unit
) {
    val semantic = LocalVoxSipColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(24.dp),
        containerColor = if (semantic.isDark) MaterialTheme.colorScheme.surfaceContainerHigh else semantic.glassSurface,
        title = {
            Text(
                text = "Audio output",
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AudioRouteOptionRow(
                    icon = Icons.Rounded.PhoneInTalk,
                    title = "Earpiece",
                    subtitle = "Built-in phone receiver",
                    selected = audioRouteState.activeRoute == AudioOutputRoute.EARPIECE,
                    enabled = true,
                    accentColor = MaterialTheme.colorScheme.primary,
                    onClick = {
                        onSelectRoute(AudioOutputRoute.EARPIECE)
                        onDismiss()
                    },
                    testTag = "route_option_earpiece"
                )
                AudioRouteOptionRow(
                    icon = Icons.AutoMirrored.Rounded.VolumeUp,
                    title = "Speakerphone",
                    subtitle = "Hands-free loudspeaker",
                    selected = audioRouteState.activeRoute == AudioOutputRoute.SPEAKER,
                    enabled = true,
                    accentColor = MaterialTheme.colorScheme.primary,
                    onClick = {
                        onSelectRoute(AudioOutputRoute.SPEAKER)
                        onDismiss()
                    },
                    testTag = "route_option_speaker"
                )
                AudioRouteOptionRow(
                    icon = Icons.Rounded.BluetoothAudio,
                    title = audioRouteState.bluetoothDeviceName ?: "Bluetooth Headset",
                    subtitle = when {
                        !hasBluetoothPermission -> "Grant Bluetooth permission to detect headset"
                        audioRouteState.isBluetoothAvailable -> "Connected audio device"
                        else -> "No Bluetooth headset connected"
                    },
                    selected = audioRouteState.activeRoute == AudioOutputRoute.BLUETOOTH,
                    enabled = audioRouteState.isBluetoothAvailable,
                    accentColor = MaterialTheme.colorScheme.primary,
                    onClick = {
                        if (audioRouteState.isBluetoothAvailable) {
                            onSelectRoute(AudioOutputRoute.BLUETOOTH)
                            onDismiss()
                        }
                    },
                    testTag = "route_option_bluetooth"
                )
                if (!hasBluetoothPermission) {
                    OutlinedButton(
                        onClick = onRequestBluetoothPermission,
                        shape = CircleShape,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("grant_bluetooth_permission_button")
                    ) {
                        Text("Allow Bluetooth routing")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        }
    )
}

@Composable
private fun AudioRouteOptionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    selected: Boolean,
    enabled: Boolean,
    accentColor: Color,
    onClick: () -> Unit,
    testTag: String
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f) else MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(
            if (selected) 1.dp else 0.dp,
            if (selected) accentColor.copy(alpha = 0.45f) else Color.Transparent
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = when {
                    selected -> accentColor
                    enabled -> MaterialTheme.colorScheme.onSurface
                    else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                },
                modifier = Modifier.size(22.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (selected) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = "Active",
                    tint = accentColor,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddCallSheet(
    sipContacts: List<SipContactEntity>,
    phoneContacts: List<DevicePhoneContact>,
    onDismiss: () -> Unit,
    onDial: (String) -> Unit
) {
    val semantic = LocalVoxSipColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedTab by remember { mutableIntStateOf(0) } // 0 = Keypad, 1 = Contacts
    var dialNumber by remember { mutableStateOf("") }
    var isUriMode by remember { mutableStateOf(false) }
    var contactQuery by remember { mutableStateOf("") }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.84f)
                .padding(horizontal = 20.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Add call",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Current call is on hold",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("close_add_call_sheet_button")
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "Cancel add call")
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    shape = SegmentedButtonDefaults.itemShape(0, 2),
                    modifier = Modifier.testTag("add_call_tab_keypad")
                ) {
                    Text("Keypad")
                }
                SegmentedButton(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    shape = SegmentedButtonDefaults.itemShape(1, 2),
                    modifier = Modifier.testTag("add_call_tab_contacts")
                ) {
                    Text("Contacts")
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            if (selectedTab == 0) {
                if (isUriMode) {
                    OutlinedTextField(
                        value = dialNumber,
                        onValueChange = { dialNumber = it },
                        label = { Text("Extension or SIP URI") },
                        placeholder = { Text("e.g. 1003 or bob@sip.domain") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        trailingIcon = {
                            IconButton(onClick = { isUriMode = false }) {
                                Icon(Icons.Rounded.Dialpad, contentDescription = "Numeric pad")
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("add_call_target_input")
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                } else {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(onClick = { isUriMode = true }) {
                                Icon(
                                    imageVector = Icons.Rounded.AlternateEmail,
                                    contentDescription = "SIP URI input",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                text = dialNumber.ifEmpty { "Enter number" },
                                style = MaterialTheme.typography.headlineMedium.copy(
                                    fontSize = 24.sp,
                                    fontFeatureSettings = "tnum"
                                ),
                                color = if (dialNumber.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                enabled = dialNumber.isNotEmpty(),
                                onClick = { if (dialNumber.isNotEmpty()) dialNumber = dialNumber.dropLast(1) }
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.Backspace, contentDescription = "Backspace")
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    val keys = listOf(
                        listOf('1', '2', '3'),
                        listOf('4', '5', '6'),
                        listOf('7', '8', '9'),
                        listOf('*', '0', '#')
                    )
                    Column(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        keys.forEach { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                                row.forEach { ch ->
                                    Surface(
                                        onClick = { dialNumber += ch },
                                        shape = CircleShape,
                                        color = semantic.dialpadKeyBg,
                                        modifier = Modifier.size(64.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text(
                                                text = ch.toString(),
                                                style = MaterialTheme.typography.headlineSmall,
                                                fontWeight = FontWeight.Normal,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(18.dp))
                }

                Button(
                    enabled = dialNumber.isNotBlank(),
                    onClick = { onDial(dialNumber.trim()) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = semantic.signalGreen,
                        contentColor = Color.White
                    ),
                    shape = CircleShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("confirm_add_call_button")
                ) {
                    Icon(Icons.Rounded.Call, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Dial 2nd Call", fontWeight = FontWeight.SemiBold)
                }
            } else {
                OutlinedTextField(
                    value = contactQuery,
                    onValueChange = { contactQuery = it },
                    placeholder = { Text("Search contacts") },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    singleLine = true,
                    shape = CircleShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("add_call_contact_search")
                )
                Spacer(modifier = Modifier.height(12.dp))

                val q = contactQuery.trim()
                val matchingSip = if (q.isEmpty()) sipContacts else sipContacts.filter {
                    it.displayName.contains(q, true) || it.sipAddress.contains(q, true)
                }
                val matchingPhone = if (q.isEmpty()) phoneContacts else phoneContacts.filter {
                    it.displayName.contains(q, true) || it.phoneNumber.contains(q, true)
                }

                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    if (matchingSip.isNotEmpty()) {
                        item {
                            Text(
                                text = "SIP Contacts",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        items(matchingSip, key = { "add_sip_${it.id}" }) { contact ->
                            AddCallContactRow(
                                name = contact.displayName,
                                address = contact.sipAddress,
                                badge = "SIP",
                                badgeColor = MaterialTheme.colorScheme.primary,
                                callColor = semantic.signalGreen,
                                onCall = { onDial(contact.sipAddress) }
                            )
                        }
                    }
                    if (matchingPhone.isNotEmpty()) {
                        item {
                            Text(
                                text = "Phone Contacts",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 6.dp)
                            )
                        }
                        items(matchingPhone, key = { "add_phone_${it.id}" }) { phone ->
                            AddCallContactRow(
                                name = phone.displayName,
                                address = phone.phoneNumber,
                                badge = phone.label.ifBlank { "Phone" },
                                badgeColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                callColor = semantic.signalGreen,
                                onCall = { onDial(phone.dialNumber) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AddCallContactRow(
    name: String,
    address: String,
    badge: String,
    badgeColor: Color,
    callColor: Color,
    onCall: () -> Unit
) {
    val semantic = LocalVoxSipColors.current
    Surface(
        onClick = onCall,
        shape = RoundedCornerShape(16.dp),
        color = semantic.glassSurface,
        border = BorderStroke(0.6.dp, semantic.cardBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = name,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Surface(shape = CircleShape, color = badgeColor.copy(alpha = 0.12f)) {
                        Text(
                            text = badge,
                            style = MaterialTheme.typography.labelSmall,
                            color = badgeColor,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    }
                }
                Text(
                    text = address,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = Icons.Rounded.Call,
                contentDescription = "Dial $name",
                tint = callColor,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}
