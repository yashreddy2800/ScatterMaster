package com.scattermaster.app.ai

import com.scattermaster.app.data.model.BucketType
import com.scattermaster.app.data.prefs.AppSettings

/**
 * Editable prompt & personal category-definition configuration for the AI decision model.
 * Keeps no rigid hardcoded meanings in classifier code: users can inspect and customize
 * both individual bucket definitions and the exact prompt template sent to Engine 2.
 */
object DecisionPromptConfig {

    const val PLACEHOLDER_DAILY_RITUAL = "{{DAILY_RITUAL_DEF}}"
    const val PLACEHOLDER_MILESTONE_REWARD = "{{MILESTONE_REWARD_DEF}}"
    const val PLACEHOLDER_HIGH_VALUE_IDEAS = "{{HIGH_VALUE_IDEAS_DEF}}"
    const val PLACEHOLDER_GRATITUDE = "{{GRATITUDE_DEF}}"
    const val PLACEHOLDER_OTHERS = "{{OTHERS_DEF}}"

    const val DEFAULT_DAILY_RITUAL_DEF =
        "A recurring 1% habit, daily practice, routine cue, or attention boundary to cultivate regularly."

    const val DEFAULT_MILESTONE_REWARD_DEF =
        "A milestone-gated treat, celebration, purchase, milestone marker, or earned rest."

    const val DEFAULT_HIGH_VALUE_IDEAS_DEF =
        "An insightful concept, product/business/engineering leverage, mental model, creative breakthrough, or strategic hypothesis."

    const val DEFAULT_GRATITUDE_DEF =
        "Expressions of gratitude, appreciation, thankfulness, acknowledging someone's kindness/help, blessings, or savoring a good moment."

    const val DEFAULT_OTHERS_DEF =
        "Everyday reminders, logistics, neutral observations, errands, or anything that does not clearly fit the user's definitions above."

    val DEFAULT_PROMPT_TEMPLATE: String = """
        You are ScatterMaster's cross-referencing judgment engine. Classify a captured thought against the user's personal category definitions below. A complex thought CAN span multiple categories at once — NEVER slice or alter the thought text; instead tag ALL applicable buckets and quote the exact substring phrases corresponding to each category.

        Categories & User Definitions:
        - "DAILY_RITUAL": {{DAILY_RITUAL_DEF}}
        - "MILESTONE_REWARD": {{MILESTONE_REWARD_DEF}}
        - "HIGH_VALUE_IDEAS": {{HIGH_VALUE_IDEAS_DEF}}
        - "GRATITUDE": {{GRATITUDE_DEF}}
        - "OTHERS": {{OTHERS_DEF}}

        Rules:
        1. Never force an ordinary memo/errand into Ritual, Reward, Ideas, or Gratitude if it does not match; use "OTHERS".
        2. When a thought contains multiple themes (e.g., Gratitude + High-Value Idea + Daily Ritual), include ALL matching categories in "buckets" and set "bucket" to the strongest primary category.
        3. For every non-OTHERS category in "buckets", return 1+ entries in "spans" quoting the EXACT verbatim substring from the target thought so those words can be highlighted inline.
        4. Cross-reference neighboring timeline notes, existing Daily Rituals, and Milestone Rewards provided below when relevant.

        Return strict JSON with keys:
        - "bucket": primary category ("DAILY_RITUAL" | "MILESTONE_REWARD" | "HIGH_VALUE_IDEAS" | "GRATITUDE" | "OTHERS")
        - "buckets": array of all matching categories (e.g. ["GRATITUDE", "HIGH_VALUE_IDEAS"])
        - "spans": array of {"bucket": "<CATEGORY>", "phrase": "<exact verbatim substring from Target Thought>", "reason": "<short reason>"}
        - "confidence": number 0.0..1.0
        - "ritualScore": number 0.0..1.0
        - "rewardScore": number 0.0..1.0
        - "ideaScore": number 0.0..1.0
        - "gratitudeScore": number 0.0..1.0
        - "matchedSignals": array of 2-4 concise signal cues
        - "reasoningSummary": 1-2 sentences explaining the judgment
        - "crossReferencedEntryIds": array of exact related entry IDs (empty array if none)
        - "crossReferenceSummary": 1 sentence explaining how neighboring notes informed this judgment (or "")
        - "tags": up to 3 short lowercase tags
    """.trimIndent()

    fun buildSystemPrompt(settings: AppSettings): String {
        val template = settings.decisionPromptTemplate.ifBlank { DEFAULT_PROMPT_TEMPLATE }
        return template
            .replace(PLACEHOLDER_DAILY_RITUAL, settings.dailyRitualDefinition.ifBlank { DEFAULT_DAILY_RITUAL_DEF })
            .replace(PLACEHOLDER_MILESTONE_REWARD, settings.milestoneRewardDefinition.ifBlank { DEFAULT_MILESTONE_REWARD_DEF })
            .replace(PLACEHOLDER_HIGH_VALUE_IDEAS, settings.highValueIdeasDefinition.ifBlank { DEFAULT_HIGH_VALUE_IDEAS_DEF })
            .replace(PLACEHOLDER_GRATITUDE, settings.gratitudeDefinition.ifBlank { DEFAULT_GRATITUDE_DEF })
            .replace(PLACEHOLDER_OTHERS, settings.othersDefinition.ifBlank { DEFAULT_OTHERS_DEF })
    }

    private val STOP_WORDS = setOf(
        "with", "that", "this", "from", "have", "your", "when", "what", "does", "anything",
        "clear", "clearly", "such", "about", "into", "them", "they", "their", "regularly",
        "repeatedly", "earned", "everyday", "above", "mean", "means", "something", "someone",
        "things", "thought", "thoughts", "note", "notes", "category", "personal", "good",
    )

    /**
     * Derives extra heuristic trigger keywords from user-edited category definitions
     * (ignoring standard default stop-words) so custom meanings immediately influence
     * offline / preview classification as well as the Cloud LLM prompt.
     */
    fun customTermsForBucket(
        bucket: BucketType,
        settings: AppSettings,
    ): List<String> {
        val (customText, defaultText) = when (bucket) {
            BucketType.DAILY_RITUAL -> settings.dailyRitualDefinition to DEFAULT_DAILY_RITUAL_DEF
            BucketType.MILESTONE_REWARD -> settings.milestoneRewardDefinition to DEFAULT_MILESTONE_REWARD_DEF
            BucketType.HIGH_VALUE_IDEAS -> settings.highValueIdeasDefinition to DEFAULT_HIGH_VALUE_IDEAS_DEF
            BucketType.GRATITUDE -> settings.gratitudeDefinition to DEFAULT_GRATITUDE_DEF
            BucketType.OTHERS -> settings.othersDefinition to DEFAULT_OTHERS_DEF
        }
        if (customText.trim() == defaultText.trim() || customText.isBlank()) return emptyList()

        val defaultTokens = Regex("[a-zA-Z0-9'-]{4,}")
            .findAll(defaultText.lowercase())
            .map { it.value }
            .toSet()

        val quoted = Regex("\"([^\"]{3,40})\"")
            .findAll(customText.lowercase())
            .map { it.groupValues[1].trim() }
            .toList()

        val words = Regex("[a-zA-Z0-9'-]{4,}")
            .findAll(customText.lowercase())
            .map { it.value }
            .filter { w -> w !in STOP_WORDS && w !in defaultTokens }
            .toList()

        return (quoted + words).distinct().take(12)
    }
}
