package com.example.ui

import com.example.data.CallLogEntity

/** One of the quick-dial numbers shown above the keypad. */
data class FrequentNumber(
    val number: String,       // what gets placed in the dial field
    val title: String,        // contact name if known, otherwise the number
    val totalSeconds: Long,
    val callCount: Int
)

/**
 * The most recently called distinct numbers, newest first. The first one is the
 * number at the top of the Recents list. Uses ALL logs, so pass the unfiltered list.
 * Numbers with fewer than [minDigits] digits (like 123) are skipped.
 * [nameFor] may return a saved contact name for a number (or null).
 */
fun computeFrequentNumbers(
    logs: List<CallLogEntity>,
    nameFor: (String) -> String? = { null },
    limit: Int = 3,
    minDigits: Int = 5
): List<FrequentNumber> {
    fun userPart(uri: String): String =
        uri.trim().removePrefix("sips:").removePrefix("sip:").substringBefore('@').substringBefore(';')

    fun keyOf(uri: String): String {
        val user = userPart(uri)
        if (user.any { it.isLetter() }) return user.lowercase()
        val digits = user.filter { it.isDigit() }
        return if (digits.length >= 7) digits.takeLast(10) else digits
    }

    return logs
        .filter { log ->
            val user = userPart(log.peerUri)
            user.isNotEmpty() && (user.any { it.isLetter() } || user.count { it.isDigit() } >= minDigits)
        }
        .groupBy { keyOf(it.peerUri) }
        .map { (_, group) ->
            val latest = group.maxByOrNull { it.timestampMs }!!
            val number = userPart(latest.peerUri)
            FrequentNumber(
                number = number,
                title = nameFor(number)?.takeIf { it.isNotBlank() } ?: number,
                totalSeconds = group.sumOf { it.durationSeconds },
                callCount = group.size
            ) to latest.timestampMs
        }
        .sortedByDescending { it.second }
        .map { it.first }
        .take(limit)
}
