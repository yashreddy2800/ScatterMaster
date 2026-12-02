package com.scattermaster.app.data.model

import kotlinx.serialization.Serializable

@Serializable
enum class ThemePreference(val label: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark"),
}

@Serializable
enum class BucketType(val displayName: String) {
    DAILY_RITUAL("Daily Ritual"),
    MILESTONE_REWARD("Milestone Reward"),
}

@Serializable
enum class CaptureSource(val displayName: String, val isVoice: Boolean) {
    VOICE_WAKE("Voice Wake", true),
    EARBUD("Earbuds", true),
    FLOATING_BUBBLE("Floating Bubble", true),
    ASSISTANT_SWIPE("Assistant Swipe", true),
    GESTURE_LEFT("Bottom-Left Pull", false),
    GESTURE_RIGHT("Bottom-Right Pull", false),
    QUICK_TILE("Quick Tile", false),
    MANUAL("Notepad", false),
    PHOTO_OCR("Photo Import", false),
    VIDEO_NOTE("Video Import", true),
    EXTERNAL_IMPORT("Text Import", false),
    MAC_DESKTOP("macOS App", false),
}

@Serializable
enum class TimeBlock(val label: String, val hoursLabel: String) {
    DAWN("Dawn", "04:00 - 06:59"),
    MORNING("Morning", "07:00 - 11:59"),
    MIDDAY("Midday", "12:00 - 13:59"),
    AFTERNOON("Afternoon", "14:00 - 17:59"),
    EVENING("Evening", "18:00 - 21:59"),
    LATE_NIGHT("Late Night", "22:00 - 03:59");

    companion object {
        fun fromHour(hour: Int): TimeBlock = when (hour) {
            in 4..6 -> DAWN
            in 7..11 -> MORNING
            in 12..13 -> MIDDAY
            in 14..17 -> AFTERNOON
            in 18..21 -> EVENING
            else -> LATE_NIGHT
        }
    }
}

@Serializable
enum class RitualCheckStatus(val label: String) {
    FOLLOWED("Followed"),
    PARTIAL("Partial"),
    MISSED("Missed"),
}

@Serializable
enum class RewardStatus(val label: String) {
    LOCKED("In Progress"),
    READY_TO_CLAIM("Unlocked"),
    CLAIMED("Claimed"),
}

@Serializable
enum class NotebookExportFormat(val label: String, val fileExtension: String) {
    PLAIN_TEXT_DIGEST("Notebook Digest (.txt)", "txt"),
    STRUCTURED_MARKDOWN("Structured Markdown (.md)", "md"),
    FULL_JSON("Full AI Analysis (.json)", "json"),
}

@Serializable
data class ClassificationTrace(
    val id: String,
    val entryId: String,
    val engine: String,
    val modelVersion: String,
    val initialBucket: BucketType,
    val finalBucket: BucketType,
    val confidence: Float,
    val ritualScore: Float,
    val rewardScore: Float,
    val matchedSignals: List<String>,
    val reasoningSummary: String,
    val latencyMs: Long,
    val classifiedAtEpochMs: Long,
    val wasManuallyOverridden: Boolean = false,
    val overrideReason: String? = null,
    val overriddenAtEpochMs: Long? = null,
    val mentionedDateCue: String? = null,
    val dateResolutionSummary: String? = null,
    val placementSummary: String? = null,
    val crossReferencedEntryIds: List<String> = emptyList(),
    val crossReferenceSummary: String? = null,
)

@Serializable
data class CaptureEntry(
    val id: String,
    val rawText: String,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
    val localDate: String,
    val hourOfDay: Int,
    val dayOfWeek: Int,
    val timeBlock: TimeBlock,
    val source: CaptureSource,
    val audioDeviceName: String? = null,
    val bucket: BucketType,
    val tags: List<String> = emptyList(),
    val syncedToNotebook: Boolean = false,
    val notebookPageRef: String? = null,
    val promotedRitualId: String? = null,
    val promotedRewardId: String? = null,
    val deviceOrigin: String = "Android",
    val mediaSummary: String? = null,
    val relatedEntryIds: List<String> = emptyList(),
    val audioFilePath: String? = null,
    val transcriptionEngine: String? = null,
)

data class CaptureWithTrace(
    val entry: CaptureEntry,
    val trace: ClassificationTrace?,
)

@Serializable
data class DailyRitual(
    val id: String,
    val title: String,
    val cueWindow: String,
    val sourceEntryId: String? = null,
    val currentStreak: Int = 0,
    val bestStreak: Int = 0,
    val isActive: Boolean = true,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long = createdAtEpochMs,
)

@Serializable
data class RitualCheckIn(
    val id: String,
    val ritualId: String,
    val dateIso: String,
    val status: RitualCheckStatus,
    val reflectionNote: String = "",
    val checkedInAtEpochMs: Long,
)

@Serializable
data class MilestoneReward(
    val id: String,
    val title: String,
    val milestoneTitle: String,
    val targetSteps: Int,
    val completedSteps: Int,
    val linkedRitualId: String? = null,
    val status: RewardStatus,
    val sourceEntryId: String? = null,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long = createdAtEpochMs,
    val unlockedAtEpochMs: Long? = null,
    val claimedAtEpochMs: Long? = null,
) {
    val progressFraction: Float
        get() = if (targetSteps <= 0) 0f else (completedSteps.toFloat() / targetSteps).coerceIn(0f, 1f)
}

@Serializable
data class AiSynthesisReport(
    val generatedAtEpochMs: Long,
    val engine: String,
    val headline: String,
    val keyThemes: List<String>,
    val timePatternInsight: String,
    val suggestedActions: List<String>,
)
