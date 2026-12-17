package com.example.ui.screens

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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.PermContactCalendar
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.DevicePhoneContact
import com.example.data.SipContactEntity
import com.example.ui.components.GlassCard
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalVoxSipColors

enum class ContactsTabFilter(val label: String) {
    ALL("All"),
    PHONE("Phone"),
    SIP("SIP")
}

@Composable
fun ContactsScreen(
    contacts: List<SipContactEntity>,
    phoneContacts: List<DevicePhoneContact>,
    hasContactsPermission: Boolean,
    isLoadingPhoneContacts: Boolean,
    searchQuery: String,
    prefillNewContact: Pair<String, String>?,
    onConsumePrefill: () -> Unit,
    onRequestContactsPermission: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onCallContact: (String) -> Unit,
    onSaveContact: (SipContactEntity) -> Unit,
    onToggleFavorite: (SipContactEntity) -> Unit,
    onDeleteContact: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val semantic = LocalVoxSipColors.current
    var editingContact by remember { mutableStateOf<SipContactEntity?>(null) }
    var showEditor by remember { mutableStateOf(false) }
    var selectedTab by rememberSaveable { mutableStateOf(ContactsTabFilter.ALL) }

    if (prefillNewContact != null && !showEditor) {
        editingContact = SipContactEntity(
            displayName = prefillNewContact.first,
            sipAddress = prefillNewContact.second
        )
        showEditor = true
        onConsumePrefill()
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    editingContact = null
                    showEditor = true
                },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.testTag("add_contact_fab")
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "Add SIP contact")
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 600.dp)
                    .fillMaxSize()
            ) {
                Text(
                    text = "SIP Directory",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Spacer(modifier = Modifier.height(10.dp))

                SingleChoiceSegmentedButtonRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("contacts_filter_tabs")
                ) {
                    ContactsTabFilter.entries.forEachIndexed { index, tab ->
                        val tabText = when (tab) {
                            ContactsTabFilter.ALL -> "All (${contacts.size + phoneContacts.size})"
                            ContactsTabFilter.PHONE -> if (hasContactsPermission) "Phone (${phoneContacts.size})" else "Phone"
                            ContactsTabFilter.SIP -> "SIP (${contacts.size})"
                        }
                        SegmentedButton(
                            selected = selectedTab == tab,
                            onClick = { selectedTab = tab },
                            shape = SegmentedButtonDefaults.itemShape(index, ContactsTabFilter.entries.size),
                            modifier = Modifier.testTag("contacts_tab_${tab.name.lowercase()}")
                        ) {
                            Text(
                                text = tabText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                GlassCard(elevated = false, modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = onSearchQueryChange,
                        placeholder = { Text("Search name, phone number, or SIP URI") },
                        leadingIcon = {
                            Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(20.dp))
                        },
                        singleLine = true,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(4.dp)
                            .testTag("contact_search_input")
                    )
                }

                val showSipSection = selectedTab == ContactsTabFilter.ALL || selectedTab == ContactsTabFilter.SIP
                val showPhoneSection = selectedTab == ContactsTabFilter.ALL || selectedTab == ContactsTabFilter.PHONE

                val favorites = if (showSipSection) contacts.filter { it.isFavorite } else emptyList()
                if (favorites.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "SPEED DIAL",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(favorites, key = { "fav_${it.id}" }) { contact ->
                            GlassCard(
                                onClick = { onCallContact(contact.sipAddress) },
                                elevated = true
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(32.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = contact.displayName.take(1).uppercase(),
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = contact.displayName,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                val visibleSip = if (showSipSection) contacts else emptyList()
                val visiblePhone = if (showPhoneSection && hasContactsPermission) phoneContacts else emptyList()
                val showPermissionBannerOnly = selectedTab == ContactsTabFilter.PHONE && !hasContactsPermission
                val showPermissionCardInAll = selectedTab == ContactsTabFilter.ALL && !hasContactsPermission

                when {
                    showPermissionBannerOnly -> {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            ContactsPermissionGlassCard(
                                onRequestContactsPermission = onRequestContactsPermission,
                                modifier = Modifier.padding(8.dp)
                            )
                        }
                    }
                    selectedTab == ContactsTabFilter.PHONE && isLoadingPhoneContacts && phoneContacts.isEmpty() -> {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = semantic.signalCyan)
                        }
                    }
                    visibleSip.isEmpty() && visiblePhone.isEmpty() && !showPermissionCardInAll -> {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            EmptyContactsCard(selectedTab = selectedTab, searchQuery = searchQuery)
                        }
                    }
                    else -> {
                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            contentPadding = PaddingValues(bottom = 88.dp)
                        ) {
                            if (showPermissionCardInAll) {
                                item(key = "phone_permission_card") {
                                    ContactsPermissionGlassCard(
                                        onRequestContactsPermission = onRequestContactsPermission,
                                        compact = visibleSip.isNotEmpty()
                                    )
                                }
                            }

                            if (visibleSip.isNotEmpty()) {
                                if (selectedTab == ContactsTabFilter.ALL) {
                                    item(key = "sip_header") {
                                        Text(
                                            text = "SIP CONTACTS (${visibleSip.size})",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(top = 2.dp, bottom = 2.dp)
                                        )
                                    }
                                }
                                items(visibleSip, key = { "sip_${it.id}" }) { contact ->
                                    SipContactRowCard(
                                        contact = contact,
                                        signalAmber = semantic.signalAmber,
                                        signalGreen = semantic.signalGreen,
                                        onEdit = {
                                            editingContact = contact
                                            showEditor = true
                                        },
                                        onToggleFavorite = { onToggleFavorite(contact) },
                                        onDelete = { onDeleteContact(contact.id) },
                                        onCall = { onCallContact(contact.sipAddress) }
                                    )
                                }
                            }

                            if (visiblePhone.isNotEmpty()) {
                                if (selectedTab == ContactsTabFilter.ALL) {
                                    item(key = "phone_header") {
                                        Text(
                                            text = "PHONE CONTACTS (${visiblePhone.size})",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
                                        )
                                    }
                                }
                                items(visiblePhone, key = { "phone_${it.id}" }) { phoneContact ->
                                    PhoneContactRowCard(
                                        contact = phoneContact,
                                        signalCyan = semantic.signalCyan,
                                        signalGreen = semantic.signalGreen,
                                        onCall = { onCallContact(phoneContact.dialNumber) }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showEditor) {
        ContactEditorDialog(
            initial = editingContact,
            onDismiss = { showEditor = false },
            onSave = { saved ->
                onSaveContact(saved)
                showEditor = false
            }
        )
    }
}

@Composable
private fun ContactsPermissionGlassCard(
    onRequestContactsPermission: () -> Unit,
    compact: Boolean = false,
    modifier: Modifier = Modifier
) {
    val semantic = LocalVoxSipColors.current
    GlassCard(
        elevated = true,
        accentBorderColor = semantic.signalCyan.copy(alpha = 0.7f),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(if (compact) 18.dp else 28.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(if (compact) 46.dp else 60.dp)
                    .clip(CircleShape)
                    .background(semantic.signalCyan.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.PermContactCalendar,
                    contentDescription = null,
                    tint = semantic.signalCyan,
                    modifier = Modifier.size(if (compact) 24.dp else 30.dp)
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "Sync Your Phone Contacts",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Display saved phone numbers inside RM Caller and tap any contact to place a SIP call immediately.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(14.dp))
            Button(
                onClick = onRequestContactsPermission,
                colors = ButtonDefaults.buttonColors(
                    containerColor = semantic.signalCyan,
                    contentColor = Color(0xFF031A26)
                ),
                modifier = Modifier.testTag("allow_contacts_access_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.PhoneAndroid,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Allow Contacts Access",
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun EmptyContactsCard(
    selectedTab: ContactsTabFilter,
    searchQuery: String
) {
    GlassCard(modifier = Modifier.padding(16.dp)) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(28.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Contacts,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(30.dp)
                )
            }
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = when {
                    searchQuery.isNotBlank() -> "No Matching Contacts"
                    selectedTab == ContactsTabFilter.PHONE -> "No Phone Contacts Found"
                    else -> "No SIP Contacts Saved"
                },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = when {
                    searchQuery.isNotBlank() -> "Try a different name, phone number, or SIP URI."
                    selectedTab == ContactsTabFilter.PHONE -> "Contacts with saved phone numbers on your device will appear here."
                    else -> "Save extensions or SIP URIs for instant one-tap VoIP calling and conference merges."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun SipContactRowCard(
    contact: SipContactEntity,
    signalAmber: Color,
    signalGreen: Color,
    onEdit: () -> Unit,
    onToggleFavorite: () -> Unit,
    onDelete: () -> Unit,
    onCall: () -> Unit
) {
    GlassCard(
        onClick = onEdit,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = contact.displayName.take(2).uppercase(),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = contact.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)
                    ) {
                        Text(
                            text = "SIP",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                        )
                    }
                }
                Text(
                    text = contact.sipAddress,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = JetBrainsMonoFontFamily
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (contact.note.isNotBlank()) {
                    Text(
                        text = contact.note,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            IconButton(onClick = onToggleFavorite) {
                Icon(
                    imageVector = if (contact.isFavorite) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                    contentDescription = "Toggle favorite",
                    tint = if (contact.isFavorite) signalAmber else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = "Delete contact",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
            IconButton(onClick = onCall) {
                Icon(
                    imageVector = Icons.Rounded.Call,
                    contentDescription = "Call ${contact.displayName}",
                    tint = signalGreen,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

@Composable
private fun PhoneContactRowCard(
    contact: DevicePhoneContact,
    signalCyan: Color,
    signalGreen: Color,
    onCall: () -> Unit
) {
    GlassCard(
        onClick = onCall,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("phone_contact_${contact.id}")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(signalCyan.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = contact.displayName.take(2).uppercase(),
                    style = MaterialTheme.typography.titleMedium,
                    color = signalCyan,
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = contact.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (contact.label.isNotBlank()) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Surface(
                            shape = CircleShape,
                            color = signalCyan.copy(alpha = 0.14f)
                        ) {
                            Text(
                                text = contact.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = signalCyan,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                            )
                        }
                    }
                }
                Text(
                    text = contact.phoneNumber,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = JetBrainsMonoFontFamily
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(
                onClick = onCall,
                modifier = Modifier.testTag("call_phone_contact_${contact.id}")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Call,
                    contentDescription = "SIP call ${contact.displayName}",
                    tint = signalGreen,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

@Composable
private fun ContactEditorDialog(
    initial: SipContactEntity?,
    onDismiss: () -> Unit,
    onSave: (SipContactEntity) -> Unit
) {
    var name by remember(initial) { mutableStateOf(initial?.displayName ?: "") }
    var address by remember(initial) { mutableStateOf(initial?.sipAddress ?: "") }
    var note by remember(initial) { mutableStateOf(initial?.note ?: "") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial != null && initial.id != 0L) "Edit SIP Contact" else "New SIP Contact") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; errorMsg = null },
                    label = { Text("Display Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("contact_name_input")
                )
                OutlinedTextField(
                    value = address,
                    onValueChange = { address = it; errorMsg = null },
                    label = { Text("Extension or SIP URI") },
                    placeholder = { Text("1002 or bob@sip.example.com") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("contact_uri_input")
                )
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Department / Note (Optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (errorMsg != null) {
                    Text(
                        text = errorMsg!!,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (name.isBlank() || address.isBlank()) {
                        errorMsg = "Name and SIP address are required."
                    } else {
                        onSave(
                            SipContactEntity(
                                id = initial?.id ?: 0L,
                                displayName = name.trim(),
                                sipAddress = address.trim(),
                                note = note.trim(),
                                isFavorite = initial?.isFavorite ?: false
                            )
                        )
                    }
                },
                modifier = Modifier.testTag("save_contact_button")
            ) {
                Text("Save")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
