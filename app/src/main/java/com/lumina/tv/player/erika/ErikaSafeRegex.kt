package com.lumina.tv.player.erika

/** Construction cannot compile a regex in a file facade's <clinit>. A failed pattern stays disabled. */
internal class ErikaSafeRegex(private val pattern: String) {
    private val compiled by lazy { runCatching { Regex(pattern) }.getOrNull() }
    fun find(text: String): MatchResult? = runCatching { compiled?.find(text) }.getOrNull()
    fun containsMatchIn(text: String) = runCatching { compiled?.containsMatchIn(text) == true }.getOrDefault(false)
    // Sanitizers must discard the input if a required redaction pattern is unavailable.
    fun replaceIn(text: String, replacement: String): String =
        runCatching { compiled?.replace(text, replacement) }.getOrNull() ?: "<redacted>"
}
