package com.example.data

/**
 * Turns a dialed number or SIP URI into the saved contact name.
 * Numbers are compared by their last 10 digits, so 01750376319 and +8801750376319 match.
 * Saved SIP contacts win over phone contacts.
 */
class ContactNameResolver(
    sipContacts: List<SipContactEntity> = emptyList(),
    phoneContacts: List<DevicePhoneContact> = emptyList()
) {
    private val names: Map<String, String>

    init {
        val map = HashMap<String, String>()
        for (c in phoneContacts) {
            val name = c.displayName.trim()
            if (name.isEmpty()) continue
            for (raw in listOf(c.dialNumber, c.phoneNumber)) {
                val k = keyOf(raw)
                if (k.isNotEmpty()) map.putIfAbsent(k, name)
            }
        }
        for (c in sipContacts) {
            val name = c.displayName.trim()
            val k = keyOf(c.sipAddress)
            if (name.isNotEmpty() && k.isNotEmpty()) map[k] = name
        }
        names = map
    }

    /** The saved name, or null when this number is not in any contact. */
    fun nameFor(numberOrUri: String?): String? = names[keyOf(numberOrUri)]

    /** The saved name, or the number itself when there is no contact. */
    fun displayNameFor(numberOrUri: String): String = nameFor(numberOrUri) ?: numberOrUri

    companion object {
        fun keyOf(raw: String?): String {
            if (raw.isNullOrBlank()) return ""
            val user = raw.trim()
                .removePrefix("sip:")
                .removePrefix("sips:")
                .substringBefore('@')
                .substringBefore(';')
            if (user.any { it.isLetter() }) return user.lowercase()
            val digits = user.filter { it.isDigit() }
            return if (digits.length >= 7) digits.takeLast(10) else digits
        }
    }
}
