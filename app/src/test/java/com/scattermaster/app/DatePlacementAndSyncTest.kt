package com.scattermaster.app

import com.scattermaster.app.ai.DateAndPlacementResolver
import com.scattermaster.app.data.model.BucketType
import com.scattermaster.app.data.model.CaptureEntry
import com.scattermaster.app.data.model.CaptureSource
import com.scattermaster.app.data.model.DailyRitual
import com.scattermaster.app.data.model.TimeBlock
import com.scattermaster.app.sync.ScatterSyncEngine
import com.scattermaster.app.sync.SyncEnvelope
import com.scattermaster.app.sync.SyncTombstone
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.ZoneOffset

class DatePlacementAndSyncTest {

    @Test
    fun `anchors pasted note to explicit mentioned date and links related existing ritual`() {
        val anchorNow = LocalDate.of(2026, 12, 2)
            .atTime(10, 0)
            .atZone(ZoneOffset.UTC)
            .toInstant()
            .toEpochMilli()

        val existing = listOf(
            CaptureEntry(
                id = "e-1",
                rawText = "Every morning take a 10-minute walk before email",
                createdAtEpochMs = anchorNow - 86_400_000L,
                updatedAtEpochMs = anchorNow - 86_400_000L,
                localDate = "2026-12-01",
                hourOfDay = 8,
                dayOfWeek = 2,
                timeBlock = TimeBlock.MORNING,
                source = CaptureSource.VOICE_WAKE,
                bucket = BucketType.DAILY_RITUAL,
            ),
        )
        val rituals = listOf(
            DailyRitual(
                id = "r-1",
                title = "10-minute morning walk before email",
                cueWindow = "Morning",
                createdAtEpochMs = anchorNow - 86_400_000L,
            ),
        )

        val result = DateAndPlacementResolver.resolve(
            rawText = "Nov 28 morning: noticed two design breakthroughs during the 10-minute walk",
            existingEntries = existing,
            rituals = rituals,
            rewards = emptyList(),
            nowEpochMs = anchorNow,
            zoneId = ZoneOffset.UTC,
        )

        assertEquals("2026-11-28", result.resolvedLocalDate)
        assertEquals(8, result.resolvedHour)
        assertTrue(result.mentionedDateCue?.contains("Nov 28", ignoreCase = true) == true)
        assertTrue(result.relatedEntryIds.contains("e-1"))
        assertTrue(result.placementSummary.contains("Daily Ritual"))
    }

    @Test
    fun `resolves yesterday and explicit clock time`() {
        val anchorNow = LocalDate.of(2026, 12, 2)
            .atTime(14, 0)
            .atZone(ZoneOffset.UTC)
            .toInstant()
            .toEpochMilli()

        val result = DateAndPlacementResolver.resolve(
            rawText = "Yesterday at 7:45 pm reward myself with warm tea after finishing notes",
            existingEntries = emptyList(),
            rituals = emptyList(),
            rewards = emptyList(),
            nowEpochMs = anchorNow,
            zoneId = ZoneOffset.UTC,
        )

        assertEquals("2026-12-01", result.resolvedLocalDate)
        assertEquals(19, result.resolvedHour)
    }

    @Test
    fun `sync merge keeps newer edits and honors tombstones across devices`() {
        val androidEntry1 = CaptureEntry(
            id = "1",
            rawText = "Older text",
            createdAtEpochMs = 1000L,
            updatedAtEpochMs = 1000L,
            localDate = "2026-12-02",
            hourOfDay = 8,
            dayOfWeek = 3,
            timeBlock = TimeBlock.MORNING,
            source = CaptureSource.MANUAL,
            bucket = BucketType.DAILY_RITUAL,
        )
        val macEntry1Updated = androidEntry1.copy(
            rawText = "Updated on macOS",
            updatedAtEpochMs = 5000L,
            deviceOrigin = "macOS",
        )
        val deletedOnAndroid = androidEntry1.copy(
            id = "2",
            rawText = "Deleted thought",
            updatedAtEpochMs = 2000L,
        )

        val local = SyncEnvelope(
            syncedAtEpochMs = 6000L,
            originDevice = "Android",
            entries = listOf(androidEntry1),
            tombstones = listOf(SyncTombstone("2", "entry", deletedAtEpochMs = 4000L)),
        )
        val remote = SyncEnvelope(
            syncedAtEpochMs = 5500L,
            originDevice = "macOS",
            entries = listOf(macEntry1Updated, deletedOnAndroid),
        )

        val merged = ScatterSyncEngine.merge(local, remote, "Android")
        assertEquals(1, merged.entries.size)
        assertEquals("Updated on macOS", merged.entries.first().rawText)
        assertFalse(merged.entries.any { it.id == "2" })
    }
}
