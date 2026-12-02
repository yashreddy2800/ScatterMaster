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
            if (normalizedWake == "hey notepad") {
                // Common ASR phonetic variations under background music or distance
                add("hey note pad")
                add("a notepad")
                add("a note pad")
                add("hey notepads")
                add("hey note")
                add("say notepad")
                add("ok notepad")
            }
        }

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

    private fun normalize(value: String): String =
        value.lowercase()
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
}
