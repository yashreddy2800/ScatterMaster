package com.scattermaster.app.ai

import com.scattermaster.app.data.model.CaptureEntry
import com.scattermaster.app.data.model.DailyRitual
import com.scattermaster.app.data.model.MilestoneReward
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class CrossReferenceContext(
    val referencedCandidates: List<CaptureEntry>,
    val rituals: List<DailyRitual>,
    val rewards: List<MilestoneReward>,
    val promptContextBlock: String,
)

/**
 * Gathers previous notes, forward/adjacent notes, topically related entries, Daily Rituals,
 * and Milestone Rewards so the AI engine classifies with full contextual awareness rather than guessing in isolation.
 */
object CrossReferenceContextBuilder {

    private val timeFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
    private val stopWords = setOf(
        "the", "and", "for", "with", "that", "this", "from", "have", "into", "about",
        "after", "before", "when", "what", "will", "just", "make", "more", "some",
    )

    fun build(
        rawText: String,
        targetEntryId: String? = null,
        targetTimestampMs: Long = System.currentTimeMillis(),
        allEntries: List<CaptureEntry>,
        rituals: List<DailyRitual>,
        rewards: List<MilestoneReward>,
        maxNotes: Int = 14,
    ): CrossReferenceContext {
        val others = allEntries.filter { it.id != targetEntryId }
        val sortedAsc = others.sortedBy { it.createdAtEpochMs }

        val previous = sortedAsc.filter { it.createdAtEpochMs <= targetTimestampMs }.takeLast(5)
        val forward = sortedAsc.filter { it.createdAtEpochMs > targetTimestampMs }.take(4)

        val targetTokens = tokenize(rawText)
        val related = others
            .map { entry -> entry to overlapScore(targetTokens, tokenize(entry.rawText)) }
            .filter { it.second > 0 }
            .sortedByDescending { it.second }
            .take(6)
            .map { it.first }

        val combined = LinkedHashMap<String, CaptureEntry>()
        (previous + forward + related)
            .take(maxNotes)
            .forEach { combined[it.id] = it }

        val selected = combined.values.sortedBy { it.createdAtEpochMs }
        val sb = StringBuilder()

        if (selected.isNotEmpty()) {
            sb.appendLine("Timeline Notes Available for Cross-Reference (previous, forward, and topically related):")
            selected.forEach { entry ->
                val ts = timeFmt.format(Instant.ofEpochMilli(entry.createdAtEpochMs).atZone(ZoneId.systemDefault()))
                val snippet = entry.rawText.replace('\n', ' ').take(180)
                sb.appendLine("- id=\"${entry.id}\" | $ts (${entry.timeBlock.label}) | bucket=${entry.bucket.name} | text=\"$snippet\"")
            }
        } else {
            sb.appendLine("Timeline Notes Available for Cross-Reference: (none yet)")
        }

        if (rituals.isNotEmpty()) {
            sb.appendLine()
            sb.appendLine("Existing Daily Rituals (Habits):")
            rituals.take(12).forEach { r ->
                sb.appendLine("- ritualId=\"${r.id}\" | title=\"${r.title.take(100)}\" | cue=\"${r.cueWindow}\" | streak=${r.currentStreak}")
            }
        }

        if (rewards.isNotEmpty()) {
            sb.appendLine()
            sb.appendLine("Existing Milestone Rewards:")
            rewards.take(12).forEach { rw ->
                sb.appendLine("- rewardId=\"${rw.id}\" | reward=\"${rw.title.take(90)}\" | milestone=\"${rw.milestoneTitle.take(90)}\" | progress=${rw.completedSteps}/${rw.targetSteps} (${rw.status.name})")
            }
        }

        return CrossReferenceContext(
            referencedCandidates = selected,
            rituals = rituals,
            rewards = rewards,
            promptContextBlock = sb.toString().trim(),
        )
    }

    private fun tokenize(text: String): Set<String> =
        text.lowercase()
            .split(Regex("[^a-z0-9]+"))
            .filter { it.length >= 3 && it !in stopWords }
            .toSet()

    private fun overlapScore(a: Set<String>, b: Set<String>): Int {
        if (a.isEmpty() || b.isEmpty()) return 0
        var hits = 0
        a.forEach { if (it in b) hits++ }
        return hits
    }
}
