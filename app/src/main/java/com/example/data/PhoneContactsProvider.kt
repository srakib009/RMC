package com.example.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class DevicePhoneContact(
    val id: String,
    val displayName: String,
    val phoneNumber: String,
    val dialNumber: String,
    val label: String
)

object PhoneContactsProvider {

    fun hasReadContactsPermission(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED
    }

    suspend fun loadPhoneContacts(context: Context): List<DevicePhoneContact> =
        withContext(Dispatchers.IO) {
            if (!hasReadContactsPermission(context)) return@withContext emptyList()

            val results = mutableListOf<DevicePhoneContact>()
            val seenKeys = hashSetOf<String>()

            val projection = arrayOf(
                ContactsContract.CommonDataKinds.Phone._ID,
                ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY,
                ContactsContract.CommonDataKinds.Phone.NUMBER,
                ContactsContract.CommonDataKinds.Phone.NORMALIZED_NUMBER,
                ContactsContract.CommonDataKinds.Phone.TYPE,
                ContactsContract.CommonDataKinds.Phone.LABEL
            )

            runCatching {
                context.contentResolver.query(
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    projection,
                    "${ContactsContract.CommonDataKinds.Phone.NUMBER} IS NOT NULL",
                    null,
                    "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY} COLLATE NOCASE ASC"
                )?.use { cursor ->
                    val idIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone._ID)
                    val contactIdIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.CONTACT_ID)
                    val nameIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY)
                    val numIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.NUMBER)
                    val normIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.NORMALIZED_NUMBER)
                    val typeIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.TYPE)
                    val labelIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.LABEL)

                    while (cursor.moveToNext()) {
                        val rowId = cursor.getString(idIdx) ?: continue
                        val contactId = cursor.getString(contactIdIdx) ?: rowId
                        val rawNumber = cursor.getString(numIdx)?.trim().orEmpty()
                        if (rawNumber.isBlank()) continue

                        val normalized = cursor.getString(normIdx)?.trim()
                        val dialNumber = sanitizeDialNumber(rawNumber)
                        if (dialNumber.isBlank()) continue

                        val dedupKey = "${contactId}_${normalized ?: dialNumber}"
                        if (!seenKeys.add(dedupKey)) continue

                        val name = cursor.getString(nameIdx)?.trim().orEmpty().ifBlank { rawNumber }
                        val type = cursor.getInt(typeIdx)
                        val customLabel = cursor.getString(labelIdx)
                        val typeLabel = ContactsContract.CommonDataKinds.Phone
                            .getTypeLabel(context.resources, type, customLabel)
                            .toString()

                        results.add(
                            DevicePhoneContact(
                                id = rowId,
                                displayName = name,
                                phoneNumber = rawNumber,
                                dialNumber = dialNumber,
                                label = typeLabel
                            )
                        )
                    }
                }
            }

            results
        }

    fun sanitizeDialNumber(raw: String): String {
        val trimmed = raw.trim()
        val sb = StringBuilder(trimmed.length)
        trimmed.forEachIndexed { idx, ch ->
            when {
                ch.isDigit() || ch == '*' || ch == '#' -> sb.append(ch)
                ch == '+' && idx == 0 -> sb.append(ch)
            }
        }
        return sb.toString()
    }
}
