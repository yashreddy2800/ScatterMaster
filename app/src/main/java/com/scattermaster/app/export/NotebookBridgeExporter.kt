package com.scattermaster.app.export

import com.scattermaster.app.data.model.BucketType
import com.scattermaster.app.data.model.CaptureWithTrace
import com.scattermaster.app.data.model.DailyRitual
import com.scattermaster.app.data.model.MilestoneReward
import com.scattermaster.app.data.model.NotebookExportFormat
import com.scattermaster.app.data.model.RitualCheckIn
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Serializable
data class ExportEntryPayload(
    val id: String,
    val rawText: String,
    val createdAtIso: String,
    val createdAtEpochMs: Long,
    val localDate: String,
    val hourOfDay: Int,
    val timeBlock: String,
    val source: String,
    val audioDeviceName: String?,
    val bucket: String,
    val tags: List<String>,
    val syncedToNotebook: Boolean,
    val notebookPageRef: String?,
    val classificationTrace: com.scattermaster.app.data.model.ClassificationTrace?,
)

@Serializable
data class FullExportBundle(
    val exportedAtIso: String,
    val totalEntries: Int,
    val entries: List<ExportEntryPayload>,
    val dailyRituals: List<DailyRitual>,
    val recentCheckIns: List<RitualCheckIn>,
    val milestoneRewards: List<MilestoneReward>,
)

object NotebookBridgeExporter {
    private val json = Json {
        prettyPrint = true
        encodeDefaults = true
    }

    private val timeFormatter = DateTimeFormatter.ofPattern("HH:mm")
    private val dateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

    fun export(
        format: NotebookExportFormat,
        items: List<CaptureWithTrace>,
        rituals: List<DailyRitual>,
        checkIns: List<RitualCheckIn>,
        rewards: List<MilestoneReward>,
        includeTracesInMarkdown: Boolean = true,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): String = when (format) {
        NotebookExportFormat.PLAIN_TEXT_DIGEST -> buildPlainTextDigest(items, zoneId)
        NotebookExportFormat.STRUCTURED_MARKDOWN -> buildStructuredMarkdown(
            items, rituals, checkIns, rewards, includeTracesInMarkdown, zoneId,
        )
        NotebookExportFormat.FULL_JSON -> buildFullJson(items, rituals, checkIns, rewards, zoneId)
    }

    private fun buildPlainTextDigest(
        items: List<CaptureWithTrace>,
        zoneId: ZoneId,
    ): String = buildString {
        appendLine("SCATTERMASTER NOTEBOOK BRIDGE DIGEST")
        appendLine("Generated: ${dateTimeFormatter.format(Instant.now().atZone(zoneId))}")
        appendLine()

        val grouped = items.sortedBy { it.entry.createdAtEpochMs }.groupBy { it.entry.localDate }
        if (grouped.isEmpty()) {
            appendLine("(No captured thoughts yet)")
            return@buildString
        }

        grouped.forEach { (date, dayItems) ->
            appendLine("=== $date ===")
            dayItems.forEach { (entry, _) ->
                val clock = timeFormatter.format(Instant.ofEpochMilli(entry.createdAtEpochMs).atZone(zoneId))
                val bucketTag = if (entry.bucket == BucketType.DAILY_RITUAL) "RITUAL" else "REWARD"
                val syncTag = if (entry.syncedToNotebook) {
                    "[x ${entry.notebookPageRef ?: "in book"}]"
                } else {
                    "[ ]"
                }
                appendLine("$syncTag [$clock] [$bucketTag] ${entry.rawText}")
                appendLine("    Source: ${entry.source.displayName}${entry.audioDeviceName?.let { " ($it)" } ?: ""} | Block: ${entry.timeBlock.label}")
            }
            appendLine()
        }
    }.trimEnd()

    private fun buildStructuredMarkdown(
        items: List<CaptureWithTrace>,
        rituals: List<DailyRitual>,
        checkIns: List<RitualCheckIn>,
        rewards: List<MilestoneReward>,
        includeTraces: Boolean,
        zoneId: ZoneId,
    ): String = buildString {
        appendLine("# ScatterMaster Synthesis & Notebook Reconciliation")
        appendLine()
        appendLine("- Exported: `${Instant.now().atZone(zoneId)}`")
        appendLine("- Total Captures: ${items.size}")
        appendLine("- Synced to Physical Notebook: ${items.count { it.entry.syncedToNotebook }} / ${items.size}")
        appendLine()

        appendLine("## Captured Thoughts")
        if (items.isEmpty()) {
            appendLine("_No entries recorded yet._")
        } else {
            items.sortedByDescending { it.entry.createdAtEpochMs }.forEach { (entry, trace) ->
                val stamp = dateTimeFormatter.format(Instant.ofEpochMilli(entry.createdAtEpochMs).atZone(zoneId))
                val check = if (entry.syncedToNotebook) "x" else " "
                val pageSuffix = entry.notebookPageRef?.let { " (Notebook `$it`)" } ?: ""
                appendLine("- [$check] **$stamp** (${entry.timeBlock.label}) — **${entry.bucket.displayName}** — ${entry.rawText}$pageSuffix")
                appendLine("  - Capture source: ${entry.source.displayName}${entry.audioDeviceName?.let { " ($it)" } ?: ""}")
                if (includeTraces && trace != null) {
                    appendLine("  - AI Trace (`${trace.engine}`, confidence ${(trace.confidence * 100).toInt()}%): ${trace.reasoningSummary}")
                    appendLine("  - Matched signals: ${trace.matchedSignals.joinToString("; ")}")
                    if (trace.wasManuallyOverridden) {
                        appendLine("  - Manual override: ${trace.initialBucket.displayName} -> ${trace.finalBucket.displayName}${trace.overrideReason?.let { " ($it)" } ?: ""}")
                    }
                }
            }
        }
        appendLine()

        appendLine("## Active Daily Rituals (${rituals.count { it.isActive }})")
        rituals.forEach { ritual ->
            appendLine("- **${ritual.title}** — Cue: _${ritual.cueWindow}_ | Streak: ${ritual.currentStreak}d (Best: ${ritual.bestStreak}d)")
        }
        appendLine()

        appendLine("## Milestone Rewards (${rewards.size})")
        rewards.forEach { reward ->
            appendLine("- **${reward.title}** [${reward.status.label}] — Milestone: ${reward.milestoneTitle} (${reward.completedSteps}/${reward.targetSteps})")
        }
        if (checkIns.isNotEmpty()) {
            appendLine()
            appendLine("## Recent End-of-Day Ritual Check-Ins")
            checkIns.take(14).forEach { checkIn ->
                val note = if (checkIn.reflectionNote.isNotBlank()) " — \"${checkIn.reflectionNote}\"" else ""
                appendLine("- ${checkIn.dateIso}: ${checkIn.status.label}$note")
            }
        }
    }.trimEnd()

    private fun buildFullJson(
        items: List<CaptureWithTrace>,
        rituals: List<DailyRitual>,
        checkIns: List<RitualCheckIn>,
        rewards: List<MilestoneReward>,
        zoneId: ZoneId,
    ): String {
        val payloads = items.map { (entry, trace) ->
            ExportEntryPayload(
                id = entry.id,
                rawText = entry.rawText,
                createdAtIso = Instant.ofEpochMilli(entry.createdAtEpochMs).atZone(zoneId).toString(),
                createdAtEpochMs = entry.createdAtEpochMs,
                localDate = entry.localDate,
                hourOfDay = entry.hourOfDay,
                timeBlock = entry.timeBlock.name,
                source = entry.source.name,
                audioDeviceName = entry.audioDeviceName,
                bucket = entry.bucket.name,
                tags = entry.tags,
                syncedToNotebook = entry.syncedToNotebook,
                notebookPageRef = entry.notebookPageRef,
                classificationTrace = trace,
            )
        }
        val bundle = FullExportBundle(
            exportedAtIso = Instant.now().atZone(zoneId).toString(),
            totalEntries = payloads.size,
            entries = payloads,
            dailyRituals = rituals,
            recentCheckIns = checkIns,
            milestoneRewards = rewards,
        )
        return json.encodeToString(bundle)
    }
}
