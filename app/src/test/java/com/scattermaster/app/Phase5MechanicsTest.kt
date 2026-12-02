package com.scattermaster.app

import com.scattermaster.app.ai.TranscriptRewordingEngine
import com.scattermaster.app.capture.BubbleSnooze
import com.scattermaster.app.capture.NativeContinuousSession
import com.scattermaster.app.capture.SherpaKwsWakeEngine
import com.scattermaster.app.capture.WakePhraseMatcher
import com.scattermaster.app.stt.KwsCrashGuard
import com.scattermaster.app.stt.LocalModelCatalog
import com.scattermaster.app.stt.LocalModelKind
import com.scattermaster.app.stt.SherpaKwsCatalog
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File
import kotlin.io.path.createTempDirectory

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

    @Test
    fun `kws keyword file encoder writes only valid tokens without spaced at-tags`() {
        val tempDir = createTempDirectory("kws_test").toFile()
        try {
            val tokens = listOf(
                "<blk> 0",
                "\u2581HE 1",
                "Y 2",
                "\u2581NOT 3",
                "E 4",
                "P 5",
                "AD 6",
                "B 7",
                "O 8",
                "K 9",
            )
            File(tempDir, "tokens.txt").writeText(tokens.joinToString("\n"))
            val kwFile = SherpaKwsWakeEngine.buildKeywordsFile(tempDir, listOf("hey notepad", "hey notebook"))
            val lines = kwFile.readLines().filter { it.isNotBlank() }
            assertEquals(2, lines.size)
            assertTrue(lines.none { it.contains("@") })
            assertEquals("\u2581HE Y \u2581NOT E P AD", lines[0])
            assertEquals("\u2581HE Y \u2581NOT E B O O K", lines[1])
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `kws keyword encoder uses en phone ARPAbet lexicon when present`() {
        val tempDir = createTempDirectory("kws_phone_test").toFile()
        try {
            File(tempDir, "tokens.txt").writeText(
                listOf("HH 1", "EY1 2", "N 3", "OW1 4", "T 5", "P 6", "AE1 7", "AE2 8", "D 9", "B 10", "UH1 11", "K 12")
                    .joinToString("\n"),
            )
            File(tempDir, "en.phone").writeText(
                listOf(
                    "HEY HH EY1",
                    "NOTE N OW1 T",
                    "PAD P AE1 D",
                    "BOOK B UH1 K",
                    "NOTEPAD N OW1 T P AE2 D",
                ).joinToString("\n"),
            )
            val kwFile = SherpaKwsWakeEngine.buildKeywordsFile(tempDir, listOf("hey notepad", "hey notebook"))
            val lines = kwFile.readLines().filter { it.isNotBlank() }
            assertEquals(2, lines.size)
            assertEquals("HH EY1 N OW1 T P AE2 D @HEY_NOTEPAD", lines[0])
            assertEquals("HH EY1 N OW1 T B UH1 K @HEY_NOTEBOOK", lines[1])
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `kws crash guard blocks model on unclean abort and preserves healthy models`() {
        val idle = KwsCrashGuard.applyAbortRecovery(
            pendingModelId = null,
            existingBlocked = emptySet(),
            existingVerified = setOf("other-ok-model"),
        )
        assertNull(idle.recoveredAbortModelId)
        assertTrue(idle.blockedModels.isEmpty())
        assertEquals(setOf("other-ok-model"), idle.verifiedModels)

        val crashed = KwsCrashGuard.applyAbortRecovery(
            pendingModelId = SherpaKwsCatalog.MODEL_ID,
            existingBlocked = emptySet(),
            existingVerified = setOf(SherpaKwsCatalog.MODEL_ID, "other-ok-model"),
        )
        assertEquals(SherpaKwsCatalog.MODEL_ID, crashed.recoveredAbortModelId)
        assertTrue(SherpaKwsCatalog.MODEL_ID in crashed.blockedModels)
        assertFalse(SherpaKwsCatalog.MODEL_ID in crashed.verifiedModels)
        assertTrue("other-ok-model" in crashed.verifiedModels)
    }
}
