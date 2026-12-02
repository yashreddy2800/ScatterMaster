package com.scattermaster.app

import com.scattermaster.app.analytics.TimeAnalyticsEngine
import com.scattermaster.app.data.model.BucketType
import com.scattermaster.app.data.model.CaptureEntry
import com.scattermaster.app.data.model.CaptureSource
import com.scattermaster.app.data.model.CaptureWithTrace
import com.scattermaster.app.data.model.ClassificationTrace
import com.scattermaster.app.data.model.NotebookExportFormat
import com.scattermaster.app.data.model.TimeBlock
import com.scattermaster.app.export.NotebookBridgeExporter
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.ZoneOffset

class TimeAnalyticsAndExportTest {

    private fun sampleItem(
        id: String,
        hour: Int,
        source: CaptureSource,
        bucket: BucketType,
        text: String,
    ): CaptureWithTrace {
        val entry = CaptureEntry(
            id = id,
            rawText = text,
            createdAtEpochMs = 1_796_200_000_000L + hour * 3_600_000L,
            updatedAtEpochMs = 1_796_200_000_000L + hour * 3_600_000L,
            localDate = "2026-12-02",
            hourOfDay = hour,
            dayOfWeek = 3,
            timeBlock = TimeBlock.fromHour(hour),
            source = source,
            audioDeviceName = if (source.isVoice) "Pixel Buds" else null,
            bucket = bucket,
            tags = listOf("scatterfocus"),
            syncedToNotebook = false,
        )
        val trace = ClassificationTrace(
            id = "trace-$id",
            entryId = id,
            engine = "On-Device Scatterfocus Heuristic",
            modelVersion = "rules-v1.2",
            initialBucket = bucket,
            finalBucket = bucket,
            confidence = 0.9f,
            ritualScore = if (bucket == BucketType.DAILY_RITUAL) 0.9f else 0.1f,
            rewardScore = if (bucket == BucketType.MILESTONE_REWARD) 0.9f else 0.1f,
            matchedSignals = listOf("cadence cue"),
            reasoningSummary = "Transparent trace reason for $id",
            latencyMs = 2,
            classifiedAtEpochMs = entry.createdAtEpochMs,
        )
        return CaptureWithTrace(entry, trace)
    }

    @Test
    fun `summarizes time blocks, sources, and buckets accurately`() {
        val entries = listOf(
            sampleItem("1", 8, CaptureSource.EARBUD, BucketType.DAILY_RITUAL, "Morning walk").entry,
            sampleItem("2", 9, CaptureSource.GESTURE_LEFT, BucketType.DAILY_RITUAL, "Journal two lines").entry,
            sampleItem("3", 16, CaptureSource.GESTURE_RIGHT, BucketType.MILESTONE_REWARD, "Espresso reward").entry,
        )

        val summary = TimeAnalyticsEngine.summarize(entries)
        assertEquals(3, summary.totalCaptures)
        assertEquals(2, summary.ritualCaptures)
        assertEquals(1, summary.rewardCaptures)
        assertEquals(1, summary.voiceCaptures)
        assertEquals(2, summary.gestureCaptures)
        assertEquals(TimeBlock.MORNING, summary.peakTimeBlock)
        assertEquals(1, summary.activeDaysCount)
        assertEquals(1, summary.longestStreakDays)
    }

    @Test
    fun `exports plain text, markdown with trace, and full json`() {
        val items = listOf(
            sampleItem("1", 8, CaptureSource.VOICE_WAKE, BucketType.DAILY_RITUAL, "Walk before email"),
        )
        val txt = NotebookBridgeExporter.export(
            format = NotebookExportFormat.PLAIN_TEXT_DIGEST,
            items = items,
            rituals = emptyList(),
            checkIns = emptyList(),
            rewards = emptyList(),
            zoneId = ZoneOffset.UTC,
        )
        assertTrue(txt.contains("[RITUAL] Walk before email"))

        val md = NotebookBridgeExporter.export(
            format = NotebookExportFormat.STRUCTURED_MARKDOWN,
            items = items,
            rituals = emptyList(),
            checkIns = emptyList(),
            rewards = emptyList(),
            includeTracesInMarkdown = true,
            zoneId = ZoneOffset.UTC,
        )
        assertTrue(md.contains("Transparent trace reason for 1"))

        val jsonOut = NotebookBridgeExporter.export(
            format = NotebookExportFormat.FULL_JSON,
            items = items,
            rituals = emptyList(),
            checkIns = emptyList(),
            rewards = emptyList(),
            zoneId = ZoneOffset.UTC,
        )
        assertTrue(jsonOut.contains("\"createdAtEpochMs\""))
        assertTrue(jsonOut.contains("\"classificationTrace\""))
    }
}
