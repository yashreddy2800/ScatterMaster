package com.scattermaster.app

import com.scattermaster.app.ai.TranscriptRewordingEngine
import com.scattermaster.app.capture.BubbleSnooze
import com.scattermaster.app.capture.NativeContinuousSession
import com.scattermaster.app.capture.WakePhraseMatcher
import com.scattermaster.app.stt.LocalModelCatalog
import com.scattermaster.app.stt.LocalModelKind
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class Phase5MechanicsTest {

    @Test
    fun `shake detector triggers only after two sharp peaks inside window and respects cooldown`() {
        var triggers = 0
        val detector = BubbleSnooze.ShakeDetector { triggers++ }

        // Below threshold (< 2.2g -> < ~21.6 m/s^2)
        assertFalse(detector.onAccelerationSample(0f, 9.8f, 0f, nowMs = 1000L))
        assertEquals(0, triggers)

        // First sharp shake peak (~2.6g)
        assertFalse(detector.onAccelerationSample(25.5f, 0f, 0f, nowMs = 1200L))
        // Debounced bounce < 120ms ignored
        assertFalse(detector.onAccelerationSample(25.5f, 0f, 0f, nowMs = 1250L))
        assertEquals(0, triggers)

        // Second sharp shake peak within 800ms -> triggers
        assertTrue(detector.onAccelerationSample(-25.5f, 0f, 0f, nowMs = 1450L))
        assertEquals(1, triggers)

        // Immediate extra peak inside 1000ms cooldown ignored
        assertFalse(detector.onAccelerationSample(28f, 0f, 0f, nowMs = 1700L))
        assertEquals(1, triggers)
    }

    @Test
    fun `native continuous segment accumulator stitches segments cleanly`() {
        val acc = NativeContinuousSession.SegmentAccumulator()
        assertEquals("walk without", acc.previewWith("walk without"))
        acc.commitSegment("walk without earbuds")
        assertEquals("walk without earbuds", acc.fullText())

        assertEquals("walk without earbuds after lunch", acc.previewWith("after lunch"))
        acc.commitSegment("after lunch stop notepad")
        val cleaned = WakePhraseMatcher.stripTrailingStopPhrase(acc.fullText(), "stop notepad")
        assertEquals("walk without earbuds after lunch", cleaned)
    }

    @Test
    fun `wake phrase matcher detects hey notebook variants as well as hey notepad`() {
        val r1 = WakePhraseMatcher.match("Hey notebook remind me to stretch", "hey notepad")
        assertTrue(r1.matched)
        assertEquals("remind me to stretch", r1.trailingThought)

        val r2 = WakePhraseMatcher.match("ok notebook", "hey notepad")
        assertTrue(r2.matched)
    }

    @Test
    fun `rewording sanitizer strips wrapper quotes and rejects hallucinated bloat`() {
        val raw = "morning walk tomorrow"
        assertEquals(
            "Morning walk tomorrow.",
            TranscriptRewordingEngine.sanitizeOutput("\"Morning walk tomorrow.\"", raw),
        )
        // Reject extreme hallucination > 2.5x + 80 chars
        val bloated = "A".repeat(250)
        assertEquals(raw, TranscriptRewordingEngine.sanitizeOutput(bloated, raw))
        // Reject blank/empty output
        assertEquals(raw, TranscriptRewordingEngine.sanitizeOutput("   ", raw))
    }

    @Test
    fun `local catalog preserves existing sherpa models and adds native plus picovoice cheetah`() {
        val ids = LocalModelCatalog.CURATED_MODELS.map { it.id }.toSet()
        assertTrue("kroko-en" in ids)
        assertTrue("android-native-speech-continuous" in ids)
        assertTrue("cheetah-en" in ids)

        val nativeSpec = LocalModelCatalog.CURATED_MODELS.first { it.id == "android-native-speech-continuous" }
        assertEquals(LocalModelKind.NATIVE_SPEECH_RECOGNIZER, nativeSpec.kind)
        assertTrue(nativeSpec.trueStreaming)
        assertEquals("Built-in (0 MB)", nativeSpec.displaySizeLabel)

        val cheetahSpec = LocalModelCatalog.CURATED_MODELS.first { it.id == "cheetah-en" }
        assertEquals(LocalModelKind.PICOVOICE_CHEETAH, cheetahSpec.kind)
        assertTrue(cheetahSpec.trueStreaming)
    }
}
