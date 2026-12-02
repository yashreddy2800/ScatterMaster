package com.scattermaster.app

import com.scattermaster.app.ai.CrossReferenceContextBuilder
import com.scattermaster.app.data.model.BucketType
import com.scattermaster.app.data.model.CaptureEntry
import com.scattermaster.app.data.model.CaptureSource
import com.scattermaster.app.data.model.DailyRitual
import com.scattermaster.app.data.model.DetectedApiProvider
import com.scattermaster.app.data.model.MilestoneReward
import com.scattermaster.app.data.model.RewardStatus
import com.scattermaster.app.data.model.TimeBlock
import com.scattermaster.app.stt.DynamicModelCatalogFetcher
import com.scattermaster.app.stt.LocalModelKind
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CrossRefAndCatalogTest {

    @Test
    fun `crossReferenceContext gathers previous, forward, and topically related entries plus rituals and rewards`() {
        val prev = CaptureEntry(
            id = "e-prev",
            rawText = "Every morning run 5k around the lake without headphones",
            createdAtEpochMs = 1_000L,
            updatedAtEpochMs = 1_000L,
            localDate = "2026-12-01",
            hourOfDay = 7,
            dayOfWeek = 2,
            timeBlock = TimeBlock.MORNING,
            source = CaptureSource.MANUAL,
            bucket = BucketType.DAILY_RITUAL,
        )
        val forward = CaptureEntry(
            id = "e-fwd",
            rawText = "Claim brunch after sub-25-minute 5k race",
            createdAtEpochMs = 3_000L,
            updatedAtEpochMs = 3_000L,
            localDate = "2026-12-03",
            hourOfDay = 10,
            dayOfWeek = 4,
            timeBlock = TimeBlock.MORNING,
            source = CaptureSource.MANUAL,
            bucket = BucketType.MILESTONE_REWARD,
        )
        val ritual = DailyRitual(
            id = "r-1",
            title = "Morning lake 5k training",
            cueWindow = "Dawn",
            createdAtEpochMs = 900L,
        )
        val reward = MilestoneReward(
            id = "rw-1",
            title = "Celebratory brunch",
            milestoneTitle = "Sub-25-minute 5k",
            targetSteps = 5,
            completedSteps = 4,
            status = RewardStatus.LOCKED,
            createdAtEpochMs = 950L,
        )

        val ctx = CrossReferenceContextBuilder.build(
            rawText = "Finally hit sub-25-minute 5k at the lake today",
            targetTimestampMs = 2_000L,
            allEntries = listOf(prev, forward),
            rituals = listOf(ritual),
            rewards = listOf(reward),
        )

        assertEquals(2, ctx.referencedCandidates.size)
        assertTrue(ctx.promptContextBlock.contains("e-prev"))
        assertTrue(ctx.promptContextBlock.contains("e-fwd"))
        assertTrue(ctx.promptContextBlock.contains("Morning lake 5k training"))
        assertTrue(ctx.promptContextBlock.contains("Celebratory brunch"))
    }

    @Test
    fun `dynamic catalog fetcher parses streaming and offline sherpa-onnx release archives`() {
        val streaming = DynamicModelCatalogFetcher.parseArchiveAsset(
            assetName = "sherpa-onnx-streaming-zipformer-en-20M-2023-02-17.tar.bz2",
            downloadUrl = "https://example.com/streaming.tar.bz2",
            sizeBytes = 127_887_156L,
        )
        assertNotNull(streaming)
        assertTrue(streaming!!.trueStreaming)
        assertEquals(LocalModelKind.STREAMING_TRANSDUCER, streaming.kind)

        val moonshine = DynamicModelCatalogFetcher.parseArchiveAsset(
            assetName = "sherpa-onnx-moonshine-base-en-int8.tar.bz2",
            downloadUrl = "https://example.com/moonshine.tar.bz2",
            sizeBytes = 215_000_000L,
        )
        assertNotNull(moonshine)
        assertFalse(moonshine!!.trueStreaming)
        assertEquals(LocalModelKind.MOONSHINE, moonshine.kind)
    }

    @Test
    fun `separate key detection distinguishes transcription keys and ai keys`() {
        assertEquals(DetectedApiProvider.GROQ, DetectedApiProvider.detectForTranscription("gsk_abc123"))
        assertEquals(DetectedApiProvider.GEMINI, DetectedApiProvider.detectForTranscription("AIzaSy123"))
        assertEquals(DetectedApiProvider.UNKNOWN, DetectedApiProvider.detectForTranscription("sk-or-v1-123"))
        assertEquals(DetectedApiProvider.OPENROUTER, DetectedApiProvider.detectForAi("sk-or-v1-123"))
        assertEquals(DetectedApiProvider.OPENAI, DetectedApiProvider.detectForAi("sk-proj-123"))
    }
}
