package com.scattermaster.app.capture

object WakePhraseMatcher {
    data class MatchResult(
        val matched: Boolean,
        val trailingThought: String,
    )

    fun match(transcript: String, configuredWakePhrase: String): MatchResult {
        val cleanTranscript = transcript.trim()
        if (cleanTranscript.isEmpty()) return MatchResult(false, "")

        val normalizedWake = normalize(configuredWakePhrase).ifBlank { "hey notepad" }
        val variants = buildList {
            add(normalizedWake)
            add("hey notepad")
            add("hey notebook")
            if (normalizedWake == "hey notepad" || normalizedWake == "hey notebook") {
                add("hey note pad")
                add("a notepad")
                add("a note pad")
                add("hey notepads")
                add("hey note book")
                add("a notebook")
                add("hey notebooks")
                add("ok notepad")
                add("ok notebook")
            }
        }.distinct()

        val lowerWords = cleanTranscript.lowercase()
        for (variant in variants) {
            val words = variant.split(" ").filter { it.isNotBlank() }
            if (words.isEmpty()) continue
            val wordPattern = words.joinToString(separator = """[\s,.;:!?-]+""") { Regex.escape(it) }
            val regex = Regex("""\b$wordPattern\b[\s,.;:!?-]*""", RegexOption.IGNORE_CASE)
            val found = regex.find(lowerWords)
            if (found != null) {
                val trailing = cleanTranscript.substring(found.range.last + 1).trim()
                return MatchResult(matched = true, trailingThought = trailing)
            }
        }
        return MatchResult(matched = false, trailingThought = "")
    }

    private val stopPhraseRegex = Regex(
        """(?i)(?:^|[\s,.;:!?-]+)(stop[\s,.;:!?-]+note\s*pads?|top[\s,.;:!?-]+notepad|stop[\s,.;:!?-]+note)\b[\s,.;:!?]*$""",
    )

    private val anyStopPhraseRegex = Regex(
        """(?i)\b(stop[\s,.;:!?-]+note\s*pads?|top[\s,.;:!?-]+notepad)\b""",
    )

    fun containsStopPhrase(transcript: String, configuredStopPhrase: String = "stop notepad"): Boolean {
        val normalizedStop = normalize(configuredStopPhrase).ifBlank { "stop notepad" }
        if (normalizedStop == "stop notepad") {
            return anyStopPhraseRegex.containsMatchIn(transcript) || stopPhraseRegex.containsMatchIn(transcript.trim())
        }
        val words = normalizedStop.split(" ").filter { it.isNotBlank() }.joinToString("""[\s,.;:!?-]+""") { Regex.escape(it) }
        return Regex("""\b$words\b""", RegexOption.IGNORE_CASE).containsMatchIn(transcript)
    }

    fun stripTrailingStopPhrase(transcript: String, configuredStopPhrase: String = "stop notepad"): String {
        val trimmed = transcript.trim()
        val normalizedStop = normalize(configuredStopPhrase).ifBlank { "stop notepad" }
        val customRegex = if (normalizedStop != "stop notepad") {
            val words = normalizedStop.split(" ").filter { it.isNotBlank() }.joinToString("""[\s,.;:!?-]+""") { Regex.escape(it) }
            Regex("""(?i)(?:^|[\s,.;:!?-]+)\b$words\b[\s,.;:!?]*$""")
        } else {
            stopPhraseRegex
        }
        return trimmed
            .replace(customRegex, "")
            .replace(Regex("""[\s,.;:!?]+$"""), "")
            .trim()
    }

    private fun normalize(value: String): String =
        value.lowercase()
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
}
