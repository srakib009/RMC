package com.example.ui

import com.example.data.CallLogEntity

/** One of the "most called" numbers shown above the keypad. */
data class FrequentNumber(
    val number: String,       // what gets placed in the dial field
    val title: String,        // contact name if known, otherwise the number
    val totalSeconds: Long,
    val callCount: Int
)

/**
 * Ranks numbers from the call history: most total talk time first,
 * then most calls, then most recent. Uses ALL logs, so pass the unfiltered list.
 * [nameFor] may return a saved contact name for a number (or null).
 */
fun computeFrequentNumbers(
    logs: List<CallLogEntity>,
    nameFor: (String) -> String? = { null },
    limit: Int = 3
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
        .filter { keyOf(it.peerUri).isNotEmpty() }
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
        .sortedWith(
            compareByDescending<Pair<FrequentNumber, Long>> { it.first.totalSeconds }
                .thenByDescending { it.first.callCount }
                .thenByDescending { it.second }
        )
        .map { it.first }
        .take(limit)
}
