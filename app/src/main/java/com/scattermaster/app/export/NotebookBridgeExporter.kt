package com.scattermaster.app.export

import com.scattermaster.app.data.model.BucketType
import com.scattermaster.app.data.model.CaptureEntry
import com.scattermaster.app.data.model.CaptureSource
import com.scattermaster.app.data.model.CaptureWithTrace
import com.scattermaster.app.data.model.ClassificationTrace
import com.scattermaster.app.data.model.DailyRitual
import com.scattermaster.app.data.model.ExportDatePreset
import com.scattermaster.app.data.model.MilestoneReward
import com.scattermaster.app.data.model.NotebookExportFormat
import com.scattermaster.app.data.model.RitualCheckIn
import com.scattermaster.app.data.model.TimeBlock
import com.scattermaster.app.sync.SyncEnvelope
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Serializable
data class ExportEntryPayload(
    val id: String,
    val rawText: String,
    val createdAtIso: String,
    val createdAtEpochMs: Long? = null,
    val localDate: String? = null,
    val hourOfDay: Int? = null,
    val timeBlock: String? = null,
    val source: String? = null,
    val audioDeviceName: String? = null,
    val bucket: String? = null,
    val tags: List<String> = emptyList(),
    val syncedToNotebook: Boolean = false,
    val notebookPageRef: String? = null,
    val classificationTrace: ClassificationTrace? = null,
)

@Serializable
data class FullExportBundle(
    val schemaVersion: Int = 2,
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
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val compactJson = Json {
        prettyPrint = false
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val timeFormatter = DateTimeFormatter.ofPattern("HH:mm")
    private val dateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

    fun mimeTypeFor(format: NotebookExportFormat): String = when (format) {
        NotebookExportFormat.FULL_JSON -> "application/json"
        NotebookExportFormat.JSON_LINES -> "application/x-ndjson"
        NotebookExportFormat.CSV_SPREADSHEET -> "text/csv"
        NotebookExportFormat.STRUCTURED_MARKDOWN -> "text/markdown"
        NotebookExportFormat.PLAIN_TEXT_DIGEST -> "text/plain"
    }

    fun resolveDateRange(
        preset: ExportDatePreset,
        customStartDateIso: String? = null,
        customEndDateIso: String? = null,
        today: LocalDate = LocalDate.now(),
    ): Pair<LocalDate?, LocalDate?> = when (preset) {
        ExportDatePreset.ALL -> null to null
        ExportDatePreset.LAST_30_DAYS -> today.minusDays(29) to today
        ExportDatePreset.LAST_7_DAYS -> today.minusDays(6) to today
        ExportDatePreset.TODAY -> today to today
        ExportDatePreset.PREVIOUS_DAY -> {
            val prev = today.minusDays(1)
            prev to prev
        }
        ExportDatePreset.CUSTOM_RANGE -> {
            val start = customStartDateIso?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            val end = customEndDateIso?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            if (start != null && end != null && start.isAfter(end)) end to start else start to end
        }
    }

    fun filterForExport(
        items: List<CaptureWithTrace>,
        preset: ExportDatePreset,
        customStartDateIso: String? = null,
        customEndDateIso: String? = null,
        bucketFilter: BucketType? = null,
        today: LocalDate = LocalDate.now(),
    ): List<CaptureWithTrace> {
        val (startDate, endDate) = resolveDateRange(preset, customStartDateIso, customEndDateIso, today)
        return items.filter { item ->
            val matchesBucket = bucketFilter == null ||
                item.entry.bucket == bucketFilter ||
                bucketFilter in item.trace?.assignedBuckets.orEmpty()
            if (!matchesBucket) return@filter false
            if (startDate == null && endDate == null) return@filter true
            val entryDate = runCatching { LocalDate.parse(item.entry.localDate) }.getOrNull() ?: return@filter false
            val afterStart = startDate == null || !entryDate.isBefore(startDate)
            val beforeEnd = endDate == null || !entryDate.isAfter(endDate)
            afterStart && beforeEnd
        }
    }

    fun decodeImportEnvelope(rawJson: String): SyncEnvelope {
        val env = runCatching { json.decodeFromString<SyncEnvelope>(rawJson) }.getOrNull()
        if (env != null && (env.entries.isNotEmpty() || env.rituals.isNotEmpty() || env.rewards.isNotEmpty() || env.syncedSettings != null)) {
            return env
        }
        val bundle = json.decodeFromString<FullExportBundle>(rawJson)
        val entries = bundle.entries.map { row ->
            val epoch = row.createdAtEpochMs ?: System.currentTimeMillis()
            val hour = row.hourOfDay ?: 12
            val zdt = Instant.ofEpochMilli(epoch).atZone(ZoneId.systemDefault())
            val bucket = runCatching { BucketType.valueOf(row.bucket.orEmpty()) }.getOrDefault(BucketType.OTHERS)
            val timeBlock = runCatching { TimeBlock.valueOf(row.timeBlock.orEmpty()) }.getOrDefault(TimeBlock.fromHour(hour))
            val source = runCatching { CaptureSource.valueOf(row.source.orEmpty()) }.getOrDefault(CaptureSource.EXTERNAL_IMPORT)
            CaptureEntry(
                id = row.id,
                rawText = row.rawText,
                createdAtEpochMs = epoch,
                updatedAtEpochMs = epoch,
                localDate = row.localDate ?: zdt.toLocalDate().toString(),
                hourOfDay = hour,
                dayOfWeek = zdt.dayOfWeek.value,
                timeBlock = timeBlock,
                source = source,
                audioDeviceName = row.audioDeviceName,
                bucket = bucket,
                tags = row.tags,
                syncedToNotebook = row.syncedToNotebook,
                notebookPageRef = row.notebookPageRef,
                deviceOrigin = "Imported JSON",
            )
        }
        val traces = bundle.entries.mapNotNull { it.classificationTrace }
        return SyncEnvelope(
            schemaVersion = 2,
            syncedAtEpochMs = System.currentTimeMillis(),
            originDevice = "JSON Import",
            entries = entries,
            traces = traces,
            rituals = bundle.dailyRituals,
            checkIns = bundle.recentCheckIns,
            rewards = bundle.milestoneRewards,
        )
    }

    fun export(
        format: NotebookExportFormat,
        items: List<CaptureWithTrace>,
        rituals: List<DailyRitual>,
        checkIns: List<RitualCheckIn>,
        rewards: List<MilestoneReward>,
        includeTracesInMarkdown: Boolean = true,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): String = when (format) {
        NotebookExportFormat.FULL_JSON -> buildFullJson(items, rituals, checkIns, rewards, zoneId)
        NotebookExportFormat.JSON_LINES -> buildJsonLines(items, zoneId)
        NotebookExportFormat.CSV_SPREADSHEET -> buildCsv(items, includeTracesInMarkdown, zoneId)
        NotebookExportFormat.STRUCTURED_MARKDOWN -> buildStructuredMarkdown(
            items, rituals, checkIns, rewards, includeTracesInMarkdown, zoneId,
        )
        NotebookExportFormat.PLAIN_TEXT_DIGEST -> buildPlainTextDigest(items, zoneId)
    }

    private fun toPayload(
        item: CaptureWithTrace,
        includeTrace: Boolean,
        zoneId: ZoneId,
    ): ExportEntryPayload {
        val (entry, trace) = item
        return ExportEntryPayload(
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
            classificationTrace = if (includeTrace) trace else null,
        )
    }

    private fun buildFullJson(
        items: List<CaptureWithTrace>,
        rituals: List<DailyRitual>,
        checkIns: List<RitualCheckIn>,
        rewards: List<MilestoneReward>,
        zoneId: ZoneId,
    ): String {
        val payloads = items.map { toPayload(it, includeTrace = true, zoneId = zoneId) }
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

    private fun buildJsonLines(
        items: List<CaptureWithTrace>,
        zoneId: ZoneId,
    ): String = items.sortedBy { it.entry.createdAtEpochMs }.joinToString(separator = "\n") { item ->
        compactJson.encodeToString(toPayload(item, includeTrace = true, zoneId = zoneId))
    }

    private fun buildCsv(
        items: List<CaptureWithTrace>,
        includeTraces: Boolean,
        zoneId: ZoneId,
    ): String = buildString {
        appendLine("id,created_iso,local_date,hour,time_block,source,audio_device,primary_bucket,all_buckets,tags,raw_text,ai_reasoning,confidence")
        items.sortedBy { it.entry.createdAtEpochMs }.forEach { (entry, trace) ->
            val createdIso = Instant.ofEpochMilli(entry.createdAtEpochMs).atZone(zoneId).toString()
            val allBuckets = (trace?.assignedBuckets.orEmpty().ifEmpty { listOf(entry.bucket) })
                .joinToString("|") { it.name }
            val cols = listOf(
                entry.id,
                createdIso,
                entry.localDate,
                if (entry.hourOfDay < 0) "" else entry.hourOfDay.toString(),
                entry.timeBlock.name,
                entry.source.name,
                entry.audioDeviceName.orEmpty(),
                entry.bucket.name,
                allBuckets,
                entry.tags.joinToString("|"),
                entry.rawText,
                if (includeTraces) trace?.reasoningSummary.orEmpty() else "",
                if (includeTraces && trace != null) "%.2f".format(trace.confidence) else "",
            )
            appendLine(cols.joinToString(",") { csvEscape(it) })
        }
    }.trimEnd()

    private fun csvEscape(value: String): String {
        val clean = value.replace("\r\n", "\n")
        return if (clean.contains(',') || clean.contains('"') || clean.contains('\n')) {
            "\"" + clean.replace("\"", "\"\"") + "\""
        } else {
            clean
        }
    }

    private fun buildPlainTextDigest(
        items: List<CaptureWithTrace>,
        zoneId: ZoneId,
    ): String = buildString {
        appendLine("SCATTERMASTER THOUGHT DIGEST")
        appendLine("Generated: ${dateTimeFormatter.format(Instant.now().atZone(zoneId))}")
        appendLine()

        val grouped = items.sortedBy { it.entry.createdAtEpochMs }.groupBy { it.entry.localDate }
        if (grouped.isEmpty()) {
            appendLine("(No captured thoughts in this range)")
            return@buildString
        }

        grouped.forEach { (date, dayItems) ->
            appendLine("=== $date ===")
            dayItems.forEach { (entry, _) ->
                val clock = if (entry.hourOfDay < 0 || entry.timeBlock == TimeBlock.UNCLASSIFIED) {
                    "Time unclassified"
                } else {
                    timeFormatter.format(Instant.ofEpochMilli(entry.createdAtEpochMs).atZone(zoneId))
                }
                val bucketTag = when (entry.bucket) {
                    BucketType.DAILY_RITUAL -> "RITUAL"
                    BucketType.MILESTONE_REWARD -> "REWARD"
                    BucketType.HIGH_VALUE_IDEAS -> "IDEA"
                    BucketType.GRATITUDE -> "GRATITUDE"
                    BucketType.OTHERS -> "NOTE"
                }
                appendLine("[$clock] [$bucketTag] ${entry.rawText}")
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
        appendLine("# ScatterMaster Thought Synthesis")
        appendLine()
        appendLine("- Exported: `${Instant.now().atZone(zoneId)}`")
        appendLine("- Total Captures: ${items.size}")
        appendLine()

        appendLine("## Captured Thoughts")
        if (items.isEmpty()) {
            appendLine("_No entries recorded in this range._")
        } else {
            items.sortedByDescending { it.entry.createdAtEpochMs }.forEach { (entry, trace) ->
                val stamp = if (entry.hourOfDay < 0 || entry.timeBlock == TimeBlock.UNCLASSIFIED) {
                    entry.localDate
                } else {
                    dateTimeFormatter.format(Instant.ofEpochMilli(entry.createdAtEpochMs).atZone(zoneId))
                }
                appendLine("- **$stamp** (${entry.timeBlock.label}) — **${entry.bucket.displayName}** — ${entry.rawText}")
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
}
