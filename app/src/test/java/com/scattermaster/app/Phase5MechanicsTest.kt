package com.scattermaster.app

import com.scattermaster.app.ai.ApiKeyFailoverExecutor
import com.scattermaster.app.ai.DecisionPromptConfig
import com.scattermaster.app.ai.OnDeviceHeuristicClassifier
import com.scattermaster.app.ai.RewordingResult
import com.scattermaster.app.ai.TranscriptRewordingEngine
import com.scattermaster.app.capture.BubbleSnooze
import com.scattermaster.app.capture.NativeContinuousSession
import com.scattermaster.app.capture.SherpaKwsWakeEngine
import com.scattermaster.app.capture.WakePhraseMatcher
import com.scattermaster.app.data.model.BucketType
import com.scattermaster.app.data.model.DetectedApiProvider
import com.scattermaster.app.data.model.ExportDatePreset
import com.scattermaster.app.data.model.NotebookExportFormat
import com.scattermaster.app.data.prefs.AppSettings
import com.scattermaster.app.export.NotebookBridgeExporter
import com.scattermaster.app.ingest.MediaIngestionHelper
import com.scattermaster.app.stt.KwsCrashGuard
import com.scattermaster.app.stt.LocalModelCatalog
import com.scattermaster.app.stt.LocalModelKind
import com.scattermaster.app.stt.SherpaKwsCatalog
import com.scattermaster.app.sync.ScatterSyncEngine
import com.scattermaster.app.sync.SyncEnvelope
import com.scattermaster.app.sync.SyncedUserSettings
import kotlinx.coroutines.runBlocking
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
        val defaultPhrases = "hey notepad, hey notebook"
        val r1 = WakePhraseMatcher.match("Hey notebook remind me to stretch", defaultPhrases)
        assertTrue(r1.matched)
        assertEquals("remind me to stretch", r1.trailingThought)

        val r2 = WakePhraseMatcher.match("ok notebook", defaultPhrases)
        assertTrue(r2.matched)

        // When user replaces wake phrase with custom word, old phrase does not hijack
        assertFalse(WakePhraseMatcher.match("Hey notepad something", "hey assistant").matched)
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
    fun `local catalog preserves existing sherpa models, keeps native speech, and excludes paid picovoice`() {
        val ids = LocalModelCatalog.CURATED_MODELS.map { it.id }.toSet()
        assertTrue("kroko-en" in ids)
        assertTrue("android-native-speech-continuous" in ids)
        assertFalse("cheetah-en" in ids)

        val nativeSpec = LocalModelCatalog.CURATED_MODELS.first { it.id == "android-native-speech-continuous" }
        assertEquals(LocalModelKind.NATIVE_SPEECH_RECOGNIZER, nativeSpec.kind)
        assertTrue(nativeSpec.trueStreaming)
        assertEquals("Built-in (0 MB)", nativeSpec.displaySizeLabel)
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
                listOf("HH 1", "EY1 2", "N 3", "OW1 4", "T 5", "P 6", "AE1 7", "AE2 8", "D 9", "B 10", "UH1 11", "UH2 12", "K 13", "UW1 14", "UW2 15", "EH1 16")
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
            assertTrue(lines.size >= 10)
            assertTrue("HH EY1 N OW1 T P AE2 D @HEY_NOTEPAD" in lines)
            assertTrue("HH EY1 N OW1 T B UH1 K @HEY_NOTEBOOK" in lines)
            assertTrue("HH EY1 N OW1 B UH1 K @HEY_NOTEBOOK" in lines)
            assertTrue("HH EY1 N OW1 T B UW1 K @HEY_NOTEBOOK" in lines)
            assertTrue("EY1 N OW1 T P AE1 D @HEY_NOTEPAD" in lines)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `heuristic classifier supports all five buckets including gratitude and others without forcing`() {
        val classifier = OnDeviceHeuristicClassifier()

        val ritual = classifier.classify("Walk 15 minutes every morning after waking without screens")
        assertTrue(BucketType.DAILY_RITUAL in ritual.assignedBuckets)

        val reward = classifier.classify("Treat myself to pour-over coffee once I finish shipping the release")
        assertTrue(BucketType.MILESTONE_REWARD in reward.assignedBuckets)

        val idea = classifier.classify("Product insight: design a workflow framework using local caching architecture")
        assertTrue(BucketType.HIGH_VALUE_IDEAS in idea.assignedBuckets)

        val gratitude = classifier.classify("Truly grateful for my friend's kindness and help today")
        assertEquals(BucketType.GRATITUDE, gratitude.bucket)
        assertTrue(BucketType.GRATITUDE in gratitude.assignedBuckets)

        val other = classifier.classify("Picked up groceries at the corner market on Tuesday")
        assertEquals(BucketType.OTHERS, other.bucket)
        assertEquals(listOf(BucketType.OTHERS), other.assignedBuckets)
    }

    @Test
    fun `multi-category thoughts tag all categories with exact word spans without splitting`() {
        val classifier = OnDeviceHeuristicClassifier()
        val text = "Grateful for peaceful tea this morning, which sparked an architecture workflow idea to celebrate with gelato after release."
        val result = classifier.classify(text)

        assertTrue(BucketType.GRATITUDE in result.assignedBuckets)
        assertTrue(BucketType.HIGH_VALUE_IDEAS in result.assignedBuckets)
        assertTrue(BucketType.MILESTONE_REWARD in result.assignedBuckets)
        assertTrue(result.bucketSpans.size >= 3)
        result.bucketSpans.forEach { span ->
            assertTrue(span.startIndex in 0 until text.length)
            assertTrue(span.endIndex in (span.startIndex + 1)..text.length)
            assertEquals(text.substring(span.startIndex, span.endIndex), span.phrase)
        }
    }

    @Test
    fun `custom decision prompt and category definitions inject cleanly into prompt and offline heuristics`() {
        val customSettings = AppSettings(
            gratitudeDefinition = "Quiet sunrise moments sipping \"chamomile\" tea by the window.",
            decisionPromptTemplate = "CUSTOM HEADER\nGratitude Rule: {{GRATITUDE_DEF}}\nRitual Rule: {{DAILY_RITUAL_DEF}}",
        )
        val rendered = DecisionPromptConfig.buildSystemPrompt(customSettings)
        assertTrue(rendered.startsWith("CUSTOM HEADER"))
        assertTrue("chamomile" in rendered)
        assertFalse(DecisionPromptConfig.PLACEHOLDER_GRATITUDE in rendered)

        val classifier = OnDeviceHeuristicClassifier()
        val customMatch = classifier.classify("Enjoyed a warm cup of chamomile at dawn", customSettings)
        assertTrue(BucketType.GRATITUDE in customMatch.assignedBuckets)
        assertTrue(customMatch.bucketSpans.any { it.bucket == BucketType.GRATITUDE })
    }

    @Test
    fun `api key failover rotates sequentially to healthy backup key`() = runBlocking {
        val tried = mutableListOf<Int>()
        val result = ApiKeyFailoverExecutor.execute(
            keys = listOf("gsk_bad_primary", "AIza_working_backup", "gsk_unused"),
        ) { _, provider, idx ->
            tried += idx
            if (idx == 0) error("429 quota exceeded")
            "ok-$provider"
        }

        assertTrue(result.isSuccess)
        val value = result.getOrThrow()
        assertEquals(listOf(0, 1), tried)
        assertEquals(1, value.usedKeyIndex)
        assertEquals(DetectedApiProvider.GEMINI, value.provider)
        assertEquals("ok-GEMINI", value.value)
    }

    @Test
    fun `notebook media splitter separates bullets and preserves cohesive thoughts`() {
        val bullets = MediaIngestionHelper.splitNotebookItems(
            "- Call vet about checkup\n* Draft Q3 hiring plan\n3. Replace desk lamp bulb",
        )
        assertEquals(
            listOf("Call vet about checkup", "Draft Q3 hiring plan", "Replace desk lamp bulb"),
            bullets,
        )

        val single = MediaIngestionHelper.splitNotebookItems("Walk without headphones every morning.")
        assertEquals(listOf("Walk without headphones every morning."), single)
    }

    @Test
    fun `rewording result preserves failure metadata for pending retry`() {
        val failed = RewordingResult(
            polishedText = "raw spoken note",
            rawText = "raw spoken note",
            wasReworded = false,
            engineUsed = "Raw Fallback",
            rewordSucceeded = false,
            failureReason = "Offline timeout",
        )
        assertFalse(failed.rewordSucceeded)
        assertEquals("raw spoken note", failed.rawText)
        assertEquals("Offline timeout", failed.failureReason)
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

    @Test
    fun `custom wake and stop phrases work cleanly without false top trigger`() {
        val wakeCustom = WakePhraseMatcher.match("Hey assistant plan the release today", "hey assistant, hey notebook")
        assertTrue(wakeCustom.matched)
        assertEquals("plan the release today", wakeCustom.trailingThought)

        assertFalse(WakePhraseMatcher.containsStopPhrase("top notepad design notes", "stop notepad, stop notebook"))
        assertTrue(WakePhraseMatcher.containsStopPhrase("finish groceries stop notebook", "stop notepad, stop notebook"))
        assertEquals(
            "finish groceries",
            WakePhraseMatcher.stripTrailingStopPhrase("finish groceries stop notebook", "stop notepad, stop notebook"),
        )
        assertTrue(WakePhraseMatcher.containsStopPhrase("all set finish note", "stop notepad, finish note"))
    }

    @Test
    fun `native json export uses application json mime type and decodes roundtrip`() {
        assertEquals("application/json", NotebookBridgeExporter.mimeTypeFor(NotebookExportFormat.FULL_JSON))
        assertEquals("text/markdown", NotebookBridgeExporter.mimeTypeFor(NotebookExportFormat.STRUCTURED_MARKDOWN))
        assertEquals("text/plain", NotebookBridgeExporter.mimeTypeFor(NotebookExportFormat.PLAIN_TEXT_DIGEST))

        val exportedJson = NotebookBridgeExporter.export(
            format = NotebookExportFormat.FULL_JSON,
            items = emptyList(),
            rituals = emptyList(),
            checkIns = emptyList(),
            rewards = emptyList(),
        )
        val decoded = NotebookBridgeExporter.decodeImportEnvelope(exportedJson)
        assertEquals(2, decoded.schemaVersion)
        assertTrue(decoded.entries.isEmpty())
    }

    @Test
    fun `sync engine merges synced user settings using last write wins`() {
        val older = SyncEnvelope(
            schemaVersion = 2,
            syncedAtEpochMs = 1000L,
            originDevice = "Phone",
            syncedSettings = SyncedUserSettings(updatedAtEpochMs = 1000L, wakePhrase = "hey notepad"),
        )
        val newer = SyncEnvelope(
            schemaVersion = 2,
            syncedAtEpochMs = 2000L,
            originDevice = "MacBook",
            syncedSettings = SyncedUserSettings(updatedAtEpochMs = 2000L, wakePhrase = "hey assistant"),
        )
        val merged = ScatterSyncEngine.merge(older, newer, "Phone")
        assertEquals("hey assistant", merged.syncedSettings?.wakePhrase)
        assertEquals(2000L, merged.syncedSettings?.updatedAtEpochMs)
    }

    @Test
    fun `export presets follow exact order and sync engine preserves non-empty engine 2 and 3 keys`() {
        assertEquals(
            listOf(
                ExportDatePreset.ALL,
                ExportDatePreset.LAST_30_DAYS,
                ExportDatePreset.LAST_7_DAYS,
                ExportDatePreset.TODAY,
                ExportDatePreset.PREVIOUS_DAY,
                ExportDatePreset.CUSTOM_RANGE,
            ),
            ExportDatePreset.entries,
        )

        val today = java.time.LocalDate.of(2026, 12, 3)
        assertEquals(null to null, NotebookBridgeExporter.resolveDateRange(ExportDatePreset.ALL, today = today))
        assertEquals(java.time.LocalDate.of(2026, 11, 4) to today, NotebookBridgeExporter.resolveDateRange(ExportDatePreset.LAST_30_DAYS, today = today))
        assertEquals(java.time.LocalDate.of(2026, 11, 27) to today, NotebookBridgeExporter.resolveDateRange(ExportDatePreset.LAST_7_DAYS, today = today))
        assertEquals(today to today, NotebookBridgeExporter.resolveDateRange(ExportDatePreset.TODAY, today = today))
        assertEquals(java.time.LocalDate.of(2026, 12, 2) to java.time.LocalDate.of(2026, 12, 2), NotebookBridgeExporter.resolveDateRange(ExportDatePreset.PREVIOUS_DAY, today = today))

        val androidLocal = SyncEnvelope(
            schemaVersion = 2,
            syncedAtEpochMs = 1000L,
            originDevice = "Android",
            syncedSettings = SyncedUserSettings(
                updatedAtEpochMs = 1000L,
                aiApiKeys = listOf("gsk_android_1"),
                transcriptionApiKeys = listOf("gsk_stt_only"),
                visionApiKeys = listOf("AIza_vision_1"),
            ),
        )
        val macRemoteNewer = SyncEnvelope(
            schemaVersion = 2,
            syncedAtEpochMs = 5000L,
            originDevice = "macOS",
            syncedSettings = SyncedUserSettings(
                updatedAtEpochMs = 5000L,
                aiApiKeys = listOf("sk-mac-2"),
                transcriptionApiKeys = emptyList(),
                visionApiKeys = listOf("AIza_vision_mac"),
            ),
        )
        val merged = ScatterSyncEngine.merge(androidLocal, macRemoteNewer, "Android")
        assertTrue(merged.syncedSettings?.aiApiKeys?.containsAll(listOf("sk-mac-2", "gsk_android_1")) == true)
        assertEquals(listOf("gsk_stt_only"), merged.syncedSettings?.transcriptionApiKeys)
        assertTrue(merged.syncedSettings?.visionApiKeys?.containsAll(listOf("AIza_vision_mac", "AIza_vision_1")) == true)

        assertEquals("text/csv", NotebookBridgeExporter.mimeTypeFor(NotebookExportFormat.CSV_SPREADSHEET))
        assertEquals("application/x-ndjson", NotebookBridgeExporter.mimeTypeFor(NotebookExportFormat.JSON_LINES))
    }

    @Test
    fun `structured physical note parser splits by date and top numbered points preserving sub-bullets`() {
        val sample = """
            "Date: 26/11/26

            1. Pre-chop veggies at night.

            2. Pre-soak dal overnight.

            3. Study social media apps.
               - Examples: X, Reddit, Claude, Discord.

            ---

            Date: 27/11/26

            1. Reduce cold friction in morning.

            ---

            Date: 30/11/26

            1. Speak with industry analysts first.

            2. Business model unit economics:
               a. Not enough lead volume yet
               b. No marketing budget
               c. Group workshops first

               Second paragraph still inside pointer 2.

            ---

            Date: 01/12/26

            1. Clean physical environment with music."
        """.trimIndent()

        val parsed = com.scattermaster.app.ingest.StructuredPhysicalNoteParser.parseIfStructured(sample)
        assertTrue(parsed != null)
        assertEquals(7, parsed!!.size)
        assertEquals("2026-11-26", parsed[0].localDate)
        assertEquals("2026-11-26", parsed[1].localDate)
        assertEquals("2026-11-26", parsed[2].localDate)
        assertTrue(parsed[2].text.contains("Examples: X, Reddit, Claude, Discord."))
        assertEquals("2026-11-27", parsed[3].localDate)
        assertEquals("2026-11-30", parsed[4].localDate)
        assertEquals("2026-11-30", parsed[5].localDate)
        assertTrue(parsed[5].text.contains("a. Not enough lead volume yet"))
        assertTrue(parsed[5].text.contains("Second paragraph still inside pointer 2."))
        assertEquals("2026-12-01", parsed[6].localDate)
    }
}
