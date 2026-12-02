package com.scattermaster.app.capture

/**
 * Matches user-editable comma-separated wake & stop phrases without hardcoded lock-in.
 */
object WakePhraseMatcher {
    data class MatchResult(
        val matched: Boolean,
        val trailingThought: String,
    )

    fun parsePhrases(raw: String, fallback: List<String>): List<String> {
        val parsed = raw.split(',', ';', '\n')
            .map { normalize(it) }
            .filter { it.isNotBlank() }
            .distinct()
        return parsed.ifEmpty { fallback }
    }

    fun match(transcript: String, configuredWakePhrase: String): MatchResult {
        val cleanTranscript = transcript.trim()
        if (cleanTranscript.isEmpty()) return MatchResult(false, "")

        val baseList = parsePhrases(configuredWakePhrase, listOf("hey notepad", "hey notebook"))
        val expanded = buildList {
            for (phrase in baseList) {
                add(phrase)
                // Minor ASR tokenization/greeting resilience for default phrases when included
                if (phrase == "hey notepad") {
                    addAll(listOf("hey note pad", "hi notepad", "hi note pad", "ok notepad", "a notepad", "a note pad"))
                } else if (phrase == "hey notebook") {
                    addAll(listOf("hey note book", "hi notebook", "hi note book", "ok notebook", "a notebook", "a note book"))
                }
            }
        }.distinct()

        val lowerWords = cleanTranscript.lowercase()
        for (variant in expanded) {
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

    private fun stopVariants(configuredStopPhrase: String): List<String> {
        val baseList = parsePhrases(configuredStopPhrase, listOf("stop notepad", "stop notebook"))
        return buildList {
            for (phrase in baseList) {
                add(phrase)
                if (phrase == "stop notepad") {
                    addAll(listOf("stop note pad", "stop notepads"))
                } else if (phrase == "stop notebook") {
                    addAll(listOf("stop note book", "stop notebooks"))
                }
            }
        }.distinct()
    }

    fun containsStopPhrase(transcript: String, configuredStopPhrase: String = "stop notepad, stop notebook"): Boolean {
        val variants = stopVariants(configuredStopPhrase)
        return variants.any { phrase ->
            val words = phrase.split(" ").filter { it.isNotBlank() }.joinToString("""[\s,.;:!?-]+""") { Regex.escape(it) }
            words.isNotBlank() && Regex("""\b$words\b""", RegexOption.IGNORE_CASE).containsMatchIn(transcript)
        }
    }

    fun stripTrailingStopPhrase(transcript: String, configuredStopPhrase: String = "stop notepad, stop notebook"): String {
        var result = transcript.trim()
        for (phrase in stopVariants(configuredStopPhrase)) {
            val words = phrase.split(" ").filter { it.isNotBlank() }.joinToString("""[\s,.;:!?-]+""") { Regex.escape(it) }
            if (words.isBlank()) continue
            val regex = Regex("""(?i)(?:^|[\s,.;:!?-]+)\b$words\b[\s,.;:!?]*$""")
            result = result.replace(regex, "")
        }
        return result.replace(Regex("""[\s,.;:!?]+$"""), "").trim()
    }

    private fun normalize(value: String): String =
        value.lowercase()
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
}
